package com.graphhopper.routing.util.parsers;

import com.graphhopper.reader.ReaderWay;
import com.graphhopper.routing.ev.*;
import com.graphhopper.routing.util.EncodingManager;
import com.graphhopper.routing.util.OSMParsers;
import com.graphhopper.routing.util.PriorityCode;
import com.graphhopper.routing.weighting.custom.CustomModelParser;
import com.graphhopper.routing.weighting.custom.CustomWeighting;
import com.graphhopper.storage.BaseGraph;
import com.graphhopper.util.CustomModel;
import com.graphhopper.util.EdgeIteratorState;
import com.graphhopper.util.GHUtility;
import com.graphhopper.util.PMap;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class FootCustomModelTest {
    private final EncodingManager em = new EncodingManager.Builder().
            add(VehicleAccess.create("foot")).
            add(VehicleSpeed.create("foot", 4, 1, false)).
            add(VehiclePriority.create("foot", 4, PriorityCode.getFactor(1), false)).
            add(Roundabout.create()).add(Sidewalk.create()).add(HikeRating.create()).add(MtbRating.create()).
            add(RoadEnvironment.create()).add(FerrySpeed.create()).build();
    private final OSMParsers parsers = new OSMParsers().
            addWayTagParser(ModeAccessParser.createFoot(em, new PMap("block_private=false"))).
            addWayTagParser(new FootPriorityParser(em)).
            addWayTagParser(new OSMSidewalkParser(em.getEnumEncodedValue(Sidewalk.KEY, Sidewalk.class)));
    private final BaseGraph graph = new BaseGraph.Builder(em).create();

    EdgeIteratorState createEdge(ReaderWay way) {
        EdgeIteratorState edge = graph.edge(0, 1);
        parsers.handleWayTags(edge.getEdge(), graph.getEdgeAccess(), way, em.createRelationFlags());
        return edge;
    }

    @Test
    public void testSidewalk() {
        CustomWeighting.Config p = CustomModelParser.createWeightingConfig(GHUtility.loadCustomModelFromJar("foot.json"), em);
        ReaderWay way = new ReaderWay(0L);
        way.setTag("highway", "primary");
        EdgeIteratorState edge = createEdge(way);
        assertEquals(0.8, p.getEdgeToPriorityMapping().get(edge, false), 0.01);

        // a sidewalk on one side counts for both directions
        way.setTag("sidewalk", "left");
        edge = createEdge(way);
        assertEquals(0.88, p.getEdgeToPriorityMapping().get(edge, false), 0.01);
        assertEquals(0.88, p.getEdgeToPriorityMapping().get(edge, true), 0.01);

        way.removeTag("sidewalk");
        way.setTag("foot", "use_sidepath");
        edge = createEdge(way);
        assertEquals(0.4, p.getEdgeToPriorityMapping().get(edge, false), 0.01);
    }

    @Test
    public void testAvoidPrivateNode() {
        CustomModel cm = CustomModel.merge(GHUtility.loadCustomModelFromJar("foot.json"),
                GHUtility.loadCustomModelFromJar("foot_avoid_private_node.json"));
        CustomWeighting.Config p = CustomModelParser.createWeightingConfig(cm, em);
        ReaderWay way = new ReaderWay(0L);
        way.setTag("highway", "residential");
        assertEquals(1.2, p.getEdgeToPriorityMapping().get(createEdge(way), false), 0.01);
        way.setTag("access", "private");
        assertEquals(0.12, p.getEdgeToPriorityMapping().get(createEdge(way), false), 0.01);
        way.setTag("access", "customers");
        assertEquals(0.12, p.getEdgeToPriorityMapping().get(createEdge(way), false), 0.01);
    }
}
