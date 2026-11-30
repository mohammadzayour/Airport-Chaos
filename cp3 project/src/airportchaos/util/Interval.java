package airportchaos.util;

import java.time.LocalDateTime;

/**
 * TEACHER'S OVERVIEW:
 * ===================
 * Helper for HALF-OPEN time intervals: [start, end).
 *
 * What does "half-open [start, end)" mean?
 *   - The square bracket '[' means start IS included.
 *   - The round parenthesis ')' means end is NOT included.
 *   - Real-world example:
 *       Flight A uses the runway during [09:15, 09:20).
 *       Flight B uses the runway during [09:20, 09:25).
 *     At 09:20 sharp, Flight A has JUST left the runway and Flight B enters it.
 *     They do NOT conflict!
 *
 * The Golden Overlap Formula for two half-open intervals [aStart, aEnd) and [bStart, bEnd):
 *   They overlap IF AND ONLY IF:
 *       aStart < bEnd  AND  bStart < aEnd
 *
 * Why does this formula work?
 *   Think of the opposite (NO overlap): either A finishes before or right when B starts
 *   (aEnd <= bStart), OR B finishes before or right when A starts (bEnd <= aStart).
 *   Negating "(aEnd <= bStart) OR (bEnd <= aStart)" using De Morgan's Law gives:
 *       (aEnd > bStart) AND (bEnd > aStart)   <==>   aStart < bEnd && bStart < aEnd!
 */
public final class Interval {
    private Interval() {
    }

    /**
     * Returns true if half-open interval [aStart, aEnd) overlaps [bStart, bEnd).
     * Notice we use strict isBefore (<), NOT <=, so exact boundary touch (09:20 == 09:20)
     * returns FALSE (no conflict).
     */
    public static boolean overlaps(
            LocalDateTime aStart, LocalDateTime aEnd,
            LocalDateTime bStart, LocalDateTime bEnd) {
        requireValid(aStart, aEnd);
        requireValid(bStart, bEnd);
        return aStart.isBefore(bEnd) && bStart.isBefore(aEnd);
    }

    /** Ensures start and end are non-null and strictly start < end. */
    public static void requireValid(LocalDateTime start, LocalDateTime end) {
        if (start == null || end == null) {
            throw new IllegalArgumentException("start and end are required");
        }
        if (!start.isBefore(end)) {
            throw new IllegalArgumentException(
                    "invalid interval: start must be before end ("
                            + TimeUtil.format(start) + " / " + TimeUtil.format(end) + ")");
        }
    }
}
