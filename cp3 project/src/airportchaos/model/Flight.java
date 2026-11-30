package airportchaos.model;

import airportchaos.util.Interval;
import airportchaos.util.TimeUtil;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * TEACHER'S OVERVIEW:
 * ===================
 * Represents ONE single flight record matching the 9 columns of airport_flights.csv.
 *
 * Important design detail to notice (great for the interview!):
 *   Notice that a Flight stores TWO pairs of timestamps:
 *     1. originalStartTime / originalEndTime  (final — NEVER changes!)
 *     2. startTime / endTime                  (mutable — updated when rescheduled!)
 *
 *   WHY do we keep originalStartTime forever?
 *     - Rule 1 (Crisis Recovery): A flight can be delayed by at most 120 minutes from
 *       its ORIGINAL start time, and affected flights are ordered by ORIGINAL start time.
 *     - Rule 2 (Disruption Analysis - Module E): Each 5-minute bucket counts delayed or
 *       cancelled flights based on their ORIGINAL scheduled start time!
 *
 *   Also notice:
 *     - flightId is case-sensitive ("AA100" != "aa100") and unique in FlightRegistry.
 *     - Both FlightRegistry (hash table) and RunwayBST (tree) hold a reference to the
 *       SAME Flight object in memory, so they stay aligned — as long as whenever we
 *       change startTime or runway, we first DELETE the old key from the BST and
 *       re-INSERT the new key into the BST!
 */
public class Flight {
    private final String flightId;
    private final String airline;
    private final String origin;
    private final String destination;
    private Runway runway;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private final LocalDateTime originalStartTime;
    private final LocalDateTime originalEndTime;
    private final int priority;
    private Status status;

    public Flight(
            String flightId,
            String airline,
            String origin,
            String destination,
            Runway runway,
            LocalDateTime startTime,
            LocalDateTime endTime,
            int priority,
            Status status) {
        this.flightId = requireNonBlank(flightId, "flight_id");
        this.airline = requireNonBlank(airline, "airline");
        this.origin = requireNonBlank(origin, "origin");
        this.destination = requireNonBlank(destination, "destination");
        this.runway = Objects.requireNonNull(runway, "runway");
        Interval.requireValid(startTime, endTime);
        this.startTime = startTime;
        this.endTime = endTime;
        // Freeze the original scheduled times at creation so rescheduling never erases them.
        this.originalStartTime = startTime;
        this.originalEndTime = endTime;
        this.priority = requirePriority(priority);
        this.status = Objects.requireNonNull(status, "status");
    }

    /**
     * Factory method that parses one comma-separated CSV row (9 columns) into a Flight.
     * Validates every field (runway, timestamps, start < end, priority 1..3, status).
     */
    public static Flight fromCsvRow(String[] cols) {
        if (cols == null || cols.length != 9) {
            throw new IllegalArgumentException(
                    "CSV row must have exactly 9 columns: flight_id,airline,origin,destination,"
                            + "runway,start_time,end_time,priority,status");
        }
        int parsedPriority;
        try {
            parsedPriority = Integer.parseInt(cols[7].trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("invalid priority integer: " + cols[7]);
        }
        return new Flight(
                cols[0].trim(),
                cols[1].trim(),
                cols[2].trim(),
                cols[3].trim(),
                Runway.fromString(cols[4]),
                TimeUtil.parse(cols[5]),
                TimeUtil.parse(cols[6]),
                parsedPriority,
                Status.fromString(cols[8]));
    }

    public String getFlightId() {
        return flightId;
    }

    public String getAirline() {
        return airline;
    }

    public String getOrigin() {
        return origin;
    }

    public String getDestination() {
        return destination;
    }

    public Runway getRunway() {
        return runway;
    }

    public LocalDateTime getStartTime() {
        return startTime;
    }

    public LocalDateTime getEndTime() {
        return endTime;
    }

    /** Original scheduled start (never overwritten by reschedule). */
    public LocalDateTime getOriginalStartTime() {
        return originalStartTime;
    }

    /** Original scheduled end (never overwritten by reschedule). */
    public LocalDateTime getOriginalEndTime() {
        return originalEndTime;
    }

    /** Priority 1 = highest, 2 = medium, 3 = lowest. */
    public int getPriority() {
        return priority;
    }

    public Status getStatus() {
        return status;
    }

    /** Current occupancy length in minutes (end minus start — never hardcoded!). */
    public long durationMinutes() {
        return TimeUtil.durationMinutes(startTime, endTime);
    }

    /** Original occupancy length in minutes. */
    public long originalDurationMinutes() {
        return TimeUtil.durationMinutes(originalStartTime, originalEndTime);
    }

    /** Total delay from original start time to current start time (0 if not delayed). */
    public long delayMinutes() {
        if (status != Status.DELAYED) {
            return 0L;
        }
        return Math.max(0L, TimeUtil.minutesBetween(originalStartTime, startTime));
    }

    public void setStatus(Status status) {
        this.status = Objects.requireNonNull(status, "status");
    }

    public void setRunway(Runway runway) {
        this.runway = Objects.requireNonNull(runway, "runway");
    }

    /**
     * Updates the flight's current occupancy interval.
     * IMPORTANT: Because RunwayBST uses startTime as part of its sort key, the caller
     * MUST delete this flight from its RunwayBST BEFORE calling reschedule(), and then
     * re-insert it AFTER calling reschedule()!
     */
    public void reschedule(LocalDateTime newStart, LocalDateTime newEnd) {
        Interval.requireValid(newStart, newEnd);
        this.startTime = newStart;
        this.endTime = newEnd;
    }

    public boolean occupiesRunwayOverlap(LocalDateTime otherStart, LocalDateTime otherEnd) {
        return Interval.overlaps(startTime, endTime, otherStart, otherEnd);
    }

    @Override
    public String toString() {
        return flightId + " " + airline + " " + origin + "->" + destination
                + " " + runway
                + " [" + TimeUtil.format(startTime) + ", " + TimeUtil.format(endTime) + ")"
                + " P" + priority + " " + status;
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value;
    }

    private static int requirePriority(int priority) {
        if (priority < 1 || priority > 3) {
            throw new IllegalArgumentException("priority must be 1, 2, or 3 (got " + priority + ")");
        }
        return priority;
    }
}
