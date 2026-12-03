package se.habets.watchy;

import java.time.ZoneOffset;

final class UtcOffsets {
    static final String MAIN = "utc_offset_main";
    static final String NYC = "utc_offset_nyc";

    static String normalize(String input) {
        String value = input.trim();
        if (value.isEmpty()) return "";
        if (!value.matches("[+-][0-9]{2}:[0-9]{2}"))
            throw new IllegalArgumentException("Use ±HH:MM, or leave blank for automatic");
        try {
            ZoneOffset offset = ZoneOffset.of(value);
            if (Math.abs(offset.getTotalSeconds()) <= 14 * 3600)
                return offset.getTotalSeconds() == 0 ? "+00:00" : offset.getId();
        } catch (java.time.DateTimeException ignored) {
            // Report the same validation message for invalid fields.
        }
        throw new IllegalArgumentException("Enter an offset from −14:00 to +14:00");
    }

    static int seconds(String value, ZoneOffset automatic) {
        return value.isEmpty() ? automatic.getTotalSeconds() : ZoneOffset.of(value).getTotalSeconds();
    }

    private UtcOffsets() {}
}
