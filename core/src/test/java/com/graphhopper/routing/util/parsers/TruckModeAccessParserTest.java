package com.graphhopper.routing.util.parsers;

import com.graphhopper.routing.ev.VehicleAccess;
import com.graphhopper.reader.ReaderWay;
import com.graphhopper.routing.ev.ArrayEdgeIntAccess;
import com.graphhopper.routing.ev.EdgeIntAccess;
import com.graphhopper.routing.ev.Roundabout;
import com.graphhopper.routing.util.EncodingManager;
import com.graphhopper.util.PMap;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.graphhopper.routing.util.parsers.TruckVehicles.backward;
import static com.graphhopper.routing.util.parsers.TruckVehicles.forward;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Ported from the matrix TruckAccessParserTest, the behaviour spec of car, small_truck, truck and taxi.
 */
class TruckModeAccessParserTest {
    private final EncodingManager em = TruckVehicles.createEncodingManager();
    private final ModeAccessParser truckParser = TruckVehicles.create(em, "truck", new PMap());
    private final ModeAccessParser smallTruckParser = TruckVehicles.create(em, "small_truck", new PMap());
    private final ModeAccessParser carParser = TruckVehicles.create(em, "car", new PMap());
    private final ModeAccessParser taxiParser = TruckVehicles.create(em, "taxi", new PMap());

    @Test
    public void testTruckAcceptWay() {
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "primary");
        assertTrue(forward(truckParser, way));
        way.setTag("maxweight", "16");
        assertFalse(forward(truckParser, way));
        way.setTag("maxweight", "40");
        assertTrue(forward(truckParser, way));
        way.setTag("hgv", "no");
        assertFalse(forward(truckParser, way));
        assertTrue(forward(carParser, way));
        // an allowed value does not lift a limit
        way.setTag("hgv", "yes");
        way.setTag("maxweight", "1.5");
        assertFalse(forward(truckParser, way));
        // each vehicle has its own dimensions
        way.removeTag("maxweight");
        way.setTag("maxwidth", "6'6\"");
        assertFalse(forward(smallTruckParser, way));
        assertTrue(forward(carParser, way));

        // tracks are left to the custom model
        way.clearTags();
        way.setTag("highway", "track");
        way.setTag("tracktype", "grade3");
        assertTrue(forward(truckParser, way));
        assertTrue(forward(carParser, way));
    }

    @Test
    public void testHighwayAndImpassable() {
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "footway");
        way.setTag("motor_vehicle", "yes");
        assertFalse(forward(carParser, way));

        way = new ReaderWay(1);
        way.setTag("highway", "primary");
        way.setTag("impassable", "yes");
        assertFalse(forward(carParser, way));
        way.setTag("impassable", "no");
        assertTrue(forward(carParser, way));
        way.setTag("status", "impassable");
        assertFalse(forward(carParser, way));

        way = new ReaderWay(1);
        way.setTag("highway", "service");
        way.setTag("service", "emergency_access");
        assertFalse(forward(carParser, way));

        // oneway is implied by motorway but not by motorway_link
        way = new ReaderWay(1);
        way.setTag("highway", "motorway_link");
        assertTrue(forward(carParser, way));
        assertTrue(backward(carParser, way));
        way.setTag("highway", "motorway");
        assertTrue(forward(carParser, way));
        assertFalse(backward(carParser, way));
        way.setTag("oneway", "no");
        assertTrue(backward(carParser, way));
    }

    @Test
    public void testOneway() {
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "residential");
        way.setTag("vehicle:forward", "no");
        assertFalse(forward(carParser, way));
        assertTrue(backward(carParser, way));
        // both directions are independent
        way.setTag("vehicle:backward", "no");
        assertFalse(backward(carParser, way));
        way.removeTag("vehicle:backward");
        way.setTag("oneway", "yes");
        assertFalse(backward(carParser, way));

        way = new ReaderWay(1);
        way.setTag("highway", "track");
        way.setTag("motor_vehicle:forward", "private");
        assertTrue(forward(TruckVehicles.create(em, "car", new PMap("block_private=false")), way));
        assertFalse(forward(carParser, way));
        assertTrue(backward(carParser, way));

        // every restriction key counts and the most specific one decides
        way = new ReaderWay(1);
        way.setTag("highway", "residential");
        way.setTag("hgv:forward", "no");
        assertFalse(forward(truckParser, way));
        assertTrue(forward(carParser, way));
        way.setTag("vehicle:backward", "no");
        way.setTag("motorcar:backward", "yes");
        assertTrue(backward(carParser, way));
        assertFalse(backward(truckParser, way));

        way = new ReaderWay(1);
        way.setTag("highway", "residential");
        way.setTag("oneway:motor_vehicle", "yes");
        assertTrue(forward(carParser, way));
        assertFalse(backward(carParser, way));
        way.setTag("oneway:hgv", "no");
        assertFalse(backward(carParser, way));
        assertTrue(backward(truckParser, way));

        // oneway=no opens a roundabout, oneway=-1 reverses it
        way = new ReaderWay(1);
        way.setTag("highway", "residential");
        way.setTag("junction", "roundabout");
        assertEquals("F-", roundabout(way));
        way.setTag("oneway", "no");
        assertEquals("FB", roundabout(way));
        way.setTag("oneway", "-1");
        assertEquals("-B", roundabout(way));
    }

    private String roundabout(ReaderWay way) {
        EdgeIntAccess access = new ArrayEdgeIntAccess(1);
        em.getBooleanEncodedValue(Roundabout.KEY).setBool(false, 0, access, true);
        carParser.handleWayTags(0, access, way, null);
        return ((carParser.getAccessEnc().getEnum(false, 0, access) != VehicleAccess.NO) ? "F" : "-") + ((carParser.getAccessEnc().getEnum(true, 0, access) != VehicleAccess.NO) ? "B" : "-");
    }

    @Test
    public void testMotorcar() {
        ReaderWay way = new ReaderWay(1);

        // see #30
        way.clearTags();
        way.setTag("route", "ferry");
        way.setTag("motorcar", "yes");
        way.setTag("foot", "yes");
        way.setTag("hgv", "yes");
        assertTrue(forward(truckParser, way));
        assertTrue(forward(smallTruckParser, way));

        way.clearTags();
        way.setTag("route", "ferry");
        assertTrue(forward(truckParser, way));
        assertTrue(forward(taxiParser, way));
        way.setTag("foot", "yes");
        assertFalse(forward(truckParser, way));
        way.setTag("motor_vehicle", "no");
        way.setTag("hgv", "yes");
        assertFalse(forward(carParser, way));
        assertTrue(forward(truckParser, way));

        way.clearTags();
        way.setTag("route", "ferry");
        way.setTag("access", "no");
        way.setTag("motor_vehicle:conditional", "yes @ (Mo-Fr 06:00-20:00)");
        assertTrue(forward(carParser, way));
        way.setTag("foot", "yes");
        assertFalse(forward(carParser, way));

        way.clearTags();
        way.setTag("highway", "service");
        way.setTag("goods", "yes");
        way.setTag("motorcar", "no");
        assertFalse(forward(carParser, way));
        assertTrue(forward(smallTruckParser, way));
        assertTrue(forward(truckParser, way));
        way.setTag("hgv", "no");
        assertTrue(forward(smallTruckParser, way));
        assertFalse(forward(truckParser, way));
    }

    @Test
    public void testConditionalWeight() {
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "primary");
        way.setTag("access", "yes");
        way.setTag("access:conditional", "no @ weight > 7");
        assertFalse(forward(truckParser, way));
        assertTrue(forward(carParser, way));

        way.setTag("access", "no");
        way.setTag("access:conditional", "yes @ weight > 7");
        assertTrue(forward(truckParser, way));
        assertFalse(forward(carParser, way));
    }

    @Test
    public void testConditional() {
        PMap map = new PMap();
        map.putObject("block_private", false);
        ModeAccessParser tmpTruckParser = TruckVehicles.create(em, "truck", map);
        // allow maxweight exception for private access
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "primary");
        way.setTag("maxweight", "7.5");
        assertFalse(forward(tmpTruckParser, way));
        // ignore maxweight restriction
        way.setTag("maxweight:conditional", "none @ private");
        assertTrue(forward(tmpTruckParser, way));
        // destination is always allowed
        way.setTag("maxweight:conditional", "none @ destination");
        assertTrue(forward(truckParser, way));

        // allow maxweight exception for delivery access but not for private
        map = new PMap();
        map.putObject("block_delivery", false);
        tmpTruckParser = TruckVehicles.create(em, "truck", map);
        way = new ReaderWay(1);
        way.setTag("highway", "primary");
        way.setTag("maxweight", "7.5");
        way.setTag("maxweight:conditional", "none @ delivery");
        assertTrue(forward(tmpTruckParser, way));
        way.setTag("maxweight:conditional", "none @ private");
        assertFalse(forward(tmpTruckParser, way));

        // a format that would work without special handling:
        way = new ReaderWay(1);
        way.setTag("highway", "primary");
        way.setTag("maxweight", "7.5");
        way.setTag("access:conditional", "delivery @ (weight > 7.5)");
        assertTrue(forward(tmpTruckParser, way));
        // just check that if weight is too big it won't work
        way.setTag("access:conditional", "delivery @ (weight > 50)");
        assertFalse(forward(tmpTruckParser, way));
        // and only if delivery is allowed
        way.setTag("access:conditional", "delivery @ (weight > 7.5)");
        assertFalse(forward(truckParser, way));
    }

    @Test
    public void testDeliveryPedestrian() {
        PMap map = new PMap();
        map.putObject("block_delivery", false);
        ModeAccessParser tmpCarParser = TruckVehicles.create(em, "car", map);

        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "pedestrian");
        assertFalse(forward(tmpCarParser, way));
        way.setTag("motor_vehicle", "delivery");
        assertTrue(forward(tmpCarParser, way));
        assertFalse(forward(carParser, way));

        way = new ReaderWay(1);
        way.setTag("highway", "pedestrian");
        way.setTag("access:conditional", "delivery @ (Mo-Sa 06:00-12:00)");
        assertTrue(forward(tmpCarParser, way));
        assertFalse(forward(carParser, way));

        // any allowed value opens a pedestrian street, an unknown one does not
        way = new ReaderWay(1);
        way.setTag("highway", "pedestrian");
        way.setTag("vehicle", "destination");
        assertTrue(forward(carParser, way));
        way.setTag("vehicle", "unknown");
        assertFalse(forward(carParser, way));
    }

    @Test
    public void conditionalHGV() {
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "service");
        way.setTag("access:conditional", "no @ hgv");
        assertFalse(forward(truckParser, way));
        assertTrue(forward(carParser, way));
        // none lifts a restriction like yes, also with a limit key as condition
        way.setTag("access", "no");
        way.setTag("access:conditional", "none @ (maxweight)");
        assertTrue(forward(truckParser, way));
        way.setTag("maxweight", "24");
        assertTrue(forward(truckParser, way));
    }

    @Test
    public void conditionalPerKey() {
        // more specific plain value wins over more generic conditional
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "primary");
        way.setTag("hgv", "yes");
        way.setTag("access:conditional", "no @ (weight > 7.5)");
        assertTrue(forward(truckParser, way));
        way.setTag("hgv", "no");
        way.setTag("access:conditional", "yes @ (weight > 7.5)");
        assertFalse(forward(truckParser, way));

        // more specific conditional wins over more generic plain value, but only if it applies
        way = new ReaderWay(1);
        way.setTag("highway", "primary");
        way.setTag("access", "no");
        way.setTag("hgv:conditional", "yes @ (weight > 7.5)");
        assertTrue(forward(truckParser, way));
        way.setTag("hgv:conditional", "yes @ (weight < 7.5)");
        assertFalse(forward(truckParser, way));
        way.setTag("access", "yes");
        way.setTag("hgv:conditional", "no @ (weight > 7.5)");
        assertFalse(forward(truckParser, way));

        // maxweight:conditional only lifts maxweight, not access
        PMap map = new PMap();
        map.putObject("block_private", false);
        ModeAccessParser tmpTruckParser = TruckVehicles.create(em, "truck", map);
        way = new ReaderWay(1);
        way.setTag("highway", "primary");
        way.setTag("access", "no");
        way.setTag("maxweight:conditional", "none @ private");
        assertFalse(forward(tmpTruckParser, way));
    }

    @Test
    public void temporalAccess() {
        // a conditional restriction is lifted like a plain one (the former TruckAccessParser kept it closed)
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "primary");
        way.setTag("access:conditional", "no @ (weight > 7.5)");
        assertFalse(forward(truckParser, way));
        way.setTag("hgv:conditional", "yes @ (Mo-Fr 06:00-20:00)");
        assertTrue(forward(truckParser, way));

        way = new ReaderWay(1);
        way.setTag("highway", "primary");
        way.setTag("motor_vehicle", "no");
        way.setTag("motor_vehicle:conditional", "yes @ (21:00-9:00)");
        assertTrue(forward(truckParser, way));
        // the conditional of an unrelated mode is ignored
        way.removeTag("motor_vehicle:conditional");
        way.setTag("bicycle:conditional", "yes @ (May - June)");
        assertFalse(forward(truckParser, way));
    }

    @Test
    public void testMixedTag() {
        ReaderWay way = new ReaderWay(0L);
        way.setTag("highway", "track");
        way.setTag("motor_vehicle", "agricultural");
        assertFalse(forward(carParser, way));
        way.setTag("motor_vehicle", "agricultural;forestry");
        assertFalse(forward(carParser, way));
        way.setTag("motor_vehicle", "yes;forestry;agricultural");
        assertTrue(forward(carParser, way));
        way.setTag("motor_vehicle", "unknown;strange");
        assertTrue(forward(carParser, way));
        // an unknown value does not hide a less specific key
        way.setTag("access", "no");
        assertFalse(forward(carParser, way));
        // customers is an allowed value and decides like destination
        way.setTag("motor_vehicle", "customers");
        assertTrue(forward(carParser, way));
        way.setTag("hgv", "no");
        assertFalse(forward(truckParser, way));
        way.removeTag("hgv");
        way.removeTag("access");
        way.setTag("motor_vehicle", "no ");
        assertFalse(forward(carParser, way));
        way.setTag("motor_vehicle", " yes;no");
        assertTrue(forward(carParser, way));
    }

    @Test
    public void testBarrier() {
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "secondary");
        way.setTag("gh:barrier_edge", true);
        way.setTag("node_tags", List.of(Map.of("barrier", "bollard"), Map.of()));
        assertFalse(forward(carParser, way));
        way.setTag("node_tags", List.of(Map.of("barrier", "bollard", "motor_vehicle", "yes"), Map.of()));
        assertTrue(forward(carParser, way));
        way.setTag("node_tags", List.of(Map.of("barrier", "gate"), Map.of()));
        assertTrue(forward(carParser, way));
        way.setTag("node_tags", List.of(Map.of("barrier", "gate", "locked", "yes"), Map.of()));
        assertFalse(forward(carParser, way));
        way.setTag("node_tags", List.of(Map.of("barrier", "log"), Map.of()));
        assertTrue(forward(carParser, way));
        // like for ways an unknown value defers to the next key and value lists are split
        way.setTag("node_tags", List.of(Map.of("barrier", "gate", "access", "private", "motor_vehicle", "unknown"), Map.of()));
        assertFalse(forward(carParser, way));
        way.setTag("node_tags", List.of(Map.of("barrier", "bollard", "access", "yes", "motor_vehicle", "unknown"), Map.of()));
        assertTrue(forward(carParser, way));
        way.setTag("node_tags", List.of(Map.of("barrier", "gate", "motor_vehicle", "agricultural; forestry"), Map.of()));
        assertFalse(forward(carParser, way));
        way.setTag("node_tags", List.of(Map.of("barrier", "bollard", "motor_vehicle", "agricultural;destination "), Map.of()));
        assertTrue(forward(carParser, way));
        // customers is an allowed value
        way.setTag("node_tags", List.of(Map.of("barrier", "bollard", "access", "no", "motor_vehicle", "customers"), Map.of()));
        assertTrue(forward(carParser, way));
        // destination passes a locked gate, the other purpose values do not
        way.setTag("node_tags", List.of(Map.of("barrier", "gate", "access", "destination", "locked", "yes"), Map.of()));
        assertTrue(forward(carParser, way));
        way.setTag("node_tags", List.of(Map.of("barrier", "gate", "access", "customers", "locked", "yes"), Map.of()));
        assertFalse(forward(carParser, way));
        way.setTag("node_tags", List.of(Map.of("barrier", "gate", "access", "private", "locked", "yes"), Map.of()));
        assertFalse(forward(TruckVehicles.create(em, "car", new PMap("block_private=false")), way));
    }

    @Test
    public void testTaxi() {
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "primary");
        way.setTag("hgv", "no");
        assertTrue(forward(taxiParser, way));
        way.setTag("psv", "no");
        assertFalse(forward(taxiParser, way));

        way = new ReaderWay(1);
        way.setTag("highway", "primary");
        way.setTag("access", "no");
        assertFalse(forward(taxiParser, way));
        way.setTag("taxi", "yes");
        assertTrue(forward(taxiParser, way));
    }

    @Test
    public void testTaxiOneway() {
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "primary");
        way.setTag("oneway", "yes");
        assertTrue(forward(taxiParser, way));
        assertFalse(backward(taxiParser, way));

        way.setTag("psv", "opposite_lane");
        assertTrue(forward(taxiParser, way));
        assertTrue(backward(taxiParser, way));

        way = new ReaderWay(1);
        way.setTag("highway", "primary");
        way.setTag("oneway", "yes");
        way.setTag("lanes:psv:backward", "1");
        assertTrue(forward(taxiParser, way));
        assertTrue(backward(taxiParser, way));
        assertFalse(backward(carParser, way));
        way.setTag("lanes:psv:backward", "0");
        assertFalse(backward(taxiParser, way));

        way = new ReaderWay(1);
        way.setTag("highway", "primary");
        way.setTag("oneway", "yes");
        way.setTag("oneway:taxi", "no");
        assertTrue(backward(taxiParser, way));

        way = new ReaderWay(1);
        way.setTag("highway", "primary");
        way.setTag("oneway", "yes");
        way.setTag("motor_vehicle:backward", "no");
        way.setTag("motor_vehicle", "destination");
        way.setTag("psv:backward", "yes");
        assertTrue(forward(taxiParser, way));
        assertTrue(backward(taxiParser, way));
    }
}
