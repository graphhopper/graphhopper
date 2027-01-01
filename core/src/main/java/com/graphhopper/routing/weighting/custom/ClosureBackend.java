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

import com.graphhopper.json.MinMax;
import com.graphhopper.json.Statement;
import com.graphhopper.routing.ev.*;
import com.graphhopper.routing.weighting.custom.ExprCompiler.BoolFn;
import com.graphhopper.routing.weighting.custom.ExprCompiler.NumFn;
import com.graphhopper.routing.weighting.custom.ExprCompiler.Value;
import com.graphhopper.storage.BaseGraph;
import com.graphhopper.util.CustomModel;
import com.graphhopper.util.EdgeIteratorState;
import com.graphhopper.util.JsonFeature;
import com.graphhopper.util.Parameters;
import com.graphhopper.util.shapes.Polygon;
import org.locationtech.jts.geom.Polygonal;
import org.locationtech.jts.geom.prep.PreparedPolygon;

import java.util.*;
import java.util.function.Function;

import static com.graphhopper.routing.weighting.custom.CustomModelParser.*;

/**
 * Creates the speed, priority and turn penalty functions of a CustomWeighting from a CustomModel without
 * creating Java code: the statements are parsed (see {@link Expr}), checked and then composed from small
 * function objects ("closures", see {@link ExprCompiler}). The created functions have no state and can be
 * used from several threads.
 */
final class ClosureBackend {

    private static final String INFINITY = "Infinity";
    private static final Set<String> CONDITION_METHOD_PARENTS = Set.of("edge", "Math", "country");
    private static final Set<String> CONDITION_METHODS = Set.of("ordinal", "getDistance", "contains", "sqrt", "abs", "isRightHandTraffic", "equals");
    // functions must be monotone in every argument (see findMinMax)
    private static final Set<String> VALUE_METHODS = Set.of("sqrt", "min", "max");

    private ClosureBackend() {
    }

    /**
     * Applies one or more statements to the current value of the speed, priority or turn penalty
     */
    private interface Op<C> {
        double apply(C ctx, boolean reverse, double value);
    }

    /**
     * The turn from inEdge to outEdge. inReverse and outReverse are the travel directions and are only
     * filled if an encoded value requires them.
     */
    private record Turn(BaseGraph graph, EdgeIntAccess edgeIntAccess, int inEdge, int outEdge,
                        boolean inReverse, boolean outReverse) {
    }

    static CustomWeighting.Config createWeightingConfig(CustomModel customModel, EncodedValueLookup lookup) {
        Map<String, JsonFeature> areas = CustomModel.getAreasAsMap(customModel.getAreas());
        Map<String, CustomModel.Parameter> parameters = customModel.getParameters();
        CustomWeighting.EdgeToDoubleMapping speedMapping, priorityMapping;
        CustomWeighting.TurnPenaltyMapping turnPenaltyMapping = null;
        try {
            for (Statement s : customModel.getPriority())
                if (s.operation() == Statement.Op.ADD)
                    throw new IllegalArgumentException("'priority' statement must not have the operation 'add'");
            Function<String, Value<EdgeIteratorState>> edgeVariables = name -> edgeVariable(name, lookup, areas, parameters);
            Function<List<Statement>, Op<EdgeIteratorState>> tables = group -> createTable(group, parameters, lookup);
            Op<EdgeIteratorState> priority = compile(customModel.getPriority(), "priority entry", edgeVariables, tables, parameters, lookup, new HashSet<>());
            priorityMapping = (edge, reverse) -> priority.apply(edge, reverse, CustomWeightingHelper.GLOBAL_PRIORITY);

            checkFirstGroupSetsSpeed(customModel.getSpeed());
            Op<EdgeIteratorState> speed = compile(customModel.getSpeed(), "speed entry", edgeVariables, tables, parameters, lookup, new HashSet<>());
            speedMapping = (edge, reverse) -> speed.apply(edge, reverse, CustomWeightingHelper.GLOBAL_MAX_SPEED);

            for (Statement s : customModel.getTurnPenalty()) {
                if (s.operation() == Statement.Op.ADD && s.value().trim().startsWith("-"))
                    throw new IllegalArgumentException("The value for the 'add' operation must be positive, but was: " + s.value());
                if (s.isBlock())
                    throw new IllegalArgumentException("'turn_penalty' statement cannot be a block (not yet implemented)");
                if (s.operation() != Statement.Op.ADD)
                    throw new IllegalArgumentException("'turn_penalty' statement must have the operation 'add' but was: " + s.operation() + " (not yet implemented)");
            }
            if (!customModel.getTurnPenalty().isEmpty()) {
                // the first run only collects the variables to find out if the travel directions are required
                Set<String> variables = new LinkedHashSet<>();
                Function<String, Value<Turn>> turnVariables = name -> turnVariable(name, lookup, parameters);
                compile(customModel.getTurnPenalty(), "turn_penalty entry", turnVariables, null, parameters, lookup, variables);
                Function<String, EncodedValue> simpleLookup = createSimplifiedLookup(lookup);
                boolean needDirections = variables.stream().anyMatch(name -> name.equals(CHANGE_ANGLE)
                        || simpleLookup.apply(name) != null && simpleLookup.apply(name).isStoreTwoDirections());
                Op<Turn> turnPenalty = compile(customModel.getTurnPenalty(), "turn_penalty entry", turnVariables, null, parameters, lookup, variables);
                // The call to isAdjNode is slightly faster than calling getEdgeIteratorState as it avoids creating a new
                // object and accesses only one node but is slightly less safe as it cannot check that at least one node
                // must be identical (the case where getEdgeIteratorState returns null)
                turnPenaltyMapping = (graph, edgeIntAccess, inEdge, viaNode, outEdge) -> turnPenalty.apply(new Turn(graph, edgeIntAccess, inEdge, outEdge,
                        needDirections && !graph.isAdjNode(inEdge, viaNode), needDirections && graph.isAdjNode(outEdge, viaNode)), false, 0);
            }
        } catch (Exception ex) {
            throw new IllegalArgumentException("Cannot compile expression: " + ex.getMessage(), ex);
        }

        CustomWeightingHelper helper = new CustomWeightingHelper();
        helper.init(customModel, lookup, areas);
        return new CustomWeighting.Config(speedMapping, helper::calcMaxSpeed, priorityMapping, helper::calcMaxPriority, turnPenaltyMapping,
                customModel.getDistanceInfluence() == null ? 0 : customModel.getDistanceInfluence(),
                customModel.getHeadingPenalty() == null ? Parameters.Routing.DEFAULT_HEADING_PENALTY : customModel.getHeadingPenalty());
    }

    // ---- statements -> function

    /**
     * @param tables    creates a function for a group of statements (if, else_if, else) that uses a table, or returns
     *                  null if this is not possible. See createTable. Can be null.
     * @param variables all variables of the conditions and values are added to this set
     */
    @SuppressWarnings("unchecked")
    private static <C> Op<C> compile(List<Statement> statements, String info, Function<String, Value<C>> variableFunction,
                                     Function<List<Statement>, Op<C>> tables,
                                     Map<String, CustomModel.Parameter> parameters, EncodedValueLookup lookup, Set<String> variables) {
        List<Op<C>> ops = new ArrayList<>();
        for (List<Statement> group : splitIntoGroup(statements)) {
            if (group.size() > 1 && "true".equals(group.get(0).condition().trim()))
                throw new IllegalArgumentException("Only one statement allowed for an unconditional statement");
            // conditions[i] == null means the statement is always used (if the statements before were not used)
            BoolFn<C>[] conditions = new BoolFn[group.size()];
            Op<C>[] groupOps = new Op[group.size()];
            for (int i = 0; i < group.size(); i++) {
                Statement st = group.get(i);
                if (st.keyword() != Statement.Keyword.ELSE)
                    conditions[i] = compileCondition(st.condition(), info, variableFunction, parameters, lookup, variables);
                groupOps[i] = st.isBlock()
                        ? compile(st.doBlock(), info, variableFunction, tables, parameters, lookup, variables)
                        : compileLeaf(st, variableFunction, parameters, lookup, variables);
            }
            BoolFn<C> condition = conditions[0];
            Op<C> op = groupOps[0];
            // the statements were checked above, so now try the faster table
            Op<C> table = tables == null ? null : tables.apply(group);
            if (table != null)
                ops.add(table);
            else if (group.size() > 1)
                ops.add((c, r, v) -> {
                    for (int i = 0; i < conditions.length; i++)
                        if (conditions[i] == null || conditions[i].eval(c, r)) return groupOps[i].apply(c, r, v);
                    return v;
                });
            else
                ops.add(condition == null ? op : (c, r, v) -> condition.eval(c, r) ? op.apply(c, r, v) : v);
        }
        // tables that follow each other are merged so that they read the flags of the edge only once
        for (int i = ops.size() - 2; i >= 0; i--) {
            if (ops.get(i) instanceof EdgeTables first && ops.get(i + 1) instanceof EdgeTables second && first.canMerge(second)) {
                ops.set(i, (Op<C>) new EdgeTables(first, second));
                ops.remove(i + 1);
            }
        }
        if (ops.size() == 1) return ops.get(0);
        Op<C>[] array = ops.toArray(new Op[0]);
        return (c, r, v) -> {
            for (Op<C> op : array) v = op.apply(c, r, v);
            return v;
        };
    }

    /**
     * @return null if the condition is always true
     */
    private static <C> BoolFn<C> compileCondition(String condition, String info, Function<String, Value<C>> variableFunction,
                                                  Map<String, CustomModel.Parameter> parameters, EncodedValueLookup lookup, Set<String> variables) {
        // allow all encoded values, constants, parameters and special variables like in_xyarea or backward_car_access
        NameValidator validator = name -> lookup.hasEncodedValue(name)
                || name.toUpperCase(Locale.ROOT).equals(name) || name.startsWith(IN_AREA_PREFIX) || name.equals(CHANGE_ANGLE)
                || name.equals(STREET_NAME) || name.equals(PREV_PREFIX + STREET_NAME)
                || name.startsWith(BACKWARD_PREFIX) && lookup.hasEncodedValue(name.substring(BACKWARD_PREFIX.length()))
                || name.startsWith(PREV_PREFIX) && lookup.hasEncodedValue(name.substring(PREV_PREFIX.length()))
                || isParameter(name, parameters);
        try {
            Expr expr = Expr.parse(condition);
            findConditionVariables(expr, validator, variables);
            Value<C> value = new ExprCompiler<>(variableFunction).compile(expr);
            if (value.type() != ExprCompiler.Type.BOOL)
                throw new IllegalArgumentException("it must be true or false");
            return value.constant() && value.bool().eval(null, false) ? null : value.bool();
        } catch (IllegalArgumentException | ArithmeticException ex) {
            throw new IllegalArgumentException(info + " invalid condition \"" + condition + "\": " + ex.getMessage());
        }
    }

    private static <C> Op<C> compileLeaf(Statement st, Function<String, Value<C>> variableFunction,
                                         Map<String, CustomModel.Parameter> parameters, EncodedValueLookup lookup, Set<String> variables) {
        Expr expr = checkValue(st.value(), parameters, lookup, variables);
        // Infinity is only supported for 'add', e.g. to forbid a turn
        boolean add = st.operation() == Statement.Op.ADD;
        Value<C> value = new ExprCompiler<C>(name -> add && name.equals(INFINITY)
                ? Value.constant(Double.POSITIVE_INFINITY, false) : variableFunction.apply(name)).compile(expr);
        if (!value.isNumber())
            throw new IllegalArgumentException("the value must be a number: " + st.value());
        NumFn<C> fn = value.num();
        if (value.constant()) {
            double k = fn.eval(null, false);
            return switch (st.operation()) {
                case MULTIPLY -> (c, r, v) -> v * k;
                case LIMIT -> (c, r, v) -> Math.min(v, k);
                case ADD -> (c, r, v) -> v + k;
                default -> throw new IllegalArgumentException("Unsupported operation " + st.operation());
            };
        }
        return switch (st.operation()) {
            case MULTIPLY -> (c, r, v) -> v * fn.eval(c, r);
            case LIMIT -> (c, r, v) -> Math.min(v, fn.eval(c, r));
            case ADD -> (c, r, v) -> v + fn.eval(c, r);
            default -> throw new IllegalArgumentException("Unsupported operation " + st.operation());
        };
    }

    /**
     * Many groups of statements use only one encoded value with a few different values, e.g.
     * <pre>
     * { "if": "road_class == PRIMARY", "multiply_by": "0.5" }, { "else_if": "road_class != MOTORWAY", "multiply_by": "0.9" }
     * </pre>
     * For such a group we calculate the factor (or the limit or the summand) for every value of the encoded value in
     * advance. Then the group is one lookup in this table and a multiplication. This is a lot faster than a function
     * for every operator, and there is no 'if' for which the CPU has to guess e.g. if the next edge is a primary road.
     *
     * @return null if the group uses a block, different operations, no or more than one variable, or a variable that
     * is not an encoded value with at most 1024 different values
     */
    private static Op<EdgeIteratorState> createTable(List<Statement> group, Map<String, CustomModel.Parameter> parameters, EncodedValueLookup lookup) {
        Statement.Op operation = group.get(0).operation();
        Set<String> names = new HashSet<>();
        List<Expr> conditions = new ArrayList<>(), values = new ArrayList<>();
        for (Statement st : group) {
            if (st.isBlock() || st.operation() != operation) return null;
            conditions.add(st.keyword() == Statement.Keyword.ELSE ? null : Expr.parse(st.condition()));
            values.add(Expr.parse(st.value()));
            if (st.keyword() != Statement.Keyword.ELSE) findConditionVariables(conditions.get(conditions.size() - 1), name -> true, names);
            findValueVariables(values.get(values.size() - 1), name -> true, names);
        }
        names.removeIf(name -> isParameter(name, parameters));
        if (names.size() != 1) return null;
        String name = names.iterator().next();
        // true for a variable like backward_car_access
        boolean backward = !lookup.hasEncodedValue(name) && name.startsWith(BACKWARD_PREFIX);
        String encName = backward ? name.substring(BACKWARD_PREFIX.length()) : name;
        if (!lookup.hasEncodedValue(encName) || !(lookup.getEncodedValue(encName, EncodedValue.class) instanceof IntEncodedValueImpl enc))
            return null;
        int min = enc.getMinStorableInt();
        // an enum can have fewer values than it is possible to store
        long size = enc instanceof EnumEncodedValue<?> enumEnc ? enumEnc.getValues().length : (long) enc.getMaxStorableInt() - min + 1;
        if (size > 1024) return null;

        // compile the conditions and values again, but for a variable that returns the value for current[0]
        int[] current = new int[1];
        Value<EdgeIteratorState> variable = enc instanceof EnumEncodedValue<?> enumEnc ? Value.enumeration((edge, reverse) -> current[0], enumEnc.getEnumType())
                : enc instanceof DecimalEncodedValueImpl decimalEnc ? Value.num((edge, reverse) -> decimalEnc.toDecimal(current[0]), false)
                : enc instanceof SimpleBooleanEncodedValue ? Value.bool((edge, reverse) -> current[0] == 1)
                : Value.num((edge, reverse) -> current[0], true);
        ExprCompiler<EdgeIteratorState> compiler = new ExprCompiler<>(n -> n.equals(name) ? variable
                : n.equals(INFINITY) ? Value.constant(Double.POSITIVE_INFINITY, false) : isParameter(n, parameters) ? parameter(n, parameters) : null);
        double[] table = new double[(int) size];
        try {
            List<BoolFn<EdgeIteratorState>> conditionFns = new ArrayList<>();
            List<NumFn<EdgeIteratorState>> valueFns = new ArrayList<>();
            for (int st = 0; st < group.size(); st++) {
                conditionFns.add(conditions.get(st) == null ? null : compiler.compileCondition(conditions.get(st)));
                valueFns.add(compiler.compile(values.get(st)).num());
            }
            for (int i = 0; i < table.length; i++) {
                current[0] = min + i;
                // the group does not change the result for this operand if no statement matches. Note that x + 0.0 is not x for x = -0.0
                table[i] = operation == Statement.Op.MULTIPLY ? 1 : operation == Statement.Op.LIMIT ? Double.POSITIVE_INFINITY : -0.0;
                for (int st = 0; st < group.size(); st++) {
                    if (conditionFns.get(st) == null || conditionFns.get(st).eval(null, false)) {
                        table[i] = valueFns.get(st).eval(null, false);
                        break;
                    }
                }
            }
        } catch (RuntimeException ex) {
            // e.g. a division by zero for one of the values, which must happen when the statement is used and not now
            return null;
        }
        return new EdgeTables(enc, backward, operation, table);
    }

    /**
     * Applies one or more tables (see createTable) to an edge. An encoded value reads one int of the flags of an
     * edge from the graph every time its value is requested, and several encoded values are often stored in the
     * same int. So this class reads every required int only once per edge (up to four different ones) and uses
     * the bits of the encoded value directly as index of its table.
     */
    private static final class EdgeTables implements Op<EdgeIteratorState> {
        private final Statement.Op[] operations;
        // the ints of the flags that are read, null if not required
        private final FlagsInt[] ints = new FlagsInt[4];
        // All following arrays exist for both directions: [0] is forward and [1] is reverse.
        // positions[direction][i] is the index in 'ints' for table i, the bits of the encoded value are: (int >>> shift) & mask
        private final int[][] positions, shifts, masks;
        private final double[][][] tables;

        /**
         * @param table the factor, limit or summand for every int value of the encoded value, starting with the smallest
         */
        EdgeTables(IntEncodedValueImpl enc, boolean backward, Statement.Op operation, double[] table) {
            operations = new Statement.Op[]{operation};
            positions = new int[2][1];
            shifts = new int[2][1];
            masks = new int[2][1];
            tables = new double[2][1][];
            for (int direction = 0; direction < 2; direction++) {
                boolean reverse = (direction == 1) != backward;
                FlagsInt flagsInt = new FlagsInt(enc.getDataIndex(reverse));
                int position = direction == 1 && flagsInt.equals(ints[0]) ? 0 : direction;
                ints[position] = flagsInt;
                positions[direction][0] = position;
                // the bits of the encoded value in the int of the flags
                int bits = 0;
                for (int bit = 0; bit < 32; bit++)
                    if (enc.getInt(reverse, 1 << bit) != enc.getInt(reverse, 0)) bits |= 1 << bit;
                shifts[direction][0] = Integer.numberOfTrailingZeros(bits);
                masks[direction][0] = bits >>> shifts[direction][0];
                tables[direction][0] = new double[masks[direction][0] + 1];
                for (int raw = 0; raw < tables[direction][0].length; raw++) {
                    int index = enc.getInt(reverse, raw << shifts[direction][0]) - enc.getMinStorableInt();
                    // not all bit patterns are a value, e.g. an enum can have fewer values than it is possible to store
                    tables[direction][0][raw] = index >= 0 && index < table.length ? table[index]
                            : operation == Statement.Op.MULTIPLY ? 1 : operation == Statement.Op.LIMIT ? Double.POSITIVE_INFINITY : -0.0;
                }
            }
        }

        /**
         * @return true if both together do not read more than four different ints of the flags
         */
        boolean canMerge(EdgeTables other) {
            Set<FlagsInt> all = new HashSet<>(Arrays.asList(ints));
            all.addAll(Arrays.asList(other.ints));
            all.remove(null);
            return all.size() <= ints.length;
        }

        /**
         * Creates the tables of first followed by the tables of second
         */
        EdgeTables(EdgeTables first, EdgeTables second) {
            int size = first.operations.length + second.operations.length;
            operations = Arrays.copyOf(first.operations, size);
            System.arraycopy(second.operations, 0, operations, first.operations.length, second.operations.length);
            positions = new int[2][size];
            shifts = new int[2][size];
            masks = new int[2][size];
            tables = new double[2][size][];
            List<FlagsInt> all = new ArrayList<>();
            for (int direction = 0; direction < 2; direction++) {
                for (int i = 0; i < size; i++) {
                    EdgeTables from = i < first.operations.length ? first : second;
                    int fromIndex = i < first.operations.length ? i : i - first.operations.length;
                    FlagsInt flagsInt = from.ints[from.positions[direction][fromIndex]];
                    if (!all.contains(flagsInt)) all.add(flagsInt);
                    positions[direction][i] = all.indexOf(flagsInt);
                    shifts[direction][i] = from.shifts[direction][fromIndex];
                    masks[direction][i] = from.masks[direction][fromIndex];
                    tables[direction][i] = from.tables[direction][fromIndex];
                }
            }
            for (int i = 0; i < all.size(); i++) ints[i] = all.get(i);
        }

        @Override
        public double apply(EdgeIteratorState edge, boolean reverse, double value) {
            int flags0 = edge.get(ints[0]), flags1 = ints[1] == null ? 0 : edge.get(ints[1]);
            int flags2 = ints[2] == null ? 0 : edge.get(ints[2]), flags3 = ints[3] == null ? 0 : edge.get(ints[3]);
            // the direction relative to the stored edge
            int direction = edge.get(EdgeIteratorState.REVERSE_STATE) != reverse ? 1 : 0;
            int[] positions = this.positions[direction], shifts = this.shifts[direction], masks = this.masks[direction];
            double[][] tables = this.tables[direction];
            for (int i = 0; i < operations.length; i++) {
                int position = positions[i];
                int flags = position == 0 ? flags0 : position == 1 ? flags1 : position == 2 ? flags2 : flags3;
                double operand = tables[i][(flags >>> shifts[i]) & masks[i]];
                value = operations[i] == Statement.Op.MULTIPLY ? value * operand : operations[i] == Statement.Op.LIMIT ? Math.min(value, operand) : value + operand;
            }
            return value;
        }
    }

    /**
     * Returns an int of the flags of an edge as it is stored, via edge.get(flagsInt). This works for every
     * implementation of an edge, like EdgeIteratorState.REVERSE_STATE does it for the direction.
     */
    private record FlagsInt(int index) implements IntEncodedValue {
        @Override
        public int getInt(boolean reverse, int edgeId, EdgeIntAccess edgeIntAccess) {
            return edgeIntAccess.getInt(edgeId, index);
        }

        @Override
        public void setInt(boolean reverse, int edgeId, EdgeIntAccess edgeIntAccess, int value) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int getMaxStorableInt() {
            return Integer.MAX_VALUE;
        }

        @Override
        public int getMinStorableInt() {
            return Integer.MIN_VALUE;
        }

        @Override
        public int getMaxOrMaxStorableInt() {
            return Integer.MAX_VALUE;
        }

        @Override
        public int init(InitializerConfig init) {
            throw new UnsupportedOperationException();
        }

        @Override
        public String getName() {
            return "flags_int_" + index;
        }

        @Override
        public boolean isStoreTwoDirections() {
            return false;
        }
    }

    // ---- variables

    private static Value<EdgeIteratorState> edgeVariable(String name, EncodedValueLookup lookup, Map<String, JsonFeature> areas,
                                                         Map<String, CustomModel.Parameter> parameters) {
        if (isParameter(name, parameters)) {
            return parameter(name, parameters);
        } else if (lookup.hasEncodedValue(name)) {
            return edgeVariable(lookup.getEncodedValue(name, EncodedValue.class), false);
        } else if (name.startsWith(BACKWARD_PREFIX) && lookup.hasEncodedValue(name.substring(BACKWARD_PREFIX.length()))) {
            return edgeVariable(lookup.getEncodedValue(name.substring(BACKWARD_PREFIX.length()), EncodedValue.class), true);
        } else if (name.startsWith(IN_AREA_PREFIX)) {
            if (!JsonFeature.isValidId(name))
                throw new IllegalArgumentException("Area has invalid name: " + name);
            String id = name.substring(IN_AREA_PREFIX.length());
            JsonFeature feature = areas.get(id);
            if (feature == null)
                throw new IllegalArgumentException("Area '" + id + "' wasn't found");
            if (feature.getGeometry() == null)
                throw new IllegalArgumentException("Area '" + id + "' does not contain a geometry");
            if (!(feature.getGeometry() instanceof Polygonal))
                throw new IllegalArgumentException("Currently only type=Polygon is supported for areas but was " + feature.getGeometry().getGeometryType());
            if (feature.getBBox() != null)
                throw new IllegalArgumentException("Bounding box of area " + id + " must be empty");
            Polygon polygon = new Polygon(new PreparedPolygon((Polygonal) feature.getGeometry()));
            return Value.bool((edge, reverse) -> CustomWeightingHelper.in(polygon, edge));
        } else if (name.equals(EDGE)) {
            return Value.edge((edge, reverse) -> edge.getDistance());
        }
        return null;
    }

    /**
     * @param backward true for a variable like backward_car_access
     */
    private static Value<EdgeIteratorState> edgeVariable(EncodedValue encodedValue, boolean backward) {
        // order is important as e.g. the boolean and the decimal implementation are also an IntEncodedValue
        if (encodedValue instanceof EnumEncodedValue<?> enc) {
            IntEncodedValue intEnc = enc; // the int value is the ordinal
            return Value.enumeration((edge, reverse) -> reverse != backward ? edge.getReverse(intEnc) : edge.get(intEnc), enc.getEnumType());
        } else if (encodedValue instanceof DecimalEncodedValue enc) {
            return Value.num((edge, reverse) -> reverse != backward ? edge.getReverse(enc) : edge.get(enc), false);
        } else if (encodedValue instanceof BooleanEncodedValue enc) {
            return Value.bool((edge, reverse) -> reverse != backward ? edge.getReverse(enc) : edge.get(enc));
        } else if (encodedValue instanceof IntEncodedValue enc) {
            // for a StringEncodedValue this is the index
            return Value.num((edge, reverse) -> reverse != backward ? edge.getReverse(enc) : edge.get(enc), true);
        }
        throw new IllegalArgumentException("Unsupported EncodedValue: " + encodedValue.getClass());
    }

    private static Value<Turn> turnVariable(String name, EncodedValueLookup lookup, Map<String, CustomModel.Parameter> parameters) {
        if (isParameter(name, parameters)) {
            return parameter(name, parameters);
        } else if (name.equals(CHANGE_ANGLE)) {
            if (!lookup.hasEncodedValue(Orientation.KEY))
                throw new IllegalArgumentException(CHANGE_ANGLE + " requires the encoded value " + Orientation.KEY);
            DecimalEncodedValue orientationEnc = lookup.getDecimalEncodedValue(Orientation.KEY);
            // calcChangeAngle expects the orientation slot at the viaNode side of outEdge (see OrientationCalculator);
            // since outReverse means direction of travel, invert it here.
            return Value.num((t, r) -> CustomWeightingHelper.calcChangeAngle(t.edgeIntAccess, orientationEnc, t.inEdge, t.inReverse, t.outEdge, !t.outReverse), false);
        } else if (name.equals(STREET_NAME)) {
            // TODO PERF: get ref into KVStorage without creation of EdgeIteratorState
            return Value.str((t, r) -> t.graph.getEdgeIteratorState(t.outEdge, Integer.MIN_VALUE).getName());
        } else if (name.equals(PREV_PREFIX + STREET_NAME)) {
            return Value.str((t, r) -> t.graph.getEdgeIteratorState(t.inEdge, Integer.MIN_VALUE).getName());
        } else if (lookup.hasEncodedValue(name)) {
            return turnVariable(lookup.getEncodedValue(name, EncodedValue.class), false);
        } else if (name.startsWith(PREV_PREFIX) && lookup.hasEncodedValue(name.substring(PREV_PREFIX.length()))) {
            return turnVariable(lookup.getEncodedValue(name.substring(PREV_PREFIX.length()), EncodedValue.class), true);
        }
        return null;
    }

    private static Value<Turn> turnVariable(EncodedValue encodedValue, boolean prev) {
        if (encodedValue instanceof EnumEncodedValue<?> enc) {
            IntEncodedValue intEnc = enc;
            return Value.enumeration(prev ? (t, r) -> intEnc.getInt(t.inReverse, t.inEdge, t.edgeIntAccess)
                    : (t, r) -> intEnc.getInt(t.outReverse, t.outEdge, t.edgeIntAccess), enc.getEnumType());
        } else if (encodedValue instanceof DecimalEncodedValue enc) {
            return Value.num(prev ? (t, r) -> enc.getDecimal(t.inReverse, t.inEdge, t.edgeIntAccess)
                    : (t, r) -> enc.getDecimal(t.outReverse, t.outEdge, t.edgeIntAccess), false);
        } else if (encodedValue instanceof BooleanEncodedValue enc) {
            return Value.bool(prev ? (t, r) -> enc.getBool(t.inReverse, t.inEdge, t.edgeIntAccess)
                    : (t, r) -> enc.getBool(t.outReverse, t.outEdge, t.edgeIntAccess));
        } else if (encodedValue instanceof IntEncodedValue enc) {
            return Value.num(prev ? (t, r) -> enc.getInt(t.inReverse, t.inEdge, t.edgeIntAccess)
                    : (t, r) -> enc.getInt(t.outReverse, t.outEdge, t.edgeIntAccess), true);
        }
        throw new IllegalArgumentException("Unsupported EncodedValue for turn penalty: " + encodedValue.getClass());
    }

    private static <C> Value<C> parameter(String name, Map<String, CustomModel.Parameter> parameters) {
        Object value = parameters.get(name.substring(PARAM_PREFIX.length())).value();
        return value instanceof Boolean b ? Value.constant(b) : Value.constant(((Number) value).doubleValue(), false);
    }

    // ---- checks that do not require the types

    /**
     * Allows only the listed names and methods in a condition and adds the variables to the specified set.
     */
    static void findConditionVariables(Expr expr, NameValidator validator, Set<String> variables) {
        switch (expr) {
            case Expr.Name n -> {
                if (!n.name().startsWith(IN_AREA_PREFIX) && !validator.isValid(n.name()))
                    throw new IllegalArgumentException("'" + n.name() + "' not available");
                if (!Character.isUpperCase(n.name().charAt(0))) variables.add(n.name());
            }
            case Expr.Unary u -> findConditionVariables(u.operand(), validator, variables);
            case Expr.Binary b -> {
                findConditionVariables(b.lhs(), validator, variables);
                findConditionVariables(b.rhs(), validator, variables);
            }
            case Expr.Call call -> {
                boolean parentAllowed = CONDITION_METHOD_PARENTS.contains(call.target());
                if (!CONDITION_METHODS.contains(call.method()) || call.args().size() > 1 || !parentAllowed && !validator.isValid(call.target()))
                    throw new IllegalArgumentException(call.method() + " is an illegal method in a conditional expression");
                // edge.getDistance() or road_class.ordinal() => remember edge or road_class, but not Math of Math.sqrt(x)
                if (!parentAllowed || call.args().isEmpty()) variables.add(call.target());
                for (Expr arg : call.args()) findConditionVariables(arg, validator, variables);
            }
            default -> {
            }
        }
    }

    /**
     * Allows only numbers, the listed names, the operators * + - and the methods Math.sqrt, Math.min and
     * Math.max in a value and adds the variables to the specified collection (a list keeps a repeated usage).
     */
    static void findValueVariables(Expr expr, NameValidator validator, Collection<String> variables) {
        switch (expr) {
            case Expr.Num n -> {
            }
            case Expr.Name n -> {
                if (!validator.isValid(n.name()))
                    throw new IllegalArgumentException("'" + n.name() + "' not available");
                if (!Character.isUpperCase(n.name().charAt(0))) variables.add(n.name());
            }
            case Expr.Unary u -> {
                if (!u.op().equals("-")) throw new IllegalArgumentException("invalid operation '" + u.op() + "'");
                findValueVariables(u.operand(), validator, variables);
            }
            case Expr.Binary b -> {
                if (!b.op().equals("*") && !b.op().equals("+") && !b.op().equals("-"))
                    throw new IllegalArgumentException("invalid operation '" + b.op() + "'");
                findValueVariables(b.lhs(), validator, variables);
                findValueVariables(b.rhs(), validator, variables);
            }
            case Expr.Call call -> {
                if (!call.target().equals("Math") || !VALUE_METHODS.contains(call.method()) || call.args().isEmpty() || call.args().size() > 2)
                    throw new IllegalArgumentException(call.method() + " is an illegal method in a value expression");
                for (Expr arg : call.args()) findValueVariables(arg, validator, variables);
            }
            default -> throw new IllegalArgumentException("invalid expression '" + expr + "'");
        }
    }

    private static Expr parseValue(String value, Map<String, CustomModel.Parameter> parameters, EncodedValueLookup lookup, Collection<String> variables) {
        Expr expr = Expr.parse(value);
        findValueVariables(expr, name -> lookup.hasEncodedValue(name) || name.equals(INFINITY) || isParameter(name, parameters), variables);
        return expr;
    }

    /**
     * @return the parsed value. Throws an exception if the value is invalid, contains more than one
     * encoded value or parameter or can result in a negative value.
     */
    static Expr checkValue(String value, Map<String, CustomModel.Parameter> parameters, EncodedValueLookup lookup, Set<String> variables) {
        List<String> names = new ArrayList<>();
        Expr expr = parseValue(value, parameters, lookup, names);
        variables.addAll(names);
        List<String> usedParameters = names.stream().filter(name -> isParameter(name, parameters)).toList();
        if (new HashSet<>(usedParameters).size() > 1)
            throw new IllegalArgumentException("Currently only a single parameter is allowed on the right-hand side, but was " + new HashSet<>(usedParameters).size() + ". Value expression: " + value);
        if (usedParameters.size() > 1)
            throw new IllegalArgumentException("Parameter '" + usedParameters.get(0) + "' must not be used more than once. Value expression: " + value);
        if (findMinMax(value, expr, names, parameters, lookup).min < 0)
            throw new IllegalArgumentException("illegal expression as it can result in a negative weight: " + value);
        return expr;
    }

    static MinMax findMinMax(String value, Map<String, CustomModel.Parameter> parameters, EncodedValueLookup lookup) {
        List<String> names = new ArrayList<>();
        return findMinMax(value, parseValue(value, parameters, lookup, names), names, parameters, lookup);
    }

    /**
     * @return the smallest and largest result of the value. An encoded value is only evaluated for its smallest
     * and largest value, which is sufficient as only monotone functions are allowed.
     */
    private static MinMax findMinMax(String value, Expr expr, List<String> names, Map<String, CustomModel.Parameter> parameters, EncodedValueLookup lookup) {
        Set<String> encodedValues = new LinkedHashSet<>(names);
        encodedValues.removeIf(name -> isParameter(name, parameters));
        if (encodedValues.size() > 1)
            throw new IllegalArgumentException("Currently only a single EncodedValue is allowed on the right-hand side, but was " + encodedValues.size() + ". Value expression: " + value);
        double[] results = new double[2];
        for (int i = 0; i < 2; i++) {
            boolean useMax = i == 1;
            Value<Object> result = new ExprCompiler<>(name -> {
                if (name.equals(INFINITY)) return Value.constant(Double.POSITIVE_INFINITY, false);
                if (isParameter(name, parameters)) return parameter(name, parameters);
                EncodedValue enc = lookup.getEncodedValue(name, EncodedValue.class);
                return Value.constant(useMax ? ValueExpressionVisitor.getMax(enc) : ValueExpressionVisitor.getMin(enc), false);
            }).compile(expr);
            if (!result.isNumber()) throw new IllegalArgumentException("the value must be a number: " + value);
            results[i] = result.num().eval(null, false);
        }
        return new MinMax(Math.min(results[0], results[1]), Math.max(results[0], results[1]));
    }

    static boolean containsEncodedValue(String value, Map<String, CustomModel.Parameter> parameters, EncodedValueLookup lookup) {
        try {
            List<String> names = new ArrayList<>();
            parseValue(value, parameters, lookup, names);
            return names.stream().anyMatch(lookup::hasEncodedValue);
        } catch (IllegalArgumentException ex) {
            return true;
        }
    }

    /**
     * @return +1 if the condition applies to more edges when the variable increases, -1 if it applies
     * to more edges when it decreases, 0 if it does not depend on the variable and null if unknown
     */
    static Integer conditionDirection(String condition, String variable) {
        try {
            return direction(Expr.parse(condition), variable);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static Integer direction(Expr expr, String variable) {
        if (expr instanceof Expr.Name name) return name.name().equals(variable) ? null : 0;
        if (expr instanceof Expr.Num || expr instanceof Expr.Bool || expr instanceof Expr.Str) return 0;
        if (expr instanceof Expr.Unary u) {
            Integer dir = direction(u.operand(), variable);
            if (u.op().equals("!")) return dir == null ? null : -dir;
            return isZero(dir) ? 0 : null;
        }
        if (expr instanceof Expr.Binary b) {
            Integer lhs = direction(b.lhs(), variable), rhs = direction(b.rhs(), variable);
            switch (b.op()) {
                case "&&", "||" -> {
                    if (isZero(lhs)) return rhs;
                    if (isZero(rhs)) return lhs;
                    return lhs != null && lhs.equals(rhs) ? lhs : null;
                }
                case "<", "<=", ">", ">=" -> {
                    boolean less = b.op().startsWith("<");
                    // e.g. "p_vehicle_weight < max_weight" applies to more edges when p_vehicle_weight decreases
                    if (isVariable(b.lhs(), variable) && isZero(rhs)) return less ? -1 : +1;
                    // e.g. "max_weight < p_vehicle_weight" applies to more edges when p_vehicle_weight increases
                    if (isVariable(b.rhs(), variable) && isZero(lhs)) return less ? +1 : -1;
                    return isZero(lhs) && isZero(rhs) ? 0 : null;
                }
                default -> {
                    return isZero(lhs) && isZero(rhs) ? 0 : null;
                }
            }
        }
        // be conservative for anything else, e.g. a method invocation
        return null;
    }

    private static boolean isZero(Integer direction) {
        return direction != null && direction == 0;
    }

    private static boolean isVariable(Expr expr, String variable) {
        return expr instanceof Expr.Name name && name.name().equals(variable);
    }
}
