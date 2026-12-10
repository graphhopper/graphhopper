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
package com.graphhopper.routing.util.parsers;

import com.graphhopper.reader.ReaderNode;
import com.graphhopper.reader.ReaderRelation;
import com.graphhopper.reader.ReaderWay;
import com.graphhopper.routing.ev.*;
import com.graphhopper.routing.util.EncodingManager;
import com.graphhopper.routing.util.OSMParsers;
import com.graphhopper.routing.util.PriorityCode;
import com.graphhopper.storage.IntsRef;
import com.graphhopper.util.PMap;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.graphhopper.routing.util.PriorityCode.*;
import static com.graphhopper.routing.util.parsers.ModeAccessTestUtil.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Peter Karich
 * @author ratrun
 */
public abstract class AbstractBikeTagParserTester {
    protected EncodingManager encodingManager;
    protected BikeAccessParser accessParser;
    protected BikeCommonAverageSpeedParser speedParser;
    protected BikeCommonPriorityParser priorityParser;
    protected OSMParsers osmParsers;
    protected DecimalEncodedValue priorityEnc;
    protected DecimalEncodedValue avgSpeedEnc;
    protected EnumEncodedValue<VehicleAccess> accessEnc;

    @BeforeEach
    public void setUp() {
        encodingManager = createEncodingManager();
        accessParser = createAccessParser(encodingManager, new PMap());
        speedParser = createAverageSpeedParser(encodingManager);
        priorityParser = createPriorityParser(encodingManager);
        osmParsers = new OSMParsers()
                .addRelationTagParser(relConfig -> new OSMBikeNetworkTagParser(encodingManager.getEnumEncodedValue(BikeNetwork.KEY, RouteNetwork.class), relConfig, "bicycle"))
                .addRelationTagParser(relConfig -> new OSMBikeNetworkTagParser(encodingManager.getEnumEncodedValue(MtbNetwork.KEY, RouteNetwork.class), relConfig, "mtb"))
                .addWayTagParser(new OSMSmoothnessParser(encodingManager.getEnumEncodedValue(Smoothness.KEY, Smoothness.class)))
                .addWayTagParser(accessParser).addWayTagParser(speedParser).addWayTagParser(priorityParser);
        priorityEnc = priorityParser.getPriorityEnc();
        avgSpeedEnc = speedParser.getAverageSpeedEnc();
        accessEnc = accessParser.getAccessEnc();
    }

    protected abstract EncodingManager createEncodingManager();

    protected abstract BikeAccessParser createAccessParser(EncodedValueLookup lookup, PMap pMap);

    protected abstract BikeCommonAverageSpeedParser createAverageSpeedParser(EncodedValueLookup lookup);

    protected abstract BikeCommonPriorityParser createPriorityParser(EncodedValueLookup lookup);

    protected void assertPriority(PriorityCode expectedPrio, ReaderWay way) {
        IntsRef relFlags = osmParsers.handleRelationTags(new ReaderRelation(0), osmParsers.createRelationFlags());
        ArrayEdgeIntAccess intAccess = ArrayEdgeIntAccess.createFromBytes(encodingManager.getBytesForFlags());
        int edgeId = 0;
        osmParsers.handleWayTags(edgeId, intAccess, way, relFlags);
        assertEquals(PriorityCode.getValue(expectedPrio.getValue()), priorityEnc.getDecimal(false, edgeId, intAccess), 0.01);
    }

    protected void assertPriorityAndSpeed(PriorityCode expectedPrio, double expectedSpeed, ReaderWay way) {
        assertPriorityAndSpeed(expectedPrio, expectedSpeed, way, new ReaderRelation(0));
    }

    protected void assertPriorityAndSpeed(PriorityCode expectedPrio, double expectedSpeed, ReaderWay way, ReaderRelation rel) {
        IntsRef relFlags = osmParsers.handleRelationTags(rel, osmParsers.createRelationFlags());
        ArrayEdgeIntAccess intAccess = ArrayEdgeIntAccess.createFromBytes(encodingManager.getBytesForFlags());
        int edgeId = 0;
        osmParsers.handleWayTags(edgeId, intAccess, way, relFlags);
        assertEquals(PriorityCode.getValue(expectedPrio.getValue()), priorityEnc.getDecimal(false, edgeId, intAccess), 0.01);
        assertEquals(expectedSpeed, avgSpeedEnc.getDecimal(false, edgeId, intAccess), 0.1);
        assertEquals(expectedSpeed, avgSpeedEnc.getDecimal(true, edgeId, intAccess), 0.1);
    }

    protected double getSpeedFromFlags(ReaderWay way) {
        IntsRef relFlags = osmParsers.createRelationFlags();
        ArrayEdgeIntAccess intAccess = ArrayEdgeIntAccess.createFromBytes(encodingManager.getBytesForFlags());
        int edgeId = 0;
        osmParsers.handleWayTags(edgeId, intAccess, way, relFlags);
        return avgSpeedEnc.getDecimal(false, edgeId, intAccess);
    }

    @Test
    public void testAccess() {
        ReaderWay way = new ReaderWay(1);

        way.setTag("highway", "motorway");
        assertEquals(VehicleAccess.NO, getAccess(accessParser, way, false));

        way.setTag("highway", "motorway");
        way.setTag("bicycle", "yes");
        assertTrue(canRide(way));

        way.setTag("highway", "footway");
        assertEquals(VehicleAccess.YES, getAccess(accessParser, way, false));

        // riding is forbidden, pushing is not assumed for an explicit tag
        way.setTag("bicycle", "no");
        assertEquals(VehicleAccess.NO, getAccess(accessParser, way, false));
        way.setTag("foot", "no");
        assertEquals(VehicleAccess.NO, getAccess(accessParser, way, false));
        way.removeTag("foot");

        way.setTag("highway", "footway");
        way.setTag("bicycle", "yes");
        assertTrue(canRide(way));

        way.setTag("highway", "pedestrian");
        way.setTag("bicycle", "no");
        assertEquals(VehicleAccess.NO, getAccess(accessParser, way, false));

        way.setTag("highway", "pedestrian");
        way.setTag("bicycle", "yes");
        assertTrue(canRide(way));

        way.setTag("bicycle", "yes");
        way.setTag("highway", "cycleway");
        assertTrue(canRide(way));

        way.clearTags();
        way.setTag("highway", "path");
        assertTrue(canRide(way));
        way.setTag("vehicle", "no");
        assertEquals(VehicleAccess.NO, getAccess(accessParser, way, false));
        way.setTag("bicycle", "no");
        assertEquals(VehicleAccess.NO, getAccess(accessParser, way, false));

        way.clearTags();
        way.setTag("highway", "path");
        assertTrue(canRide(way));
        way.setTag("access", "no");
        assertEquals(VehicleAccess.NO, getAccess(accessParser, way, false));
        way.setTag("bicycle", "no");
        assertEquals(VehicleAccess.NO, getAccess(accessParser, way, false));
        way.setTag("bicycle", "yes");
        assertTrue(canRide(way));

        way.setTag("highway", "path");
        way.setTag("bicycle", "yes");
        assertTrue(canRide(way));
        way.clearTags();

        way.setTag("highway", "track");
        way.setTag("bicycle", "yes");
        assertTrue(canRide(way));
        way.clearTags();

        way.setTag("highway", "track");
        assertTrue(canRide(way));

        way.setTag("mtb", "yes");
        assertTrue(canRide(way));

        way.clearTags();
        way.setTag("highway", "path");
        way.setTag("foot", "official");
        assertTrue(canRide(way));

        way.setTag("bicycle", "official");
        assertTrue(canRide(way));

        way.clearTags();
        way.setTag("highway", "service");
        way.setTag("access", "no");
        assertEquals(VehicleAccess.NO, getAccess(accessParser, way, false));

        way.clearTags();
        way.setTag("highway", "tertiary");
        way.setTag("motorroad", "yes");
        assertEquals(VehicleAccess.NO, getAccess(accessParser, way, false));

        way.clearTags();
        way.setTag("highway", "secondary");
        way.setTag("access", "no");
        assertEquals(VehicleAccess.NO, getAccess(accessParser, way, false));
        way.setTag("bicycle", "dismount");
        assertEquals(VehicleAccess.DISMOUNT, getAccess(accessParser, way, false));

        way.clearTags();
        way.setTag("highway", "secondary");
        way.setTag("vehicle", "no");
        assertEquals(VehicleAccess.NO, getAccess(accessParser, way, false));
        way.setTag("bicycle", "dismount");
        assertEquals(VehicleAccess.DISMOUNT, getAccess(accessParser, way, false));
        way.setTag("bicycle", "no");
        assertEquals(VehicleAccess.NO, getAccess(accessParser, way, false));

        way.clearTags();
        way.setTag("highway", "cycleway");
        way.setTag("cycleway", "track");
        way.setTag("railway", "abandoned");
        assertTrue(canRide(way));

        way.clearTags();
        way.setTag("highway", "platform");
        assertEquals(VehicleAccess.DISMOUNT, getAccess(accessParser, way, false));

        way.clearTags();
        way.setTag("highway", "platform");
        way.setTag("bicycle", "dismount");
        assertEquals(VehicleAccess.DISMOUNT, getAccess(accessParser, way, false));

        way.clearTags();
        way.setTag("highway", "platform");
        way.setTag("bicycle", "no");
        assertEquals(VehicleAccess.NO, getAccess(accessParser, way, false));

        way.clearTags();
        way.setTag("highway", "track");
        way.setTag("vehicle", "forestry");
        way.setTag("bicycle", "yes");
        assertTrue(canRide(way));
    }

    @Test
    public void testRelation() {
        ReaderWay way = new ReaderWay(1);

        way.setTag("highway", "track");
        way.setTag("bicycle", "yes");
        way.setTag("foot", "yes");
        way.setTag("motor_vehicle", "agricultural");
        way.setTag("surface", "gravel");
        way.setTag("tracktype", "grade3");

        ReaderRelation rel = new ReaderRelation(0);
        rel.setTag("type", "route");
        rel.setTag("network", "rcn");
        rel.setTag("route", "bicycle");

        ReaderRelation rel2 = new ReaderRelation(1);
        rel2.setTag("type", "route");
        rel2.setTag("network", "lcn");
        rel2.setTag("route", "bicycle");

        // two relation tags => we currently cannot store a list, so pick the lower ordinal 'regional'
        // Example https://www.openstreetmap.org/way/213492914 => two hike 84544, 2768803 and two bike relations 3162932, 5254650
        IntsRef relFlags = osmParsers.handleRelationTags(rel2, osmParsers.handleRelationTags(rel, osmParsers.createRelationFlags()));
        ArrayEdgeIntAccess intAccess = ArrayEdgeIntAccess.createFromBytes(encodingManager.getBytesForFlags());
        int edgeId = 0;
        osmParsers.handleWayTags(edgeId, intAccess, way, relFlags);
        EnumEncodedValue<RouteNetwork> enc = encodingManager.getEnumEncodedValue(RouteNetwork.key("bike"), RouteNetwork.class);
        assertEquals(RouteNetwork.REGIONAL, enc.getEnum(false, edgeId, intAccess));
    }

    @Test
    public void testTramStations() {
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "secondary");
        way.setTag("railway", "rail");
        assertTrue(canRide(way));

        way = new ReaderWay(1);
        way.setTag("highway", "secondary");
        way.setTag("railway", "station");
        assertTrue(canRide(way));

        way = new ReaderWay(1);
        way.setTag("highway", "secondary");
        way.setTag("railway", "station");
        way.setTag("bicycle", "yes");
        assertTrue(canRide(way));

        way.setTag("bicycle", "no");
        assertEquals(VehicleAccess.NO, getAccess(accessParser, way, false));

        way = new ReaderWay(1);
        way.setTag("railway", "platform");
        ArrayEdgeIntAccess intAccess = ArrayEdgeIntAccess.createFromBytes(encodingManager.getBytesForFlags());
        int edgeId = 0;
        accessParser.handleWayTags(edgeId, intAccess, way, null);
        speedParser.handleWayTags(edgeId, intAccess, way, null);
        assertEquals(4.0, avgSpeedEnc.getDecimal(false, edgeId, intAccess));
        assertEquals(VehicleAccess.DISMOUNT, accessEnc.getEnum(false, edgeId, intAccess));

        way = new ReaderWay(1);
        way.setTag("highway", "track");
        way.setTag("railway", "platform");
        accessParser.handleWayTags(edgeId, intAccess, way, null);
        assertEquals(VehicleAccess.DISMOUNT, accessEnc.getEnum(false, edgeId, intAccess));
        speedParser.handleWayTags(edgeId, intAccess, way, null);
        assertEquals(4, avgSpeedEnc.getDecimal(false, edgeId, intAccess));

        way = new ReaderWay(1);
        way.setTag("highway", "track");
        way.setTag("railway", "platform");
        way.setTag("bicycle", "no");

        intAccess = ArrayEdgeIntAccess.createFromBytes(encodingManager.getBytesForFlags());
        accessParser.handleWayTags(edgeId, intAccess, way, null);
        assertEquals(0.0, avgSpeedEnc.getDecimal(false, edgeId, intAccess));
        assertEquals(VehicleAccess.NO, accessEnc.getEnum(false, edgeId, intAccess));
    }

    @Test
    public void testAvoidTunnel() {
        ReaderWay osmWay = new ReaderWay(1);
        osmWay.setTag("highway", "residential");
        assertPriority(SLIGHT_PREFER, osmWay);

        osmWay.setTag("tunnel", "yes");
        assertPriority(UNCHANGED, osmWay);

        osmWay.setTag("highway", "secondary");
        osmWay.setTag("tunnel", "yes");
        assertPriority(AVOID_MORE, osmWay);

        osmWay.setTag("bicycle", "designated");
        assertPriority(PREFER, osmWay);
    }

    @Test
    public void testTram() {
        ReaderWay way = new ReaderWay(1);
        // very dangerous
        way.setTag("highway", "secondary");
        way.setTag("railway", "tram");
        assertPriority(AVOID_MORE, way);

        // should be safe now
        way.setTag("bicycle", "designated");
        assertPriority(PREFER, way);
    }

    @Test
    public void testService() {
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "service");
        assertPriorityAndSpeed(SLIGHT_PREFER, 18, way);

        way.setTag("service", "parking_aisle");
        assertPriorityAndSpeed(SLIGHT_AVOID, 8, way);
        way.setTag("bicycle", "designated");
        assertPriorityAndSpeed(VERY_NICE, 18, way);
    }

    @Test
    public void testSteps() {
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "steps");
        assertPriorityAndSpeed(BAD, 2, way);

        way.setTag("bicycle", "designated");
        assertPriorityAndSpeed(BAD, 2, way);
    }

    @Test
    public void testReduceToMaxSpeed() {
        ReaderWay way = new ReaderWay(12);
        way.setTag("maxspeed", "90");
        assertEquals(12, speedParser.applyMaxSpeed(way, 12, true), 1e-2);
    }

    @Test
    public void testCycleway() {
        ReaderWay osmWay = new ReaderWay(1);
        osmWay.setTag("highway", "cycleway");

        ArrayEdgeIntAccess intAccess = ArrayEdgeIntAccess.createFromBytes(encodingManager.getBytesForFlags());
        int edgeId = 0;
        priorityParser.handleWayTags(edgeId, intAccess, osmWay, null);
        assertEquals(PriorityCode.getValue(VERY_NICE.getValue()), priorityEnc.getDecimal(false, edgeId, intAccess), 1e-3);
    }

    @Test
    public void testLockedGate() {
        ReaderNode node = new ReaderNode(1, -1, -1);
        node.setTag("barrier", "gate");
        node.setTag("locked", "yes");
        assertTrue(isBarrier(accessParser, node));
        node.setTag("bicycle", "yes");
        assertFalse(isBarrier(accessParser, node));
    }

    @Test
    public void testNoBike() {
        ReaderNode node = new ReaderNode(1, -1, -1);
        node.setTag("bicycle", "no");
        assertEquals(VehicleAccess.NO, getBarrierAccess(accessParser, node));
        node.setTag("foot", "no");
        assertTrue(isBarrier(accessParser, node));
    }

    @Test
    public void testBarrierAccess() {
        // by default allow access through the gate for bike & foot!
        ReaderNode node = new ReaderNode(1, -1, -1);
        node.setTag("barrier", "gate");
        // no barrier!
        assertFalse(isBarrier(accessParser, node));

        node.setTag("bicycle", "yes");
        // no barrier!
        assertFalse(isBarrier(accessParser, node));

        node = new ReaderNode(1, -1, -1);
        node.setTag("barrier", "gate");
        node.setTag("access", "no");
        // barrier!
        assertTrue(isBarrier(accessParser, node));

        node = new ReaderNode(1, -1, -1);
        node.setTag("barrier", "gate");
        node.setTag("access", "yes");
        node.setTag("bicycle", "no");
        assertEquals(VehicleAccess.NO, getBarrierAccess(accessParser, node));

        node = new ReaderNode(1, -1, -1);
        node.setTag("barrier", "gate");
        node.setTag("access", "no");
        node.setTag("foot", "yes");
        assertEquals(VehicleAccess.NO, getBarrierAccess(accessParser, node));

        node = new ReaderNode(1, -1, -1);
        node.setTag("barrier", "gate");
        node.setTag("access", "no");
        node.setTag("bicycle", "yes");
        // no barrier!
        assertFalse(isBarrier(accessParser, node));

        // the bike can be pushed or carried through walking barriers
        for (String barrier : List.of("kissing_gate", "stile", "turnstile")) {
            node = new ReaderNode(1, -1, -1);
            node.setTag("barrier", barrier);
            assertFalse(isBarrier(accessParser, node), barrier);
            node.setTag("bicycle", "no");
            assertEquals(VehicleAccess.NO, getBarrierAccess(accessParser, node), barrier);
        }

        node = new ReaderNode(1, -1, -1);
        node.setTag("barrier", "cattle_grid");
        assertFalse(isBarrier(accessParser, node));
    }

    @Test
    public void testFerries() {
        ReaderWay way = new ReaderWay(1);

        way.clearTags();
        way.setTag("route", "ferry");
        assertTrue(canRide(way));
        way.setTag("bicycle", "no");
        assertEquals(VehicleAccess.NO, getAccess(accessParser, way, false));

        way.clearTags();
        way.setTag("route", "ferry");
        way.setTag("foot", "yes");
        assertEquals(VehicleAccess.NO, getAccess(accessParser, way, false));

        // #1122
        way.clearTags();
        way.setTag("route", "ferry");
        // the more specific key decides, like for the other modes
        way.setTag("bicycle", "yes");
        way.setTag("access", "private");
        assertTrue(canRide(way));

        // #1562, test if ferry route with bicycle
        way.clearTags();
        way.setTag("route", "ferry");
        way.setTag("bicycle", "designated");
        assertTrue(canRide(way));

        way.setTag("bicycle", "official");
        assertTrue(canRide(way));

        way.setTag("bicycle", "permissive");
        assertTrue(canRide(way));

        way.setTag("foot", "yes");
        assertTrue(canRide(way));

        way.setTag("bicycle", "no");
        assertEquals(VehicleAccess.NO, getAccess(accessParser, way, false));

        way.setTag("bicycle", "designated");
        way.setTag("access", "private");
        assertTrue(canRide(way));
    }

    @Test
    void testPrivate() {
        // defaults: block private
        BikeAccessParser bike = createAccessParser(encodingManager, new PMap());
        ReaderNode node = new ReaderNode(1, 1, 1);
        node.setTag("access", "private");
        assertTrue(isBarrier(bike, node));

        // unblock private
        bike = createAccessParser(encodingManager, new PMap("block_private=false"));
        assertFalse(isBarrier(bike, node));
    }

    @Test
    public void testOneway() {
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "tertiary");
        assertAccess(way, true, true);

        way.setTag("oneway", "yes");
        assertAccess(way, true, false);

        way.clearTags();
        way.setTag("highway", "tertiary");
        way.setTag("oneway:bicycle", "yes");
        assertAccess(way, true, false);

        way.clearTags();
        way.setTag("highway", "tertiary");
        way.setTag("oneway", "yes");
        way.setTag("oneway:bicycle", "no");
        assertAccess(way, true, true);

        way.clearTags();
        way.setTag("highway", "tertiary");
        way.setTag("oneway", "yes");
        way.setTag("oneway:bicycle", "-1");
        assertAccess(way, false, true);

        way.clearTags();
        way.setTag("highway", "tertiary");
        way.setTag("oneway", "yes");
        way.setTag("cycleway:right:oneway", "no");
        assertAccess(way, true, true);

        way.clearTags();
        way.setTag("highway", "tertiary");
        way.setTag("oneway", "yes");
        way.setTag("cycleway:right:oneway", "-1");
        assertAccess(way, true, true);

        way.clearTags();
        way.setTag("highway", "tertiary");
        assertAccess(way, true, true);

        way.clearTags();
        way.setTag("highway", "tertiary");
        way.setTag("vehicle:forward", "no");
        assertAccess(way, false, true);

        way.clearTags();
        way.setTag("highway", "tertiary");
        way.setTag("bicycle:forward", "no");
        assertAccess(way, false, true);

        way.clearTags();
        way.setTag("highway", "tertiary");
        way.setTag("vehicle:backward", "no");
        assertAccess(way, true, false);

        way.clearTags();
        way.setTag("highway", "tertiary");
        way.setTag("motor_vehicle:backward", "no");
        assertAccess(way, true, true);

        way.clearTags();
        way.setTag("highway", "tertiary");
        way.setTag("oneway", "yes");
        way.setTag("bicycle:backward", "no");
        assertAccess(way, true, false);

        way.setTag("bicycle:backward", "yes");
        assertAccess(way, true, true);

        way.clearTags();
        way.setTag("highway", "residential");
        way.setTag("oneway", "yes");
        way.setTag("bicycle:backward", "yes");
        assertAccess(way, true, true);

        way.clearTags();
        way.setTag("highway", "residential");
        way.setTag("oneway", "-1");
        way.setTag("bicycle:forward", "yes");
        assertAccess(way, true, true);

        way.clearTags();
        way.setTag("highway", "tertiary");
        way.setTag("bicycle:forward", "use_sidepath");
        assertEquals(VehicleAccess.USE_SIDEPATH, getAccess(accessParser, way, false));
        assertEquals(VehicleAccess.YES, getAccess(accessParser, way, true));

        // a lane against the oneway
        for (String[] lane : List.of(new String[]{"bicycle", "opposite_lane"}, new String[]{"lanes:bicycle:backward", "1"},
                new String[]{"bicycle:lanes:backward", "designated"})) {
            way.clearTags();
            way.setTag("highway", "residential");
            way.setTag("oneway", "yes");
            way.setTag(lane[0], lane[1]);
            assertAccess(way, true, true);
        }
        way.removeTag("bicycle:lanes:backward");
        way.setTag("lanes:bicycle:backward", "0");
        assertAccess(way, true, false);

        way.clearTags();
        way.setTag("highway", "tertiary");
        way.setTag("oneway", "yes");
        way.setTag("cycleway", "opposite");
        assertAccess(way, true, true);

        way.clearTags();
        way.setTag("highway", "residential");
        way.setTag("oneway", "yes");
        way.setTag("cycleway:left", "opposite_lane");
        assertAccess(way, true, true);

        way.clearTags();
        way.setTag("highway", "secondary");
        way.setTag("cycleway:left:oneway", "-1");
        way.setTag("cycleway:both", "track");
        assertAccess(way, true, true);

        way.clearTags();
        way.setTag("highway", "secondary");
        way.setTag("oneway", "yes");
        way.setTag("cycleway:both", "no");
        assertAccess(way, true, false);

        // cycleways on both sides of a oneway road go with the traffic unless cycleway:*:oneway or oneway:bicycle say otherwise, see #3416
        way.clearTags();
        way.setTag("highway", "secondary");
        way.setTag("oneway", "yes");
        way.setTag("cycleway:both", "lane");
        // this tagging combination does not appear often in the field without an additional oneway:bicycle=no, see #3418.
        assertAccess(way, true, false);
        way.setTag("cycleway:both", "separate");
        assertAccess(way, true, false);
    }

    @Test
    public void testOnewayIssue3162() {
        ReaderWay way = new ReaderWay(1);
        way.clearTags();
        way.setTag("highway", "secondary");
        // default for left hand traffic, see https://wiki.openstreetmap.org/wiki/Key:cycleway:right:oneway
        way.setTag("cycleway:left:oneway" , "yes");
        way.setTag("cycleway:right:oneway", "-1");
        assertAccess(way, true, true);
        // default for right hand traffic, see https://wiki.openstreetmap.org/wiki/Key:cycleway:right:oneway
        way.setTag("cycleway:left:oneway","-1");
        way.setTag("cycleway:right:oneway", "yes");
        assertAccess(way, true, true);
        // other cases identified in #3162:
        way.setTag("cycleway:left:oneway","1");
        way.setTag("cycleway:right:oneway","-1");
        assertAccess(way, true, true);
        way.setTag("cycleway:left:oneway","no");
        way.setTag("cycleway:right:oneway", "yes");
        assertAccess(way, true, true);
        way.setTag("cycleway:left:oneway","no");
        way.setTag("cycleway:right:oneway" ,"1");
        assertAccess(way, true, true);
        way.setTag("cycleway:left:oneway","no");
        way.setTag("cycleway:right:oneway" ,"-1");
        assertAccess(way, true, true);
        way.setTag("cycleway:left:oneway","yes");
        way.setTag("cycleway:right:oneway","no");
        assertAccess(way, true, true);
        way.setTag("cycleway:left:oneway","-1");
        way.setTag("cycleway:right:oneway","no");
        assertAccess(way, true, true);
        // most likely a tagging error, allowing both directions:
        way.setTag("cycleway:left:oneway","-1");
        way.setTag("cycleway:right:oneway","-1");
        assertAccess(way, true, true);
    }

    @Test
    public void testCyclewayOnewayDoesNotImplyCarriagewayOneway() {
        // OSM way 1425755347 (Bergmannstraße, Berlin): a bidirectional residential street
        // (no oneway=*) with a one-way cycle facility on the right. cycleway:right:oneway=yes
        // describes the cycleway, not the carriageway — bikes must remain bidirectional.
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "residential");
        way.setTag("cycleway:left", "no");
        way.setTag("cycleway:right", "crossing");
        way.setTag("cycleway:right:oneway", "yes");
        assertAccess(way, true, true);

        way.clearTags();
        way.setTag("highway", "residential");
        way.setTag("cycleway:left:oneway", "yes");
        assertAccess(way, true, true);
    }

    // false if riding is restricted, i.e. also if the bike can be pushed (DISMOUNT)
    protected boolean canRide(ReaderWay way) {
        VehicleAccess access = getAccess(accessParser, way, false);
        return access != VehicleAccess.NO && access != VehicleAccess.DISMOUNT;
    }

    private void assertAccess(ReaderWay way, boolean fwd, boolean bwd) {
        EdgeIntAccess edgeIntAccess = new ArrayEdgeIntAccess(1);
        int edge = 0;
        IntsRef relationFlags = new IntsRef(1);
        accessParser.handleWayTags(edge, edgeIntAccess, way, relationFlags);
        // against a oneway the bike is pushed
        assertEquals(fwd ? VehicleAccess.YES : VehicleAccess.DISMOUNT, accessEnc.getEnum(false, edge, edgeIntAccess));
        assertEquals(bwd ? VehicleAccess.YES : VehicleAccess.DISMOUNT, accessEnc.getEnum(true, edge, edgeIntAccess));
    }
}
