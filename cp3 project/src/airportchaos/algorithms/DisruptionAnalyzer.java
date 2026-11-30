package airportchaos.algorithms;

import airportchaos.model.Flight;
import airportchaos.model.Status;
import airportchaos.util.TimeUtil;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * TEACHER'S OVERVIEW — MODULE E: DIVIDE-AND-CONQUER DISRUPTION ANALYSIS (MAX SUBARRAY)
 * ====================================================================================
 * Suppose a storm or runway closure delayed or cancelled a bunch of flights today.
 * Management asks: "Which CONTIGUOUS block of 5-minute time buckets suffered the
 *                   HIGHEST total disruption load?"
 *
 * HOW WE BUILD THE BUCKET ARRAY:
 * ------------------------------
 *   - On the simulation date (derived dynamically from the loaded CSV — e.g. 2026-11-27,
 *     NEVER hardcoded!), we divide the day into 5-minute buckets:
 *       bucket 0   = [00:00, 00:05)
 *       bucket 1   = [00:05, 00:10)
 *       ...
 *       bucket 287 = [23:55, 24:00)   (24 hours * 12 buckets/hour = 288 buckets per day)
 *   - For each flight whose CURRENT status is DELAYED or CANCELLED:
 *       Look at its ORIGINAL scheduled start time -> find its 5-minute bucket -> add +1!
 *   - Notice: Flights still SCHEDULED contribute 0.
 *
 * HOW DIVIDE-AND-CONQUER MAXIMUM SUBARRAY WORKS (CLRS Chapter 4.1):
 * -----------------------------------------------------------------
 * Given an array A[low .. high], the maximum-sum contiguous subarray MUST lie in one of
 * THREE places:
 *   1. Entirely in the LEFT half  : A[low .. mid]          -> solve recursively: T(n/2)
 *   2. Entirely in the RIGHT half : A[mid+1 .. high]       -> solve recursively: T(n/2)
 *   3. CROSSING the midpoint      : starts <= mid, ends >= mid+1 -> solve in linear scan O(n)!
 *
 *   To find the best CROSSING subarray in O(n):
 *     - Walk LEFT from mid down to low, tracking the best prefix sum ending at mid.
 *     - Walk RIGHT from mid+1 up to high, tracking the best suffix sum starting at mid+1.
 *     - Glue those two halves together! Total work across [low..high] is O(n).
 *
 * RECURRENCE RELATION & MASTER THEOREM:
 * -------------------------------------
 *     T(n) = 2 * T(n / 2) + O(n)
 *   Compare with Master Theorem T(n) = a * T(n / b) + f(n):
 *     a = 2, b = 2  ==>  n^(log_b(a)) = n^(log_2(2)) = n^1 = n.
 *     Since f(n) = Theta(n) = Theta(n^(log_b(a))), Master Theorem Case 2 applies:
 *     T(n) = Theta(n log n)!
 *   Compare that with our brute-force reference check, which tries all O(n^2) pairs (i, j)
 *   and takes Theta(n^2) time!
 *
 * IMPORTANT SUBTLETY — TIE-BREAKING ON NONNEGATIVE ARRAYS & ALL-ZERO ARRAYS:
 * --------------------------------------------------------------------------
 * Because disruption counts are always >= 0, adding extra 0-buckets on the left or right
 * does NOT change the sum! Example: [0, 0, 5, 3, 0, 0] has max sum 8 for BOTH [2..3] and [0..5]!
 * To always pinpoint the TIGHTEST disruption window (and ensure D&C and O(n^2) brute force
 * return the EXACT SAME indices on EVERY array!), we use this canonical tie-breaker:
 *   1. Larger sum wins.
 *   2. If sum is tied -> SHORTER length (end - start) wins! (Strips useless leading/trailing 0s!)
 *   3. If sum and length are tied -> EARLIER start index wins!
 *
 * ALL-ZERO ARRAY HANDLING:
 *   If no flights are delayed or cancelled, every bucket is 0.
 *   Both D&C and the O(n^2) reference check return total = 0, startIndex = 0, endIndex = 0
 *   (shortest length 1, earliest index 0), and our report explicitly flags allZero = true!
 */
public final class DisruptionAnalyzer {

    /** Bucket width required by Section 3E: 5 minutes. */
    public static final int BUCKET_MINUTES = 5;

    /** Result of a maximum-subarray query (inclusive indices [startIndex .. endIndex]). */
    public static final class SubarrayResult {
        public final int startIndex;
        public final int endIndex;
        public final long sum;

        public SubarrayResult(int startIndex, int endIndex, long sum) {
            this.startIndex = startIndex;
            this.endIndex = endIndex;
            this.sum = sum;
        }

        public int length() {
            return endIndex - startIndex + 1;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof SubarrayResult other)) return false;
            return startIndex == other.startIndex
                    && endIndex == other.endIndex
                    && sum == other.sum;
        }

        @Override
        public int hashCode() {
            int result = Integer.hashCode(startIndex);
            result = 31 * result + Integer.hashCode(endIndex);
            result = 31 * result + Long.hashCode(sum);
            return result;
        }

        @Override
        public String toString() {
            return String.format("[%d..%d] (len=%d, sum=%d)", startIndex, endIndex, length(), sum);
        }
    }

    /** Full disruption report combining bucket array, D&C result, and O(n^2) verification. */
    public static final class DisruptionReport {
        public final LocalDateTime baseTime;
        public final int[] buckets;
        public final boolean allZero;
        public final SubarrayResult divideAndConquer;
        public final SubarrayResult bruteForceReference;
        public final boolean referenceMatches;

        public DisruptionReport(
                LocalDateTime baseTime,
                int[] buckets,
                boolean allZero,
                SubarrayResult divideAndConquer,
                SubarrayResult bruteForceReference) {
            this.baseTime = baseTime;
            this.buckets = buckets;
            this.allZero = allZero;
            this.divideAndConquer = divideAndConquer;
            this.bruteForceReference = bruteForceReference;
            this.referenceMatches = divideAndConquer.equals(bruteForceReference);
        }

        public LocalDateTime windowStart() {
            return TimeUtil.plusMinutes(baseTime, (long) divideAndConquer.startIndex * BUCKET_MINUTES);
        }

        public LocalDateTime windowEnd() {
            return TimeUtil.plusMinutes(baseTime, (long) (divideAndConquer.endIndex + 1) * BUCKET_MINUTES);
        }

        public String formatReport() {
            StringBuilder sb = new StringBuilder();
            sb.append("=== Module E: Divide-and-Conquer Disruption Analysis (5-Minute Buckets) ===\n");
            sb.append(String.format("Bucket grid       : %d buckets starting %s (5-min width)%n",
                    buckets.length, TimeUtil.format(baseTime)));
            if (allZero) {
                sb.append("Disruption status : ALL-ZERO ARRAY (0 DELAYED or CANCELLED flights).\n");
                sb.append(String.format("Consistent result : indices [%d..%d], window [%s, %s), total load = %d%n",
                        divideAndConquer.startIndex, divideAndConquer.endIndex,
                        TimeUtil.format(windowStart()), TimeUtil.format(windowEnd()),
                        divideAndConquer.sum));
            } else {
                sb.append(String.format("Peak D&C range    : buckets [%d..%d] (%d buckets)%n",
                        divideAndConquer.startIndex, divideAndConquer.endIndex, divideAndConquer.length()));
                sb.append(String.format("Peak timestamps   : [%s, %s)%n",
                        TimeUtil.format(windowStart()), TimeUtil.format(windowEnd())));
                sb.append(String.format("Max disruption sum: %d disrupted flights (DELAYED + CANCELLED)%n",
                        divideAndConquer.sum));
            }
            sb.append(String.format("O(n^2) Reference  : %s -> MATCHES D&C? %s%n",
                    bruteForceReference, referenceMatches ? "YES (EXACT MATCH)" : "MISMATCH!"));
            sb.append("Recurrence        : T(n) = 2*T(n/2) + O(n) => Theta(n log n) via Master Theorem Case 2\n");
            sb.append("                    (a=2, b=2, n^(log_2 2) = n = f(n)), vs Theta(n^2) brute-force check.");
            return sb.toString();
        }
    }

    private DisruptionAnalyzer() {
    }

    /**
     * Builds the 5-minute disruption-load bucket array from the loaded flights and runs
     * BOTH the Divide-and-Conquer algorithm AND the O(n^2) reference check!
     */
    public static DisruptionReport analyze(List<Flight> allFlights) {
        if (allFlights == null || allFlights.isEmpty()) {
            LocalDateTime fallbackBase = LocalDate.of(2026, 11, 27).atStartOfDay();
            int[] emptyBuckets = new int[288];
            SubarrayResult dc = maxSubarrayDivideAndConquer(emptyBuckets);
            SubarrayResult bf = maxSubarrayBruteForce(emptyBuckets);
            return new DisruptionReport(fallbackBase, emptyBuckets, true, dc, bf);
        }

        // Dynamically detect the simulation date span (never hardcode 2026-11-27!).
        LocalDate minDate = allFlights.get(0).getOriginalStartTime().toLocalDate();
        LocalDate maxDate = minDate;
        for (Flight f : allFlights) {
            LocalDate d = f.getOriginalStartTime().toLocalDate();
            if (d.isBefore(minDate)) minDate = d;
            if (d.isAfter(maxDate)) maxDate = d;
        }

        LocalDateTime baseTime = minDate.atStartOfDay();
        LocalDateTime endExclusive = maxDate.plusDays(1).atStartOfDay();
        int numBuckets = (int) (TimeUtil.minutesBetween(baseTime, endExclusive) / BUCKET_MINUTES);
        int[] buckets = new int[numBuckets];

        boolean allZero = true;
        for (Flight f : allFlights) {
            // Section 3E: Count flights whose current status is DELAYED or CANCELLED,
            // placed into the 5-minute bucket of their ORIGINAL scheduled start time!
            if (f.getStatus() == Status.DELAYED || f.getStatus() == Status.CANCELLED) {
                long minutesSinceBase = TimeUtil.minutesBetween(baseTime, f.getOriginalStartTime());
                int idx = (int) (minutesSinceBase / BUCKET_MINUTES);
                if (idx >= 0 && idx < numBuckets) {
                    buckets[idx]++;
                    allZero = false;
                }
            }
        }

        SubarrayResult dc = maxSubarrayDivideAndConquer(buckets);
        SubarrayResult bf = maxSubarrayBruteForce(buckets);
        return new DisruptionReport(baseTime, buckets, allZero, dc, bf);
    }

    // =========================================================================
    // DIVIDE-AND-CONQUER MAXIMUM SUBARRAY — Theta(n log n)
    // =========================================================================

    /**
     * Public entry point for Divide-and-Conquer Maximum Subarray on ANY non-empty int[].
     * Works on nonnegative arrays, all-zero arrays, AND general positive/negative arrays!
     */
    public static SubarrayResult maxSubarrayDivideAndConquer(int[] arr) {
        if (arr == null || arr.length == 0) {
            throw new IllegalArgumentException("Array must be non-empty");
        }
        return solveDC(arr, 0, arr.length - 1);
    }

    /**
     * Recursive D&C solver for subarray A[low .. high].
     * Recurrence: T(n) = 2*T(n/2) + O(n) => Theta(n log n).
     */
    private static SubarrayResult solveDC(int[] arr, int low, int high) {
        // Base case: a 1-element range has only one possible subarray — itself!
        if (low == high) {
            return new SubarrayResult(low, high, arr[low]);
        }

        int mid = low + (high - low) / 2;

        // 1. Conquer LEFT half  -> T(n/2)
        SubarrayResult left = solveDC(arr, low, mid);

        // 2. Conquer RIGHT half -> T(n/2)
        SubarrayResult right = solveDC(arr, mid + 1, high);

        // 3. Combine: find best subarray that CROSSES between mid and mid+1 -> O(n)
        SubarrayResult cross = maxCrossingSubarray(arr, low, mid, high);

        // Return the best of the 3 candidates using our deterministic canonical tie-breaker!
        SubarrayResult best = isBetter(left, right) ? left : right;
        if (isBetter(cross, best)) {
            best = cross;
        }
        return best;
    }

    /**
     * Finds the maximum-sum subarray crossing the midpoint (must contain BOTH arr[mid]
     * and arr[mid + 1]) in linear O(high - low + 1) time!
     *
     * Teacher note on strict '>':
     *   When extending outward from mid, we ONLY update maxLeft / maxRight if the new sum
     *   is STRICTLY GREATER ('>') than the previous best. That guarantees we pick the
     *   SHORTEST possible crossing subarray achieving the max sum (no extra trailing zeros!).
     */
    private static SubarrayResult maxCrossingSubarray(int[] arr, int low, int mid, int high) {
        // Scan LEFT from mid down to low.
        long leftBestSum = Long.MIN_VALUE;
        long running = 0L;
        int bestLeft = mid;
        for (int i = mid; i >= low; i--) {
            running += arr[i];
            if (running > leftBestSum) { // strict '>' -> keeps bestLeft as close to mid as possible!
                leftBestSum = running;
                bestLeft = i;
            }
        }

        // Scan RIGHT from mid + 1 up to high.
        long rightBestSum = Long.MIN_VALUE;
        running = 0L;
        int bestRight = mid + 1;
        for (int j = mid + 1; j <= high; j++) {
            running += arr[j];
            if (running > rightBestSum) { // strict '>' -> keeps bestRight as close to mid+1 as possible!
                rightBestSum = running;
                bestRight = j;
            }
        }

        return new SubarrayResult(bestLeft, bestRight, leftBestSum + rightBestSum);
    }

    // =========================================================================
    // O(n^2) BRUTE-FORCE REFERENCE CHECK
    // =========================================================================

    /**
     * Simple O(n^2) reference implementation that tries EVERY possible start index i
     * and end index j >= i, keeping a running sum so the inner loop is O(1) per step.
     *
     * Uses the EXACT SAME canonical tie-breaker (isBetter) as Divide-and-Conquer so
     * tests can assert exact equality of (startIndex, endIndex, sum)!
     */
    public static SubarrayResult maxSubarrayBruteForce(int[] arr) {
        if (arr == null || arr.length == 0) {
            throw new IllegalArgumentException("Array must be non-empty");
        }
        SubarrayResult best = new SubarrayResult(0, 0, arr[0]);

        for (int i = 0; i < arr.length; i++) {
            long running = 0L;
            for (int j = i; j < arr.length; j++) {
                running += arr[j];
                SubarrayResult candidate = new SubarrayResult(i, j, running);
                if (isBetter(candidate, best)) {
                    best = candidate;
                }
            }
        }
        return best;
    }

    /**
     * Canonical deterministic comparator between two subarray candidates:
     *   1. Higher sum wins.
     *   2. On equal sum, SHORTER length wins (strips useless leading/trailing zeros!).
     *   3. On equal sum and length, EARLIER startIndex wins.
     */
    private static boolean isBetter(SubarrayResult candidate, SubarrayResult currentBest) {
        if (candidate.sum != currentBest.sum) {
            return candidate.sum > currentBest.sum;
        }
        if (candidate.length() != currentBest.length()) {
            return candidate.length() < currentBest.length();
        }
        return candidate.startIndex < currentBest.startIndex;
    }
}
