package com.subhanmalik.satforge;

import java.util.ArrayList;
import java.util.List;

/**
 * Strict DIMACS CNF parser. Comment lines start with 'c', the header is
 * {@code p cnf <vars> <clauses>}, clause literals may span lines and several
 * clauses may share a line, each clause ends with 0, and a '%' line ends the
 * input. Errors carry the 1-based line number where the offending token
 * appeared, because "parse error somewhere in a 40 MB file" helps nobody.
 */
public final class DimacsParser {
    private DimacsParser() {}

    public static final class DimacsException extends RuntimeException {
        public DimacsException(String message) { super(message); }
    }

    private record Token(String text, int line) {}

    public static Formula parse(String input) {
        List<Token> tokens = new ArrayList<>();
        String[] lines = input.split("\n", -1);
        boolean headerSeen = false;
        int declaredVars = -1;
        int declaredClauses = -1;

        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            int lineNo = i + 1;
            if (line.isEmpty() || line.startsWith("c")) continue;
            if (line.startsWith("%")) break;
            if (line.startsWith("p")) {
                if (headerSeen) throw new DimacsException("line " + lineNo + ": duplicate header");
                String[] parts = line.split("\\s+");
                if (parts.length != 4 || !parts[0].equals("p") || !parts[1].equals("cnf"))
                    throw new DimacsException("line " + lineNo + ": expected 'p cnf <vars> <clauses>'");
                declaredVars = parseNonNegative(parts[2], lineNo, "variable count");
                declaredClauses = parseNonNegative(parts[3], lineNo, "clause count");
                headerSeen = true;
                continue;
            }
            if (!headerSeen)
                throw new DimacsException("line " + lineNo + ": clause data before 'p cnf' header");
            for (String part : line.split("\\s+")) tokens.add(new Token(part, lineNo));
        }
        if (!headerSeen) throw new DimacsException("missing 'p cnf <vars> <clauses>' header");

        List<int[]> clauses = new ArrayList<>();
        List<Integer> current = new ArrayList<>();
        int currentStartLine = -1;
        for (Token token : tokens) {
            int value;
            try {
                value = Integer.parseInt(token.text());
            } catch (NumberFormatException e) {
                throw new DimacsException("line " + token.line() + ": not an integer: '" + token.text() + "'");
            }
            if (value == 0) {
                clauses.add(current.stream().mapToInt(Integer::intValue).toArray());
                current.clear();
                currentStartLine = -1;
            } else {
                if (Math.abs(value) > declaredVars)
                    throw new DimacsException("line " + token.line() + ": literal " + value
                            + " exceeds declared " + declaredVars + " variables");
                if (current.isEmpty()) currentStartLine = token.line();
                current.add(value);
            }
        }
        if (!current.isEmpty())
            throw new DimacsException("line " + currentStartLine + ": clause is missing its terminating 0");
        if (clauses.size() != declaredClauses)
            throw new DimacsException("header declares " + declaredClauses
                    + " clauses but the file contains " + clauses.size());
        return new Formula(declaredVars, clauses);
    }

    private static int parseNonNegative(String text, int lineNo, String what) {
        int value;
        try {
            value = Integer.parseInt(text);
        } catch (NumberFormatException e) {
            throw new DimacsException("line " + lineNo + ": " + what + " is not an integer: '" + text + "'");
        }
        if (value < 0) throw new DimacsException("line " + lineNo + ": " + what + " must be >= 0");
        return value;
    }
}
