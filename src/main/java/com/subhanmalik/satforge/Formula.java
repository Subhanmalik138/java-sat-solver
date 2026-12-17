package com.subhanmalik.satforge;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * A CNF formula: variables are numbered 1..numVars, a literal is a non-zero
 * int whose sign is its polarity, and each clause is a disjunction of
 * literals. Clauses are normalised on construction: duplicate literals are
 * removed and tautological clauses (containing both x and -x) are dropped,
 * since they can never constrain a model.
 */
public final class Formula {
    private final int numVars;
    private final List<int[]> clauses;
    private final int droppedTautologies;

    public Formula(int numVars, List<int[]> rawClauses) {
        if (numVars < 0) throw new IllegalArgumentException("numVars must be >= 0");
        this.numVars = numVars;
        this.clauses = new ArrayList<>();
        int dropped = 0;
        for (int[] raw : rawClauses) {
            LinkedHashSet<Integer> seen = new LinkedHashSet<>();
            boolean tautology = false;
            for (int lit : raw) {
                if (lit == 0) throw new IllegalArgumentException("0 is not a literal");
                if (Math.abs(lit) > numVars)
                    throw new IllegalArgumentException(
                            "literal " + lit + " exceeds declared " + numVars + " variables");
                if (seen.contains(-lit)) tautology = true;
                seen.add(lit);
            }
            if (tautology) {
                dropped++;
            } else {
                clauses.add(seen.stream().mapToInt(Integer::intValue).toArray());
            }
        }
        this.droppedTautologies = dropped;
    }

    public int numVars() { return numVars; }

    public List<int[]> clauses() { return clauses; }

    public int droppedTautologies() { return droppedTautologies; }

    /**
     * Checks a complete assignment (index 1..numVars, true = variable true)
     * against every clause. An empty clause is never satisfied.
     */
    public boolean isSatisfiedBy(boolean[] assignment) {
        for (int[] clause : clauses) {
            boolean ok = false;
            for (int lit : clause) {
                boolean value = assignment[Math.abs(lit)];
                if (lit > 0 ? value : !value) { ok = true; break; }
            }
            if (!ok) return false;
        }
        return true;
    }

    /** Serialises back to DIMACS CNF text. */
    public String toDimacs() {
        StringBuilder sb = new StringBuilder();
        sb.append("p cnf ").append(numVars).append(' ').append(clauses.size()).append('\n');
        for (int[] clause : clauses) {
            for (int lit : clause) sb.append(lit).append(' ');
            sb.append("0\n");
        }
        return sb.toString();
    }

    @Override public String toString() {
        return "Formula[vars=" + numVars + ", clauses=" + clauses.size()
                + ", first=" + (clauses.isEmpty() ? "[]" : Arrays.toString(clauses.get(0))) + "]";
    }
}
