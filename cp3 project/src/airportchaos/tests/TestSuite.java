package airportchaos.tests;

import airportchaos.algorithms.DisruptionAnalyzer;
import airportchaos.algorithms.MatrixOps;
import airportchaos.algorithms.SortingAlgorithms;
import airportchaos.cli.CommandRunner;
import airportchaos.model.Flight;
import airportchaos.model.Runway;
import airportchaos.model.Status;
import airportchaos.structures.FlightRegistry;
import airportchaos.structures.PerfectHashTable;
import airportchaos.structures.RunwayBST;
import airportchaos.system.AirportSystem;
import airportchaos.util.TimeUtil;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * TEACHER'S OVERVIEW — SECTION 5: AUTOMATED TEST SUITE (18 SELF-CONTAINED TESTS)
 * ==============================================================================
 * This test runner uses ZERO external libraries (no JUnit jar needed!), so you or your
 * professor can run all 18 tests anywhere with a single command:
 *     java -cp out airportchaos.tests.TestSuite
 *
 * Every single requirement from Section 5 of the handout is explicitly tested:
 *   1.  CSV parsing on official dataset (1,000 flights, 200/runway, non-overlapping)
 *   2.  CSV duplicate flight IDs rejected + case sensitivity verified
 *   3.  CSV malformed timestamps & invalid intervals (start >= end) rejected
 *   4.  Hash collisions, tombstones, tombstone reuse without duplicates, and rehashing
 *   5.  BST root deletion (0 children, 1 child, and 2 children via inorder successor!)
 *   6.  BST predecessor, successor, and time-range search
 *   7.  Exact-boundary half-open non-overlap ([09:15, 09:20) vs [09:20, 09:25))
 *   8.  Cross-runway independence (same interval on R1 and R2 never conflicts)
 *   9.  Conflict insertion rejection & RESCHEDULE atomic rollback
 *   10. Fresh-load regression test — Official Scenario A (RUNWAY_CLOSURE R1 09:00-11:00)
 *   11. Fresh-load regression test — Official Scenario B (EMERGENCY_INSERT EM90001)
 *   12. Fresh-load regression test — Official Scenario C (MASS_CANCEL 14:00-15:00)
 *   13. Sorting stability & exact ordering (Counting Sort + LSD Radix Sort)
 *   14. Divide-and-Conquer maximum-subarray matches O(n^2) reference (zero, crisis, random)
 *   15. Strassen multiplication matches Classical O(N^3) on odd, even, and 14x14 matrices
 *   16. Two-level FKS static perfect hashing for the 20 fixed crisis rule IDs
 *   17. Registry/BST consistency after mixed mutations (ADD, RESCHEDULE, CANCEL, crises)
 *   18. Non-5-minute variable flight duration preservation (proves duration is never hardcoded!)
 */
public final class TestSuite {

    private static final Path OFFICIAL_CSV = Path.of("data/airport_flights.csv");
    private static int passed = 0;
    private static int failed = 0;

    private TestSuite() {
    }

    public static void main(String[] args) {
        System.out.println("======================================================================");
        System.out.println("            AIRPORT CHAOS — AUTOMATED TEST SUITE (18 TESTS)           ");
        System.out.println("======================================================================");

        runTest("01. Official CSV parsing (1,000 flights, 200 per runway)", TestSuite::testOfficialCsvLoad);
        runTest("02. CSV duplicate IDs rejected & case sensitivity", TestSuite::testCsvDuplicateIdsAndCaseSensitivity);
        runTest("03. CSV malformed timestamps & start >= end rejected", TestSuite::testCsvMalformedTimestamps);
        runTest("04. Hash collisions, tombstones, reuse, and rehashing", TestSuite::testHashCollisionsTombstonesAndRehash);
        runTest("05. BST root deletion (0, 1, and 2 children)", TestSuite::testBstRootDeletion);
        runTest("06. BST predecessor, successor, and rangeSearch", TestSuite::testBstPredecessorSuccessorAndRange);
        runTest("07. Exact-boundary half-open non-overlap [09:15,09:20) vs [09:20,09:25)", TestSuite::testExactBoundaryNonOverlap);
        runTest("08. Cross-runway independence (R1 vs R2 same time)", TestSuite::testCrossRunwayIndependence);
        runTest("09. Conflict insertion rejected & RESCHEDULE rollback", TestSuite::testConflictInsertionAndRollback);
        runTest("10. Official Scenario A regression (fresh load — RUNWAY_CLOSURE)", TestSuite::testScenarioARegression);
        runTest("11. Official Scenario B regression (fresh load — EMERGENCY_INSERT)", TestSuite::testScenarioBRegression);
        runTest("12. Official Scenario C regression (fresh load — MASS_CANCEL)", TestSuite::testScenarioCRegression);
        runTest("13. Sorting stability & exact ordering (Counting + LSD Radix)", TestSuite::testSortingStabilityAndExactness);
        runTest("14. Maximum-subarray D&C matches O(n^2) reference check", TestSuite::testMaxSubarrayMatchesReference);
        runTest("15. Strassen matches Classical O(N^3) on odd/even/14x14 matrices", TestSuite::testStrassenOddEvenAndOfficial);
        runTest("16. Two-level FKS static perfect hashing (20 official rule IDs)", TestSuite::testFksPerfectHashing);
        runTest("17. Registry/BST consistency after mixed mutations & CLI parsing", TestSuite::testConsistencyAfterMixedUpdates);
        runTest("18. Variable flight duration preserved (non-5-minute flight)", TestSuite::testVariableFlightDurationPreserved);

        System.out.println("======================================================================");
        System.out.printf("SUMMARY: %d passed, %d failed (Total %d)%n", passed, failed, passed + failed);
        System.out.println("======================================================================");
        if (failed > 0) {
            System.exit(1);
        }
    }

    // =========================================================================
    // TEST IMPLEMENTATIONS
    // =========================================================================

    private static void testOfficialCsvLoad() {
        AirportSystem sys = new AirportSystem();
        int loaded = sys.load(OFFICIAL_CSV);
        assertEquals(1000, loaded, "Expected 1000 flights loaded");
        assertEquals(1000, sys.getRegistry().size(), "Registry size");
        for (Runway r : Runway.values()) {
            assertEquals(200, sys.getRunwayTree(r).size(), "Runway " + r + " should have 200 flights");
        }
        assertTrue(sys.verifyConsistency().consistent, "Fresh load must be consistent");
        Flight sample = sys.find("B610505");
        assertTrue(sample != null, "Known flight B610505 must be found");
        assertEquals(Runway.R3, sample.getRunway(), "B610505 runway");
        assertEquals(3, sample.getPriority(), "B610505 priority");
    }

    private static void testCsvDuplicateIdsAndCaseSensitivity() throws IOException {
        // Part A: Duplicate exact flight_id in CSV must throw IllegalArgumentException.
        String dupCsv = """
                flight_id,airline,origin,destination,runway,start_time,end_time,priority,status
                AA10001,AA,JFK,BOS,R1,2026-11-27 09:00,2026-11-27 09:05,1,SCHEDULED
                AA10001,AA,LAX,SFO,R2,2026-11-27 10:00,2026-11-27 10:05,2,SCHEDULED
                """;
        Path tempDup = writeTempCsv("dup_test", dupCsv);
        try {
            AirportSystem sys = new AirportSystem();
            assertThrows(() -> sys.load(tempDup), "Duplicate flight_id in CSV must be rejected");
        } finally {
            Files.deleteIfExists(tempDup);
        }

        // Part B: Case-sensitive distinct IDs ("AA10001" vs "aa10001") MUST both be allowed!
        String caseCsv = """
                flight_id,airline,origin,destination,runway,start_time,end_time,priority,status
                AA10001,AA,JFK,BOS,R1,2026-11-27 09:00,2026-11-27 09:05,1,SCHEDULED
                aa10001,AA,LAX,SFO,R2,2026-11-27 10:00,2026-11-27 10:05,2,SCHEDULED
                """;
        Path tempCase = writeTempCsv("case_test", caseCsv);
        try {
            AirportSystem sys = new AirportSystem();
            assertEquals(2, sys.load(tempCase), "Case-sensitive IDs must be distinct");
            assertTrue(sys.find("AA10001") != null && sys.find("aa10001") != null, "Both case variants found");
        } finally {
            Files.deleteIfExists(tempCase);
        }
    }

    private static void testCsvMalformedTimestamps() throws IOException {
        // Case 1: Bad date format
        String badFmt = """
                flight_id,airline,origin,destination,runway,start_time,end_time,priority,status
                AA10001,AA,JFK,BOS,R1,27/11/2026 09:00,2026-11-27 09:05,1,SCHEDULED
                """;
        Path p1 = writeTempCsv("bad_fmt", badFmt);
        try {
            AirportSystem sys = new AirportSystem();
            assertThrows(() -> sys.load(p1), "Malformed timestamp format must throw");
        } finally {
            Files.deleteIfExists(p1);
        }

        // Case 2: start_time >= end_time
        String badOrder = """
                flight_id,airline,origin,destination,runway,start_time,end_time,priority,status
                AA10002,AA,JFK,BOS,R1,2026-11-27 09:10,2026-11-27 09:05,1,SCHEDULED
                """;
        Path p2 = writeTempCsv("bad_order", badOrder);
        try {
            AirportSystem sys = new AirportSystem();
            assertThrows(() -> sys.load(p2), "start >= end must throw");
        } finally {
            Files.deleteIfExists(p2);
        }

        // Case 3: start_time == end_time (zero-length interval)
        String zeroLen = """
                flight_id,airline,origin,destination,runway,start_time,end_time,priority,status
                AA10003,AA,JFK,BOS,R1,2026-11-27 09:05,2026-11-27 09:05,1,SCHEDULED
                """;
        Path p3 = writeTempCsv("zero_len", zeroLen);
        try {
            AirportSystem sys = new AirportSystem();
            assertThrows(() -> sys.load(p3), "start == end must throw");
        } finally {
            Files.deleteIfExists(p3);
        }
    }

    private static void testHashCollisionsTombstonesAndRehash() {
        // Use a tiny fixed table (capacity 7, autoResize=false) and deterministically find
        // two distinct IDs that collide at the EXACT SAME home bucket (guaranteed by Pigeonhole Principle!).
        FlightRegistry small = new FlightRegistry(7, 0.99, false, 12345L);
        String idA = "COL0000";
        int targetBucket = small.hash(idA);
        String idB = null;
        for (int i = 1; i <= 50; i++) {
            String cand = String.format("COL%04d", i);
            if (small.hash(cand) == targetBucket) {
                idB = cand;
                break;
            }
        }
        assertTrue(idB != null, "Pigeonhole principle guarantees a colliding key for capacity 7");

        // Insert idA (lands in home slot), then idB (MUST collide and probe to (home + 1) % 7!)
        small.insert(makeFlight(idA, Runway.R1, 9, 0, 5, 1));
        small.insert(makeFlight(idB, Runway.R1, 9, 10, 5, 1));
        assertEquals(1L, small.getTotalCollisions(), "Inserting colliding idB must record 1 collision");
        assertTrue(small.getLastTraceProbes() >= 2, "Colliding insert must take >= 2 probes");

        // Delete idA -> places a TOMBSTONE right at their shared home bucket!
        Flight removed = small.delete(idA);
        assertTrue(removed != null && removed.getFlightId().equals(idA), "Delete returns idA");
        assertEquals(1, small.tombstoneCount(), "Tombstone count should be 1");
        assertEquals(1, small.size(), "Active size should be 1");

        // CRITICAL TOMBSTONE TEST: idB MUST still be findable PAST the tombstone at home bucket!
        assertTrue(small.find(idB) != null, "idB must remain reachable past tombstone at home slot!");
        assertTrue(small.getLastTraceProbes() >= 2, "Lookup past tombstone takes >= 2 probes");

        // CRITICAL DUPLICATE-PAST-TOMBSTONE TEST:
        // Inserting duplicate idB MUST fail even though a tombstone sits in front of it at home slot!
        String collidingDup = idB;
        assertThrows(() -> small.insert(makeFlight(collidingDup, Runway.R2, 12, 0, 5, 2)),
                "Must detect duplicate even when tombstone appears earlier in probe chain!");

        // Inserting a brand-new key hashing to the same bucket MUST RECYCLE the tombstone!
        String idC = null;
        for (int i = 51; i <= 150; i++) {
            String cand = String.format("COL%04d", i);
            if (small.hash(cand) == targetBucket) {
                idC = cand;
                break;
            }
        }
        assertTrue(idC != null, "Found 3rd key hashing to same bucket");
        small.insert(makeFlight(idC, Runway.R1, 13, 0, 5, 1));
        assertEquals(0, small.tombstoneCount(), "Recycling tombstone brings tombstoneCount back to 0");
        assertTrue(small.find(idC) != null && small.find(idB) != null, "Both recycled and chained keys found");

        // Missing ID lookup / delete must cleanly return null!
        assertTrue(small.find("DOES_NOT_EXIST") == null, "Missing find returns null");
        assertTrue(small.delete("DOES_NOT_EXIST") == null, "Missing delete returns null");

        // REHASH / RESIZE TEST: Start at default capacity 17, insert 200 flights -> must grow & stay intact!
        FlightRegistry growing = new FlightRegistry();
        int initialCap = growing.capacity();
        for (int i = 0; i < 200; i++) {
            growing.insert(makeFlight(String.format("RH%05d", i), Runway.R1, 0, i * 6, 5, 1));
        }
        assertTrue(growing.capacity() > initialCap, "Capacity must grow after rehashing");
        assertTrue(growing.getRehashCount() >= 3, "Multiple rehashes expected for 200 inserts");
        assertTrue(growing.loadFactor() <= FlightRegistry.DEFAULT_MAX_LOAD_FACTOR, "Load factor bounded");
        for (int i = 0; i < 200; i++) {
            assertTrue(growing.find(String.format("RH%05d", i)) != null, "All keys survive rehash");
        }
    }

    private static void testBstRootDeletion() {
        // Case A: Root with 0 children
        RunwayBST t0 = new RunwayBST();
        Flight f0 = makeFlight("A0", Runway.R1, 10, 0, 5, 1);
        t0.insert(f0);
        assertEquals(f0, t0.delete(f0.getStartTime(), f0.getFlightId()), "Delete 0-child root");
        assertEquals(0, t0.size(), "Tree now empty");

        // Case B: Root with 1 child
        RunwayBST t1 = new RunwayBST();
        Flight r1 = makeFlight("R1", Runway.R1, 10, 0, 5, 1);
        Flight c1 = makeFlight("C1", Runway.R1, 11, 0, 5, 1);
        t1.insert(r1);
        t1.insert(c1);
        assertEquals(r1, t1.delete(r1.getStartTime(), r1.getFlightId()), "Delete 1-child root");
        assertEquals(1, t1.size(), "Size 1 after 1-child root delete");
        assertEquals(c1, t1.search(c1.getStartTime(), c1.getFlightId()), "Child promoted to root");

        // Case C: Root with 2 children (including deep left spine in right subtree!)
        RunwayBST t2 = new RunwayBST();
        Flight f10 = makeFlight("F10", Runway.R1, 10, 0, 5, 1); // root
        Flight f08 = makeFlight("F08", Runway.R1, 8, 0, 5, 1);  // left
        Flight f14 = makeFlight("F14", Runway.R1, 14, 0, 5, 1); // right
        Flight f12 = makeFlight("F12", Runway.R1, 12, 0, 5, 1); // right->left (successor!)
        Flight f13 = makeFlight("F13", Runway.R1, 13, 0, 5, 1); // successor's right child!
        Flight f16 = makeFlight("F16", Runway.R1, 16, 0, 5, 1); // right->right
        t2.insert(f10);
        t2.insert(f08);
        t2.insert(f14);
        t2.insert(f12);
        t2.insert(f13);
        t2.insert(f16);

        // Delete the root F10 (2 children; successor is F12 which itself has a right child F13!)
        Flight removed = t2.delete(f10.getStartTime(), f10.getFlightId());
        assertEquals(f10, removed, "2-child root delete returns F10");
        assertEquals(5, t2.size(), "Remaining size should be 5");
        assertTrue(t2.search(f10.getStartTime(), f10.getFlightId()) == null, "Deleted root gone");

        // Verify inorder is STILL strictly sorted [F08, F12, F13, F14, F16]!
        List<Flight> inorder = t2.inorder();
        assertEquals(5, inorder.size(), "Inorder size");
        assertEquals("F08", inorder.get(0).getFlightId(), "inorder[0]");
        assertEquals("F12", inorder.get(1).getFlightId(), "inorder[1]");
        assertEquals("F13", inorder.get(2).getFlightId(), "inorder[2]");
        assertEquals("F14", inorder.get(3).getFlightId(), "inorder[3]");
        assertEquals("F16", inorder.get(4).getFlightId(), "inorder[4]");
    }

    private static void testBstPredecessorSuccessorAndRange() {
        RunwayBST tree = new RunwayBST();
        Flight f1 = makeFlight("FL1", Runway.R1, 9, 0, 5, 1);
        Flight f2 = makeFlight("FL2", Runway.R1, 9, 10, 5, 1);
        Flight f3 = makeFlight("FL3", Runway.R1, 9, 20, 5, 1);
        Flight f4 = makeFlight("FL4", Runway.R1, 9, 30, 5, 1);
        tree.insert(f3);
        tree.insert(f1);
        tree.insert(f4);
        tree.insert(f2);

        // Predecessor & successor of existing keys
        assertTrue(tree.predecessor(f1.getStartTime(), f1.getFlightId()) == null, "Min has no predecessor");
        assertEquals(f1, tree.predecessor(f2.getStartTime(), f2.getFlightId()), "Pred of FL2 is FL1");
        assertEquals(f3, tree.successor(f2.getStartTime(), f2.getFlightId()), "Succ of FL2 is FL3");
        assertTrue(tree.successor(f4.getStartTime(), f4.getFlightId()) == null, "Max has no successor");

        // Predecessor & successor of a query timestamp BETWEEN existing keys (09:15)
        LocalDateTime q = TimeUtil.parse("2026-11-27 09:15");
        assertEquals(f2, tree.predecessor(q, ""), "Pred of 09:15 is FL2 (09:10)");
        assertEquals(f3, tree.successor(q, ""), "Succ of 09:15 is FL3 (09:20)");

        // Range search [09:10, 09:30) should return FL2 (09:10) and FL3 (09:20), NOT FL4 (09:30)!
        List<Flight> inRange = tree.rangeSearch(
                TimeUtil.parse("2026-11-27 09:10"),
                TimeUtil.parse("2026-11-27 09:30"));
        assertEquals(2, inRange.size(), "rangeSearch [09:10, 09:30) count");
        assertEquals("FL2", inRange.get(0).getFlightId(), "range[0]");
        assertEquals("FL3", inRange.get(1).getFlightId(), "range[1]");
    }

    private static void testExactBoundaryNonOverlap() {
        AirportSystem sys = new AirportSystem();
        Flight first = makeFlight("BND1", Runway.R1, 9, 15, 5, 1);  // [09:15, 09:20)
        Flight second = makeFlight("BND2", Runway.R1, 9, 20, 5, 1); // [09:20, 09:25)
        Flight before = makeFlight("BND0", Runway.R1, 9, 10, 5, 1); // [09:10, 09:15)

        sys.add(first);
        // Exact right boundary: starts at 09:20 when first ends at 09:20 -> MUST NOT CONFLICT!
        assertTrue(!sys.checkConflict(Runway.R1, second.getStartTime(), second.getEndTime()).hasConflict,
                "[09:20,09:25) must NOT conflict with [09:15,09:20)");
        sys.add(second);

        // Exact left boundary: ends at 09:15 when first starts at 09:15 -> MUST NOT CONFLICT!
        assertTrue(!sys.checkConflict(Runway.R1, before.getStartTime(), before.getEndTime()).hasConflict,
                "[09:10,09:15) must NOT conflict with [09:15,09:20)");
        sys.add(before);

        // 1-minute overlap [09:19, 09:24) -> MUST CONFLICT!
        assertTrue(sys.checkConflict(Runway.R1,
                TimeUtil.parse("2026-11-27 09:19"),
                TimeUtil.parse("2026-11-27 09:24")).hasConflict,
                "[09:19,09:24) must conflict!");
        assertTrue(sys.verifyConsistency().consistent, "Consistent after boundary adds");
    }

    private static void testCrossRunwayIndependence() {
        AirportSystem sys = new AirportSystem();
        Flight r1 = makeFlight("CR01", Runway.R1, 9, 0, 5, 1);
        Flight r2 = makeFlight("CR02", Runway.R2, 9, 0, 5, 1); // EXACT same time, DIFFERENT runway!
        Flight r5 = makeFlight("CR05", Runway.R5, 9, 0, 5, 2);

        sys.add(r1);
        assertTrue(!sys.checkConflict(Runway.R2, r2.getStartTime(), r2.getEndTime()).hasConflict,
                "R2 must not conflict with R1");
        sys.add(r2);
        sys.add(r5);
        assertEquals(3, sys.getRegistry().size(), "All 3 cross-runway flights added");
        assertTrue(sys.verifyConsistency().consistent, "Consistent across runways");
    }

    private static void testConflictInsertionAndRollback() {
        AirportSystem sys = new AirportSystem();
        Flight f1 = makeFlight("OK01", Runway.R1, 9, 0, 5, 1);
        Flight f2 = makeFlight("OK02", Runway.R1, 9, 10, 5, 1);
        sys.add(f1);
        sys.add(f2);

        // Conflict ADD must throw and NOT add into registry or BST!
        Flight badAdd = makeFlight("BAD1", Runway.R1, 9, 3, 5, 1);
        assertThrows(() -> sys.add(badAdd), "Overlapping ADD must throw");
        assertTrue(sys.find("BAD1") == null, "Rejected flight must NOT be in registry");
        assertEquals(2, sys.getRunwayTree(Runway.R1).size(), "BST size unchanged after rejected ADD");

        // Conflict RESCHEDULE must throw AND atomically roll back f1 to [09:00, 09:05)!
        assertThrows(() -> sys.reschedule("OK01", Runway.R1,
                TimeUtil.parse("2026-11-27 09:12"),
                TimeUtil.parse("2026-11-27 09:17")),
                "Overlapping RESCHEDULE must throw");
        assertEquals(TimeUtil.parse("2026-11-27 09:00"), sys.find("OK01").getStartTime(),
                "OK01 start time unchanged after rollback");
        assertEquals(Status.SCHEDULED, sys.find("OK01").getStatus(),
                "OK01 status unchanged after rollback");
        assertTrue(sys.verifyConsistency().consistent, "Consistency preserved after rollback");
    }

    private static void testScenarioARegression() {
        // Fresh load from official CSV!
        AirportSystem sys = new AirportSystem();
        sys.load(OFFICIAL_CSV);

        AirportSystem.ClosureReport report = sys.runwayClosure(
                Runway.R1,
                TimeUtil.parse("2026-11-27 09:00"),
                TimeUtil.parse("2026-11-27 11:00"));

        // Exact regression assertions for official Scenario A:
        // 18 R1 flights intersect [09:00, 11:00) (from F910078 08:59-09:04 through B610095 10:58-11:03).
        // BA10079 (P1, orig 09:06) claims [11:00, 11:05) with delay 114 min (<= 120 min).
        // Remaining 17 have no free 5-min slot within 120 min -> CANCELLED!
        assertEquals(18, report.affectedCount, "Scenario A affected count");
        assertEquals(1, report.delayedCount, "Scenario A delayed count");
        assertEquals(17, report.cancelledCount, "Scenario A cancelled count");
        assertEquals(114L, report.totalDelayMinutes, "Scenario A total delay minutes");

        Flight ba = sys.find("BA10079");
        assertEquals(Status.DELAYED, ba.getStatus(), "BA10079 should be DELAYED");
        assertEquals(TimeUtil.parse("2026-11-27 11:00"), ba.getStartTime(), "BA10079 new start");
        assertEquals(TimeUtil.parse("2026-11-27 11:05"), ba.getEndTime(), "BA10079 new end");

        Flight f9 = sys.find("F910078");
        assertEquals(Status.CANCELLED, f9.getStatus(), "F910078 [08:59,09:04) intersects closure and is CANCELLED");

        // Unaffected runways R2..R5 MUST stay completely unchanged (200 each)!
        assertEquals(183, sys.getRunwayTree(Runway.R1).size(), "R1 active count = 200 - 17");
        for (Runway r : new Runway[]{Runway.R2, Runway.R3, Runway.R4, Runway.R5}) {
            assertEquals(200, sys.getRunwayTree(r).size(), "Unaffected runway " + r + " unchanged");
        }
        assertEquals(1000, sys.getRegistry().size(), "Cancelled flights retained in registry");
        assertTrue(sys.verifyConsistency().consistent, "Scenario A consistency");
    }

    private static void testScenarioBRegression() {
        // Fresh load from official CSV!
        AirportSystem sys = new AirportSystem();
        sys.load(OFFICIAL_CSV);

        // Step 1: Inspect -> must report conflict with F910078 and offer [23:20, 23:25)
        AirportSystem.EmergencyProposal prop = sys.inspectEmergencyInsert(
                "EM90001", "EM", "JFK", "BOS", Runway.R1,
                TimeUtil.parse("2026-11-27 09:00"),
                TimeUtil.parse("2026-11-27 09:05"), 1);

        assertTrue(prop.conflicted, "Scenario B requested [09:00,09:05) must conflict");
        assertEquals(1, prop.conflictingFlights.size(), "Exactly 1 conflicting flight");
        assertEquals("F910078", prop.conflictingFlights.get(0).getFlightId(), "Conflict is F910078");
        assertEquals(TimeUtil.parse("2026-11-27 23:20"), prop.offeredStart, "Earliest later slot start");
        assertEquals(TimeUtil.parse("2026-11-27 23:25"), prop.offeredEnd, "Earliest later slot end");

        // Verify declining does NOT insert!
        AirportSystem.EmergencyReport declined = sys.commitEmergencyInsert(prop, false);
        assertTrue(!declined.inserted, "Declined emergency insert must not insert");
        assertTrue(sys.find("EM90001") == null, "EM90001 not in registry when declined");
        assertEquals(200, sys.getRunwayTree(Runway.R1).size(), "R1 size unchanged when declined");

        // Now accept the conflict-free offered slot!
        AirportSystem.EmergencyReport accepted = sys.commitEmergencyInsert(prop, true);
        assertTrue(accepted.inserted, "Accepted emergency insert succeeds");
        Flight em = sys.find("EM90001");
        assertTrue(em != null, "EM90001 present in registry");
        assertEquals(TimeUtil.parse("2026-11-27 23:20"), em.getStartTime(), "EM90001 assigned start");
        assertEquals(Status.DELAYED, em.getStatus(), "EM90001 delayed from requested 09:00");
        assertEquals(201, sys.getRunwayTree(Runway.R1).size(), "R1 now has 201 flights");

        // Verify NO existing flight was silently moved (F910078 still at 08:59-09:04)!
        assertEquals(TimeUtil.parse("2026-11-27 08:59"), sys.find("F910078").getStartTime(),
                "Existing flight F910078 must NOT be moved");
        assertTrue(sys.verifyConsistency().consistent, "Scenario B consistency");
    }

    private static void testScenarioCRegression() {
        // Fresh load from official CSV!
        AirportSystem sys = new AirportSystem();
        sys.load(OFFICIAL_CSV);

        AirportSystem.MassCancelReport report = sys.massCancel(
                TimeUtil.parse("2026-11-27 14:00"),
                TimeUtil.parse("2026-11-27 15:00"));

        assertEquals(45, report.totalCancelled(), "Scenario C cancels 45 flights starting in [14:00,15:00)");
        assertEquals(1000, sys.getRegistry().size(), "All 1000 flights retained in registry");

        int remainingActive = 0;
        for (Runway r : Runway.values()) {
            remainingActive += sys.getRunwayTree(r).size();
            // Verify zero active flights remain with start in [14:00, 15:00)
            assertEquals(0, sys.getRunwayTree(r).rangeSearch(
                    TimeUtil.parse("2026-11-27 14:00"),
                    TimeUtil.parse("2026-11-27 15:00")).size(),
                    "No active flights left in [14:00,15:00) on " + r);
        }
        assertEquals(955, remainingActive, "955 active flights remain across all BSTs");

        for (Flight cancelled : report.cancelledFlights) {
            Flight inReg = sys.find(cancelled.getFlightId());
            assertTrue(inReg != null && inReg.getStatus() == Status.CANCELLED,
                    "Cancelled flight retained as CANCELLED in registry");
        }
        assertTrue(sys.verifyConsistency().consistent, "Scenario C consistency");
    }

    private static void testSortingStabilityAndExactness() {
        // 1. Explicit stability check with tied priorities:
        List<Flight> small = List.of(
                makeFlight("ID_A", Runway.R1, 9, 0, 5, 2),
                makeFlight("ID_B", Runway.R1, 9, 10, 5, 1),
                makeFlight("ID_C", Runway.R1, 9, 20, 5, 2),
                makeFlight("ID_D", Runway.R1, 9, 30, 5, 1),
                makeFlight("ID_E", Runway.R1, 9, 40, 5, 3),
                makeFlight("ID_F", Runway.R1, 9, 50, 5, 1)
        );
        List<Flight> byPri = SortingAlgorithms.countingSortByPriority(small, false);
        // Priority 1 flights MUST appear in exact original input order: ID_B, ID_D, ID_F!
        assertEquals("ID_B", byPri.get(0).getFlightId(), "Stable P1[0]");
        assertEquals("ID_D", byPri.get(1).getFlightId(), "Stable P1[1]");
        assertEquals("ID_F", byPri.get(2).getFlightId(), "Stable P1[2]");
        // Priority 2 flights MUST appear in exact original input order: ID_A, ID_C!
        assertEquals("ID_A", byPri.get(3).getFlightId(), "Stable P2[0]");
        assertEquals("ID_C", byPri.get(4).getFlightId(), "Stable P2[1]");
        assertEquals("ID_E", byPri.get(5).getFlightId(), "Stable P3[0]");

        // 2. Stability check for LSD Radix Sort with duplicate IDs (different priorities/runways):
        Flight dup1 = makeFlight("SAME01", Runway.R1, 9, 0, 5, 1);
        Flight dup2 = makeFlight("SAME01", Runway.R2, 10, 0, 5, 2);
        Flight other = makeFlight("AAAA01", Runway.R3, 11, 0, 5, 3);
        List<Flight> radixTie = SortingAlgorithms.lsdRadixSortById(List.of(dup1, other, dup2), false);
        assertEquals(other, radixTie.get(0), "AAAA01 first");
        assertEquals(dup1, radixTie.get(1), "First SAME01 stays before second SAME01 (STABLE!)");
        assertEquals(dup2, radixTie.get(2), "Second SAME01 stays second");

        // 3. Full 1,000 official flights: LSD Radix Sort -> Counting Sort preserves exact ID order per tier!
        AirportSystem sys = new AirportSystem();
        sys.load(OFFICIAL_CSV);
        List<Flight> all = sys.getRegistry().allFlights();
        List<Flight> sortedById = SortingAlgorithms.lsdRadixSortById(all, false);
        assertEquals(1000, sortedById.size(), "Radix sorted size");
        for (int i = 1; i < sortedById.size(); i++) {
            assertTrue(sortedById.get(i - 1).getFlightId().compareTo(sortedById.get(i).getFlightId()) < 0,
                    "LSD Radix Sort must be strictly ascending lexicographically");
        }

        List<Flight> byPriAfterId = SortingAlgorithms.countingSortByPriority(sortedById, false);
        for (int i = 1; i < byPriAfterId.size(); i++) {
            Flight prev = byPriAfterId.get(i - 1);
            Flight curr = byPriAfterId.get(i);
            assertTrue(prev.getPriority() <= curr.getPriority(), "Priorities non-decreasing");
            if (prev.getPriority() == curr.getPriority()) {
                assertTrue(prev.getFlightId().compareTo(curr.getFlightId()) < 0,
                        "Counting sort stability preserves exact flight_id order within each priority!");
            }
        }

        // 4. Verify numeric-key LSD radix sort matches exact ID order too!
        long[] keys = new long[sortedById.size()];
        for (int i = 0; i < sortedById.size(); i++) {
            keys[i] = SortingAlgorithms.deriveNonnegativeIdKey(all.get(i).getFlightId());
        }
        long[] sortedKeys = SortingAlgorithms.lsdRadixSortNonnegativeLongs(keys);
        for (int i = 0; i < sortedById.size(); i++) {
            assertEquals(SortingAlgorithms.deriveNonnegativeIdKey(sortedById.get(i).getFlightId()),
                    sortedKeys[i], "Numeric-key LSD radix matches character LSD radix");
        }
    }

    private static void testMaxSubarrayMatchesReference() {
        // 1. All-zero array (fresh load with 0 disruptions)
        AirportSystem sys = new AirportSystem();
        sys.load(OFFICIAL_CSV);
        DisruptionAnalyzer.DisruptionReport zeroReport = DisruptionAnalyzer.analyze(sys.getRegistry().allFlights());
        assertTrue(zeroReport.allZero, "Fresh load has all-zero disruption buckets");
        assertTrue(zeroReport.referenceMatches, "D&C matches O(n^2) on all-zero array");
        assertEquals(0L, zeroReport.divideAndConquer.sum, "Zero total load");

        // 2. Scenario A disruption buckets -> exact peak [107..131] = [08:55, 11:00), sum=18
        sys.runwayClosure(Runway.R1, TimeUtil.parse("2026-11-27 09:00"), TimeUtil.parse("2026-11-27 11:00"));
        DisruptionAnalyzer.DisruptionReport scenA = DisruptionAnalyzer.analyze(sys.getRegistry().allFlights());
        assertTrue(!scenA.allZero, "Scenario A has disruptions");
        assertTrue(scenA.referenceMatches, "D&C matches O(n^2) on Scenario A");
        assertEquals(18L, scenA.divideAndConquer.sum, "Scenario A max disruption sum = 18");
        assertEquals(107, scenA.divideAndConquer.startIndex, "Scenario A starts at bucket 107 (08:55)");
        assertEquals(131, scenA.divideAndConquer.endIndex, "Scenario A ends at bucket 131 (10:55-11:00)");

        // 3. Scenario C (fresh load) -> exact peak [168..179] = [14:00, 15:00), sum=45
        sys.load(OFFICIAL_CSV);
        sys.massCancel(TimeUtil.parse("2026-11-27 14:00"), TimeUtil.parse("2026-11-27 15:00"));
        DisruptionAnalyzer.DisruptionReport scenC = DisruptionAnalyzer.analyze(sys.getRegistry().allFlights());
        assertTrue(scenC.referenceMatches, "D&C matches O(n^2) on Scenario C");
        assertEquals(45L, scenC.divideAndConquer.sum, "Scenario C max disruption sum = 45");
        assertEquals(168, scenC.divideAndConquer.startIndex, "Scenario C starts at bucket 168 (14:00)");
        assertEquals(179, scenC.divideAndConquer.endIndex, "Scenario C ends at bucket 179 (14:55-15:00)");

        // 4. 50 random arrays (positive, negative, all-negative, zeros)
        Random rng = new Random(999L);
        for (int trial = 0; trial < 50; trial++) {
            int len = 1 + rng.nextInt(40);
            int[] arr = new int[len];
            for (int i = 0; i < len; i++) {
                arr[i] = rng.nextInt(21) - 10; // [-10, +10]
            }
            DisruptionAnalyzer.SubarrayResult dc = DisruptionAnalyzer.maxSubarrayDivideAndConquer(arr);
            DisruptionAnalyzer.SubarrayResult bf = DisruptionAnalyzer.maxSubarrayBruteForce(arr);
            assertEquals(bf, dc, "D&C must match brute force on random trial " + trial);
        }
    }

    private static void testStrassenOddEvenAndOfficial() {
        // Odd and even random matrices with cutoff = 1 (forces full Strassen recursion at EVERY level!)
        int[] sizes = {1, 2, 3, 4, 5, 6, 7, 8, 9, 13, 15};
        for (int n : sizes) {
            long[][] a = MatrixOps.randomMatrix(n, 1000L + n);
            long[][] b = MatrixOps.randomMatrix(n, 2000L + n);
            long[][] classical = MatrixOps.classicalMultiply(a, b);
            long[][] strassen = MatrixOps.strassenMultiply(a, b, 1);
            assertTrue(MatrixOps.matricesEqual(classical, strassen),
                    "Strassen (cutoff=1) must match classical on " + n + "x" + n);
        }

        // Official 14x14 airport route matrix A x A (non-power-of-2: pads 14->16 and crops 16->14!)
        AirportSystem sys = new AirportSystem();
        sys.load(OFFICIAL_CSV);
        MatrixOps.RouteMatrixData data = MatrixOps.buildFlightCountMatrix(sys.getRegistry().allFlights());
        assertEquals(14, data.airports.size(), "Official CSV has 14 unique airports");
        assertEquals(1000, data.activeFlightCount, "1000 active direct flights in matrix A");
        long[][] cClass = MatrixOps.classicalMultiply(data.matrixA, data.matrixA);
        long[][] cStrass = MatrixOps.strassenMultiply(data.matrixA, data.matrixA, MatrixOps.DEMO_CUTOFF);
        assertTrue(MatrixOps.matricesEqual(cClass, cStrass),
                "Strassen must match Classical on official 14x14 A x A");
    }

    private static void testFksPerfectHashing() {
        PerfectHashTable fks = PerfectHashTable.buildOfficial();
        assertEquals(20, fks.getKeyCount(), "20 official rule IDs");
        assertTrue(fks.getTotalSecondLevelSlots() <= 4 * fks.getKeyCount(),
                "FKS second-level storage sum(s_i^2) must be <= 4n");

        // All 20 official rule IDs MUST be found in O(1) worst-case!
        for (int id : PerfectHashTable.OFFICIAL_RULE_IDS) {
            assertTrue(fks.contains(id), "Official rule ID " + id + " must be present");
        }

        // Absent IDs MUST return false!
        int[] absent = {0, 1, 99, 100, 102, 108, 150, 200, 250, 282, 284, 500, 9999, -5};
        for (int id : absent) {
            assertTrue(!fks.contains(id), "Absent rule ID " + id + " must return false");
        }
    }

    private static void testConsistencyAfterMixedUpdates() {
        AirportSystem sys = new AirportSystem();
        sys.load(OFFICIAL_CSV);

        // 1. ADD a new flight late at night on R2
        sys.add(makeFlight("ZZ99001", Runway.R2, 23, 30, 5, 1));
        assertTrue(sys.verifyConsistency().consistent, "After ADD");

        // 2. RESCHEDULE a flight overlapping its OWN old interval (shifts +1 min: 23:30-23:35 -> 23:31-23:36!)
        sys.reschedule("ZZ99001", Runway.R2,
                TimeUtil.parse("2026-11-27 23:31"),
                TimeUtil.parse("2026-11-27 23:36"));
        assertEquals(Status.DELAYED, sys.find("ZZ99001").getStatus(), "Rescheduled status DELAYED");
        assertTrue(sys.verifyConsistency().consistent, "After self-overlapping RESCHEDULE");

        // 3. RESCHEDULE across runways (R2 -> R3)
        sys.reschedule("ZZ99001", Runway.R3,
                TimeUtil.parse("2026-11-27 23:40"),
                TimeUtil.parse("2026-11-27 23:45"));
        assertEquals(Runway.R3, sys.find("ZZ99001").getRunway(), "Moved to R3");
        assertTrue(sys.verifyConsistency().consistent, "After cross-runway RESCHEDULE");

        // 4. CANCEL it -> removed from R3 BST, still in registry!
        sys.cancel("ZZ99001");
        assertEquals(Status.CANCELLED, sys.find("ZZ99001").getStatus(), "Cancelled in registry");
        assertTrue(sys.verifyConsistency().consistent, "After CANCEL");

        // 5. Run crisis operations via CLI CommandRunner tokenizer too!
        CommandRunner runner = new CommandRunner(sys);
        List<String> toks = CommandRunner.tokenize("RUNWAY_CLOSURE R1 \"2026-11-27 09:00\" \"2026-11-27 11:00\"");
        assertEquals(4, toks.size(), "Quote-aware tokenizer keeps timestamps intact");
        assertEquals("2026-11-27 09:00", toks.get(2), "Unquoted start timestamp token");

        sys.runwayClosure(Runway.R4, TimeUtil.parse("2026-11-27 08:00"), TimeUtil.parse("2026-11-27 09:00"));
        sys.massCancel(TimeUtil.parse("2026-11-27 16:00"), TimeUtil.parse("2026-11-27 17:00"));
        assertTrue(sys.verifyConsistency().consistent, "After mixed crises");
    }

    private static void testVariableFlightDurationPreserved() {
        // Proves our algorithms compute duration from (end - start) and NEVER hardcode 5 minutes!
        AirportSystem sys = new AirportSystem();
        // A 12-minute flight on R1: [09:00, 09:12)
        Flight longFlight = makeFlight("LONG012", Runway.R1, 9, 0, 12, 1);
        // An unaffected blocker right after closure at [10:05, 10:15) -> blocks [10:00, 10:12)!
        Flight blocker = makeFlight("BLK0010", Runway.R1, 10, 5, 10, 2);
        sys.add(longFlight);
        sys.add(blocker);

        // Close R1 during [09:00, 10:00):
        //   - Trying 10:00 -> [10:00, 10:12) conflicts with blocker [10:05, 10:15)!
        //     (Notice: a buggy hardcoded 5-min algorithm would wrongly fit [10:00, 10:05)!)
        //   - Trying 10:05 -> conflicts
        //   - Trying 10:10 -> conflicts
        //   - Trying 10:15 -> [10:15, 10:27) is CONFLICT-FREE!
        AirportSystem.ClosureReport rep = sys.runwayClosure(
                Runway.R1,
                TimeUtil.parse("2026-11-27 09:00"),
                TimeUtil.parse("2026-11-27 10:00"));

        assertEquals(1, rep.affectedCount, "1 affected flight");
        assertEquals(1, rep.delayedCount, "1 delayed flight");
        Flight moved = sys.find("LONG012");
        assertEquals(TimeUtil.parse("2026-11-27 10:15"), moved.getStartTime(),
                "12-min flight must skip [10:00,10:12) and land at 10:15");
        assertEquals(TimeUtil.parse("2026-11-27 10:27"), moved.getEndTime(),
                "12-minute duration preserved -> ends at 10:27!");
        assertEquals(12L, moved.durationMinutes(), "Duration remains 12 minutes");
        assertTrue(sys.verifyConsistency().consistent, "Consistent after variable-duration recovery");
    }

    // =========================================================================
    // MINI TEST HARNESS UTILITIES
    // =========================================================================

    @FunctionalInterface
    private interface TestCase {
        void run() throws Exception;
    }

    private static void runTest(String name, TestCase tc) {
        try {
            tc.run();
            passed++;
            System.out.println("[PASS] " + name);
        } catch (Throwable ex) {
            failed++;
            System.out.println("[FAIL] " + name + " -> " + ex.getMessage());
        }
    }

    private static Flight makeFlight(String id, Runway r, int hour, int minute, int durationMin, int priority) {
        LocalDateTime start = LocalDateTime.of(2026, 11, 27, 0, 0).plusHours(hour).plusMinutes(minute);
        LocalDateTime end = start.plusMinutes(durationMin);
        return new Flight(id, "AA", "JFK", "BOS", r, start, end, priority, Status.SCHEDULED);
    }

    private static Path writeTempCsv(String prefix, String content) throws IOException {
        Path p = Files.createTempFile(prefix, ".csv");
        Files.writeString(p, content, StandardCharsets.UTF_8);
        return p;
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) {
            throw new AssertionError("Assertion failed: " + msg);
        }
    }

    private static void assertEquals(Object expected, Object actual, String msg) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError(msg + " | expected=" + expected + ", actual=" + actual);
        }
    }

    private static void assertThrows(Runnable action, String msg) {
        try {
            action.run();
        } catch (IllegalArgumentException | IllegalStateException ex) {
            return; // Expected!
        }
        throw new AssertionError("Expected exception was NOT thrown: " + msg);
    }
}
