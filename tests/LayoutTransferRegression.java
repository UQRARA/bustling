package dev.bustling;

public final class LayoutTransferRegression {
    public static void main(String[] args) {
        String data = "{\"name\":\"" + "区域と🌿".repeat(110_000) + "\"}";
        var parts = LayoutTransfer.split(data, LayoutTransfer.SYNC_BYTES);
        var receiver = new LayoutTransfer.Assembly();
        String replay = null;
        for (var part : parts) {
            require(part.bytes().length <= LayoutTransfer.PART_BYTES);
            replay = receiver.append(part, 5, LayoutTransfer.SYNC_BYTES);
            if (part.index() < part.total() - 1) require(replay == null);
        }
        require(data.equals(replay) && data.length() > 0 && parts.size() > 40);

        receiver.append(parts.getFirst(), 0, LayoutTransfer.SYNC_BYTES);
        require(receiver.append(parts.get(2), 1, LayoutTransfer.SYNC_BYTES) == null && receiver.expired(1));
        receiver.append(parts.getFirst(), 0, LayoutTransfer.SYNC_BYTES);
        require(receiver.append(parts.get(1), LayoutTransfer.TIMEOUT + 1, LayoutTransfer.SYNC_BYTES) == null);
        require(receiver.expired(LayoutTransfer.TIMEOUT + 1));
        require(receiver.append(new LayoutTransfer.Part(0, Integer.MAX_VALUE, new byte[]{1}),
                0, LayoutTransfer.EDIT_BYTES) == null && receiver.expired(0));
        try {
            LayoutTransfer.split(data, 100);
            throw new AssertionError("Accepted oversized layout");
        } catch (IllegalArgumentException expected) {
            // Boundary is checked before any part is sent.
        }
        System.out.println("PASS multipart layout data, UTF-8 boundaries, timeouts and size limits");
    }

    private static void require(boolean passed) { if (!passed) throw new AssertionError(); }
}
