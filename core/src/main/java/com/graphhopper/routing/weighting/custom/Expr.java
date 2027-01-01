/*
 *  Licensed to GraphHopper GmbH under one or more contributor
 *  license agreements. See the NOTICE file distributed with this work for
 *  additional information regarding copyright ownership.
 *
 *  GraphHopper GmbH licenses this file to you under the Apache License,
 *  Version 2.0 (the "License"); you may not use this file except in
 *  compliance with the License. You may obtain a copy of the License at
 *
 *       http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */
package com.graphhopper.routing.weighting.custom;

import java.util.ArrayList;
import java.util.List;

/**
 * The syntax tree of a condition like "road_class == PRIMARY && max_speed > 50" or of a value like
 * "0.9 * car_average_speed" of a custom model. The parser accepts only what is listed here: numbers,
 * text in double quotes, true/false, names, the operators ! - * / % + - &lt; &lt;= &gt; &gt;= == != && ||,
 * parentheses and a method call on a name like Math.sqrt(x) or road_class.ordinal().
 * Nothing of the user input is ever compiled or executed as Java code.
 */
sealed interface Expr {
    /**
     * @param isInt true for a literal like 2 (and false for 2.0). Required to calculate like Java, e.g. 5 / 2 == 2
     */
    record Num(double value, boolean isInt) implements Expr {
    }

    record Str(String value) implements Expr {
    }

    record Bool(boolean value) implements Expr {
    }

    record Name(String name) implements Expr {
    }

    /**
     * @param op ! or -
     */
    record Unary(String op, Expr operand) implements Expr {
    }

    record Binary(String op, Expr lhs, Expr rhs) implements Expr {
    }

    /**
     * A call like Math.min(a, b): target=Math, method=min
     */
    record Call(String target, String method, List<Expr> args) implements Expr {
    }

    static Expr parse(String expression) {
        Parser parser = new Parser(expression);
        Expr expr = parser.parseBinary(0);
        if (parser.token != null)
            throw new IllegalArgumentException("unexpected '" + parser.token + "'");
        return expr;
    }

    final class Parser {
        // binary operators grouped by precedence, lowest first
        private static final List<List<String>> LEVELS = List.of(List.of("||"), List.of("&&"), List.of("==", "!="),
                List.of("<", "<=", ">", ">="), List.of("+", "-"), List.of("*", "/", "%"));
        private static final List<String> SYMBOLS = List.of("||", "&&", "==", "!=", "<=", ">=", "<", ">", "+", "-", "*", "/", "%", "!", "(", ")", ",", ".");

        private final String text;
        private int pos;
        // The current token: a symbol, a name, a number or text (starts with a double quote). It is null at the end.
        private String token;
        private int depth;

        private Parser(String text) {
            this.text = text;
            next();
        }

        private void next() {
            while (pos < text.length() && " \t\r\n".indexOf(text.charAt(pos)) >= 0) pos++;
            if (pos == text.length()) {
                token = null;
                return;
            }
            int start = pos;
            char c = text.charAt(pos);
            if (isNameStart(c)) {
                while (pos < text.length() && (isNameStart(text.charAt(pos)) || isDigit(text.charAt(pos)))) pos++;
            } else if (isDigit(c) || c == '.' && pos + 1 < text.length() && isDigit(text.charAt(pos + 1))) {
                while (pos < text.length() && isDigit(text.charAt(pos))) pos++;
                if (pos < text.length() && text.charAt(pos) == '.') pos++;
                while (pos < text.length() && isDigit(text.charAt(pos))) pos++;
                // no exponent and no suffix: a following letter is an unexpected name, e.g. in 1e5 or 10L
            } else if (c == '"') {
                StringBuilder sb = new StringBuilder("\"");
                for (pos++; ; pos++) {
                    if (pos >= text.length()) throw new IllegalArgumentException("text is not closed");
                    c = text.charAt(pos);
                    if (c == '"') break;
                    if (c == '\\' && ++pos < text.length() && "\"\\".indexOf(c = text.charAt(pos)) < 0)
                        throw new IllegalArgumentException("only \\\" and \\\\ are allowed after a backslash");
                    sb.append(c);
                }
                pos++;
                token = sb.toString();
                return;
            } else {
                for (String symbol : SYMBOLS) {
                    if (text.startsWith(symbol, pos)) {
                        pos += symbol.length();
                        token = symbol;
                        return;
                    }
                }
                throw new IllegalArgumentException(c == '&' || c == '|' || c == '^' || c == '=' || c == '?' || c == '~'
                        ? "operator " + c + " not allowed" : "invalid character '" + c + "'");
            }
            token = text.substring(start, pos);
        }

        private static boolean isNameStart(char c) {
            return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c == '_';
        }

        private static boolean isDigit(char c) {
            return c >= '0' && c <= '9';
        }

        private Expr parseBinary(int level) {
            if (level == LEVELS.size()) return parseUnary();
            Expr lhs = parseBinary(level + 1);
            while (token != null && LEVELS.get(level).contains(token)) {
                String op = token;
                next();
                lhs = new Binary(op, lhs, parseBinary(level + 1));
            }
            return lhs;
        }

        private Expr parseUnary() {
            // every nesting (parentheses, arguments, unary operators) passes here: avoid a stack overflow
            if (++depth > 100) throw new IllegalArgumentException("expression is nested too deeply");
            try {
                if ("!".equals(token) || "-".equals(token)) {
                    String op = token;
                    next();
                    return new Unary(op, parseUnary());
                }
                return parsePrimary();
            } finally {
                depth--;
            }
        }

        private Expr parsePrimary() {
            if (token == null) throw new IllegalArgumentException("unexpected end of expression");
            String t = token;
            next();
            char c = t.charAt(0);
            if (t.equals("(")) {
                Expr inner = parseBinary(0);
                expect(")");
                return inner;
            } else if (c == '"') {
                return new Str(t.substring(1));
            } else if (isDigit(c) || c == '.' && t.length() > 1) {
                boolean isInt = t.indexOf('.') < 0;
                if (isInt && (t.length() > 10 || Long.parseLong(t) > Integer.MAX_VALUE))
                    throw new IllegalArgumentException("number " + t + " is too large");
                return new Num(Double.parseDouble(t), isInt);
            } else if (!isNameStart(c)) {
                throw new IllegalArgumentException("unexpected '" + t + "'");
            } else if ("(".equals(token)) {
                throw new IllegalArgumentException(t + " is an illegal method");
            } else if (".".equals(token)) {
                next();
                String method = token;
                if (method == null || !isNameStart(method.charAt(0)))
                    throw new IllegalArgumentException("identifier " + t + "." + method + " invalid");
                next();
                if (!"(".equals(token))
                    throw new IllegalArgumentException("identifier " + t + "." + method + " invalid");
                next();
                List<Expr> args = new ArrayList<>();
                while (!")".equals(token)) {
                    if (!args.isEmpty()) expect(",");
                    args.add(parseBinary(0));
                }
                next();
                if (".".equals(token))
                    throw new IllegalArgumentException("a method call on the result of " + method + " is not allowed");
                return new Call(t, method, args);
            } else if (t.equals("true") || t.equals("false")) {
                return new Bool(t.equals("true"));
            }
            return new Name(t);
        }

        private void expect(String symbol) {
            if (!symbol.equals(token))
                throw new IllegalArgumentException("expected '" + symbol + "' but got " + (token == null ? "the end of the expression" : "'" + token + "'"));
            next();
        }
    }
}
