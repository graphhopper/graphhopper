package com.graphhopper.routing.ev;

public class BusAccess {
    public final static String KEY = "bus_access";

    public static EnumEncodedValue<VehicleAccess> create() {
        return new EnumEncodedValue<>(KEY, VehicleAccess.class, true);
    }

}
