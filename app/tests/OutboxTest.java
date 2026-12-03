package se.habets.watchy;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public class OutboxTest {
    public static void main(String[] args) {
        Outbox queue = new Outbox("").append("first").append("second");
        byte[] first = queue.firstPacket();
        assert queue.size() == 2;
        assert new String(first, 4, 5, StandardCharsets.US_ASCII).equals("first");
        Outbox restarted = new Outbox(queue.entries);
        assert Arrays.equals(restarted.firstPacket(), first);
        byte[] wrong = Arrays.copyOf(first, 4);
        wrong[0] ^= 1;
        assert restarted.acknowledge(wrong) == restarted;
        Outbox remaining = restarted.acknowledge(Arrays.copyOf(first, 4));
        byte[] second = remaining.firstPacket();
        assert new String(second, 4, 6, StandardCharsets.US_ASCII).equals("second");
        assert remaining.acknowledge(Arrays.copyOf(second, 4)).firstPacket() == null;
        assert new Outbox("").append("1234567890123456").firstPacket().length == 20;
        for (String invalid : new String[]{"", " ", "\n", "é", "12345678901234567"}) {
            try { queue.append(invalid); throw new AssertionError(); }
            catch (IllegalArgumentException expected) { }
        }
    }
}
