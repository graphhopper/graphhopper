/*
 *  Licensed to GraphHopper GmbH under one or more contributor
 *  license agreements. See the NOTICE file distributed with this work for
 *  additional information regarding copyright ownership.
 *
 *  GraphHopper GmbH licenses this file to you under the Apache License,
 *  Version 2.0 (the "License"); you may not use this file except in
 *  compliance with the License. You may obtain a copy of the License at
 *
 *       http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */
package com.graphhopper.routing.util.parsers;

import com.graphhopper.reader.ReaderWay;

import java.util.*;
import java.util.function.Function;

import static com.graphhopper.routing.util.parsers.OSMTemporalAccessParser.getPermissiveTemporalValue;

/**
 * Finds the deciding access value of a way or barrier node for a mode: the value of the first restriction key (most
 * specific first) with a recognized value, where a conditional of the key beats its plain value and an implied default
 * (highway type, barrier type) is used if the key is absent or its value unknown. An implied restriction decides
 * like a tag, an implied permission only if no less specific key has a recognized value.
 */
class AccessResolver {
    static final Set<String> INTENDED = Set.of("yes", "designated", "official", "permissive");
    // access with a purpose: restricted unless the mode allows the value, see ModeAccessParser.Options.allow
    static final Set<String> PURPOSE = Set.of("destination", "customers", "delivery", "private", "permit", "service", "military");
    static final Set<String> RESTRICTED = Set.of("no", "restricted", "emergency", "agricultural", "forestry",
            "destination", "customers", "delivery", "private", "permit", "service", "military");
    private static final Set<String> VEHICLE_CLASSES = Set.of("agricultural", "forestry");
    private static final Map<String, String> MOTORROAD_DEFAULTS = Map.of("foot", "no", "bicycle", "no");
    static final Map<String, Map<String, String>> HIGHWAY_TYPE_DEFAULTS;
    static final Map<String, Map<String, String>> BARRIER_TYPE_DEFAULTS;

    static {
        // https://wiki.openstreetmap.org/wiki/OSM_tags_for_routing/Access_restrictions
        Map<String, Map<String, String>> m = new HashMap<>();
        // For implied bicycle defaults we use "dismount" rather than "no" on highways where
        // pushing a bike is physically reasonable (pedestrian streets, footways, stairs, indoor
        // corridors, station platforms). The motorway/motorway_link keep "no" because bikes are
        // legally prohibited even on foot.
        m.put("motorway", Map.of("motor_vehicle", "designated", "foot", "no", "bicycle", "no"));
        m.put("motorway_link", Map.of("motor_vehicle", "designated", "foot", "no", "bicycle", "no"));
        m.put("steps", Map.of("motor_vehicle", "no", "bicycle", "dismount", "foot", "designated"));
        m.put("footway", Map.of("motor_vehicle", "no", "bicycle", "dismount", "foot", "designated"));
        m.put("cycleway", Map.of("motor_vehicle", "no", "bicycle", "designated", "foot", "no"));
        m.put("pedestrian", Map.of("motor_vehicle", "no", "bicycle", "dismount", "foot", "designated"));
        m.put("path", Map.of("motor_vehicle", "no", "foot", "yes", "bicycle", "yes"));
        m.put("bridleway", Map.of("motor_vehicle", "no", "foot", "yes", "bicycle", "yes"));
        m.put("busway", Map.of("access", "no", "bus", "designated"));
        m.put("construction", Map.of("access", "no"));
        m.put("proposed", Map.of("access", "no"));
        m.put("raceway", Map.of("access", "no"));
        m.put("corridor", Map.of("motor_vehicle", "no", "bicycle", "no", "foot", "yes"));
        m.put("platform", Map.of("motor_vehicle", "no", "bicycle", "dismount", "foot", "yes"));
        HIGHWAY_TYPE_DEFAULTS = Map.copyOf(m);

        // https://wiki.openstreetmap.org/wiki/Key:barrier
        Map<String, Map<String, String>> b = new HashMap<>();
        b.put("fence", Map.of("access", "no"));
        b.put("wall", Map.of("access", "no"));
        b.put("hedge", Map.of("access", "no"));
        b.put("retaining_wall", Map.of("access", "no"));
        b.put("city_wall", Map.of("access", "no"));
        b.put("ditch", Map.of("access", "no"));
        b.put("kerb", Map.of("vehicle", "yes", "foot", "yes"));
        b.put("cattle_grid", Map.of("motor_vehicle", "yes", "foot", "yes", "bicycle", "yes"));
        b.put("bollard", Map.of("motor_vehicle", "no", "foot", "yes", "bicycle", "yes"));
        b.put("block", Map.of("motor_vehicle", "no", "foot", "yes", "bicycle", "yes"));
        b.put("log", Map.of("motor_vehicle", "no", "foot", "yes", "bicycle", "yes"));
        b.put("chain", Map.of("motor_vehicle", "no", "foot", "yes", "bicycle", "yes"));
        b.put("jersey_barrier", Map.of("motor_vehicle", "no", "foot", "yes", "bicycle", "yes"));
        b.put("cycle_barrier", Map.of("motor_vehicle", "no", "foot", "yes", "bicycle", "yes"));
        b.put("motorcycle_barrier", Map.of("motor_vehicle", "no", "foot", "yes", "bicycle", "yes"));
        b.put("bus_trap", Map.of("motor_vehicle", "no", "bus", "yes", "foot", "yes", "bicycle", "yes"));
        b.put("sump_buster", Map.of("motor_vehicle", "no", "bus", "yes", "foot", "yes", "bicycle", "yes"));
        b.put("kissing_gate", Map.of("vehicle", "no", "foot", "yes"));
        b.put("stile", Map.of("vehicle", "no", "foot", "yes"));
        b.put("turnstile", Map.of("vehicle", "no", "foot", "yes"));
        BARRIER_TYPE_DEFAULTS = Map.copyOf(b);
    }

    /**
     * @param value    the deciding value, empty if no key decided
     * @param keyIndex the index of the deciding restriction key, -1 if none
     */
    record Result(String value, int keyIndex) {
        static final Result NONE = new Result("", -1);
    }

    private final List<String> restrictionKeys;
    private final Set<String> allowed;
    private final Set<String> restricted;
    private final Function<ReaderWay, Map<String, String>> impliedDefaults;
    private final Map<String, Map<String, String>> barrierDefaults;
    private final VehicleConditions conditions;

    /**
     * @param impliedDefaults the access values implied by the way tags per restriction key, see osmDefaults
     * @param barrierDefaults the access values implied by a barrier node per barrier value and restriction key
     * @param conditions      evaluates key:conditional, null to ignore non-temporal conditionals
     */
    AccessResolver(List<String> restrictionKeys, Set<String> allowed, Set<String> restricted,
                          Function<ReaderWay, Map<String, String>> impliedDefaults,
                          Map<String, Map<String, String>> barrierDefaults, VehicleConditions conditions) {
        this.restrictionKeys = restrictionKeys;
        this.allowed = allowed;
        this.restricted = restricted;
        this.impliedDefaults = impliedDefaults;
        this.barrierDefaults = barrierDefaults;
        this.conditions = conditions;
    }

    /**
     * The access values implied by the highway type and motorroad=yes
     */
    static Map<String, String> osmDefaults(ReaderWay way) {
        String highwayValue = way.getTag("highway");
        Map<String, String> defaults = highwayValue == null ? Map.of() : HIGHWAY_TYPE_DEFAULTS.getOrDefault(highwayValue, Map.of());
        // special case motorroad=yes: it's not a highway=* value but a separate tag that implies foot=no, bicycle=no.
        if (way.hasTag("motorroad", "yes")) {
            Map<String, String> merged = new HashMap<>(defaults);
            MOTORROAD_DEFAULTS.forEach(merged::putIfAbsent);
            return merged;
        }
        return defaults;
    }

    List<String> getRestrictionKeys() {
        return restrictionKeys;
    }

    boolean isAllowed(String value) {
        return allowed.contains(value);
    }

    boolean isRestricted(String value) {
        return restricted.contains(value);
    }

    boolean isRecognized(String value) {
        return recognized(value) != null;
    }

    Result findDecidingValue(ReaderWay way) {
        return findDecidingValue(way, 0);
    }

    /**
     * @param firstIndex the index of the first restriction key to consider
     */
    Result findDecidingValue(ReaderWay way, int firstIndex) {
        Map<String, String> defaults = impliedDefaults.apply(way);
        Result impliedAllowed = null;
        for (int i = firstIndex; i < restrictionKeys.size(); i++) {
            String key = restrictionKeys.get(i);
            // a conditional of the same key beats its plain value, e.g. hgv:conditional=no @ (weight > 7.5) and hgv=yes
            String conditional = conditions == null ? null : conditions.getConditionalValue(way, key);
            // none @ destination lifts a restriction like yes
            if ("none".equals(conditional)) conditional = "yes";
            if (conditional != null && (allowed.contains(conditional) || restricted.contains(conditional)))
                return new Result(conditional, i);
            String explicit = recognized(way.getTag(key));
            // vehicle=no on a cycleway or busway is about the other vehicles, only access closes it
            if ("no".equals(explicit) && impliedAllowed != null && "designated".equals(impliedAllowed.value())
                    && i < restrictionKeys.size() - 1)
                continue;
            if (explicit != null)
                // e.g. cycleway and access=yes or vehicle=agricultural (allowed in addition) stays designated,
                // but path (implied bicycle=yes) and access=agricultural is agricultural
                return impliedAllowed != null && (INTENDED.contains(explicit)
                        || VEHICLE_CLASSES.contains(explicit) && "designated".equals(impliedAllowed.value()))
                        ? impliedAllowed : new Result(explicit, i);
            // unknown value — fall through to implied default for same key, then keep looking
            String implied = defaults.get(key);
            if (implied == null) continue;
            // e.g. busway: the implied bus=designated beats the implied access=no
            if (impliedAllowed != null) break;
            if (!allowed.contains(implied))
                return new Result(implied, i);
            // e.g. cycleway and access=no: the implied bicycle=designated does not open the way
            impliedAllowed = new Result(implied, i);
        }
        return impliedAllowed == null ? Result.NONE : impliedAllowed;
    }

    /**
     * @return the value of a permissive temporal conditional of the deciding or a more specific key that lifts the
     * restricted deciding value, otherwise null
     */
    String getLiftingValue(ReaderWay way, Result result) {
        return getPermissiveTemporalValue(way, result.keyIndex, restrictionKeys, allowed);
    }

    /**
     * @return the deciding value of the barrier node, empty if none. Like for ways an unknown value defers to the
     * next key and a value list like "agricultural;forestry" is split.
     */
    String findBarrierValue(Map<String, Object> nodeTags) {
        String barrierValue = nodeTags.containsKey("barrier") ? (String) nodeTags.get("barrier") : "";
        Map<String, String> defaults = barrierDefaults.getOrDefault(barrierValue, Map.of());
        String impliedAllowed = null;
        for (String key : restrictionKeys) {
            String explicit = recognized((String) nodeTags.get(key));
            // like for ways: e.g. the implied foot=yes of a chain does not open it if access=no
            if (explicit != null) return impliedAllowed != null && INTENDED.contains(explicit) ? impliedAllowed : explicit;
            String implied = defaults.get(key);
            if (implied == null) continue;
            if (impliedAllowed != null) break;
            if (!allowed.contains(implied)) return implied;
            impliedAllowed = implied;
        }
        return impliedAllowed == null ? "" : impliedAllowed;
    }

    /**
     * @return true if the barrier node with the given tags and deciding value blocks the mode
     */
    boolean isBarrier(Map<String, Object> nodeTags, String nodeValue) {
        // a locked barrier needs an explicit permission. destination passes too, the custom model can still avoid it
        return restricted.contains(nodeValue) || "yes".equals(nodeTags.get("locked"))
                && !INTENDED.contains(nodeValue) && !"destination".equals(nodeValue);
    }

    /**
     * @return true if the barrier closes the mode only via its access tags like a gate with vehicle=private and not
     * physically like a stile (implied vehicle=no) or a locked gate
     */
    boolean isLegalBarrier(Map<String, Object> nodeTags) {
        if ("yes".equals(nodeTags.get("locked"))) return false;
        Object barrier = nodeTags.get("barrier");
        return barrier == null || !restricted.contains(findBarrierValue(Map.of("barrier", barrier)));
    }

    /**
     * @return the allowed or restricted value of a tag like "yes;forestry" (allowed wins), null if unknown
     */
    private String recognized(String value) {
        if (value == null) return null;
        value = value.trim();
        if (allowed.contains(value)) return value;
        if (restricted.contains(value)) return value;
        if (value.indexOf(';') < 0) return null;
        String result = null;
        for (String raw : value.split(";")) {
            String v = raw.trim();
            if (allowed.contains(v)) return v;
            if (restricted.contains(v)) result = v;
        }
        return result;
    }
}
