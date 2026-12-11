package com.graphhopper.routing.util.parsers;

import com.graphhopper.reader.ReaderNode;
import com.graphhopper.reader.ReaderWay;
import com.graphhopper.routing.ev.ArrayEdgeIntAccess;
import com.graphhopper.routing.ev.EdgeIntAccess;
import com.graphhopper.routing.ev.EnumEncodedValue;
import com.graphhopper.routing.ev.VehicleAccess;

import java.util.List;

class ModeAccessTestUtil {

    static VehicleAccess getAccess(TagParser parser, ReaderWay way, boolean reverse) {
        EdgeIntAccess edgeIntAccess = ArrayEdgeIntAccess.createFromBytes(64);
        parser.handleWayTags(0, edgeIntAccess, way, null);
        EnumEncodedValue<VehicleAccess> accessEnc = parser instanceof BikeAccessParser bike ? bike.getAccessEnc() : ((ModeAccessParser) parser).getAccessEnc();
        return accessEnc.getEnum(reverse, 0, edgeIntAccess);
    }

    static boolean isAccessible(TagParser parser, ReaderWay way) {
        return getAccess(parser, way, false) != VehicleAccess.NO || getAccess(parser, way, true) != VehicleAccess.NO;
    }

    static boolean isBarrier(TagParser parser, ReaderNode node) {
        return getBarrierAccess(parser, node) == VehicleAccess.NO;
    }

    static VehicleAccess getBarrierAccess(TagParser parser, ReaderNode node) {
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "residential");
        way.setTag("gh:barrier_edge", true);
        way.setTag("node_tags", List.of(node.getTags()));
        return getAccess(parser, way, false);
    }
}
