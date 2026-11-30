package airportchaos.structures;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * TEACHER'S OVERVIEW — MODULE G: STATIC PERFECT HASHING (TWO-LEVEL FKS)
 * =====================================================================
 * Imagine you have a FIXED set of n = 20 secret crisis rule IDs that will NEVER change
 * (no insertions or deletions after setup). Can we build a hash table with:
 *   1. ZERO collisions on lookup (strictly O(1) WORST-CASE lookup time — guaranteed!)?
 *   2. ONLY O(n) total memory (not O(n^2) memory!)?
 *
 * YES! That's the famous FKS scheme (Fredman, Komlós, Szemerédi, 1984 / CLRS Section 11.5):
 *
 * HOW TWO-LEVEL FKS WORKS:
 * ------------------------
 * Think of a two-step locker room:
 *
 *   LEVEL 1 (Primary Table of size m1 = n):
 *     - We pick a universal hash function h1(k) = ((a1 * k + b1) mod p) mod m1.
 *     - This scatters the n keys into m1 = n buckets.
 *     - Some buckets might get 0 keys, some 1 key, some 2 or 3 keys (say bucket i gets s_i keys).
 *     - We check the FKS space budget: sum(s_i^2) <= 4 * n.
 *       (CLRS Theorem 11.10 proves E[sum(s_i^2)] < 2n, so we almost always pass on the
 *        1st or 2nd try! If not, we simply re-pick (a1, b1).)
 *
 *   LEVEL 2 (One tiny Secondary Table per non-empty bucket i, of size m2_i = s_i^2):
 *     - Here is the magic trick: if you hash s_i keys into a table of size s_i^2
 *       using a random universal hash function h2_i(k) = ((a2_i * k + b2_i) mod p) mod (s_i^2),
 *       the probability of ANY collision is LESS THAN 1/2 (CLRS Theorem 11.9)!
 *     - So we just keep re-picking (a2_i, b2_i) until ZERO collisions occur in bucket i
 *       (takes on average <= 2 attempts!).
 *
 *   LOOKUP contains(key):
 *     1. Compute primary bucket i = h1(key).
 *     2. If bucket i is empty -> return false!
 *     3. Compute secondary slot j = h2_i(key).
 *     4. Check if secondaryTable[i][j] == key!
 *     Done! Strictly 2 hash formulas + 2 array reads = O(1) WORST-CASE time, ALWAYS!
 *
 *   TOTAL STORAGE:
 *     Primary table size (m1 = n) + Sum of secondary table sizes (sum(s_i^2) <= 4n) = O(n)!
 *
 * WHY NOT USE Java's HashSet?
 *   The handout explicitly requires implementing two-level FKS with universal hashing
 *   at both levels and reporting exact storage and parameters.
 */
public class PerfectHashTable {

    /**
     * Exact FIXED set of 20 distinct integer crisis rule IDs from Section 3G of the handout.
     */
    public static final int[] OFFICIAL_RULE_IDS = {
        101, 107, 113, 127, 131, 149, 157, 163, 173, 181,
        193, 211, 223, 227, 239, 251, 263, 269, 277, 283
    };

    /** Prime p strictly larger than all keys (283 < 10007). */
    private final long primeP;

    /** Level-1 universal hash parameters: h1(k) = ((a1 * k + b1) mod p) mod m1. */
    private final int m1;
    private long a1;
    private long b1;
    private int level1Attempts;

    /** Level-2 secondary tables (one per primary bucket 0..m1-1). */
    private final SecondLevelBucket[] buckets;
    private int totalLevel2Attempts;
    private int totalSecondLevelSlots;
    private final int keyCount;

    /**
     * One secondary table for primary bucket i.
     * Size is s_i^2 where s_i is the number of keys hashed to bucket i.
     */
    private static final class SecondLevelBucket {
        final int bucketSize;   // s_i
        final int tableSize;    // m2_i = s_i^2
        long a2;
        long b2;
        int attempts;
        final int[] slots;
        final boolean[] occupied;

        SecondLevelBucket(int s) {
            this.bucketSize = s;
            this.tableSize = s * s;
            this.slots = new int[this.tableSize];
            this.occupied = new boolean[this.tableSize];
        }
    }

    /** Builds the FKS perfect hash table for the official 20 crisis rule IDs. */
    public static PerfectHashTable buildOfficial() {
        return new PerfectHashTable(OFFICIAL_RULE_IDS, 20261127L);
    }

    /**
     * Constructs a collision-free two-level FKS static perfect hash table for the given
     * distinct integer keys.
     */
    public PerfectHashTable(int[] keys, long seed) {
        if (keys == null || keys.length == 0) {
            throw new IllegalArgumentException("FKS requires a non-empty set of distinct keys");
        }
        // Validate distinctness and find max absolute value so primeP > maxKey.
        int maxVal = 0;
        for (int i = 0; i < keys.length; i++) {
            if (keys[i] < 0) {
                throw new IllegalArgumentException("FKS rule IDs must be nonnegative integers");
            }
            if (keys[i] > maxVal) {
                maxVal = keys[i];
            }
            for (int j = i + 1; j < keys.length; j++) {
                if (keys[i] == keys[j]) {
                    throw new IllegalArgumentException("Duplicate key in static FKS set: " + keys[i]);
                }
            }
        }

        this.keyCount = keys.length;
        this.m1 = keys.length; // Standard FKS sets m1 = n
        this.primeP = FlightRegistry.nextPrime(Math.max(10_007, maxVal + 1));

        Random rng = new Random(seed);

        // =========================================================================
        // PHASE 1: Choose Level-1 universal hash (a1, b1) until sum(s_i^2) <= 4 * n
        // =========================================================================
        List<List<Integer>> grouped = new ArrayList<>(m1);
        int sumSquares;
        this.level1Attempts = 0;

        do {
            this.level1Attempts++;
            // Pick a1 in [1, p - 1] and b1 in [0, p - 1].
            this.a1 = 1L + rng.nextLong(primeP - 1L);
            this.b1 = rng.nextLong(primeP);

            grouped.clear();
            for (int i = 0; i < m1; i++) {
                grouped.add(new ArrayList<>());
            }
            for (int key : keys) {
                int bucketIdx = hash1(key);
                grouped.get(bucketIdx).add(key);
            }

            // Compute total second-level storage = sum of s_i^2.
            sumSquares = 0;
            for (int i = 0; i < m1; i++) {
                int s = grouped.get(i).size();
                sumSquares += s * s;
            }
        } while (sumSquares > 4 * keyCount);

        // =========================================================================
        // PHASE 2: For each bucket i with s_i keys, build a COLLISION-FREE
        //          secondary table of size s_i^2 using universal hashing (a2, b2).
        // =========================================================================
        this.buckets = new SecondLevelBucket[m1];
        this.totalLevel2Attempts = 0;
        this.totalSecondLevelSlots = 0;

        for (int i = 0; i < m1; i++) {
            List<Integer> bucketKeys = grouped.get(i);
            int s = bucketKeys.size();
            SecondLevelBucket sec = new SecondLevelBucket(s);
            this.buckets[i] = sec;
            this.totalSecondLevelSlots += sec.tableSize;

            if (s == 0) {
                // Empty bucket: no secondary slots needed!
                sec.a2 = 0;
                sec.b2 = 0;
                sec.attempts = 0;
            } else if (s == 1) {
                // Only 1 key: table size is 1^2 = 1, slot 0 has zero possibility of collision!
                sec.a2 = 0;
                sec.b2 = 0;
                sec.attempts = 1;
                sec.slots[0] = bucketKeys.get(0);
                sec.occupied[0] = true;
                this.totalLevel2Attempts += 1;
            } else {
                // s >= 2 keys into s^2 slots: rechoose (a2, b2) until ZERO collisions!
                boolean collisionFree = false;
                while (!collisionFree) {
                    sec.attempts++;
                    this.totalLevel2Attempts++;
                    sec.a2 = 1L + rng.nextLong(primeP - 1L);
                    sec.b2 = rng.nextLong(primeP);

                    Arrays.fill(sec.occupied, false);
                    collisionFree = true;

                    for (int key : bucketKeys) {
                        int pos = hash2(key, sec);
                        if (sec.occupied[pos]) {
                            // Collision! Discard this (a2, b2) and try a fresh random pair.
                            collisionFree = false;
                            break;
                        }
                        sec.occupied[pos] = true;
                        sec.slots[pos] = key;
                    }
                }
            }
        }
    }

    /** Evaluates Level-1 universal hash: h1(k) = ((a1 * k + b1) mod p) mod m1. */
    private int hash1(int key) {
        long modP = (a1 * key + b1) % primeP;
        if (modP < 0) {
            modP += primeP;
        }
        return (int) (modP % m1);
    }

    /** Evaluates Level-2 universal hash for bucket sec: h2(k) = ((a2 * k + b2) mod p) mod s^2. */
    private int hash2(int key, SecondLevelBucket sec) {
        long modP = (sec.a2 * key + sec.b2) % primeP;
        if (modP < 0) {
            modP += primeP;
        }
        return (int) (modP % sec.tableSize);
    }

    /**
     * O(1) WORST-CASE LOOKUP!
     * Strictly 2 hash calculations and 2 array reads — NO loops, NO probing, NO collisions!
     */
    public boolean contains(int ruleId) {
        if (ruleId < 0) {
            return false;
        }
        int primaryIdx = hash1(ruleId);
        SecondLevelBucket sec = buckets[primaryIdx];
        if (sec.tableSize == 0) {
            return false;
        }
        int secondaryIdx = hash2(ruleId, sec);
        return sec.occupied[secondaryIdx] && sec.slots[secondaryIdx] == ruleId;
    }

    public int getKeyCount() {
        return keyCount;
    }

    public long getPrimeP() {
        return primeP;
    }

    public int getPrimarySize() {
        return m1;
    }

    public long getA1() {
        return a1;
    }

    public long getB1() {
        return b1;
    }

    public int getLevel1Attempts() {
        return level1Attempts;
    }

    public int getTotalLevel2Attempts() {
        return totalLevel2Attempts;
    }

    /** Sum of s_i^2 across all primary buckets (guaranteed <= 4n by FKS construction). */
    public int getTotalSecondLevelSlots() {
        return totalSecondLevelSlots;
    }

    /** Total slots across both levels: m1 + sum(s_i^2). */
    public int getTotalStorageSlots() {
        return m1 + totalSecondLevelSlots;
    }

    /**
     * Generates a complete report showing parameters, bucket distribution, storage
     * (sum of s_i^2), and present/absent lookup demonstrations for ANALYZE / interview.
     */
    public String formatReport() {
        StringBuilder sb = new StringBuilder();
        sb.append("=== Module G: Two-Level FKS Static Perfect Hashing (20 Crisis Rule IDs) ===\n");
        sb.append(String.format("Keys (n): %d | Prime p: %d | Level-1: m1=%d, a1=%d, b1=%d (attempts=%d)%n",
                keyCount, primeP, m1, a1, b1, level1Attempts));
        sb.append(String.format("Storage : Primary m1=%d + Secondary sum(s_i^2)=%d (<= 4n=%d) => Total=%d slots%n",
                m1, totalSecondLevelSlots, 4 * keyCount, getTotalStorageSlots()));
        sb.append(String.format("Level-2 : Total parameter choices across non-empty buckets = %d (0 collisions in final tables)%n",
                totalLevel2Attempts));
        sb.append("Non-empty buckets breakdown:\n");
        for (int i = 0; i < m1; i++) {
            SecondLevelBucket sec = buckets[i];
            if (sec.bucketSize > 0) {
                List<Integer> stored = new ArrayList<>();
                for (int j = 0; j < sec.tableSize; j++) {
                    if (sec.occupied[j]) {
                        stored.add(sec.slots[j]);
                    }
                }
                sb.append(String.format("  Bucket %2d: s=%d, s^2=%d, a2=%d, b2=%d, attempts=%d, keys=%s%n",
                        i, sec.bucketSize, sec.tableSize, sec.a2, sec.b2, sec.attempts, stored));
            }
        }

        // Demonstrate present and absent lookups!
        int[] presentSample = {101, 149, 193, 251, 283};
        int[] absentSample = {100, 102, 150, 200, 284, 999};
        sb.append("Present lookup demo (all 20 official IDs verified): ");
        int presentOk = 0;
        for (int id : OFFICIAL_RULE_IDS) {
            if (contains(id)) {
                presentOk++;
            }
        }
        sb.append(presentOk).append("/").append(OFFICIAL_RULE_IDS.length).append(" FOUND | Sample: ");
        for (int i = 0; i < presentSample.length; i++) {
            if (i > 0) sb.append(", ");
            sb.append(presentSample[i]).append("=").append(contains(presentSample[i]));
        }
        sb.append("\nAbsent lookup demo : ");
        for (int i = 0; i < absentSample.length; i++) {
            if (i > 0) sb.append(", ");
            sb.append(absentSample[i]).append("=").append(contains(absentSample[i]));
        }
        sb.append("\nLookup complexity  : Strictly O(1) WORST-CASE (2 hashes, 2 array accesses, 0 probes).");
        return sb.toString();
    }
}
