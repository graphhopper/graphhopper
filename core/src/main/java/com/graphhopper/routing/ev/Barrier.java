package com.graphhopper.routing.ev;

import com.graphhopper.util.Helper;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The barrier node of a barrier edge, MISSING for all other edges. Sorted from open to closed, similar barrier values
 * are grouped by their default access, e.g. BOLLARD blocks motor vehicles only, STILE all vehicles and FENCE
 * everything. Unknown values like barrier=yes are GATE, the most frequent barrier.
 */
public enum Barrier {
    MISSING, KERB, TOLL_BOOTH, LIFT_GATE, GATE, BOLLARD, STILE, FENCE;

    public static final String KEY = "barrier";
    private static final Map<String, Barrier> VALUES = new HashMap<>();

    static {
        put(MISSING, "no");
        put(LIFT_GATE, "lift_gate");
        put(KERB, "kerb", "cattle_grid", "step");
        put(BOLLARD, "bollard", "block", "cycle_barrier", "chain", "rope", "log", "jersey_barrier", "planter",
                "motorcycle_barrier", "bus_trap", "sump_buster", "rock", "stone", "debris", "chicane", "bar",
                "barrier_board", "collision_protection", "tank_trap");
        put(STILE, "stile", "kissing_gate", "turnstile", "full-height_turnstile", "horse_stile", "footgate",
                "fallen_tree", "windfall");
        put(FENCE, "fence", "wall", "hedge", "retaining_wall", "city_wall", "ditch", "guard_rail");
        put(TOLL_BOOTH, "toll_booth");
    }

    private static void put(Barrier barrier, String... values) {
        for (String value : List.of(values)) VALUES.put(value, barrier);
    }

    public static EnumEncodedValue<Barrier> create() {
        return new EnumEncodedValue<>(KEY, Barrier.class);
    }

    @Override
    public String toString() {
        return Helper.toLowerCase(super.toString());
    }

    public static Barrier find(String name) {
        if (Helper.isEmpty(name))
            return MISSING;
        return VALUES.getOrDefault(name, GATE);
    }
}
