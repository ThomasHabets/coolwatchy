package se.habets.watchy;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Persisted FIFO. Each line starts with an eight-digit hex message ID. */
final class Outbox {
    final String entries;

    Outbox(String entries) { this.entries = entries; }

    Outbox append(String text) {
        if (!text.matches("[ -~]{1,16}") || text.trim().isEmpty())
            throw new IllegalArgumentException("Use 1–16 printable ASCII characters");
        String id = UUID.randomUUID().toString().substring(0, 8);
        return new Outbox(entries + id + text + "\n");
    }

    int size() { return entries.isEmpty() ? 0 : entries.split("\n").length; }

    byte[] firstPacket() {
        if (entries.isEmpty()) return null;
        int id = (int)Long.parseLong(entries.substring(0, 8), 16);
        byte[] text = entries.substring(8, entries.indexOf('\n')).getBytes(StandardCharsets.US_ASCII);
        return ByteBuffer.allocate(4 + text.length).putInt(id).put(text).array();
    }

    Outbox acknowledge(byte[] ack) {
        byte[] head = firstPacket();
        if (ack.length != 4 || head == null || ByteBuffer.wrap(head).getInt() != ByteBuffer.wrap(ack).getInt())
            return this;
        return new Outbox(entries.substring(entries.indexOf('\n') + 1));
    }
}
