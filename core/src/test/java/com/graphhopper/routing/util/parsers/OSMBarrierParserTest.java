package com.graphhopper.routing.util.parsers;

import com.graphhopper.reader.ReaderWay;
import com.graphhopper.routing.ev.*;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OSMBarrierParserTest {

    @Test
    public void testBarrier() {
        EnumEncodedValue<Barrier> barrierEnc = Barrier.create();
        assertEquals(3, barrierEnc.init(new EncodedValue.InitializerConfig()));
        OSMBarrierParser parser = new OSMBarrierParser(barrierEnc);

        assertEquals(Barrier.STILE, parse(parser, barrierEnc, true, "kissing_gate"));
        assertEquals(Barrier.LIFT_GATE, parse(parser, barrierEnc, true, "lift_gate"));
        assertEquals(Barrier.GATE, parse(parser, barrierEnc, true, "swing_gate"));
        assertEquals(Barrier.FENCE, parse(parser, barrierEnc, true, "hedge"));
        assertEquals(Barrier.BOLLARD, parse(parser, barrierEnc, true, "chain"));
        assertEquals(Barrier.BOLLARD, parse(parser, barrierEnc, true, "cycle_barrier"));
        assertEquals(Barrier.KERB, parse(parser, barrierEnc, true, "cattle_grid"));
        assertEquals(Barrier.TOLL_BOOTH, parse(parser, barrierEnc, true, "toll_booth"));
        assertEquals(Barrier.GATE, parse(parser, barrierEnc, true, "yes"));
        assertEquals(Barrier.GATE, parse(parser, barrierEnc, true, "missing"));
        assertEquals(Barrier.MISSING, parse(parser, barrierEnc, true, "no"));
        // the barrier node of a normal edge is ignored as it was not split, e.g. at a junction
        assertEquals(Barrier.MISSING, parse(parser, barrierEnc, false, "stile"));
    }

    private Barrier parse(OSMBarrierParser parser, EnumEncodedValue<Barrier> barrierEnc, boolean barrierEdge, String value) {
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "path");
        way.setTag("node_tags", List.of(Map.of("barrier", value), Map.of()));
        if (barrierEdge)
            way.setTag("gh:barrier_edge", true);
        EdgeIntAccess edgeIntAccess = new ArrayEdgeIntAccess(1);
        parser.handleWayTags(0, edgeIntAccess, way, null);
        return barrierEnc.getEnum(false, 0, edgeIntAccess);
    }
}
