package com.graphhopper.routing.ev;

import java.util.Map;

import com.graphhopper.util.Helper;

/**
 * When the max_weight EncodedValue is not legally binding. E.g. if there is a sign that a delivery vehicle can access
 * the road (even if larger than maxweight tag) then DELIVERY of this enum will be set.
 */
public enum MaxWeightExcept {

    MISSING, DELIVERY, DESTINATION, FORESTRY;

    public static final String KEY = "max_weight_except";

    public static EnumEncodedValue<MaxWeightExcept> create() {
        return new EnumEncodedValue<>(MaxWeightExcept.KEY, MaxWeightExcept.class);
    }

    @Override
    public String toString() {
        return Helper.toLowerCase(super.toString());
    }

    private static final EnumLookup<MaxWeightExcept> LOOKUP = new EnumLookup<>(values(),
            Map.of("permit", DELIVERY, "private", DELIVERY));

    public static MaxWeightExcept find(String name) {
        return LOOKUP.getOrDefault(name, MISSING);
    }
}
