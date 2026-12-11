package com.graphhopper.routing.util;

import com.graphhopper.routing.ev.BooleanEncodedValue;
import com.graphhopper.routing.ev.DecimalEncodedValue;
import com.graphhopper.routing.ev.DecimalEncodedValueImpl;
import com.graphhopper.routing.ev.SimpleBooleanEncodedValue;
import com.graphhopper.storage.BaseGraph;
import com.graphhopper.util.EdgeIteratorState;
import com.graphhopper.util.shapes.GHPoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HeadingEdgeFilterTest {

    @Test
    public void getHeading() {
        GHPoint point = new GHPoint(55.67093, 12.577294);
        BooleanEncodedValue carAccessEnc = new SimpleBooleanEncodedValue("car_access", true);
        DecimalEncodedValue carSpeedEnc = new DecimalEncodedValueImpl("car_speed", 5, 5, false);
        EncodingManager em = EncodingManager.start().add(carAccessEnc).add(carSpeedEnc).build();
        BaseGraph g = new BaseGraph.Builder(em).create();
        EdgeIteratorState edge = g.edge(0, 1);
        g.getNodeAccess().setNode(0, 55.671044, 12.5771583);
        g.getNodeAccess().setNode(1, 55.6704136, 12.5784324);
        // GHUtility.setSpeed(50, 0, carAccessEnc, carSpeedEnc, edge.getFlags());
        assertEquals(131.2, HeadingEdgeFilter.getHeadingOfGeometryNearPoint(edge, point, 20), .1);
    }

    @Test
    public void acceptHeadingAcrossNorth() {
        BaseGraph g = new BaseGraph.Builder(4).create();
        g.getNodeAccess().setNode(0, 55.6700, 12.57730);
        g.getNodeAccess().setNode(1, 55.6720, 12.57726);
        g.getNodeAccess().setNode(2, 55.6720, 12.57734);
        GHPoint point = new GHPoint(55.6710, 12.57730);
        DirectedEdgeFilter forwardOnly = (edge, reverse) -> !reverse;
        DirectedEdgeFilter bothDirections = (edge, reverse) -> true;

        // slightly west of north
        EdgeIteratorState north = g.edge(0, 1);
        assertEquals(359.4, HeadingEdgeFilter.getHeadingOfGeometryNearPoint(north, point, 20), .1);
        assertTrue(new HeadingEdgeFilter(forwardOnly, 0, point).accept(north));
        assertTrue(new HeadingEdgeFilter(forwardOnly, 20, point).accept(north));
        assertFalse(new HeadingEdgeFilter(forwardOnly, 40, point).accept(north));
        assertFalse(new HeadingEdgeFilter(forwardOnly, 180, point).accept(north));
        assertFalse(new HeadingEdgeFilter(forwardOnly, 1, point).accept(north.detach(true)));
        assertTrue(new HeadingEdgeFilter(bothDirections, 1, point).accept(north.detach(true)));

        // slightly east of north
        EdgeIteratorState northEast = g.edge(0, 2);
        assertTrue(new HeadingEdgeFilter(forwardOnly, 340, point).accept(northEast));
        assertFalse(new HeadingEdgeFilter(forwardOnly, 320, point).accept(northEast));

        // south, matches a northern heading only in reverse
        EdgeIteratorState south = g.edge(2, 0);
        assertTrue(new HeadingEdgeFilter(bothDirections, 359, point).accept(south));
        assertFalse(new HeadingEdgeFilter(forwardOnly, 359, point).accept(south));
        assertFalse(new HeadingEdgeFilter(bothDirections, 90, point).accept(south));
    }
}
