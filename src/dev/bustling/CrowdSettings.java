package dev.bustling;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Settings carried by the crowd clipboard. Each field knows which layouts support it. */
final class CrowdSettings {
    enum Scope { SHARED, LAYOUT, DEVICE }

    enum Field {
        DENSITY, SPEED, SIZE, SPACING, APPEARANCE, MODELS, GROUPS, EQUIPMENT, GROUND, CLIMB, OPACITY, DISTANCE, COLOR,
        WIDTH(Scope.LAYOUT), SPREAD(Scope.LAYOUT), AVOIDANCE(Scope.LAYOUT), PLAYER(Scope.LAYOUT),
        SLOW(Scope.LAYOUT), ENABLED(Scope.LAYOUT), DEVICE_RADIUS(Scope.DEVICE), DEVICE_LIMIT(Scope.DEVICE),
        DEVICE_FALLOFF(Scope.DEVICE), DEVICE(Scope.DEVICE), REDSTONE(Scope.DEVICE);

        private final Scope scope;
        Field() { this(Scope.SHARED); }
        Field(Scope scope) { this.scope = scope; }
        Scope scope() { return scope; }

        boolean supported(CrowdData.Emitter row) {
            if (SoundDeviceData.isSoundDevice(row)) return false;
            return switch (scope) {
                case SHARED -> true;
                case LAYOUT -> !DiffuserData.isDiffuser(row);
                case DEVICE -> DiffuserData.isDiffuser(row);
            };
        }
    }

    private CrowdSettings() {}

    static EnumSet<Field> copyOptions() {
        return EnumSet.of(Field.DENSITY, Field.SPEED, Field.SPACING, Field.MODELS, Field.GROUPS, Field.EQUIPMENT,
                Field.GROUND, Field.CLIMB, Field.WIDTH, Field.DEVICE, Field.REDSTONE);
    }

    static EnumSet<Field> clipboardFieldsFor(Set<Field> selected, CrowdData.Emitter row) {
        var fields = applicable(selected, row);
        fields.retainAll(copyOptions());
        if (!row.isLine()) fields.remove(Field.WIDTH);
        return fields;
    }

    private static EnumSet<Field> applicable(Set<Field> fields, CrowdData.Emitter row) {
        var result = EnumSet.noneOf(Field.class);
        for (Field field : fields) if (field.supported(row)) result.add(field);
        return result;
    }

    static CrowdData.Emitter snapshot(CrowdData.Emitter source) {
        return snapshot(source, EnumSet.allOf(Field.class));
    }

    static CrowdData.Emitter snapshot(CrowdData.Emitter source, Set<Field> fields) {
        var template = new CrowdData.Emitter(source.id, source.type);
        copy(template, source, applicable(fields, source));
        return template;
    }

    static void paste(CrowdData.Emitter target, CrowdData.Emitter template) {
        var fields = EnumSet.allOf(Field.class);
        fields.remove(Field.REDSTONE);
        paste(target, template, fields);
    }

    static boolean paste(CrowdData.Emitter target, CrowdData.Emitter template, Set<Field> fields) {
        var applicable = applicable(applicable(fields, template), target);
        if (applicable.isEmpty()) return false;
        copy(target, template, applicable);
        if (DiffuserData.isDiffuser(target)) {
            normalizeDevice(target, applicable);
            if (applicable.contains(Field.DENSITY) || applicable.contains(Field.DEVICE)
                    || applicable.contains(Field.DEVICE_RADIUS) || applicable.contains(Field.DEVICE_LIMIT)) {
                DiffuserData.refresh(target);
            }
        } else if (applicable.contains(Field.DENSITY)) {
            target.applyDensity();
        }
        return true;
    }

    /** The server validates a submitted device settings record with the same normalization. */
    static void applyDeviceSettings(CrowdData.Emitter target, CrowdData.Emitter source) {
        paste(target, source);
    }

    private static void copy(CrowdData.Emitter target, CrowdData.Emitter source, Set<Field> fields) {
        for (Field field : fields) switch (field) {
            case DENSITY -> {
                target.density = source.density;
                target.densityExact = source.densityExact;
            }
            case SPEED -> {
                target.speed = source.speed;
                target.speedMin = source.speedMin;
                target.speedMax = source.speedMax;
            }
            case SIZE -> target.size = source.size;
            case SPACING -> target.spacing = source.spacing;
            case APPEARANCE -> target.appearance = source.appearance;
            case MODELS -> {
                var skins = new ArrayList<CrowdData.Emitter.SkinWeight>();
                if (source.skins != null) {
                    for (var skin : source.skins) if (skin != null) {
                        skins.add(new CrowdData.Emitter.SkinWeight(skin.id, skin.weight));
                    }
                }
                var mobs = new ArrayList<CrowdData.Emitter.MobWeight>();
                if (source.mobs != null) {
                    for (var mob : source.mobs) if (mob != null) {
                        mobs.add(ObjectEntries.copy(mob));
                    }
                }
                target.appearance = source.appearance;
                target.skins = skins;
                target.mobs = mobs;
                target.objectSizes = source.objectSizes == null ? null : new java.util.HashMap<>(source.objectSizes);
            }
            case GROUPS -> target.teams = source.teams == null ? null : List.copyOf(source.teams);
            case EQUIPMENT -> target.equipment = source.equipment;
            case GROUND -> {
                target.ground = source.ground;
                target.groundBlocks = source.groundBlocks == null ? null : new ArrayList<>(source.groundBlocks);
                if (target.groundBlocks != null) target.groundBlocks.removeIf(Objects::isNull);
                target.groundMode = source.groundMode;
            }
            case CLIMB -> target.stepHeight = DiffuserData.climb(source);
            case OPACITY -> target.alpha = source.alpha;
            case DISTANCE -> target.maxDist = source.maxDist;
            case COLOR -> target.color = source.color;
            case WIDTH -> target.width = source.width;
            case SPREAD -> target.spread = source.spread;
            case AVOIDANCE -> {
                target.avoid = source.avoid;
                target.collide = source.collide;
            }
            case PLAYER -> {
                target.pushEnabled = source.pushEnabled;
                target.pushRadius = source.pushRadius;
            }
            case SLOW -> target.slowLevel = source.slowLevel;
            case ENABLED -> target.enabled = source.enabled;
            case DEVICE_RADIUS -> target.diffuserRadius = source.diffuserRadius;
            case DEVICE_LIMIT -> target.diffuserLimit = source.diffuserLimit;
            case DEVICE_FALLOFF -> target.diffuserDecay = source.diffuserDecay;
            case DEVICE -> {
                target.diffuserRadius = source.diffuserRadius;
                target.diffuserLimit = source.diffuserLimit;
                target.diffuserDecay = source.diffuserDecay;
            }
            case REDSTONE -> {
                target.redstoneControlled = Boolean.TRUE.equals(source.redstoneControlled);
                target.redstoneTiered = source.redstoneTiered;
            }
        }
    }

    private static void normalizeDevice(CrowdData.Emitter target, Set<Field> fields) {
        if (fields.contains(Field.APPEARANCE) || fields.contains(Field.MODELS)) {
            target.appearance = "entity".equalsIgnoreCase(target.appearance) || "skin".equalsIgnoreCase(target.appearance)
                    ? "entity" : "white";
        }
        if (fields.contains(Field.SPEED)) target.speed = DiffuserData.clamp(target.speed, .1, 6, 1);
        if (fields.contains(Field.SIZE)) target.size = DiffuserData.clamp(target.size, .5, 4, 1.875);
        if (fields.contains(Field.SPACING)) target.spacing = DiffuserData.clamp(target.spacing, .2, 5, .9);
        if (fields.contains(Field.OPACITY)) target.alpha = DiffuserData.clamp(target.alpha, 0, 1, .35);
        if (fields.contains(Field.DISTANCE)) target.maxDist = DiffuserData.clamp(target.maxDist, 0, 160, 96);
        if (fields.contains(Field.GROUND)) target.groundMode = target.groundMode == 1 ? 1 : 0;
        if (fields.contains(Field.DEVICE_FALLOFF) || fields.contains(Field.DEVICE)) {
            target.diffuserDecay = DiffuserData.clamp(target.diffuserDecay, 0, 4, 1);
        }
    }
}
