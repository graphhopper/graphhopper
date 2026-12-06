package com.graphhopper.routing.util.parsers;

import com.graphhopper.reader.ReaderWay;
import com.graphhopper.routing.ev.*;
import com.graphhopper.routing.util.EncodingManager;
import com.graphhopper.util.PMap;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FootModeAccessParserTest {

    private final EncodingManager em = new EncodingManager.Builder().add(Roundabout.create()).add(VehicleAccess.create("foot")).build();
    private final ModeAccessParser parser = ModeAccessParser.createFoot(em, new PMap());
    private final EnumEncodedValue<VehicleAccess> footAccessEnc = em.getEnumEncodedValue("foot_access", VehicleAccess.class);

    @Test
    void testFootwayAndPath() {
        // footway implies motor_vehicle=no, but foot keys are [foot, access] — neither is restricted
        int edgeId = 0;
        for (String hw : List.of("footway", "path", "pedestrian", "bridleway")) {
            ArrayEdgeIntAccess access = new ArrayEdgeIntAccess(1);
            ReaderWay way = new ReaderWay(1);
            way.setTag("highway", hw);
            parser.handleWayTags(edgeId, access, way, null);
            assertNotEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, access), "foot should be allowed on " + hw);
        }
    }

    @Test
    void testSteps() {
        // steps implies foot=designated — accessible for foot
        int edgeId = 0;
        ArrayEdgeIntAccess access = new ArrayEdgeIntAccess(1);
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "steps");
        parser.handleWayTags(edgeId, access, way, null);
        assertNotEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, access));

        // explicit foot=no overrides the implied foot=designated
        access = new ArrayEdgeIntAccess(1);
        way.setTag("foot", "no");
        parser.handleWayTags(edgeId, access, way, null);
        assertEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, access));
    }

    @Test
    void testBusway() {
        // busway implies access=no, bus=designated — foot blocked (access=no hits foot's keys)
        int edgeId = 0;
        ArrayEdgeIntAccess access = new ArrayEdgeIntAccess(1);
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "busway");
        parser.handleWayTags(edgeId, access, way, null);
        assertEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, access));
    }

    @Test
    void testCycleway() {
        // cycleway implies foot=no — blocked for foot by default
        int edgeId = 0;
        ArrayEdgeIntAccess access = new ArrayEdgeIntAccess(1);
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "cycleway");
        parser.handleWayTags(edgeId, access, way, null);
        assertEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, access));

        // explicit foot=yes overrides
        access = new ArrayEdgeIntAccess(1);
        way.setTag("foot", "yes");
        parser.handleWayTags(edgeId, access, way, null);
        assertNotEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, access));
    }

    @Test
    void testExplicitFootNo() {
        int edgeId = 0;
        ArrayEdgeIntAccess access = new ArrayEdgeIntAccess(1);
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "residential");
        way.setTag("foot", "no");
        parser.handleWayTags(edgeId, access, way, null);
        assertEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, access));
    }

    @Test
    void testBollard() {
        // bollard implies motor_vehicle=no, foot=yes — foot walks through
        int edgeId = 0;
        ArrayEdgeIntAccess access = new ArrayEdgeIntAccess(1);
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "residential");
        way.setTag("gh:barrier_edge", true);
        way.setTag("node_tags", List.of(Map.of("barrier", "bollard"), Map.of()));
        parser.handleWayTags(edgeId, access, way, null);
        assertNotEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, access));
    }

    @Test
    void testKissingGate() {
        // kissing_gate implies vehicle=no, foot=yes — foot passes, vehicles don't
        int edgeId = 0;
        ArrayEdgeIntAccess access = new ArrayEdgeIntAccess(1);
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "footway");
        way.setTag("gh:barrier_edge", true);
        way.setTag("node_tags", List.of(Map.of("barrier", "kissing_gate"), Map.of()));
        parser.handleWayTags(edgeId, access, way, null);
        assertNotEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, access));
    }

    @Test
    void testFence() {
        // fence implies access=no — blocks everyone including foot
        int edgeId = 0;
        ArrayEdgeIntAccess access = new ArrayEdgeIntAccess(1);
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "footway");
        way.setTag("gh:barrier_edge", true);
        way.setTag("node_tags", List.of(Map.of("barrier", "fence"), Map.of()));
        parser.handleWayTags(edgeId, access, way, null);
        assertEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, access));

        // explicit foot=yes on the node overrides the implied access=no
        access = new ArrayEdgeIntAccess(1);
        way.setTag("node_tags", List.of(Map.of("barrier", "fence", "foot", "yes"), Map.of()));
        parser.handleWayTags(edgeId, access, way, null);
        assertNotEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, access));
    }

    @Test
    void testBusTrap() {
        // bus_trap implies motor_vehicle=no, bus=yes, foot=yes — foot passes
        int edgeId = 0;
        ArrayEdgeIntAccess access = new ArrayEdgeIntAccess(1);
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "residential");
        way.setTag("gh:barrier_edge", true);
        way.setTag("node_tags", List.of(Map.of("barrier", "bus_trap"), Map.of()));
        parser.handleWayTags(edgeId, access, way, null);
        assertNotEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, access));
    }

    @Test
    void testGate() {
        // gate has no defaults — no restriction found, foot passes
        int edgeId = 0;
        ArrayEdgeIntAccess access = new ArrayEdgeIntAccess(1);
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "footway");
        way.setTag("gh:barrier_edge", true);
        way.setTag("node_tags", List.of(Map.of("barrier", "gate"), Map.of()));
        parser.handleWayTags(edgeId, access, way, null);
        assertNotEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, access));
    }

    @Test
    void testLockedGateWithAllowedPrivate() {
        ModeAccessParser allowPrivateParser = ModeAccessParser.createFoot(em, new PMap("block_private=false"));
        ArrayEdgeIntAccess access = new ArrayEdgeIntAccess(1);
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "footway");
        way.setTag("gh:barrier_edge", true);
        way.setTag("node_tags", List.of(Map.of("barrier", "gate", "access", "private", "locked", "yes"), Map.of()));
        allowPrivateParser.handleWayTags(0, access, way, null);
        assertEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, 0, access));
    }

    @Test
    public void motorwayImpliesOneway() {
        int edgeId = 0;
        ArrayEdgeIntAccess access = new ArrayEdgeIntAccess(1);
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "motorway");
        parser.handleWayTags(edgeId, access, way, null);
        assertEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, access));
        assertEquals(VehicleAccess.NO, footAccessEnc.getEnum(true, edgeId, access));
    }

    @Test
    void testMotorroad() {
        // motorroad=yes implies foot=no, even on a trunk road
        int edgeId = 0;
        ArrayEdgeIntAccess access = new ArrayEdgeIntAccess(1);
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "trunk");
        way.setTag("motorroad", "yes");
        parser.handleWayTags(edgeId, access, way, null);
        assertEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, access));

        // explicit foot=yes overrides motorroad
        access = new ArrayEdgeIntAccess(1);
        way.setTag("foot", "yes");
        parser.handleWayTags(edgeId, access, way, null);
        assertNotEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, access));

        // but foot=use_sidepath does not open it
        access = new ArrayEdgeIntAccess(1);
        way.setTag("foot", "use_sidepath");
        parser.handleWayTags(edgeId, access, way, null);
        assertEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, access));
    }

    @Test
    void testConstruction() {
        int edgeId = 0;
        ArrayEdgeIntAccess access = new ArrayEdgeIntAccess(1);
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "construction");
        parser.handleWayTags(edgeId, access, way, null);
        assertEquals(VehicleAccess.NO, footAccessEnc.getEnum(false, edgeId, access));
    }

}
