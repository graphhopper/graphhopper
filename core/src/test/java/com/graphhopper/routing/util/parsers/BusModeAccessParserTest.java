package com.graphhopper.routing.util.parsers;

import com.graphhopper.reader.ReaderWay;
import com.graphhopper.routing.ev.*;
import com.graphhopper.routing.util.EncodingManager;
import com.graphhopper.routing.util.TransportationMode;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BusModeAccessParserTest {

    private final EncodingManager em = new EncodingManager.Builder().add(Roundabout.create()).add(BusAccess.create()).build();
    private final ModeAccessParser parser = new ModeAccessParser(OSMRoadAccessParser.toOSMRestrictions(TransportationMode.BUS),
            em.getEnumEncodedValue(BusAccess.KEY, VehicleAccess.class), true,
            em.getBooleanEncodedValue(Roundabout.KEY));
    private final EnumEncodedValue<VehicleAccess> busAccessEnc = em.getEnumEncodedValue(BusAccess.KEY, VehicleAccess.class);

    @Test
    public void testAccess() {
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "primary");
        EdgeIntAccess edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(em.getBytesForFlags());
        int edgeId = 0;
        parser.handleWayTags(edgeId, edgeIntAccess, way, null);
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, edgeIntAccess));
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(true, edgeId, edgeIntAccess));
    }

    @Test
    public void testFerry() {
        // by default do not allow ferry
        ReaderWay way = new ReaderWay(1);
        way.setTag("route", "ferry");
        EdgeIntAccess edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(em.getBytesForFlags());
        int edgeId = 0;
        parser.handleWayTags(edgeId, edgeIntAccess, way, null);
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, edgeIntAccess));
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(true, edgeId, edgeIntAccess));

        way.setTag("vehicle", "yes");
        edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(em.getBytesForFlags());
        parser.handleWayTags(edgeId, edgeIntAccess, way, null);
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, edgeIntAccess));
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(true, edgeId, edgeIntAccess));

        // issue #1432
        way.setTag("oneway", "yes");
        edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(em.getBytesForFlags());
        parser.handleWayTags(edgeId, edgeIntAccess, way, null);
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, edgeIntAccess));
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(true, edgeId, edgeIntAccess));
    }

    @Test
    public void testPrivate() {
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "primary");
        way.setTag("access", "private");
        EdgeIntAccess edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(em.getBytesForFlags());
        int edgeId = 0;
        parser.handleWayTags(edgeId, edgeIntAccess, way, null);
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, edgeIntAccess));
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(true, edgeId, edgeIntAccess));
    }

    @Test
    public void testOneway() {
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "primary");
        way.setTag("oneway", "yes");

        int edgeId = 0;
        EdgeIntAccess edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(em.getBytesForFlags());
        parser.handleWayTags(edgeId, edgeIntAccess, way, null);
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, edgeIntAccess));
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(true, edgeId, edgeIntAccess));

        // oneway is implied by motorway but not by motorway_link
        for (String highway : List.of("motorway", "motorway_link")) {
            way.clearTags();
            way.setTag("highway", highway);
            edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(em.getBytesForFlags());
            parser.handleWayTags(edgeId, edgeIntAccess, way, null);
            assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, edgeIntAccess));
            assertEquals(highway.equals("motorway_link"), (busAccessEnc.getEnum(true, edgeId, edgeIntAccess) != VehicleAccess.NO));
        }

        way.clearTags();
        way.setTag("highway", "tertiary");
        way.setTag("vehicle:forward", "no");
        edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(em.getBytesForFlags());
        parser.handleWayTags(edgeId, edgeIntAccess, way, null);
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, edgeIntAccess));
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(true, edgeId, edgeIntAccess));

        // any restricted value closes the direction, not only no (e.g. hgv:forward=delivery on osm way 4474296)
        way.clearTags();
        way.setTag("highway", "tertiary");
        way.setTag("bus:forward", "delivery");
        edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(em.getBytesForFlags());
        parser.handleWayTags(edgeId, edgeIntAccess, way, null);
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, edgeIntAccess));
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(true, edgeId, edgeIntAccess));

        // the more specific bus=yes overrules the direction of a less specific key, bus:backward=no does not
        way.clearTags();
        way.setTag("highway", "unclassified");
        way.setTag("bus", "yes");
        way.setTag("motor_vehicle", "no");
        way.setTag("motor_vehicle:forward", "delivery");
        way.setTag("motor_vehicle:backward", "no");
        edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(em.getBytesForFlags());
        parser.handleWayTags(edgeId, edgeIntAccess, way, null);
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, edgeIntAccess));
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(true, edgeId, edgeIntAccess));
        way.setTag("bus:backward", "no");
        edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(em.getBytesForFlags());
        parser.handleWayTags(edgeId, edgeIntAccess, way, null);
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, edgeIntAccess));
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(true, edgeId, edgeIntAccess));

        way.clearTags();
        way.setTag("highway", "tertiary");
        way.setTag("vehicle:backward", "no");
        edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(em.getBytesForFlags());
        parser.handleWayTags(edgeId, edgeIntAccess, way, null);
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, edgeIntAccess));
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(true, edgeId, edgeIntAccess));

        way.setTag("bus:backward", "yes");
        edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(em.getBytesForFlags());
        parser.handleWayTags(edgeId, edgeIntAccess, way, null);
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, edgeIntAccess));
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(true, edgeId, edgeIntAccess));

        way.clearTags();
        way.setTag("highway", "tertiary");
        way.setTag("vehicle:backward", "yes");
        way.setTag("bus:backward", "no");
        edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(em.getBytesForFlags());
        parser.handleWayTags(edgeId, edgeIntAccess, way, null);
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, edgeIntAccess));
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(true, edgeId, edgeIntAccess));
    }

    @Test
    public void testBusYes() {
        EdgeIntAccess access = new ArrayEdgeIntAccess(1);
        ReaderWay way = new ReaderWay(0);
        way.setTag("motor_vehicle", "no");
        way.setTag("highway", "tertiary");
        int edgeId = 0;
        parser.handleWayTags(edgeId, access, way, null);
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));

        access = new ArrayEdgeIntAccess(1);
        way.setTag("bus", "yes");
        parser.handleWayTags(edgeId, access, way, null);
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));

        access = new ArrayEdgeIntAccess(1);
        way = new ReaderWay(0);
        way.setTag("highway", "primary");
        way.setTag("oneway", "yes");
        way.setTag("oneway:bus", "no");
        parser.handleWayTags(edgeId, access, way, null);
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(true, edgeId, access));

        // oneway:bus=yes on an otherwise bidirectional street makes it oneway for buses
        access = new ArrayEdgeIntAccess(1);
        way = new ReaderWay(0);
        way.setTag("highway", "primary");
        way.setTag("oneway:bus", "yes");
        parser.handleWayTags(edgeId, access, way, null);
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(true, edgeId, access));

        // oneway:bus=-1 reverses the direction for buses
        access = new ArrayEdgeIntAccess(1);
        way = new ReaderWay(0);
        way.setTag("highway", "primary");
        way.setTag("oneway:bus", "-1");
        parser.handleWayTags(edgeId, access, way, null);
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(true, edgeId, access));

        // oneway:bus=-1 overrides a generic oneway=yes
        access = new ArrayEdgeIntAccess(1);
        way = new ReaderWay(0);
        way.setTag("highway", "primary");
        way.setTag("oneway", "yes");
        way.setTag("oneway:bus", "-1");
        parser.handleWayTags(edgeId, access, way, null);
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(true, edgeId, access));
    }

    @Test
    public void testBusNo() {
        EdgeIntAccess access = new ArrayEdgeIntAccess(1);
        ReaderWay way = new ReaderWay(0);
        way.setTag("highway", "tertiary");
        int edgeId = 0;
        parser.handleWayTags(edgeId, access, way, null);
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));

        access = new ArrayEdgeIntAccess(1);
        way.setTag("bus", "no");
        parser.handleWayTags(edgeId, access, way, null);
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));
    }

    @Test
    public void testBusDesignated() {
        EdgeIntAccess access = new ArrayEdgeIntAccess(1);
        ReaderWay way = new ReaderWay(0);
        way.setTag("highway", "tertiary");
        int edgeId = 0;
        parser.handleWayTags(edgeId, access, way, null);
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));

        access = new ArrayEdgeIntAccess(1);
        way.setTag("bus", "designated");
        parser.handleWayTags(edgeId, access, way, null);
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));
    }

    @Test
    public void testBusNodeAccess() {
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "secondary");
        way.setTag("gh:barrier_edge", true);

        way.setTag("node_tags", List.of(Map.of("access", "no", "bus", "yes"), Map.of()));
        EdgeIntAccess access = new ArrayEdgeIntAccess(1);
        int edgeId = 0;
        parser.handleWayTags(edgeId, access, way, null);
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));

        way.setTag("node_tags", List.of(Map.of("access", "yes", "bus", "no")));
        access = new ArrayEdgeIntAccess(1);
        parser.handleWayTags(edgeId, access, way, null);
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));

        // ensure that allowing node tags (bus=yes) do not unblock the inaccessible way
        way.setTag("access", "no");
        way.setTag("node_tags", List.of(Map.of("bus", "yes"), Map.of()));
        access = new ArrayEdgeIntAccess(1);
        parser.handleWayTags(edgeId, access, way, null);
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));
    }

    @Test
    public void testBarrier() {
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "secondary");
        way.setTag("gh:barrier_edge", true);

        way.setTag("node_tags", Arrays.asList(Map.of("barrier", "bollard"), Map.of()));
        EdgeIntAccess access = new ArrayEdgeIntAccess(1);
        int edgeId = 0;
        parser.handleWayTags(edgeId, access, way, null);
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));

        way.setTag("node_tags", Arrays.asList(Map.of("barrier", "gate"), Map.of()));
        access = new ArrayEdgeIntAccess(1);
        parser.handleWayTags(edgeId, access, way, null);
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));

        way = new ReaderWay(1);
        way.setTag("highway", "secondary");
        way.setTag("gh:barrier_edge", true);

        way.setTag("node_tags", List.of(Map.of("barrier", "bollard"), Map.of()));
        access = new ArrayEdgeIntAccess(1);
        parser.handleWayTags(edgeId, access, way, null);
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));

        // an unknown value does not hide access=no
        way.setTag("node_tags", List.of(Map.of("barrier", "gate", "access", "no", "motor_vehicle", "unknown"), Map.of()));
        access = new ArrayEdgeIntAccess(1);
        parser.handleWayTags(edgeId, access, way, null);
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));

        // a locked gate is passable with an explicit permission or destination, but not with customers
        for (String value : List.of("destination", "permissive", "customers")) {
            way.setTag("node_tags", List.of(Map.of("barrier", "gate", "locked", "yes", "access", value), Map.of()));
            access = new ArrayEdgeIntAccess(1);
            parser.handleWayTags(edgeId, access, way, null);
            assertEquals(!value.equals("customers"), (busAccessEnc.getEnum(false, edgeId, access) != VehicleAccess.NO), value);
        }
        way.setTag("node_tags", List.of(Map.of("barrier", "gate", "access", "customers"), Map.of()));
        access = new ArrayEdgeIntAccess(1);
        parser.handleWayTags(edgeId, access, way, null);
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));
    }

    @Test
    public void testBarrierWithBusYes() {
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "secondary");
        way.setTag("gh:barrier_edge", true);

        way.setTag("node_tags", List.of(Map.of("barrier", "bollard", "access", "no", "motor_vehicle", "permit", "bus", "yes"), Map.of()));
        EdgeIntAccess access = new ArrayEdgeIntAccess(1);
        int edgeId = 0;
        parser.handleWayTags(edgeId, access, way, null);
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));
    }

    @Test
    public void testBarrierBusYesDoesNotOverrideWayRestriction() {
        // bus=yes on a barrier node must not unblock a way that itself restricts bus access
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "secondary");
        way.setTag("bus", "no");
        way.setTag("gh:barrier_edge", true);
        way.setTag("node_tags", List.of(Map.of("barrier", "bollard", "bus", "yes"), Map.of()));
        EdgeIntAccess access = new ArrayEdgeIntAccess(1);
        int edgeId = 0;
        parser.handleWayTags(edgeId, access, way, null);
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));
    }

    @Test
    public void testPsvYes() {
        EdgeIntAccess access = new ArrayEdgeIntAccess(1);
        ReaderWay way = new ReaderWay(0);
        way.setTag("motor_vehicle", "no");
        way.setTag("highway", "tertiary");
        int edgeId = 0;
        parser.handleWayTags(edgeId, access, way, null);
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));

        access = new ArrayEdgeIntAccess(1);
        way.setTag("psv", "yes");
        parser.handleWayTags(edgeId, access, way, null);
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));

        access = new ArrayEdgeIntAccess(1);
        way.setTag("psv", "yes");
        parser.handleWayTags(edgeId, access, way, null);
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));
    }

    @Test
    public void testMotorcycleYes() {
        int edgeId = 0;
        EdgeIntAccess access = new ArrayEdgeIntAccess(1);
        ReaderWay way = new ReaderWay(0);
        way.setTag("motor_vehicle", "no");
        way.setTag("highway", "tertiary");
        parser.handleWayTags(edgeId, access, way, null);
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));

        access = new ArrayEdgeIntAccess(1);
        way.setTag("motorcycle", "yes");
        parser.handleWayTags(0, access, way, null);
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));
    }

    @Test
    public void temporalAccess() {
        int edgeId = 0;
        ArrayEdgeIntAccess access = new ArrayEdgeIntAccess(1);
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "primary");
        way.setTag("access:conditional", "no @ (May - June)");
        parser.handleWayTags(edgeId, access, way, null);
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));

        access = new ArrayEdgeIntAccess(1);
        way = new ReaderWay(1);
        way.setTag("highway", "primary");
        way.setTag("psv:conditional", "no @ (May - June)");
        parser.handleWayTags(edgeId, access, way, null);
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));

        access = new ArrayEdgeIntAccess(1);
        way = new ReaderWay(1);
        way.setTag("highway", "primary");
        way.setTag("psv", "no");
        way.setTag("access:conditional", "yes @ (May - June)");
        parser.handleWayTags(edgeId, access, way, null);
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));

        access = new ArrayEdgeIntAccess(1);
        way = new ReaderWay(1);
        way.setTag("highway", "primary");
        way.setTag("access", "no");
        way.setTag("psv:conditional", "yes @ (May - June)");
        parser.handleWayTags(edgeId, access, way, null);
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));
    }

    @Test
    public void motorwayImpliesOneway() {
        int edgeId = 0;
        ArrayEdgeIntAccess access = new ArrayEdgeIntAccess(1);
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "motorway");
        parser.handleWayTags(edgeId, access, way, null);
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(true, edgeId, access));
    }

    @Test
    public void onewayNoOverridesMotorwayImpliedOneway() {
        // Motorways imply oneway, but oneway=no is a legitimate override for
        // single-carriageway motorway sections with oncoming traffic (exists in OSM).
        int edgeId = 0;
        ArrayEdgeIntAccess access = new ArrayEdgeIntAccess(1);
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "motorway");
        way.setTag("oneway", "no");
        parser.handleWayTags(edgeId, access, way, null);
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));
        assertNotEquals(VehicleAccess.NO, busAccessEnc.getEnum(true, edgeId, access));
    }

    @Test
    public void busForwardNoOnOnewayStreetBlocksBusEntirely() {
        // oneway=yes already closes backward for everyone; bus:forward=no closes the
        // only remaining direction for buses. Net effect: buses cannot traverse this way.
        int edgeId = 0;
        ArrayEdgeIntAccess access = new ArrayEdgeIntAccess(1);
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "primary");
        way.setTag("oneway", "yes");
        way.setTag("bus:forward", "no");
        parser.handleWayTags(edgeId, access, way, null);
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(false, edgeId, access));
        assertEquals(VehicleAccess.NO, busAccessEnc.getEnum(true, edgeId, access));
    }
}
