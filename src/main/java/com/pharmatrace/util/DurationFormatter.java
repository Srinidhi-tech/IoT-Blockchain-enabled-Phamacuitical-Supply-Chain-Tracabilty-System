package com.pharmatrace.util;

/**
 * Formats durations in seconds into human-readable strings (e.g. "14s", "2m 08s", "1h 04m 10s").
 */
public final class DurationFormatter {

    private DurationFormatter() {
    }

    public static String formatSeconds(long totalSeconds) {
        long safe = Math.max(0L, totalSeconds);
        long hours = safe / 3600L;
        long minutes = (safe % 3600L) / 60L;
        long seconds = safe % 60L;

        if (hours > 0) {
            return String.format("%dh %02dm %02ds", hours, minutes, seconds);
        }
        if (minutes > 0) {
            return String.format("%dm %02ds", minutes, seconds);
        }
        return seconds + "s";
    }
}
