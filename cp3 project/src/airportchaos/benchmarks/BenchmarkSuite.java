package airportchaos.benchmarks;

import airportchaos.algorithms.MatrixOps;
import airportchaos.algorithms.SortingAlgorithms;
import airportchaos.model.Flight;
import airportchaos.model.Runway;
import airportchaos.model.Status;
import airportchaos.structures.FlightRegistry;
import airportchaos.structures.RunwayBST;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * TEACHER'S OVERVIEW — SECTION 5: REPRODUCIBLE BENCHMARK SUITE
 * ============================================================
 * Why do we benchmark algorithms in addition to proving Big-O math?
 *   Big-O hides CONSTANT FACTORS and CPU CACHE effects! Experiments prove BOTH:
 *     1. That asymptotic growth matches theory (e.g., sorted BST becomes O(n^2) while
 *        shuffled BST stays O(n log n); linear-probing probes spike as load factor -> 1).
 *     2. Where constant factors dominate (e.g., why Strassen loses to classical O(N^3)
 *        on small N even though N^2.807 < N^3 asymptotically!).
 *
 * All 4 experiments required by Section 5 are included here:
 *   1. Hash table lookups at varying load factors (0.25, 0.50, 0.70, 0.85, 0.92).
 *   2. Unbalanced BST insert + search for SORTED vs. SHUFFLED keys (with tree heights).
 *   3. Counting Sort & LSD Radix Sort vs. comparison-sort baseline (Merge Sort).
 *   4. Classical O(N^3) vs. Strassen O(N^2.807) matrix multiplication across multiple sizes.
 *
 * Uses synthetic datasets for scale experiments (leaving data/airport_flights.csv untouched!).
 * Can be executed either from the CLI (`BENCHMARK`) or standalone:
 *     java -cp out airportchaos.benchmarks.BenchmarkSuite
 */
public final class BenchmarkSuite {

    private BenchmarkSuite() {
    }

    /** Standalone entry point so benchmarks can be run directly from the terminal. */
    public static void main(String[] args) {
        System.out.println(runAll());
    }

    /** Runs all 4 benchmarks and returns a formatted, report-ready string. */
    public static String runAll() {
        StringBuilder sb = new StringBuilder();
        sb.append("================================================================================\n");
        sb.append("                    AIRPORT CHAOS — BENCHMARK SUITE (SECTION 5)                 \n");
        sb.append("================================================================================\n");
        appendEnvironment(sb);
        sb.append("\n");
        benchmarkHashLoadFactors(sb);
        sb.append("\n");
        benchmarkBstSortedVsShuffled(sb);
        sb.append("\n");
        benchmarkSorting(sb);
        sb.append("\n");
        benchmarkMatrixMultiplication(sb);
        sb.append("================================================================================\n");
        return sb.toString();
    }

    private static void appendEnvironment(StringBuilder sb) {
        Runtime rt = Runtime.getRuntime();
        sb.append("Environment:\n");
        sb.append(String.format("  OS      : %s %s (%s)%n",
                System.getProperty("os.name"),
                System.getProperty("os.version"),
                System.getProperty("os.arch")));
        sb.append(String.format("  Java    : %s (%s)%n",
                System.getProperty("java.version"),
                System.getProperty("java.vm.name")));
        sb.append(String.format("  Hardware: %d logical CPU cores | JVM Max Heap = %d MB%n",
                rt.availableProcessors(), rt.maxMemory() / (1024L * 1024L)));
        sb.append("  Notes   : Deterministic seeds, JVM warmup before timed trials, synthetic scale datasets.\n");
    }

    // =========================================================================
    // BENCHMARK 1: HASH TABLE LOOKUPS AT DIFFERENT LOAD FACTORS
    // =========================================================================

    private static void benchmarkHashLoadFactors(StringBuilder sb) {
        sb.append("--- Benchmark 1: Universal Hashing + Linear Probing across Load Factors ---\n");
        int n = 5_000;
        int repeats = 5;
        double[] targetAlphas = {0.25, 0.50, 0.70, 0.85, 0.92};

        List<Flight> synthetic = generateSyntheticFlights(n, 1001L);
        List<String> presentIds = new ArrayList<>(n);
        List<String> absentIds = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            presentIds.add(synthetic.get(i).getFlightId());
            absentIds.add(String.format("ZZ%05d", 50000 + i));
        }

        sb.append(String.format("Dataset: N = %d synthetic flights | Repeats = %d | Fixed capacity (autoResize=false)%n",
                n, repeats));
        sb.append(String.format("%-10s %-10s %-10s %-14s %-14s %-14s%n",
                "Target a", "Cap (m)", "Actual a", "Avg Hit Probes", "Avg Miss Probe", "Avg Time (ms)"));
        sb.append("-".repeat(76)).append("\n");

        for (double alpha : targetAlphas) {
            int cap = FlightRegistry.nextPrime((int) Math.ceil(n / alpha));
            // autoResize = false lets us pin the table at the exact target load factor!
            FlightRegistry reg = new FlightRegistry(cap, 0.99, false, 20261127L);
            for (Flight f : synthetic) {
                reg.insert(f);
            }

            // Warmup JIT compiler once
            for (String id : presentIds) reg.find(id);

            // Measure Hit probes + time
            reg.resetLookupMetrics();
            long t0 = System.nanoTime();
            for (int r = 0; r < repeats; r++) {
                for (String id : presentIds) {
                    reg.find(id);
                }
            }
            long hitNs = System.nanoTime() - t0;
            double avgHitProbes = reg.averageLookupProbes();

            // Measure Miss probes + time
            reg.resetLookupMetrics();
            long t1 = System.nanoTime();
            for (int r = 0; r < repeats; r++) {
                for (String id : absentIds) {
                    reg.find(id);
                }
            }
            long missNs = System.nanoTime() - t1;
            double avgMissProbes = reg.averageLookupProbes();

            double avgTotalMs = (hitNs + missNs) / (1_000_000.0 * repeats);
            sb.append(String.format("%-10.2f %-10d %-10.4f %-14.2f %-14.2f %-14.3f%n",
                    alpha, reg.capacity(), reg.loadFactor(), avgHitProbes, avgMissProbes, avgTotalMs));
        }
        sb.append("Interpretation: Under linear probing, primary clustering makes probe counts\n");
        sb.append("                grow nonlinearly as alpha -> 1 (Knuth: ~0.5*(1 + 1/(1-a)) hits,\n");
        sb.append("                ~0.5*(1 + 1/(1-a)^2) misses). Rehashing at alpha <= 0.70 keeps lookups O(1).\n");
    }

    // =========================================================================
    // BENCHMARK 2: UNBALANCED BST — SORTED VS. SHUFFLED KEYS
    // =========================================================================

    private static void benchmarkBstSortedVsShuffled(StringBuilder sb) {
        sb.append("--- Benchmark 2: Unbalanced RunwayBST — Sorted vs. Shuffled Insert & Search ---\n");
        int[] sizes = {500, 1_000, 2_000, 4_000};
        int repeats = 3;

        sb.append(String.format("Repeats = %d per size (iterative BST avoids stack overflow on degenerate sorted trees!)%n",
                repeats));
        sb.append(String.format("%-8s %-10s %-10s %-14s %-14s %-10s%n",
                "N", "Shuf H", "Sort H", "Shuf Total ms", "Sort Total ms", "Slowdown"));
        sb.append("-".repeat(72)).append("\n");

        for (int n : sizes) {
            List<Flight> sortedFlights = generateChronologicalFlights(n);
            List<Flight> shuffledFlights = shuffleCopy(sortedFlights, 4242L + n);

            // Warmup once
            runBstTrial(shuffledFlights);
            runBstTrial(sortedFlights);

            long shufNs = 0L;
            int shufH = 0;
            for (int r = 0; r < repeats; r++) {
                long t0 = System.nanoTime();
                shufH = runBstTrial(shuffledFlights);
                shufNs += (System.nanoTime() - t0);
            }

            long sortNs = 0L;
            int sortH = 0;
            for (int r = 0; r < repeats; r++) {
                long t0 = System.nanoTime();
                sortH = runBstTrial(sortedFlights);
                sortNs += (System.nanoTime() - t0);
            }

            double shufMs = shufNs / (1_000_000.0 * repeats);
            double sortMs = sortNs / (1_000_000.0 * repeats);
            double slowdown = (shufMs > 0.0) ? (sortMs / shufMs) : 0.0;

            sb.append(String.format("%-8d %-10d %-10d %-14.3f %-14.3f %-10s%n",
                    n, shufH, sortH, shufMs, sortMs, String.format("%.1fx", slowdown)));
        }
        sb.append("Interpretation: Shuffled keys produce height h = O(log n) -> O(n log n) total.\n");
        sb.append("                Sorted keys collapse an unbalanced BST into a linked list of height h = n,\n");
        sb.append("                degrading n insertions + n searches to Theta(n^2) (each doubling of n ~4x slower!).\n");
    }

    /** Inserts all flights into a fresh RunwayBST and searches every flight; returns tree height. */
    private static int runBstTrial(List<Flight> flights) {
        RunwayBST tree = new RunwayBST();
        for (Flight f : flights) {
            tree.insert(f);
        }
        for (Flight f : flights) {
            if (tree.search(f.getStartTime(), f.getFlightId()) == null) {
                throw new IllegalStateException("Benchmark BST search failed!");
            }
        }
        return tree.height();
    }

    // =========================================================================
    // BENCHMARK 3: COUNTING SORT & LSD RADIX SORT VS. MERGE SORT BASELINE
    // =========================================================================

    private static void benchmarkSorting(StringBuilder sb) {
        sb.append("--- Benchmark 3: Noncomparison Sorts (Counting & LSD Radix) vs. Merge Sort ---\n");
        int[] sizes = {1_000, 5_000, 20_000, 50_000};
        int repeats = 3;
        Comparator<Flight> byIdCmp = Comparator.comparing(Flight::getFlightId);
        Comparator<Flight> byPriCmp = Comparator.comparingInt(Flight::getPriority);

        sb.append(String.format("Repeats = %d per size | 7-char flight IDs, priorities 1..3%n", repeats));
        sb.append(String.format("%-8s %-14s %-16s %-16s %-16s%n",
                "N", "Counting (ms)", "Merge Pri (ms)", "LSD Radix (ms)", "Merge ID (ms)"));
        sb.append("-".repeat(74)).append("\n");

        for (int n : sizes) {
            List<Flight> data = generateSyntheticFlights(n, 7777L + n);

            // Warmup once
            SortingAlgorithms.countingSortByPriority(data, false);
            SortingAlgorithms.lsdRadixSortById(data, false);
            SortingAlgorithms.mergeSort(data, byPriCmp);
            SortingAlgorithms.mergeSort(data, byIdCmp);

            long countNs = 0L;
            long mergePriNs = 0L;
            long radixNs = 0L;
            long mergeIdNs = 0L;

            for (int r = 0; r < repeats; r++) {
                long t0 = System.nanoTime();
                SortingAlgorithms.countingSortByPriority(data, false);
                countNs += System.nanoTime() - t0;

                long t1 = System.nanoTime();
                SortingAlgorithms.mergeSort(data, byPriCmp);
                mergePriNs += System.nanoTime() - t1;

                long t2 = System.nanoTime();
                SortingAlgorithms.lsdRadixSortById(data, false);
                radixNs += System.nanoTime() - t2;

                long t3 = System.nanoTime();
                SortingAlgorithms.mergeSort(data, byIdCmp);
                mergeIdNs += System.nanoTime() - t3;
            }

            sb.append(String.format("%-8d %-14.3f %-16.3f %-16.3f %-16.3f%n",
                    n,
                    countNs / (1_000_000.0 * repeats),
                    mergePriNs / (1_000_000.0 * repeats),
                    radixNs / (1_000_000.0 * repeats),
                    mergeIdNs / (1_000_000.0 * repeats)));
        }
        sb.append("Interpretation: Counting sort O(n + k) with k=3 dominates Merge Sort O(n log n) at all N.\n");
        sb.append("                Character LSD Radix Sort O(d*(n + 256)) with d=7 grows linearly in n,\n");
        sb.append("                beating Merge Sort once n is large enough to amortize the 7*256 bucket overhead.\n");
    }

    // =========================================================================
    // BENCHMARK 4: CLASSICAL O(N^3) VS. STRASSEN MATRIX MULTIPLICATION
    // =========================================================================

    private static void benchmarkMatrixMultiplication(StringBuilder sb) {
        sb.append("--- Benchmark 4: Classical O(N^3) vs. Recursive Strassen O(N^2.807) ---\n");
        int[] sizes = {14, 32, 64, 128, 256, 384, 512};
        int repeats = 2;

        sb.append(String.format("Repeats = %d | Note: uses cutoff=4 for N<=32 (to expose recursion overhead) and cutoff=%d for N>=64%n",
                repeats, MatrixOps.DEFAULT_CUTOFF));
        sb.append(String.format("%-6s %-8s %-8s %-14s %-14s %-10s %-8s%n",
                "N", "Padded", "Cutoff", "Classical ms", "Strassen ms", "Ratio S/C", "Verify"));
        sb.append("-".repeat(74)).append("\n");

        // Warmup JVM on 32x32
        long[][] warmA = MatrixOps.randomMatrix(32, 1L);
        long[][] warmB = MatrixOps.randomMatrix(32, 2L);
        MatrixOps.classicalMultiply(warmA, warmB);
        MatrixOps.strassenMultiply(warmA, warmB, 8);

        for (int n : sizes) {
            long[][] a = MatrixOps.randomMatrix(n, 500L + n);
            long[][] b = MatrixOps.randomMatrix(n, 900L + n);
            int cutoff = (n <= 32) ? 4 : MatrixOps.DEFAULT_CUTOFF;
            int padded = MatrixOps.nextPowerOfTwo(n);

            long classNs = 0L;
            long strassNs = 0L;
            long[][] cClass = null;
            long[][] cStrass = null;

            for (int r = 0; r < repeats; r++) {
                long t0 = System.nanoTime();
                cClass = MatrixOps.classicalMultiply(a, b);
                classNs += System.nanoTime() - t0;

                long t1 = System.nanoTime();
                cStrass = MatrixOps.strassenMultiply(a, b, cutoff);
                strassNs += System.nanoTime() - t1;
            }

            boolean ok = MatrixOps.matricesEqual(cClass, cStrass);
            double classMs = classNs / (1_000_000.0 * repeats);
            double strassMs = strassNs / (1_000_000.0 * repeats);
            double ratio = (classMs > 0.0) ? (strassMs / classMs) : 0.0;

            sb.append(String.format("%-6d %-8d %-8d %-14.3f %-14.3f %-10s %-8s%n",
                    n, padded, cutoff, classMs, strassMs, String.format("%.2fx", ratio), ok ? "MATCH" : "FAIL!"));
        }
        sb.append("Interpretation: On small N (14..128), classical O(N^3) wins because it has tiny constant\n");
        sb.append("                factors and tight cache-friendly loops, whereas Strassen allocates temporary\n");
        sb.append("                quadrants and performs 18 additions/subtractions per recursive level (plus\n");
        sb.append("                zero-padding waste, e.g. 384 -> 512!). As N grows further, N^2.807 catches up.\n");
    }

    // =========================================================================
    // SYNTHETIC DATASET GENERATORS (DETERMINISTIC — NEVER TOUCHES OFFICIAL CSV)
    // =========================================================================

    private static List<Flight> generateSyntheticFlights(int n, long seed) {
        Random rng = new Random(seed);
        String[] airlines = {"AA", "AC", "AS", "B6", "BA", "DL", "F9", "NK", "UA", "WN"};
        String[] airports = {"ATL", "BOS", "CLT", "DEN", "DFW", "IAD", "JFK", "LAS", "LAX", "MIA"};
        Runway[] runways = Runway.values();
        LocalDateTime base = LocalDateTime.of(2026, 11, 27, 0, 0);

        List<Flight> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            String airline = airlines[rng.nextInt(airlines.length)];
            // Guaranteed unique 7-character alphanumeric ID (e.g., AA10000..WN59999)
            String id = String.format("%s%05d", airline, 10000 + i);
            String origin = airports[rng.nextInt(airports.length)];
            String dest = airports[(rng.nextInt(airports.length - 1) + 1) % airports.length];
            Runway r = runways[i % runways.length];
            LocalDateTime start = base.plusMinutes((long) (i / runways.length) * 6L);
            LocalDateTime end = start.plusMinutes(5);
            int priority = 1 + rng.nextInt(3);
            list.add(new Flight(id, airline, origin, dest, r, start, end, priority, Status.SCHEDULED));
        }
        return shuffleCopy(list, seed + 99L);
    }

    private static List<Flight> generateChronologicalFlights(int n) {
        LocalDateTime base = LocalDateTime.of(2026, 11, 27, 0, 0);
        List<Flight> list = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            String id = String.format("AA%05d", 10000 + i);
            LocalDateTime start = base.plusMinutes((long) i * 6L);
            LocalDateTime end = start.plusMinutes(5);
            list.add(new Flight(id, "AA", "JFK", "BOS", Runway.R1, start, end, 1 + (i % 3), Status.SCHEDULED));
        }
        return list;
    }

    /** Fisher-Yates shuffle returning a new list (deterministic given seed). */
    private static <T> List<T> shuffleCopy(List<T> input, long seed) {
        List<T> copy = new ArrayList<>(input);
        Random rng = new Random(seed);
        for (int i = copy.size() - 1; i > 0; i--) {
            int j = rng.nextInt(i + 1);
            T tmp = copy.get(i);
            copy.set(i, copy.get(j));
            copy.set(j, tmp);
        }
        return copy;
    }
}
