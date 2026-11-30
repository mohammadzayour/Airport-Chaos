package airportchaos.cli;

import airportchaos.system.AirportSystem;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Scanner;

/**
 * TEACHER'S OVERVIEW — MAIN ENTRY POINT (INTERACTIVE MENU + BATCH RUNNER)
 * =======================================================================
 * This is where the Java Virtual Machine (JVM) starts executing our program!
 *
 * It supports BOTH execution modes required by Section 1 and Section 4 of the handout:
 *   1. INTERACTIVE NUMBERED MENU:
 *        java -cp out airportchaos.cli.Main
 *      Shows a friendly numbered menu (1..19) where you can load the CSV, inspect runways,
 *      run official scenarios A/B/C, toggle TRACE mode, sort, analyze, benchmark, or type
 *      any raw CLI command directly!
 *
 *   2. BATCH / COMMAND-FILE MODE:
 *        java -cp out airportchaos.cli.Main --batch scripts/scenario_a.txt
 *        (or: java -cp out airportchaos.cli.Main -b scripts/scenario_a.txt)
 *      Reads commands line by line from the text file, ignores blank lines and '#' comments,
 *      echoes each command, and executes it deterministically!
 */
public final class Main {

    private static final String DEFAULT_CSV = "data/airport_flights.csv";

    private Main() {
    }

    public static void main(String[] args) {
        AirportSystem system = new AirportSystem();
        CommandRunner runner = new CommandRunner(system);

        // Check for batch mode arguments: --batch <file> or -b <file>
        if (args.length >= 1) {
            Path batchPath;
            if (args[0].equals("--batch") || args[0].equals("-b")) {
                if (args.length < 2) {
                    System.err.println("ERROR: Missing batch file path. Usage: java -cp out airportchaos.cli.Main --batch <file>");
                    System.exit(1);
                    return;
                }
                batchPath = Path.of(args[1]);
            } else if (args[0].equals("--help") || args[0].equals("-h")) {
                printUsage();
                return;
            } else {
                // Convenience: allow passing a batch script path directly as args[0].
                batchPath = Path.of(args[0]);
            }
            runBatchFile(runner, batchPath);
            return;
        }

        // Otherwise launch interactive numbered menu!
        runInteractiveMenu(runner);
    }

    private static void printUsage() {
        System.out.println("Airport Chaos — Flight Scheduling & Crisis Recovery Engine (CSC310 CP3)");
        System.out.println("Usage:");
        System.out.println("  Interactive menu : java -cp out airportchaos.cli.Main");
        System.out.println("  Batch mode       : java -cp out airportchaos.cli.Main --batch <commands_file>");
    }

    // =========================================================================
    // BATCH COMMAND FILE MODE
    // =========================================================================

    private static void runBatchFile(CommandRunner runner, Path batchPath) {
        if (!Files.exists(batchPath)) {
            System.err.println("ERROR: Batch file not found: " + batchPath);
            System.exit(1);
            return;
        }
        try {
            List<String> lines = Files.readAllLines(batchPath, StandardCharsets.UTF_8);
            System.out.println("=== Batch Execution: " + batchPath + " ===");
            for (int i = 0; i < lines.size(); i++) {
                String raw = lines.get(i).trim();
                if (raw.isEmpty() || raw.startsWith("#")) {
                    continue;
                }
                if (raw.equalsIgnoreCase("EXIT") || raw.equalsIgnoreCase("QUIT")) {
                    System.out.println("\n>>> " + raw);
                    break;
                }
                System.out.println("\n>>> " + raw);
                runner.execute(raw);
            }
            System.out.println("\n=== Batch Execution Complete ===");
        } catch (IOException ex) {
            System.err.println("ERROR: Unable to read batch file " + batchPath + ": " + ex.getMessage());
            System.exit(1);
        }
    }

    // =========================================================================
    // INTERACTIVE NUMBERED MENU MODE
    // =========================================================================

    private static void runInteractiveMenu(CommandRunner runner) {
        Scanner sc = new Scanner(System.in, StandardCharsets.UTF_8);

        // Wire interactive confirmation prompt for EMERGENCY_INSERT when a conflict occurs!
        runner.setInteractiveConfirmer(prompt -> {
            System.out.print(prompt);
            if (!sc.hasNextLine()) {
                return false;
            }
            String ans = sc.nextLine().trim().toLowerCase();
            return ans.equals("y") || ans.equals("yes");
        });

        System.out.println("=====================================================================");
        System.out.println("   AIRPORT CHAOS — Flight Scheduling & Crisis Recovery Engine (CP3)  ");
        System.out.println("   CSC310 Algorithms and Data Structures (Educational Simulation)    ");
        System.out.println("=====================================================================");

        boolean running = true;
        while (running) {
            printMenu(runner);
            System.out.print("Select option (0-18) or type a raw CLI command: ");
            if (!sc.hasNextLine()) {
                break;
            }
            String choice = sc.nextLine().trim();
            if (choice.isEmpty()) {
                continue;
            }

            switch (choice) {
                case "0" -> {
                    System.out.println("Goodbye!");
                    running = false;
                }
                case "1" -> {
                    System.out.print("CSV path [Enter for " + DEFAULT_CSV + "]: ");
                    String p = sc.nextLine().trim();
                    if (p.isEmpty()) p = DEFAULT_CSV;
                    runner.execute("LOAD \"" + p + "\"");
                }
                case "2" -> runner.execute("STATS");
                case "3" -> {
                    System.out.print("Runway (R1-R5): ");
                    runner.execute("LIST_RUNWAY " + sc.nextLine().trim());
                }
                case "4" -> {
                    System.out.print("Flight ID (case-sensitive, e.g., B610505): ");
                    runner.execute("FIND " + sc.nextLine().trim());
                }
                case "5" -> {
                    System.out.print("Flight ID: ");
                    String id = sc.nextLine().trim();
                    System.out.print("Airline (e.g., AA): ");
                    String airline = sc.nextLine().trim();
                    System.out.print("Origin (e.g., JFK): ");
                    String origin = sc.nextLine().trim();
                    System.out.print("Destination (e.g., BOS): ");
                    String dest = sc.nextLine().trim();
                    System.out.print("Runway (R1-R5): ");
                    String rwy = sc.nextLine().trim();
                    System.out.print("Start time (YYYY-MM-DD HH:MM): ");
                    String start = sc.nextLine().trim();
                    System.out.print("End time   (YYYY-MM-DD HH:MM): ");
                    String end = sc.nextLine().trim();
                    System.out.print("Priority (1-3): ");
                    String pri = sc.nextLine().trim();
                    runner.execute(String.format("ADD %s %s %s %s %s \"%s\" \"%s\" %s",
                            id, airline, origin, dest, rwy, start, end, pri));
                }
                case "6" -> {
                    System.out.print("Flight ID to cancel: ");
                    runner.execute("CANCEL " + sc.nextLine().trim());
                }
                case "7" -> {
                    System.out.print("Flight ID to reschedule: ");
                    String id = sc.nextLine().trim();
                    System.out.print("New runway (R1-R5, or Enter to keep current): ");
                    String rwy = sc.nextLine().trim();
                    System.out.print("New start time (YYYY-MM-DD HH:MM): ");
                    String start = sc.nextLine().trim();
                    System.out.print("New end time   (YYYY-MM-DD HH:MM): ");
                    String end = sc.nextLine().trim();
                    if (rwy.isEmpty()) {
                        runner.execute(String.format("RESCHEDULE %s \"%s\" \"%s\"", id, start, end));
                    } else {
                        runner.execute(String.format("RESCHEDULE %s %s \"%s\" \"%s\"", id, rwy, start, end));
                    }
                }
                case "8" -> {
                    System.out.print("Runway (R1-R5): ");
                    String rwy = sc.nextLine().trim();
                    System.out.print("Start time (YYYY-MM-DD HH:MM): ");
                    String start = sc.nextLine().trim();
                    System.out.print("End time   (YYYY-MM-DD HH:MM): ");
                    String end = sc.nextLine().trim();
                    runner.execute(String.format("CHECK_CONFLICT %s \"%s\" \"%s\"", rwy, start, end));
                }
                case "9" -> {
                    System.out.print("Runway [Enter for official Scenario A: R1]: ");
                    String rwy = sc.nextLine().trim();
                    if (rwy.isEmpty()) rwy = "R1";
                    System.out.print("Closure start [Enter for 2026-11-27 09:00]: ");
                    String start = sc.nextLine().trim();
                    if (start.isEmpty()) start = "2026-11-27 09:00";
                    System.out.print("Closure end   [Enter for 2026-11-27 11:00]: ");
                    String end = sc.nextLine().trim();
                    if (end.isEmpty()) end = "2026-11-27 11:00";
                    runner.execute(String.format("RUNWAY_CLOSURE %s \"%s\" \"%s\"", rwy, start, end));
                }
                case "10" -> {
                    System.out.print("Use official Scenario B defaults (EM90001 EM JFK BOS R1 09:00-09:05 P1)? (y/n): ");
                    String useDef = sc.nextLine().trim().toLowerCase();
                    if (useDef.equals("y") || useDef.equals("yes") || useDef.isEmpty()) {
                        runner.execute("EMERGENCY_INSERT EM90001 EM JFK BOS R1 \"2026-11-27 09:00\" \"2026-11-27 09:05\" 1");
                    } else {
                        System.out.print("Flight ID: ");
                        String id = sc.nextLine().trim();
                        System.out.print("Airline: ");
                        String airline = sc.nextLine().trim();
                        System.out.print("Origin: ");
                        String origin = sc.nextLine().trim();
                        System.out.print("Destination: ");
                        String dest = sc.nextLine().trim();
                        System.out.print("Runway (R1-R5): ");
                        String rwy = sc.nextLine().trim();
                        System.out.print("Start (YYYY-MM-DD HH:MM): ");
                        String start = sc.nextLine().trim();
                        System.out.print("End   (YYYY-MM-DD HH:MM): ");
                        String end = sc.nextLine().trim();
                        System.out.print("Priority (1-3): ");
                        String pri = sc.nextLine().trim();
                        runner.execute(String.format("EMERGENCY_INSERT %s %s %s %s %s \"%s\" \"%s\" %s",
                                id, airline, origin, dest, rwy, start, end, pri));
                    }
                }
                case "11" -> {
                    System.out.print("Window start [Enter for official Scenario C: 2026-11-27 14:00]: ");
                    String start = sc.nextLine().trim();
                    if (start.isEmpty()) start = "2026-11-27 14:00";
                    System.out.print("Window end   [Enter for official Scenario C: 2026-11-27 15:00]: ");
                    String end = sc.nextLine().trim();
                    if (end.isEmpty()) end = "2026-11-27 15:00";
                    runner.execute(String.format("MASS_CANCEL \"%s\" \"%s\"", start, end));
                }
                case "12" -> runner.execute("SORT_PRIORITY");
                case "13" -> runner.execute("SORT_ID");
                case "14" -> runner.execute("ANALYZE");
                case "15" -> runner.execute("BENCHMARK");
                case "16" -> runner.execute("TRACE " + (runner.isTrace() ? "OFF" : "ON"));
                case "17" -> {
                    System.out.print("Batch script path (e.g., scripts/scenario_a.txt): ");
                    String script = sc.nextLine().trim();
                    if (!script.isEmpty()) {
                        runBatchFile(runner, Path.of(script));
                    }
                }
                case "18" -> runner.execute("HELP");
                default -> {
                    // Allow power users and instructors to type ANY raw command directly at the menu prompt!
                    if (choice.equalsIgnoreCase("EXIT") || choice.equalsIgnoreCase("QUIT")) {
                        System.out.println("Goodbye!");
                        running = false;
                    } else {
                        runner.execute(choice);
                    }
                }
            }
        }
    }

    private static void printMenu(CommandRunner runner) {
        System.out.println();
        System.out.println("---------------------------------------------------------------------");
        System.out.println("  MAIN MENU  |  Loaded flights: " + runner.getSystem().getRegistry().size()
                + "  |  TRACE: " + (runner.isTrace() ? "ON" : "OFF"));
        System.out.println("---------------------------------------------------------------------");
        System.out.println("   1. LOAD CSV (reset all state)         10. Scenario B: EMERGENCY_INSERT");
        System.out.println("   2. STATS (registry, BSTs, sync)       11. Scenario C: MASS_CANCEL");
        System.out.println("   3. LIST_RUNWAY (inorder BST)          12. SORT_PRIORITY (Counting Sort)");
        System.out.println("   4. FIND flight (Hash Registry)        13. SORT_ID (LSD Radix Sort)");
        System.out.println("   5. ADD flight                         14. ANALYZE (MaxSubarray, Strassen, FKS)");
        System.out.println("   6. CANCEL flight                      15. BENCHMARK suite");
        System.out.println("   7. RESCHEDULE flight                  16. Toggle TRACE (" + (runner.isTrace() ? "ON -> OFF" : "OFF -> ON") + ")");
        System.out.println("   8. CHECK_CONFLICT (pred/succ O(h))    17. Run a batch script file");
        System.out.println("   9. Scenario A: RUNWAY_CLOSURE         18. HELP (CLI syntax)");
        System.out.println("   0. EXIT");
        System.out.println("---------------------------------------------------------------------");
    }
}
