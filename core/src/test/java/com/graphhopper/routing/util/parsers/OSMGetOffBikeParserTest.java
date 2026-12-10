package com.graphhopper.routing.util.parsers;

import com.graphhopper.reader.ReaderWay;
import com.graphhopper.routing.ev.*;
import com.graphhopper.routing.util.EncodingManager;
import com.graphhopper.storage.IntsRef;
import com.graphhopper.util.PMap;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class OSMGetOffBikeParserTest {
    private final BooleanEncodedValue offBikeEnc = GetOffBike.create();
    private final ModeAccessParser accessParser;
    private final OSMGetOffBikeParser getOffParser;

    public OSMGetOffBikeParserTest() {
        EncodingManager em = new EncodingManager.Builder().add(offBikeEnc).add(VehicleAccess.create("bike")).add(Roundabout.create()).build();
        accessParser = ModeAccessParser.createBike(em, new PMap());
        getOffParser = new OSMGetOffBikeParser(offBikeEnc, accessParser.getAccessEnc());
    }

    @Test
    public void testHandleCommonWayTags() {
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "steps");
        assertTrue(isGetOffBike(way));

        way.setTag("highway", "footway");
        assertTrue(isGetOffBike(way));

        way.setTag("highway", "footway");
        way.setTag("surface", "pebblestone");
        assertTrue(isGetOffBike(way));

        way.setTag("highway", "residential");
        assertFalse(isGetOffBike(way));

        way = new ReaderWay(1);
        way.setTag("highway", "residential");
        way.setTag("bicycle", "yes");
        assertFalse(isGetOffBike(way));

        way = new ReaderWay(1);
        way.setTag("highway", "footway");
        way.setTag("surface", "grass");
        assertTrue(isGetOffBike(way));
        way.setTag("bicycle", "yes");
        assertFalse(isGetOffBike(way));
        way.setTag("bicycle", "designated");
        assertFalse(isGetOffBike(way));
        way.setTag("bicycle", "official");
        assertFalse(isGetOffBike(way));
        way.setTag("bicycle", "permissive");
        assertFalse(isGetOffBike(way));

        way = new ReaderWay(1);
        way.setTag("railway", "platform");
        assertTrue(isGetOffBike(way));

        way = new ReaderWay(1);
        way.setTag("highway", "secondary");
        way.setTag("bicycle", "dismount");
        assertTrue(isGetOffBike(way));

        way = new ReaderWay(1);
        way.setTag("highway", "platform");
        way.setTag("bicycle", "yes");
        assertFalse(isGetOffBike(way));

        way = new ReaderWay(1);
        way.setTag("highway", "track");
        way.setTag("foot", "yes");
        assertFalse(isGetOffBike(way));

        way = new ReaderWay(1);
        way.setTag("highway", "track");
        assertFalse(isGetOffBike(way));

        way = new ReaderWay(1);
        way.setTag("highway", "pedestrian");
        assertTrue(isGetOffBike(way));

        // situation for path is unclear, see #2777, let's mark it only if foot=designated
        way = new ReaderWay(1);
        way.setTag("highway", "path");
        way.setTag("surface", "concrete");
        assertFalse(isGetOffBike(way));
        way.setTag("bicycle", "yes");
        assertFalse(isGetOffBike(way));
        way.setTag("bicycle", "designated");
        assertFalse(isGetOffBike(way));
        way.setTag("bicycle", "official");
        assertFalse(isGetOffBike(way));
        way.setTag("bicycle", "permissive");
        assertFalse(isGetOffBike(way));

        way = new ReaderWay(1);
        way.setTag("highway", "path");
        way.setTag("foot", "yes");
        assertFalse(isGetOffBike(way));
        way.setTag("foot", "designated");
        assertTrue(isGetOffBike(way));

        way = new ReaderWay(1);
        way.setTag("highway", "track");
        way.setTag("vehicle", "no");
        assertTrue(isGetOffBike(way));
        way.setTag("bicycle", "yes");
        assertFalse(isGetOffBike(way));

        way = new ReaderWay(1);
        way.setTag("highway", "cycleway");
        way.setTag("vehicle", "no");
        assertFalse(isGetOffBike(way));
        way.setTag("bicycle", "designated");
        assertFalse(isGetOffBike(way));

        way = new ReaderWay(1);
        way.setTag("highway", "track");
        way.setTag("vehicle", "forestry");
        assertTrue(isGetOffBike(way));
        way.setTag("vehicle", "forestry;agricultural");
        assertTrue(isGetOffBike(way));

        // for now no get off bike where the bike is pushed in both directions (as in 11.x)
        way = new ReaderWay(1);
        way.setTag("highway", "service");
        way.setTag("vehicle", "delivery");
        assertFalse(isGetOffBike(way));
    }

    @Test
    public void testOneway() {
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "primary");
        way.setTag("oneway", "yes");
        assertGetOffBike(way, false, true);
        way.setTag("highway", "residential");
        way.setTag("oneway", "-1");
        assertGetOffBike(way, true, false);

        // not pushed against the oneway of a ferry
        way = new ReaderWay(1);
        way.setTag("route", "ferry");
        way.setTag("oneway", "yes");
        assertGetOffBike(way, false, false);
    }

    private void assertGetOffBike(ReaderWay way, boolean fwd, boolean bwd) {
        EdgeIntAccess edgeIntAccess = new ArrayEdgeIntAccess(1);
        accessParser.handleWayTags(0, edgeIntAccess, way, new IntsRef(1));
        getOffParser.handleWayTags(0, edgeIntAccess, way, new IntsRef(1));
        assertEquals(fwd, offBikeEnc.getBool(false, 0, edgeIntAccess));
        assertEquals(bwd, offBikeEnc.getBool(true, 0, edgeIntAccess));
    }

    private boolean isGetOffBike(ReaderWay way) {
        EdgeIntAccess edgeIntAccess = new ArrayEdgeIntAccess(1);
        int edgeId = 0;
        IntsRef rel = new IntsRef(1);
        accessParser.handleWayTags(edgeId, edgeIntAccess, way, rel);
        getOffParser.handleWayTags(edgeId, edgeIntAccess, way, rel);
        return offBikeEnc.getBool(false, edgeId, edgeIntAccess);
    }
}
