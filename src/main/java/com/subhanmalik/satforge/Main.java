package com.subhanmalik.satforge;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * SatForge CLI.
 *
 * <pre>
 *   solve &lt;file.cnf|-&gt; [--json] [--max-conflicts N]   exit 10 SAT, 20 UNSAT, 0 UNKNOWN
 *   check &lt;file.cnf&gt; &lt;model.txt&gt;                    exit 0 valid, 1 invalid
 *   gen pigeonhole &lt;pigeons&gt; &lt;holes&gt;
 *   gen queens &lt;n&gt;
 *   gen colouring &lt;vertices&gt; &lt;colours&gt; &lt;u-v,u-v,...&gt;
 *   demo
 * </pre>
 *
 * Exit codes 10/20 follow the SAT-competition convention so scripts can
 * branch on the answer without parsing output. Input errors exit 2.
 */
public final class Main {
    private Main() {}

    public static void main(String[] args) {
        System.exit(run(args, System.out, System.err, System.in));
    }

    static int run(String[] args, PrintStream out, PrintStream err, InputStream in) {
        if (args.length == 0) { usage(err); return 2; }
        try {
            return switch (args[0]) {
                case "solve" -> solve(args, out, in);
                case "check" -> check(args, out, in);
                case "gen" -> gen(args, out);
                case "demo" -> demo(out);
                case "help", "--help", "-h" -> { usage(out); yield 0; }
                default -> { err.println("unknown command: " + args[0]); usage(err); yield 2; }
            };
        } catch (DimacsParser.DimacsException | IllegalArgumentException e) {
            err.println("error: " + e.getMessage());
            return 2;
        } catch (IOException e) {
            err.println("error: " + e.getMessage());
            return 2;
        }
    }

    private static void usage(PrintStream out) {
        out.println("""
                SatForge - a CDCL SAT solver for DIMACS CNF

                Usage:
                  solve <file.cnf|-> [--json] [--max-conflicts N]
                  check <file.cnf> <model.txt>
                  gen pigeonhole <pigeons> <holes>
                  gen queens <n>
                  gen colouring <vertices> <colours> <u-v,u-v,...>
                  demo

                solve exits 10 on SAT, 20 on UNSAT, 0 on UNKNOWN (conflict cap hit).
                check exits 0 when the model satisfies the formula, 1 otherwise.""");
    }

    private static String readInput(String path, InputStream in) throws IOException {
        if (path.equals("-")) return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        return Files.readString(Path.of(path), StandardCharsets.UTF_8);
    }

    private static int solve(String[] args, PrintStream out, InputStream in) throws IOException {
        if (args.length < 2) throw new IllegalArgumentException("solve needs a .cnf file (or - for stdin)");
        boolean json = false;
        long maxConflicts = Long.MAX_VALUE;
        for (int i = 2; i < args.length; i++) {
            switch (args[i]) {
                case "--json" -> json = true;
                case "--max-conflicts" -> {
                    if (i + 1 >= args.length) throw new IllegalArgumentException("--max-conflicts needs a number");
                    maxConflicts = Long.parseLong(args[++i]);
                    if (maxConflicts < 0) throw new IllegalArgumentException("--max-conflicts must be >= 0");
                }
                default -> throw new IllegalArgumentException("unknown option: " + args[i]);
            }
        }
        Formula formula = DimacsParser.parse(readInput(args[1], in));
        SatSolver.Result result = new SatSolver(formula).withMaxConflicts(maxConflicts).solve();
        if (json) printJson(out, formula, result);
        else printText(out, formula, result);
        return switch (result.status()) {
            case SAT -> 10;
            case UNSAT -> 20;
            case UNKNOWN -> 0;
        };
    }

    private static void printText(PrintStream out, Formula formula, SatSolver.Result result) {
        out.println("c vars=" + formula.numVars() + " clauses=" + formula.clauses().size()
                + " conflicts=" + result.stats().conflicts()
                + " decisions=" + result.stats().decisions()
                + " propagations=" + result.stats().propagations()
                + " restarts=" + result.stats().restarts()
                + " learnt=" + result.stats().learntClauses()
                + " time_ms=" + result.stats().elapsedMillis());
        switch (result.status()) {
            case SAT -> {
                out.println("s SATISFIABLE");
                StringBuilder sb = new StringBuilder("v");
                for (int v = 1; v <= formula.numVars(); v++)
                    sb.append(' ').append(result.model()[v] ? v : -v);
                out.println(sb.append(" 0"));
            }
            case UNSAT -> out.println("s UNSATISFIABLE");
            case UNKNOWN -> out.println("s UNKNOWN");
        }
    }

    private static void printJson(PrintStream out, Formula formula, SatSolver.Result result) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"status\":\"").append(result.status()).append('"');
        sb.append(",\"vars\":").append(formula.numVars());
        sb.append(",\"clauses\":").append(formula.clauses().size());
        if (result.status() == SatSolver.Status.SAT) {
            sb.append(",\"model\":[");
            for (int v = 1; v <= formula.numVars(); v++) {
                if (v > 1) sb.append(',');
                sb.append(result.model()[v] ? v : -v);
            }
            sb.append(']');
        }
        SatSolver.Stats s = result.stats();
        sb.append(",\"stats\":{\"decisions\":").append(s.decisions())
          .append(",\"propagations\":").append(s.propagations())
          .append(",\"conflicts\":").append(s.conflicts())
          .append(",\"restarts\":").append(s.restarts())
          .append(",\"learntClauses\":").append(s.learntClauses())
          .append(",\"elapsedMillis\":").append(s.elapsedMillis())
          .append("}}");
        out.println(sb);
    }

    private static int check(String[] args, PrintStream out, InputStream in) throws IOException {
        if (args.length < 3) throw new IllegalArgumentException("check needs <file.cnf> <model.txt>");
        Formula formula = DimacsParser.parse(readInput(args[1], in));
        String modelText = readInput(args[2], in);
        boolean[] assignment = new boolean[formula.numVars() + 1];
        boolean[] assigned = new boolean[formula.numVars() + 1];
        for (String token : modelText.replaceAll("(?m)^[sv]\\b", " ").split("\\s+")) {
            if (token.isEmpty()) continue;
            int lit;
            try {
                lit = Integer.parseInt(token);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("model contains a non-integer token: '" + token + "'");
            }
            if (lit == 0) continue;
            if (Math.abs(lit) > formula.numVars())
                throw new IllegalArgumentException("model literal " + lit + " exceeds the formula's variables");
            assignment[Math.abs(lit)] = lit > 0;
            assigned[Math.abs(lit)] = true;
        }
        for (int v = 1; v <= formula.numVars(); v++)
            if (!assigned[v]) {
                out.println("invalid: variable " + v + " is not assigned");
                return 1;
            }
        if (formula.isSatisfiedBy(assignment)) {
            out.println("valid: model satisfies all " + formula.clauses().size() + " clauses");
            return 0;
        }
        out.println("invalid: model does not satisfy the formula");
        return 1;
    }

    private static int gen(String[] args, PrintStream out) {
        if (args.length < 2) throw new IllegalArgumentException("gen needs pigeonhole, queens or colouring");
        Formula formula = switch (args[1]) {
            case "pigeonhole" -> {
                if (args.length != 4) throw new IllegalArgumentException("gen pigeonhole <pigeons> <holes>");
                yield Encodings.pigeonhole(Integer.parseInt(args[2]), Integer.parseInt(args[3]));
            }
            case "queens" -> {
                if (args.length != 3) throw new IllegalArgumentException("gen queens <n>");
                yield Encodings.nQueens(Integer.parseInt(args[2]));
            }
            case "colouring" -> {
                if (args.length != 5)
                    throw new IllegalArgumentException("gen colouring <vertices> <colours> <u-v,u-v,...>");
                List<int[]> edges = new ArrayList<>();
                if (!args[4].isEmpty()) {
                    for (String pair : args[4].split(",")) {
                        String[] uv = pair.split("-");
                        if (uv.length != 2) throw new IllegalArgumentException("bad edge: '" + pair + "'");
                        edges.add(new int[]{Integer.parseInt(uv[0]), Integer.parseInt(uv[1])});
                    }
                }
                yield Encodings.graphColouring(
                        Integer.parseInt(args[2]), Integer.parseInt(args[3]), edges);
            }
            default -> throw new IllegalArgumentException("unknown generator: " + args[1]);
        };
        out.print(formula.toDimacs());
        return 0;
    }

    private static int demo(PrintStream out) {
        out.println("8-queens as SAT (64 vars):");
        Formula queens = Encodings.nQueens(8);
        SatSolver.Result qr = new SatSolver(queens).solve();
        out.println("  " + qr.status() + " in " + qr.stats().conflicts() + " conflicts");
        if (qr.status() == SatSolver.Status.SAT) {
            for (int r = 0; r < 8; r++) {
                StringBuilder row = new StringBuilder("  ");
                for (int c = 0; c < 8; c++)
                    row.append(qr.model()[Encodings.queenVar(r, c, 8)] ? " Q" : " .");
                out.println(row);
            }
        }
        out.println("Pigeonhole, 6 pigeons into 5 holes (30 vars):");
        SatSolver.Result pr = new SatSolver(Encodings.pigeonhole(6, 5)).solve();
        out.println("  " + pr.status() + " in " + pr.stats().conflicts() + " conflicts, "
                + pr.stats().learntClauses() + " learnt clauses");
        out.println("Triangle graph, 2 colours:");
        Formula tri = Encodings.graphColouring(3, 2, List.of(
                new int[]{0, 1}, new int[]{1, 2}, new int[]{0, 2}));
        out.println("  " + new SatSolver(tri).solve().status());
        out.println("Triangle graph, 3 colours:");
        Formula tri3 = Encodings.graphColouring(3, 3, List.of(
                new int[]{0, 1}, new int[]{1, 2}, new int[]{0, 2}));
        SatSolver.Result tr = new SatSolver(tri3).solve();
        StringBuilder colours = new StringBuilder("  " + tr.status() + ":");
        for (int v = 0; v < 3; v++)
            for (int c = 0; c < 3; c++)
                if (tr.model()[Encodings.colourVar(v, c, 3)])
                    colours.append(" vertex ").append(v).append(" = colour ").append(c).append(';');
        out.println(colours);
        return 0;
    }
}
