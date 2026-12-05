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
import com.graphhopper.reader.ReaderWay;
import com.graphhopper.routing.ev.*;
import com.graphhopper.routing.util.AccessFilter;
import com.graphhopper.routing.util.EncodingManager;
import com.graphhopper.routing.util.PriorityCode;
import com.graphhopper.storage.BaseGraph;
import com.graphhopper.util.EdgeExplorer;
import com.graphhopper.util.EdgeIteratorState;
import com.graphhopper.util.GHUtility;
import com.graphhopper.util.PMap;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static com.graphhopper.routing.util.parsers.FootAverageSpeedParser.MEAN_SPEED;
import static com.graphhopper.routing.util.parsers.ModeAccessTestUtil.*;
import static com.graphhopper.routing.util.parsers.FootAverageSpeedParser.SLOW_SPEED;
import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Peter Karich
 */
public class FootTagParserTest {
    private final EnumEncodedValue<VehicleAccess> footAccessEnc = VehicleAccess.create("foot");
    private final DecimalEncodedValue footAvgSpeedEnc = VehicleSpeed.create("foot", 4, 1, false);
    private final DecimalEncodedValue footPriorityEnc = VehiclePriority.create("foot", 4, PriorityCode.getFactor(1), false);
    private final EnumEncodedValue<VehicleAccess> bikeAccessEnc = VehicleAccess.create("bike");
    private final DecimalEncodedValue bikeAvgSpeedEnc = VehicleSpeed.create("bike", 4, 2, false);
    private final EnumEncodedValue<VehicleAccess> carAccessEnc = VehicleAccess.create("car");
    private final DecimalEncodedValue carAvSpeedEnc = VehicleSpeed.create("car", 5, 5, false);
    private final EncodingManager encodingManager = EncodingManager.start()
            .add(footAccessEnc).add(footAvgSpeedEnc).add(footPriorityEnc).add(RouteNetwork.create(FootNetwork.KEY))
            .add(bikeAccessEnc).add(bikeAvgSpeedEnc).add(RouteNetwork.create(BikeNetwork.KEY))
            .add(carAccessEnc).add(carAvSpeedEnc)
            .add(FerrySpeed.create()).add(Roundabout.create())
            .build();
    private final ModeAccessParser accessParser = ModeAccessParser.createFoot(encodingManager, new PMap());
    private final ModeAccessParser allowPrivateAccessParser = ModeAccessParser.createFoot(encodingManager, new PMap("block_private=false"));
    private final FootAverageSpeedParser speedParser = new FootAverageSpeedParser(encodingManager);
    private final FootPriorityParser prioParser = new FootPriorityParser(encodingManager);

    @Test
    public void testGetSpeed() {
        EdgeIntAccess edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(encodingManager.getBytesForFlags());
        int edgeId = 0;
        footAccessEnc.setEnum(false, edgeId, edgeIntAccess, VehicleAccess.YES);
        footAccessEnc.setEnum(true, edgeId, edgeIntAccess, VehicleAccess.YES);
        footAvgSpeedEnc.setDecimal(false, edgeId, edgeIntAccess, 10);
        assertEquals(10, footAvgSpeedEnc.getDecimal(false, edgeId, edgeIntAccess), 1e-1);
    }

    @Test
    public void testSteps() {
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "service");
        EdgeIntAccess edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(encodingManager.getBytesForFlags());
        int edgeId = 0;
        speedParser.handleWayTags(edgeId, edgeIntAccess, way);
        assertEquals(MEAN_SPEED, footAvgSpeedEnc.getDecimal(false, edgeId, edgeIntAccess), 1e-1);

        way.setTag("highway", "steps");
        edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(encodingManager.getBytesForFlags());
        speedParser.handleWayTags(edgeId, edgeIntAccess, way);
        assertTrue(MEAN_SPEED > footAvgSpeedEnc.getDecimal(false, edgeId, edgeIntAccess));
    }

    @Test
    public void testCombined() {
        BaseGraph g = new BaseGraph.Builder(encodingManager).create();
        EdgeIteratorState edge = g.edge(0, 1);
        edge.set(footAvgSpeedEnc, 10.0).set(footAccessEnc, VehicleAccess.YES, VehicleAccess.YES);
        edge.set(carAvSpeedEnc, 100.0).set(carAccessEnc, VehicleAccess.YES, VehicleAccess.NO);

        assertEquals(10, edge.get(footAvgSpeedEnc), 1e-1);
        assertTrue(edge.get(footAccessEnc) != VehicleAccess.NO);
        assertTrue(edge.getReverse(footAccessEnc) != VehicleAccess.NO);

        assertEquals(100, edge.get(carAvSpeedEnc), 1e-1);
        assertTrue(edge.get(carAccessEnc) != VehicleAccess.NO);
        assertFalse(edge.getReverse(carAccessEnc) != VehicleAccess.NO);

        EdgeIntAccess edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(encodingManager.getBytesForFlags());
        int edgeId = 0;
        footAvgSpeedEnc.setDecimal(false, edgeId, edgeIntAccess, 10);
        footAccessEnc.setEnum(false, edgeId, edgeIntAccess, VehicleAccess.YES);
        footAccessEnc.setEnum(true, edgeId, edgeIntAccess, VehicleAccess.YES);
        assertEquals(0, carAvSpeedEnc.getDecimal(false, edgeId, edgeIntAccess), 1e-1);
    }

    @Test
    public void testGraph() {
        BaseGraph g = new BaseGraph.Builder(encodingManager).create();
        g.edge(0, 1).setDistance(10).set(footAvgSpeedEnc, 10.0).set(footAccessEnc, VehicleAccess.YES, VehicleAccess.YES);
        g.edge(0, 2).setDistance(10).set(footAvgSpeedEnc, 5.0).set(footAccessEnc, VehicleAccess.YES, VehicleAccess.YES);
        g.edge(1, 3).setDistance(10).set(footAvgSpeedEnc, 10.0).set(footAccessEnc, VehicleAccess.YES, VehicleAccess.YES);
        EdgeExplorer out = g.createEdgeExplorer(edge -> edge.get(footAccessEnc) != VehicleAccess.NO);
        assertEquals(GHUtility.asSet(1, 2), GHUtility.getNeighbors(out.setBaseNode(0)));
        assertEquals(GHUtility.asSet(0, 3), GHUtility.getNeighbors(out.setBaseNode(1)));
        assertEquals(GHUtility.asSet(0), GHUtility.getNeighbors(out.setBaseNode(2)));
    }

    @Test
    public void testAccess() {
        ReaderWay way = new ReaderWay(1);

        // the implied foot=no of a motorway is not lifted by a sidewalk
        way.setTag("highway", "motorway");
        way.setTag("sidewalk", "yes");
        assertFalse(isAccessible(accessParser, way));
        way.setTag("highway", "trunk");
        way.setTag("motorroad", "yes");
        // like before a motorroad is closed even with a sidewalk
        assertFalse(isAccessible(accessParser, way));
        way.setTag("sidewalk", "left");
        assertFalse(isAccessible(accessParser, way));

        way.setTag("sidewalk", "none");
        assertFalse(isAccessible(accessParser, way));

        way.clearTags();
        way.setTag("highway", "tertiary");
        way.setTag("sidewalk", "left");
        way.setTag("access", "private");
        assertFalse(isAccessible(accessParser, way));
        way.clearTags();

        way.setTag("highway", "pedestrian");
        assertTrue(isAccessible(accessParser, way));

        way.setTag("highway", "footway");
        assertTrue(isAccessible(accessParser, way));

        way.setTag("highway", "platform");
        assertTrue(isAccessible(accessParser, way));

        way.setTag("highway", "motorway");
        assertFalse(isAccessible(accessParser, way));

        way.setTag("highway", "path");
        assertTrue(isAccessible(accessParser, way));

        way.setTag("bicycle", "official");
        assertTrue(isAccessible(accessParser, way));
        way.setTag("foot", "no");
        assertFalse(isAccessible(accessParser, way));

        way.setTag("foot", "official");
        assertTrue(isAccessible(accessParser, way));

        way.clearTags();
        way.setTag("highway", "service");
        way.setTag("access", "no");
        assertFalse(isAccessible(accessParser, way));
        way.setTag("foot", "yes");
        assertTrue(isAccessible(accessParser, way));

        way.clearTags();
        way.setTag("highway", "service");
        way.setTag("vehicle", "no");
        assertTrue(isAccessible(accessParser, way));
        way.setTag("foot", "no");
        assertFalse(isAccessible(accessParser, way));

        way.clearTags();
        way.setTag("highway", "tertiary");
        way.setTag("motorroad", "yes");
        assertFalse(isAccessible(accessParser, way));

        way.clearTags();
        // implied foot=no, in some countries foot=yes
        way.setTag("highway", "cycleway");
        assertFalse(isAccessible(accessParser, way));
        way.setTag("country", Country.GBR);
        assertTrue(isAccessible(accessParser, way));
        way.removeTag("country");
        way.setTag("access", "yes");
        assertTrue(isAccessible(accessParser, way));
        way.setTag("foot", "no");
        assertFalse(isAccessible(accessParser, way));

        way.clearTags();
        way.setTag("highway", "elevator");
        assertFalse(isAccessible(accessParser, way));
        way.setTag("access", "yes");
        assertTrue(isAccessible(accessParser, way));

        // the direction of access is about vehicles
        way.clearTags();
        way.setTag("highway", "tertiary");
        way.setTag("access:backward", "no");
        assertEquals(VehicleAccess.YES, getAccess(accessParser, way, true));
        way.setTag("foot:backward", "no");
        assertEquals(VehicleAccess.NO, getAccess(accessParser, way, true));

        way.clearTags();
        way.setTag("highway", "service");
        way.setTag("foot", "yes");
        way.setTag("access", "no");
        assertTrue(isAccessible(accessParser, way));

    }

    @Test
    public void testUnknownFootValueDoesNotShadowAccess() {
        // an unrecognized foot value must defer to access, not shadow it
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "service");
        way.setTag("access", "no");
        way.setTag("foot", "unknownvalue");
        assertFalse(isAccessible(accessParser, way));

        // but without any restriction it stays allowed
        way.removeTag("access");
        assertTrue(isAccessible(accessParser, way));
    }

    @Test
    public void testFerry() {
        ReaderWay way = new ReaderWay(1);
        way.clearTags();
        way.setTag("route", "ferry");
        assertTrue(isAccessible(accessParser, way));
        way.setTag("foot", "no");
        assertFalse(isAccessible(accessParser, way));

        // #1562, test if ferry route with foot
        way.clearTags();
        way.setTag("route", "ferry");
        way.setTag("foot", "yes");
        assertTrue(isAccessible(accessParser, way));

        way.setTag("foot", "designated");
        assertTrue(isAccessible(accessParser, way));

        way.setTag("foot", "official");
        assertTrue(isAccessible(accessParser, way));

        way.setTag("foot", "permissive");
        assertTrue(isAccessible(accessParser, way));

        way.setTag("foot", "no");
        assertFalse(isAccessible(accessParser, way));

        // the more specific key decides, like for the other modes
        way.setTag("foot", "designated");
        way.setTag("access", "private");
        assertTrue(isAccessible(accessParser, way));

        way.clearTags();
        way.setTag("route", "ferry");
        EdgeIntAccess edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(encodingManager.getBytesForFlags());
        int edgeId = 0;
        accessParser.handleWayTags(edgeId, edgeIntAccess, way, null);
        assertNotEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, edgeIntAccess));
        assertNotEquals(VehicleAccess.NO, footAccessEnc.getEnum(true, edgeId, edgeIntAccess));

        // issue #1432
        way.clearTags();
        way.setTag("route", "ferry");
        way.setTag("oneway", "yes");
        edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(encodingManager.getBytesForFlags());
        accessParser.handleWayTags(edgeId, edgeIntAccess, way, null);
        assertNotEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, edgeIntAccess));
        assertEquals(VehicleAccess.NO, footAccessEnc.getEnum(true, edgeId, edgeIntAccess));

        // speed for ferry is moved out of the encoded value, i.e. it is 0
        way = new ReaderWay(0L);
        way.setTag("route", "ferry");
        assertTrue(isAccessible(accessParser, way));
        edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(encodingManager.getBytesForFlags());
        accessParser.handleWayTags(edgeId, edgeIntAccess, way, null);
        assertEquals(0, bikeAvgSpeedEnc.getDecimal(false, edgeId, edgeIntAccess));
    }

    @Test
    public void testRailPlatformIssue366() {
        ReaderWay way = new ReaderWay(1);
        way.setTag("railway", "platform");
        EdgeIntAccess edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(encodingManager.getBytesForFlags());
        int edgeId = 0;
        accessParser.handleWayTags(edgeId, edgeIntAccess, way, null);
        speedParser.handleWayTags(edgeId, edgeIntAccess, way);
        assertNotEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, edgeIntAccess));
        assertEquals(5, footAvgSpeedEnc.getDecimal(false, edgeId, edgeIntAccess));

        way.clearTags();
        way.setTag("highway", "track");
        way.setTag("railway", "platform");
        edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(encodingManager.getBytesForFlags());
        accessParser.handleWayTags(edgeId, edgeIntAccess, way, null);
        speedParser.handleWayTags(edgeId, edgeIntAccess, way);
        assertNotEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, edgeIntAccess));
        assertEquals(5, footAvgSpeedEnc.getDecimal(false, edgeId, edgeIntAccess));

        way.clearTags();
        // only tram, no highway => no access
        way.setTag("railway", "tram");
        edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(encodingManager.getBytesForFlags());
        accessParser.handleWayTags(edgeId, edgeIntAccess, way, null);
        speedParser.handleWayTags(edgeId, edgeIntAccess, way);
        assertEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, edgeIntAccess));
        assertEquals(0, footAvgSpeedEnc.getDecimal(false, edgeId, edgeIntAccess));
    }

    @Test
    public void testPier() {
        ReaderWay way = new ReaderWay(1);
        way.setTag("man_made", "pier");
        EdgeIntAccess edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(encodingManager.getBytesForFlags());
        int edgeId = 0;
        accessParser.handleWayTags(edgeId, edgeIntAccess, way, null);
        speedParser.handleWayTags(edgeId, edgeIntAccess, way);
        assertNotEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, edgeIntAccess));
        assertEquals(5, footAvgSpeedEnc.getDecimal(false, edgeId, edgeIntAccess));
    }

    @Test
    public void testOneway() {
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "path");
        way.setTag("foot:backward", "no");
        EdgeIntAccess edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(encodingManager.getBytesForFlags());
        int edgeId = 0;
        accessParser.handleWayTags(edgeId, edgeIntAccess, way, null);
        assertNotEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, edgeIntAccess));
        assertEquals(VehicleAccess.NO, footAccessEnc.getEnum(true, edgeId, edgeIntAccess));

        edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(encodingManager.getBytesForFlags());
        way.clearTags();
        way.setTag("highway", "path");
        way.setTag("foot:forward", "no");
        accessParser.handleWayTags(edgeId, edgeIntAccess, way, null);
        assertEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, edgeIntAccess));
        assertNotEquals(VehicleAccess.NO, footAccessEnc.getEnum(true, edgeId, edgeIntAccess));
    }

    @Test
    public void testMixSpeedAndSafe() {
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "trunk");
        way.setTag("motorroad", "yes");
        EdgeIntAccess edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(encodingManager.getBytesForFlags());
        int edgeId = 0;
        accessParser.handleWayTags(edgeId, edgeIntAccess, way, null);
        assertEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, edgeIntAccess));
        assertEquals(VehicleAccess.NO, footAccessEnc.getEnum(true, edgeId, edgeIntAccess));
        assertEquals(0, footAvgSpeedEnc.getDecimal(false, edgeId, edgeIntAccess));

        way.removeTag("motorroad");
        way.setTag("sidewalk", "yes");
        edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(encodingManager.getBytesForFlags());
        accessParser.handleWayTags(edgeId, edgeIntAccess, way, null);
        speedParser.handleWayTags(edgeId, edgeIntAccess, way);
        assertNotEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, edgeIntAccess));
        assertNotEquals(VehicleAccess.NO, footAccessEnc.getEnum(true, edgeId, edgeIntAccess));
        assertEquals(5, footAvgSpeedEnc.getDecimal(false, edgeId, edgeIntAccess), 1e-1);

        way.clearTags();
        way.setTag("highway", "track");
        edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(encodingManager.getBytesForFlags());
        accessParser.handleWayTags(edgeId, edgeIntAccess, way, null);
        speedParser.handleWayTags(edgeId, edgeIntAccess, way);
        assertNotEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, edgeIntAccess));
        assertNotEquals(VehicleAccess.NO, footAccessEnc.getEnum(true, edgeId, edgeIntAccess));
        assertEquals(5, footAvgSpeedEnc.getDecimal(false, edgeId, edgeIntAccess), 1e-1);
    }

    @Test
    public void testPriority() {
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "cycleway");
        assertPriority(PriorityCode.UNCHANGED, way);

        way.setTag("highway", "primary");
        assertPriority(PriorityCode.AVOID, way);

        way.setTag("sidewalk", "yes");
        assertPriority(PriorityCode.AVOID, way);

        way.setTag("sidewalk", "no");
        assertPriority(PriorityCode.BAD, way);

        way.clearTags();
        way.setTag("highway", "tertiary");
        assertPriority(PriorityCode.UNCHANGED, way);

        way.clearTags();
        way.setTag("highway", "tertiary");
        // tertiary without sidewalk is roughly like primary with sidewalk
        way.setTag("sidewalk", "no");
        assertPriority(PriorityCode.AVOID, way);

        way.setTag("highway", "track");
        way.setTag("bicycle", "official");
        assertPriority(PriorityCode.SLIGHT_AVOID, way);

        way.setTag("highway", "track");
        way.setTag("bicycle", "designated");
        assertPriority(PriorityCode.SLIGHT_AVOID, way);

        way.setTag("highway", "cycleway");
        way.setTag("bicycle", "designated");
        way.setTag("foot", "designated");
        assertPriority(PriorityCode.PREFER, way);

        way.clearTags();
        way.setTag("highway", "cycleway");
        way.setTag("sidewalk", "no");
        assertPriority(PriorityCode.AVOID, way);

        way.clearTags();
        way.setTag("highway", "road");
        way.setTag("bicycle", "official");
        way.setTag("sidewalk", "no");
        assertPriority(PriorityCode.SLIGHT_AVOID, way);

        way.clearTags();
        way.setTag("highway", "secondary");
        assertPriority(PriorityCode.AVOID, way);
        way.setTag("highway", "trunk"); // secondary should be better to mostly avoid trunk e.g. here 46.9889,10.5664->47.0172,10.6059
        assertPriority(PriorityCode.BAD, way);

        way.setTag("sidewalk", "no");
        assertPriority(PriorityCode.REACH_DESTINATION, way);
        way.setTag("sidewalk", "none");
        assertPriority(PriorityCode.REACH_DESTINATION, way);
        way.removeTag("sidewalk");
        way.setTag("sidewalk:left", "no");
        way.setTag("sidewalk:right", "separate");
        assertPriority(PriorityCode.REACH_DESTINATION, way);

        way.clearTags();
        way.setTag("highway", "residential");
        way.setTag("sidewalk", "yes");
        assertPriority(PriorityCode.PREFER, way);
    }

    void assertPriority(PriorityCode code, ReaderWay way) {
        ArrayEdgeIntAccess access = new ArrayEdgeIntAccess(1);
        prioParser.handleWayTags(0, access, way, null);
        assertEquals(PriorityCode.getValue(code.getValue()), footPriorityEnc.getDecimal(false, 0, access), 0.01);
    }

    @Test
    public void testSlowHiking() {
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "track");
        way.setTag("sac_scale", "hiking");
        EdgeIntAccess edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(encodingManager.getBytesForFlags());
        int edgeId = 0;
        speedParser.handleWayTags(edgeId, edgeIntAccess, way);
        assertEquals(MEAN_SPEED, footAvgSpeedEnc.getDecimal(false, edgeId, edgeIntAccess), 1e-1);

        way.setTag("highway", "track");
        way.setTag("sac_scale", "mountain_hiking");
        edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(encodingManager.getBytesForFlags());
        speedParser.handleWayTags(edgeId, edgeIntAccess, way);
        assertEquals(SLOW_SPEED, footAvgSpeedEnc.getDecimal(false, edgeId, edgeIntAccess), 1e-1);
    }

    @Test
    public void testReadBarrierNodesFromWay() {
        int edgeId = 0;
        EdgeIntAccess edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(encodingManager.getBytesForFlags());
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "secondary");
        way.setTag("gh:barrier_edge", true);

        Map<String, Object> tags = new HashMap<>();
        tags.put("barrier", "gate");
        tags.put("access", "no");
        way.setTag("node_tags", Collections.singletonList(tags));
        accessParser.handleWayTags(edgeId, edgeIntAccess, way, null);

        assertEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, edgeIntAccess));
        assertEquals(VehicleAccess.NO, footAccessEnc.getEnum(true, edgeId, edgeIntAccess));
    }

    @Test
    public void testBarrierAccess() {
        // by default allow access through the gate for bike & foot!
        ReaderNode node = new ReaderNode(1, -1, -1);
        node.setTag("barrier", "gate");
        // no barrier!
        assertFalse(isBarrier(accessParser, node));

        node = new ReaderNode(1, -1, -1);
        node.setTag("barrier", "gate");
        node.setTag("access", "yes");
        // no barrier!
        assertFalse(isBarrier(accessParser, node));

        node = new ReaderNode(1, -1, -1);
        node.setTag("barrier", "gate");
        node.setTag("access", "no");
        // barrier!
        assertTrue(isBarrier(accessParser, node));

        node.setTag("bicycle", "yes");
        // no barrier!?
        // assertTrue(footEncoder.handleNodeTags(node) == false);

        node = new ReaderNode(1, -1, -1);
        node.setTag("barrier", "gate");
        node.setTag("access", "no");
        assertTrue(isBarrier(accessParser, node));
        node.setTag("foot", "yes");
        assertFalse(isBarrier(accessParser, node));
        node.setTag("locked", "yes");
        // no barrier for foot=yes!
        assertFalse(isBarrier(accessParser, node));

        node.clearTags();
        node.setTag("barrier", "yes");
        node.setTag("locked", "yes");
        assertTrue(isBarrier(accessParser, node));

        node.clearTags();
        node.setTag("barrier", "yes");
        node.setTag("access", "no");
        assertTrue(isBarrier(accessParser, node));

        // test usage of xy_access|block_private=false
        node.clearTags();
        node.setTag("barrier", "gate");
        assertFalse(isBarrier(allowPrivateAccessParser, node));
        node.setTag("access", "private");
        assertFalse(isBarrier(allowPrivateAccessParser, node));
        node.setTag("locked", "yes");
        assertTrue(isBarrier(allowPrivateAccessParser, node));

        // Same test as before with other tag order
        node.clearTags();
        node.setTag("barrier", "gate");
        node.setTag("locked", "yes");
        assertTrue(isBarrier(allowPrivateAccessParser, node));
        node.setTag("access", "private");
        assertTrue(isBarrier(allowPrivateAccessParser, node));
        node.setTag("access", "destination");
        // See discussion in #3406. It is impossible to guess the intention for this combination.
        // destination passes like for the other modes, the custom model can still avoid it
        assertFalse(isBarrier(allowPrivateAccessParser, node));
        node.setTag("foot", "yes");
        assertFalse(isBarrier(allowPrivateAccessParser, node));
    }

    @Test
    public void testChainBarrier() {
        // by default allow access through the gate for bike & foot!
        ReaderNode node = new ReaderNode(1, -1, -1);
        node.setTag("barrier", "chain");
        assertFalse(isBarrier(accessParser, node));
        node.setTag("foot", "no");
        assertTrue(isBarrier(accessParser, node));
    }

    @Test
    public void testBlockByDefault() {
        ReaderNode node = new ReaderNode(1, -1, -1);
        node.setTag("barrier", "gate");
        // potential barriers are no barrier by default
        assertFalse(isBarrier(accessParser, node));
        node.setTag("access", "no");
        assertTrue(isBarrier(accessParser, node));

        // absolute barriers always block
        node = new ReaderNode(1, -1, -1);
        node.setTag("barrier", "fence");
        assertTrue(isBarrier(accessParser, node));
        node.setTag("barrier", "fence");
        node.setTag("access", "yes");
        assertFalse(isBarrier(accessParser, node));

        // pass potential barriers per default (if no other access tag exists)
        node = new ReaderNode(1, -1, -1);
        node.setTag("barrier", "gate");
        assertFalse(isBarrier(accessParser, node));
        node.setTag("access", "yes");
        assertFalse(isBarrier(accessParser, node));

        node = new ReaderNode(1, -1, -1);
        node.setTag("barrier", "fence");
        assertTrue(isBarrier(accessParser, node));

        // don't block potential barriers: barrier:cattle_grid should not block here
        node = new ReaderNode(1, -1, -1);
        node.setTag("barrier", "cattle_grid");
        assertFalse(isBarrier(accessParser, node));
    }

    @Test
    public void maxSpeed() {
        DecimalEncodedValue speedEnc = new DecimalEncodedValueImpl("foot_speed", 4, 2, true);
        // The foot max speed is supposed to be 15km/h, but for speed_bits=4,speed_factor=2 as we use here 15 cannot
        // be stored. In fact, when we set the speed of an edge to 15 and call the getter afterwards we get a value of 16
        // because of the internal (scaled) integer representation:
        EncodingManager em = EncodingManager.start().add(speedEnc).build();
        BaseGraph graph = new BaseGraph.Builder(em).create();
        EdgeIteratorState edge = graph.edge(0, 1).setDistance(100).set(speedEnc, 15);
        assertEquals(16, edge.get(speedEnc));

        // ... because of this we have to make sure the max speed is set to a value that cannot be exceeded even when
        // such conversion occurs. in our case it must be 16 not 15!
        // note that this test made more sense when we used encoders that defined a max speed.
        assertEquals(16, speedEnc.getNextStorableValue(15));
    }

    @Test
    public void temporalAccess() {
        int edgeId = 0;
        ArrayEdgeIntAccess access = new ArrayEdgeIntAccess(1);
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "primary");
        way.setTag("access:conditional", "no @ (May - June)");
        accessParser.handleWayTags(edgeId, access, way, null);
        assertNotEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, access));

        access = new ArrayEdgeIntAccess(1);
        way = new ReaderWay(1);
        way.setTag("highway", "primary");
        way.setTag("foot:conditional", "no @ (May - June)");
        accessParser.handleWayTags(edgeId, access, way, null);
        assertNotEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, access));

        access = new ArrayEdgeIntAccess(1);
        way = new ReaderWay(1);
        way.setTag("highway", "primary");
        way.setTag("foot", "no");
        way.setTag("access:conditional", "yes @ (May - June)");
        accessParser.handleWayTags(edgeId, access, way, null);
        assertEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, access));

        access = new ArrayEdgeIntAccess(1);
        way = new ReaderWay(1);
        way.setTag("highway", "primary");
        way.setTag("access", "no");
        way.setTag("foot:conditional", "yes @ (May - June)");
        accessParser.handleWayTags(edgeId, access, way, null);
        assertNotEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, access));
    }
}
