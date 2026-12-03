package dev.bustling;

import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.zip.CRC32;
import static java.nio.file.StandardOpenOption.CREATE;
import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;

/** Each server edit is recorded before it is acknowledged. Checkpoints compact older records. */
final class LayoutJournal {
    private static final int HEADER_BYTES = 8;

    private LayoutJournal() {}

    static long append(Path path, String json) throws IOException {
        byte[] data = json.getBytes(StandardCharsets.UTF_8);
        if (data.length == 0 || data.length > LayoutTransfer.SYNC_BYTES) throw new IOException("Layout change exceeds the journal limit");
        var header = ByteBuffer.allocate(HEADER_BYTES).putInt(data.length).putInt(checksum(data)).flip();
        try (var file = FileChannel.open(path, CREATE, WRITE)) {
            long from = file.size();
            file.position(from);
            try {
                write(file, header);
                write(file, ByteBuffer.wrap(data));
                file.force(false);
                return file.position();
            } catch (IOException error) {
                try {
                    file.truncate(from);
                    file.force(false);
                } catch (IOException couldNotRollback) {
                    error.addSuppressed(couldNotRollback);
                }
                throw error;
            }
        }
    }

    static long replay(Path path, Consumer<String> apply) throws IOException {
        if (Files.notExists(path)) return 0;
        long validEnd = 0;
        long size;
        try (var file = FileChannel.open(path, READ)) {
            size = file.size();
            var header = ByteBuffer.allocate(HEADER_BYTES);
            while (size - validEnd >= HEADER_BYTES) {
                read(file, header.clear());
                header.flip();
                int length = header.getInt(), checksum = header.getInt();
                if (length <= 0 || length > LayoutTransfer.SYNC_BYTES) throw new IOException("Invalid layout journal length");
                if (length > size - file.position()) break;
                byte[] data = new byte[length];
                read(file, ByteBuffer.wrap(data));
                if (checksum != checksum(data)) throw new IOException("Invalid layout journal checksum");
                apply.accept(new String(data, StandardCharsets.UTF_8));
                validEnd = file.position();
            }
        }
        if (validEnd < size) {
            // An interrupted append may leave an incomplete last entry only.
            try (var file = FileChannel.open(path, WRITE)) {
                file.truncate(validEnd);
                file.force(false);
            }
        }
        return validEnd;
    }

    private static int checksum(byte[] data) {
        var crc = new CRC32();
        crc.update(data);
        return (int)crc.getValue();
    }

    private static void read(FileChannel file, ByteBuffer data) throws IOException {
        while (data.hasRemaining()) if (file.read(data) < 0) throw new EOFException();
    }

    private static void write(FileChannel file, ByteBuffer data) throws IOException {
        while (data.hasRemaining()) file.write(data);
    }
}
