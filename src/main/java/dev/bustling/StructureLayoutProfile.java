package dev.bustling;

import com.google.gson.Gson;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.Vec3;

/** The portable, versioned companion to a vanilla structure. Coordinates are local to its origin. */
record StructureLayoutProfile(int version, List<CrowdData.Emitter> layouts, String templateSha256) {
    private static final int VERSION = 1;
    private static final int MAX_LAYOUTS = 512;
    private static final String LOCAL_DIMENSION = "minecraft:overworld";
    private static final Gson GSON = new Gson();

    static StructureLayoutProfile read(InputStream input) throws IOException {
        byte[] bytes = input.readNBytes(LayoutTransfer.EDIT_BYTES + 1);
        if (bytes.length > LayoutTransfer.EDIT_BYTES) throw new IOException("Layout profile exceeds the file size limit");
        var profile = GSON.fromJson(new String(bytes, StandardCharsets.UTF_8), StructureLayoutProfile.class);
        if (profile == null || profile.version != VERSION || profile.layouts == null || profile.layouts.size() > MAX_LAYOUTS
                || profile.templateSha256 != null && !profile.templateSha256.matches("[a-f0-9]{64}")) {
            throw new IOException("Invalid layout profile version or entry count");
        }
        var rows = new ArrayList<CrowdData.Emitter>();
        for (var row : profile.layouts) {
            if (row == null || row.subLevel != null) throw new IOException("Invalid layout profile entry");
            try {
                identify(row, LOCAL_DIMENSION, Integer.toString(rows.size()));
                if (!CrowdEdits.valid(row)) throw new IllegalArgumentException("Invalid layout geometry");
            } catch (RuntimeException error) {
                throw new IOException("Invalid layout profile entry " + (rows.size() + 1), error);
            }
            rows.add(row);
        }
        return new StructureLayoutProfile(VERSION, List.copyOf(rows), profile.templateSha256);
    }

    static StructureLayoutProfile capture(List<CrowdData.Emitter> rows, String dimension, BlockPos origin, Vec3i size) throws IOException {
        var layouts = new ArrayList<CrowdData.Emitter>();
        var offset = Vec3.atLowerCornerOf(origin);
        for (var source : rows) {
            if (source.subLevel != null || !dimension.equals(source.dim) || !within(source, origin, size)) continue;
            if (layouts.size() >= MAX_LAYOUTS) throw new IOException("Too many layouts in the structure selection");
            var row = transform(source, position -> position.subtract(offset));
            identify(row, LOCAL_DIMENSION, Integer.toString(layouts.size()));
            if (CrowdEdits.valid(row)) layouts.add(row);
        }
        PathBranches.normalize(layouts);
        return new StructureLayoutProfile(VERSION, List.copyOf(layouts), null);
    }

    byte[] encode() throws IOException {
        byte[] bytes = GSON.toJson(this).getBytes(StandardCharsets.UTF_8);
        if (bytes.length > LayoutTransfer.EDIT_BYTES) throw new IOException("Layout profile exceeds the file size limit");
        return bytes;
    }

    CrowdData.Emitter instantiate(int index, String dimension, String placement, BlockPos origin, StructurePlaceSettings settings) {
        var row = transform(layouts.get(index), position -> locate(position, origin, settings));
        String seed = dimension + "|" + placement + "|" + origin.asLong() + "|" + settings.getMirror() + "|"
                + settings.getRotation() + "|" + settings.getRotationPivot().asLong();
        identify(row, dimension, placedKey(seed + "|" + index));
        if (row.branchAt != null) row.branchAt = placedKey(seed + "|junction|" + row.branchAt);
        if (row.branchEndAt != null) row.branchEndAt = placedKey(seed + "|junction|" + row.branchEndAt);
        if (row.pathJunctions != null) row.pathJunctions.replaceAll((node, tag) -> placedKey(seed + "|junction|" + tag));
        return row;
    }

    private static String placedKey(String seed) {
        return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8)).toString();
    }

    BlockPos placementAnchor(int index, BlockPos origin, StructurePlaceSettings settings) {
        var row = layouts.get(index);
        double[] point = firstPoint(row);
        return anchor(row, locate(new Vec3(point[0], point[1], point[2]), origin, settings));
    }

    private static Vec3 locate(Vec3 local, BlockPos origin, StructurePlaceSettings settings) {
        return StructureTemplate.transform(local, settings.getMirror(), settings.getRotation(), settings.getRotationPivot())
                .add(origin.getX(), origin.getY(), origin.getZ());
    }

    static BlockPos anchor(CrowdData.Emitter row) {
        double[] point = firstPoint(row);
        return anchor(row, new Vec3(point[0], point[1], point[2]));
    }

    private static double[] firstPoint(CrowdData.Emitter row) {
        return row.isLine() && row.path != null && !row.path.isEmpty() ? ForgeJdk.first(row.path)
                : row.polygon != null && !row.polygon.isEmpty() ? ForgeJdk.first(row.polygon) : row.a;
    }

    private static BlockPos anchor(CrowdData.Emitter row, Vec3 point) {
        return BlockPos.containing(point.x, point.y - (DiffuserData.isDiffuser(row) ? .5 : .001), point.z);
    }

    private static boolean within(CrowdData.Emitter row, BlockPos origin, Vec3i size) {
        if (DiffuserData.isDiffuser(row)) {
            BlockPos block = anchor(row);
            return inVolume(block.getX(), block.getY(), block.getZ(), origin, size, false);
        }
        var nodes = row.isLine() ? row.path : row.polygon;
        if (nodes == null || nodes.isEmpty()) nodes = List.of(row.a, row.b);
        for (double[] point : nodes) {
            if (!inVolume(point[0], point[1], point[2], origin, size, true)) return false;
        }
        return true;
    }

    private static boolean inVolume(double x, double y, double z, BlockPos origin, Vec3i size, boolean floor) {
        return x >= origin.getX() && x < (long)origin.getX() + size.getX()
                && y >= origin.getY() && (floor ? y <= (long)origin.getY() + size.getY() : y < (long)origin.getY() + size.getY())
                && z >= origin.getZ() && z < (long)origin.getZ() + size.getZ();
    }

    private static CrowdData.Emitter transform(CrowdData.Emitter source, UnaryOperator<Vec3> mapping) {
        var row = GSON.fromJson(GSON.toJsonTree(source), CrowdData.Emitter.class);
        row.a = transform(row.a, mapping);
        row.b = transform(row.b, mapping);
        if (row.path != null) row.path = row.path.stream().map(point -> transform(point, mapping))
                .collect(Collectors.toCollection(ArrayList::new));
        if (row.polygon != null) row.polygon = row.polygon.stream().map(point -> transform(point, mapping)).toList();
        return row;
    }

    private static double[] transform(double[] point, UnaryOperator<Vec3> mapping) {
        var moved = mapping.apply(new Vec3(point[0], point[1], point[2]));
        return new double[]{moved.x, moved.y, moved.z};
    }

    private static void identify(CrowdData.Emitter row, String dimension, String key) {
        row.normalizeType();
        row.dim = dimension;
        row.bornAt = 0;
        if (DiffuserData.isDiffuser(row)) {
            BlockPos pos = anchor(row);
            row.id = DiffuserData.key(dimension, pos.getX(), pos.getY(), pos.getZ());
            DiffuserData.refresh(row);
        } else if (InfoPoints.isPoint(row)) {
            row.id = "point-" + key;
            row.count = 0;
            row.b = row.a.clone();
        } else {
            row.id = "structure-" + key;
            if (row.polygon != null && !row.polygon.isEmpty()) LayoutSurface.bounds(row);
            if (row.isLine() && row.path != null && row.path.size() >= 2) {
                row.a = ForgeJdk.first(row.path).clone();
                row.b = ForgeJdk.last(row.path).clone();
            }
        }
    }
}
