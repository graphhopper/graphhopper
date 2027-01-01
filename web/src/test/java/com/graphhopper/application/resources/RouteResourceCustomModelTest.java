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

package com.graphhopper.application.resources;

import com.fasterxml.jackson.databind.JsonNode;
import com.graphhopper.application.GraphHopperApplication;
import com.graphhopper.application.GraphHopperServerConfiguration;
import com.graphhopper.application.util.GraphHopperServerTestConfiguration;
import com.graphhopper.config.CHProfile;
import com.graphhopper.config.Profile;
import com.graphhopper.resources.InfoResource;
import com.graphhopper.routing.TestProfiles;
import com.graphhopper.util.BodyAndStatus;
import com.graphhopper.util.Helper;
import com.graphhopper.util.TurnCostsConfig;
import io.dropwizard.testing.junit5.DropwizardAppExtension;
import io.dropwizard.testing.junit5.DropwizardExtensionsSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.File;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static com.graphhopper.application.resources.Util.postWithStatus;
import static com.graphhopper.application.util.TestUtils.clientTarget;
import static com.graphhopper.json.Statement.ElseIf;
import static com.graphhopper.json.Statement.If;
import static com.graphhopper.json.Statement.Op.*;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(DropwizardExtensionsSupport.class)
public class RouteResourceCustomModelTest {

    private static final String DIR = "./target/north-bayreuth-gh/";
    private static final DropwizardAppExtension<GraphHopperServerConfiguration> app = new DropwizardAppExtension<>(GraphHopperApplication.class, createConfig());

    private static GraphHopperServerConfiguration createConfig() {
        GraphHopperServerConfiguration config = new GraphHopperServerTestConfiguration();
        config.getGraphHopperConfiguration().
                putObject("prepare.min_network_size", 200).
                putObject("datareader.file", "../core/files/north-bayreuth.osm.gz").
                putObject("graph.location", DIR).
                putObject("graph.elevation.provider", "srtm").
                putObject("graph.elevation.clear", true).
                putObject("graph.elevation.cache_dir", "../core/files/").
                putObject("custom_areas.directory", "./src/test/resources/com/graphhopper/application/resources/areas").
                putObject("import.osm.ignored_highways", "").
                putObject("routing.custom_model.max_set_size", 2).
                putObject("graph.encoded_values", "car_access, car_average_speed, road_access, max_speed, " +
                        "bike_access, bike_priority, bike_average_speed, bike_road_access, bike_network, " +
                        "foot_access, foot_priority, foot_average_speed, foot_road_access, " +
                        "max_height, max_weight, max_width, hazmat, toll, surface, track_type, hgv, " +
                        "average_slope, max_slope, bus_access, road_class, get_off_bike, roundabout, " +
                        "country, orientation, mtb_rating, hike_rating, road_environment,ferry_speed, barrier, osm_way_id").
                setProfiles(List.of(
                        TestProfiles.constantSpeed("roads", 120),
                        new Profile("car").setCustomModel(TestProfiles.accessAndSpeed("unused", "car").
                                getCustomModel().setDistanceInfluence(70d)),
                        new Profile("car_tc_left").setCustomModel(TestProfiles.accessAndSpeed("car_tc_left", "car").
                                        getCustomModel().setDistanceInfluence(70d).
                                        addToTurnPenalty(If("change_angle <= -25 && change_angle > -80", ADD, "100")).
                                        addToTurnPenalty(ElseIf("change_angle <= -80 && change_angle >= -180", ADD, "100"))).
                                setTurnCostsConfig(new TurnCostsConfig(List.of("motor_vehicle"))),
                        new Profile("car_closed_ways").setCustomModel(TestProfiles.accessAndSpeed("unused", "car").getCustomModel().
                                setDistanceInfluence(70d).setParameter("closed_ways", List.of())
                                .addToPriority(If("p_closed_ways.contains(osm_way_id)", MULTIPLY, "0"))),
                        // the server-side sets are larger than routing.custom_model.max_set_size
                        new Profile("car_server_sets").setCustomModel(TestProfiles.accessAndSpeed("unused", "car").getCustomModel().
                                setDistanceInfluence(70d).setParameter("closed_ways", List.of(1, 2, 3)).setParameter("more_ways", List.of(4, 5, 6))
                                .addToPriority(If("p_closed_ways.contains(osm_way_id) || p_more_ways.contains(osm_way_id)", MULTIPLY, "0"))),
                        new Profile("car_with_area").setCustomModel(TestProfiles.accessAndSpeed("unused", "car").
                                getCustomModel().addToPriority(If("in_external_area52", MULTIPLY, "0.05"))),
                        TestProfiles.accessSpeedAndPriority("bike"),
                        new Profile("bus").setCustomModel(null).putHint("custom_model_files", List.of("bus.json")),
                        new Profile("cargo_bike").setCustomModel(null).putHint("custom_model_files", List.of("cargo_bike.json")),
                        new Profile("json_bike").setCustomModel(null).putHint("custom_model_files", List.of("bike.json", "bike_elevation.json")),
                        TestProfiles.accessSpeedAndPriority("foot_profile", "foot"),
                        new Profile("car_no_unclassified").setCustomModel(TestProfiles.accessAndSpeed("unused", "car").getCustomModel().
                                addToPriority(If("road_class == UNCLASSIFIED", LIMIT, "0")).
                                addToPriority(If("road_class == TRACK && (track_type == GRADE4 || track_type == GRADE5)", MULTIPLY, "0"))),
                        new Profile("custom_bike").
                                setCustomModel(TestProfiles.accessSpeedAndPriority("unused", "bike").getCustomModel().
                                        addToSpeed(If("road_class == PRIMARY", LIMIT, "28")).
                                        addToPriority(If("max_width < 1.2", MULTIPLY, "0"))),
                        new Profile("custom_bike2").setCustomModel(
                                TestProfiles.accessSpeedAndPriority("unused", "bike").getCustomModel().setDistanceInfluence(70d).
                                        addToPriority(If("road_class == TERTIARY || road_class == TRACK", MULTIPLY, "0"))),
                        new Profile("custom_bike3").setCustomModel(TestProfiles.accessSpeedAndPriority("unused", "bike").getCustomModel().
                                addToSpeed(If("road_class == TERTIARY || road_class == TRACK", MULTIPLY, "10")).
                                addToSpeed(If("true", LIMIT, "40")))
                )).
                setCHProfiles(Arrays.asList(new CHProfile("bus"), new CHProfile("car_no_unclassified")));
        return config;
    }

    @BeforeAll
    @AfterAll
    public static void cleanUp() {
        Helper.removeDir(new File(DIR));
    }

    @Test
    public void testInfoParameters() {
        InfoResource.Info info = clientTarget(app, "/info").request().get(InfoResource.Info.class);
        InfoResource.Info.ProfileData cargoBike = info.profiles.stream().filter(p -> p.name.equals("cargo_bike")).findFirst().orElseThrow();
        assertEquals(Map.of("vehicle_height", Map.of("value", 2.3, "min", 0.0),
                "vehicle_width", Map.of("value", 1.2, "min", 0.0),
                "vehicle_max_speed", Map.of("value", 25.0, "min", 5.0, "max", 35.0)), cargoBike.parameters);
        InfoResource.Info.ProfileData car = info.profiles.stream().filter(p -> p.name.equals("car")).findFirst().orElseThrow();
        assertNull(car.parameters);
        InfoResource.Info.ProfileData closedWays = info.profiles.stream().filter(p -> p.name.equals("car_closed_ways")).findFirst().orElseThrow();
        assertEquals(Map.of("closed_ways", Map.of("value", List.of())), closedWays.parameters);
    }

    @Test
    public void testSetParameter() {
        String body = "{\"points\": [[11.58199, 50.0141], [11.5865, 50.0095]], \"profile\": \"car_closed_ways\", \"ch.disable\": true, " +
                "\"details\": [\"osm_way_id\"], \"custom_model\": {\"parameters\": {\"closed_ways\": []}}}";
        JsonNode path = getPath(body);
        assertEquals(661, path.get("distance").asDouble(), 10);
        JsonNode wayIds = path.get("details").get("osm_way_id");
        long closedWay = wayIds.get(wayIds.size() / 2).get(2).asLong();

        // closing a way of the route leads to a detour without it
        JsonNode detour = getPath(body.replace("[]", "[" + closedWay + "]"));
        assertTrue(detour.get("distance").asDouble() > 700, detour.toString());
        detour.get("details").get("osm_way_id").forEach(detail -> assertNotEquals(closedWay, detail.get(2).asLong()));

        // limited via routing.custom_model.max_set_size
        assertMessageStartsWith(query(body.replace("[]", "[1, 2, 3]"), 400), "the sets of a custom model in a request must not have more than 2 members in total, but had: 3");
        assertMessageStartsWith(query(body.replace("[]", "5"), 400), "parameter 'closed_ways' must have the same type");
        assertMessageStartsWith(query(body.replace("[]", "[1.5]"), 400), "parameter 'closed_ways': a set must contain whole numbers");
        // like for the other parameter errors while reading the JSON, but a JSON error without such a message is unchanged
        assertMessageStartsWith(query(body.replace("[]", "{\"value\": 1, \"min\": \"a\"}"), 400), "parameter 'closed_ways': 'min' must be a number");
        assertMessageStartsWith(query(body.replace("[[11.58199, 50.0141], [11.5865, 50.0095]]", "\"abc\""), 400), "Unable to process JSON");
    }

    @Test
    public void testSetParameterLimit() {
        // routing.custom_model.max_set_size is 2: exactly at the limit is fine
        String body = "{\"points\": [[11.58199, 50.0141], [11.5865, 50.0095]], \"profile\": \"car_closed_ways\", \"ch.disable\": true, " +
                "\"custom_model\": {\"parameters\": {\"closed_ways\": [1, 2]}}}";
        assertEquals(661, getPath(body).get("distance").asDouble(), 10);
        // duplicates are removed before counting
        assertEquals(661, getPath(body.replace("[1, 2]", "[1, 2, 2]")).get("distance").asDouble(), 10);

        // the server-side sets are not limited, also when the request overrides another set
        String serverSets = "{\"points\": [[11.58199, 50.0141], [11.5865, 50.0095]], \"profile\": \"car_server_sets\", \"ch.disable\": true}";
        assertEquals(661, getPath(serverSets).get("distance").asDouble(), 10);
        String bothSets = "{\"points\": [[11.58199, 50.0141], [11.5865, 50.0095]], \"profile\": \"car_server_sets\", \"ch.disable\": true, " +
                "\"custom_model\": {\"parameters\": {\"more_ways\": [7]}}}";
        assertEquals(661, getPath(bothSets).get("distance").asDouble(), 10);

        // the sets of a request are counted together
        assertEquals(661, getPath(bothSets.replace("{\"more_ways\": [7]}", "{\"closed_ways\": [1], \"more_ways\": [7]}")).get("distance").asDouble(), 10);
        assertMessageStartsWith(query(bothSets.replace("{\"more_ways\": [7]}", "{\"closed_ways\": [1, 2], \"more_ways\": [7]}"), 400),
                "the sets of a custom model in a request must not have more than 2 members in total, but had: 3");
    }

    @Test
    public void testBlockAreaNotAllowed() {
        String body = "{\"points\": [[11.58199, 50.0141], [11.5865, 50.0095]], \"profile\": \"car\", \"block_area\": \"abc\", \"ch.disable\": true}";
        JsonNode jsonNode = query(body, 400);
        assertMessageStartsWith(jsonNode, "The `block_area` parameter is no longer supported. Use a custom model with `areas` instead.");
    }

    @Test
    public void testBus() {
        // the bus profile is a custom profile and we can use its CH preparation as long as we do not add a custom model
        String body = "{\"points\": [[11.58199, 50.0141], [11.5865, 50.0095]], \"profile\": \"bus\"}";
        JsonNode path = getPath(body);
        assertEquals(611, path.get("distance").asDouble(), 10);
        assertEquals(27_000, path.get("time").asLong(), 1_000);
    }

    @Test
    public void testRoads() {
        String body = "{\"points\": [[11.58199, 50.0141], [11.5865, 50.0095]], \"profile\": \"roads\", \"ch.disable\": true, " +
                "\"custom_model\": {" +
                "  \"speed\": [" +
                "    { \"if\": \"road_class == PRIMARY\", \"multiply_by\": 0.9 }, " +
                "    { \"if\": \"true\", \"limit_to\": 120 }" +
                "  ]" +
                "}}";
        JsonNode path = getPath(body);
        assertEquals(path.get("distance").asDouble(), 660, 10);
        assertEquals(path.get("time").asLong(), 20_000, 1_000);
    }

    @Test
    public void testBlock() {
        String body = "{\"points\": [[11.58199, 50.0141], [11.5865, 50.0095]], \"profile\": \"roads\", \"ch.disable\": true, " +
                "\"custom_model\": {" +
                "  \"speed\": [" +
                "    { \"if\": \"country == DEU\"," +
                "      \"do\": [" +
                "         { \"if\": \"road_class == PRIMARY\", \"multiply_by\": 0.9 }, " +
                "         { \"if\": \"true\", \"limit_to\": 105 }" +
                "      ]" +
                "    }, " +
                "    { \"else_if\": \"country == FRA\"," +
                "      \"do\": [" +
                "         { \"if\": \"road_class == PRIMARY\", \"multiply_by\": 0.8 }, " +
                "         { \"else\": \"\", \"limit_to\": 110 }" +
                "      ]" +
                "    }, " +
                "    { \"else\": \"\"," +
                "      \"do\": [" +
                "         { \"if\": \"road_class == PRIMARY\", \"multiply_by\": 0.7 }, " +
                "         { \"if\": \"true\", \"limit_to\": 115 }" +
                "      ]" +
                "    }" +
                "  ]" +
                "}}";
        JsonNode path = getPath(body);
        assertEquals(660, path.get("distance").asDouble(), 10);
        assertEquals(22_680, path.get("time").asLong(), 1_000);

        body = "{\"points\": [[11.58199, 50.0141], [11.5865, 50.0095]], \"profile\": \"roads\", \"ch.disable\": true, " +
                "\"custom_model\": {\n" +
                "  \"speed\": [\n" +
                "    {\n" +
                "      \"if\": \"false\",\n" +
                "      \"limit_to\": \"20\"\n" +
                "    },\n" +
                "    {\n" +
                "      \"else\": \"\",\n" +
                "      \"do\": [\n" +
                "        {\n" +
                "          \"if\": \"true\",\n" +
                "          \"limit_to\": 255\n" +
                "        }\n" +
                "      ]\n" +
                "    }\n" +
                "  ]\n" +
                "}\n}";
        path = getPath(body);
        assertEquals(660, path.get("distance").asDouble(), 10);
        assertEquals(19800, path.get("time").asLong(), 1_000);
    }

    @Test
    public void testMissingProfile() {
        String body = "{\"points\": [[11.58199, 50.0141], [11.5865, 50.0095]], \"custom_model\": {}, \"ch.disable\": true}";
        JsonNode jsonNode = query(body, 400);
        assertMessageStartsWith(jsonNode, "The 'profile' parameter is required when you use the `custom_model` parameter");
    }

    @Test
    public void testUnknownProfile() {
        String body = "{\"points\": [[11.58199, 50.0141], [11.5865, 50.0095]], \"profile\": \"unknown\", \"custom_model\": {}, \"ch.disable\": true}";
        JsonNode jsonNode = query(body, 400);
        assertMessageStartsWith(jsonNode, "The requested profile 'unknown' does not exist.\nAvailable profiles: ");
    }

    @Test
    public void testVehicleAndWeightingNotAllowed() {
        String body = "{\"points\": [[11.58199, 50.0141], [11.5865, 50.0095]], \"profile\": \"truck\",\"custom_model\": {}, \"ch.disable\": true, \"vehicle\": \"truck\"}";
        JsonNode jsonNode = query(body, 400);
        assertEquals("The 'vehicle' parameter is no longer supported. You used 'vehicle=truck'", jsonNode.get("message").asText());

        body = "{\"points\": [[11.58199, 50.0141], [11.5865, 50.0095]], \"profile\": \"truck\",\"custom_model\": {}, \"ch.disable\": true, \"weighting\": \"custom\"}";
        jsonNode = query(body, 400);
        assertEquals("The 'weighting' parameter is no longer supported. You used 'weighting=custom'", jsonNode.get("message").asText());
    }

    @ParameterizedTest
    @CsvSource(value = {"0.05,3093", "0.5,1498"})
    public void testAvoidArea(double priority, double expectedDistance) {
        String bodyFragment = "\"points\": [[11.58199, 50.0141], [11.5865, 50.0095]], \"profile\": \"car\", \"ch.disable\": true";
        JsonNode path = getPath("{" + bodyFragment + ", \"custom_model\": {}}");
        assertEquals(path.get("distance").asDouble(), 661, 10);

        // 'blocking' the area either leads to a route that still crosses it (but on a faster road) or to a road
        // going all the way around it depending on the priority, see #2021
        String body = "{" + bodyFragment + ", \"custom_model\": {" +
                "\"priority\":[{" +
                // a faster road (see #2021)? or maybe do both?
                "   \"if\": \"in_custom1\"," +
                "   \"multiply_by\": " + priority +
                "}], " +
                "\"areas\":{" +
                "  \"custom1\":{" +
                "    \"type\": \"Feature\"," +
                "    \"geometry\": { \"type\": \"Polygon\", \"coordinates\": [[[11.5818,50.0126], [11.5818,50.0119], [11.5861,50.0119], [11.5861,50.0126], [11.5818,50.0126]]] }" +
                "   }" +
                "}}" +
                "}";
        path = getPath(body);
        assertEquals(expectedDistance, path.get("distance").asDouble(), 10);
    }

    @Test
    public void testAvoidArea() {
        JsonNode path = getPath("{\"points\": [[11.58199, 50.0141], [11.5865, 50.0095]], \"profile\": \"car_with_area\", \"ch.disable\": true, \"custom_model\": {}}");
        assertEquals(path.get("distance").asDouble(), 3093, 10);
    }

    @Test
    public void testCargoBike() {
        String body = "{\"points\": [[11.58199, 50.0141], [11.5865, 50.0095]], \"profile\": \"bike\", \"custom_model\": {}, \"ch.disable\": true}";
        JsonNode path = getPath(body);
        assertEquals(path.get("distance").asDouble(), 661, 5);

        body = "{\"points\": [[11.58199, 50.0141], [11.5865, 50.0095]], \"profile\": \"cargo_bike\", \"custom_model\": {}, \"ch.disable\": true}";
        path = getPath(body);
        assertEquals(path.get("distance").asDouble(), 1007, 5);

        // a request can override a parameter value within its range, but only the value
        body = "{\"points\": [[11.58199, 50.0141], [11.5865, 50.0095]], \"profile\": \"cargo_bike\", \"custom_model\": {\"parameters\": {\"vehicle_max_speed\": 20}}, \"ch.disable\": true}";
        JsonNode path2 = getPath(body);
        assertEquals(path.get("distance").asDouble(), path2.get("distance").asDouble(), 1);
        assertTrue(path2.get("time").asLong() > path.get("time").asLong());
        assertMessageStartsWith(query(body.replace(": 20", ": 50"), 400), "parameter 'vehicle_max_speed': value 50");
        assertMessageStartsWith(query(body.replace("max_speed", "maxspeed"), 400), "parameter 'vehicle_maxspeed' is not defined");
    }

    @Test
    public void testJsonBike() {
        String jsonQuery = "{\"points\": [[11.58199, 50.0141], [11.5865, 50.0095]]," +
                " \"profile\": \"json_bike\", \"ch.disable\": true }";
        JsonNode path = getPath(jsonQuery);
        assertEquals(660, path.get("distance").asDouble(), 10);

        // check reverse oneway is allowed for short distances
        jsonQuery = "{\"points\": [[11.545768,50.020137], [11.545728,50.020115]]," +
                " \"profile\": \"json_bike\", \"ch.disable\": true }";
        path = getPath(jsonQuery);
        assertEquals(4, path.get("distance").asDouble(), 1);
    }

    @Test
    public void testBikeWithPriority() {
        String coords = " \"points\": [[11.539421, 50.018274], [11.593966, 50.007739]],";
        String jsonQuery = "{" +
                coords +
                " \"profile\": \"bike\"," +
                " \"ch.disable\": true" +
                "}";
        JsonNode path = getPath(jsonQuery);
        double expectedDistance = path.get("distance").asDouble();
        assertEquals(4833, expectedDistance, 10);
    }

    @Test
    public void customBikeShouldBeLikeJsonBike() {
        String jsonQuery = "{" +
                " \"points\": [[11.58199, 50.0141], [11.5865, 50.0095]]," +
                " \"profile\": \"custom_bike\"," +
                " \"custom_model\": {}," +
                " \"ch.disable\": true" +
                "}";
        JsonNode path = getPath(jsonQuery);
        assertEquals(path.get("distance").asDouble(), 660, 10);
    }

    @Test
    public void testSubnetworkRemovalPerProfile() {
        // none-CH
        String body = "{\"points\": [[11.556416,50.007739], [11.528864,50.021638]]," +
                " \"profile\": \"car_no_unclassified\"," +
                " \"ch.disable\": true" +
                "}";
        JsonNode path = getPath(body);
        assertEquals(8772, path.get("distance").asDouble(), 10);

        // CH
        body = "{\"points\": [[11.556416,50.007739], [11.528864,50.021638]]," +
                " \"profile\": \"car_no_unclassified\"" +
                "}";
        path = getPath(body);
        assertEquals(8772, path.get("distance").asDouble(), 10);

        // different profile
        body = "{\"points\": [[11.494446, 50.027814], [11.511483, 49.987628]]," +
                " \"profile\": \"custom_bike2\"," +
                " \"ch.disable\": true" +
                "}";
        path = getPath(body);
        assertEquals(5542, path.get("distance").asDouble(), 10);
    }

    @Test
    public void customBikeWithHighSpeed() {
        // encoder.getMaxSpeed is 30km/h and limit_to statement is 40km/h in server-side custom model
        // since #2335 do no longer throw exception in case too high limit_to is used
        String jsonQuery = "{" +
                " \"points\": [[11.58199, 50.0141], [11.5865, 50.0095]]," +
                " \"profile\": \"custom_bike3\"," +
                " \"custom_model\": { " +
                "   \"speed\": [{" +
                "       \"if\": \"true\", \"limit_to\": 55" +
                "     }] " +
                " }," +
                " \"ch.disable\": true" +
                "}";

        JsonNode path = getPath(jsonQuery);
        assertEquals(660, path.get("distance").asDouble(), 10);
        assertEquals(69, path.get("time").asLong() / 1000, 1);

        // now limit_to increases time
        jsonQuery = "{" +
                " \"points\": [[11.58199, 50.0141], [11.5865, 50.0095]]," +
                " \"profile\": \"custom_bike3\"," +
                " \"custom_model\": { " +
                "   \"speed\": [{" +
                "      \"if\": \"true\", \"limit_to\": 35" +
                "   }] " +
                " }," +
                " \"ch.disable\": true" +
                "}";
        path = getPath(jsonQuery);
        assertEquals(660, path.get("distance").asDouble(), 10);
        assertEquals(77, path.get("time").asLong() / 1000, 1);
    }

    @Test
    public void testHgv() {
        String body = "{\"points\": [[11.603998, 50.014554], [11.594095, 50.023334]], \"profile\": \"roads\", \"ch.disable\":true," +
                "\"custom_model\": {" +
                "   \"speed\": [{\"if\":\"true\", \"limit_to\":\"car_average_speed * 0.9\"}], \n" +
                "   \"priority\": [{\"if\": \"car_access == false || hgv == NO || max_width < 3 || max_height < 4\", \"multiply_by\": \"0\"}]}}";
        JsonNode path = getPath(body);
        assertEquals(7350, path.get("distance").asDouble(), 10);
        assertEquals(952 * 1000, path.get("time").asLong(), 1_000);
    }

    @Test
    public void testTurnCosts() {
        String body = "{\"points\": [[11.508198,50.015441], [11.505063,50.01737]], \"profile\": \"car_tc_left\", \"ch.disable\":true }";
        JsonNode path = getPath(body);
        assertEquals(1083, path.get("distance").asDouble(), 10);
    }

    @Test
    public void testTurnCostsAlternativeBug() {
        String body = "{\"points\": [[11.503027,49.987546], [11.503149,49.986786]], \"profile\": \"car_tc_left\", \"ch.disable\":true}";
        JsonNode path = getPath(body);
        assertEquals(545, path.get("distance").asDouble(), 10);

        body = "{\"points\": [[11.503027,49.987546], [11.503149,49.986786]], \"profile\": \"car_tc_left\", \"ch.disable\":true," +
                "\"algorithm\":\"alternative_route\"}";
        JsonNode json = query(body, 200);
        assertFalse(json.get("info").has("errors"));

        assertEquals(1, json.get("paths").size());
        assertEquals(545, json.get("paths").get(0).get("distance").asDouble(), 10);
    }

    private void assertMessageStartsWith(JsonNode jsonNode, String message) {
        assertNotNull(jsonNode.get("message"));
        assertTrue(jsonNode.get("message").asText().startsWith(message), "Expected error message to start with:\n" +
                message + "\nbut got:\n" + jsonNode.get("message").asText());
    }

    JsonNode getPath(String body) {
        JsonNode json = query(body, 200);
        assertFalse(json.get("info").has("errors"));
        return json.get("paths").get(0);
    }

    JsonNode query(String body, int code) {
        BodyAndStatus response = postWithStatus(clientTarget(app, "/route"), body);
        JsonNode json = response.getBody();
        assertEquals(code, response.getStatus(), json.toPrettyString());
        return json;
    }
}
