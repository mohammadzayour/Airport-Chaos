# Airport Chaos — Flight Scheduling & Crisis Recovery Engine (CP3)

**Course:** CSC310 Algorithms and Data Structures (Dr. Mohamed Watfa)  
**Language:** Java (Standard Library only — zero external dependencies, zero built-in algorithm substitutes)  
**Dataset:** `data/airport_flights.csv` (official 1,000-flight synthetic CSV, kept unchanged)

> **Educational simulation only** — not real aviation dispatch or safety software.

---

## 1. Project Architecture & Module-to-Algorithm Mapping

Every required algorithm (Modules A–G) is implemented from scratch with detailed teacher-style comments explaining **what** each step does, **why** it is correct, and its **Big-O complexity**:

| Handout Module | Algorithm / Data Structure | Source File | Complexity |
|---|---|---|---|
| **A. Flight Registry** | Resizable open-addressing hash table with universal hashing `h(k) = ((a·k + b) mod p) mod m`, polynomial string encoding mod `p`, linear probing, tombstones, rehashing, and probe/collision metrics | `src/airportchaos/structures/FlightRegistry.java` | $O(1)$ expected ($O(n)$ worst case) |
| **B. Runway Scheduler** | Custom unbalanced BST per runway (`R1..R5`), keyed by `(start_time, flight_id)`, storing `end_time` and `Flight` per node; iterative insert/search/delete (0/1/2-child), inorder, predecessor, successor, range search, and $O(h)$ conflict check | `src/airportchaos/structures/RunwayBST.java` | $O(h)$ per op ($O(\log n)$ shuffled, $O(n)$ sorted worst case) |
| **C. Crisis Recovery** | Deterministic greedy recovery (`priority -> orig_start -> flight_id`, +5m steps, max 120m delay, duration computed from `end - start`) + Official Scenarios A (`RUNWAY_CLOSURE`), B (`EMERGENCY_INSERT`), C (`MASS_CANCEL`) + live Registry/BST consistency checker | `src/airportchaos/system/AirportSystem.java` | $O((k \log k) + k \cdot s \cdot h)$ |
| **D. Noncomparison Sorting** | Stable Counting Sort on priority (`1–3`), Stable Character-based LSD Radix Sort on `flight_id` (exact lexicographic), Numeric-Key LSD Radix Sort on deterministic nonnegative `long` keys, custom Merge Sort baseline, stability demo & $\Omega(n \log n)$ lower-bound explanation | `src/airportchaos/algorithms/SortingAlgorithms.java` | Counting: $\Theta(n+k)$, Radix: $\Theta(d(n+B))$, Merge: $\Theta(n \log n)$ |
| **E. Disruption Analysis** | 5-minute disruption-load buckets (original start of `DELAYED`/`CANCELLED` flights) + Divide-and-Conquer Maximum Subarray + $O(n^2)$ brute-force reference check + consistent all-zero handling | `src/airportchaos/algorithms/DisruptionAnalyzer.java` | D&C: $\Theta(n \log n)$ via $T(n)=2T(n/2)+O(n)$; Ref: $\Theta(n^2)$ |
| **F. Matrix Multiplication** | $N \times N$ origin-to-destination flight-count matrix $A$ (lexicographic airport order) + $A \times A$ two-leg route-count proxy via Classical $O(N^3)$ and Recursive Strassen (7 subproducts, power-of-2 zero-padding, cropping, cutoff) | `src/airportchaos/algorithms/MatrixOps.java` | Classical: $\Theta(N^3)$; Strassen: $\Theta(N^{\log_2 7}) \approx \Theta(N^{2.807})$ |
| **G. Static Perfect Hashing** | Two-level FKS static perfect hash table for the fixed 20 crisis rule IDs (`101..283`), universal hashing at both levels, $s_i^2$ secondary tables, parameter re-selection until collision-free, storage report | `src/airportchaos/structures/PerfectHashTable.java` | Lookup: $O(1)$ **worst-case**; Space: $O(n)$ ($\sum s_i^2 \le 4n$) |
| **CLI & Runners** | Interactive numbered menu, quote-aware batch command runner, `TRACE` mode | `src/airportchaos/cli/Main.java`, `CommandRunner.java` | — |
| **Tests & Benchmarks** | 18 automated self-contained tests + 4 scale/complexity benchmarks | `src/airportchaos/tests/TestSuite.java`, `src/airportchaos/benchmarks/BenchmarkSuite.java` | — |

### Folder Layout

```text
data/airport_flights.csv           Official dataset (1,000 flights, UNCHANGED)
scripts/
  scenario_a.txt                   Official Scenario A (fresh load)
  scenario_b.txt                   Official Scenario B (fresh load)
  scenario_c.txt                   Official Scenario C (fresh load)
  demo_all_scenarios.txt           Runs Scenarios A, B, C (each from a fresh load) + Sort + Analyze
  interview_trace_demo.txt         Demonstrates TRACE ON for hash probes, BST paths/neighbors, and sorting passes
src/airportchaos/
  model/                           Status, Runway, Flight
  util/                            TimeUtil, Interval ([start, end))
  structures/                      FlightRegistry, RunwayBST, PerfectHashTable
  algorithms/                      SortingAlgorithms, DisruptionAnalyzer, MatrixOps
  system/                          AirportSystem
  cli/                             CommandRunner, Main
  benchmarks/                      BenchmarkSuite
  tests/                           TestSuite
```

---

## 2. How to Compile & Run

Requirements: **Java 17+** (tested cleanly on JDK 26 with `-Xlint:all`, zero warnings, zero external dependencies).

### Compile Everything

```bash
rm -rf out && mkdir -p out
javac -d out $(find src -name '*.java')
```

### Run Interactive Numbered Menu

```bash
java -cp out airportchaos.cli.Main
```

### Run Batch / Scenario Scripts

```bash
# Individual official scenarios (each starts from a fresh LOAD):
java -cp out airportchaos.cli.Main --batch scripts/scenario_a.txt
java -cp out airportchaos.cli.Main --batch scripts/scenario_b.txt
java -cp out airportchaos.cli.Main --batch scripts/scenario_c.txt

# All scenarios + sorting + analytics (with fresh LOAD before each scenario):
java -cp out airportchaos.cli.Main --batch scripts/demo_all_scenarios.txt

# Oral interview TRACE demonstration (hash probes, BST paths/neighbors, sorting passes):
java -cp out airportchaos.cli.Main --batch scripts/interview_trace_demo.txt
```

### Run Automated Test Suite (18 Tests)

```bash
java -cp out airportchaos.tests.TestSuite
```

### Run Benchmark Suite (All 4 Section-5 Experiments)

```bash
java -cp out airportchaos.benchmarks.BenchmarkSuite
```

---

## 3. Exact CLI Command Syntax

Timestamps always follow `"YYYY-MM-DD HH:MM"` (wrap in double quotes when typing commands because timestamps contain a space). Half-open intervals `[start, end)` mean an arrival at `09:20` does **not** conflict with a flight ending at `09:20`.

| Command | Exact Syntax | Description |
|---|---|---|
| `LOAD` | `LOAD <csv_path>` | Resets all state and loads flights from CSV (e.g., `LOAD data/airport_flights.csv`) |
| `LIST_RUNWAY` | `LIST_RUNWAY <R1..R5>` | Prints inorder chronological listing of active flights on that runway + BST height |
| `FIND` | `FIND <flight_id>` | Case-sensitive $O(1)$ expected lookup in `FlightRegistry` (with `TRACE ON`, shows encoding `k` & probe sequence) |
| `ADD` | `ADD <id> <airline> <origin> <dest> <runway> "<start>" "<end>" <priority>` | Validates and inserts a new flight if ID is unique and interval is conflict-free |
| `CANCEL` | `CANCEL <flight_id>` | Removes active flight from its `RunwayBST`, sets status `CANCELLED`, retains record in `FlightRegistry` |
| `RESCHEDULE` | `RESCHEDULE <flight_id> [<new_runway>] "<new_start>" "<new_end>"` | Moves an active flight with atomic rollback on conflict; sets status `DELAYED` |
| `CHECK_CONFLICT` | `CHECK_CONFLICT <runway> "<start>" "<end>"` | Checks interval via $O(h)$ BST predecessor/successor (with `TRACE ON`, prints BST paths & neighbors) |
| `RUNWAY_CLOSURE` | `RUNWAY_CLOSURE <runway> "<start>" "<end>"` | Runs Scenario A deterministic crisis recovery on one runway |
| `EMERGENCY_INSERT` | `EMERGENCY_INSERT <id> <airline> <origin> <dest> <runway> "<start>" "<end>" <priority> [ACCEPT\|DECLINE]` | Runs Scenario B; reports conflicts and offers earliest conflict-free later slot (+5m increments, 0 existing flights moved) |
| `MASS_CANCEL` | `MASS_CANCEL "<start>" "<end>"` | Runs Scenario C: cancels all active flights across `R1..R5` whose START lies in `[start, end)` |
| `SORT_PRIORITY` | `SORT_PRIORITY [SHOW <count\|ALL>]` | Stable Counting Sort on priority `1–3` + stability demo + $\Omega(n \log n)$ explanation |
| `SORT_ID` | `SORT_ID [SHOW <count\|ALL>]` | Stable character-based LSD Radix Sort on `flight_id` + numeric keys + stability demo |
| `ANALYZE` | `ANALYZE` | Runs Module E (D&C Max Subarray + $O(n^2)$ check), Module F (Classical vs Strassen $A \times A$), and Module G (FKS) |
| `BENCHMARK` | `BENCHMARK` | Runs all 4 benchmarks (hash load factors, BST sorted vs shuffled, sorting, Classical vs Strassen) |
| `STATS` | `STATS` | Prints hash parameters/metrics, status breakdown, per-runway BST sizes/heights, and live consistency check |
| `TRACE` | `TRACE <ON\|OFF>` | Enables/disables step-by-step tracing of hash probes, BST paths/neighbors, and sorting passes |
| `HELP` / `EXIT` | `HELP` / `EXIT` | Prints command reference / exits interactive mode |

---

## 4. Documented Algorithm Parameters & Official Scenario Results

### Universal Hashing (`FlightRegistry`)
- **String-to-integer encoding:** Polynomial rolling hash `k = (sum of charAt(i) * 131^(L-1-i)) mod p` (case-sensitive). Full original strings are always compared with `.equals()` on lookup/insert/delete to guarantee zero false matches from encoding collisions.
- **Universal hash:** `h(k) = ((a * k + b) mod p) mod m`
  - `p = 2,147,483,647` ($2^{31} - 1$, Mersenne prime — ensures `a * k + b <= 4.61e18 < Long.MAX_VALUE`, zero 64-bit overflow!)
  - `a = 46,685,904` (in `[1, p - 1]`, deterministic seed `20261127L`)
  - `b = 556,843,252` (in `[0, p - 1]`)
  - `m` starts at prime `17`, grows via `nextPrime(2 * m)` whenever `(size + tombstones + 1) / m > 0.70` (reaches `m = 2,729` for 1,000 flights, load factor `0.3664`).

### Strassen Matrix Multiplication (`MatrixOps`)
- **Zero-padding:** Pads $N \times N$ to $M \times M$ where $M = 2^{\lceil \log_2 N \rceil}$ (for the 14 official airports: `14 -> 16`), then crops back to $N \times N$.
- **Documented cutoffs:** `DEMO_CUTOFF = 4` (for the 14×14 airport matrix so Strassen genuinely recurses `16 -> 8 -> 4`), `DEFAULT_CUTOFF = 32` (for larger matrices and benchmarks).

### Two-Level FKS Static Perfect Hashing (`PerfectHashTable`)
- Fixed 20 crisis rule IDs (`101..283`), `p = 10007`, `m1 = 20`, `a1 = 7392`, `b1 = 5682` (1 Level-1 attempt).
- Storage: `m1 = 20` primary + `sum(s_i^2) = 32` secondary (`<= 4n = 80`) = **52 total slots**, **0 collisions**, strictly $O(1)$ worst-case lookup!

### Official Scenario Baseline Results (Each Run from a Fresh Load of `data/airport_flights.csv`)
- **Scenario A (`RUNWAY_CLOSURE R1 "2026-11-27 09:00" "2026-11-27 11:00"`):**
  - **18** R1 flights affected (including `F910078 [08:59, 09:04)` and `B610095 [10:58, 11:03)`), **1** delayed (`BA10079` moved from `09:06–09:11` to `11:00–11:05`, delay **114 min**), **17** cancelled, total delay **114 min**. Runways `R2–R5` remain completely unchanged (200 each).
  - Disruption Max Subarray: buckets `[107..131]` (`2026-11-27 08:55` to `11:00`), total = **18** (matches $O(n^2)$ reference).
- **Scenario B (`EMERGENCY_INSERT EM90001 EM JFK BOS R1 "2026-11-27 09:00" "2026-11-27 09:05" 1`):**
  - Requested `[09:00, 09:05)` conflicts with **`F910078 [08:59, 09:04)`**.
  - Earliest feasible later slot (+5m increments, 0 existing flights moved): **`[2026-11-27 23:20, 2026-11-27 23:25)`** (delay **860 min**). Inserted only when conflict-free and accepted.
- **Scenario C (`MASS_CANCEL "2026-11-27 14:00" "2026-11-27 15:00"`):**
  - **45** flights cancelled across all 5 runways (955 active left in BSTs; all 1,000 retained in `FlightRegistry` with the 45 marked `CANCELLED`).
  - Disruption Max Subarray: buckets `[168..179]` (`2026-11-27 14:00` to `15:00`), total = **45** (matches $O(n^2)$ reference).

---

## 5. Quick Study Guide for the Oral Interview

Every `.java` file starts with a plain-English **Teacher's Overview** — read those before your interview! Here are the top questions professors love to ask:

1. **Why do we need TOMBSTONES in linear probing?**  
   If key `A` and key `B` hashed to slot 5 (`A` in 5, `B` in 6) and we deleted `A` by setting slot 5 back to `EMPTY`, a future search for `B` would stop at 5 and wrongly say "not found". A `DELETED` tombstone tells searches "keep probing!", while insertions may recycle the tombstone **only after** probing to `EMPTY` to make sure the new key isn't already a duplicate further down the chain.
2. **Why is checking ONLY predecessor and successor enough to detect BST conflicts in $O(h)$?**  
   Because the BST enforces a **conflict-free schedule invariant** sorted by `(start_time, flight_id)`. No flight earlier than `predecessor(start, "")` can extend past `predecessor.startTime < start`, and if `successor(start, "")` starts at or after `end`, every later flight also starts $\ge \text{end}$. Querying with empty string `""` catches exact start-time ties on the successor side!
3. **Why does Counting Sort loop RIGHT-TO-LEFT (`i = n - 1` down to `0`)?**  
   Because `prefix[bucket]` points to the *end* of each bucket and decrements on each placement. Walking backwards puts the last tied element at the end of its bucket and the first tied element at the front — guaranteeing **stability**, which LSD Radix Sort depends on!
4. **Why do Counting Sort and LSD Radix Sort beat the $\Omega(n \log n)$ sorting lower bound?**  
   The $\Omega(n \log n)$ proof applies ONLY to *comparison-based* sorts (binary decision tree with $\ge n!$ leaves $\implies$ height $\ge \log_2(n!) = \Omega(n \log n)$). Counting and Radix sort don't compare pairs; they use integer keys / character codes directly as array indices into buckets in $O(1)$.
5. **Why does Strassen lose to classical $O(N^3)$ on small matrices like $14 \times 14$?**  
   Strassen does 18 matrix additions/subtractions plus quadrant array allocations at every recursive level (and zero-padding waste like `384 -> 512`), so its large constant factor outweighs saving 1 of 8 recursive multiplications until $N$ is large.
6. **Why does FKS static perfect hashing use $O(n)$ space even though each second-level table has size $s_i^2$?**  
   With universal hashing at Level 1 (`m1 = n`), the expected value $E[\sum s_i^2] < 2n$, so by Markov's inequality rechoosing `(a1, b1)` quickly finds a Level-1 hash with $\sum s_i^2 \le 4n = O(n)$. And at Level 2, hashing $s_i$ keys into $s_i^2$ slots has collision probability $< 1/2$, so we quickly find collision-free `(a2, b2)` giving guaranteed $O(1)$ **worst-case** lookups!
