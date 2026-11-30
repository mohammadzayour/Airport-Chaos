package airportchaos.model;

/**
 * TEACHER'S OVERVIEW:
 * ===================
 * Defines the five official airport runways: R1, R2, R3, R4, and R5.
 *
 * Key scheduling rule from the project handout:
 *   - Each runway gets its OWN separate Binary Search Tree (RunwayBST).
 *   - Two flights on DIFFERENT runways (e.g., R1 and R2) NEVER conflict, even if
 *     they take off at the exact same minute!
 *   - Two flights on the SAME runway conflict if their [start, end) intervals overlap.
 */
public enum Runway {
    R1,
    R2,
    R3,
    R4,
    R5;

    /**
     * Parses a runway string such as "R1" or "r3" into the Runway enum.
     * Rejects anything outside R1..R5 with a clear message.
     */
    public static Runway fromString(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("runway is required");
        }
        try {
            return Runway.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("invalid runway: " + raw + " (expected R1-R5)");
        }
    }
}
