package dev.bustling;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

final class ClientLayoutScope {
    private ClientLayoutScope() {}

    static Path file(Path folder, Path save, String server) {
        String id;
        if (save != null) {
            id = "singleplayer:" + save.toAbsolutePath().normalize();
        } else if (server != null && !server.isBlank()) {
            id = "multiplayer:" + server.strip().toLowerCase(Locale.ROOT);
        } else return null;

        try {
            String name = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(id.getBytes(StandardCharsets.UTF_8)));
            return folder.resolve("worlds").resolve(name).resolve("data.json");
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
