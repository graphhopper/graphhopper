package com.graphhopper.routing.util.parsers;

import com.graphhopper.reader.ReaderWay;
import com.graphhopper.routing.ev.Barrier;
import com.graphhopper.routing.ev.EdgeIntAccess;
import com.graphhopper.routing.ev.EnumEncodedValue;
import com.graphhopper.storage.IntsRef;

import java.util.List;
import java.util.Map;

public class OSMBarrierParser implements TagParser {
    private final EnumEncodedValue<Barrier> barrierEnc;

    public OSMBarrierParser(EnumEncodedValue<Barrier> barrierEnc) {
        this.barrierEnc = barrierEnc;
    }

    @Override
    public void handleWayTags(int edgeId, EdgeIntAccess edgeIntAccess, ReaderWay way, IntsRef relationFlags) {
        if (!way.hasTag("gh:barrier_edge"))
            return;
        List<Map<String, Object>> nodeTags = way.getTag("node_tags", List.of());
        if (!nodeTags.isEmpty() && nodeTags.get(0).get("barrier") instanceof String value)
            barrierEnc.setEnum(false, edgeId, edgeIntAccess, Barrier.find(value));
    }
}
