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

import com.graphhopper.json.Statement;
import com.graphhopper.routing.ev.*;
import com.graphhopper.util.CustomModel;
import com.graphhopper.util.EdgeIteratorState;
import com.graphhopper.util.JsonFeature;
import com.graphhopper.util.Parameters;
import com.graphhopper.util.shapes.Polygon;
import org.locationtech.jts.geom.Polygonal;
import org.locationtech.jts.geom.prep.PreparedPolygon;

import java.lang.classfile.ClassFile;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.Label;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.DynamicConstantDesc;
import java.lang.constant.MethodTypeDesc;
import java.lang.invoke.MethodHandles;
import java.util.*;

import static com.graphhopper.routing.weighting.custom.CustomModelParser.*;
import static java.lang.constant.ConstantDescs.*;

/**
 * Creates a class with the methods getSpeed and getPriority for a CustomModel, like the Janino backend does it,
 * but without Java source code and without a compiler: the bytecode is written directly from the parsed statements
 * (see {@link Expr}) with the Class-File API of the JDK. Only the instructions that are listed in this class can
 * end up in the created class, so it is not possible to inject code via a statement.
 * <p>
 * The statements are checked by the {@link ClosureBackend} first, which also provides the turn penalty.
 */
final class ClassFileBackend {

    private enum Type {BOOL, INT, DOUBLE, ENUM}

    /**
     * A variable of a statement: an encoded value that is read into a local variable at the start of the method
     * (slot >= 0), a parameter (constant != null), an area or the edge.
     */
    private record Variable(Type type, int slot, Class<?> enumType, Object constant, Polygon area, boolean edge) {
    }

    private static final ClassDesc CD_HELPER = desc(CustomWeightingHelper.class), CD_EDGE = desc(EdgeIteratorState.class),
            CD_MATH = desc(Math.class), CD_POLYGON = desc(Polygon.class);
    private static final MethodTypeDesc MTD_EDGE_TO_DOUBLE = MethodTypeDesc.of(CD_double, CD_EDGE, CD_boolean);
    // the local variables of getSpeed and getPriority: this, edge, reverse, value (a double needs two slots)
    private static final int EDGE = 1, REVERSE = 2, VALUE = 3, FIRST_FREE = 5;

    // The created classes have no state and can be used again for the same model. They do not reference the lookup,
    // so the entry of a lookup that is no longer used is removed.
    private static final Map<EncodedValueLookup, Map<String, Class<?>>> CACHE = Collections.synchronizedMap(new WeakHashMap<>());

    private ClassFileBackend() {
    }

    static CustomWeighting.Config createWeightingConfig(CustomModel customModel, EncodedValueLookup lookup) {
        // checks all statements and throws an exception if one of them is invalid
        CustomWeighting.Config checked = ClosureBackend.createWeightingConfig(customModel, lookup);
        Map<String, JsonFeature> areas = CustomModel.getAreasAsMap(customModel.getAreas());
        try {
            // use accessOrder==true to remove the oldest accessed entry, not the oldest inserted
            Map<String, Class<?>> cache = CACHE.computeIfAbsent(lookup, l -> Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Class<?>> eldest) {
                    return size() > 1000;
                }
            }));
            // the class key does not contain the values of the parameters
            String key = customModel.createClassKey() + "|parameters=" + customModel.getParameters();
            Class<?> clazz = cache.get(key);
            if (clazz == null) cache.put(key, clazz = createClass(customModel, lookup, areas));
            CustomWeightingHelper helper = (CustomWeightingHelper) clazz.getDeclaredConstructor().newInstance();
            helper.init(customModel, lookup, areas);
            return new CustomWeighting.Config(helper::getSpeed, helper::calcMaxSpeed, helper::getPriority, helper::calcMaxPriority,
                    checked.getTurnPenaltyMapping(),
                    customModel.getDistanceInfluence() == null ? 0 : customModel.getDistanceInfluence(),
                    customModel.getHeadingPenalty() == null ? Parameters.Routing.DEFAULT_HEADING_PENALTY : customModel.getHeadingPenalty());
        } catch (ReflectiveOperationException ex) {
            throw new IllegalArgumentException("Cannot create class for custom model: " + ex.getMessage(), ex);
        }
    }

    private static Class<?> createClass(CustomModel customModel, EncodedValueLookup lookup, Map<String, JsonFeature> areas) throws IllegalAccessException {
        // the objects that the created class uses, like the encoded values. They are passed to the class as "class data".
        List<Object> constants = new ArrayList<>();
        byte[] bytes = ClassFile.of().build(ClassDesc.of(ClassFileBackend.class.getPackageName(), "CustomWeightingHelperSubclass"), clb -> {
            clb.withSuperclass(CD_HELPER);
            clb.withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL | ClassFile.ACC_SUPER);
            clb.withMethodBody(INIT_NAME, MTD_void, ClassFile.ACC_PUBLIC, cb -> cb.aload(0).invokespecial(CD_HELPER, INIT_NAME, MTD_void).return_());
            clb.withMethodBody("getSpeed", MTD_EDGE_TO_DOUBLE, ClassFile.ACC_PUBLIC,
                    cb -> new Method(cb, constants, customModel, lookup, areas).write(customModel.getSpeed(), CustomWeightingHelper.GLOBAL_MAX_SPEED));
            clb.withMethodBody("getPriority", MTD_EDGE_TO_DOUBLE, ClassFile.ACC_PUBLIC,
                    cb -> new Method(cb, constants, customModel, lookup, areas).write(customModel.getPriority(), CustomWeightingHelper.GLOBAL_PRIORITY));
        });
        // a hidden class cannot be found or used by other code via its name and is unloaded when it is no longer used
        return MethodHandles.lookup().defineHiddenClassWithClassData(bytes, constants, true).lookupClass();
    }

    private static ClassDesc desc(Class<?> clazz) {
        return clazz.describeConstable().orElseThrow();
    }

    /**
     * Writes the bytecode of one method (getSpeed or getPriority).
     */
    private static final class Method {
        private final CodeBuilder cb;
        private final List<Object> constants;
        private final Map<String, CustomModel.Parameter> parameters;
        private final EncodedValueLookup lookup;
        private final Map<String, JsonFeature> areas;
        private final Map<String, Variable> variables = new LinkedHashMap<>();
        private int nextSlot = FIRST_FREE;

        Method(CodeBuilder cb, List<Object> constants, CustomModel customModel, EncodedValueLookup lookup, Map<String, JsonFeature> areas) {
            this.cb = cb;
            this.constants = constants;
            this.parameters = customModel.getParameters();
            this.lookup = lookup;
            this.areas = areas;
        }

        void write(List<Statement> statements, double initialValue) {
            declareVariables(statements);
            cb.loadConstant(initialValue).dstore(VALUE);
            writeStatements(statements);
            cb.dload(VALUE).dreturn();
        }

        /**
         * Reads all encoded values that the statements use into local variables, like: int road_class = reverse ?
         * edge.getReverse(road_class_enc) : edge.get(road_class_enc)
         */
        private void declareVariables(List<Statement> statements) {
            Set<String> names = new LinkedHashSet<>();
            collectNames(statements, names);
            for (String name : names) {
                if (isParameter(name, parameters)) {
                    Object value = parameters.get(name.substring(PARAM_PREFIX.length())).value();
                    variables.put(name, new Variable(value instanceof Boolean ? Type.BOOL : Type.DOUBLE, -1, null,
                            value instanceof Boolean ? value : (Object) ((Number) value).doubleValue(), null, false));
                } else if (name.equals(CustomModelParser.EDGE)) {
                    variables.put(name, new Variable(null, -1, null, null, null, true));
                } else if (!lookup.hasEncodedValue(name) && name.startsWith(IN_AREA_PREFIX)) {
                    JsonFeature feature = areas.get(name.substring(IN_AREA_PREFIX.length()));
                    variables.put(name, new Variable(Type.BOOL, -1, null, null, new Polygon(new PreparedPolygon((Polygonal) feature.getGeometry())), false));
                } else {
                    // true for a variable like backward_car_access
                    boolean backward = !lookup.hasEncodedValue(name);
                    EncodedValue enc = lookup.getEncodedValue(backward ? name.substring(BACKWARD_PREFIX.length()) : name, EncodedValue.class);
                    // the order is important as e.g. the boolean and the decimal implementation are also an IntEncodedValue
                    Class<?> accessType = enc instanceof EnumEncodedValue || enc instanceof StringEncodedValue ? IntEncodedValue.class
                            : enc instanceof DecimalEncodedValue ? DecimalEncodedValue.class
                            : enc instanceof BooleanEncodedValue ? BooleanEncodedValue.class : IntEncodedValue.class;
                    Type type = enc instanceof EnumEncodedValue ? Type.ENUM : accessType == DecimalEncodedValue.class ? Type.DOUBLE
                            : accessType == BooleanEncodedValue.class ? Type.BOOL : Type.INT;
                    Variable variable = new Variable(type, nextSlot, enc instanceof EnumEncodedValue<?> e ? e.getEnumType() : null, null, null, false);
                    nextSlot += type == Type.DOUBLE ? 2 : 1;
                    variables.put(name, variable);

                    MethodTypeDesc getter = MethodTypeDesc.of(type == Type.DOUBLE ? CD_double : type == Type.BOOL ? CD_boolean : CD_int, desc(accessType));
                    Label useReverse = cb.newLabel(), end = cb.newLabel();
                    cb.iload(REVERSE);
                    if (backward) cb.ifeq(useReverse);
                    else cb.ifne(useReverse);
                    cb.aload(EDGE);
                    loadConstant(enc, accessType);
                    cb.invokeinterface(CD_EDGE, "get", getter).goto_(end).labelBinding(useReverse).aload(EDGE);
                    loadConstant(enc, accessType);
                    cb.invokeinterface(CD_EDGE, "getReverse", getter).labelBinding(end);
                    if (type == Type.DOUBLE) cb.dstore(variable.slot);
                    else cb.istore(variable.slot);
                }
            }
        }

        private void collectNames(List<Statement> statements, Set<String> names) {
            for (Statement st : statements) {
                if (st.keyword() != Statement.Keyword.ELSE)
                    ClosureBackend.findConditionVariables(Expr.parse(st.condition()), name -> true, names);
                if (st.isBlock()) collectNames(st.doBlock(), names);
                else ClosureBackend.findValueVariables(Expr.parse(st.value()), name -> true, names);
            }
        }

        /**
         * Pushes an object of the class data, e.g. an encoded value. The JIT handles it like a constant.
         */
        private void loadConstant(Object constant, Class<?> type) {
            if (!constants.contains(constant)) constants.add(constant);
            cb.loadConstant(DynamicConstantDesc.ofNamed(ConstantDescs.BSM_CLASS_DATA_AT, ConstantDescs.DEFAULT_NAME, desc(type), constants.indexOf(constant)));
        }

        private void writeStatements(List<Statement> statements) {
            for (List<Statement> group : splitIntoGroup(statements)) {
                // if (condition) { ... } else if (condition) { ... } else { ... }
                Label end = cb.newLabel();
                for (Statement st : group) {
                    Label next = cb.newLabel();
                    if (st.keyword() != Statement.Keyword.ELSE) {
                        write(Expr.parse(st.condition()));
                        cb.ifeq(next);
                    }
                    if (st.isBlock()) {
                        writeStatements(st.doBlock());
                    } else {
                        cb.dload(VALUE);
                        writeAs(Expr.parse(st.value()), Type.DOUBLE);
                        switch (st.operation()) {
                            case MULTIPLY -> cb.dmul();
                            case LIMIT -> cb.invokestatic(CD_MATH, "min", MethodTypeDesc.of(CD_double, CD_double, CD_double));
                            case ADD -> cb.dadd();
                            default -> throw new IllegalArgumentException("Unsupported operation " + st.operation());
                        }
                        cb.dstore(VALUE);
                    }
                    cb.goto_(end).labelBinding(next);
                }
                cb.labelBinding(end);
            }
        }

        /**
         * @return the type of the expression, which was already checked by the ClosureBackend
         */
        private Type typeOf(Expr expr) {
            return switch (expr) {
                case Expr.Num n -> n.isInt() ? Type.INT : Type.DOUBLE;
                case Expr.Bool b -> Type.BOOL;
                case Expr.Name n -> n.name().equals("Infinity") ? Type.DOUBLE : variables.get(n.name()).type;
                case Expr.Unary u -> typeOf(u.operand());
                case Expr.Binary b -> switch (b.op()) {
                    case "+", "-", "*", "/", "%" -> typeOf(b.lhs()) == Type.INT && typeOf(b.rhs()) == Type.INT ? Type.INT : Type.DOUBLE;
                    default -> Type.BOOL;
                };
                case Expr.Call call -> switch (call.method()) {
                    case "sqrt", "getDistance" -> Type.DOUBLE;
                    case "abs" -> typeOf(call.args().get(0));
                    case "min", "max" -> typeOf(call.args().get(0)) == Type.INT && typeOf(call.args().get(1)) == Type.INT ? Type.INT : Type.DOUBLE;
                    case "ordinal" -> Type.INT;
                    default -> Type.BOOL; // isRightHandTraffic
                };
                default -> throw new IllegalArgumentException("Unsupported expression " + expr);
            };
        }

        /**
         * Pushes the result of the expression as the specified type (an int is converted to a double if required).
         */
        private void writeAs(Expr expr, Type type) {
            write(expr);
            if (type == Type.DOUBLE && typeOf(expr) != Type.DOUBLE) cb.i2d();
        }

        /**
         * Pushes the result of the expression: a double, or an int for all other types (boolean: 0 or 1, enum: ordinal).
         */
        private void write(Expr expr) {
            switch (expr) {
                case Expr.Num n -> {
                    if (n.isInt()) cb.loadConstant((int) n.value());
                    else cb.loadConstant(n.value());
                }
                case Expr.Bool b -> cb.loadConstant(b.value() ? 1 : 0);
                case Expr.Name n -> {
                    Variable variable = variables.get(n.name());
                    if (n.name().equals("Infinity")) cb.loadConstant(Double.POSITIVE_INFINITY);
                    else if (variable.constant instanceof Boolean b) cb.loadConstant(b ? 1 : 0);
                    else if (variable.constant instanceof Double d) cb.loadConstant(d);
                    else if (variable.area != null) {
                        loadConstant(variable.area, Polygon.class);
                        cb.aload(EDGE).invokestatic(CD_HELPER, "in", MethodTypeDesc.of(CD_boolean, CD_POLYGON, CD_EDGE));
                    } else if (variable.type == Type.DOUBLE) cb.dload(variable.slot);
                    else cb.iload(variable.slot);
                }
                case Expr.Unary u -> {
                    write(u.operand());
                    if (u.op().equals("!")) cb.iconst_1().ixor();
                    else if (typeOf(u.operand()) == Type.DOUBLE) cb.dneg();
                    else cb.ineg();
                }
                case Expr.Binary b -> writeBinary(b);
                case Expr.Call call -> writeCall(call);
                default -> throw new IllegalArgumentException("Unsupported expression " + expr);
            }
        }

        private void writeBinary(Expr.Binary b) {
            Label isFalse = cb.newLabel(), end = cb.newLabel();
            Type lhs = typeOf(b.lhs());
            switch (b.op()) {
                case "&&" -> {
                    write(b.lhs());
                    cb.ifeq(isFalse);
                    write(b.rhs());
                    cb.goto_(end).labelBinding(isFalse).iconst_0().labelBinding(end);
                }
                case "||" -> {
                    write(b.lhs());
                    cb.ifeq(isFalse).iconst_1().goto_(end).labelBinding(isFalse);
                    write(b.rhs());
                    cb.labelBinding(end);
                }
                case "+", "-", "*", "/", "%" -> {
                    Type type = typeOf(b);
                    writeAs(b.lhs(), type);
                    writeAs(b.rhs(), type);
                    switch (b.op()) {
                        case "+" -> { if (type == Type.INT) cb.iadd(); else cb.dadd(); }
                        case "-" -> { if (type == Type.INT) cb.isub(); else cb.dsub(); }
                        case "*" -> { if (type == Type.INT) cb.imul(); else cb.dmul(); }
                        case "/" -> { if (type == Type.INT) cb.idiv(); else cb.ddiv(); }
                        default -> { if (type == Type.INT) cb.irem(); else cb.drem(); }
                    }
                }
                default -> {
                    // a comparison. An enum value like PRIMARY is no variable and is compared via its ordinal.
                    boolean enumConstant = lhs == Type.ENUM && b.rhs() instanceof Expr.Name n && !variables.containsKey(n.name());
                    boolean asDouble = !enumConstant && (lhs == Type.DOUBLE || typeOf(b.rhs()) == Type.DOUBLE);
                    writeAs(b.lhs(), asDouble ? Type.DOUBLE : lhs);
                    if (enumConstant) cb.loadConstant(ordinal(((Variable) variables.get(((Expr.Name) b.lhs()).name())).enumType, ((Expr.Name) b.rhs()).name()));
                    else writeAs(b.rhs(), asDouble ? Type.DOUBLE : Type.INT);
                    // jump to isFalse if the comparison is not true, like javac does it (important for NaN)
                    if (asDouble) {
                        if (b.op().startsWith("<")) cb.dcmpg();
                        else cb.dcmpl();
                        switch (b.op()) {
                            case "==" -> cb.ifne(isFalse);
                            case "!=" -> cb.ifeq(isFalse);
                            case "<" -> cb.ifge(isFalse);
                            case "<=" -> cb.ifgt(isFalse);
                            case ">" -> cb.ifle(isFalse);
                            default -> cb.iflt(isFalse);
                        }
                    } else {
                        switch (b.op()) {
                            case "==" -> cb.if_icmpne(isFalse);
                            case "!=" -> cb.if_icmpeq(isFalse);
                            case "<" -> cb.if_icmpge(isFalse);
                            case "<=" -> cb.if_icmpgt(isFalse);
                            case ">" -> cb.if_icmple(isFalse);
                            default -> cb.if_icmplt(isFalse);
                        }
                    }
                    cb.iconst_1().goto_(end).labelBinding(isFalse).iconst_0().labelBinding(end);
                }
            }
        }

        private void writeCall(Expr.Call call) {
            Variable target = variables.get(call.target());
            if (call.method().equals("getDistance")) {
                cb.aload(EDGE).invokeinterface(CD_EDGE, "getDistance", MethodTypeDesc.of(CD_double));
            } else if (call.method().equals("ordinal")) {
                cb.iload(target.slot);
            } else if (call.method().equals("isRightHandTraffic")) {
                boolean[] rightHand = new boolean[Country.values().length];
                for (Country country : Country.values()) rightHand[country.ordinal()] = country.isRightHandTraffic();
                loadConstant(rightHand, boolean[].class);
                cb.iload(target.slot).baload();
            } else if (call.method().equals("sqrt")) {
                writeAs(call.args().get(0), Type.DOUBLE);
                cb.invokestatic(CD_MATH, "sqrt", MethodTypeDesc.of(CD_double, CD_double));
            } else {
                // abs, min or max
                Type type = typeOf(call);
                ClassDesc cd = type == Type.INT ? CD_int : CD_double;
                for (Expr arg : call.args()) writeAs(arg, type);
                cb.invokestatic(CD_MATH, call.method(), call.args().size() == 1 ? MethodTypeDesc.of(cd, cd) : MethodTypeDesc.of(cd, cd, cd));
            }
        }

        private static int ordinal(Class<?> enumType, String name) {
            for (Object constant : enumType.getEnumConstants())
                if (((Enum<?>) constant).name().equals(name)) return ((Enum<?>) constant).ordinal();
            throw new IllegalArgumentException("'" + name + "' not available");
        }
    }
}
