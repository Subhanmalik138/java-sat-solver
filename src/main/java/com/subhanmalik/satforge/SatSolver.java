package com.subhanmalik.satforge;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A CDCL SAT solver in the MiniSat tradition, written from scratch:
 *
 * <ul>
 *   <li><b>Watched literals</b> — each clause of length &ge; 2 watches two of
 *       its literals, so unit propagation only visits a clause when one of
 *       those two literals becomes false. Backtracking needs no watch-list
 *       repair, which is what makes the scheme fast in practice.</li>
 *   <li><b>1-UIP clause learning</b> — every conflict is analysed to the
 *       first unique implication point; the learnt clause asserts one literal
 *       after backjumping to the second-highest level in it.</li>
 *   <li><b>VSIDS</b> variable activity with exponential decay, plus phase
 *       saving, so restarts resume near the last assignment instead of
 *       starting blind.</li>
 *   <li><b>Luby restarts</b> and periodic learnt-clause reduction (locked
 *       clauses that justify a current assignment are never removed).</li>
 * </ul>
 *
 * A SAT answer is verified against the original formula before it is
 * returned; a model that does not satisfy every clause is a bug, and the
 * solver throws rather than report it.
 */
public final class SatSolver {

    public enum Status { SAT, UNSAT, UNKNOWN }

    public record Result(Status status, boolean[] model, Stats stats) {}

    public record Stats(long decisions, long propagations, long conflicts,
                        long restarts, long learntClauses, long elapsedMillis) {}

    private static final class Clause {
        final int[] lits;
        final boolean learnt;
        double activity;
        Clause(int[] lits, boolean learnt) { this.lits = lits; this.learnt = learnt; }
    }

    private final Formula formula;
    private final int n;
    private final List<Clause> clauses = new ArrayList<>();
    /** watches.get(idx(lit)) = indices of clauses watching that literal. */
    private final List<List<Integer>> watches = new ArrayList<>();
    private final int[] assigns;   // per var: 1 true, -1 false, 0 unassigned
    private final int[] level;
    private final int[] reason;    // clause index that implied the var, or -1
    private final boolean[] polarity;
    private final double[] activity;
    private final boolean[] seen;
    private final List<Integer> trail = new ArrayList<>();
    private final List<Integer> trailLim = new ArrayList<>();
    private int qhead = 0;
    private double varInc = 1.0;
    private boolean ok = true;

    private long decisions, propagations, conflicts, restarts, learntTotal;
    private long maxConflicts = Long.MAX_VALUE;

    public SatSolver(Formula formula) {
        this.formula = formula;
        this.n = formula.numVars();
        assigns = new int[n + 1];
        level = new int[n + 1];
        reason = new int[n + 1];
        polarity = new boolean[n + 1];
        activity = new double[n + 1];
        seen = new boolean[n + 1];
        Arrays.fill(reason, -1);
        for (int i = 0; i < 2 * Math.max(n, 1); i++) watches.add(new ArrayList<>());

        for (int[] raw : formula.clauses()) {
            if (raw.length == 0) { ok = false; continue; }
            int idx = addClause(raw.clone(), false);
            if (raw.length == 1 && !enqueue(raw[0], idx)) ok = false;
        }
        // Seed VSIDS with occurrence counts so the first decisions are sane.
        for (int[] raw : formula.clauses())
            for (int lit : raw) activity[Math.abs(lit)] += 1.0;
    }

    /** Caps the search; exceeding the cap yields {@link Status#UNKNOWN}. */
    public SatSolver withMaxConflicts(long max) {
        this.maxConflicts = max;
        return this;
    }

    private static int idx(int lit) {
        int v = Math.abs(lit);
        return lit > 0 ? 2 * (v - 1) : 2 * (v - 1) + 1;
    }

    private int litValue(int lit) {
        int a = assigns[Math.abs(lit)];
        if (a == 0) return 0;
        return (lit > 0) == (a > 0) ? 1 : -1;
    }

    private int decisionLevel() { return trailLim.size(); }

    private int addClause(int[] lits, boolean learnt) {
        int id = clauses.size();
        clauses.add(new Clause(lits, learnt));
        if (lits.length >= 2) {
            watches.get(idx(lits[0])).add(id);
            watches.get(idx(lits[1])).add(id);
        }
        return id;
    }

    private boolean enqueue(int lit, int reasonClause) {
        int value = litValue(lit);
        if (value != 0) return value > 0;
        int v = Math.abs(lit);
        assigns[v] = lit > 0 ? 1 : -1;
        polarity[v] = lit > 0;
        level[v] = decisionLevel();
        reason[v] = reasonClause;
        trail.add(lit);
        return true;
    }

    private void cancelUntil(int targetLevel) {
        if (decisionLevel() <= targetLevel) return;
        int keep = trailLim.get(targetLevel);
        for (int i = trail.size() - 1; i >= keep; i--) {
            int v = Math.abs(trail.get(i));
            assigns[v] = 0;
            reason[v] = -1;
            // polarity[] already holds the last value: that is phase saving.
        }
        trail.subList(keep, trail.size()).clear();
        trailLim.subList(targetLevel, trailLim.size()).clear();
        qhead = Math.min(qhead, trail.size());
    }

    /**
     * Unit propagation over watched literals.
     *
     * @return the index of a conflicting clause, or -1 if propagation
     *         completed without conflict
     */
    private int propagate() {
        while (qhead < trail.size()) {
            int falseLit = -trail.get(qhead++);
            propagations++;
            List<Integer> ws = watches.get(idx(falseLit));
            List<Integer> kept = new ArrayList<>(ws.size());
            int conflict = -1;
            for (int i = 0; i < ws.size(); i++) {
                int clauseId = ws.get(i);
                Clause clause = clauses.get(clauseId);
                int[] lits = clause.lits;
                // Make lits[1] the watched literal that just became false.
                if (lits[0] == falseLit) { lits[0] = lits[1]; lits[1] = falseLit; }
                if (litValue(lits[0]) == 1) { kept.add(clauseId); continue; }
                boolean moved = false;
                for (int k = 2; k < lits.length; k++) {
                    if (litValue(lits[k]) != -1) {
                        int tmp = lits[1]; lits[1] = lits[k]; lits[k] = tmp;
                        watches.get(idx(lits[1])).add(clauseId);
                        moved = true;
                        break;
                    }
                }
                if (moved) continue;
                kept.add(clauseId);
                if (litValue(lits[0]) == -1) {
                    conflict = clauseId;
                    // Keep the watchers we have not looked at yet.
                    for (int j = i + 1; j < ws.size(); j++) kept.add(ws.get(j));
                    break;
                }
                if (!enqueue(lits[0], clauseId)) {
                    conflict = clauseId;
                    for (int j = i + 1; j < ws.size(); j++) kept.add(ws.get(j));
                    break;
                }
            }
            ws.clear();
            ws.addAll(kept);
            if (conflict >= 0) return conflict;
        }
        return -1;
    }

    private void bumpVar(int v) {
        activity[v] += varInc;
        if (activity[v] > 1e100) {
            for (int i = 1; i <= n; i++) activity[i] *= 1e-100;
            varInc *= 1e-100;
        }
    }

    /**
     * 1-UIP conflict analysis.
     *
     * @return learnt clause with the asserting literal at index 0 and the
     *         literal of the second-highest level at index 1 (when present)
     */
    private int[] analyse(int conflictId) {
        List<Integer> learnt = new ArrayList<>();
        learnt.add(0); // placeholder for the asserting literal
        int pathC = 0;
        int p = 0;
        int index = trail.size() - 1;
        int clauseId = conflictId;
        do {
            Clause clause = clauses.get(clauseId);
            if (clause.learnt) clause.activity += 1.0;
            for (int j = (p == 0 ? 0 : 1); j < clause.lits.length; j++) {
                int q = clause.lits[j];
                int v = Math.abs(q);
                if (!seen[v] && level[v] > 0) {
                    bumpVar(v);
                    seen[v] = true;
                    if (level[v] >= decisionLevel()) pathC++;
                    else learnt.add(q);
                }
            }
            while (!seen[Math.abs(trail.get(index--))]) { /* skip */ }
            p = trail.get(index + 1);
            seen[Math.abs(p)] = false;
            pathC--;
            clauseId = reason[Math.abs(p)];
        } while (pathC > 0);
        learnt.set(0, -p);
        // Clear the seen flags left on lower-level literals, or the next
        // conflict analysis would silently skip those variables.
        for (int i = 1; i < learnt.size(); i++) seen[Math.abs(learnt.get(i))] = false;
        varInc *= 1.0 / 0.95;
        return learnt.stream().mapToInt(Integer::intValue).toArray();
    }

    private int pickBranchingVariable() {
        int best = -1;
        double bestActivity = -1;
        for (int v = 1; v <= n; v++) {
            if (assigns[v] == 0 && activity[v] > bestActivity) {
                bestActivity = activity[v];
                best = v;
            }
        }
        return best;
    }

    /** Luby sequence: 1,1,2,1,1,2,4,... scaled by the restart base. */
    static long luby(long i) {
        long k;
        for (k = 1; (1L << k) - 1 < i; k++) { /* find segment */ }
        if (i == (1L << k) - 1) return 1L << (k - 1);
        return luby(i - (1L << (k - 1)) + 1);
    }

    /** Drops half the learnt clauses; locked (reason) clauses always stay. */
    private void reduceDb() {
        Set<Integer> locked = new HashSet<>();
        for (int lit : trail) {
            int r = reason[Math.abs(lit)];
            if (r >= 0) locked.add(r);
        }
        List<Integer> learntIds = new ArrayList<>();
        for (int i = 0; i < clauses.size(); i++)
            if (clauses.get(i).learnt && clauses.get(i).lits.length > 2 && !locked.contains(i))
                learntIds.add(i);
        learntIds.sort((a, b) -> {
            Clause ca = clauses.get(a), cb = clauses.get(b);
            int byLength = Integer.compare(cb.lits.length, ca.lits.length);
            return byLength != 0 ? byLength : Double.compare(ca.activity, cb.activity);
        });
        Set<Integer> remove = new HashSet<>(learntIds.subList(0, learntIds.size() / 2));
        if (remove.isEmpty()) return;
        // Clause ids are referenced from reason[] and the watch lists, so
        // rebuild both against the compacted clause list.
        int[] remap = new int[clauses.size()];
        List<Clause> keptClauses = new ArrayList<>();
        for (int i = 0; i < clauses.size(); i++) {
            if (remove.contains(i)) { remap[i] = -1; continue; }
            remap[i] = keptClauses.size();
            keptClauses.add(clauses.get(i));
        }
        clauses.clear();
        clauses.addAll(keptClauses);
        for (int v = 1; v <= n; v++)
            if (reason[v] >= 0) reason[v] = remap[reason[v]];
        for (List<Integer> ws : watches) ws.clear();
        for (int i = 0; i < clauses.size(); i++) {
            int[] lits = clauses.get(i).lits;
            if (lits.length >= 2) {
                watches.get(idx(lits[0])).add(i);
                watches.get(idx(lits[1])).add(i);
            }
        }
    }

    public Result solve() {
        long start = System.nanoTime();
        if (!ok) return finish(Status.UNSAT, null, start);
        if (propagate() >= 0) return finish(Status.UNSAT, null, start);

        long restartBase = 100;
        long conflictsAtRestart = 0;
        long restartIndex = 1;
        long nextReduce = 2000;

        while (true) {
            int conflict = propagate();
            if (conflict >= 0) {
                conflicts++;
                if (conflicts > maxConflicts) {
                    cancelUntil(0);
                    return finish(Status.UNKNOWN, null, start);
                }
                if (decisionLevel() == 0) return finish(Status.UNSAT, null, start);
                int[] learnt = analyse(conflict);
                int backjump = 0;
                int maxAt = -1;
                for (int i = 1; i < learnt.length; i++) {
                    int lv = level[Math.abs(learnt[i])];
                    if (lv > backjump) { backjump = lv; maxAt = i; }
                }
                if (maxAt > 1) {
                    int tmp = learnt[1]; learnt[1] = learnt[maxAt]; learnt[maxAt] = tmp;
                }
                cancelUntil(backjump);
                int learntId = addClause(learnt, true);
                learntTotal++;
                enqueue(learnt[0], learntId);
            } else {
                if (conflicts - conflictsAtRestart >= restartBase * luby(restartIndex)) {
                    cancelUntil(0);
                    conflictsAtRestart = conflicts;
                    restartIndex++;
                    restarts++;
                    continue;
                }
                if (conflicts >= nextReduce) {
                    reduceDb();
                    nextReduce = conflicts + 2000;
                }
                int v = pickBranchingVariable();
                if (v == -1) {
                    boolean[] model = new boolean[n + 1];
                    for (int i = 1; i <= n; i++) model[i] = assigns[i] > 0;
                    if (!formula.isSatisfiedBy(model))
                        throw new IllegalStateException("internal error: model does not satisfy the formula");
                    return finish(Status.SAT, model, start);
                }
                decisions++;
                trailLim.add(trail.size());
                enqueue(polarity[v] ? v : -v, -1);
            }
        }
    }

    private Result finish(Status status, boolean[] model, long startNanos) {
        long elapsed = (System.nanoTime() - startNanos) / 1_000_000;
        return new Result(status, model,
                new Stats(decisions, propagations, conflicts, restarts, learntTotal, elapsed));
    }
}
