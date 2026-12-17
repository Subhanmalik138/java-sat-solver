package com.subhanmalik.satforge;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class SatForgeTest {

    // ---------- parser ----------

    @Test void parsesBasicDimacs() {
        Formula f = DimacsParser.parse("c hi\np cnf 3 2\n1 -2 0\n3 0\n");
        assertEquals(3, f.numVars());
        assertEquals(2, f.clauses().size());
        assertArrayEquals(new int[]{1, -2}, f.clauses().get(0));
    }

    @Test void clausesMaySpanAndShareLines() {
        Formula f = DimacsParser.parse("p cnf 3 2\n1\n-2 0 3\n0\n%\nignored 9 9\n");
        assertEquals(2, f.clauses().size());
        assertArrayEquals(new int[]{1, -2}, f.clauses().get(0));
        assertArrayEquals(new int[]{3}, f.clauses().get(1));
    }

    @Test void parserRejectsMissingHeader() {
        assertThrows(DimacsParser.DimacsException.class, () -> DimacsParser.parse("1 0\n"));
    }

    @Test void parserRejectsClauseCountMismatch() {
        DimacsParser.DimacsException e = assertThrows(DimacsParser.DimacsException.class,
                () -> DimacsParser.parse("p cnf 1 2\n1 0\n"));
        assertTrue(e.getMessage().contains("declares 2"));
    }

    @Test void parserRejectsOutOfRangeLiteralWithLineNumber() {
        DimacsParser.DimacsException e = assertThrows(DimacsParser.DimacsException.class,
                () -> DimacsParser.parse("p cnf 2 1\n1 7 0\n"));
        assertTrue(e.getMessage().contains("line 2"));
    }

    @Test void parserRejectsUnterminatedClause() {
        assertThrows(DimacsParser.DimacsException.class,
                () -> DimacsParser.parse("p cnf 2 1\n1 -2\n"));
    }

    @Test void parserRejectsNonIntegerToken() {
        assertThrows(DimacsParser.DimacsException.class,
                () -> DimacsParser.parse("p cnf 2 1\n1 x 0\n"));
    }

    @Test void tautologiesAndDuplicatesAreNormalised() {
        Formula f = DimacsParser.parse("p cnf 2 2\n1 -1 2 0\n2 2 0\n");
        assertEquals(1, f.droppedTautologies());
        assertEquals(1, f.clauses().size());
        assertArrayEquals(new int[]{2}, f.clauses().get(0));
    }

    @Test void dimacsRoundTrip() {
        Formula f = Encodings.pigeonhole(3, 2);
        Formula again = DimacsParser.parse(f.toDimacs());
        assertEquals(f.numVars(), again.numVars());
        assertEquals(f.clauses().size(), again.clauses().size());
    }

    // ---------- solver basics ----------

    @Test void emptyFormulaIsSat() {
        SatSolver.Result r = new SatSolver(new Formula(0, List.of())).solve();
        assertEquals(SatSolver.Status.SAT, r.status());
    }

    @Test void emptyClauseIsUnsat() {
        Formula f = DimacsParser.parse("p cnf 1 1\n0\n");
        assertEquals(SatSolver.Status.UNSAT, new SatSolver(f).solve().status());
    }

    @Test void conflictingUnitsAreUnsat() {
        Formula f = DimacsParser.parse("p cnf 1 2\n1 0\n-1 0\n");
        assertEquals(SatSolver.Status.UNSAT, new SatSolver(f).solve().status());
    }

    @Test void unitPropagationChain() {
        // 1, 1->2, 2->3, 3->-4  forces 1,2,3 true and 4 false.
        Formula f = DimacsParser.parse("p cnf 4 4\n1 0\n-1 2 0\n-2 3 0\n-3 -4 0\n");
        SatSolver.Result r = new SatSolver(f).solve();
        assertEquals(SatSolver.Status.SAT, r.status());
        assertTrue(r.model()[1] && r.model()[2] && r.model()[3] && !r.model()[4]);
    }

    @Test void conflictCapYieldsUnknown() {
        SatSolver.Result r = new SatSolver(Encodings.pigeonhole(8, 7))
                .withMaxConflicts(0).solve();
        assertEquals(SatSolver.Status.UNKNOWN, r.status());
    }

    @Test void lubySequence() {
        long[] expected = {1, 1, 2, 1, 1, 2, 4, 1, 1, 2, 1, 1, 2, 4, 8};
        for (int i = 0; i < expected.length; i++)
            assertEquals(expected[i], SatSolver.luby(i + 1), "luby(" + (i + 1) + ")");
    }

    // ---------- encodings with known answers ----------

    @Test void pigeonholeSatWhenHolesSuffice() {
        Formula f = Encodings.pigeonhole(5, 5);
        SatSolver.Result r = new SatSolver(f).solve();
        assertEquals(SatSolver.Status.SAT, r.status());
        assertTrue(f.isSatisfiedBy(r.model()));
    }

    @Test void pigeonholeUnsatWhenPigeonsOutnumberHoles() {
        assertEquals(SatSolver.Status.UNSAT,
                new SatSolver(Encodings.pigeonhole(6, 5)).solve().status());
        assertEquals(SatSolver.Status.UNSAT,
                new SatSolver(Encodings.pigeonhole(8, 7)).solve().status());
    }

    @Test void eightQueens() {
        Formula f = Encodings.nQueens(8);
        SatSolver.Result r = new SatSolver(f).solve();
        assertEquals(SatSolver.Status.SAT, r.status());
        int queens = 0;
        for (int v = 1; v <= 64; v++) if (r.model()[v]) queens++;
        assertEquals(8, queens);
        assertTrue(f.isSatisfiedBy(r.model()));
    }

    @Test void twoAndThreeQueensAreUnsat() {
        assertEquals(SatSolver.Status.UNSAT, new SatSolver(Encodings.nQueens(2)).solve().status());
        assertEquals(SatSolver.Status.UNSAT, new SatSolver(Encodings.nQueens(3)).solve().status());
    }

    @Test void triangleNeedsThreeColours() {
        List<int[]> triangle = List.of(new int[]{0, 1}, new int[]{1, 2}, new int[]{0, 2});
        assertEquals(SatSolver.Status.UNSAT,
                new SatSolver(Encodings.graphColouring(3, 2, triangle)).solve().status());
        Formula three = Encodings.graphColouring(3, 3, triangle);
        SatSolver.Result r = new SatSolver(three).solve();
        assertEquals(SatSolver.Status.SAT, r.status());
        assertTrue(three.isSatisfiedBy(r.model()));
    }

    @Test void oddCycleNeedsThreeColoursEvenCycleNeedsTwo() {
        List<int[]> c5 = List.of(new int[]{0,1}, new int[]{1,2}, new int[]{2,3},
                new int[]{3,4}, new int[]{4,0});
        List<int[]> c6 = List.of(new int[]{0,1}, new int[]{1,2}, new int[]{2,3},
                new int[]{3,4}, new int[]{4,5}, new int[]{5,0});
        assertEquals(SatSolver.Status.UNSAT,
                new SatSolver(Encodings.graphColouring(5, 2, c5)).solve().status());
        assertEquals(SatSolver.Status.SAT,
                new SatSolver(Encodings.graphColouring(6, 2, c6)).solve().status());
    }

    // ---------- brute-force cross-check ----------

    private static boolean bruteForceSat(Formula f) {
        int n = f.numVars();
        for (int mask = 0; mask < (1 << n); mask++) {
            boolean[] assignment = new boolean[n + 1];
            for (int v = 1; v <= n; v++) assignment[v] = (mask & (1 << (v - 1))) != 0;
            if (f.isSatisfiedBy(assignment)) return true;
        }
        return false;
    }

    @Test void agreesWithBruteForceOnRandom3Sat() {
        Random rng = new Random(42);
        int sat = 0, unsat = 0;
        for (int trial = 0; trial < 300; trial++) {
            int vars = 4 + rng.nextInt(9);            // 4..12 vars
            int clauses = (int) (vars * (2.0 + rng.nextDouble() * 4.0));
            List<int[]> raw = new ArrayList<>();
            for (int i = 0; i < clauses; i++) {
                int[] clause = new int[3];
                for (int j = 0; j < 3; j++) {
                    int v = 1 + rng.nextInt(vars);
                    clause[j] = rng.nextBoolean() ? v : -v;
                }
                raw.add(clause);
            }
            Formula f = new Formula(vars, raw);
            SatSolver.Result r = new SatSolver(f).solve();
            boolean expected = bruteForceSat(f);
            assertEquals(expected, r.status() == SatSolver.Status.SAT,
                    "trial " + trial + " vars=" + vars + " clauses=" + clauses);
            if (expected) {
                sat++;
                assertTrue(f.isSatisfiedBy(r.model()));
            } else {
                unsat++;
            }
        }
        // The sweep is only meaningful if it exercised both answers.
        assertTrue(sat > 50 && unsat > 50, "sat=" + sat + " unsat=" + unsat);
    }

    @Test void agreesWithBruteForceOnRandomMixedLengths() {
        Random rng = new Random(7);
        for (int trial = 0; trial < 200; trial++) {
            int vars = 3 + rng.nextInt(8);
            List<int[]> raw = new ArrayList<>();
            int clauses = 5 + rng.nextInt(30);
            for (int i = 0; i < clauses; i++) {
                int len = 1 + rng.nextInt(4);
                int[] clause = new int[len];
                for (int j = 0; j < len; j++) {
                    int v = 1 + rng.nextInt(vars);
                    clause[j] = rng.nextBoolean() ? v : -v;
                }
                raw.add(clause);
            }
            Formula f = new Formula(vars, raw);
            assertEquals(bruteForceSat(f),
                    new SatSolver(f).solve().status() == SatSolver.Status.SAT,
                    "trial " + trial);
        }
    }

    @Test void harderRandomInstanceAtPhaseTransition() {
        // 50 vars, ratio 4.26: the classic hard region for random 3-SAT.
        Random rng = new Random(1234);
        List<int[]> raw = new ArrayList<>();
        for (int i = 0; i < 213; i++) {
            int[] clause = new int[3];
            for (int j = 0; j < 3; j++) {
                int v = 1 + rng.nextInt(50);
                clause[j] = rng.nextBoolean() ? v : -v;
            }
            raw.add(clause);
        }
        Formula f = new Formula(50, raw);
        SatSolver.Result r = new SatSolver(f).solve();
        assertNotEquals(SatSolver.Status.UNKNOWN, r.status());
        if (r.status() == SatSolver.Status.SAT) assertTrue(f.isSatisfiedBy(r.model()));
    }

    // ---------- CLI ----------

    private record CliResult(int exit, String out, String err) {}

    private static CliResult cli(String stdin, String... args) {
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
        int exit = Main.run(args,
                new PrintStream(outBuf, true, StandardCharsets.UTF_8),
                new PrintStream(errBuf, true, StandardCharsets.UTF_8),
                new ByteArrayInputStream(stdin.getBytes(StandardCharsets.UTF_8)));
        return new CliResult(exit, outBuf.toString(StandardCharsets.UTF_8),
                errBuf.toString(StandardCharsets.UTF_8));
    }

    @Test void cliSolveSatExits10() {
        CliResult r = cli("p cnf 2 2\n1 2 0\n-1 0\n", "solve", "-");
        assertEquals(10, r.exit());
        assertTrue(r.out().contains("s SATISFIABLE"));
        assertTrue(r.out().contains("v -1 2 0"));
    }

    @Test void cliSolveUnsatExits20() {
        CliResult r = cli("p cnf 1 2\n1 0\n-1 0\n", "solve", "-");
        assertEquals(20, r.exit());
        assertTrue(r.out().contains("s UNSATISFIABLE"));
    }

    @Test void cliSolveJson() {
        CliResult r = cli("p cnf 1 1\n1 0\n", "solve", "-", "--json");
        assertEquals(10, r.exit());
        assertTrue(r.out().contains("\"status\":\"SAT\""));
        assertTrue(r.out().contains("\"model\":[1]"));
    }

    @Test void cliSolveBadInputExits2() {
        CliResult r = cli("not dimacs", "solve", "-");
        assertEquals(2, r.exit());
        assertTrue(r.err().contains("error:"));
    }

    @Test void cliGenQueensProducesParseableDimacs() {
        CliResult r = cli("", "gen", "queens", "4");
        assertEquals(0, r.exit());
        Formula f = DimacsParser.parse(r.out());
        assertEquals(16, f.numVars());
        assertEquals(SatSolver.Status.SAT, new SatSolver(f).solve().status());
    }

    @Test void cliGenColouring() {
        CliResult r = cli("", "gen", "colouring", "3", "2", "0-1,1-2,0-2");
        assertEquals(0, r.exit());
        Formula f = DimacsParser.parse(r.out());
        assertEquals(SatSolver.Status.UNSAT, new SatSolver(f).solve().status());
    }

    @Test void cliDemoRuns() {
        CliResult r = cli("", "demo");
        assertEquals(0, r.exit());
        assertTrue(r.out().contains("SAT"));
        assertTrue(r.out().contains("UNSAT"));
    }
}
