package airportchaos.cli;

import airportchaos.algorithms.SortingAlgorithms;
import airportchaos.benchmarks.BenchmarkSuite;
import airportchaos.model.Flight;
import airportchaos.model.Runway;
import airportchaos.model.Status;
import airportchaos.system.AirportSystem;
import airportchaos.util.TimeUtil;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * TEACHER'S OVERVIEW — SECTION 4: COMMAND PARSER & DISPATCHER (BATCH + INTERACTIVE)
 * =================================================================================
 * This class reads a single command string — for example:
 *     RUNWAY_CLOSURE R1 "2026-11-27 09:00" "2026-11-27 11:00"
 * splits it cleanly into tokens (keeping quoted timestamps together!), validates the
 * arguments, executes the matching AirportSystem / algorithm operation, and prints
 * clear results (plus optional TRACE details for the oral interview!).
 *
 * SUPPORTED COMMANDS (ALL 15 REQUIRED BY SECTION 4 + TRACE / HELP):
 *   LOAD <csv_path>
 *   LIST_RUNWAY <R1..R5>
 *   FIND <flight_id>
 *   ADD <flight_id> <airline> <origin> <dest> <runway> "<start>" "<end>" <priority>
 *   CANCEL <flight_id>
 *   RESCHEDULE <flight_id> [<new_runway>] "<new_start>" "<new_end>"
 *   CHECK_CONFLICT <runway> "<start>" "<end>"
 *   RUNWAY_CLOSURE <runway> "<start>" "<end>"
 *   EMERGENCY_INSERT <flight_id> <airline> <origin> <dest> <runway> "<start>" "<end>" <priority> [ACCEPT|DECLINE]
 *   MASS_CANCEL "<start>" "<end>"
 *   SORT_PRIORITY [SHOW <count>]
 *   SORT_ID [SHOW <count>]
 *   ANALYZE
 *   BENCHMARK
 *   STATS
 *   TRACE <ON|OFF>
 *   HELP
 */
public class CommandRunner {
    private final AirportSystem system;
    private boolean trace;

    /**
     * Optional confirmation callback used ONLY in interactive mode when EMERGENCY_INSERT
     * hits a conflict and offers a later slot. In batch mode this is null (auto-accepts
     * unless DECLINE is explicitly passed in the command).
     */
    private Predicate<String> interactiveConfirmer;

    public CommandRunner(AirportSystem system) {
        this.system = system;
    }

    public void setTrace(boolean trace) {
        this.trace = trace;
    }

    public boolean isTrace() {
        return trace;
    }

    public void setInteractiveConfirmer(Predicate<String> interactiveConfirmer) {
        this.interactiveConfirmer = interactiveConfirmer;
    }

    public AirportSystem getSystem() {
        return system;
    }

    /**
     * Parses and executes one command line.
     * Displays meaningful error messages for invalid input without crashing the session!
     */
    public void execute(String line) {
        if (line == null) {
            return;
        }
        String trimmed = line.trim();
        // Skip empty lines and comment lines starting with '#' (handy in batch scripts!).
        if (trimmed.isEmpty() || trimmed.startsWith("#")) {
            return;
        }

        List<String> tokens;
        try {
            tokens = tokenize(trimmed);
        } catch (IllegalArgumentException ex) {
            System.out.println("ERROR: " + ex.getMessage());
            return;
        }

        if (tokens.isEmpty()) {
            return;
        }

        String cmd = tokens.get(0).toUpperCase();
        try {
            switch (cmd) {
                case "LOAD" -> handleLoad(tokens);
                case "LIST_RUNWAY" -> handleListRunway(tokens);
                case "FIND" -> handleFind(tokens);
                case "ADD" -> handleAdd(tokens);
                case "CANCEL" -> handleCancel(tokens);
                case "RESCHEDULE" -> handleReschedule(tokens);
                case "CHECK_CONFLICT" -> handleCheckConflict(tokens);
                case "RUNWAY_CLOSURE" -> handleRunwayClosure(tokens);
                case "EMERGENCY_INSERT" -> handleEmergencyInsert(tokens);
                case "MASS_CANCEL" -> handleMassCancel(tokens);
                case "SORT_PRIORITY" -> handleSortPriority(tokens);
                case "SORT_ID" -> handleSortId(tokens);
                case "ANALYZE" -> handleAnalyze();
                case "BENCHMARK" -> handleBenchmark();
                case "STATS" -> handleStats();
                case "TRACE" -> handleTrace(tokens);
                case "HELP" -> printHelp();
                default -> System.out.println("ERROR: Unknown command '" + tokens.get(0)
                        + "'. Type HELP to see all supported commands.");
            }
        } catch (IllegalArgumentException | IllegalStateException ex) {
            System.out.println("ERROR: " + ex.getMessage());
        }
    }

    // =========================================================================
    // COMMAND HANDLERS
    // =========================================================================

    private void handleLoad(List<String> tokens) {
        if (tokens.size() != 2) {
            throw new IllegalArgumentException("Usage: LOAD <csv_path>");
        }
        Path path = Path.of(tokens.get(1));
        int count = system.load(path);
        System.out.println("Loaded " + count + " flights from " + path + " (state reset).");
        if (trace) {
            System.out.println(String.format(
                    "[TRACE Load] Registry m=%d, loadFactor=%.4f, rehashes=%d, collisions=%d",
                    system.getRegistry().capacity(),
                    system.getRegistry().loadFactor(),
                    system.getRegistry().getRehashCount(),
                    system.getRegistry().getTotalCollisions()));
        }
    }

    private void handleListRunway(List<String> tokens) {
        if (tokens.size() != 2) {
            throw new IllegalArgumentException("Usage: LIST_RUNWAY <R1..R5>");
        }
        Runway r = Runway.fromString(tokens.get(1));
        List<Flight> flights = system.listRunway(r);
        int h = system.getRunwayTree(r).height();
        System.out.println("=== Runway " + r + " Inorder Schedule (" + flights.size()
                + " active flights, BST height=" + h + ") ===");
        if (flights.isEmpty()) {
            System.out.println("  (no active flights)");
            return;
        }
        for (Flight f : flights) {
            System.out.println("  " + f);
        }
    }

    private void handleFind(List<String> tokens) {
        if (tokens.size() != 2) {
            throw new IllegalArgumentException("Usage: FIND <flight_id>");
        }
        String id = tokens.get(1);
        Flight f = system.find(id);
        if (f == null) {
            System.out.println("Flight not found: " + id);
        } else {
            System.out.println("FOUND: " + f
                    + " | origStart=" + TimeUtil.format(f.getOriginalStartTime())
                    + " | duration=" + f.durationMinutes() + "m"
                    + (f.getStatus() == Status.DELAYED ? " | delay=" + f.delayMinutes() + "m" : ""));
        }
        if (trace) {
            System.out.println(system.getRegistry().formatLastTrace());
        }
    }

    private void handleAdd(List<String> tokens) {
        if (tokens.size() != 9) {
            throw new IllegalArgumentException(
                    "Usage: ADD <flight_id> <airline> <origin> <dest> <runway> \"<start>\" \"<end>\" <priority>");
        }
        Flight flight = parseFlightArgs(tokens, 1);
        system.add(flight);
        System.out.println("ADDED: " + flight);
        if (trace) {
            System.out.println(system.getRegistry().formatLastTrace());
            System.out.println("[TRACE BST Insert path] " + system.getRunwayTree(flight.getRunway()).getLastTracePath());
        }
    }

    private void handleCancel(List<String> tokens) {
        if (tokens.size() != 2) {
            throw new IllegalArgumentException("Usage: CANCEL <flight_id>");
        }
        String id = tokens.get(1);
        Flight before = system.find(id);
        if (before == null) {
            if (trace) System.out.println(system.getRegistry().formatLastTrace());
            throw new IllegalArgumentException("Cannot CANCEL: flight_id '" + id + "' not found.");
        }
        if (before.getStatus() == Status.CANCELLED) {
            System.out.println("Flight " + id + " is already CANCELLED (retained in registry).");
            return;
        }
        Runway r = before.getRunway();
        Flight cancelled = system.cancel(id);
        System.out.println("CANCELLED: " + cancelled + " (removed from " + r + " BST, retained in registry).");
        if (trace) {
            System.out.println(system.getRegistry().formatLastTrace());
            System.out.println("[TRACE BST Delete path] " + system.getRunwayTree(r).getLastTracePath());
        }
    }

    private void handleReschedule(List<String> tokens) {
        // Supports BOTH:
        //   RESCHEDULE <flight_id> "<new_start>" "<new_end>"               (4 tokens -> same runway)
        //   RESCHEDULE <flight_id> <new_runway> "<new_start>" "<new_end>"  (5 tokens -> target runway)
        if (tokens.size() != 4 && tokens.size() != 5) {
            throw new IllegalArgumentException(
                    "Usage: RESCHEDULE <flight_id> [<new_runway>] \"<new_start>\" \"<new_end>\"");
        }
        String id = tokens.get(1);
        Flight existing = system.find(id);
        if (existing == null) {
            throw new IllegalArgumentException("Cannot RESCHEDULE: flight_id '" + id + "' not found.");
        }

        Runway targetRunway;
        LocalDateTime newStart;
        LocalDateTime newEnd;
        if (tokens.size() == 4) {
            targetRunway = existing.getRunway();
            newStart = TimeUtil.parse(tokens.get(2));
            newEnd = TimeUtil.parse(tokens.get(3));
        } else {
            targetRunway = Runway.fromString(tokens.get(2));
            newStart = TimeUtil.parse(tokens.get(3));
            newEnd = TimeUtil.parse(tokens.get(4));
        }

        String oldSlot = existing.getRunway() + " [" + TimeUtil.format(existing.getStartTime())
                + ", " + TimeUtil.format(existing.getEndTime()) + ")";
        Flight updated = system.reschedule(id, targetRunway, newStart, newEnd);
        System.out.println("RESCHEDULED: " + updated.getFlightId() + " | " + oldSlot
                + " -> " + updated.getRunway()
                + " [" + TimeUtil.format(updated.getStartTime()) + ", " + TimeUtil.format(updated.getEndTime()) + ")"
                + " | Status=" + updated.getStatus());
        if (trace) {
            System.out.println("[TRACE BST Insert path] " + system.getRunwayTree(targetRunway).getLastTracePath());
        }
    }

    private void handleCheckConflict(List<String> tokens) {
        if (tokens.size() != 4) {
            throw new IllegalArgumentException(
                    "Usage: CHECK_CONFLICT <runway> \"<start>\" \"<end>\"");
        }
        Runway r = Runway.fromString(tokens.get(1));
        LocalDateTime start = TimeUtil.parse(tokens.get(2));
        LocalDateTime end = TimeUtil.parse(tokens.get(3));

        AirportSystem.ConflictCheckReport report = system.checkConflict(r, start, end);
        if (!report.hasConflict) {
            System.out.println("NO CONFLICT on " + r + " for [" + TimeUtil.format(start) + ", " + TimeUtil.format(end) + ").");
        } else {
            System.out.println("CONFLICT on " + r + " for [" + TimeUtil.format(start) + ", " + TimeUtil.format(end) + "):");
            for (Flight c : report.allConflicts) {
                System.out.println("  Conflicts with: " + c);
            }
        }
        if (trace) {
            System.out.println(report.bstTrace);
        }
    }

    private void handleRunwayClosure(List<String> tokens) {
        if (tokens.size() != 4) {
            throw new IllegalArgumentException(
                    "Usage: RUNWAY_CLOSURE <runway> \"<start>\" \"<end>\"");
        }
        Runway r = Runway.fromString(tokens.get(1));
        LocalDateTime start = TimeUtil.parse(tokens.get(2));
        LocalDateTime end = TimeUtil.parse(tokens.get(3));

        AirportSystem.ClosureReport report = system.runwayClosure(r, start, end);
        System.out.println(report.formatReport());
    }

    private void handleEmergencyInsert(List<String> tokens) {
        if (tokens.size() != 9 && tokens.size() != 10) {
            throw new IllegalArgumentException(
                    "Usage: EMERGENCY_INSERT <flight_id> <airline> <origin> <dest> <runway> \"<start>\" \"<end>\" <priority> [ACCEPT|DECLINE]");
        }
        String flightId = tokens.get(1);
        String airline = tokens.get(2);
        String origin = tokens.get(3);
        String dest = tokens.get(4);
        Runway runway = Runway.fromString(tokens.get(5));
        LocalDateTime start = TimeUtil.parse(tokens.get(6));
        LocalDateTime end = TimeUtil.parse(tokens.get(7));
        int priority = parsePriorityArg(tokens.get(8));

        // Step 1: Inspect conflict & compute earliest feasible later slot WITHOUT moving existing flights.
        AirportSystem.EmergencyProposal proposal = system.inspectEmergencyInsert(
                flightId, airline, origin, dest, runway, start, end, priority);

        if (trace) {
            System.out.println(proposal.bstTrace);
        }

        // Determine whether to accept an offered later slot if conflicted:
        boolean acceptAlternative = true;
        if (proposal.conflicted) {
            if (tokens.size() == 10) {
                String decision = tokens.get(9).toUpperCase();
                if (decision.equals("ACCEPT")) {
                    acceptAlternative = true;
                } else if (decision.equals("DECLINE")) {
                    acceptAlternative = false;
                } else {
                    throw new IllegalArgumentException("Optional 10th argument must be ACCEPT or DECLINE");
                }
            } else if (interactiveConfirmer != null) {
                // Interactive mode: display conflict and ask user before inserting at later slot!
                StringBuilder prompt = new StringBuilder();
                prompt.append("CONFLICT detected for ").append(flightId).append(" on ").append(runway)
                        .append(" [").append(TimeUtil.format(start)).append(", ").append(TimeUtil.format(end)).append(")\n");
                for (Flight c : proposal.conflictingFlights) {
                    prompt.append("  Conflicting flight: ").append(c).append("\n");
                }
                prompt.append("Earliest conflict-free later slot (+5m increments, 0 flights moved): [")
                        .append(TimeUtil.format(proposal.offeredStart)).append(", ")
                        .append(TimeUtil.format(proposal.offeredEnd)).append(") (delay ")
                        .append(proposal.delayMinutes).append(" min).\n")
                        .append("Insert ").append(flightId).append(" at this conflict-free slot? (y/n): ");
                acceptAlternative = interactiveConfirmer.test(prompt.toString());
            }
        }

        AirportSystem.EmergencyReport report = system.commitEmergencyInsert(proposal, acceptAlternative);
        System.out.println(report.formatReport());
        if (trace && report.inserted) {
            System.out.println(system.getRegistry().formatLastTrace());
            System.out.println("[TRACE BST Insert path] " + system.getRunwayTree(runway).getLastTracePath());
        }
    }

    private void handleMassCancel(List<String> tokens) {
        if (tokens.size() != 3) {
            throw new IllegalArgumentException("Usage: MASS_CANCEL \"<start>\" \"<end>\"");
        }
        LocalDateTime start = TimeUtil.parse(tokens.get(1));
        LocalDateTime end = TimeUtil.parse(tokens.get(2));
        AirportSystem.MassCancelReport report = system.massCancel(start, end);
        System.out.println(report.formatReport());
    }

    private void handleSortPriority(List<String> tokens) {
        int showLimit = parseOptionalShowLimit(tokens, 15);
        List<Flight> all = system.getRegistry().allFlights();
        List<Flight> sorted = SortingAlgorithms.countingSortByPriority(all, trace);

        int p1 = 0, p2 = 0, p3 = 0;
        for (Flight f : sorted) {
            if (f.getPriority() == 1) p1++;
            else if (f.getPriority() == 2) p2++;
            else p3++;
        }

        System.out.println("=== Stable Counting Sort by Priority (1..3) — O(n + k) ===");
        System.out.println(String.format("Total sorted: %d flights (P1=%d, P2=%d, P3=%d)",
                sorted.size(), p1, p2, p3));
        if (trace) {
            for (String log : SortingAlgorithms.getLastTraceLog()) {
                System.out.println(log);
            }
        }
        printFlightPreview(sorted, showLimit, false);
        System.out.println(SortingAlgorithms.formatStabilityAndLowerBoundExplanation(all));
    }

    private void handleSortId(List<String> tokens) {
        int showLimit = parseOptionalShowLimit(tokens, 15);
        List<Flight> all = system.getRegistry().allFlights();
        List<Flight> sorted = SortingAlgorithms.lsdRadixSortById(all, trace);

        System.out.println("=== Stable Character-Based LSD Radix Sort by flight_id — O(d*(n + 256)) ===");
        System.out.println("Total sorted: " + sorted.size() + " flights (exact case-sensitive lexicographic order)");
        if (trace) {
            for (String log : SortingAlgorithms.getLastTraceLog()) {
                System.out.println(log);
            }
        }
        printFlightPreview(sorted, showLimit, true);
        System.out.println(SortingAlgorithms.formatStabilityAndLowerBoundExplanation(all));
    }

    private void handleAnalyze() {
        System.out.println(system.formatAnalyzeReport());
    }

    private void handleBenchmark() {
        System.out.println(BenchmarkSuite.runAll());
    }

    private void handleStats() {
        System.out.println(system.formatStats());
    }

    private void handleTrace(List<String> tokens) {
        if (tokens.size() == 1) {
            System.out.println("TRACE is currently " + (trace ? "ON" : "OFF") + ". Use: TRACE ON | TRACE OFF");
            return;
        }
        if (tokens.size() != 2) {
            throw new IllegalArgumentException("Usage: TRACE <ON|OFF>");
        }
        String val = tokens.get(1).toUpperCase();
        if (val.equals("ON") || val.equals("TRUE") || val.equals("1")) {
            trace = true;
            System.out.println("TRACE mode ENABLED (exposes BST paths/neighbors, hash probes, and sorting passes).");
        } else if (val.equals("OFF") || val.equals("FALSE") || val.equals("0")) {
            trace = false;
            System.out.println("TRACE mode DISABLED.");
        } else {
            throw new IllegalArgumentException("Usage: TRACE <ON|OFF>");
        }
    }

    // =========================================================================
    // HELPERS & QUOTE-AWARE TOKENIZER
    // =========================================================================

    private static Flight parseFlightArgs(List<String> tokens, int offset) {
        String id = tokens.get(offset);
        String airline = tokens.get(offset + 1);
        String origin = tokens.get(offset + 2);
        String dest = tokens.get(offset + 3);
        Runway runway = Runway.fromString(tokens.get(offset + 4));
        LocalDateTime start = TimeUtil.parse(tokens.get(offset + 5));
        LocalDateTime end = TimeUtil.parse(tokens.get(offset + 6));
        int priority = parsePriorityArg(tokens.get(offset + 7));
        return new Flight(id, airline, origin, dest, runway, start, end, priority, Status.SCHEDULED);
    }

    private static int parsePriorityArg(String raw) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("invalid priority (expected 1, 2, or 3): " + raw);
        }
    }

    private static int parseOptionalShowLimit(List<String> tokens, int defaultLimit) {
        if (tokens.size() == 1) {
            return defaultLimit;
        }
        if (tokens.size() == 3 && tokens.get(1).equalsIgnoreCase("SHOW")) {
            if (tokens.get(2).equalsIgnoreCase("ALL")) {
                return Integer.MAX_VALUE;
            }
            try {
                int k = Integer.parseInt(tokens.get(2));
                if (k < 1) throw new IllegalArgumentException("SHOW count must be >= 1");
                return k;
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("Invalid SHOW count: " + tokens.get(2));
            }
        }
        throw new IllegalArgumentException("Usage: " + tokens.get(0).toUpperCase() + " [SHOW <count|ALL>]");
    }

    private static void printFlightPreview(List<Flight> sorted, int limit, boolean includeNumericKey) {
        int n = sorted.size();
        if (n == 0) {
            System.out.println("  (no flights loaded)");
            return;
        }
        if (n <= limit + 5) {
            for (int i = 0; i < n; i++) {
                Flight f = sorted.get(i);
                System.out.println(formatRow(i + 1, f, includeNumericKey));
            }
            return;
        }
        System.out.println("First " + limit + " flights:");
        for (int i = 0; i < limit; i++) {
            System.out.println(formatRow(i + 1, sorted.get(i), includeNumericKey));
        }
        System.out.println("  ... (" + (n - limit - 5) + " middle flights omitted; pass SHOW ALL to list every row) ...");
        System.out.println("Last 5 flights:");
        for (int i = n - 5; i < n; i++) {
            System.out.println(formatRow(i + 1, sorted.get(i), includeNumericKey));
        }
    }

    private static String formatRow(int rank, Flight f, boolean includeNumericKey) {
        String base = String.format("  %4d. %s", rank, f);
        if (includeNumericKey) {
            return base + "  [numKey=" + SortingAlgorithms.deriveNonnegativeIdKey(f.getFlightId()) + "]";
        }
        return base;
    }

    /**
     * Quote-aware tokenizer!
     * Splits a line by spaces, EXCEPT anything inside double quotes "..." stays as ONE token!
     * Example:
     *   RUNWAY_CLOSURE R1 "2026-11-27 09:00" "2026-11-27 11:00"
     *   -> ["RUNWAY_CLOSURE", "R1", "2026-11-27 09:00", "2026-11-27 11:00"]
     */
    public static List<String> tokenize(String line) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        boolean tokenStarted = false;

        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') {
                inQuotes = !inQuotes;
                tokenStarted = true;
            } else if (Character.isWhitespace(ch) && !inQuotes) {
                if (tokenStarted) {
                    tokens.add(current.toString());
                    current.setLength(0);
                    tokenStarted = false;
                }
            } else {
                current.append(ch);
                tokenStarted = true;
            }
        }
        if (inQuotes) {
            throw new IllegalArgumentException("Unclosed double quote in command: " + line);
        }
        if (tokenStarted) {
            tokens.add(current.toString());
        }
        return tokens;
    }

    public static void printHelp() {
        System.out.println("""
                === Airport Chaos CLI Command Reference ===
                  LOAD <csv_path>
                  LIST_RUNWAY <R1..R5>
                  FIND <flight_id>
                  ADD <id> <airline> <origin> <dest> <runway> "<start>" "<end>" <priority>
                  CANCEL <flight_id>
                  RESCHEDULE <flight_id> [<new_runway>] "<new_start>" "<new_end>"
                  CHECK_CONFLICT <runway> "<start>" "<end>"
                  RUNWAY_CLOSURE <runway> "<start>" "<end>"
                  EMERGENCY_INSERT <id> <airline> <origin> <dest> <runway> "<start>" "<end>" <priority> [ACCEPT|DECLINE]
                  MASS_CANCEL "<start>" "<end>"
                  SORT_PRIORITY [SHOW <count|ALL>]
                  SORT_ID [SHOW <count|ALL>]
                  ANALYZE
                  BENCHMARK
                  STATS
                  TRACE <ON|OFF>
                  HELP
                  EXIT
                Note: Timestamps must follow "YYYY-MM-DD HH:MM" (quoted when containing spaces).
                """);
    }
}
