package com.graphhopper.routing.ev;

import org.junit.jupiter.api.Test;

import static com.graphhopper.routing.ev.VehicleAccess.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class VehicleAccessTest {

    @Test
    void find() {
        assertEquals(PRIVATE, VehicleAccess.find("permit"));
        assertEquals(PRIVATE, VehicleAccess.find("service"));
        assertEquals(DESIGNATED, VehicleAccess.find("official"));
        assertEquals(CUSTOMERS, VehicleAccess.find("customers"));
        assertEquals(YES, VehicleAccess.find("permissive"));
        assertEquals(YES, VehicleAccess.find("unknown"));
        assertEquals(YES, VehicleAccess.find(""));
        assertEquals(YES, VehicleAccess.find(null));
    }
}
