package airportchaos.algorithms;

import airportchaos.model.Flight;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * TEACHER'S OVERVIEW — MODULE D: NONCOMPARISON SORTING & THE OMEGA(n log n) LOWER BOUND
 * =====================================================================================
 * In this class we implement our sorting algorithms FROM SCRATCH (zero calls to
 * Arrays.sort or Collections.sort!):
 *   1. Stable COUNTING SORT on flight priority (1, 2, or 3)           -> O(n + k) = O(n)
 *   2. Stable Character-Based LSD RADIX SORT on flight_id (exact!)    -> O(d * (n + B))
 *   3. Stable Numeric-Key LSD RADIX SORT on a nonnegative integer key -> O(d * (n + B))
 *   4. Custom MERGE SORT (comparison-sort baseline for benchmarks)    -> O(n log n)
 *
 * =====================================================================================
 * INTERVIEW QUESTION #1: WHAT DOES "STABLE SORT" MEAN?
 * =====================================================================================
 * A sort is STABLE if whenever two items have the SAME sort key (a tie), they stay in
 * the EXACT SAME relative order they had in the input!
 *   Example:
 *     Input : [ (AA101, P1), (DL202, P2), (BA303, P1) ]
 *     Stable sort by priority:
 *             [ (AA101, P1), (BA303, P1), (DL202, P2) ]   <-- AA101 stayed BEFORE BA303!
 *     Unstable sort might swap them into [ (BA303, P1), (AA101, P1), (DL202, P2) ].
 *
 * WHY IS STABILITY CRUCIAL FOR LSD RADIX SORT?
 *   LSD (Least Significant Digit) Radix Sort sorts one character/digit column at a time,
 *   starting from the RIGHTMOST column and moving to the LEFTMOST column.
 *   When we sort by column 2, then later sort by column 1, items that TIE in column 1
 *   MUST remember their already-sorted order from column 2! If the inner counting sort
 *   were NOT stable, later passes would scramble earlier passes and break radix sort!
 *
 * =====================================================================================
 * INTERVIEW QUESTION #2: WHY IS THERE AN OMEGA(n log n) LOWER BOUND FOR COMPARISON SORTS,
 *                        AND HOW DO COUNTING SORT & RADIX SORT BEAT IT?
 * =====================================================================================
 * 1. THE COMPARISON-SORT MODEL (Decision Tree Proof):
 *    - Any comparison sort (Merge Sort, Quicksort, Heapsort, Timsort) learns about the
 *      input ONLY by asking yes/no questions of the form "is a <= b?".
 *    - Every run of the algorithm traces a path down a BINARY DECISION TREE.
 *    - There are n! (n factorial) possible orderings of n distinct elements, so the
 *      decision tree MUST have at least n! leaves (one leaf per possible sorted output).
 *    - A binary tree of height h has at most 2^h leaves, so:
 *          2^h >= n!   ==>   h >= log2(n!)
 *    - By Stirling's approximation, log2(n!) = Theta(n log n).
 *    - Therefore, EVERY comparison-based sorting algorithm MUST make Omega(n log n)
 *      comparisons in the worst case!
 *
 * 2. WHY COUNTING SORT & RADIX SORT ESCAPE THIS LOWER BOUND:
 *    - They DO NOT sort by comparing pairs of elements ("is x <= y?")!
 *    - Instead, they exploit EXTRA STRUCTURAL INFORMATION about the keys:
 *        * Counting sort uses the key's integer value (1..3) directly as an ARRAY INDEX!
 *        * LSD Radix sort decomposes each key into fixed-range nonnegative integer digits
 *          (e.g., ASCII character codes 0..255 or base-256 bytes) and indexes buckets directly!
 *    - Because array indexing branches k ways (or B ways) in O(1) time instead of 2 ways
 *      via binary comparisons, these algorithms fall OUTSIDE the comparison-tree model,
 *      achieving linear time O(n) when key range k or digit count d is constant!
 */
public final class SortingAlgorithms {

    /** Number of possible ASCII/byte digit values per character pass in character LSD radix sort. */
    private static final int CHAR_RADIX = 256;

    /** Base used when encoding alphanumeric characters into a nonnegative integer key (0..62). */
    private static final long ALPHANUM_BASE = 63L;

    /** Last TRACE log produced by countingSortByPriority or lsdRadixSortById. */
    private static final List<String> lastTraceLog = new ArrayList<>();

    private SortingAlgorithms() {
    }

    public static List<String> getLastTraceLog() {
        return List.copyOf(lastTraceLog);
    }

    // =========================================================================
    // 1. STABLE COUNTING SORT ON PRIORITY (1..3) — O(n + k) = O(n)
    // =========================================================================

    /**
     * Sorts a list of flights in ascending priority order (1 before 2 before 3) using
     * STABLE COUNTING SORT. Does NOT modify the input list; returns a brand-new sorted list.
     *
     * Teacher step-by-step walkthrough (like sorting exams into 3 labeled folders):
     *   Step 1 (Frequency count): Count how many flights have priority 1, 2, and 3.
     *   Step 2 (Prefix sums)    : Convert counts into ending indices in the output array.
     *                             Example: if counts are [3, 2, 4], prefix sums become
     *                             [3, 5, 9], meaning:
     *                               - Priority 1 belongs in output indices 0..2
     *                               - Priority 2 belongs in output indices 3..4
     *                               - Priority 3 belongs in output indices 5..8
     *   Step 3 (RIGHT-TO-LEFT placement — THE SECRET TO STABILITY!):
     *                             We walk the input BACKWARDS (from i = n - 1 down to 0).
     *                             Why backwards?! Because we decrement prefix[p - 1] each time
     *                             we place an item into the BACK of its bucket!
     *                             So the LAST item of priority 1 in the input lands in the
     *                             LAST slot of bucket 1, and the FIRST item lands in the
     *                             FIRST slot — preserving their EXACT original relative order!
     */
    public static List<Flight> countingSortByPriority(List<Flight> flights, boolean trace) {
        lastTraceLog.clear();
        if (flights == null || flights.isEmpty()) {
            if (trace) {
                lastTraceLog.add("[TRACE Counting Sort] Empty input — nothing to sort.");
            }
            return new ArrayList<>();
        }

        int n = flights.size();
        int k = 3; // Priorities are strictly 1, 2, or 3 -> bucket indices 0, 1, 2.
        int[] count = new int[k];

        // Step 1: Count occurrences of each priority (mapping priority p -> index p - 1).
        for (int i = 0; i < n; i++) {
            int p = flights.get(i).getPriority();
            count[p - 1]++;
        }
        if (trace) {
            lastTraceLog.add(String.format(
                    "[TRACE Counting Sort] Step 1 Frequencies: P1=%d, P2=%d, P3=%d (total n=%d)",
                    count[0], count[1], count[2], n));
        }

        // Step 2: Prefix sums (cumulative counts).
        // After this loop, count[b] tells us how many elements have bucket <= b.
        for (int b = 1; b < k; b++) {
            count[b] += count[b - 1];
        }
        if (trace) {
            lastTraceLog.add(String.format(
                    "[TRACE Counting Sort] Step 2 Prefix Sums: endIdx(P1)=%d, endIdx(P2)=%d, endIdx(P3)=%d",
                    count[0] - 1, count[1] - 1, count[2] - 1));
        }

        // Step 3: Build output array iterating RIGHT-TO-LEFT to guarantee STABILITY!
        Flight[] output = new Flight[n];
        for (int i = n - 1; i >= 0; i--) {
            Flight f = flights.get(i);
            int bucket = f.getPriority() - 1;
            int destPos = --count[bucket];
            output[destPos] = f;
            if (trace && (i >= n - 3 || i < 3)) {
                lastTraceLog.add(String.format(
                        "  input[%d] (%s, P%d) -> output[%d]",
                        i, f.getFlightId(), f.getPriority(), destPos));
            }
        }

        // Wrap output array into an ArrayList.
        List<Flight> sorted = new ArrayList<>(n);
        for (Flight f : output) {
            sorted.add(f);
        }
        return sorted;
    }

    // =========================================================================
    // 2. STABLE CHARACTER-BASED LSD RADIX SORT ON flight_id (EXACT LEXICOGRAPHIC!)
    // =========================================================================

    /**
     * Sorts flights in EXACT case-sensitive lexicographic order of flight_id using
     * STABLE CHARACTER-BASED LSD RADIX SORT.
     *
     * Teacher walkthrough:
     *   - Suppose flight IDs are 7-character strings like "B610505", "AA10001", "EM90001"
     *     (and we also handle variable-length IDs seamlessly!).
     *   - Find maxLen = length of the longest flight_id.
     *   - Each character position pos (from rightmost maxLen - 1 down to leftmost 0) gives a
     *     NONNEGATIVE INTEGER DIGIT in [0, 255]:
     *       * If pos < id.length(): digit = id.charAt(pos) & 0xFF  (its exact ASCII code!)
     *       * If pos >= id.length(): digit = 0 (right-padding sentinel so "AA1" < "AA10"!).
     *   - For each character position from RIGHT to LEFT (Least Significant -> Most Significant),
     *     run ONE pass of STABLE COUNTING SORT over digits 0..255!
     *   - Because every pass is stable and every character's exact ASCII code is preserved:
     *       * ZERO collisions!
     *       * Exact case-sensitive lexicographic order for ANY alphanumeric string length!
     *       * 100% STABLE (if two records ever had identical IDs, original order is preserved)!
     *
     * Complexity: O(d * (n + 256)) where d = maxLen (7 for official CSV) -> O(n)!
     */
    public static List<Flight> lsdRadixSortById(List<Flight> flights, boolean trace) {
        lastTraceLog.clear();
        if (flights == null || flights.isEmpty()) {
            if (trace) {
                lastTraceLog.add("[TRACE LSD Radix Sort] Empty input — nothing to sort.");
            }
            return new ArrayList<>();
        }

        int n = flights.size();
        Flight[] current = flights.toArray(new Flight[0]);
        Flight[] buffer = new Flight[n];

        // Find maximum string length d among all flight IDs (never hardcoded to 7!).
        int maxLen = 0;
        for (Flight f : current) {
            int len = f.getFlightId().length();
            if (len > maxLen) {
                maxLen = len;
            }
        }

        if (trace) {
            lastTraceLog.add(String.format(
                    "[TRACE LSD Radix Sort] n=%d flights, maxLen d=%d passes (radix B=%d, right-to-left)",
                    n, maxLen, CHAR_RADIX));
        }

        int[] count = new int[CHAR_RADIX];

        // Run one STABLE counting-sort pass per character position from RIGHT (maxLen-1) to LEFT (0).
        for (int pos = maxLen - 1; pos >= 0; pos--) {
            // Clear frequency array for this pass.
            for (int c = 0; c < CHAR_RADIX; c++) {
                count[c] = 0;
            }

            // Step 1: Frequency count of character at position 'pos' (0 if shorter string).
            for (int i = 0; i < n; i++) {
                int digit = charDigitAt(current[i].getFlightId(), pos);
                count[digit]++;
            }

            // Step 2: Prefix sums.
            for (int c = 1; c < CHAR_RADIX; c++) {
                count[c] += count[c - 1];
            }

            // Step 3: Place RIGHT-TO-LEFT into buffer for STABILITY!
            for (int i = n - 1; i >= 0; i--) {
                int digit = charDigitAt(current[i].getFlightId(), pos);
                buffer[--count[digit]] = current[i];
            }

            // Swap arrays (O(1) pointer swap — avoids allocating a new array every pass!).
            Flight[] tmp = current;
            current = buffer;
            buffer = tmp;

            if (trace) {
                int previewCount = Math.min(5, n);
                StringBuilder sample = new StringBuilder();
                for (int i = 0; i < previewCount; i++) {
                    if (i > 0) sample.append(", ");
                    sample.append(current[i].getFlightId());
                }
                lastTraceLog.add(String.format(
                        "  Pass (char pos=%d): first %d IDs = [%s ... %s]",
                        pos, previewCount, sample, current[n - 1].getFlightId()));
            }
        }

        List<Flight> sorted = new ArrayList<>(n);
        for (Flight f : current) {
            sorted.add(f);
        }
        return sorted;
    }

    /**
     * Extracts the nonnegative integer digit [0..255] at character position 'pos'.
     * Shorter strings get 0 (sentinel smaller than all printable ASCII characters),
     * matching standard lexicographic string order ("AA1" < "AA10").
     */
    private static int charDigitAt(String s, int pos) {
        if (pos >= s.length()) {
            return 0;
        }
        return s.charAt(pos) & 0xFF;
    }

    // =========================================================================
    // 3. DETERMINISTIC NONNEGATIVE INTEGER KEY + BASE-256 NUMERIC LSD RADIX SORT
    // =========================================================================

    /**
     * Derives a deterministic, order-preserving NONNEGATIVE 64-bit integer key from an
     * alphanumeric flight_id (up to 10 characters; official IDs are 7 characters).
     *
     * Character mapping (preserves exact ASCII order '0'-'9' < 'A'-'Z' < 'a'-'z'):
     *   - padding -> 0
     *   - '0'..'9' -> 1..10
     *   - 'A'..'Z' -> 11..36
     *   - 'a'..'z' -> 37..62
     *
     * Because 63^10 = 9.84e17 < Long.MAX_VALUE (9.22e18), every 7-character official ID
     * maps uniquely (bijectively, ZERO collisions!) to a nonnegative long!
     */
    public static long deriveNonnegativeIdKey(String flightId) {
        long key = 0L;
        int limit = Math.min(flightId.length(), 10);
        for (int i = 0; i < 10; i++) {
            int code = 0;
            if (i < limit) {
                char ch = flightId.charAt(i);
                if (ch >= '0' && ch <= '9') {
                    code = 1 + (ch - '0');
                } else if (ch >= 'A' && ch <= 'Z') {
                    code = 11 + (ch - 'A');
                } else if (ch >= 'a' && ch <= 'z') {
                    code = 37 + (ch - 'a');
                } else {
                    code = 1 + (ch % 62);
                }
            }
            key = key * ALPHANUM_BASE + code;
        }
        return key;
    }

    /**
     * Stable base-256 LSD Radix Sort directly on nonnegative long integer keys (8 bytes).
     * Used to demonstrate numeric-key LSD radix sort and for raw integer array benchmarks!
     * Runs in O(8 * (n + 256)) = O(n) time using bit shifts (>>> (byteIdx * 8) & 0xFF).
     */
    public static long[] lsdRadixSortNonnegativeLongs(long[] input) {
        int n = input.length;
        long[] current = new long[n];
        System.arraycopy(input, 0, current, 0, n);
        if (n <= 1) {
            return current;
        }

        long[] buffer = new long[n];
        int[] count = new int[256];

        // A nonnegative signed 64-bit long uses bytes 0..7 (from least significant to most).
        for (int byteIdx = 0; byteIdx < 8; byteIdx++) {
            int shift = byteIdx * 8;
            for (int c = 0; c < 256; c++) {
                count[c] = 0;
            }
            for (int i = 0; i < n; i++) {
                int digit = (int) ((current[i] >>> shift) & 0xFFL);
                count[digit]++;
            }
            // Optimization: if all elements share the exact same byte (e.g. top zero bytes), skip!
            boolean singleBucket = false;
            for (int c = 0; c < 256; c++) {
                if (count[c] == n) {
                    singleBucket = true;
                    break;
                }
            }
            if (singleBucket) {
                continue;
            }
            for (int c = 1; c < 256; c++) {
                count[c] += count[c - 1];
            }
            // Right-to-left placement guarantees STABILITY!
            for (int i = n - 1; i >= 0; i--) {
                int digit = (int) ((current[i] >>> shift) & 0xFFL);
                buffer[--count[digit]] = current[i];
            }
            long[] tmp = current;
            current = buffer;
            buffer = tmp;
        }
        return current;
    }

    // =========================================================================
    // 4. CUSTOM STABLE MERGE SORT — O(n log n) COMPARISON-SORT BASELINE
    // =========================================================================

    /**
     * Our own from-scratch stable Merge Sort (O(n log n) worst-case).
     * Used for:
     *   - Comparison-sort baseline in BENCHMARK (Section 5)
     *   - Internal deterministic sorting (crisis recovery order, airport codes)
     *     so we NEVER rely on library sorting anywhere!
     */
    public static <T> List<T> mergeSort(List<T> items, Comparator<T> comparator) {
        if (items == null || items.size() <= 1) {
            return items == null ? new ArrayList<>() : new ArrayList<>(items);
        }
        @SuppressWarnings("unchecked")
        T[] arr = (T[]) items.toArray();
        @SuppressWarnings("unchecked")
        T[] aux = (T[]) new Object[arr.length];
        mergeSortRange(arr, aux, 0, arr.length - 1, comparator);

        List<T> out = new ArrayList<>(arr.length);
        for (T item : arr) {
            out.add(item);
        }
        return out;
    }

    private static <T> void mergeSortRange(
            T[] arr, T[] aux, int low, int high, Comparator<T> comparator) {
        if (low >= high) {
            return;
        }
        int mid = low + (high - low) / 2;
        mergeSortRange(arr, aux, low, mid, comparator);
        mergeSortRange(arr, aux, mid + 1, high, comparator);
        merge(arr, aux, low, mid, high, comparator);
    }

    private static <T> void merge(
            T[] arr, T[] aux, int low, int mid, int high, Comparator<T> comparator) {
        for (int k = low; k <= high; k++) {
            aux[k] = arr[k];
        }
        int i = low;
        int j = mid + 1;
        for (int k = low; k <= high; k++) {
            if (i > mid) {
                arr[k] = aux[j++];
            } else if (j > high) {
                arr[k] = aux[i++];
            } else if (comparator.compare(aux[i], aux[j]) <= 0) {
                // Using <= (NOT <) keeps left element first on ties -> STABLE!
                arr[k] = aux[i++];
            } else {
                arr[k] = aux[j++];
            }
        }
    }

    // =========================================================================
    // 5. STABILITY DEMONSTRATION & LOWER-BOUND EXPLANATION (FOR CLI & INTERVIEW)
    // =========================================================================

    /**
     * Demonstrates stability concretely on the loaded flights:
     *   1. First sort flights by flight_id using stable LSD Radix Sort.
     *   2. Next sort that result by priority (1..3) using stable Counting Sort.
     *   3. Because Counting Sort is STABLE, all Priority-1 flights STILL appear in exact
     *      ascending flight_id order (same for P2 and P3)!
     */
    public static String formatStabilityAndLowerBoundExplanation(List<Flight> flights) {
        StringBuilder sb = new StringBuilder();
        sb.append("\n--- Stability Verification Example ---\n");
        if (flights != null && flights.size() >= 6) {
            List<Flight> byId = lsdRadixSortById(flights, false);
            List<Flight> byPriorityAfterId = countingSortByPriority(byId, false);

            // Verify that within each priority group, flight_id order was 100% preserved!
            boolean stablePreserved = true;
            for (int i = 1; i < byPriorityAfterId.size(); i++) {
                Flight prev = byPriorityAfterId.get(i - 1);
                Flight curr = byPriorityAfterId.get(i);
                if (prev.getPriority() == curr.getPriority()
                        && prev.getFlightId().compareTo(curr.getFlightId()) > 0) {
                    stablePreserved = false;
                    break;
                }
            }
            sb.append("Pipeline: LSD Radix Sort (by flight_id) -> Counting Sort (by priority 1..3)\n");
            sb.append("Result  : Within every priority tier, flight_id order remained strictly ascending? ")
                    .append(stablePreserved ? "YES (STABILITY VERIFIED!)" : "NO").append("\n");
            sb.append("Sample (first 5 Priority-1 flights after two-stage stable sort):\n");
            int shown = 0;
            for (Flight f : byPriorityAfterId) {
                if (f.getPriority() == 1 && shown < 5) {
                    sb.append("  ").append(f.getFlightId())
                            .append(" (P").append(f.getPriority())
                            .append(", numericKey=").append(deriveNonnegativeIdKey(f.getFlightId()))
                            .append(")\n");
                    shown++;
                }
            }
        }

        sb.append("\n--- Why Comparison Sorts Have an Omega(n log n) Lower Bound ---\n");
        sb.append("1. Any comparison sort decides order solely via binary 'a <= b?' tests,\n");
        sb.append("   forming a binary decision tree that must distinguish all n! permutations.\n");
        sb.append("2. A binary tree with >= n! leaves has height h >= log2(n!) = Omega(n log n).\n");
        sb.append("3. Counting Sort O(n + k) and LSD Radix Sort O(d*(n + B)) fall OUTSIDE the\n");
        sb.append("   comparison model: instead of pairwise comparisons, they use integer keys\n");
        sb.append("   and character digits directly as array indices into k or B buckets in O(1).\n");
        return sb.toString();
    }
}
