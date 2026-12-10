package com.graphhopper.routing.util.parsers;

import com.graphhopper.reader.ReaderWay;
import com.graphhopper.routing.ev.ArrayEdgeIntAccess;
import com.graphhopper.routing.ev.Country;
import com.graphhopper.routing.ev.EdgeIntAccess;
import com.graphhopper.routing.ev.Roundabout;
import com.graphhopper.routing.ev.VehicleAccess;
import com.graphhopper.routing.util.EncodingManager;
import com.graphhopper.util.PMap;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.graphhopper.routing.ev.VehicleAccess.*;
import static com.graphhopper.routing.util.parsers.ModeAccessTestUtil.getAccess;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The value stored in the access enum, the accessibility itself is covered by the tests of the modes.
 */
class VehicleAccessValueTest {
    private final EncodingManager em = new EncodingManager.Builder().add(Roundabout.create())
            .add(VehicleAccess.create("car")).add(VehicleAccess.create("foot")).add(VehicleAccess.create("bike")).build();
    private final ModeAccessParser car = ModeAccessParser.createCar(em, new PMap());
    private final ModeAccessParser foot = ModeAccessParser.createFoot(em, new PMap());
    private final ModeAccessParser bike = ModeAccessParser.createBike(em, new PMap());

    private static ReaderWay way(String... tags) {
        ReaderWay way = new ReaderWay(1);
        for (int i = 0; i < tags.length; i += 2) way.setTag(tags[i], tags[i + 1]);
        return way;
    }

    @Test
    void car() {
        assertEquals(YES, getAccess(car, way("highway", "residential"), false));
        assertEquals(DESIGNATED, getAccess(car, way("highway", "residential", "motor_vehicle", "designated"), false));
        assertEquals(DESTINATION, getAccess(car, way("highway", "residential", "vehicle", "destination"), false));
        assertEquals(CUSTOMERS, getAccess(car, way("highway", "service", "access", "customers"), false));
        // the more specific key decides
        assertEquals(YES, getAccess(car, way("highway", "service", "access", "customers", "motorcar", "yes"), false));

        // a restricted value is only stored if allowed
        for (VehicleAccess value : List.of(PRIVATE, DELIVERY, MILITARY, AGRICULTURAL, FORESTRY)) {
            ReaderWay way = way("highway", "residential", "motor_vehicle", value.toString());
            assertEquals(NO, getAccess(car, way, false));
            assertEquals(value, getAccess(ModeAccessParser.createCar(em, new PMap("allow=" + value)), way, false));
        }
        ModeAccessParser allowPrivate = ModeAccessParser.createCar(em, new PMap("block_private=false"));
        assertEquals(PRIVATE, getAccess(allowPrivate, way("highway", "residential", "access", "permit"), false));

        // the value per direction
        ReaderWay way = way("highway", "residential", "vehicle:backward", "destination");
        assertEquals(YES, getAccess(car, way, false));
        assertEquals(DESTINATION, getAccess(car, way, true));
        way = way("highway", "residential", "oneway", "yes", "motor_vehicle", "destination");
        assertEquals(DESTINATION, getAccess(car, way, false));
        assertEquals(NO, getAccess(car, way, true));

        // a temporal restriction lifts the closure with its value
        assertEquals(DELIVERY, getAccess(ModeAccessParser.createCar(em, new PMap("allow=delivery")),
                way("highway", "pedestrian", "motor_vehicle:conditional", "delivery @ (Mo-Fr 06:00-11:00)"), false));

        // the value of a barrier node
        way = way("highway", "residential");
        way.setTag("gh:barrier_edge", true);
        way.setTag("node_tags", List.of(Map.of("barrier", "gate", "access", "private"), Map.of()));
        assertEquals(NO, getAccess(car, way, false));
        assertEquals(PRIVATE, getAccess(allowPrivate, way, false));
        way.setTag("node_tags", List.of(Map.of("barrier", "gate", "motor_vehicle", "destination"), Map.of()));
        assertEquals(DESTINATION, getAccess(car, way, false));
        // an explicit yes of the node wins in a private way, an implied one not
        way = way("highway", "service", "access", "private");
        way.setTag("gh:barrier_edge", true);
        way.setTag("node_tags", List.of(Map.of("barrier", "gate", "access", "yes"), Map.of()));
        assertEquals(YES, getAccess(allowPrivate, way, false));
        way.setTag("node_tags", List.of(Map.of("barrier", "gate"), Map.of()));
        assertEquals(PRIVATE, getAccess(allowPrivate, way, false));

        // country default destination, not forestry
        way = way("highway", "living_street");
        assertEquals(YES, getAccess(car, way, false));
        way.setTag("country", Country.AUT);
        assertEquals(DESTINATION, getAccess(car, way, false));
        way.setTag("access", "yes");
        assertEquals(YES, getAccess(car, way, false));
        way = way("highway", "track");
        way.setTag("country", Country.DEU);
        assertEquals(DESTINATION, getAccess(car, way, false));
        way.setTag("country", Country.AUT);
        assertEquals(YES, getAccess(car, way, false));
    }

    @Test
    void foot() {
        assertEquals(YES, getAccess(foot, way("highway", "residential"), false));
        assertEquals(DESIGNATED, getAccess(foot, way("highway", "footway"), false));
        assertEquals(DESIGNATED, getAccess(foot, way("highway", "path", "foot", "official"), false));
        assertEquals(USE_SIDEPATH, getAccess(foot, way("highway", "secondary", "foot", "use_sidepath"), false));
        assertEquals(USE_SIDEPATH, getAccess(foot, way("highway", "secondary", "sidewalk", "separate"), false));
        // a separate sidewalk wins over an explicit foot tag that allows
        assertEquals(USE_SIDEPATH, getAccess(foot, way("highway", "residential", "foot", "yes", "sidewalk:left", "separate", "sidewalk:right", "no"), false));
        assertEquals(USE_SIDEPATH, getAccess(foot, way("highway", "path", "foot", "designated", "sidewalk", "separate"), false));
        assertEquals(DESTINATION, getAccess(foot, way("highway", "service", "access", "destination"), false));
        assertEquals(NO, getAccess(foot, way("highway", "service", "access", "private"), false));
        assertEquals(PRIVATE, getAccess(ModeAccessParser.createFoot(em, new PMap("block_private=false")),
                way("highway", "service", "access", "private"), false));

        // use_sidepath or a separate sidewalk do not open a closed way
        assertEquals(NO, getAccess(foot, way("highway", "construction", "foot", "use_sidepath"), false));
        assertEquals(NO, getAccess(foot, way("highway", "service", "access", "no", "foot", "use_sidepath"), false));
        assertEquals(NO, getAccess(foot, way("highway", "secondary", "sidewalk", "separate", "foot", "no"), false));
        assertEquals(NO, getAccess(foot, way("highway", "construction", "sidewalk", "both"), false));
        assertEquals(NO, getAccess(foot, way("highway", "corridor"), false));
        assertEquals(USE_SIDEPATH, getAccess(foot, way("highway", "cycleway", "foot", "use_sidepath"), false));
        assertEquals(USE_SIDEPATH, getAccess(foot, way("highway", "cycleway", "sidewalk", "separate"), false));
        assertEquals(YES, getAccess(foot, way("highway", "corridor", "foot", "yes"), false));

        // values of vehicles do not restrict and say nothing about walking
        assertEquals(YES, getAccess(foot, way("highway", "track", "access", "agricultural"), false));

        // country-specific default
        ReaderWay way = way("highway", "bridleway");
        assertEquals(YES, getAccess(foot, way, false));
        way.setTag("country", Country.DEU);
        assertEquals(NO, getAccess(foot, way, false));

        // the node value decides before the implied foot=yes of the barrier
        way = way("highway", "path");
        way.setTag("gh:barrier_edge", true);
        way.setTag("node_tags", List.of(Map.of("barrier", "chain"), Map.of()));
        assertEquals(YES, getAccess(foot, way, false));
        way.setTag("node_tags", List.of(Map.of("barrier", "chain", "access", "no"), Map.of()));
        assertEquals(NO, getAccess(foot, way, false));
    }

    @Test
    void bike() {
        assertEquals(YES, getAccess(bike, way("highway", "residential"), false));
        assertEquals(DESIGNATED, getAccess(bike, way("highway", "cycleway"), false));
        assertEquals(DESTINATION, getAccess(bike, way("highway", "residential", "vehicle", "destination"), false));
        assertEquals(USE_SIDEPATH, getAccess(bike, way("highway", "secondary", "bicycle", "use_sidepath"), false));
        assertEquals(NO, getAccess(bike, way("highway", "motorway_link", "bicycle", "use_sidepath"), false));
        assertEquals(NO, getAccess(bike, way("highway", "primary", "motorroad", "yes", "bicycle", "use_sidepath"), false));
        // not pushed on a motorroad or motorway although walking is allowed via sidewalk or foot=yes
        assertEquals(NO, getAccess(bike, way("highway", "trunk", "motorroad", "yes", "sidewalk", "right"), false));
        assertEquals(NO, getAccess(bike, way("highway", "motorway_link", "foot", "yes"), false));

        // pushing: explicit, where riding is closed by default but walking is not and against a oneway
        assertEquals(DISMOUNT, getAccess(bike, way("highway", "residential", "bicycle", "dismount"), false));
        assertEquals(DISMOUNT, getAccess(bike, way("highway", "footway"), false));
        assertEquals(DISMOUNT, getAccess(bike, way("highway", "track", "vehicle", "forestry"), false));
        // no pushing where an explicit bicycle or access tag closes the way, for now also for vehicle=no
        assertEquals(NO, getAccess(bike, way("highway", "residential", "bicycle", "no"), false));
        assertEquals(NO, getAccess(bike, way("highway", "steps", "bicycle", "no", "foot", "yes"), false));
        assertEquals(NO, getAccess(bike, way("highway", "path", "access", "no", "foot", "yes"), false));
        assertEquals(NO, getAccess(bike, way("highway", "residential", "vehicle", "no"), false));
        assertEquals(NO, getAccess(bike, way("highway", "residential", "access", "private"), false));
        // also for a value list and if vehicle is tagged with another value than no
        assertEquals(NO, getAccess(bike, way("highway", "track", "access", "agricultural;forestry"), false));
        assertEquals(NO, getAccess(bike, way("highway", "track", "access", "forestry", "vehicle", "forestry"), false));
        assertEquals(NO, getAccess(bike, way("highway", "service", "access", "private", "vehicle", "private", "foot", "yes"), false));
        // an allowed vehicle value does not open what access closes
        assertEquals(NO, getAccess(bike, way("highway", "service", "access", "private", "vehicle", "destination"), false));
        assertEquals(NO, getAccess(bike, way("highway", "track", "access", "private", "vehicle", "yes"), false));
        assertEquals(DESTINATION, getAccess(bike, way("highway", "service", "access", "private", "bicycle", "destination"), false));
        // a private cycleway stays rideable, access=no closes it
        assertEquals(PRIVATE, getAccess(bike, way("highway", "cycleway", "access", "private"), false));
        assertEquals(PRIVATE, getAccess(bike, way("highway", "cycleway", "bicycle", "private"), false));
        assertEquals(NO, getAccess(bike, way("highway", "cycleway", "access", "no"), false));
        assertEquals(DISMOUNT, getAccess(bike, way("highway", "cycleway", "oneway", "yes", "access", "private"), true));
        ReaderWay way = way("highway", "residential", "oneway", "yes");
        assertEquals(YES, getAccess(bike, way, false));
        assertEquals(DISMOUNT, getAccess(bike, way, true));
        way.setTag("oneway:bicycle", "no");
        assertEquals(YES, getAccess(bike, way, true));

        // private is not opened by pushing, also not against the oneway
        way = way("highway", "service", "oneway", "yes", "access", "private");
        assertEquals(NO, getAccess(bike, way, false));
        assertEquals(NO, getAccess(bike, way, true));
        assertEquals(NO, getAccess(bike, way("highway", "corridor"), false));

        // also against the oneway of a cycleway although it implies foot=no
        way = way("highway", "cycleway", "oneway", "yes");
        assertEquals(DESIGNATED, getAccess(bike, way, false));
        assertEquals(DISMOUNT, getAccess(bike, way, true));
        // for now also if foot=no (as in 11.x), but not in a roundabout
        way = way("highway", "primary", "oneway", "yes", "foot", "no");
        assertEquals(YES, getAccess(bike, way, false));
        assertEquals(DISMOUNT, getAccess(bike, way, true));
        EdgeIntAccess edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(64);
        em.getBooleanEncodedValue(Roundabout.KEY).setBool(false, 0, edgeIntAccess, true);
        bike.handleWayTags(0, edgeIntAccess, way, null);
        assertEquals(NO, bike.getAccessEnc().getEnum(true, 0, edgeIntAccess));
        // agricultural vehicles are allowed in addition on a cycleway but a path is closed for riding
        assertEquals(DESIGNATED, getAccess(bike, way("highway", "cycleway", "vehicle", "agricultural"), false));
        // an implied dismount or no applies only if no restriction key is tagged (as in 11.x)
        assertEquals(DISMOUNT, getAccess(bike, way("highway", "footway"), false));
        assertEquals(YES, getAccess(bike, way("highway", "footway", "access", "permissive"), false));
        way = way("highway", "bridleway", "foot", "yes");
        way.setTag("country", Country.DEU);
        assertEquals(NO, getAccess(bike, way, false));
        way.setTag("access", "yes");
        assertEquals(YES, getAccess(bike, way, false));

        // a barrier that is closed via its access tags is passed like a pedestrian but not a physical one
        way = way("highway", "track");
        way.setTag("gh:barrier_edge", true);
        way.setTag("node_tags", List.of(Map.of("barrier", "lift_gate", "vehicle", "forestry"), Map.of()));
        assertEquals(DISMOUNT, getAccess(bike, way, false));
        way.setTag("node_tags", List.of(Map.of("barrier", "lift_gate", "access", "private"), Map.of()));
        assertEquals(NO, getAccess(bike, way, false));
        way.setTag("node_tags", List.of(Map.of("barrier", "gate", "bicycle", "no"), Map.of()));
        assertEquals(NO, getAccess(bike, way, false));
        way.setTag("node_tags", List.of(Map.of("barrier", "gate", "access", "yes", "vehicle", "no"), Map.of()));
        assertEquals(NO, getAccess(bike, way, false));
        way.setTag("node_tags", List.of(Map.of("barrier", "lift_gate", "vehicle", "forestry", "locked", "yes"), Map.of()));
        assertEquals(NO, getAccess(bike, way, false));
        // a stile does not block bike_access, bike.json blocks it via barrier == STILE
        way.setTag("node_tags", List.of(Map.of("barrier", "stile"), Map.of()));
        assertEquals(YES, getAccess(bike, way, false));
        // the barrier is on a way that is closed via its tags
        way = way("highway", "footway", "bicycle", "no");
        way.setTag("gh:barrier_edge", true);
        way.setTag("node_tags", List.of(Map.of("barrier", "lift_gate", "vehicle", "forestry"), Map.of()));
        assertEquals(NO, getAccess(bike, way, false));

        // country-specific default
        way = way("highway", "trunk");
        assertEquals(YES, getAccess(bike, way, false));
        way.setTag("country", Country.AUT);
        assertEquals(NO, getAccess(bike, way, false));
        // not pushed although walking is allowed
        way = way("highway", "bridleway", "foot", "yes");
        way.setTag("country", Country.DEU);
        assertEquals(NO, getAccess(bike, way, false));
        way.setTag("bicycle", "yes");
        assertEquals(YES, getAccess(bike, way, false));
    }
}
