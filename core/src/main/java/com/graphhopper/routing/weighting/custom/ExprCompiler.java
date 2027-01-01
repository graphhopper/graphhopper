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

import com.graphhopper.routing.ev.Country;

import java.util.function.Function;

/**
 * Turns an {@link Expr} into a function object ("closure") that is built from a fixed set of small
 * functions. It checks the types like a Java compiler does and calculates like Java, e.g. 5 / 2 == 2.
 *
 *
 * @param <C> the context a function is evaluated for: an edge (speed and priority) or a turn (turn_penalty)
 */
final class ExprCompiler<C> {

    interface BoolFn<C> {
        boolean eval(C ctx, boolean reverse);
    }

    interface NumFn<C> {
        double eval(C ctx, boolean reverse);
    }

    interface StrFn<C> {
        String eval(C ctx, boolean reverse);
    }

    enum Type {BOOL, INT, DOUBLE, ENUM, STRING, EDGE}

    /**
     * A function with its type. ENUM uses 'num' and returns the ordinal. EDGE is the variable 'edge' and
     * 'num' returns its distance. 'constant' is true if the result does not depend on the context.
     */
    record Value<C>(Type type, BoolFn<C> bool, NumFn<C> num, StrFn<C> str, Class<?> enumType, boolean constant) {
        static <C> Value<C> bool(BoolFn<C> fn) {
            return new Value<>(Type.BOOL, fn, null, null, null, false);
        }

        static <C> Value<C> num(NumFn<C> fn, boolean isInt) {
            return new Value<>(isInt ? Type.INT : Type.DOUBLE, null, fn, null, null, false);
        }

        static <C> Value<C> enumeration(NumFn<C> ordinalFn, Class<?> enumType) {
            return new Value<>(Type.ENUM, null, ordinalFn, null, enumType, false);
        }

        static <C> Value<C> str(StrFn<C> fn) {
            return new Value<>(Type.STRING, null, null, fn, null, false);
        }

        static <C> Value<C> edge(NumFn<C> distanceFn) {
            return new Value<>(Type.EDGE, null, distanceFn, null, null, false);
        }

        static <C> Value<C> constant(boolean value) {
            return new Value<>(Type.BOOL, (c, r) -> value, null, null, null, true);
        }

        static <C> Value<C> constant(double d, boolean isInt) {
            return new Value<>(isInt ? Type.INT : Type.DOUBLE, null, (c, r) -> d, null, null, true);
        }

        boolean isNumber() {
            return type == Type.INT || type == Type.DOUBLE;
        }

        /**
         * @return this function or, if it is constant, a function returning the result calculated now
         */
        Value<C> fold() {
            if (!constant) return this;
            if (type == Type.BOOL) return constant(bool.eval(null, false));
            if (isNumber()) return constant(num.eval(null, false), type == Type.INT);
            return this;
        }

        private Value<C> constantIf(boolean constant) {
            return new Value<C>(type, bool, num, str, enumType, constant).fold();
        }
    }

    // returns null for an unknown variable
    private final Function<String, Value<C>> variables;

    ExprCompiler(Function<String, Value<C>> variables) {
        this.variables = variables;
    }

    BoolFn<C> compileCondition(Expr expr) {
        Value<C> v = compile(expr);
        if (v.type != Type.BOOL) throw new IllegalArgumentException("condition must be true or false but is a " + name(v));
        return v.bool;
    }

    Value<C> compile(Expr expr) {
        return switch (expr) {
            case Expr.Num n -> Value.constant(n.value(), n.isInt());
            case Expr.Bool b -> Value.constant(b.value());
            case Expr.Str s -> new Value<>(Type.STRING, null, null, (c, r) -> s.value(), null, true);
            case Expr.Name n -> {
                Value<C> v = variables.apply(n.name());
                if (v == null) throw new IllegalArgumentException("'" + n.name() + "' not available");
                yield v;
            }
            case Expr.Unary u -> compileUnary(u.op(), compile(u.operand()));
            case Expr.Binary b -> compileBinary(b);
            case Expr.Call call -> compileCall(call);
        };
    }

    private Value<C> compileUnary(String op, Value<C> v) {
        if (op.equals("!") && v.type == Type.BOOL) {
            BoolFn<C> fn = v.bool;
            return Value.<C>bool((c, r) -> !fn.eval(c, r)).constantIf(v.constant);
        } else if (op.equals("-") && v.isNumber()) {
            NumFn<C> fn = v.num;
            return (v.type == Type.INT
                    ? Value.<C>num((c, r) -> -(int) fn.eval(c, r), true)
                    : Value.<C>num((c, r) -> -fn.eval(c, r), false)).constantIf(v.constant);
        }
        throw new IllegalArgumentException("operator " + op + " cannot be used for a " + name(v));
    }

    private Value<C> compileBinary(Expr.Binary bin) {
        Value<C> lhs = compile(bin.lhs());
        boolean equality = bin.op().equals("==") || bin.op().equals("!=");
        if (lhs.type == Type.ENUM && equality && bin.rhs() instanceof Expr.Name n && variables.apply(n.name()) == null) {
            // e.g. road_class == PRIMARY
            NumFn<C> fn = lhs.num;
            int ordinal = ordinal(lhs.enumType, n.name());
            return Value.bool(bin.op().equals("==") ? (c, r) -> fn.eval(c, r) == ordinal : (c, r) -> fn.eval(c, r) != ordinal);
        }
        Value<C> rhs = compile(bin.rhs());
        boolean constant = lhs.constant && rhs.constant;
        String error = "operator " + bin.op() + " cannot be used for a " + name(lhs) + " and a " + name(rhs);
        if (lhs.type == Type.BOOL && rhs.type == Type.BOOL) {
            BoolFn<C> l = lhs.bool, r = rhs.bool;
            BoolFn<C> fn = switch (bin.op()) {
                case "&&" -> (c, rev) -> l.eval(c, rev) && r.eval(c, rev);
                case "||" -> (c, rev) -> l.eval(c, rev) || r.eval(c, rev);
                case "==" -> (c, rev) -> l.eval(c, rev) == r.eval(c, rev);
                case "!=" -> (c, rev) -> l.eval(c, rev) != r.eval(c, rev);
                default -> throw new IllegalArgumentException(error);
            };
            return Value.bool(fn).constantIf(constant);
        }
        NumFn<C> l = lhs.num, r = rhs.num;
        if (lhs.type == Type.ENUM && rhs.type == Type.ENUM && lhs.enumType == rhs.enumType && equality)
            return Value.bool(bin.op().equals("==") ? (c, rev) -> l.eval(c, rev) == r.eval(c, rev) : (c, rev) -> l.eval(c, rev) != r.eval(c, rev));
        if (!lhs.isNumber() || !rhs.isNumber())
            throw new IllegalArgumentException(error);

        boolean isInt = lhs.type == Type.INT && rhs.type == Type.INT;
        // a constant on the right-hand side is the common case and avoids a call, e.g. max_speed > 50
        double k = rhs.constant ? r.eval(null, false) : Double.NaN;
        BoolFn<C> comparison = switch (bin.op()) {
            case "==" -> rhs.constant ? (c, rev) -> l.eval(c, rev) == k : (c, rev) -> l.eval(c, rev) == r.eval(c, rev);
            case "!=" -> rhs.constant ? (c, rev) -> l.eval(c, rev) != k : (c, rev) -> l.eval(c, rev) != r.eval(c, rev);
            case "<" -> rhs.constant ? (c, rev) -> l.eval(c, rev) < k : (c, rev) -> l.eval(c, rev) < r.eval(c, rev);
            case "<=" -> rhs.constant ? (c, rev) -> l.eval(c, rev) <= k : (c, rev) -> l.eval(c, rev) <= r.eval(c, rev);
            case ">" -> rhs.constant ? (c, rev) -> l.eval(c, rev) > k : (c, rev) -> l.eval(c, rev) > r.eval(c, rev);
            case ">=" -> rhs.constant ? (c, rev) -> l.eval(c, rev) >= k : (c, rev) -> l.eval(c, rev) >= r.eval(c, rev);
            default -> null;
        };
        if (comparison != null) return Value.bool(comparison).constantIf(constant);

        NumFn<C> fn = switch (bin.op()) {
            // the cast to int makes the result the same as in Java for two int values, e.g. 5 / 2 == 2
            case "+" -> isInt ? (c, rev) -> (int) l.eval(c, rev) + (int) r.eval(c, rev) : (c, rev) -> l.eval(c, rev) + r.eval(c, rev);
            case "-" -> isInt ? (c, rev) -> (int) l.eval(c, rev) - (int) r.eval(c, rev) : (c, rev) -> l.eval(c, rev) - r.eval(c, rev);
            case "*" -> isInt ? (c, rev) -> (int) l.eval(c, rev) * (int) r.eval(c, rev) : (c, rev) -> l.eval(c, rev) * r.eval(c, rev);
            case "/" -> isInt ? (c, rev) -> (int) l.eval(c, rev) / (int) r.eval(c, rev) : (c, rev) -> l.eval(c, rev) / r.eval(c, rev);
            case "%" -> isInt ? (c, rev) -> (int) l.eval(c, rev) % (int) r.eval(c, rev) : (c, rev) -> l.eval(c, rev) % r.eval(c, rev);
            default -> throw new IllegalArgumentException(error);
        };
        return Value.num(fn, isInt).constantIf(constant);
    }

    private Value<C> compileCall(Expr.Call call) {
        String illegal = call.method() + " is an illegal method";
        int argCount = call.args().size();
        if (call.target().equals("Math")) {
            if (argCount == 0 || argCount > 2) throw new IllegalArgumentException(illegal);
            Value<C> arg = compile(call.args().get(0)), arg2 = argCount == 2 ? compile(call.args().get(1)) : arg;
            if (!arg.isNumber() || !arg2.isNumber())
                throw new IllegalArgumentException("Math." + call.method() + " cannot be used for a " + name(arg.isNumber() ? arg2 : arg));
            boolean isInt = arg.type == Type.INT && arg2.type == Type.INT;
            NumFn<C> x = arg.num, y = arg2.num;
            Value<C> result = switch (call.method() + argCount) {
                case "sqrt1" -> Value.num((c, r) -> Math.sqrt(x.eval(c, r)), false);
                case "abs1" -> isInt ? Value.num((c, r) -> Math.abs((int) x.eval(c, r)), true) : Value.num((c, r) -> Math.abs(x.eval(c, r)), false);
                case "min2" -> Value.num((c, r) -> Math.min(x.eval(c, r), y.eval(c, r)), isInt);
                case "max2" -> Value.num((c, r) -> Math.max(x.eval(c, r), y.eval(c, r)), isInt);
                default -> throw new IllegalArgumentException(illegal);
            };
            return result.constantIf(arg.constant && arg2.constant);
        }

        Value<C> target = variables.apply(call.target());
        if (target == null) throw new IllegalArgumentException("'" + call.target() + "' not available");
        if (target.type == Type.EDGE && call.method().equals("getDistance") && argCount == 0) {
            return Value.num(target.num, false);
        } else if (target.type == Type.ENUM && call.method().equals("ordinal") && argCount == 0) {
            return Value.num(target.num, true);
        } else if (target.type == Type.ENUM && target.enumType == Country.class && call.method().equals("isRightHandTraffic") && argCount == 0) {
            Country[] countries = Country.values();
            boolean[] rightHand = new boolean[countries.length];
            for (Country country : countries) rightHand[country.ordinal()] = country.isRightHandTraffic();
            NumFn<C> fn = target.num;
            return Value.bool((c, r) -> rightHand[(int) fn.eval(c, r)]);
        } else if (target.type == Type.STRING && argCount == 1 && (call.method().equals("equals") || call.method().equals("contains"))) {
            Value<C> arg = compile(call.args().get(0));
            if (arg.type != Type.STRING)
                throw new IllegalArgumentException(call.method() + " cannot be used for a " + name(arg));
            StrFn<C> x = target.str, y = arg.str;
            return Value.bool(call.method().equals("equals") ? (c, r) -> x.eval(c, r).equals(y.eval(c, r)) : (c, r) -> x.eval(c, r).contains(y.eval(c, r)));
        }
        throw new IllegalArgumentException(illegal);
    }

    private static int ordinal(Class<?> enumType, String name) {
        for (Object constant : enumType.getEnumConstants())
            if (((Enum<?>) constant).name().equals(name)) return ((Enum<?>) constant).ordinal();
        throw new IllegalArgumentException("'" + name + "' not available");
    }

    private static String name(Value<?> v) {
        return switch (v.type) {
            case BOOL -> "boolean";
            case INT, DOUBLE -> "number";
            case ENUM -> v.enumType.getSimpleName();
            case STRING -> "text";
            case EDGE -> "edge";
        };
    }
}
