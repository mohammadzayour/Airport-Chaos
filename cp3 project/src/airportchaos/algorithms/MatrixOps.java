package airportchaos.algorithms;

import airportchaos.model.Flight;
import airportchaos.model.Status;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * TEACHER'S OVERVIEW — MODULE F: CLASSICAL O(N^3) & STRASSEN MATRIX MULTIPLICATION
 * ================================================================================
 * Given all flights in our dataset, we build an N x N matrix A where:
 *   - Rows and columns are the N unique airport codes in LEXICOGRAPHIC order
 *     (for airport_flights.csv: 14 airports — ATL, BOS, CLT, ..., SFO).
 *   - Entry A[i][j] = NUMBER of flights flying directly from airport i to airport j.
 *     (Remember: the CSV has NO passenger counts, so A stores FLIGHT COUNTS!)
 *
 * WHAT DOES A x A MEAN?
 *   By the definition of matrix multiplication:
 *       (A x A)[i][j] = sum over all intermediate airports k of ( A[i][k] * A[k][j] )
 *   Each term A[i][k] * A[k][j] counts pairs of (flight from i->k, flight from k->j).
 *   Therefore, (A x A)[i][j] is a TWO-LEG ROUTE-COUNT PROXY from airport i to airport j!
 *   IMPORTANT DISCLAIMER (from Section 3F):
 *     It is NOT passenger flow and NOT guaranteed feasible connections (because it does
 *     not check whether leg 1 lands before leg 2 departs!).
 *
 * ================================================================================
 * HOW STRASSEN'S ALGORITHM WORKS (AND WHY IT'S FAMOUS!)
 * ================================================================================
 * Classical matrix multiplication computes 8 half-size submatrix products:
 *     T(N) = 8 * T(N/2) + O(N^2)   ==>   Theta(N^3)
 *
 * Volker Strassen (1969) discovered a brilliant algebra trick: by cleverly adding and
 * subtracting quadrants FIRST, you only need SEVEN (7) recursive multiplications instead
 * of 8!
 *     T(N) = 7 * T(N/2) + O(N^2)   ==>   Theta(N^(log2 7)) ≈ Theta(N^2.807)
 *
 * WHAT IF N IS NOT A POWER OF 2 (like N = 14 airports, or N = 3, 5, 7)?
 *   1. ZERO-PAD both A and B up to M x M where M is the next power of 2 >= N
 *      (for example, 14 -> 16, or 5 -> 8). Adding zeros on the bottom and right NEVER
 *      changes the top-left N x N product!
 *   2. Run recursive Strassen down until submatrix size <= CUTOFF, where we switch to
 *      classical multiplication!
 *   3. CROP the resulting M x M matrix back down to the original N x N size!
 *
 * WHY DOES STRASSEN LOSE TO CLASSICAL ON SMALL N? (CLASSIC INTERVIEW QUESTION!)
 *   - Classical O(N^3) has a TINY constant factor (just multiply & add in tight loops,
 *     great CPU cache locality, zero extra memory allocations!).
 *   - Strassen performs 18 matrix additions/subtractions AND allocates temporary quadrant
 *     arrays at EVERY recursive level!
 *   - For small N (like 14, 32, or 64), that huge overhead dwarfs saving 1 out of 8
 *     multiplications. That's why real implementations use a RECURSION CUTOFF (stopping
 *     Strassen recursion when size <= cutoff and finishing with classical multiplication)!
 */
public final class MatrixOps {

    /**
     * Documented default recursion cutoff for general/benchmark use:
     * when a submatrix shrinks to <= 32x32, classical multiplication beats Strassen's
     * addition/allocation overhead.
     */
    public static final int DEFAULT_CUTOFF = 32;

    /**
     * Smaller cutoff used when demonstrating Strassen on the 14x14 official airport matrix
     * (padded 14 -> 16 -> splits into 8 -> splits into 4 -> base classical), so the
     * 7-subproduct recursion genuinely executes during ANALYZE!
     */
    public static final int DEMO_CUTOFF = 4;

    /** Holds the constructed N x N airport matrix A along with its sorted airport labels. */
    public static final class RouteMatrixData {
        public final List<String> airports;
        public final long[][] matrixA;
        public final int activeFlightCount;

        public RouteMatrixData(List<String> airports, long[][] matrixA, int activeFlightCount) {
            this.airports = airports;
            this.matrixA = matrixA;
            this.activeFlightCount = activeFlightCount;
        }
    }

    private MatrixOps() {
    }

    // =========================================================================
    // 1. BUILD N x N ORIGIN-TO-DESTINATION FLIGHT-COUNT MATRIX A
    // =========================================================================

    /**
     * Extracts all unique airport codes (origins & destinations) from the loaded flights,
     * sorts them in lexicographic order using our own Merge Sort (no library sort!),
     * and counts direct active (non-cancelled) flights A[originIdx][destIdx].
     */
    public static RouteMatrixData buildFlightCountMatrix(List<Flight> allFlights) {
        List<String> uniqueAirports = new ArrayList<>();
        for (Flight f : allFlights) {
            addIfAbsent(uniqueAirports, f.getOrigin());
            addIfAbsent(uniqueAirports, f.getDestination());
        }

        // Sort airport codes lexicographically using our own Merge Sort (no library sort).
        List<String> sortedAirports = SortingAlgorithms.mergeSort(uniqueAirports, String::compareTo);
        int n = sortedAirports.size();
        long[][] matrixA = new long[n][n];

        int activeCount = 0;
        for (Flight f : allFlights) {
            if (f.getStatus() == Status.CANCELLED) {
                continue; // Only count active (SCHEDULED / DELAYED) flights in operational route matrix.
            }
            int i = binarySearchString(sortedAirports, f.getOrigin());
            int j = binarySearchString(sortedAirports, f.getDestination());
            matrixA[i][j]++;
            activeCount++;
        }

        return new RouteMatrixData(sortedAirports, matrixA, activeCount);
    }

    private static void addIfAbsent(List<String> list, String code) {
        for (String existing : list) {
            if (existing.equals(code)) {
                return;
            }
        }
        list.add(code);
    }

    private static int binarySearchString(List<String> sorted, String target) {
        int lo = 0;
        int hi = sorted.size() - 1;
        while (lo <= hi) {
            int mid = lo + (hi - lo) / 2;
            int cmp = sorted.get(mid).compareTo(target);
            if (cmp == 0) return mid;
            if (cmp < 0) lo = mid + 1;
            else hi = mid - 1;
        }
        throw new IllegalStateException("Airport code missing from sorted list: " + target);
    }

    // =========================================================================
    // 2. CLASSICAL O(N^3) MATRIX MULTIPLICATION
    // =========================================================================

    /**
     * Multiplies two square N x N matrices A and B in O(N^3) time.
     *
     * Teacher performance tip:
     *   Notice the loop order is i -> k -> j (instead of i -> j -> k)!
     *   Why? Because in Java, a 2D array is stored row-by-row in memory.
     *   Looping j on the innermost loop walks across row B[k] and row C[i] sequentially
     *   (great CPU cache locality!), AND if A[i][k] == 0 we skip the whole inner loop!
     */
    public static long[][] classicalMultiply(long[][] a, long[][] b) {
        validateSquarePair(a, b);
        int n = a.length;
        long[][] c = new long[n][n];

        for (int i = 0; i < n; i++) {
            long[] aRow = a[i];
            long[] cRow = c[i];
            for (int k = 0; k < n; k++) {
                long aik = aRow[k];
                if (aik == 0L) {
                    continue;
                }
                long[] bRow = b[k];
                for (int j = 0; j < n; j++) {
                    cRow[j] += aik * bRow[j];
                }
            }
        }
        return c;
    }

    // =========================================================================
    // 3. RECURSIVE STRASSEN MULTIPLICATION (7 SUBPRODUCTS + PAD + CROP + CUTOFF)
    // =========================================================================

    /** Strassen multiplication using the documented default cutoff (32). */
    public static long[][] strassenMultiply(long[][] a, long[][] b) {
        return strassenMultiply(a, b, DEFAULT_CUTOFF);
    }

    /**
     * Multiplies two square N x N matrices A and B using recursive Strassen's algorithm:
     *   1. Zero-pad A and B up to M x M where M = nextPowerOfTwo(N).
     *   2. Run Strassen recursion with 7 subproducts down to the given recursion cutoff.
     *   3. Crop the M x M result back to N x N!
     */
    public static long[][] strassenMultiply(long[][] a, long[][] b, int cutoff) {
        validateSquarePair(a, b);
        if (cutoff < 1) {
            throw new IllegalArgumentException("Strassen recursion cutoff must be >= 1");
        }
        int n = a.length;
        if (n == 0) {
            return new long[0][0];
        }
        if (n <= cutoff) {
            return classicalMultiply(a, b);
        }

        // Step 1: Zero-pad to next power of 2 (e.g., 14 -> 16, 5 -> 8, 8 -> 8).
        int paddedSize = nextPowerOfTwo(n);
        long[][] aPad = padMatrix(a, paddedSize);
        long[][] bPad = padMatrix(b, paddedSize);

        // Step 2: Execute recursive 7-product Strassen on power-of-2 matrices.
        long[][] cPad = strassenRecursive(aPad, bPad, cutoff);

        // Step 3: Crop back to the exact original N x N dimensions!
        return cropMatrix(cPad, n);
    }

    /**
     * Core Strassen recursion for power-of-two size m x m matrices.
     *
     * The 7 Strassen Products:
     *   M1 = (A11 + A22) * (B11 + B22)
     *   M2 = (A21 + A22) * B11
     *   M3 = A11 * (B12 - B22)
     *   M4 = A22 * (B21 - B11)
     *   M5 = (A11 + A12) * B22
     *   M6 = (A21 - A11) * (B11 + B12)
     *   M7 = (A12 - A22) * (B21 + B22)
     *
     * Recombining into C's 4 quadrants (algebraically cancels all extra cross-terms!):
     *   C11 = M1 + M4 - M5 + M7
     *   C12 = M3 + M5
     *   C21 = M2 + M4
     *   C22 = M1 - M2 + M3 + M6
     */
    private static long[][] strassenRecursive(long[][] a, long[][] b, int cutoff) {
        int m = a.length;

        // Base case: below recursion cutoff (or 1x1), classical multiplication is faster!
        if (m <= cutoff || m == 1) {
            return classicalMultiply(a, b);
        }

        int h = m / 2; // Half-dimension (exact because m is a power of 2 >= 2)

        // Split A and B into four h x h quadrants each.
        long[][] a11 = new long[h][h];
        long[][] a12 = new long[h][h];
        long[][] a21 = new long[h][h];
        long[][] a22 = new long[h][h];
        long[][] b11 = new long[h][h];
        long[][] b12 = new long[h][h];
        long[][] b21 = new long[h][h];
        long[][] b22 = new long[h][h];

        for (int i = 0; i < h; i++) {
            for (int j = 0; j < h; j++) {
                a11[i][j] = a[i][j];
                a12[i][j] = a[i][j + h];
                a21[i][j] = a[i + h][j];
                a22[i][j] = a[i + h][j + h];

                b11[i][j] = b[i][j];
                b12[i][j] = b[i][j + h];
                b21[i][j] = b[i + h][j];
                b22[i][j] = b[i + h][j + h];
            }
        }

        // Compute the 7 recursive Strassen products (only 7 recursive calls, NOT 8!).
        long[][] m1 = strassenRecursive(add(a11, a22), add(b11, b22), cutoff);
        long[][] m2 = strassenRecursive(add(a21, a22), b11, cutoff);
        long[][] m3 = strassenRecursive(a11, sub(b12, b22), cutoff);
        long[][] m4 = strassenRecursive(a22, sub(b21, b11), cutoff);
        long[][] m5 = strassenRecursive(add(a11, a12), b22, cutoff);
        long[][] m6 = strassenRecursive(sub(a21, a11), add(b11, b12), cutoff);
        long[][] m7 = strassenRecursive(sub(a12, a22), add(b21, b22), cutoff);

        // Assemble the 4 quadrants of C into the full m x m output matrix.
        long[][] c = new long[m][m];
        for (int i = 0; i < h; i++) {
            for (int j = 0; j < h; j++) {
                c[i][j]         = m1[i][j] + m4[i][j] - m5[i][j] + m7[i][j]; // C11
                c[i][j + h]     = m3[i][j] + m5[i][j];                       // C12
                c[i + h][j]     = m2[i][j] + m4[i][j];                       // C21
                c[i + h][j + h] = m1[i][j] - m2[i][j] + m3[i][j] + m6[i][j]; // C22
            }
        }
        return c;
    }

    // --- Helper matrix arithmetic operations ---

    private static long[][] add(long[][] x, long[][] y) {
        int n = x.length;
        long[][] out = new long[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                out[i][j] = x[i][j] + y[i][j];
            }
        }
        return out;
    }

    private static long[][] sub(long[][] x, long[][] y) {
        int n = x.length;
        long[][] out = new long[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                out[i][j] = x[i][j] - y[i][j];
            }
        }
        return out;
    }

    public static int nextPowerOfTwo(int n) {
        int p = 1;
        while (p < n) {
            p <<= 1;
        }
        return p;
    }

    private static long[][] padMatrix(long[][] src, int newSize) {
        if (src.length == newSize) {
            return src;
        }
        long[][] padded = new long[newSize][newSize]; // Java initializes all cells to 0L automatically!
        for (int i = 0; i < src.length; i++) {
            System.arraycopy(src[i], 0, padded[i], 0, src.length);
        }
        return padded;
    }

    private static long[][] cropMatrix(long[][] src, int targetSize) {
        if (src.length == targetSize) {
            return src;
        }
        long[][] cropped = new long[targetSize][targetSize];
        for (int i = 0; i < targetSize; i++) {
            System.arraycopy(src[i], 0, cropped[i], 0, targetSize);
        }
        return cropped;
    }

    private static void validateSquarePair(long[][] a, long[][] b) {
        if (a == null || b == null || a.length != b.length) {
            throw new IllegalArgumentException("Matrices must be non-null and have equal square size");
        }
        int n = a.length;
        for (int i = 0; i < n; i++) {
            if (a[i].length != n || b[i].length != n) {
                throw new IllegalArgumentException("Matrices must be square (N x N)");
            }
        }
    }

    /** Returns true iff matrices X and Y have identical dimensions and identical entries. */
    public static boolean matricesEqual(long[][] x, long[][] y) {
        if (x == null || y == null || x.length != y.length) {
            return false;
        }
        for (int i = 0; i < x.length; i++) {
            if (x[i].length != y[i].length) {
                return false;
            }
            for (int j = 0; j < x[i].length; j++) {
                if (x[i][j] != y[i][j]) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Generates a deterministic random N x N matrix for tests and benchmarks. */
    public static long[][] randomMatrix(int n, long seed) {
        Random rng = new Random(seed);
        long[][] m = new long[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                m[i][j] = rng.nextInt(10);
            }
        }
        return m;
    }

    // =========================================================================
    // 4. FORMATTED ANALYZE REPORT FOR A AND A x A
    // =========================================================================

    /**
     * Runs both classical O(N^3) and Strassen (padding N -> nextPow2, demo cutoff=4, cropping)
     * on A x A, verifies exact agreement, and formats a readable report.
     */
    public static String formatAirportMatrixReport(List<Flight> allFlights) {
        RouteMatrixData data = buildFlightCountMatrix(allFlights);
        int n = data.airports.size();
        int padded = nextPowerOfTwo(n);

        long[][] classical = classicalMultiply(data.matrixA, data.matrixA);
        long[][] strassen = strassenMultiply(data.matrixA, data.matrixA, DEMO_CUTOFF);
        boolean match = matricesEqual(classical, strassen);

        // Also run a quick odd/even random-matrix sanity check (3x3, 4x4, 5x5, 7x7, cutoff=1).
        boolean smallRandomMatch = true;
        int[] checkSizes = {3, 4, 5, 7};
        for (int sz : checkSizes) {
            long[][] r1 = randomMatrix(sz, 100L + sz);
            long[][] r2 = randomMatrix(sz, 200L + sz);
            if (!matricesEqual(classicalMultiply(r1, r2), strassenMultiply(r1, r2, 1))) {
                smallRandomMatch = false;
            }
        }

        StringBuilder sb = new StringBuilder();
        sb.append("=== Module F: Classical O(N^3) vs Strassen Matrix Multiplication (A x A) ===\n");
        sb.append(String.format("Unique airports N : %d %s%n", n, data.airports));
        sb.append(String.format("Active flights in A: %d direct flights%n", data.activeFlightCount));
        sb.append(String.format("Strassen details  : zero-padded %dx%d -> %dx%d, demo cutoff=%d (benchmark default=%d), cropped back to %dx%d%n",
                n, n, padded, padded, DEMO_CUTOFF, DEFAULT_CUTOFF, n, n));
        sb.append("Meaning of A x A  : Two-leg route-count proxy (sum_k A[i][k]*A[k][j]).\n");
        sb.append("                    NOTE: NOT a passenger-flow or guaranteed connection count!\n");
        sb.append("Classical == Strassen on A x A          : ").append(match ? "YES (EXACT MATCH)" : "MISMATCH!").append("\n");
        sb.append("Classical == Strassen on 3,4,5,7 random : ").append(smallRandomMatch ? "YES (EXACT MATCH)" : "MISMATCH!").append("\n\n");

        // Print the direct flight-count matrix A
        sb.append("Matrix A (Direct Flight Counts, origin rows x destination cols):\n");
        appendMatrix(sb, data.airports, data.matrixA);

        // Print the two-leg route-count proxy A x A
        sb.append("\nMatrix A x A (Two-Leg Route-Count Proxy):\n");
        appendMatrix(sb, data.airports, classical);

        // Find top 3 two-leg origin -> destination pairs (excluding i == j round trips)
        long maxTwoLeg = -1;
        String bestPair = "N/A";
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                if (i != j && classical[i][j] > maxTwoLeg) {
                    maxTwoLeg = classical[i][j];
                    bestPair = data.airports.get(i) + " -> * -> " + data.airports.get(j);
                }
            }
        }
        sb.append(String.format("%nHighest distinct-airport two-leg proxy: %s (%d two-leg route pairs)%n",
                bestPair, maxTwoLeg));
        sb.append("Why Strassen loses on small N: 18 matrix additions/subtractions + quadrant\n");
        sb.append("allocations per recursive level outweigh saving 1/8 multiplications until N is large.");
        return sb.toString();
    }

    private static void appendMatrix(StringBuilder sb, List<String> labels, long[][] m) {
        sb.append("     ");
        for (String col : labels) {
            sb.append(String.format("%4s", col));
        }
        sb.append("\n");
        for (int i = 0; i < labels.size(); i++) {
            sb.append(String.format("%4s ", labels.get(i)));
            for (int j = 0; j < labels.size(); j++) {
                sb.append(String.format("%4d", m[i][j]));
            }
            sb.append("\n");
        }
    }
}
