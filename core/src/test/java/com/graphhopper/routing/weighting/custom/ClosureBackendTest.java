package com.graphhopper.routing.weighting.custom;

import com.graphhopper.json.Statement;
import com.graphhopper.routing.ev.*;
import com.graphhopper.routing.util.EncodingManager;
import com.graphhopper.storage.BaseGraph;
import com.graphhopper.util.CustomModel;
import com.graphhopper.util.EdgeIteratorState;
import com.graphhopper.util.JsonFeature;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;

import java.util.*;

import static com.graphhopper.json.Statement.*;
import static com.graphhopper.json.Statement.Op.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Checks that the closure backend returns exactly the same results as the Janino backend and that it
 * rejects everything that is not listed as allowed.
 */
public class ClosureBackendTest {

    private EncodingManager em;
    private BaseGraph graph;
    private final List<EdgeIteratorState> edges = new ArrayList<>();
    private boolean janinoBefore;

    @BeforeEach
    public void setUp() {
        janinoBefore = CustomModelParser.isUseJanino();
        BooleanEncodedValue accessEnc = VehicleAccess.create("car");
        DecimalEncodedValue speedEnc = VehicleSpeed.create("car", 7, 2, true);
        DecimalEncodedValue slopeEnc = AverageSlope.create();
        DecimalEncodedValue maxSpeedEnc = MaxSpeed.create();
        DecimalEncodedValue maxWeightEnc = MaxWeight.create();
        IntEncodedValue lanesEnc = Lanes.create();
        EnumEncodedValue<RoadClass> roadClassEnc = RoadClass.create();
        EnumEncodedValue<RoadAccess> roadAccessEnc = RoadAccess.create();
        EnumEncodedValue<Toll> tollEnc = Toll.create();
        EnumEncodedValue<Hazmat> hazmatEnc = Hazmat.create();
        EnumEncodedValue<Country> countryEnc = Country.create();
        BooleanEncodedValue roundaboutEnc = Roundabout.create();
        StringEncodedValue stringEnc = new StringEncodedValue("my_string", 5);
        em = new EncodingManager.Builder().add(accessEnc).add(speedEnc).add(slopeEnc).add(maxSpeedEnc).add(maxWeightEnc)
                .add(lanesEnc).add(roadClassEnc).add(roadAccessEnc).add(tollEnc).add(hazmatEnc).add(countryEnc)
                .add(roundaboutEnc).add(stringEnc).add(Orientation.create()).build();
        DecimalEncodedValue orientationEnc = em.getDecimalEncodedValue(Orientation.KEY);
        graph = new BaseGraph.Builder(em).create();
        Random rnd = new Random(123);
        RoadClass[] roadClasses = RoadClass.values();
        Country[] countries = {Country.DEU, Country.GBR, Country.FRA, Country.MISSING};
        for (int i = 0; i < 300; i++) {
            graph.getNodeAccess().setNode(i, 50 + rnd.nextDouble(), 10 + rnd.nextDouble());
            graph.getNodeAccess().setNode(i + 1, 50 + rnd.nextDouble(), 10 + rnd.nextDouble());
            EdgeIteratorState edge = graph.edge(i, i + 1).setDistance(1 + rnd.nextInt(2000));
            edge.set(accessEnc, rnd.nextInt(10) > 0, rnd.nextInt(3) > 0);
            edge.set(speedEnc, rnd.nextInt(60) * 2, rnd.nextInt(60) * 2);
            edge.set(slopeEnc, rnd.nextInt(30) - 15);
            edge.set(maxSpeedEnc, rnd.nextBoolean() ? MaxSpeed.MAXSPEED_MISSING : 10 + rnd.nextInt(12) * 10);
            edge.set(maxWeightEnc, rnd.nextInt(4) > 0 ? MaxWeight.create().getMaxStorableDecimal() : rnd.nextInt(20));
            edge.set(lanesEnc, rnd.nextInt(6));
            edge.set(roadClassEnc, roadClasses[rnd.nextInt(roadClasses.length)]);
            edge.set(roadAccessEnc, RoadAccess.values()[rnd.nextInt(RoadAccess.values().length)]);
            edge.set(tollEnc, Toll.values()[rnd.nextInt(Toll.values().length)]);
            edge.set(hazmatEnc, Hazmat.values()[rnd.nextInt(Hazmat.values().length)]);
            edge.set(countryEnc, countries[rnd.nextInt(countries.length)]);
            edge.set(roundaboutEnc, rnd.nextInt(5) == 0);
            edge.set(stringEnc, rnd.nextBoolean() ? "a" : "b");
            edge.set(orientationEnc, rnd.nextInt(360), rnd.nextInt(360));
            edge.setKeyValues(Map.of("street_name", new com.graphhopper.search.KVStorage.KValue(rnd.nextBoolean() ? "Main St" : "A 4")));
            edges.add(edge);
        }
    }

    @AfterEach
    public void tearDown() {
        CustomModelParser.setUseJanino(janinoBefore);
    }

    /**
     * @return true if the backend that is compared with Janino is the class file backend instead of the closure backend
     */
    protected boolean useClassFile() {
        return false;
    }

    private CustomWeighting.Config create(CustomModel model, boolean janino) {
        CustomModelParser.setUseJanino(janino);
        boolean classFileBefore = CustomModelParser.isUseClassFile();
        CustomModelParser.setUseClassFile(useClassFile());
        try {
            return CustomModelParser.createWeightingConfig(model, em);
        } finally {
            CustomModelParser.setUseClassFile(classFileBefore);
        }
    }

    private void assertSame(CustomModel model) {
        CustomWeighting.Config janino = create(model, true), closure = create(model, false);
        for (EdgeIteratorState edge : edges) {
            for (boolean reverse : new boolean[]{false, true}) {
                String msg = model + ", edge " + edge.getEdge() + ", reverse " + reverse;
                assertEquals(Double.doubleToLongBits(janino.getEdgeToSpeedMapping().get(edge, reverse)),
                        Double.doubleToLongBits(closure.getEdgeToSpeedMapping().get(edge, reverse)), "speed: " + msg);
                assertEquals(Double.doubleToLongBits(janino.getEdgeToPriorityMapping().get(edge, reverse)),
                        Double.doubleToLongBits(closure.getEdgeToPriorityMapping().get(edge, reverse)), "priority: " + msg);
            }
            // the turn at the node between this edge and the next edge, in both travel directions
            if (closure.getTurnPenaltyMapping() != null && edge.getEdge() + 1 < edges.size()) {
                int e = edge.getEdge();
                assertEquals(janino.getTurnPenaltyMapping().get(graph, graph.getEdgeAccess(), e, e + 1, e + 1),
                        closure.getTurnPenaltyMapping().get(graph, graph.getEdgeAccess(), e, e + 1, e + 1), "turn penalty: " + model + ", edge " + e);
                assertEquals(janino.getTurnPenaltyMapping().get(graph, graph.getEdgeAccess(), e + 1, e + 1, e),
                        closure.getTurnPenaltyMapping().get(graph, graph.getEdgeAccess(), e + 1, e + 1, e), "turn penalty back: " + model + ", edge " + e);
            }
        }
        assertEquals(janino.getMaxSpeedCalc().calcMax(), closure.getMaxSpeedCalc().calcMax());
        assertEquals(janino.getMaxPrioCalc().calcMax(), closure.getMaxPrioCalc().calcMax());
    }

    private static CustomModel speedModel() {
        return new CustomModel().addToSpeed(If("true", LIMIT, "car_average_speed"));
    }

    @Test
    public void sameResultForConditions() {
        for (String condition : List.of(
                "true", "false", "!car_access", "car_access && !backward_car_access", "car_access == backward_car_access",
                "car_access != roundabout || false", "road_class == PRIMARY", "road_class != MOTORWAY && toll == NO",
                "(toll == ALL || road_class == PRIMARY) && hazmat != NO", "road_access == PRIVATE || road_access == DESTINATION",
                "road_class == backward_road_class", "max_speed > 50", "max_speed >= 50 && max_speed <= 80", "max_speed == 50",
                "max_weight < 3.5", "average_slope < -2", "-average_slope > 2", "- -average_slope > 2", "Math.abs(average_slope) >= 5",
                "average_slope * 2 + 1 > car_average_speed / 10", "backward_car_average_speed < car_average_speed",
                "lanes / 2 == 1", "lanes % 2 == 1", "lanes * 2 - 1 > 4", "lanes + lanes >= 5 - 1", "5 / 2 * lanes == 4", "5 / 2.0 * lanes == 5",
                "Math.abs(lanes - 3) > 1", "-lanes < -2", "Math.sqrt(lanes) > 1.5", "Math.sqrt(2) * 2 < lanes", "lanes > 1 == car_access",
                "road_class.ordinal() > 3", "road_class.ordinal() * 2 == lanes", "Math.sqrt(road_class.ordinal()) > 1",
                "country == DEU", "country != GBR && country.isRightHandTraffic()", "!country.isRightHandTraffic()",
                "edge.getDistance() > 1000", "edge.getDistance() * 2 < 500 + lanes", "my_string == 1", "my_string != 2",
                "in_area1", "!in_area1 && road_class == PRIMARY", "p_flag", "!p_flag || max_speed > p_limit", "max_weight < p_limit * 1",
                "1 < 2", "2 * 3 == 6 && !(1 > 2)")) {
            CustomModel model = speedModel().addToPriority(If(condition, MULTIPLY, "0.5"));
            model.addToSpeed(If(condition, MULTIPLY, "0.8"));
            if (!condition.equals("true"))
                model.addToSpeed(ElseIf("road_class == RESIDENTIAL", LIMIT, "30")).addToSpeed(Else(MULTIPLY, "0.9"));
            model.getParameters().put("flag", new CustomModel.Parameter(true));
            model.getParameters().put("limit", new CustomModel.Parameter(60));
            model.setAreas(createAreas());
            assertSame(model);
        }
    }

    @Test
    public void sameResultForValues() {
        for (String value : List.of("0.5", "1", "0", "car_average_speed", "max_speed * 0.9", "0.9 * max_speed + 5", "2 * 3 - 1",
                "Math.min(max_speed, 100)", "Math.max(10, max_speed)", "Math.sqrt(max_speed)", "1 - 0.02 * Math.min(max_weight, 10)",
                "lanes", "lanes * 2 + 1", "p_factor", "p_factor * max_speed", "max_speed - -1", "100 - lanes", "(1 + 2) * 0.1")) {
            CustomModel model = speedModel().addToSpeed(If("road_class != MOTORWAY", LIMIT, value));
            model.addToPriority(If("road_class == PRIMARY", MULTIPLY, value)).addToPriority(Else(LIMIT, value));
            model.getParameters().put("factor", new CustomModel.Parameter(0.7));
            assertSame(model);
        }
    }

    @Test
    public void sameResultForBlocksAndGroups() {
        CustomModel model = speedModel();
        model.addToSpeed(If("road_class == MOTORWAY", List.of(
                If("max_speed > 100", LIMIT, "100"), ElseIf("toll == ALL", MULTIPLY, "0.5"), Else(List.of(If("lanes > 2", MULTIPLY, "0.9"))),
                If("true", MULTIPLY, "0.99"))));
        model.addToSpeed(ElseIf("road_class == PRIMARY", MULTIPLY, "0.7"));
        model.addToSpeed(Else(List.of(If("true", LIMIT, "60"))));
        model.addToPriority(If("true", List.of(If("!car_access", MULTIPLY, "0"), Else(MULTIPLY, "0.9"))));
        model.addToPriority(If("road_access == PRIVATE", MULTIPLY, "0"));
        model.addToPriority(If("max_weight < 3.5", MULTIPLY, "0.1")).addToPriority(ElseIf("max_weight < 7.5", MULTIPLY, "0.5"));
        assertSame(model);
    }

    @Test
    public void sameResultForTurnPenalty() {
        for (String condition : List.of("true", "prev_road_class != road_class", "prev_road_class != PRIMARY && road_class == PRIMARY",
                "!prev_car_access || !car_access", "!car_access", "change_angle > 60", "change_angle < -25 && change_angle >= -80",
                "Math.abs(change_angle) > 100 && lanes > 1", "prev_lanes > lanes", "prev_max_speed - max_speed > 20",
                "prev_average_slope < average_slope", "average_slope > 2", "prev_street_name.equals(street_name)", "!street_name.equals(\"Main St\")",
                "street_name.contains(\"A 4\") && !prev_street_name.contains(\"A\")", "prev_country != country", "p_flag && roundabout")) {
            CustomModel model = speedModel().addToTurnPenalty(If(condition, ADD, "15")).addToTurnPenalty(If("roundabout", ADD, "p_seconds"))
                    .addToTurnPenalty(If("prev_road_class == MOTORWAY && road_class == TRACK", ADD, "Infinity"));
            model.getParameters().put("flag", new CustomModel.Parameter(true));
            model.getParameters().put("seconds", new CustomModel.Parameter(3));
            assertSame(model);
        }
    }

    @Test
    public void rejectedByBothBackends() {
        for (String condition : List.of("new Object()", "java.lang.Object", "Test.class", "{ 5 }", "System.out.println(\"\")",
                "edge.getClass()", "edge . getClass()", "(edge = edge) == edge", ") edge (", "s -> true", "edge; getClass()",
                "road_class == Toll.NO", "road_class == FOO", "road_class > PRIMARY", "PRIMARY == road_class", "road_class == toll", "road_class",
                "max_speed", "car_access > 1", "!max_speed", "-car_access", "unknown == 1", "Math.pow(lanes, 2) > 1", "lanes.ordinal() > 1",
                "road_class.isRightHandTraffic()", "edge.getName().contains(\"A\")", "car_access ? true : false", "lanes & 1", "lanes++ > 1",
                "lanes = 2", "change_angle > 1", "street_name.equals(\"x\")", "prev_road_class == PRIMARY", "in_unknown_area",
                "max_speed > 50 max_speed", "max_speed > 50)", "(max_speed > 50", "Math.sqrt() > 1", "p_unknown", "edge == edge")) {
            CustomModel model = speedModel().addToPriority(If(condition, MULTIPLY, "0.5"));
            for (boolean janino : new boolean[]{true, false})
                assertThrows(IllegalArgumentException.class, () -> create(model, janino), (janino ? "janino: " : "closure: ") + condition);
        }
        for (String value : List.of("-1", "road_class", "car_access", "unknown", "1 / max_speed", "max_speed * lanes", "Math.pow(2, 2)",
                "Math.abs(max_speed)", "\"abc\"", "true", "null", "Math.sqrt()", "max_speed > 1", "Infinity", "edge.getDistance()",
                "backward_car_average_speed", "System.exit(1)", "1 + \"); call(); (\"", "2 2", "-max_speed")) {
            CustomModel model = speedModel().addToPriority(If("true", MULTIPLY, value));
            for (boolean janino : new boolean[]{true, false})
                assertThrows(IllegalArgumentException.class, () -> create(model, janino), (janino ? "janino: " : "closure: ") + value);
        }
    }

    @Test
    public void parser() {
        assertEquals("Binary[op=||, lhs=Binary[op=&&, lhs=Name[name=a], rhs=Unary[op=!, operand=Name[name=b]]], rhs=Binary[op===, lhs=Name[name=c], rhs=Name[name=D]]]",
                Expr.parse("a && !b || c == D").toString());
        assertEquals("Binary[op=<, lhs=Binary[op=+, lhs=Num[value=1.0, isInt=true], rhs=Binary[op=*, lhs=Num[value=2.5, isInt=false], rhs=Name[name=x]]], rhs=Unary[op=-, operand=Num[value=3.0, isInt=true]]]",
                Expr.parse("1+2.5*x < -3").toString());
        assertEquals("Binary[op=*, lhs=Binary[op=+, lhs=Num[value=1.0, isInt=true], rhs=Num[value=2.0, isInt=true]], rhs=Num[value=3.0, isInt=true]]",
                Expr.parse("(1 + 2)\n*\t3").toString());
        assertEquals("Call[target=Math, method=min, args=[Name[name=a], Num[value=0.5, isInt=false]]]", Expr.parse("Math.min(a, .5)").toString());
        assertEquals("Call[target=name, method=equals, args=[Str[value=a \"b\" \\ c]]]", Expr.parse("name.equals(\"a \\\"b\\\" \\\\ c\")").toString());
        assertEquals("Binary[op=-, lhs=Binary[op=-, lhs=Name[name=a], rhs=Name[name=b]], rhs=Name[name=c]]", Expr.parse("a - b - c").toString());

        // no comments, no unicode escapes, no char or special number literals, no other operators and no Java syntax
        for (String invalid : List.of("", " ", "a /* c */ b", "a // c", "my\\u005fspeed", "'c'", "1e5", "10L", "0x10", "1.5f", "1_000", "99999999999",
                "a & b", "a | b", "a ^ b", "~a", "a = b", "a ? b : c", "a << 2", "a >> 2", "a++", "a instanceof B", "new A()", "a.b", "a.b.c()", "a.b().c()",
                "a()", "a.b(", "a.b(c,)", "(a", "a)", "a b", "a,b", "a;b", "{a}", "a[0]", "\"abc", "\"a\\n\"", "\"a\\u0022\"", "a -> b", "$a", "a.1()", "@a", "a == ", "!", "-"))
            assertThrows(IllegalArgumentException.class, () -> Expr.parse(invalid), invalid);

        String nested = "(".repeat(5000) + "1" + ")".repeat(5000);
        assertTrue(assertThrows(IllegalArgumentException.class, () -> Expr.parse(nested)).getMessage().contains("nested too deeply"));
        assertThrows(IllegalArgumentException.class, () -> Expr.parse("-".repeat(5000) + "1"));
    }

    @Test
    public void usableFromSeveralThreads() throws Exception {
        CustomModel model = speedModel().addToPriority(If("road_class == PRIMARY || max_speed > 50", MULTIPLY, "0.5"))
                .addToTurnPenalty(If("change_angle > 20", ADD, "5"));
        CustomWeighting.Config config = create(model, false);
        double[] expected = new double[edges.size()];
        for (int i = 0; i < expected.length; i++) expected[i] = config.getEdgeToPriorityMapping().get(edges.get(i), false);
        List<Thread> threads = new ArrayList<>();
        List<String> errors = Collections.synchronizedList(new ArrayList<>());
        for (int t = 0; t < 4; t++) {
            Thread thread = new Thread(() -> {
                for (int run = 0; run < 200; run++) {
                    com.graphhopper.routing.util.AllEdgesIterator tmp = graph.getAllEdges();
                    while (tmp.next())
                        if (config.getEdgeToPriorityMapping().get(tmp, false) != expected[tmp.getEdge()]) errors.add("edge " + tmp.getEdge());
                }
            });
            threads.add(thread);
            thread.start();
        }
        for (Thread thread : threads) thread.join();
        assertTrue(errors.isEmpty(), errors.toString());
    }

    private static com.graphhopper.util.JsonFeatureCollection createAreas() {
        Coordinate[] coordinates = {new Coordinate(10.2, 50.2), new Coordinate(10.8, 50.2), new Coordinate(10.8, 50.8),
                new Coordinate(10.2, 50.8), new Coordinate(10.2, 50.2)};
        com.graphhopper.util.JsonFeatureCollection areas = new com.graphhopper.util.JsonFeatureCollection();
        areas.getFeatures().add(new JsonFeature("area1", "Feature", null, new GeometryFactory().createPolygon(coordinates), new HashMap<>()));
        return areas;
    }
}
