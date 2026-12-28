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

import com.graphhopper.routing.ev.*;
import com.graphhopper.routing.util.EncodingManager;
import com.graphhopper.search.KVStorage;
import com.graphhopper.storage.BaseGraph;
import com.graphhopper.util.CustomModel;
import com.graphhopper.util.EdgeIteratorState;
import com.graphhopper.util.JsonFeature;
import com.graphhopper.util.JsonFeatureCollection;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;

import java.util.*;

import static com.graphhopper.util.Parameters.Details.STREET_NAME;

import static com.graphhopper.json.Statement.*;
import static com.graphhopper.json.Statement.Op.*;
import static com.graphhopper.routing.ev.RoadClass.*;
import static com.graphhopper.routing.weighting.custom.CustomModelParser.findVariablesForEncodedValuesString;
import static com.graphhopper.routing.weighting.custom.CustomModelParser.parseExpressions;
import static org.junit.jupiter.api.Assertions.*;

class CustomModelParserTest {
    BaseGraph graph;
    EncodingManager encodingManager;
    EnumEncodedValue<RoadClass> roadClassEnc;
    EnumEncodedValue<VehicleAccess> accessEnc;
    DecimalEncodedValue avgSpeedEnc;
    EnumEncodedValue<Country> countryEnc;
    EnumEncodedValue<State> stateEnc;
    double maxSpeed;

    public enum MyBus {
        MISSING, YES, DESIGNATED, DESTINATION, NO
    }

    @BeforeEach
    void setup() {
        accessEnc = VehicleAccess.create("car");
        avgSpeedEnc = VehicleSpeed.create("car", 5, 5, false);
        countryEnc = Country.create();
        stateEnc = State.create();
        encodingManager = new EncodingManager.Builder().add(accessEnc).add(avgSpeedEnc).add(new EnumEncodedValue<>("bus", MyBus.class))
                .add(stateEnc).add(countryEnc).add(MaxSpeed.create()).add(Surface.create()).add(RoadClass.create()).add(RoadEnvironment.create()).build();
        graph = new BaseGraph.Builder(encodingManager).create();
        roadClassEnc = encodingManager.getEnumEncodedValue(RoadClass.KEY, RoadClass.class);
        maxSpeed = 140;
    }

    @Test
    void booleanAccessHint() {
        EncodingManager em = new EncodingManager.Builder().add(VehicleAccess.create("car")).add(VehicleAccess.create("bike"))
                .add(VehicleAccess.create("hgv")).build();
        for (String condition : List.of("!car_access", "car_access && true", "car_access == false"))
            assertTrue(compileError(em, condition).contains("use e.g. car_access == NO instead of !car_access"), condition);
        for (String condition : List.of("bike_road_access == MISSING", "hgv_road_access == OTHER"))
            assertTrue(compileError(em, condition).contains("MISSING, OTHER and DISCOURAGED do not exist"), condition);
        assertFalse(compileError(em, "car_access == Yes").contains("Note that"));
    }

    private static String compileError(EncodingManager em, String condition) {
        CustomModel model = new CustomModel().addToPriority(If(condition, MULTIPLY, "0.5")).addToSpeed(If("true", LIMIT, "50"));
        return assertThrows(IllegalArgumentException.class, () -> CustomModelParser.createWeightingConfig(model, em)).getMessage();
    }

    @Test
    void setPriorityForRoadClass() {
        CustomModel customModel = new CustomModel();
        customModel.addToPriority(If("road_class == PRIMARY", MULTIPLY, "0.5"));
        customModel.addToSpeed(If("true", LIMIT, "100"));
        CustomWeighting.EdgeToDoubleMapping priorityMapping = CustomModelParser.createWeightingConfig(customModel, encodingManager).getEdgeToPriorityMapping();

        BaseGraph graph = new BaseGraph.Builder(encodingManager).create();
        EdgeIteratorState edge1 = graph.edge(0, 1).setDistance(100).set(roadClassEnc, RoadClass.PRIMARY);
        EdgeIteratorState edge2 = graph.edge(1, 2).setDistance(100).set(roadClassEnc, RoadClass.SECONDARY);

        assertEquals(0.5, priorityMapping.get(edge1, false), 1.e-6);
        assertEquals(1.0, priorityMapping.get(edge2, false), 1.e-6);
    }

    @Test
    void multiLineCondition() {
        CustomModel customModel = new CustomModel();
        customModel.addToPriority(If("road_class ==\nPRIMARY ||\n\troad_class == SECONDARY", MULTIPLY, "0.5"));
        customModel.addToSpeed(If("true", LIMIT, "100"));
        CustomWeighting.EdgeToDoubleMapping priorityMapping = CustomModelParser.createWeightingConfig(customModel, encodingManager).getEdgeToPriorityMapping();

        EdgeIteratorState edge1 = graph.edge(0, 1).setDistance(100).set(roadClassEnc, RoadClass.PRIMARY);
        EdgeIteratorState edge2 = graph.edge(1, 2).setDistance(100).set(roadClassEnc, RoadClass.SECONDARY);
        EdgeIteratorState edge3 = graph.edge(2, 3).setDistance(100).set(roadClassEnc, RoadClass.TERTIARY);
        assertEquals(0.5, priorityMapping.get(edge1, false), 1.e-6);
        assertEquals(0.5, priorityMapping.get(edge2, false), 1.e-6);
        assertEquals(1.0, priorityMapping.get(edge3, false), 1.e-6);
    }

    @Test
    void testPriority() {
        EdgeIteratorState primary = graph.edge(0, 1).setDistance(10).
                set(roadClassEnc, PRIMARY).set(avgSpeedEnc, 80).set(accessEnc, VehicleAccess.YES, VehicleAccess.YES);
        EdgeIteratorState secondary = graph.edge(1, 2).setDistance(10).
                set(roadClassEnc, SECONDARY).set(avgSpeedEnc, 70).set(accessEnc, VehicleAccess.YES, VehicleAccess.YES);
        EdgeIteratorState tertiary = graph.edge(1, 2).setDistance(10).
                set(roadClassEnc, TERTIARY).set(avgSpeedEnc, 70).set(accessEnc, VehicleAccess.YES, VehicleAccess.YES);

        CustomModel customModel = new CustomModel();
        customModel.addToPriority(If("road_class == PRIMARY", MULTIPLY, "0.5"));
        customModel.addToPriority(ElseIf("road_class == SECONDARY", MULTIPLY, "0.7"));
        customModel.addToPriority(Else(MULTIPLY, "0.9"));
        customModel.addToPriority(If("road_environment != FERRY", MULTIPLY, "0.8"));
        customModel.addToSpeed(If("true", LIMIT, "100"));
        CustomWeighting.EdgeToDoubleMapping priorityMapping = CustomModelParser.createWeightingConfig(customModel, encodingManager).getEdgeToPriorityMapping();

        assertEquals(0.5 * 0.8, priorityMapping.get(primary, false), 0.01);
        assertEquals(0.7 * 0.8, priorityMapping.get(secondary, false), 0.01);
        assertEquals(0.9 * 0.8, priorityMapping.get(tertiary, false), 0.01);

        // force integer value
        customModel = new CustomModel();
        customModel.addToPriority(If("road_class == PRIMARY", MULTIPLY, "1"));
        customModel.addToPriority(If("road_class == SECONDARY", MULTIPLY, "0.9"));
        customModel.addToSpeed(If("true", LIMIT, "100"));
        priorityMapping = CustomModelParser.createWeightingConfig(customModel, encodingManager).getEdgeToPriorityMapping();
        assertEquals(1, priorityMapping.get(primary, false), 0.01);
        assertEquals(0.9, priorityMapping.get(secondary, false), 0.01);
    }

    @Test
    public void testCountry() {
        EdgeIteratorState usRoad = graph.edge(0, 1).setDistance(10).
                set(roadClassEnc, PRIMARY).set(avgSpeedEnc, 80).set(accessEnc, VehicleAccess.YES, VehicleAccess.YES).
                set(countryEnc, Country.USA).set(stateEnc, State.US_AK);
        EdgeIteratorState us2Road = graph.edge(0, 1).setDistance(10).
                set(roadClassEnc, PRIMARY).set(avgSpeedEnc, 80).set(accessEnc, VehicleAccess.YES, VehicleAccess.YES).
                set(countryEnc, Country.USA);
        EdgeIteratorState deRoad = graph.edge(1, 2).setDistance(10).
                set(roadClassEnc, PRIMARY).set(avgSpeedEnc, 70).set(accessEnc, VehicleAccess.YES, VehicleAccess.YES).
                set(countryEnc, Country.DEU);

        CustomModel customModel = new CustomModel();
        customModel.addToPriority(If("country == USA", MULTIPLY, "0.5"));
        customModel.addToPriority(If("country == USA && state == US_AK", MULTIPLY, "0.6"));
        customModel.addToPriority(If("country == DEU", MULTIPLY, "0.8"));
        customModel.addToSpeed(If("true", LIMIT, "100"));
        CustomWeighting.EdgeToDoubleMapping priorityMapping = CustomModelParser.createWeightingConfig(customModel, encodingManager).getEdgeToPriorityMapping();

        assertEquals(0.6 * 0.5, priorityMapping.get(usRoad, false), 0.01);
        assertEquals(0.5, priorityMapping.get(us2Road, false), 0.01);
        assertEquals(0.8, priorityMapping.get(deRoad, false), 0.01);
    }

    @Test
    public void testBrackets() {
        EdgeIteratorState primary = graph.edge(0, 1).setDistance(10).set(accessEnc, VehicleAccess.YES, VehicleAccess.YES).
                set(roadClassEnc, PRIMARY).set(avgSpeedEnc, 80);
        EdgeIteratorState secondary = graph.edge(0, 1).setDistance(10).set(accessEnc, VehicleAccess.YES, VehicleAccess.YES).
                set(roadClassEnc, SECONDARY).set(avgSpeedEnc, 40);

        CustomModel customModel = new CustomModel();
        customModel.addToPriority(If("(road_class == PRIMARY || car_access != NO) && car_average_speed > 50", MULTIPLY, "0.9"));
        customModel.addToSpeed(If("true", LIMIT, "100"));
        CustomWeighting.Config parameters = CustomModelParser.createWeightingConfig(customModel, encodingManager);
        assertEquals(0.9, parameters.getEdgeToPriorityMapping().get(primary, false), 0.01);
        assertEquals(1, parameters.getEdgeToPriorityMapping().get(secondary, false), 0.01);
    }

    @Test
    public void testSpeedFactorAndPriorityAndMaxSpeed() {
        EdgeIteratorState primary = graph.edge(0, 1).setDistance(10).
                set(roadClassEnc, PRIMARY).set(avgSpeedEnc, 80).set(accessEnc, VehicleAccess.YES, VehicleAccess.YES);
        EdgeIteratorState secondary = graph.edge(1, 2).setDistance(10).
                set(roadClassEnc, SECONDARY).set(avgSpeedEnc, 70).set(accessEnc, VehicleAccess.YES, VehicleAccess.YES);

        CustomModel customModel = new CustomModel();
        customModel.addToPriority(If("road_class == PRIMARY", MULTIPLY, "0.9"));
        customModel.addToSpeed(If("true", LIMIT, avgSpeedEnc.getName()));
        customModel.addToSpeed(If("road_class == PRIMARY", MULTIPLY, "0.8"));
        CustomWeighting.Config parameters = CustomModelParser.createWeightingConfig(customModel, encodingManager);
        assertEquals(0.9, parameters.getEdgeToPriorityMapping().get(primary, false), 0.01);
        assertEquals(64, parameters.getEdgeToSpeedMapping().get(primary, false), 0.01);

        assertEquals(1, parameters.getEdgeToPriorityMapping().get(secondary, false), 0.01);
        assertEquals(70, parameters.getEdgeToSpeedMapping().get(secondary, false), 0.01);

        customModel.addToSpeed(If("road_class != PRIMARY", LIMIT, "50"));
        CustomWeighting.EdgeToDoubleMapping speedMapping = CustomModelParser.createWeightingConfig(customModel, encodingManager).getEdgeToSpeedMapping();
        assertEquals(64, speedMapping.get(primary, false), 0.01);
        assertEquals(50, speedMapping.get(secondary, false), 0.01);
    }

    @Test
    void testIllegalOrder() {
        CustomModel customModel = new CustomModel();
        customModel.addToPriority(Else(MULTIPLY, "0.9"));
        customModel.addToPriority(If("road_environment != FERRY", MULTIPLY, "0.8"));
        assertThrows(IllegalArgumentException.class, () -> CustomModelParser.createWeightingConfig(customModel, encodingManager));

        CustomModel customModel2 = new CustomModel();
        customModel2.addToPriority(ElseIf("road_environment != FERRY", MULTIPLY, "0.9"));
        customModel2.addToPriority(If("road_class != PRIMARY", MULTIPLY, "0.8"));
        assertThrows(IllegalArgumentException.class, () -> CustomModelParser.createWeightingConfig(customModel2, encodingManager));
    }

    @Test
    public void multipleAreas() {
        CustomModel customModel = new CustomModel();
        JsonFeatureCollection areas = new JsonFeatureCollection();
        Coordinate[] area_1_coordinates = new Coordinate[]{
                new Coordinate(48.019324184801185, 11.28021240234375),
                new Coordinate(48.019324184801185, 11.53564453125),
                new Coordinate(48.11843396091691, 11.53564453125),
                new Coordinate(48.11843396091691, 11.28021240234375),
                new Coordinate(48.019324184801185, 11.28021240234375),
        };
        Coordinate[] area_2_coordinates = new Coordinate[]{
                new Coordinate(48.15509285476017, 11.53289794921875),
                new Coordinate(48.15509285476017, 11.8212890625),
                new Coordinate(48.281365151571755, 11.8212890625),
                new Coordinate(48.281365151571755, 11.53289794921875),
                new Coordinate(48.15509285476017, 11.53289794921875),
        };
        areas.getFeatures().add(new JsonFeature("area_1",
                "Feature",
                null,
                new GeometryFactory().createPolygon(area_1_coordinates),
                new HashMap<>()));
        areas.getFeatures().add(new JsonFeature("area_2",
                "Feature",
                null,
                new GeometryFactory().createPolygon(area_2_coordinates),
                new HashMap<>()));
        customModel.setAreas(areas);

        customModel.addToSpeed(If("true", LIMIT, avgSpeedEnc.getName()));
        customModel.addToSpeed(If("in_area_1", LIMIT, "100"));
        customModel.addToSpeed(If("!in_area_2", LIMIT, "25"));
        customModel.addToSpeed(Else(LIMIT, "15"));

        // No exception is thrown during createWeightingConfig
        assertAll(() -> CustomModelParser.createWeightingConfig(customModel, encodingManager));

        CustomModel customModel2 = new CustomModel();
        customModel2.setAreas(areas);

        customModel2.addToSpeed(If("true", LIMIT, avgSpeedEnc.getName()));
        customModel2.addToSpeed(If("in_area_1", LIMIT, "100"));
        customModel2.addToSpeed(If("in_area_2", LIMIT, "25"));
        customModel2.addToSpeed(If("in_area_3", LIMIT, "150"));
        customModel2.addToSpeed(Else(LIMIT, "15"));

        assertThrows(IllegalArgumentException.class, () -> CustomModelParser.createWeightingConfig(customModel2, encodingManager));
    }

    @Test
    public void parseValue() {
        DecimalEncodedValue maxSpeedEnc = encodingManager.getDecimalEncodedValue(MaxSpeed.KEY);
        EdgeIteratorState maxLower = graph.edge(0, 1).setDistance(10).
                set(maxSpeedEnc, 60).set(avgSpeedEnc, 70).set(accessEnc, VehicleAccess.YES, VehicleAccess.YES);
        EdgeIteratorState maxSame = graph.edge(1, 2).setDistance(10).
                set(maxSpeedEnc, 70).set(avgSpeedEnc, 70).set(accessEnc, VehicleAccess.YES, VehicleAccess.YES);

        CustomModel customModel = new CustomModel();
        customModel.addToSpeed(If("true", LIMIT, avgSpeedEnc.getName()));
        customModel.addToSpeed(If("true", LIMIT, "max_speed * 1.1"));
        CustomWeighting.EdgeToDoubleMapping speedMapping = CustomModelParser.createWeightingConfig(customModel, encodingManager).
                getEdgeToSpeedMapping();
        assertEquals(70.0, speedMapping.get(maxSame, false), 0.01);
        assertEquals(66.0, speedMapping.get(maxLower, false), 0.01);
    }

    @Test
    public void parseBlock() {
        DecimalEncodedValue maxSpeedEnc = encodingManager.getDecimalEncodedValue(MaxSpeed.KEY);
        EdgeIteratorState edge60 = graph.edge(0, 1).setDistance(10).
                set(maxSpeedEnc, 60).set(avgSpeedEnc, 70).set(accessEnc, VehicleAccess.YES, VehicleAccess.YES);
        EdgeIteratorState edge70 = graph.edge(1, 2).setDistance(10).
                set(maxSpeedEnc, 70).set(avgSpeedEnc, 70).set(accessEnc, VehicleAccess.YES, VehicleAccess.YES);

        CustomModel customModel = new CustomModel();
        customModel.addToSpeed(If("true", LIMIT, "200"));
        customModel.addToSpeed(If("max_speed > 65", List.of(If("true", LIMIT, "65"))));
        CustomWeighting.EdgeToDoubleMapping speedMapping = CustomModelParser.createWeightingConfig(customModel, encodingManager).
                getEdgeToSpeedMapping();
        assertEquals(65.0, speedMapping.get(edge70, false), 0.01);
        assertEquals(200.0, speedMapping.get(edge60, false), 0.01);
    }

    @Test
    public void parseValueWithError() {
        CustomModel customModel1 = new CustomModel();
        customModel1.addToSpeed(If("true", LIMIT, "unknown"));

        IllegalArgumentException ret = assertThrows(IllegalArgumentException.class,
                () -> CustomModelParser.createWeightingConfig(customModel1, encodingManager));
        assertEquals("Cannot compile expression: 'unknown' not available", ret.getMessage());

        CustomModel customModel3 = new CustomModel();
        customModel3.addToSpeed(If("true", LIMIT, avgSpeedEnc.getName()));
        customModel3.addToSpeed(If("road_class == PRIMARY", MULTIPLY, "0.5"));
        customModel3.addToSpeed(Else(MULTIPLY, "road_class"));
        ret = assertThrows(IllegalArgumentException.class,
                () -> CustomModelParser.createWeightingConfig(customModel3, encodingManager));
        assertTrue(ret.getMessage().contains("Binary numeric promotion not possible on types \"double\" and \"com.graphhopper.routing.ev.RoadClass\""), ret.getMessage());
    }

    @Test
    public void parseConditionWithError() {
        NameValidator validVariable = s -> encodingManager.hasEncodedValue(s);

        // existing encoded value but not added
        IllegalArgumentException ret = assertThrows(IllegalArgumentException.class,
                () -> parseExpressions(new StringBuilder(),
                        validVariable, "[HERE]", new HashSet<>(),
                        Arrays.asList(If("max_weight > 10", MULTIPLY, "0")), Map.of(), s -> "", encodingManager, "")
        );
        assertTrue(ret.getMessage().startsWith("[HERE] invalid condition \"max_weight > 10\": 'max_weight' not available"), ret.getMessage());

        // invalid variable or constant (NameValidator returns false)
        ret = assertThrows(IllegalArgumentException.class,
                () -> parseExpressions(new StringBuilder(),
                        validVariable, "[HERE]", new HashSet<>(),
                        Arrays.asList(If("country == GERMANY", MULTIPLY, "0")), Map.of(), s -> "", encodingManager, ""));
        assertTrue(ret.getMessage().startsWith("[HERE] invalid condition \"country == GERMANY\": 'GERMANY' not available"), ret.getMessage());

        // not whitelisted method
        ret = assertThrows(IllegalArgumentException.class,
                () -> parseExpressions(new StringBuilder(),
                        validVariable, "[HERE]", new HashSet<>(),
                        Arrays.asList(If("edge.fetchWayGeometry().size() > 2", MULTIPLY, "0")), Map.of(), s -> "", encodingManager, ""));
        assertTrue(ret.getMessage().startsWith("[HERE] invalid condition \"edge.fetchWayGeometry().size() > 2\": size is an illegal method"), ret.getMessage());
    }

    @Test
    public void testStatements() {
        CustomModel customModel = new CustomModel();
        customModel.addToPriority(If("true", MULTIPLY, "0.5"));
        customModel.addToPriority(Else(LIMIT, "0.7"));
        customModel.addToSpeed(If("true", LIMIT, "100"));
        Exception ret = assertThrows(IllegalArgumentException.class,
                () -> CustomModelParser.createWeightingConfig(customModel, encodingManager));
        assertTrue(ret.getMessage().contains("Only one statement allowed for an unconditional statement"), ret.getMessage());
    }

    @Test
    void testBackwardFunction() {
        CustomModel customModel = new CustomModel();
        customModel.addToPriority(If("backward_car_access != car_access", MULTIPLY, "0.5"));
        customModel.addToSpeed(If("true", LIMIT, "100"));
        CustomWeighting.EdgeToDoubleMapping priorityMapping = CustomModelParser.createWeightingConfig(customModel, encodingManager).
                getEdgeToPriorityMapping();

        BaseGraph graph = new BaseGraph.Builder(encodingManager).create();
        EdgeIteratorState edge1 = graph.edge(0, 1).setDistance(100).set(accessEnc, VehicleAccess.YES, VehicleAccess.NO);
        EdgeIteratorState edge2 = graph.edge(1, 2).setDistance(100).set(accessEnc, VehicleAccess.YES, VehicleAccess.YES);

        assertEquals(0.5, priorityMapping.get(edge1, false), 1.e-6);
        assertEquals(1.0, priorityMapping.get(edge2, false), 1.e-6);
    }

    @Test
    void testTurnPenalty() {
        CustomModel customModel = new CustomModel();
        customModel.addToSpeed(If("true", LIMIT, "100"));
        customModel.addToTurnPenalty(If("prev_road_class != PRIMARY && road_class == PRIMARY", ADD, "100"));
        CustomWeighting.TurnPenaltyMapping turnPenaltyMapping = CustomModelParser.createWeightingConfig(customModel, encodingManager).
                getTurnPenaltyMapping();

        BaseGraph graph = new BaseGraph.Builder(encodingManager).create();
        EdgeIteratorState edge1 = graph.edge(0, 1).setDistance(100).set(roadClassEnc, SECONDARY);
        EdgeIteratorState edge2 = graph.edge(1, 2).setDistance(100).set(roadClassEnc, PRIMARY);
        EdgeIteratorState edge3 = graph.edge(2, 3).setDistance(100).set(roadClassEnc, PRIMARY);

        assertEquals(100, turnPenaltyMapping.get(graph, graph.getEdgeAccess(), edge1.getEdge(), 1, edge2.getEdge()));
        assertEquals(0, turnPenaltyMapping.get(graph, graph.getEdgeAccess(), edge2.getEdge(), 2, edge3.getEdge()));
    }

    @Test
    void testBooleanTurnPenalty() {
        CustomModel customModel = new CustomModel();
        customModel.addToSpeed(If("true", LIMIT, "100"));
        customModel.addToTurnPenalty(If("prev_car_access == NO || car_access == NO", ADD, "100"));
        CustomWeighting.TurnPenaltyMapping turnPenaltyMapping = CustomModelParser.createWeightingConfig(customModel, encodingManager).
                getTurnPenaltyMapping();

        BaseGraph graph = new BaseGraph.Builder(encodingManager).create();
        EdgeIteratorState edge1 = graph.edge(0, 1).setDistance(100).set(accessEnc, VehicleAccess.YES, VehicleAccess.YES);
        EdgeIteratorState edge2 = graph.edge(1, 2).setDistance(100).set(accessEnc, VehicleAccess.YES, VehicleAccess.YES);
        EdgeIteratorState edge3 = graph.edge(2, 3).setDistance(100).set(accessEnc, VehicleAccess.NO, VehicleAccess.NO);

        assertEquals(0, turnPenaltyMapping.get(graph, graph.getEdgeAccess(), edge1.getEdge(), 1, edge2.getEdge()));
        assertEquals(100, turnPenaltyMapping.get(graph, graph.getEdgeAccess(), edge2.getEdge(), 2, edge3.getEdge()));
    }

    @Test
    void testDirectionalBooleanTurnPenalty() {
        CustomModel customModel = new CustomModel();
        customModel.addToSpeed(If("true", LIMIT, "100"));
        // penalize entering an edge we can't traverse in our direction of travel
        customModel.addToTurnPenalty(If("car_access == NO", ADD, "100"));
        CustomWeighting.TurnPenaltyMapping turnPenaltyMapping = CustomModelParser.createWeightingConfig(customModel, encodingManager).
                getTurnPenaltyMapping();

        BaseGraph graph = new BaseGraph.Builder(encodingManager).create();
        EdgeIteratorState edge1 = graph.edge(0, 1).setDistance(100).set(accessEnc, VehicleAccess.YES, VehicleAccess.YES);
        // edge2 stored 1->2: accessible in the forward (1->2) direction only
        EdgeIteratorState edge2 = graph.edge(1, 2).setDistance(100).set(accessEnc, VehicleAccess.YES, VehicleAccess.NO);

        // Turn at node 1: we go 0 -> 1 (edge1) -> 2 (edge2, forward direction).
        // edge2 is accessible in that direction, so no penalty should apply.
        assertEquals(0, turnPenaltyMapping.get(graph, graph.getEdgeAccess(), edge1.getEdge(), 1, edge2.getEdge()));
    }

    @Test
    void testStreetNameTurnPenalty() {
        CustomModel customModel = new CustomModel();
        customModel.addToSpeed(If("true", LIMIT, "100"));
        customModel.addToTurnPenalty(If("prev_street_name.equals(street_name)", ADD, "100"));
        CustomWeighting.TurnPenaltyMapping turnPenaltyMapping = CustomModelParser.createWeightingConfig(customModel, encodingManager).
                getTurnPenaltyMapping();

        BaseGraph graph = new BaseGraph.Builder(encodingManager).create();
        EdgeIteratorState edge1 = graph.edge(0, 1).setDistance(100).setKeyValues(Map.of(STREET_NAME, new KVStorage.KValue("Main St")));
        EdgeIteratorState edge2 = graph.edge(1, 2).setDistance(100).setKeyValues(Map.of(STREET_NAME, new KVStorage.KValue("Main St")));
        EdgeIteratorState edge3 = graph.edge(2, 3).setDistance(100).setKeyValues(Map.of(STREET_NAME, new KVStorage.KValue("Oak Ave")));

        assertEquals(100, turnPenaltyMapping.get(graph, graph.getEdgeAccess(), edge1.getEdge(), 1, edge2.getEdge()));
        assertEquals(0, turnPenaltyMapping.get(graph, graph.getEdgeAccess(), edge2.getEdge(), 2, edge3.getEdge()));
    }

    @Test
    public void findVariablesForEncodedValueString() {
        CustomModel customModel = new CustomModel();
        customModel.addToPriority(If("foot_access == NO && (hike_rating < 4 || road_access == PRIVATE)", MULTIPLY, "0"));
        //, {"if": "true", "multiply_by": foot_priority}, {"if": "foot_network == INTERNATIONAL || foot_network == NATIONAL", "multiply_by": 1.7}, {"else_if": "foot_network == REGIONAL || foot_network == LOCAL", "multiply_by": 1.5}]|areas=[]|turnCostsConfig=transportationMode=null, restrictions=false, uTurnCosts=-1
        List<String> variables = findVariablesForEncodedValuesString(customModel, s -> new DefaultImportRegistry().createImportUnit(s) != null, s -> "");
        assertEquals(List.of("foot_access", "hike_rating", "road_access"), variables);
    }
}
