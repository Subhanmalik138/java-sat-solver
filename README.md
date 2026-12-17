# SatForge — CDCL SAT Solver CLI

A zero-dependency Java 17 SAT solver for DIMACS CNF, built the way real
solvers are built: watched literals, 1-UIP clause learning, VSIDS branching
with phase saving, Luby restarts, and learnt-clause reduction. SAT is the
engine under dependency resolvers, schedulers, hardware verification, and
configuration tools — this is that engine, small enough to read in an
afternoon.

## Quick start

```bash
./build.sh
java -jar out/satforge.jar demo
```

```
8-queens as SAT (64 vars):
  SAT in 14 conflicts
   . . . Q . . . .
   . . . . . Q . .
   . . . . . . . Q
   . Q . . . . . .
   . . . . . . Q .
   Q . . . . . . .
   . . Q . . . . .
   . . . . Q . . .
Pigeonhole, 6 pigeons into 5 holes (30 vars):
  UNSAT in 145 conflicts, 144 learnt clauses
Triangle graph, 2 colours:
  UNSAT
Triangle graph, 3 colours:
  SAT: vertex 0 = colour 2; vertex 1 = colour 1; vertex 2 = colour 0;
```

## Commands

```bash
# Solve a DIMACS file (or stdin with -). Exit 10 = SAT, 20 = UNSAT,
# 0 = UNKNOWN (conflict cap hit), 2 = input error — the SAT-competition
# convention, so scripts branch on $? without parsing output.
java -jar out/satforge.jar solve examples/triangle.cnf
java -jar out/satforge.jar gen queens 8 | java -jar out/satforge.jar solve - --json

# Cap the search; exceeding the cap reports UNKNOWN instead of running forever
java -jar out/satforge.jar solve hard.cnf --max-conflicts 100000

# Independently verify a model against a formula (exit 0 valid, 1 invalid)
java -jar out/satforge.jar check formula.cnf model.txt

# Generate classic instances with known answers
java -jar out/satforge.jar gen pigeonhole 6 5
java -jar out/satforge.jar gen queens 8
java -jar out/satforge.jar gen colouring 3 2 0-1,1-2,0-2
```

Text output follows the DIMACS solver convention (`s SATISFIABLE` /
`v <literals> 0`) with a `c` stats line carrying conflicts, decisions,
propagations, restarts, learnt clauses, and time. `--json` emits the same
information as one JSON object.

## How it works

- **Watched literals.** Each clause of length ≥ 2 watches two of its
  literals. Unit propagation only visits a clause when a watched literal
  becomes false, and backtracking never has to repair watch lists — the
  single most important performance idea in modern SAT solving.
- **1-UIP clause learning.** A conflict is analysed back through the
  implication graph to the first unique implication point. The learnt
  clause records *why* the conflict happened, asserts one literal after
  backjumping, and prunes the same dead end everywhere else in the search.
- **VSIDS + phase saving.** Variables that appear in recent conflicts get
  branched on first (activity decays exponentially), and each variable
  remembers its last polarity, so restarts resume near the previous
  assignment instead of starting blind.
- **Luby restarts** (100, 100, 200, 100, 100, 200, 400, … conflicts) and
  periodic **learnt-clause reduction** that never removes a clause justifying
  a current assignment.
- **Strict DIMACS parsing** with line-numbered errors, clause-count and
  literal-range validation, tautology/duplicate normalisation. A SAT model
  is verified against the original formula before it is reported.

Honest limits: this is a teaching-scale solver, not Kissat. Branching picks
the most active variable with a linear scan rather than a heap, there is no
inprocessing (no variable elimination, vivification, or blocked-clause
removal), and pigeonhole instances — exponentially hard for
resolution-based solvers — show it: 6 pigeons into 5 holes takes 145
conflicts, 10 into 9 takes about 27 seconds. Structured and random
instances in the hundreds of variables are comfortable.

## Tests

```bash
./build.sh test
```

31 JUnit tests, including a brute-force cross-check: 500 seeded random
instances (mixed clause lengths, ratios spanning the phase transition) are
solved both by SatForge and by exhaustive enumeration, and the answers must
agree. Encodings are checked against known results — pigeonhole SAT/UNSAT
either side of the boundary, 8-queens (exactly 8 queens in the model),
2- and 3-queens UNSAT, odd cycles needing 3 colours — plus parser error
cases and CLI exit codes.

## Layout

```
src/main/java/com/subhanmalik/satforge/
  Formula.java       CNF model, normalisation, model checking, DIMACS output
  DimacsParser.java  strict DIMACS parser with line-numbered errors
  SatSolver.java     CDCL engine: watched literals, 1-UIP, VSIDS, restarts
  Encodings.java     pigeonhole, graph colouring, n-queens as CNF
  Main.java          CLI: solve / check / gen / demo
src/test/java/com/subhanmalik/satforge/
  SatForgeTest.java  31 JUnit tests incl. brute-force cross-check
examples/
  triangle.cnf       2-colouring a triangle (UNSAT)
```

## Tech stack

Java 17, no runtime dependencies. JUnit 5 (console standalone) for tests,
fetched by `build.sh` only if not already present.

## License

MIT — see [LICENSE](LICENSE).
