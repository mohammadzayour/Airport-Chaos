package airportchaos.model;

/**
 * TEACHER'S OVERVIEW:
 * ===================
 * An "enum" (short for enumeration) is a fixed list of allowed named constants.
 * Here, it defines the 3 possible operational states of a flight:
 *   - SCHEDULED : Flight is active on its original time slot.
 *   - DELAYED   : Flight is still active in a runway BST, but moved to a later slot.
 *   - CANCELLED : Flight was cancelled. It is REMOVED from its runway BST so it no
 *                 longer blocks the runway, yet KEPT in the FlightRegistry so we still
 *                 have a record of it for lookups, stats, and disruption analysis!
 *
 * Using an enum prevents typos like "CANCELED" vs "CANCELLED" because the Java
 * compiler only lets us use the exact values listed below.
 */
public enum Status {
    SCHEDULED,
    DELAYED,
    CANCELLED;

    /**
     * Converts raw text from the CSV or CLI (like "scheduled" or " DELAYED ")
     * into the matching Status enum value, throwing a clear error if invalid.
     */
    public static Status fromString(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("status is required");
        }
        try {
            // trim() removes accidental spaces; toUpperCase() makes parsing forgiving.
            return Status.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("invalid status: " + raw);
        }
    }
}
