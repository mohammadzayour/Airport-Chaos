package airportchaos.structures;

import airportchaos.model.Flight;
import airportchaos.util.Interval;

import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

/**
 * TEACHER'S OVERVIEW — MODULE B: RUNWAY SCHEDULER (CUSTOM UNBALANCED BST)
 * =======================================================================
 * Each of the 5 runways (R1..R5) owns ONE separate unbalanced Binary Search Tree (BST).
 *
 * WHAT IS A BST AND HOW ARE FLIGHTS ORDERED?
 * ------------------------------------------
 * Every node in the tree holds:
 *   - a reference to a Flight object
 *   - endTime (explicitly stored on the node as required by Section 3B)
 *   - pointers to left and right child nodes
 *
 * The BST sorting key is the COMPOSITE pair: (start_time, flight_id)
 *   1. Compare start_time first (earlier time goes LEFT, later time goes RIGHT).
 *   2. If two flights ever had the exact same start_time, break ties by
 *      case-sensitive lexicographic flight_id!
 *
 * BST INVARIANT:
 *   For EVERY node X:
 *     - Every node in X.left  has key < X's key
 *     - Every node in X.right has key > X's key
 *   Consequence: An INORDER traversal (Left -> Visit -> Right) ALWAYS outputs the
 *   runway's schedule sorted chronologically from earliest flight to latest flight!
 *
 * THE CONFLICT-CHECK INVARIANT (IMPORTANT FOR THE ORAL INTERVIEW!):
 * -----------------------------------------------------------------
 * Suppose our runway tree currently holds a CONFLICT-FREE schedule (no two active
 * flights on this runway overlap). Now we want to test a proposed interval [start, end).
 *
 * Do we need to check ALL n flights in the tree? NO!
 * We ONLY need to check TWO immediate neighbors in start-time order:
 *   1. PREDECESSOR = largest key strictly BEFORE (start, "")
 *      -> This is the latest flight that starts BEFORE 'start'.
 *      -> Why can't any earlier flight overlap [start, end)?
 *         Because the schedule is conflict-free! Any flight before the predecessor
 *         must END at or before the predecessor's start_time, which is < start!
 *   2. SUCCESSOR   = smallest key strictly AFTER (start, "")
 *      -> Because "" (empty string) is smaller than EVERY real flight_id, this finds
 *         the earliest flight whose start_time is >= 'start' (including exact ties!).
 *      -> Why can't any later flight overlap [start, end) without successor overlapping?
 *         If the successor already starts at or after 'end', then EVERY flight after
 *         the successor starts even later (also >= end), so none can overlap!
 *
 * TIME COMPLEXITY:
 *   - Let h be the height of the tree.
 *   - insert, search, delete, predecessor, successor, hasConflict: O(h)
 *   - For RANDOM / SHUFFLED insertions (like airport_flights.csv): h = O(log n)
 *   - For SORTED insertions (worst case for unbalanced BST!): the tree degenerates into
 *     a straight linked list of height h = n - 1, so cost becomes O(n)!
 *   - Inorder listing: O(n). Range search returning k flights: O(h + k).
 *
 * WHY ARE ALL OPERATIONS WRITTEN ITERATIVELY (USING LOOPS / EXPLICIT STACK)?
 *   In benchmarks, we insert thousands of ALREADY-SORTED flights to demonstrate O(n)
 *   worst-case unbalanced height. A recursive BST would crash with StackOverflowError
 *   when h reaches ~8,000! Iterative loops handle h = 100,000 without ever overflowing!
 */
public class RunwayBST {

    private Node root;
    private int size;

    // --- TRACE fields for oral interview demonstration ---
    private final List<String> lastTracePath = new ArrayList<>();
    private final List<String> lastPredTracePath = new ArrayList<>();
    private final List<String> lastSuccTracePath = new ArrayList<>();
    private Flight lastCheckedPredecessor;
    private Flight lastCheckedSuccessor;

    /**
     * One tree node. Explicitly stores endTime AND the Flight reference per Section 3B.
     */
    private static final class Node {
        Flight flight;
        LocalDateTime endTime; // Stored directly on the node as required by Section 3B
        Node left;
        Node right;

        Node(Flight flight) {
            this.flight = flight;
            this.endTime = flight.getEndTime();
        }

        LocalDateTime start() {
            return flight.getStartTime();
        }

        LocalDateTime end() {
            return endTime;
        }

        String id() {
            return flight.getFlightId();
        }
    }

    public RunwayBST() {
        this.root = null;
        this.size = 0;
    }

    public int size() {
        return size;
    }

    public boolean isEmpty() {
        return size == 0;
    }

    public List<String> getLastTracePath() {
        return List.copyOf(lastTracePath);
    }

    public Flight getLastCheckedPredecessor() {
        return lastCheckedPredecessor;
    }

    public Flight getLastCheckedSuccessor() {
        return lastCheckedSuccessor;
    }

    /**
     * Computes the exact height of this BST (empty tree = 0, single root = 1) using
     * iterative Breadth-First Search (level by level) so it NEVER overflows the stack
     * even on a completely degenerate sorted tree!
     */
    public int height() {
        if (root == null) {
            return 0;
        }
        int h = 0;
        Deque<Node> queue = new ArrayDeque<>();
        queue.add(root);
        while (!queue.isEmpty()) {
            int levelCount = queue.size();
            h++;
            for (int i = 0; i < levelCount; i++) {
                Node curr = queue.poll();
                if (curr.left != null) {
                    queue.add(curr.left);
                }
                if (curr.right != null) {
                    queue.add(curr.right);
                }
            }
        }
        return h;
    }

    // -------------------------------------------------------------------------
    // Composite Key Comparison: (start_time ascending, flight_id ascending)
    // -------------------------------------------------------------------------

    private static int compareKeys(LocalDateTime t1, String id1, LocalDateTime t2, String id2) {
        int byTime = t1.compareTo(t2);
        if (byTime != 0) {
            return byTime;
        }
        // Tie-breaker: case-sensitive lexicographic flight_id
        return id1.compareTo(id2);
    }

    private static int compareToFlight(LocalDateTime startTime, String flightId, Flight flight) {
        return compareKeys(startTime, flightId, flight.getStartTime(), flight.getFlightId());
    }

    // -------------------------------------------------------------------------
    // Insert — O(h) iterative
    // -------------------------------------------------------------------------

    /**
     * Inserts a flight into the BST by key (start_time, flight_id).
     * Walks down from the root comparing keys until reaching an empty child pointer.
     */
    public void insert(Flight flight) {
        Objects.requireNonNull(flight, "flight");
        lastTracePath.clear();

        Node newNode = new Node(flight);
        if (root == null) {
            root = newNode;
            size = 1;
            return;
        }

        Node curr = root;
        while (true) {
            lastTracePath.add(curr.id());
            int cmp = compareToFlight(flight.getStartTime(), flight.getFlightId(), curr.flight);
            if (cmp == 0) {
                throw new IllegalArgumentException(
                        "duplicate BST key (start_time, flight_id): "
                                + flight.getStartTime() + " / " + flight.getFlightId());
            } else if (cmp < 0) {
                if (curr.left == null) {
                    curr.left = newNode;
                    size++;
                    return;
                }
                curr = curr.left;
            } else {
                if (curr.right == null) {
                    curr.right = newNode;
                    size++;
                    return;
                }
                curr = curr.right;
            }
        }
    }

    // -------------------------------------------------------------------------
    // Search — O(h) iterative
    // -------------------------------------------------------------------------

    /**
     * Searches for an exact (start_time, flight_id) key in O(h) time.
     * Returns the Flight if found, or null otherwise.
     */
    public Flight search(LocalDateTime startTime, String flightId) {
        Objects.requireNonNull(startTime, "startTime");
        Objects.requireNonNull(flightId, "flightId");
        lastTracePath.clear();

        Node curr = root;
        while (curr != null) {
            lastTracePath.add(curr.id());
            int cmp = compareToFlight(startTime, flightId, curr.flight);
            if (cmp == 0) {
                return curr.flight;
            }
            curr = (cmp < 0) ? curr.left : curr.right;
        }
        return null;
    }

    // -------------------------------------------------------------------------
    // Delete — O(h) iterative (handles 0, 1, and 2 children including ROOT!)
    // -------------------------------------------------------------------------

    /**
     * Deletes the node with exact key (start_time, flight_id) in O(h) time.
     *
     * Teacher walkthrough of the 3 BST Deletion Cases:
     *   Case 1 (0 children — leaf node):
     *       Simply replace the parent's pointer to this node with null.
     *   Case 2 (1 child):
     *       Splice the node out by connecting its parent directly to its single child.
     *   Case 3 (2 children — hardest case, especially when deleting the ROOT!):
     *       We cannot just drop the node because it has BOTH a left and right subtree.
     *       Trick: Find its INORDER SUCCESSOR — the smallest node in its right subtree
     *       (go right once, then keep going left until left == null).
     *       Because the successor is the next-larger key:
     *         - It is guaranteed > everything in target.left
     *         - It is guaranteed < everything else in target.right
     *         - It has AT MOST ONE child (a right child — its left child is ALWAYS null!).
     *       So we copy the successor's flight & endTime into the target node, and then
     *       splice the successor node out (which is now just Case 1 or Case 2)!
     */
    public Flight delete(LocalDateTime startTime, String flightId) {
        Objects.requireNonNull(startTime, "startTime");
        Objects.requireNonNull(flightId, "flightId");
        lastTracePath.clear();

        // Step 1: Locate the target node while remembering its parent.
        Node parent = null;
        Node curr = root;
        while (curr != null) {
            lastTracePath.add(curr.id());
            int cmp = compareToFlight(startTime, flightId, curr.flight);
            if (cmp == 0) {
                break; // Found target!
            }
            parent = curr;
            curr = (cmp < 0) ? curr.left : curr.right;
        }

        if (curr == null) {
            return null; // Key not in tree.
        }

        Flight removed = curr.flight;

        // Case 3: Target has TWO children -> replace with inorder successor!
        if (curr.left != null && curr.right != null) {
            // Find the leftmost node in curr.right (the inorder successor).
            Node succParent = curr;
            Node succ = curr.right;
            lastTracePath.add(succ.id());
            while (succ.left != null) {
                succParent = succ;
                succ = succ.left;
                lastTracePath.add(succ.id());
            }

            // Copy successor's payload into curr (keeping curr's left/right pointers intact!).
            curr.flight = succ.flight;
            curr.endTime = succ.endTime;

            // Now splice out 'succ' instead (succ has NO left child, only possibly a right child).
            if (succParent == curr) {
                // Successor was curr's immediate right child.
                succParent.right = succ.right;
            } else {
                // Successor was down the left spine of curr.right.
                succParent.left = succ.right;
            }
            size--;
            return removed;
        }

        // Case 1 or Case 2: Target has 0 or 1 child.
        Node replacement = (curr.left != null) ? curr.left : curr.right;
        if (parent == null) {
            // Target was the ROOT!
            root = replacement;
        } else if (parent.left == curr) {
            parent.left = replacement;
        } else {
            parent.right = replacement;
        }
        size--;
        return removed;
    }

    // -------------------------------------------------------------------------
    // Inorder Traversal — O(n) iterative (sorted chronological order)
    // -------------------------------------------------------------------------

    /**
     * Returns all flights in this runway BST sorted in ascending (start_time, flight_id) order.
     * Uses an explicit stack (iterative inorder) to guarantee zero stack overflow.
     */
    public List<Flight> inorder() {
        List<Flight> out = new ArrayList<>(size);
        Deque<Node> stack = new ArrayDeque<>();
        Node curr = root;

        while (curr != null || !stack.isEmpty()) {
            // Walk as far LEFT as possible, pushing ancestors onto the stack.
            while (curr != null) {
                stack.push(curr);
                curr = curr.left;
            }
            // Visit the leftmost unvisited node.
            curr = stack.pop();
            out.add(curr.flight);
            // Move to its right subtree.
            curr = curr.right;
        }
        return out;
    }

    // -------------------------------------------------------------------------
    // Predecessor & Successor — O(h) iterative
    // -------------------------------------------------------------------------

    /**
     * Returns the flight with the GREATEST key strictly LESS than (startTime, flightId),
     * or null if no smaller flight exists.
     *
     * Teacher walkthrough:
     *   - If current node's key < query key: this node IS a valid candidate predecessor!
     *     Save it as 'pred', then move RIGHT to see if there is an even closer (larger)
     *     key that is still strictly less than the query.
     *   - If current node's key >= query key: this node is too big, so move LEFT.
     */
    public Flight predecessor(LocalDateTime startTime, String flightId) {
        Objects.requireNonNull(startTime, "startTime");
        Objects.requireNonNull(flightId, "flightId");
        lastTracePath.clear();

        Node pred = null;
        Node node = root;
        while (node != null) {
            lastTracePath.add(node.id());
            int cmp = compareToFlight(startTime, flightId, node.flight);
            if (cmp > 0) {
                // query > node -> node is strictly smaller -> candidate! Try going right.
                pred = node;
                node = node.right;
            } else {
                // query <= node -> node is too large -> go left.
                node = node.left;
            }
        }
        return pred == null ? null : pred.flight;
    }

    /**
     * Returns the flight with the SMALLEST key strictly GREATER than (startTime, flightId),
     * or null if no larger flight exists.
     *
     * Teacher walkthrough (exact mirror image of predecessor!):
     *   - If current node's key > query key: this node IS a valid candidate successor!
     *     Save it as 'succ', then move LEFT to see if there is an even closer (smaller)
     *     key that is still strictly greater than the query.
     *   - If current node's key <= query key: this node is too small, so move RIGHT.
     */
    public Flight successor(LocalDateTime startTime, String flightId) {
        Objects.requireNonNull(startTime, "startTime");
        Objects.requireNonNull(flightId, "flightId");
        lastTracePath.clear();

        Node succ = null;
        Node node = root;
        while (node != null) {
            lastTracePath.add(node.id());
            int cmp = compareToFlight(startTime, flightId, node.flight);
            if (cmp < 0) {
                // query < node -> node is strictly larger -> candidate! Try going left.
                succ = node;
                node = node.left;
            } else {
                // query >= node -> node is too small -> go right.
                node = node.right;
            }
        }
        return succ == null ? null : succ.flight;
    }

    // -------------------------------------------------------------------------
    // Time-Range Search: flights with start_time in [fromInclusive, toExclusive)
    // -------------------------------------------------------------------------

    /**
     * Returns all flights whose start_time lies in [fromInclusive, toExclusive),
     * in sorted chronological order.
     *
     * Pruning logic (why this is O(h + k) instead of O(n)):
     *   - We only explore node.left  if node.start >= fromInclusive (otherwise everything
     *     in node.left is guaranteed < fromInclusive and can be skipped!).
     *   - We only explore node.right if node.start <  toExclusive   (otherwise everything
     *     in node.right is guaranteed >= toExclusive and can be skipped!).
     */
    public List<Flight> rangeSearch(LocalDateTime fromInclusive, LocalDateTime toExclusive) {
        Objects.requireNonNull(fromInclusive, "fromInclusive");
        Objects.requireNonNull(toExclusive, "toExclusive");
        if (!fromInclusive.isBefore(toExclusive)) {
            throw new IllegalArgumentException("range requires from < to");
        }
        List<Flight> out = new ArrayList<>();
        if (root == null) {
            return out;
        }

        // Iterative pruned inorder traversal using an explicit stack (never overflows stack).
        Deque<Node> stack = new ArrayDeque<>();
        Node curr = root;
        while (curr != null || !stack.isEmpty()) {
            while (curr != null) {
                if (!curr.start().isBefore(fromInclusive)) {
                    // curr.start >= fromInclusive: we might need curr and its left subtree.
                    stack.push(curr);
                    curr = curr.left;
                } else {
                    // curr.start < fromInclusive: skip curr and ENTIRE left subtree; jump right!
                    curr = curr.right;
                }
            }
            if (stack.isEmpty()) {
                break;
            }
            curr = stack.pop();
            if (!curr.start().isBefore(toExclusive)) {
                // curr.start >= toExclusive: since inorder is sorted, everything remaining
                // (curr, curr.right, and everything higher on the stack) is also >= toExclusive!
                break;
            }
            out.add(curr.flight);
            curr = curr.right;
        }
        return out;
    }

    // -------------------------------------------------------------------------
    // Conflict Checking via Predecessor / Successor — O(h)
    // -------------------------------------------------------------------------

    /**
     * Returns true if [start, end) overlaps any active flight on this runway.
     * Uses predecessor/successor in O(h) time under the conflict-free schedule invariant.
     */
    public boolean hasConflict(LocalDateTime start, LocalDateTime end) {
        return findConflict(start, end) != null;
    }

    /**
     * Checks a proposed half-open interval [start, end) against our conflict-free runway
     * BST in O(h) time using ONLY predecessor and successor!
     *
     * Trick worth explaining in the oral interview:
     *   Why do we query with (start, "") using the empty string "" as flightId?
     *   Because every real flight_id is non-empty, and in Java "" < any non-empty String!
     *   So:
     *     - predecessor(start, "") finds the LATEST flight with start_time < start.
     *     - successor(start, "")   finds the EARLIEST flight with start_time >= start
     *       (so even a flight starting at the EXACT same minute 'start' is caught here!).
     *
     * Also records both BST search paths and both neighbor flights for TRACE mode!
     */
    public Flight findConflict(LocalDateTime start, LocalDateTime end) {
        Interval.requireValid(start, end);

        Flight pred = predecessor(start, "");
        lastPredTracePath.clear();
        lastPredTracePath.addAll(lastTracePath);
        lastCheckedPredecessor = pred;

        Flight succ = successor(start, "");
        lastSuccTracePath.clear();
        lastSuccTracePath.addAll(lastTracePath);
        lastCheckedSuccessor = succ;

        if (pred != null && Interval.overlaps(pred.getStartTime(), pred.getEndTime(), start, end)) {
            return pred;
        }
        if (succ != null && Interval.overlaps(succ.getStartTime(), succ.getEndTime(), start, end)) {
            return succ;
        }
        return null;
    }

    /**
     * Finds ALL active flights on this runway whose occupancy [f.start, f.end) intersects
     * [windowStart, windowEnd), in O(h + k) time under the conflict-free invariant!
     *
     * Teacher proof (great for Scenario A — RUNWAY_CLOSURE!):
     *   Any flight overlapping [W1, W2) either:
     *     1. Starts BEFORE W1 (f.start < W1) and ends AFTER W1 (f.end > W1).
     *        Because active flights on this runway don't overlap each other, AT MOST ONE
     *        flight can cross the boundary W1 — and it MUST be predecessor(W1, "")!
     *     2. Starts INSIDE [W1, W2) (W1 <= f.start < W2).
     *        Every such flight is returned by rangeSearch(W1, W2)!
     *   Notice why this caught flight F910078 [08:59, 09:04) in Scenario A [09:00, 11:00):
     *   rangeSearch(09:00, 11:00) alone would miss 08:59, but checking predecessor(09:00, "")
     *   catches it in O(h) time!
     */
    public List<Flight> findIntersecting(LocalDateTime windowStart, LocalDateTime windowEnd) {
        Interval.requireValid(windowStart, windowEnd);
        List<Flight> result = new ArrayList<>();

        // Check the single possible flight starting before windowStart that extends into the window.
        Flight pred = predecessor(windowStart, "");
        if (pred != null && Interval.overlaps(pred.getStartTime(), pred.getEndTime(), windowStart, windowEnd)) {
            result.add(pred);
        }

        // Every flight starting in [windowStart, windowEnd) automatically intersects [windowStart, windowEnd).
        result.addAll(rangeSearch(windowStart, windowEnd));
        return result;
    }

    /**
     * Alias for findIntersecting: returns all conflicting flights for [start, end)
     * in chronological order (e.g., for reporting ALL conflicting IDs in EMERGENCY_INSERT).
     */
    public List<Flight> findAllConflicts(LocalDateTime start, LocalDateTime end) {
        return findIntersecting(start, end);
    }

    /**
     * Formats a TRACE report of the most recent findConflict() call, showing the exact
     * BST paths walked and the predecessor/successor neighbors inspected!
     */
    public String formatLastConflictTrace() {
        StringBuilder sb = new StringBuilder();
        sb.append("[TRACE BST Conflict Check]\n");
        sb.append("  Predecessor path: ").append(lastPredTracePath)
                .append(" -> pred = ").append(lastCheckedPredecessor == null ? "NONE" : lastCheckedPredecessor)
                .append("\n");
        sb.append("  Successor path  : ").append(lastSuccTracePath)
                .append(" -> succ = ").append(lastCheckedSuccessor == null ? "NONE" : lastCheckedSuccessor);
        return sb.toString();
    }
}
