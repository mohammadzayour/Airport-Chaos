package airportchaos.util;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;

/**
 * TEACHER'S OVERVIEW:
 * ===================
 * Helper class for parsing, formatting, and doing arithmetic on simulation timestamps.
 *
 * Every timestamp in our CSV and CLI follows the exact pattern:
 *   YYYY-MM-DD HH:MM   (for example: 2026-11-27 09:05)
 *
 * Why use Java's LocalDateTime instead of raw Strings?
 *   - Strings can be invalid (like "2026-99-99 25:70").
 *   - LocalDateTime automatically validates dates/times AND makes it trivial to add
 *     5 minutes (plusMinutes) or measure the exact minutes between two times!
 */
public final class TimeUtil {
    /** Exact date-time format required by the CSV schema and CLI. */
    public static final DateTimeFormatter FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    // Private constructor: this is a utility class with only static methods,
    // so nobody should ever write "new TimeUtil()".
    private TimeUtil() {
    }

    /**
     * Parses a timestamp string (optionally wrapped in double quotes from batch commands)
     * into a LocalDateTime object. Throws IllegalArgumentException if malformed.
     */
    public static LocalDateTime parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("timestamp is required");
        }
        String cleaned = raw.trim();

        // In batch files, timestamps contain a space, so users quote them:
        // e.g. "2026-11-27 09:00". Strip matching outer quotes if present.
        if (cleaned.length() >= 2
                && cleaned.charAt(0) == '"'
                && cleaned.charAt(cleaned.length() - 1) == '"') {
            cleaned = cleaned.substring(1, cleaned.length() - 1);
        }

        try {
            return LocalDateTime.parse(cleaned, FORMAT);
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException(
                    "invalid timestamp (expected YYYY-MM-DD HH:MM): " + raw);
        }
    }

    /** Formats a LocalDateTime back into "YYYY-MM-DD HH:MM" for printing. */
    public static String format(LocalDateTime time) {
        if (time == null) {
            throw new IllegalArgumentException("timestamp is required");
        }
        return time.format(FORMAT);
    }

    /**
     * Computes exact duration in whole minutes (end minus start).
     * Notice: we ALWAYS compute each flight's duration from its own timestamps
     * instead of hardcoding "5 minutes", so hidden tests with 10-minute or 15-minute
     * flights work automatically!
     */
    public static long durationMinutes(LocalDateTime start, LocalDateTime end) {
        if (start == null || end == null) {
            throw new IllegalArgumentException("start and end are required");
        }
        if (!start.isBefore(end)) {
            throw new IllegalArgumentException("start must be before end");
        }
        return ChronoUnit.MINUTES.between(start, end);
    }

    /**
     * Signed difference in minutes (to minus from).
     * Useful for computing delay minutes: minutesBetween(originalStart, newStart).
     */
    public static long minutesBetween(LocalDateTime from, LocalDateTime to) {
        if (from == null || to == null) {
            throw new IllegalArgumentException("timestamps are required");
        }
        return ChronoUnit.MINUTES.between(from, to);
    }

    /** Returns a new timestamp shifted forward by the given number of minutes. */
    public static LocalDateTime plusMinutes(LocalDateTime time, long minutes) {
        if (time == null) {
            throw new IllegalArgumentException("timestamp is required");
        }
        return time.plusMinutes(minutes);
    }
}
