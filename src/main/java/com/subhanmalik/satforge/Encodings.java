package com.subhanmalik.satforge;

import java.util.ArrayList;
import java.util.List;

/**
 * Classic problems encoded as CNF, so the solver can be exercised on
 * instances with known answers: pigeonhole (UNSAT when pigeons outnumber
 * holes, and famously hard for resolution-based solvers), graph colouring,
 * and n-queens.
 */
public final class Encodings {
    private Encodings() {}

    /** Variable for "pigeon p sits in hole h" (both 0-based). */
    public static int pigeonVar(int pigeon, int hole, int holes) {
        return pigeon * holes + hole + 1;
    }

    public static Formula pigeonhole(int pigeons, int holes) {
        if (pigeons < 1 || holes < 1) throw new IllegalArgumentException("pigeons and holes must be >= 1");
        List<int[]> clauses = new ArrayList<>();
        for (int p = 0; p < pigeons; p++) {           // every pigeon gets a hole
            int[] clause = new int[holes];
            for (int h = 0; h < holes; h++) clause[h] = pigeonVar(p, h, holes);
            clauses.add(clause);
        }
        for (int h = 0; h < holes; h++)               // no hole holds two pigeons
            for (int a = 0; a < pigeons; a++)
                for (int b = a + 1; b < pigeons; b++)
                    clauses.add(new int[]{-pigeonVar(a, h, holes), -pigeonVar(b, h, holes)});
        return new Formula(pigeons * holes, clauses);
    }

    /** Variable for "vertex v has colour c" (both 0-based). */
    public static int colourVar(int vertex, int colour, int colours) {
        return vertex * colours + colour + 1;
    }

    /** @param edges pairs of 0-based vertex numbers */
    public static Formula graphColouring(int vertices, int colours, List<int[]> edges) {
        if (vertices < 1 || colours < 1) throw new IllegalArgumentException("vertices and colours must be >= 1");
        List<int[]> clauses = new ArrayList<>();
        for (int v = 0; v < vertices; v++) {
            int[] atLeastOne = new int[colours];
            for (int c = 0; c < colours; c++) atLeastOne[c] = colourVar(v, c, colours);
            clauses.add(atLeastOne);
            for (int a = 0; a < colours; a++)         // at most one colour
                for (int b = a + 1; b < colours; b++)
                    clauses.add(new int[]{-colourVar(v, a, colours), -colourVar(v, b, colours)});
        }
        for (int[] edge : edges) {
            int u = edge[0], w = edge[1];
            if (u < 0 || u >= vertices || w < 0 || w >= vertices || u == w)
                throw new IllegalArgumentException("bad edge " + u + "-" + w);
            for (int c = 0; c < colours; c++)
                clauses.add(new int[]{-colourVar(u, c, colours), -colourVar(w, c, colours)});
        }
        return new Formula(vertices * colours, clauses);
    }

    /** Variable for "a queen sits on row r, column c" (both 0-based). */
    public static int queenVar(int row, int col, int n) {
        return row * n + col + 1;
    }

    public static Formula nQueens(int n) {
        if (n < 1) throw new IllegalArgumentException("n must be >= 1");
        List<int[]> clauses = new ArrayList<>();
        for (int r = 0; r < n; r++) {                 // one queen per row
            int[] clause = new int[n];
            for (int c = 0; c < n; c++) clause[c] = queenVar(r, c, n);
            clauses.add(clause);
            for (int a = 0; a < n; a++)
                for (int b = a + 1; b < n; b++)
                    clauses.add(new int[]{-queenVar(r, a, n), -queenVar(r, b, n)});
        }
        for (int c = 0; c < n; c++)                   // no two share a column
            for (int a = 0; a < n; a++)
                for (int b = a + 1; b < n; b++)
                    clauses.add(new int[]{-queenVar(a, c, n), -queenVar(b, c, n)});
        for (int r = 0; r < n; r++)                   // no two share a diagonal
            for (int c = 0; c < n; c++)
                for (int d = 1; r + d < n; d++) {
                    if (c + d < n)
                        clauses.add(new int[]{-queenVar(r, c, n), -queenVar(r + d, c + d, n)});
                    if (c - d >= 0)
                        clauses.add(new int[]{-queenVar(r, c, n), -queenVar(r + d, c - d, n)});
                }
        return new Formula(n * n, clauses);
    }
}
