package com.graphhopper.routing.util.parsers;

import com.graphhopper.reader.ReaderWay;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class VehicleConditionsTest {
    private final VehicleConditions truck = new VehicleConditions(List.of("hgv", "motor_vehicle", "vehicle", "access"),
            Set.of("yes", "destination")).weight(26).height(3.7).width(2.55, 0.45).length(12);
    // the hgv specific limits apply only with the hgv key
    private final VehicleConditions noHgv = new VehicleConditions(List.of("motor_vehicle", "vehicle", "access"),
            Set.of("yes", "destination")).weight(26).height(3.7).width(2.55, 0.45).length(12);

    @Test
    public void conditional() {
        ReaderWay way = new ReaderWay(1);
        way.setTag("access:conditional", "no @ (weight > 7.5)");
        assertEquals("no", truck.getConditionalValue(way, "access"));
        assertNull(truck.getConditionalValue(way, "hgv"));
        way.setTag("access:conditional", "no @ (weight < 7.5)");
        assertNull(truck.getConditionalValue(way, "access"));
        // quirk: the equals sign is ignored
        way.setTag("access:conditional", "no @ weight>=26");
        assertNull(truck.getConditionalValue(way, "access"));
        way.setTag("access:conditional", "no @ (height>3.5t)");
        assertEquals("no", truck.getConditionalValue(way, "access"));
        // quirk: mirrors do not count
        way.setTag("access:conditional", "no @ (width > 2.7)");
        assertNull(truck.getConditionalValue(way, "access"));
        way.setTag("access:conditional", "no @ hgv");
        assertEquals("no", truck.getConditionalValue(way, "access"));
        way.setTag("access:conditional", "no @ psv");
        assertNull(truck.getConditionalValue(way, "access"));
        way.setTag("access:conditional", "none @ (maxweight)");
        assertEquals("none", truck.getConditionalValue(way, "access"));
        way.setTag("access:conditional", "destination @ (weight > 3.5)");
        assertEquals("destination", truck.getConditionalValue(way, "access"));
        way.setTag("access:conditional", "none @ destination");
        assertEquals("none", truck.getConditionalValue(way, "access"));
        way.setTag("access:conditional", "none @ private");
        assertNull(truck.getConditionalValue(way, "access"));
        // temporal, multiple and broken conditions are not evaluated
        way.setTag("access:conditional", "no @ (Mo-Fr 06:00-10:00)");
        assertNull(truck.getConditionalValue(way, "access"));
        way.setTag("access:conditional", "no @ (weight > 7.5); yes @ (Mo-Fr)");
        assertNull(truck.getConditionalValue(way, "access"));
        way.setTag("access:conditional", "no @ (weight > 7,5)");
        assertNull(truck.getConditionalValue(way, "access"));
        way.setTag("access:conditional", "no @ (weight >)");
        assertNull(truck.getConditionalValue(way, "access"));
    }

    @Test
    public void limits() {
        ReaderWay way = new ReaderWay(1);
        assertFalse(truck.exceedsLimits(way));
        way.setTag("maxweight", "26");
        assertFalse(truck.exceedsLimits(way));
        way.setTag("maxweight", "25.9t");
        assertTrue(truck.exceedsLimits(way));
        way.setTag("access:conditional", "yes @ (weight > 7.5)");
        assertFalse(truck.exceedsLimits(way));
        way.setTag("access:conditional", "no @ (weight > 7.5)");
        assertTrue(truck.exceedsLimits(way));
        way.setTag("maxweight:conditional", "none @ destination");
        assertFalse(truck.exceedsLimits(way));
        way.clearTags();

        way.setTag("maxgcweight", "20");
        assertTrue(truck.exceedsLimits(way));
        way.clearTags();

        // GB 7.5 t zones
        way.setTag("maxweightrating:hgv", "7.5");
        assertTrue(truck.exceedsLimits(way));
        assertFalse(noHgv.exceedsLimits(way));
        way.setTag("maxweightrating:hgv:conditional", "none @ delivery");
        assertTrue(truck.exceedsLimits(way));
        way.setTag("maxweightrating:hgv:conditional", "none @ destination");
        assertFalse(truck.exceedsLimits(way));
        // a lift applies to its own limit only
        way.setTag("maxweight", "7.5");
        assertTrue(truck.exceedsLimits(way));
        way.clearTags();
        way.setTag("maxweight:hgv", "7.5");
        assertTrue(truck.exceedsLimits(way));
        way.setTag("maxweight:hgv:conditional", "none @ destination");
        assertFalse(truck.exceedsLimits(way));
        way.clearTags();
        way.setTag("maxweightrating", "7.5");
        assertTrue(truck.exceedsLimits(way));
        way.setTag("hgv:conditional", "yes @ (weight > 7.5)");
        assertFalse(truck.exceedsLimits(way));
        way.clearTags();
        // actual axle load depends on the unknown payload
        way.setTag("maxaxleload", "4");
        assertFalse(truck.exceedsLimits(way));
        way.clearTags();

        way.setTag("height", "3.9");
        assertTrue(truck.exceedsLimits(way));
        way.setTag("height", "4");
        assertFalse(truck.exceedsLimits(way));
        way.setTag("maxheight", "default");
        assertFalse(truck.exceedsLimits(way));
        way.setTag("maxheight", "3.5");
        assertTrue(truck.exceedsLimits(way));
        way.setTag("maxheight:physical", "3 m");
        assertTrue(truck.exceedsLimits(way));
        way.setTag("bridge", "no");
        assertFalse(truck.exceedsLimits(way));
        way.clearTags();

        way.setTag("maxwidth:physical", "2.9");
        assertTrue(truck.exceedsLimits(way));
        way.setTag("maxwidth:physical", "3.1");
        assertFalse(truck.exceedsLimits(way));
        way.setTag("maxwidth", "6'6\"");
        assertTrue(truck.exceedsLimits(way));
        // mirrors count for maxwidth:physical only
        way.setTag("maxwidth", "8'6\"");
        assertFalse(truck.exceedsLimits(way));
        way.clearTags();
        // width needs a small margin
        way.setTag("width", "2.59");
        assertTrue(truck.exceedsLimits(way));
        way.setTag("width", "2.8");
        assertFalse(truck.exceedsLimits(way));
        way.clearTags();

        way.setTag("maxlength:hgv", "11");
        assertTrue(truck.exceedsLimits(way));
        assertFalse(noHgv.exceedsLimits(way));
        way.setTag("maxlength", "11");
        assertTrue(truck.exceedsLimits(way));
    }
}
