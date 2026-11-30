package airportchaos.system;

import airportchaos.algorithms.DisruptionAnalyzer;
import airportchaos.algorithms.MatrixOps;
import airportchaos.algorithms.SortingAlgorithms;
import airportchaos.model.Flight;
import airportchaos.model.Runway;
import airportchaos.model.Status;
import airportchaos.structures.FlightRegistry;
import airportchaos.structures.PerfectHashTable;
import airportchaos.structures.RunwayBST;
import airportchaos.util.Interval;
import airportchaos.util.TimeUtil;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * TEACHER'S OVERVIEW — SYSTEM ORCHESTRATOR & MODULE C: CRISIS RECOVERY ENGINE
 * ===========================================================================
 * Think of AirportSystem as the "Air Traffic Control Tower" that coordinates ALL of our
 * data structures so they NEVER get out of sync with each other!
 *
 * WHAT DATA STRUCTURES LIVE INSIDE THIS TOWER?
 *   1. ONE FlightRegistry (custom universal-hashing hash table keyed by flight_id):
 *        - Holds EVERY flight ever loaded or inserted (SCHEDULED, DELAYED, AND CANCELLED!).
 *        - Gives O(1) expected lookup by flight_id!
 *   2. FIVE RunwayBSTs (one custom unbalanced BST per runway R1..R5, keyed by (start_time, flight_id)):
 *        - Holds ONLY ACTIVE flights (SCHEDULED or DELAYED) on that specific runway!
 *        - CANCELLED flights are REMOVED from their RunwayBST so they free up the runway,
 *          while staying inside FlightRegistry so we still remember their cancelled status!
 *   3. ONE PerfectHashTable (two-level FKS static perfect hash for the 20 fixed crisis rule IDs).
 *
 * THE GOLDEN SYNCHRONIZATION INVARIANT (VERY LIKELY ORAL INTERVIEW QUESTION!):
 *   After EVERY single operation (LOAD, ADD, CANCEL, RESCHEDULE, RUNWAY_CLOSURE,
 *   EMERGENCY_INSERT, MASS_CANCEL):
 *     - Every SCHEDULED or DELAYED flight in FlightRegistry MUST appear in its runway's BST
 *       at its exact current (start_time, flight_id) key.
 *     - Every CANCELLED flight in FlightRegistry MUST NOT appear in ANY runway BST.
 *     - No two flights in the same runway BST may ever overlap!
 *   We even include a live verifyConsistency() checker to prove this invariant holds!
 *
 * MODULE C — DETERMINISTIC CRISIS RECOVERY RULE:
 *   When a runway closes during [closureStart, closureEnd):
 *     1. Find all flights on that runway whose [start, end) INTERSECTS [closureStart, closureEnd).
 *     2. Sort affected flights deterministically by:
 *            (priority ASC, originalStartTime ASC, flightId ASC)
 *        (using our own Merge Sort — no library sort!).
 *     3. Remove ALL affected flights from that runway's BST FIRST (because none of them
 *        may stay inside the closed window, and an affected flight ending at 11:03 must not
 *        falsely block a higher-priority affected flight from taking [11:00, 11:05)!).
 *     4. For each affected flight in sorted order:
 *          - Preserve its exact duration (end - start; never hardcoded!).
 *          - Try candidateStart = closureEnd, closureEnd + 5 min, closureEnd + 10 min, ...
 *            on its ORIGINAL runway, stopping if (candidateStart - originalStart) > 120 min.
 *          - If a conflict-free slot is found -> reschedule it, mark DELAYED, re-insert in BST!
 *          - Otherwise -> mark CANCELLED (stays in FlightRegistry, NOT in BST)!
 *     5. NEVER move an unaffected flight!
 */
public class AirportSystem {

    /** Maximum allowed delay from a flight's ORIGINAL start time during crisis recovery (minutes). */
    public static final long MAX_RECOVERY_DELAY_MINUTES = 120L;

    /** Step size (minutes) used when searching for the earliest conflict-free later slot. */
    public static final long RECOVERY_INCREMENT_MINUTES = 5L;

    /** Expected CSV header columns (Section 2). */
    private static final String EXPECTED_HEADER =
            "flight_id,airline,origin,destination,runway,start_time,end_time,priority,status";

    private FlightRegistry registry;
    private Map<Runway, RunwayBST> runways;
    private final PerfectHashTable crisisRules;
    private Path lastLoadedPath;

    /**
     * Deterministic crisis processing order (Section 3C):
     *   1. priority ascending (1 before 2 before 3)
     *   2. original start_time ascending
     *   3. lexicographic case-sensitive flight_id ascending
     */
    private static final Comparator<Flight> CRISIS_ORDER = (a, b) -> {
        int byPriority = Integer.compare(a.getPriority(), b.getPriority());
        if (byPriority != 0) return byPriority;
        int byOrigStart = a.getOriginalStartTime().compareTo(b.getOriginalStartTime());
        if (byOrigStart != 0) return byOrigStart;
        return a.getFlightId().compareTo(b.getFlightId());
    };

    public AirportSystem() {
        this.registry = new FlightRegistry();
        this.runways = createEmptyRunways();
        this.crisisRules = PerfectHashTable.buildOfficial();
    }

    private static Map<Runway, RunwayBST> createEmptyRunways() {
        Map<Runway, RunwayBST> map = new EnumMap<>(Runway.class);
        for (Runway runway : Runway.values()) {
            map.put(runway, new RunwayBST());
        }
        return map;
    }

    public FlightRegistry getRegistry() {
        return registry;
    }

    public RunwayBST getRunwayTree(Runway runway) {
        Objects.requireNonNull(runway, "runway");
        return runways.get(runway);
    }

    public PerfectHashTable getCrisisRules() {
        return crisisRules;
    }

    public Path getLastLoadedPath() {
        return lastLoadedPath;
    }

    // =========================================================================
    // 1. LOAD CSV (RESETS ALL STATE CLEANLY!)
    // =========================================================================

    /**
     * Loads a flight CSV file from disk, completely resetting the registry and all 5
     * runway BSTs to a fresh state.
     *
     * Teacher note on transactional loading:
     *   We load into BRAND-NEW temporary structures first! If any line in the CSV has a
     *   malformed timestamp, duplicate flight_id, invalid runway, or overlapping schedule,
     *   we throw a clear error with the exact line number and DO NOT corrupt the previous state!
     *   Only once the entire CSV validates cleanly do we swap the new structures into place.
     *
     * Returns the number of flights successfully loaded.
     */
    public int load(Path csvPath) {
        Objects.requireNonNull(csvPath, "csvPath");
        if (!Files.exists(csvPath)) {
            throw new IllegalArgumentException("CSV file not found: " + csvPath);
        }

        FlightRegistry freshRegistry = new FlightRegistry();
        Map<Runway, RunwayBST> freshRunways = createEmptyRunways();
        int loadedCount = 0;

        try (BufferedReader reader = Files.newBufferedReader(csvPath, StandardCharsets.UTF_8)) {
            String headerLine = reader.readLine();
            if (headerLine == null) {
                throw new IllegalArgumentException("CSV file is empty: " + csvPath);
            }
            // Strip optional UTF-8 BOM if present on Windows-saved CSV files.
            String cleanedHeader = headerLine.replace("\uFEFF", "").trim();
            if (!cleanedHeader.equals(EXPECTED_HEADER)) {
                throw new IllegalArgumentException(
                        "Invalid CSV header. Expected: " + EXPECTED_HEADER
                                + " | Found: " + cleanedHeader);
            }

            String line;
            int lineNumber = 1;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                if (line.isBlank()) {
                    continue; // Safely ignore trailing empty lines.
                }

                // Split preserving trailing empty fields (-1) so missing columns are caught!
                String[] cols = line.split(",", -1);
                Flight flight;
                try {
                    flight = Flight.fromCsvRow(cols);
                } catch (IllegalArgumentException ex) {
                    throw new IllegalArgumentException(
                            "CSV error on line " + lineNumber + ": " + ex.getMessage(), ex);
                }

                // Step A: Insert into fresh FlightRegistry (rejects duplicate flight_ids!).
                try {
                    freshRegistry.insert(flight);
                } catch (IllegalArgumentException ex) {
                    throw new IllegalArgumentException(
                            "CSV error on line " + lineNumber + ": " + ex.getMessage(), ex);
                }

                // Step B: If flight is active (not CANCELLED), insert into its RunwayBST
                //         after verifying no overlap with already-loaded flights on that runway!
                if (flight.getStatus() != Status.CANCELLED) {
                    RunwayBST tree = freshRunways.get(flight.getRunway());
                    Flight conflict = tree.findConflict(flight.getStartTime(), flight.getEndTime());
                    if (conflict != null) {
                        throw new IllegalArgumentException(
                                "CSV error on line " + lineNumber + ": flight " + flight.getFlightId()
                                        + " conflicts on " + flight.getRunway()
                                        + " with " + conflict.getFlightId());
                    }
                    tree.insert(flight);
                }
                loadedCount++;
            }
        } catch (IOException ex) {
            throw new IllegalArgumentException("Failed to read CSV file " + csvPath + ": " + ex.getMessage(), ex);
        }

        // Commit the fresh state atomically (completely resets any prior scenario state!).
        this.registry = freshRegistry;
        this.runways = freshRunways;
        this.lastLoadedPath = csvPath;
        return loadedCount;
    }

    // =========================================================================
    // 2. CORE OPERATIONS: FIND, ADD, CANCEL, RESCHEDULE, CHECK_CONFLICT
    // =========================================================================

    /** O(1) expected lookup by case-sensitive flight_id via FlightRegistry. */
    public Flight find(String flightId) {
        return registry.find(flightId);
    }

    /** Returns active flights on a single runway in chronological inorder (O(n_r)). */
    public List<Flight> listRunway(Runway runway) {
        Objects.requireNonNull(runway, "runway");
        return runways.get(runway).inorder();
    }

    /**
     * Adds a brand-new flight to BOTH FlightRegistry and its RunwayBST.
     * Rejects duplicate flight_ids AND overlapping intervals (leaving both structures untouched!).
     */
    public void add(Flight flight) {
        Objects.requireNonNull(flight, "flight");

        // Guard 1: Duplicate ID check in O(1) expected time (peek avoids polluting lookup metrics).
        if (registry.peek(flight.getFlightId()) != null) {
            throw new IllegalArgumentException(
                    "Cannot ADD: duplicate flight_id '" + flight.getFlightId() + "' already exists in registry.");
        }

        // Guard 2: Conflict check on the target runway in O(h) time (if active).
        RunwayBST tree = runways.get(flight.getRunway());
        if (flight.getStatus() != Status.CANCELLED) {
            Flight conflict = tree.findConflict(flight.getStartTime(), flight.getEndTime());
            if (conflict != null) {
                List<Flight> allConflicts = tree.findAllConflicts(flight.getStartTime(), flight.getEndTime());
                throw new IllegalArgumentException(
                        "Cannot ADD " + flight.getFlightId() + " on " + flight.getRunway()
                                + " [" + TimeUtil.format(flight.getStartTime()) + ", "
                                + TimeUtil.format(flight.getEndTime()) + "): conflicts with "
                                + formatFlightIds(allConflicts));
            }
        }

        // Both guards passed -> update BOTH structures together!
        registry.insert(flight);
        if (flight.getStatus() != Status.CANCELLED) {
            tree.insert(flight);
        }
    }

    /**
     * Cancels a flight by ID:
     *   - Removes it from its active RunwayBST (freeing the runway slot!).
     *   - Updates its status to CANCELLED.
     *   - RETAINS its record in FlightRegistry (per Section 3C & 4!).
     */
    public Flight cancel(String flightId) {
        Flight flight = registry.find(flightId);
        if (flight == null) {
            throw new IllegalArgumentException("Cannot CANCEL: flight_id '" + flightId + "' not found.");
        }
        if (flight.getStatus() == Status.CANCELLED) {
            return flight; // Already cancelled — idempotent, BST already does not contain it.
        }

        RunwayBST tree = runways.get(flight.getRunway());
        Flight removed = tree.delete(flight.getStartTime(), flight.getFlightId());
        if (removed == null) {
            throw new IllegalStateException(
                    "Synchronization error: active flight " + flightId + " was missing from " + flight.getRunway() + " BST");
        }
        flight.setStatus(Status.CANCELLED);
        return flight;
    }

    /**
     * Reschedules an active flight to a new runway and/or new [newStart, newEnd) interval.
     *
     * Teacher note on ATOMIC ROLLBACK:
     *   Why do we remove the flight from its old BST BEFORE checking conflicts?
     *   Imagine flight AA100 is at [09:00, 09:05) on R1 and you reschedule it to [09:02, 09:07)
     *   on R1! If AA100 were still inside R1's BST, it would falsely conflict with ITSELF!
     *   So we temporarily remove AA100, check conflicts on the target runway, and IF there
     *   is a conflict with some OTHER flight, we immediately RE-INSERT AA100 back into its
     *   old slot (rollback!) so nothing is ever lost or corrupted!
     */
    public Flight reschedule(
            String flightId,
            Runway targetRunway,
            LocalDateTime newStart,
            LocalDateTime newEnd) {
        Objects.requireNonNull(targetRunway, "targetRunway");
        Interval.requireValid(newStart, newEnd);

        Flight flight = registry.find(flightId);
        if (flight == null) {
            throw new IllegalArgumentException("Cannot RESCHEDULE: flight_id '" + flightId + "' not found.");
        }
        if (flight.getStatus() == Status.CANCELLED) {
            throw new IllegalArgumentException(
                    "Cannot RESCHEDULE: flight '" + flightId + "' is CANCELLED.");
        }

        Runway oldRunway = flight.getRunway();
        LocalDateTime oldStart = flight.getStartTime();
        RunwayBST oldTree = runways.get(oldRunway);
        RunwayBST targetTree = runways.get(targetRunway);

        // Step 1: Temporarily remove from old BST.
        Flight removed = oldTree.delete(oldStart, flight.getFlightId());
        if (removed == null) {
            throw new IllegalStateException("Synchronization error: active flight missing from BST: " + flightId);
        }

        // Step 2: Check for conflict on target runway.
        Flight conflict = targetTree.findConflict(newStart, newEnd);
        if (conflict != null) {
            List<Flight> allConflicts = targetTree.findAllConflicts(newStart, newEnd);
            // Step 2b: ROLLBACK — restore flight into its original BST position!
            oldTree.insert(flight);
            throw new IllegalArgumentException(
                    "Cannot RESCHEDULE " + flightId + " to " + targetRunway
                            + " [" + TimeUtil.format(newStart) + ", " + TimeUtil.format(newEnd)
                            + "): conflicts with " + formatFlightIds(allConflicts));
        }

        // Step 3: Conflict-free! Mutate the Flight object and insert into target BST.
        flight.setRunway(targetRunway);
        flight.reschedule(newStart, newEnd);
        flight.setStatus(Status.DELAYED);
        targetTree.insert(flight);
        return flight;
    }

    /** Result object for CHECK_CONFLICT (includes BST predecessor/successor TRACE info!). */
    public static final class ConflictCheckReport {
        public final Runway runway;
        public final LocalDateTime start;
        public final LocalDateTime end;
        public final boolean hasConflict;
        public final Flight primaryConflict;
        public final List<Flight> allConflicts;
        public final String bstTrace;

        public ConflictCheckReport(
                Runway runway,
                LocalDateTime start,
                LocalDateTime end,
                Flight primaryConflict,
                List<Flight> allConflicts,
                String bstTrace) {
            this.runway = runway;
            this.start = start;
            this.end = end;
            this.hasConflict = primaryConflict != null;
            this.primaryConflict = primaryConflict;
            this.allConflicts = allConflicts;
            this.bstTrace = bstTrace;
        }
    }

    /**
     * Checks whether [start, end) conflicts with any active flight on 'runway', using the
     * O(h) predecessor/successor check on that runway's BST.
     */
    public ConflictCheckReport checkConflict(Runway runway, LocalDateTime start, LocalDateTime end) {
        Objects.requireNonNull(runway, "runway");
        Interval.requireValid(start, end);
        RunwayBST tree = runways.get(runway);
        Flight primary = tree.findConflict(start, end);
        String trace = tree.formatLastConflictTrace();
        List<Flight> all = (primary == null) ? List.of() : tree.findAllConflicts(start, end);
        return new ConflictCheckReport(runway, start, end, primary, all, trace);
    }

    // =========================================================================
    // 3. SCENARIO A: RUNWAY_CLOSURE (DETERMINISTIC CRISIS RECOVERY)
    // =========================================================================

    /** One per-flight outcome row recorded during RUNWAY_CLOSURE. */
    public static final class RecoveryOutcome {
        public final String flightId;
        public final int priority;
        public final LocalDateTime oldStart;
        public final LocalDateTime oldEnd;
        public final LocalDateTime newStart; // null if CANCELLED
        public final LocalDateTime newEnd;   // null if CANCELLED
        public final Status finalStatus;
        public final long delayMinutes;

        public RecoveryOutcome(
                String flightId,
                int priority,
                LocalDateTime oldStart,
                LocalDateTime oldEnd,
                LocalDateTime newStart,
                LocalDateTime newEnd,
                Status finalStatus,
                long delayMinutes) {
            this.flightId = flightId;
            this.priority = priority;
            this.oldStart = oldStart;
            this.oldEnd = oldEnd;
            this.newStart = newStart;
            this.newEnd = newEnd;
            this.finalStatus = finalStatus;
            this.delayMinutes = delayMinutes;
        }
    }

    /** Full report returned by Scenario A (RUNWAY_CLOSURE). */
    public static final class ClosureReport {
        public final Runway runway;
        public final LocalDateTime closureStart;
        public final LocalDateTime closureEnd;
        public final List<RecoveryOutcome> outcomes;
        public final int affectedCount;
        public final int delayedCount;
        public final int cancelledCount;
        public final long totalDelayMinutes;

        public ClosureReport(
                Runway runway,
                LocalDateTime closureStart,
                LocalDateTime closureEnd,
                List<RecoveryOutcome> outcomes,
                int delayedCount,
                int cancelledCount,
                long totalDelayMinutes) {
            this.runway = runway;
            this.closureStart = closureStart;
            this.closureEnd = closureEnd;
            this.outcomes = outcomes;
            this.affectedCount = outcomes.size();
            this.delayedCount = delayedCount;
            this.cancelledCount = cancelledCount;
            this.totalDelayMinutes = totalDelayMinutes;
        }

        public String formatReport() {
            StringBuilder sb = new StringBuilder();
            sb.append(String.format("=== Crisis Report: RUNWAY_CLOSURE %s [%s, %s) ===%n",
                    runway, TimeUtil.format(closureStart), TimeUtil.format(closureEnd)));
            if (outcomes.isEmpty()) {
                sb.append("No flights on ").append(runway).append(" intersect the closure window.\n");
            } else {
                sb.append(String.format("%-9s %-3s %-38s %-38s %-10s %s%n",
                        "FlightID", "Pri", "Old Slot", "New Slot", "Status", "Delay"));
                sb.append("-".repeat(108)).append("\n");
                for (RecoveryOutcome o : outcomes) {
                    String oldSlot = "[" + TimeUtil.format(o.oldStart) + ", " + TimeUtil.format(o.oldEnd) + ")";
                    String newSlot = (o.newStart == null)
                            ? "N/A (removed from BST)"
                            : "[" + TimeUtil.format(o.newStart) + ", " + TimeUtil.format(o.newEnd) + ")";
                    String delayStr = (o.finalStatus == Status.DELAYED) ? (o.delayMinutes + " min") : "-";
                    sb.append(String.format("%-9s P%-2d %-38s %-38s %-10s %s%n",
                            o.flightId, o.priority, oldSlot, newSlot, o.finalStatus, delayStr));
                }
            }
            sb.append("-".repeat(108)).append("\n");
            sb.append(String.format(
                    "TOTALS | Affected: %d | Delayed: %d | Cancelled: %d | Total Delay Minutes: %d%n",
                    affectedCount, delayedCount, cancelledCount, totalDelayMinutes));
            sb.append("Policy : Deterministic greedy heuristic (priority -> orig_start -> flight_id; +5m steps; max 120m delay; unaffected flights untouched).");
            return sb.toString();
        }
    }

    /**
     * Executes Scenario A: closes 'runway' during [closureStart, closureEnd).
     * Only active flights on 'runway' whose occupancy intersects [closureStart, closureEnd)
     * are affected; all other runways and unaffected flights stay completely untouched!
     */
    public ClosureReport runwayClosure(
            Runway runway,
            LocalDateTime closureStart,
            LocalDateTime closureEnd) {
        Objects.requireNonNull(runway, "runway");
        Interval.requireValid(closureStart, closureEnd);

        RunwayBST tree = runways.get(runway);

        // Step 1: Find ALL active flights on this runway intersecting [closureStart, closureEnd).
        // Uses O(h + k) predecessor + rangeSearch (catches flights starting before closureStart
        // whose end_time spills into the closure window, such as F910078 [08:59, 09:04)!).
        List<Flight> rawAffected = tree.findIntersecting(closureStart, closureEnd);

        // Step 2: Sort affected flights by deterministic priority rule using our own Merge Sort!
        List<Flight> affected = SortingAlgorithms.mergeSort(rawAffected, CRISIS_ORDER);

        // Step 3: Remove ALL affected flights from this runway's BST BEFORE rescheduling!
        // Teacher explanation: None of the affected flights can legally remain in the closed
        // window. Removing all of them first ensures an affected lower-priority flight that
        // overlapped the end of the closure (like B610095 [10:58, 11:03)) does NOT block a
        // higher-priority affected flight (like BA10079, P1, 09:06) from claiming [11:00, 11:05)!
        for (Flight f : affected) {
            Flight deleted = tree.delete(f.getStartTime(), f.getFlightId());
            if (deleted == null) {
                throw new IllegalStateException("Affected flight missing from BST: " + f.getFlightId());
            }
        }

        // Step 4: Greedily try to reschedule each affected flight in sorted priority order.
        List<RecoveryOutcome> outcomes = new ArrayList<>(affected.size());
        int delayedCount = 0;
        int cancelledCount = 0;
        long totalDelayMinutes = 0L;

        for (Flight f : affected) {
            LocalDateTime oldStart = f.getStartTime();
            LocalDateTime oldEnd = f.getEndTime();
            // ALWAYS compute duration from the flight itself — NEVER hardcode 5 minutes!
            long duration = f.durationMinutes();

            // Earliest candidate start is at or after closureEnd (and never earlier than originalStart).
            LocalDateTime candidateStart = closureEnd.isBefore(f.getOriginalStartTime())
                    ? f.getOriginalStartTime()
                    : closureEnd;

            boolean rescheduled = false;
            while (TimeUtil.minutesBetween(f.getOriginalStartTime(), candidateStart) <= MAX_RECOVERY_DELAY_MINUTES) {
                LocalDateTime candidateEnd = TimeUtil.plusMinutes(candidateStart, duration);
                // Check conflict on the ORIGINAL runway using O(h) BST predecessor/successor!
                if (!tree.hasConflict(candidateStart, candidateEnd)) {
                    f.reschedule(candidateStart, candidateEnd);
                    f.setStatus(Status.DELAYED);
                    tree.insert(f);

                    long delay = TimeUtil.minutesBetween(f.getOriginalStartTime(), candidateStart);
                    delayedCount++;
                    totalDelayMinutes += delay;
                    outcomes.add(new RecoveryOutcome(
                            f.getFlightId(), f.getPriority(),
                            oldStart, oldEnd,
                            candidateStart, candidateEnd,
                            Status.DELAYED, delay));
                    rescheduled = true;
                    break;
                }
                // Advance in 5-minute increments as specified in Section 3C.
                candidateStart = TimeUtil.plusMinutes(candidateStart, RECOVERY_INCREMENT_MINUTES);
            }

            if (!rescheduled) {
                // Exceeded 120-minute max delay without finding a free slot -> CANCEL!
                // Flight stays in FlightRegistry with status CANCELLED, NOT in the runway BST.
                f.setStatus(Status.CANCELLED);
                cancelledCount++;
                outcomes.add(new RecoveryOutcome(
                        f.getFlightId(), f.getPriority(),
                        oldStart, oldEnd,
                        null, null,
                        Status.CANCELLED, 0L));
            }
        }

        return new ClosureReport(
                runway, closureStart, closureEnd,
                outcomes, delayedCount, cancelledCount, totalDelayMinutes);
    }

    // =========================================================================
    // 4. SCENARIO B: EMERGENCY_INSERT (CONFLICT REPORT + EARLIEST LATER SLOT)
    // =========================================================================

    /** Step-1 inspection result before deciding whether to commit the offered later slot. */
    public static final class EmergencyProposal {
        public final Flight proposedFlight;
        public final boolean conflicted;
        public final List<Flight> conflictingFlights;
        public final LocalDateTime offeredStart;
        public final LocalDateTime offeredEnd;
        public final long delayMinutes;
        public final String bstTrace;

        public EmergencyProposal(
                Flight proposedFlight,
                boolean conflicted,
                List<Flight> conflictingFlights,
                LocalDateTime offeredStart,
                LocalDateTime offeredEnd,
                long delayMinutes,
                String bstTrace) {
            this.proposedFlight = proposedFlight;
            this.conflicted = conflicted;
            this.conflictingFlights = conflictingFlights;
            this.offeredStart = offeredStart;
            this.offeredEnd = offeredEnd;
            this.delayMinutes = delayMinutes;
            this.bstTrace = bstTrace;
        }
    }

    /** Final crisis report for Scenario B (EMERGENCY_INSERT). */
    public static final class EmergencyReport {
        public final EmergencyProposal proposal;
        public final boolean inserted;
        public final Status finalStatus;

        public EmergencyReport(EmergencyProposal proposal, boolean inserted, Status finalStatus) {
            this.proposal = proposal;
            this.inserted = inserted;
            this.finalStatus = finalStatus;
        }

        public String formatReport() {
            Flight f = proposal.proposedFlight;
            StringBuilder sb = new StringBuilder();
            sb.append(String.format("=== Crisis Report: EMERGENCY_INSERT %s on %s ===%n",
                    f.getFlightId(), f.getRunway()));
            sb.append(String.format("Flight details : %s (%s %s->%s, P%d, duration=%d min)%n",
                    f.getFlightId(), f.getAirline(), f.getOrigin(), f.getDestination(),
                    f.getPriority(), f.originalDurationMinutes()));
            sb.append(String.format("Requested slot : [%s, %s)%n",
                    TimeUtil.format(f.getOriginalStartTime()), TimeUtil.format(f.getOriginalEndTime())));
            if (!proposal.conflicted) {
                sb.append("Conflict check : NO CONFLICT! Requested slot is free.\n");
                sb.append(String.format("Action         : INSERTED at [%s, %s) | Status: %s | Delay: 0 min%n",
                        TimeUtil.format(proposal.offeredStart), TimeUtil.format(proposal.offeredEnd),
                        finalStatus));
            } else {
                sb.append("Conflict check : CONFLICT DETECTED with flight(s): ")
                        .append(formatFlightIdsWithSlots(proposal.conflictingFlights)).append("\n");
                sb.append(String.format("Earliest later : [%s, %s) (+5m increments, delay=%d min, 0 existing flights moved)%n",
                        TimeUtil.format(proposal.offeredStart), TimeUtil.format(proposal.offeredEnd),
                        proposal.delayMinutes));
                if (inserted) {
                    sb.append(String.format("Action         : ACCEPTED & INSERTED (conflict-free) at [%s, %s) | Status: %s%n",
                            TimeUtil.format(proposal.offeredStart), TimeUtil.format(proposal.offeredEnd),
                            finalStatus));
                } else {
                    sb.append("Action         : DECLINED — flight was NOT inserted (registry and BST unchanged).\n");
                }
            }
            sb.append(String.format("TOTALS | Affected/Added: %d | Conflicts found: %d | Existing flights moved: 0 | Delay: %d min",
                    inserted ? 1 : 0, proposal.conflictingFlights.size(), inserted ? proposal.delayMinutes : 0));
            return sb.toString();
        }
    }

    /**
     * Step 1 of Scenario B: Creates the emergency Flight, checks for conflicts on its runway
     * WITHOUT silently moving any existing flights, and if conflicted computes the earliest
     * feasible later slot in 5-minute increments!
     */
    public EmergencyProposal inspectEmergencyInsert(
            String flightId,
            String airline,
            String origin,
            String destination,
            Runway runway,
            LocalDateTime start,
            LocalDateTime end,
            int priority) {
        Flight emergency = new Flight(
                flightId, airline, origin, destination, runway, start, end, priority, Status.SCHEDULED);

        if (registry.peek(emergency.getFlightId()) != null) {
            throw new IllegalArgumentException(
                    "Cannot EMERGENCY_INSERT: duplicate flight_id '" + emergency.getFlightId() + "' already exists.");
        }

        RunwayBST tree = runways.get(runway);
        Flight primary = tree.findConflict(start, end);
        String bstTrace = tree.formatLastConflictTrace();

        if (primary == null) {
            return new EmergencyProposal(emergency, false, List.of(), start, end, 0L, bstTrace);
        }

        List<Flight> conflicts = tree.findAllConflicts(start, end);

        // Search forward in 5-minute increments preserving the emergency flight's exact duration,
        // NEVER moving any existing flight!
        long duration = emergency.durationMinutes();
        LocalDateTime candidateStart = TimeUtil.plusMinutes(start, RECOVERY_INCREMENT_MINUTES);
        while (true) {
            LocalDateTime candidateEnd = TimeUtil.plusMinutes(candidateStart, duration);
            if (!tree.hasConflict(candidateStart, candidateEnd)) {
                long delay = TimeUtil.minutesBetween(start, candidateStart);
                return new EmergencyProposal(
                        emergency, true, conflicts, candidateStart, candidateEnd, delay, bstTrace);
            }
            candidateStart = TimeUtil.plusMinutes(candidateStart, RECOVERY_INCREMENT_MINUTES);
        }
    }

    /**
     * Step 2 of Scenario B: Inserts the emergency flight ONLY when the chosen slot is
     * verified conflict-free (and accepted if a later alternative slot was offered).
     */
    public EmergencyReport commitEmergencyInsert(EmergencyProposal proposal, boolean acceptAlternative) {
        Objects.requireNonNull(proposal, "proposal");
        Flight flight = proposal.proposedFlight;
        RunwayBST tree = runways.get(flight.getRunway());

        if (!proposal.conflicted) {
            // Double-check conflict-free right before inserting.
            if (tree.hasConflict(flight.getStartTime(), flight.getEndTime())) {
                throw new IllegalStateException("Slot became conflicted before commit!");
            }
            registry.insert(flight);
            tree.insert(flight);
            return new EmergencyReport(proposal, true, Status.SCHEDULED);
        }

        if (!acceptAlternative) {
            // User declined the offered later slot — do NOT insert!
            return new EmergencyReport(proposal, false, null);
        }

        // Verify the offered slot is strictly conflict-free before inserting!
        if (tree.hasConflict(proposal.offeredStart, proposal.offeredEnd)) {
            throw new IllegalStateException("Offered slot is not conflict-free!");
        }
        flight.reschedule(proposal.offeredStart, proposal.offeredEnd);
        flight.setStatus(Status.DELAYED);
        registry.insert(flight);
        tree.insert(flight);
        return new EmergencyReport(proposal, true, Status.DELAYED);
    }

    /** Convenience one-step call used by batch mode and automated tests. */
    public EmergencyReport emergencyInsert(
            String flightId,
            String airline,
            String origin,
            String destination,
            Runway runway,
            LocalDateTime start,
            LocalDateTime end,
            int priority,
            boolean acceptAlternative) {
        EmergencyProposal proposal = inspectEmergencyInsert(
                flightId, airline, origin, destination, runway, start, end, priority);
        return commitEmergencyInsert(proposal, acceptAlternative);
    }

    // =========================================================================
    // 5. SCENARIO C: MASS_CANCEL (START TIME IN [windowStart, windowEnd), ALL RUNWAYS)
    // =========================================================================

    /** Full report returned by Scenario C (MASS_CANCEL). */
    public static final class MassCancelReport {
        public final LocalDateTime windowStart;
        public final LocalDateTime windowEnd;
        public final List<Flight> cancelledFlights;
        public final Map<Runway, Integer> cancelledPerRunway;

        public MassCancelReport(
                LocalDateTime windowStart,
                LocalDateTime windowEnd,
                List<Flight> cancelledFlights,
                Map<Runway, Integer> cancelledPerRunway) {
            this.windowStart = windowStart;
            this.windowEnd = windowEnd;
            this.cancelledFlights = cancelledFlights;
            this.cancelledPerRunway = cancelledPerRunway;
        }

        public int totalCancelled() {
            return cancelledFlights.size();
        }

        public String formatReport() {
            StringBuilder sb = new StringBuilder();
            sb.append(String.format("=== Crisis Report: MASS_CANCEL [%s, %s) across ALL runways ===%n",
                    TimeUtil.format(windowStart), TimeUtil.format(windowEnd)));
            if (cancelledFlights.isEmpty()) {
                sb.append("No active flights had START time in the specified window.\n");
            } else {
                sb.append(String.format("%-9s %-4s %-3s %-38s %-10s%n",
                        "FlightID", "Rwy", "Pri", "Old Slot", "New Status"));
                sb.append("-".repeat(70)).append("\n");
                for (Flight f : cancelledFlights) {
                    String slot = "[" + TimeUtil.format(f.getStartTime()) + ", " + TimeUtil.format(f.getEndTime()) + ")";
                    sb.append(String.format("%-9s %-4s P%-2d %-38s %-10s%n",
                            f.getFlightId(), f.getRunway(), f.getPriority(), slot, f.getStatus()));
                }
            }
            sb.append("-".repeat(70)).append("\n");
            sb.append("Per-runway cancelled: ");
            boolean first = true;
            for (Runway r : Runway.values()) {
                if (!first) sb.append(", ");
                sb.append(r).append("=").append(cancelledPerRunway.getOrDefault(r, 0));
                first = false;
            }
            sb.append(String.format("%nTOTALS | Affected/Cancelled: %d | Delayed: 0 | Total Delay Minutes: 0%n",
                    totalCancelled()));
            sb.append("Sync   : All cancelled flights removed from active RunwayBSTs and retained as CANCELLED in FlightRegistry.");
            return sb.toString();
        }
    }

    /**
     * Executes Scenario C: cancels all currently active flights whose START time lies in
     * [windowStart, windowEnd) across ALL runways R1..R5.
     *
     * Notice the difference between Scenario A and Scenario C:
     *   - Scenario A (RUNWAY_CLOSURE): checks occupancy INTERSECTING [start, end) on ONE runway.
     *   - Scenario C (MASS_CANCEL)   : checks START TIME in [start, end) on ALL runways, which
     *     is an exact match for RunwayBST.rangeSearch(windowStart, windowEnd)!
     */
    public MassCancelReport massCancel(LocalDateTime windowStart, LocalDateTime windowEnd) {
        Interval.requireValid(windowStart, windowEnd);

        List<Flight> cancelled = new ArrayList<>();
        Map<Runway, Integer> perRunway = new EnumMap<>(Runway.class);

        for (Runway r : Runway.values()) {
            RunwayBST tree = runways.get(r);
            // O(h + k) time-range search for flights whose start_time is in [windowStart, windowEnd).
            List<Flight> matches = tree.rangeSearch(windowStart, windowEnd);
            for (Flight f : matches) {
                Flight deleted = tree.delete(f.getStartTime(), f.getFlightId());
                if (deleted == null) {
                    throw new IllegalStateException("Synchronization error during MASS_CANCEL: " + f.getFlightId());
                }
                f.setStatus(Status.CANCELLED);
                cancelled.add(f);
            }
            perRunway.put(r, matches.size());
        }

        // Order output chronologically (then flightId) for neat deterministic reporting.
        List<Flight> ordered = SortingAlgorithms.mergeSort(cancelled, (a, b) -> {
            int cmp = a.getStartTime().compareTo(b.getStartTime());
            if (cmp != 0) return cmp;
            return a.getFlightId().compareTo(b.getFlightId());
        });

        return new MassCancelReport(windowStart, windowEnd, ordered, perRunway);
    }

    // =========================================================================
    // 6. ANALYZE (MODULES E, F, G), STATS, & CONSISTENCY VERIFICATION
    // =========================================================================

    /**
     * Runs Modules E (Divide & Conquer disruption max-subarray), F (Classical vs Strassen
     * airport route matrix A x A), and G (Two-level FKS static perfect hashing)!
     */
    public String formatAnalyzeReport() {
        List<Flight> all = registry.allFlights();
        StringBuilder sb = new StringBuilder();
        DisruptionAnalyzer.DisruptionReport disReport = DisruptionAnalyzer.analyze(all);
        sb.append(disReport.formatReport()).append("\n\n");
        sb.append(MatrixOps.formatAirportMatrixReport(all)).append("\n\n");
        sb.append(crisisRules.formatReport());
        return sb.toString();
    }

    /** Result of verifying that FlightRegistry and all 5 RunwayBSTs are 100% synchronized. */
    public static final class ConsistencyReport {
        public final boolean consistent;
        public final String message;

        public ConsistencyReport(boolean consistent, String message) {
            this.consistent = consistent;
            this.message = message;
        }
    }

    /**
     * Exhaustively verifies that FlightRegistry and all 5 RunwayBSTs satisfy every
     * synchronization and conflict-free invariant!
     */
    public ConsistencyReport verifyConsistency() {
        List<Flight> all = registry.allFlights();
        int activeInRegistry = 0;

        for (Flight f : all) {
            if (f.getStatus() == Status.CANCELLED) {
                // Must NOT appear in ANY runway BST!
                for (Runway r : Runway.values()) {
                    if (runways.get(r).search(f.getStartTime(), f.getFlightId()) != null) {
                        return new ConsistencyReport(false,
                                "CANCELLED flight " + f.getFlightId() + " still found in " + r + " BST!");
                    }
                }
            } else {
                activeInRegistry++;
                Flight inTree = runways.get(f.getRunway()).search(f.getStartTime(), f.getFlightId());
                if (inTree != f) {
                    return new ConsistencyReport(false,
                            "Active flight " + f.getFlightId() + " missing from " + f.getRunway() + " BST!");
                }
            }
        }

        int totalInTrees = 0;
        for (Runway r : Runway.values()) {
            RunwayBST tree = runways.get(r);
            List<Flight> ordered = tree.inorder();
            if (ordered.size() != tree.size()) {
                return new ConsistencyReport(false, "BST size mismatch on " + r);
            }
            totalInTrees += ordered.size();

            // Check every flight in the tree exists in registry AND no two consecutive flights overlap!
            Flight prev = null;
            for (Flight curr : ordered) {
                Flight regMatch = registry.peek(curr.getFlightId());
                if (regMatch != curr) {
                    return new ConsistencyReport(false,
                            "BST flight " + curr.getFlightId() + " missing or mismatched in FlightRegistry!");
                }
                if (curr.getRunway() != r) {
                    return new ConsistencyReport(false,
                            "Flight " + curr.getFlightId() + " is in " + r + " BST but has runway=" + curr.getRunway());
                }
                if (curr.getStatus() == Status.CANCELLED) {
                    return new ConsistencyReport(false,
                            "CANCELLED flight " + curr.getFlightId() + " found in " + r + " BST!");
                }
                if (prev != null && Interval.overlaps(
                        prev.getStartTime(), prev.getEndTime(),
                        curr.getStartTime(), curr.getEndTime())) {
                    return new ConsistencyReport(false,
                            "Overlap violation on " + r + ": " + prev.getFlightId() + " and " + curr.getFlightId());
                }
                prev = curr;
            }
        }

        if (activeInRegistry != totalInTrees) {
            return new ConsistencyReport(false,
                    "Active count mismatch: registry=" + activeInRegistry + ", BSTs=" + totalInTrees);
        }

        return new ConsistencyReport(true,
                "OK (active in registry = " + activeInRegistry + " == sum of BST sizes; 0 overlaps; 0 cancelled in BSTs)");
    }

    /** Formats full STATS output (registry metrics, status breakdown, BST sizes/heights, sync check). */
    public String formatStats() {
        List<Flight> all = registry.allFlights();
        int scheduled = 0;
        int delayed = 0;
        int cancelled = 0;
        long totalDelay = 0L;
        for (Flight f : all) {
            switch (f.getStatus()) {
                case SCHEDULED -> scheduled++;
                case DELAYED -> {
                    delayed++;
                    totalDelay += f.delayMinutes();
                }
                case CANCELLED -> cancelled++;
            }
        }

        ConsistencyReport sync = verifyConsistency();

        StringBuilder sb = new StringBuilder();
        sb.append("=== Airport System Statistics ===\n");
        sb.append("Loaded CSV        : ").append(lastLoadedPath == null ? "(none)" : lastLoadedPath).append("\n");
        sb.append(String.format("Flights by status : Total=%d | SCHEDULED=%d | DELAYED=%d (delay=%d min) | CANCELLED=%d%n",
                all.size(), scheduled, delayed, totalDelay, cancelled));
        sb.append("\n--- FlightRegistry (Universal Hashing + Open Addressing) ---\n");
        sb.append(String.format("Parameters        : p=%d, a=%d, b=%d, m=%d (poly base=%d)%n",
                registry.getParamP(), registry.getParamA(), registry.getParamB(),
                registry.capacity(), FlightRegistry.STRING_BASE));
        sb.append(String.format("Size / Capacity   : %d / %d | Load factor=%.4f | Effective (w/ tombstones)=%.4f | Tombstones=%d%n",
                registry.size(), registry.capacity(), registry.loadFactor(),
                registry.effectiveLoadFactor(), registry.tombstoneCount()));
        sb.append(String.format("Probes & Rehashes : Insert probes=%d (avg %.2f) | Lookup probes=%d (avg %.2f) | Collisions=%d | Rehashes=%d%n",
                registry.getTotalInsertProbes(), registry.averageInsertProbes(),
                registry.getTotalLookupProbes(), registry.averageLookupProbes(),
                registry.getTotalCollisions(), registry.getRehashCount()));

        sb.append("\n--- Runway BSTs (Custom Unbalanced BST per Runway) ---\n");
        int totalBst = 0;
        for (Runway r : Runway.values()) {
            RunwayBST tree = runways.get(r);
            totalBst += tree.size();
            sb.append(String.format("  %s : active=%3d flights | BST height=%2d%n", r, tree.size(), tree.height()));
        }
        sb.append(String.format("  Total active in BSTs: %d%n", totalBst));
        sb.append("\n--- Consistency Check ---\n");
        sb.append("  ").append(sync.message);
        return sb.toString();
    }

    /** Convenience method matching the original skeleton signature (prints STATS to stdout). */
    public void stats() {
        System.out.println(formatStats());
    }

    private static String formatFlightIds(List<Flight> flights) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < flights.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(flights.get(i).getFlightId());
        }
        sb.append("]");
        return sb.toString();
    }

    private static String formatFlightIdsWithSlots(List<Flight> flights) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < flights.size(); i++) {
            if (i > 0) sb.append(", ");
            Flight f = flights.get(i);
            sb.append(f.getFlightId()).append(" [")
                    .append(TimeUtil.format(f.getStartTime())).append(", ")
                    .append(TimeUtil.format(f.getEndTime())).append(")");
        }
        return sb.toString();
    }
}
