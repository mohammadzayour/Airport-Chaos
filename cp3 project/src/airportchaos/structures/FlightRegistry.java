package airportchaos.structures;

import airportchaos.model.Flight;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Random;

/**
 * TEACHER'S OVERVIEW — MODULE A: FLIGHT REGISTRY (UNIVERSAL HASHING + OPEN ADDRESSING)
 * ====================================================================================
 * Think of a hash table like a hallway of 'm' numbered lockers (0, 1, 2, ..., m - 1).
 * When we want to store or find a flight like "B610505", instead of checking lockers
 * one by one from locker 0 (which takes O(n) time), we run a fast math formula —
 * called a HASH FUNCTION — on "B610505" to jump straight to its home locker in O(1) time!
 *
 * WHY NOT USE Java's built-in HashMap?
 *   Because the project forbids using built-in maps/dictionaries as the primary registry.
 *   We are building our own hash table from scratch using ONLY a plain Java array (Slot[]).
 *
 * HOW OUR HASH FUNCTION WORKS (TWO STEPS):
 * ----------------------------------------
 * Step 1 — String-to-Integer Encoding (Deterministic, Case-Sensitive, Collision-Aware):
 *   Our keys are alphanumeric strings like "B610505" (NOT integers).
 *   To plug a string into the universal hashing formula h(k) = ((a*k + b) mod p) mod m,
 *   we first convert the string into a nonnegative integer k in [0, p - 1] using
 *   POLYNOMIAL ROLLING ENCODING:
 *       k = (c_0 * R^(L-1) + c_1 * R^(L-2) + ... + c_{L-1}) mod p
 *   where:
 *     - c_i is the exact ASCII/Unicode value of character i (so 'A'=65 != 'a'=97, preserving
 *       case sensitivity!).
 *     - R = 131 (a prime base strictly larger than all 128 standard ASCII codes).
 *     - p = 2,147,483,647 = 2^31 - 1 (a Mersenne prime!).
 *   Collision-awareness: Even though 2^31 - 1 is huge, two very different strings could
 *   theoretically encode to the same integer k mod p. Therefore, whenever we look up,
 *   insert, or delete, we ALWAYS compare the FULL ORIGINAL STRING (slot.key.equals(flightId))
 *   so encoding collisions can NEVER cause a false match!
 *
 * Step 2 — Universal Hashing:
 *       h(k) = ((a * k + b) mod p) mod m
 *   Parameters:
 *     - p = 2,147,483,647 (2^31 - 1, prime)
 *     - a in {1, 2, ..., p - 1}   (must be NON-ZERO! If a == 0, every key hashes to b mod m!)
 *     - b in {0, 1, ..., p - 1}
 *     - m = table capacity (a prime number < p, growing via nextPrime(2 * m) on rehash)
 *
 *   WHY NO INTEGER OVERFLOW?
 *     In Java, a 64-bit signed 'long' holds up to 9.22 x 10^18.
 *     Because a < 2.15 x 10^9 and k < 2.15 x 10^9, the product a * k + b is at most
 *     ~4.61 x 10^18, which is less than HALF of Long.MAX_VALUE! It NEVER overflows!
 *
 *   WHY UNIVERSAL HASHING?
 *     For any two distinct encoded keys k1 != k2, choosing (a, b) from the universal family
 *     guarantees Pr[h(k1) == h(k2)] <= 1/m (specifically ceil(p/m)/p). No fixed input
 *     pattern can systematically attack the hash function.
 *
 * COLLISION RESOLUTION — OPEN ADDRESSING WITH LINEAR PROBING & TOMBSTONES:
 * ------------------------------------------------------------------------
 * What if two flights hash to the same home locker (a COLLISION)?
 *   With LINEAR PROBING, if locker 'home' is taken, we simply check:
 *       home, (home + 1) % m, (home + 2) % m, ...
 *   until we find an open spot (for insert) or the key / an EMPTY slot (for search).
 *
 * WHY DO WE NEED TOMBSTONES (State.DELETED) ON DELETION?
 *   Suppose Flight X and Flight Y both hash to locker 5.
 *     - X goes in locker 5.
 *     - Y collides at 5 and probes into locker 6.
 *   Now suppose we DELETE Flight X!
 *     - If we set locker 5 back to EMPTY, then later when we search for Y:
 *       we jump to locker 5, see EMPTY, and STOP — falsely thinking Y doesn't exist!
 *     - Instead, we put a TOMBSTONE (State.DELETED) in locker 5!
 *       A tombstone means: "Someone used to live here. Searches MUST keep walking past me,
 *       but future insertions MAY recycle this locker (after verifying the new key isn't
 *       already sitting further down the chain!)."
 *
 * REHASHING (DYNAMIC RESIZING):
 * -----------------------------
 * As the table fills up (load factor alpha = size / m approaches 1), linear probing
 * suffers from PRIMARY CLUSTERING (long runs of occupied slots), making lookups slower.
 * We trigger a REHASH whenever (size + tombstones + 1) / m > maxLoadFactor (default 0.70):
 *   - Allocate a fresh array (doubling to nextPrime(2 * m) if active entries are high,
 *     or keeping capacity to sweep away tombstones if mostly tombstones).
 *   - Re-insert every OCCUPIED flight into the new table. All tombstones vanish!
 *
 * COMPLEXITY:
 *   - Expected Insert / Lookup / Delete: O(1 / (1 - alpha)) = O(1) when alpha <= 0.70.
 *   - Worst-case (all keys collide in one cluster): O(n).
 *   - Amortized Insert with doubling rehash: O(1) expected.
 */
public class FlightRegistry {

    /** Prime modulus p = 2^31 - 1 (Mersenne prime). Safe for 64-bit long arithmetic! */
    public static final long PRIME_P = 2_147_483_647L;

    /** Polynomial string-encoding base (prime > 127 ASCII range). */
    public static final long STRING_BASE = 131L;

    /** Default initial prime table capacity m. */
    public static final int DEFAULT_INITIAL_CAPACITY = 17;

    /** Default maximum effective load factor before rehashing. */
    public static final double DEFAULT_MAX_LOAD_FACTOR = 0.70;

    /** Default deterministic seed so all runs, demos, and grading are 100% reproducible. */
    public static final long DEFAULT_SEED = 20261127L;

    /**
     * Each slot in our open-addressing array is in exactly one of three states.
     */
    private enum SlotState {
        EMPTY,     // Never used since the last rehash -> stops searches!
        OCCUPIED,  // Currently holds a valid Flight record.
        DELETED    // Tombstone -> searches continue past it; inserts may reuse it!
    }

    /**
     * One locker in our array. We store the original String key explicitly alongside the
     * Flight reference so every equality check compares full original strings.
     */
    private static final class Slot {
        SlotState state = SlotState.EMPTY;
        String key;
        Flight flight;
    }

    // --- Core hash table fields ---
    private Slot[] table;
    private int capacity;           // m: length of the table array
    private int size;               // number of OCCUPIED slots (active stored flights)
    private int tombstoneCount;     // number of DELETED slots (tombstones)
    private final double maxLoadFactor;
    private final boolean autoResize;

    // --- Universal hash parameters: h(k) = ((a * k + b) mod p) mod m ---
    private final Random rng;
    private long paramA;            // in [1, PRIME_P - 1]
    private long paramB;            // in [0, PRIME_P - 1]

    // --- Performance metrics (required by Section 3A and STATS) ---
    private long totalInsertProbes;
    private long totalLookupProbes;
    private long totalDeleteProbes;
    private long insertOperations;
    private long lookupOperations;
    private long deleteOperations;
    private long totalCollisions;   // insertions where the home bucket was already taken
    private int rehashCount;

    // --- TRACE fields for oral interview demonstration ---
    private String lastTraceKey;
    private long lastTraceEncodedK;
    private int lastTraceHomeBucket;
    private int lastTraceProbes;
    private final List<String> lastProbeLog = new ArrayList<>();

    /**
     * Default constructor: starts at prime capacity 17, max load factor 0.70,
     * deterministic universal hash parameters.
     */
    public FlightRegistry() {
        this(DEFAULT_INITIAL_CAPACITY, DEFAULT_MAX_LOAD_FACTOR, true, DEFAULT_SEED);
    }

    /**
     * Constructor allowing custom initial capacity and max load factor
     * (very handy for benchmarks testing specific load factors like 0.25, 0.50, 0.70, 0.85).
     */
    public FlightRegistry(int initialCapacity, double maxLoadFactor) {
        this(initialCapacity, maxLoadFactor, true, DEFAULT_SEED);
    }

    /**
     * Full constructor with optional autoResize flag (used by load-factor benchmarks so
     * the table stays at an exact target capacity while measuring lookup probe counts).
     */
    public FlightRegistry(int initialCapacity, double maxLoadFactor, boolean autoResize, long seed) {
        if (initialCapacity < 3) {
            throw new IllegalArgumentException("initialCapacity must be >= 3");
        }
        if (maxLoadFactor <= 0.0 || maxLoadFactor >= 1.0) {
            throw new IllegalArgumentException("maxLoadFactor must be in (0, 1)");
        }
        this.capacity = autoResize ? nextPrime(initialCapacity) : initialCapacity;
        this.maxLoadFactor = maxLoadFactor;
        this.autoResize = autoResize;
        this.rng = new Random(seed);
        this.table = allocateTable(this.capacity);
        chooseUniversalParameters();
    }

    /**
     * Picks fresh valid universal hash parameters:
     *   a in [1, PRIME_P - 1]
     *   b in [0, PRIME_P - 1]
     */
    private void chooseUniversalParameters() {
        // nextLong(bound) generates [0, bound - 1]. Adding 1 puts paramA in [1, PRIME_P - 1].
        this.paramA = 1L + rng.nextLong(PRIME_P - 1L);
        this.paramB = rng.nextLong(PRIME_P);
    }

    /** Creates an array of m freshly initialized EMPTY slots. */
    private static Slot[] allocateTable(int m) {
        Slot[] arr = new Slot[m];
        for (int i = 0; i < m; i++) {
            arr[i] = new Slot();
        }
        return arr;
    }

    // -------------------------------------------------------------------------
    // Step 1 & Step 2: String Encoding + Universal Hashing
    // -------------------------------------------------------------------------

    /**
     * Deterministically maps an alphanumeric flight_id string (case-sensitive) to a
     * nonnegative integer k in [0, PRIME_P - 1] via polynomial rolling encoding:
     *     k = (sum over i of charAt(i) * 131^(len - 1 - i)) mod (2^31 - 1).
     *
     * Teacher note:
     *   Using Horner's method (k = (k * 131 + ch) % PRIME_P) avoids computing huge powers
     *   of 131 and runs in O(L) time where L is the string length (e.g., 7 chars).
     */
    public static long encodeKey(String flightId) {
        Objects.requireNonNull(flightId, "flightId");
        long k = 0L;
        for (int i = 0; i < flightId.length(); i++) {
            k = (k * STRING_BASE + flightId.charAt(i)) % PRIME_P;
        }
        return k;
    }

    /**
     * Evaluates the universal hash function:
     *     h(k) = ((a * k + b) mod p) mod m
     * for a given table capacity m.
     */
    public int hash(String flightId) {
        long k = encodeKey(flightId);
        return hashEncoded(k, this.capacity);
    }

    private int hashEncoded(long k, int m) {
        // Because a, b, k < 2^31 - 1, (a * k + b) <= 4.61e18 < Long.MAX_VALUE (9.22e18).
        // Therefore this calculation is 100% overflow-free and nonnegative!
        long inner = (paramA * k + paramB) % PRIME_P;
        return (int) (inner % m);
    }

    // -------------------------------------------------------------------------
    // Insert (with duplicate detection, tombstone reuse, and automatic rehashing)
    // -------------------------------------------------------------------------

    /**
     * Inserts a new Flight keyed by flight.getFlightId().
     * Throws IllegalArgumentException if a flight with the exact same flight_id already exists.
     */
    public void insert(Flight flight) {
        Objects.requireNonNull(flight, "flight");
        String flightId = flight.getFlightId();

        // Before inserting, check whether adding 1 entry would push our effective load
        // factor (active entries + tombstones) over the threshold.
        if (autoResize && (size + tombstoneCount + 1.0) / capacity > maxLoadFactor) {
            rehash();
        }

        long k = encodeKey(flightId);
        int home = hashEncoded(k, capacity);

        // Reset TRACE log for this operation.
        resetTrace(flightId, k, home);

        // Remember the FIRST tombstone we pass, in case we can recycle it!
        // Teacher warning: Do NOT insert into the tombstone immediately! Why?
        // Because a duplicate copy of flightId might be sitting FURTHER down the probe chain!
        int firstTombstone = -1;
        int probes = 0;

        for (int step = 0; step < capacity; step++) {
            int idx = (home + step) % capacity;
            Slot slot = table[idx];
            probes++;

            if (slot.state == SlotState.EMPTY) {
                // We reached the end of the probe chain — flightId is definitely NOT a duplicate!
                recordProbe(idx, "EMPTY");

                int targetIdx = (firstTombstone != -1) ? firstTombstone : idx;
                if (firstTombstone != -1) {
                    // Recycling a tombstone reduces tombstoneCount by 1.
                    tombstoneCount--;
                }

                Slot target = table[targetIdx];
                target.state = SlotState.OCCUPIED;
                target.key = flightId;
                target.flight = flight;
                size++;

                // Record metrics: a collision occurred if we couldn't land on home at step 0.
                insertOperations++;
                totalInsertProbes += probes;
                if (step > 0) {
                    totalCollisions++;
                }
                lastTraceProbes = probes;
                return;

            } else if (slot.state == SlotState.DELETED) {
                recordProbe(idx, "TOMBSTONE");
                if (firstTombstone == -1) {
                    firstTombstone = idx;
                }

            } else {
                // Slot is OCCUPIED: compare the FULL ORIGINAL STRING (collision-safe!).
                recordProbe(idx, "OCCUPIED(" + slot.key + ")");
                if (slot.key.equals(flightId)) {
                    lastTraceProbes = probes;
                    throw new IllegalArgumentException("Duplicate flight_id in registry: " + flightId);
                }
            }
        }

        // Edge case: table had no EMPTY slots left (only happens if autoResize == false),
        // but we saw a tombstone we can safely reuse since we scanned the whole table!
        if (firstTombstone != -1) {
            tombstoneCount--;
            Slot target = table[firstTombstone];
            target.state = SlotState.OCCUPIED;
            target.key = flightId;
            target.flight = flight;
            size++;
            insertOperations++;
            totalInsertProbes += probes;
            if (firstTombstone != home) {
                totalCollisions++;
            }
            lastTraceProbes = probes;
            return;
        }

        throw new IllegalStateException("FlightRegistry table is completely full (capacity=" + capacity + ")");
    }

    // -------------------------------------------------------------------------
    // Lookup (find / contains)
    // -------------------------------------------------------------------------

    /**
     * Looks up a flight by exact case-sensitive flight_id.
     * Returns the Flight if found, or null if not in the registry.
     */
    public Flight find(String flightId) {
        if (flightId == null || flightId.isBlank()) {
            return null;
        }
        long k = encodeKey(flightId);
        int home = hashEncoded(k, capacity);
        resetTrace(flightId, k, home);

        int probes = 0;
        for (int step = 0; step < capacity; step++) {
            int idx = (home + step) % capacity;
            Slot slot = table[idx];
            probes++;

            if (slot.state == SlotState.EMPTY) {
                // Hitting an EMPTY slot proves the key cannot be anywhere further in the chain!
                recordProbe(idx, "EMPTY -> STOP (NOT FOUND)");
                lookupOperations++;
                totalLookupProbes += probes;
                lastTraceProbes = probes;
                return null;
            }

            if (slot.state == SlotState.OCCUPIED) {
                // Always verify FULL original string equality!
                if (slot.key.equals(flightId)) {
                    recordProbe(idx, "OCCUPIED(" + slot.key + ") -> HIT!");
                    lookupOperations++;
                    totalLookupProbes += probes;
                    lastTraceProbes = probes;
                    return slot.flight;
                }
                recordProbe(idx, "OCCUPIED(" + slot.key + ") -> probe next");
            } else {
                // TOMBSTONE: do NOT stop! The target key might be past this deleted slot!
                recordProbe(idx, "TOMBSTONE -> continue");
            }
        }

        // Wrapped around the entire table without finding it.
        lookupOperations++;
        totalLookupProbes += probes;
        lastTraceProbes = probes;
        return null;
    }

    /** Returns true if flightId exists in the registry. */
    public boolean contains(String flightId) {
        return find(flightId) != null;
    }

    /**
     * Internal read-only lookup that does NOT modify lookup probe metrics or TRACE logs.
     * Used by consistency verification and duplicate pre-checks so STATS and TRACE reflect
     * only the user's own FIND/INSERT/DELETE operations!
     */
    public Flight peek(String flightId) {
        if (flightId == null || flightId.isBlank()) {
            return null;
        }
        long k = encodeKey(flightId);
        int home = hashEncoded(k, capacity);
        for (int step = 0; step < capacity; step++) {
            int idx = (home + step) % capacity;
            Slot slot = table[idx];
            if (slot.state == SlotState.EMPTY) {
                return null;
            }
            if (slot.state == SlotState.OCCUPIED && slot.key.equals(flightId)) {
                return slot.flight;
            }
        }
        return null;
    }

    // -------------------------------------------------------------------------
    // Deletion with Tombstones
    // -------------------------------------------------------------------------

    /**
     * Removes flightId from the registry by replacing its slot with a TOMBSTONE
     * (SlotState.DELETED), so probe chains for other keys remain intact!
     *
     * Note: In Airport Chaos, CANCELLED flights are normally KEPT in the registry
     * (with status=CANCELLED) and removed only from their RunwayBST. This delete()
     * method is still fully implemented for registry deletion requirements and tests!
     *
     * Returns the removed Flight, or null if flightId was not found.
     */
    public Flight delete(String flightId) {
        if (flightId == null || flightId.isBlank()) {
            return null;
        }
        long k = encodeKey(flightId);
        int home = hashEncoded(k, capacity);
        resetTrace(flightId, k, home);

        int probes = 0;
        for (int step = 0; step < capacity; step++) {
            int idx = (home + step) % capacity;
            Slot slot = table[idx];
            probes++;

            if (slot.state == SlotState.EMPTY) {
                recordProbe(idx, "EMPTY -> STOP (NOT FOUND)");
                deleteOperations++;
                totalDeleteProbes += probes;
                lastTraceProbes = probes;
                return null;
            }

            if (slot.state == SlotState.OCCUPIED && slot.key.equals(flightId)) {
                recordProbe(idx, "OCCUPIED(" + slot.key + ") -> MARK TOMBSTONE");
                Flight removed = slot.flight;
                // Mark as DELETED (tombstone), NOT EMPTY!
                slot.state = SlotState.DELETED;
                slot.key = null;
                slot.flight = null;
                size--;
                tombstoneCount++;

                deleteOperations++;
                totalDeleteProbes += probes;
                lastTraceProbes = probes;
                return removed;
            } else if (slot.state == SlotState.OCCUPIED) {
                recordProbe(idx, "OCCUPIED(" + slot.key + ") -> probe next");
            } else {
                recordProbe(idx, "TOMBSTONE -> continue");
            }
        }

        deleteOperations++;
        totalDeleteProbes += probes;
        lastTraceProbes = probes;
        return null;
    }

    // -------------------------------------------------------------------------
    // Rehashing (Growing & Tombstone Cleanup)
    // -------------------------------------------------------------------------

    /**
     * Rebuilds the hash table into a fresh array.
     *   - If active entries alone exceed half the threshold, we roughly DOUBLE capacity
     *     to the next prime number (nextPrime(2 * capacity)).
     *   - Otherwise (if mostly tombstones caused the trigger), we keep the same prime
     *     capacity and simply re-insert active flights to sweep away all tombstones!
     *
     * Teacher note:
     *   Notice that every active flight gets re-hashed with the new capacity m, so its
     *   new home bucket changes — that's why we MUST re-insert every item, not just
     *   copy the old array!
     */
    private void rehash() {
        Slot[] oldTable = this.table;

        int newCapacity;
        if ((size + 1.0) / capacity > maxLoadFactor * 0.5) {
            newCapacity = nextPrime(capacity * 2);
        } else {
            // Mostly tombstones: clean them out without unnecessarily wasting memory.
            newCapacity = capacity;
        }

        this.table = allocateTable(newCapacity);
        this.capacity = newCapacity;
        this.size = 0;
        this.tombstoneCount = 0;
        this.rehashCount++;

        // Re-insert every OCCUPIED entry from the old table into the new table.
        for (Slot oldSlot : oldTable) {
            if (oldSlot.state == SlotState.OCCUPIED) {
                insertDuringRehash(oldSlot.flight);
            }
        }
    }

    /**
     * Internal helper used ONLY by rehash(): inserts a known-unique flight into the
     * brand-new table (which has zero tombstones and zero duplicates).
     */
    private void insertDuringRehash(Flight flight) {
        String flightId = flight.getFlightId();
        long k = encodeKey(flightId);
        int home = hashEncoded(k, capacity);

        for (int step = 0; step < capacity; step++) {
            int idx = (home + step) % capacity;
            Slot slot = table[idx];
            if (slot.state == SlotState.EMPTY) {
                slot.state = SlotState.OCCUPIED;
                slot.key = flightId;
                slot.flight = flight;
                size++;
                if (step > 0) {
                    totalCollisions++;
                }
                return;
            }
        }
        throw new IllegalStateException("Rehash failed: no empty slot found");
    }

    // -------------------------------------------------------------------------
    // Collection Export & Metrics
    // -------------------------------------------------------------------------

    /**
     * Returns a List of all currently stored Flight objects (scanning the internal array
     * in O(m) time). Used by sorting, analytics, matrix construction, and stats.
     */
    public List<Flight> allFlights() {
        List<Flight> out = new ArrayList<>(size);
        for (Slot slot : table) {
            if (slot.state == SlotState.OCCUPIED) {
                out.add(slot.flight);
            }
        }
        return out;
    }

    public int size() {
        return size;
    }

    public int capacity() {
        return capacity;
    }

    public int tombstoneCount() {
        return tombstoneCount;
    }

    /** Active load factor: alpha = size / m. */
    public double loadFactor() {
        return (double) size / capacity;
    }

    /** Effective load factor including tombstones: (size + tombstones) / m. */
    public double effectiveLoadFactor() {
        return (double) (size + tombstoneCount) / capacity;
    }

    public long getParamP() {
        return PRIME_P;
    }

    public long getParamA() {
        return paramA;
    }

    public long getParamB() {
        return paramB;
    }

    public long getTotalInsertProbes() {
        return totalInsertProbes;
    }

    public long getTotalLookupProbes() {
        return totalLookupProbes;
    }

    public long getTotalDeleteProbes() {
        return totalDeleteProbes;
    }

    public long getTotalCollisions() {
        return totalCollisions;
    }

    public int getRehashCount() {
        return rehashCount;
    }

    public double averageInsertProbes() {
        return insertOperations == 0 ? 0.0 : (double) totalInsertProbes / insertOperations;
    }

    public double averageLookupProbes() {
        return lookupOperations == 0 ? 0.0 : (double) totalLookupProbes / lookupOperations;
    }

    public int getLastTraceProbes() {
        return lastTraceProbes;
    }

    public List<String> getLastProbeLog() {
        return List.copyOf(lastProbeLog);
    }

    /**
     * Formats a human-readable TRACE summary of the most recent insert/find/delete,
     * showing string encoding k, universal hash home bucket, and every slot probed!
     */
    public String formatLastTrace() {
        if (lastTraceKey == null) {
            return "[TRACE Hash] No hash operations yet.";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("[TRACE Hash] key=\"").append(lastTraceKey).append("\"")
                .append(" -> encoded k=").append(lastTraceEncodedK)
                .append(" (poly base ").append(STRING_BASE).append(" mod ").append(PRIME_P).append(")")
                .append(" -> h(k)=((").append(paramA).append("*k+").append(paramB)
                .append(") mod ").append(PRIME_P).append(") mod ").append(capacity)
                .append(" = ").append(lastTraceHomeBucket)
                .append(" | probes=").append(lastTraceProbes)
                .append("\n  Probe sequence: ");
        for (int i = 0; i < lastProbeLog.size(); i++) {
            if (i > 0) {
                sb.append(" -> ");
            }
            sb.append(lastProbeLog.get(i));
        }
        return sb.toString();
    }

    /** Resets lookup counters cleanly (useful between benchmark phases). */
    public void resetLookupMetrics() {
        this.totalLookupProbes = 0;
        this.lookupOperations = 0;
    }

    private void resetTrace(String key, long k, int home) {
        this.lastTraceKey = key;
        this.lastTraceEncodedK = k;
        this.lastTraceHomeBucket = home;
        this.lastTraceProbes = 0;
        this.lastProbeLog.clear();
    }

    private void recordProbe(int idx, String detail) {
        lastProbeLog.add("[" + idx + ":" + detail + "]");
    }

    // -------------------------------------------------------------------------
    // Prime Number Helper (for prime capacities m)
    // -------------------------------------------------------------------------

    /** Finds the smallest prime number >= n. */
    public static int nextPrime(int n) {
        if (n <= 2) {
            return 2;
        }
        int candidate = (n % 2 == 0) ? n + 1 : n;
        while (!isPrime(candidate)) {
            candidate += 2;
        }
        return candidate;
    }

    private static boolean isPrime(int x) {
        if (x < 2) {
            return false;
        }
        if (x == 2 || x == 3) {
            return true;
        }
        if (x % 2 == 0 || x % 3 == 0) {
            return false;
        }
        for (int i = 5; (long) i * i <= x; i += 6) {
            if (x % i == 0 || x % (i + 2) == 0) {
                return false;
            }
        }
        return true;
    }
}
