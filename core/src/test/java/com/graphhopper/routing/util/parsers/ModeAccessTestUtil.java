package com.graphhopper.routing.util.parsers;

import com.graphhopper.reader.ReaderNode;
import com.graphhopper.reader.ReaderWay;
import com.graphhopper.routing.ev.ArrayEdgeIntAccess;
import com.graphhopper.routing.ev.EdgeIntAccess;
import com.graphhopper.routing.ev.VehicleAccess;

import java.util.List;

class ModeAccessTestUtil {

    static VehicleAccess getAccess(ModeAccessParser parser, ReaderWay way, boolean reverse) {
        EdgeIntAccess edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(64);
        parser.handleWayTags(0, edgeIntAccess, way, null);
        return parser.getAccessEnc().getEnum(reverse, 0, edgeIntAccess);
    }

    static boolean isAccessible(ModeAccessParser parser, ReaderWay way) {
        return getAccess(parser, way, false) != VehicleAccess.NO || getAccess(parser, way, true) != VehicleAccess.NO;
    }

    static boolean isBarrier(ModeAccessParser parser, ReaderNode node) {
        return getBarrierAccess(parser, node) == VehicleAccess.NO;
    }

    static VehicleAccess getBarrierAccess(ModeAccessParser parser, ReaderNode node) {
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "residential");
        way.setTag("gh:barrier_edge", true);
        way.setTag("node_tags", List.of(node.getTags()));
        return getAccess(parser, way, false);
    }
}
