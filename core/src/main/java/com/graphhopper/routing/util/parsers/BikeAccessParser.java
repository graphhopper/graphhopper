package com.graphhopper.routing.util.parsers;

import com.graphhopper.reader.ReaderWay;
import com.graphhopper.routing.ev.*;
import com.graphhopper.routing.util.FerrySpeedCalculator;
import com.graphhopper.routing.util.TransportationMode;
import com.graphhopper.routing.util.parsers.ModeAccessParser.Options;
import com.graphhopper.storage.IntsRef;
import com.graphhopper.util.PMap;

import java.util.*;
import java.util.function.Function;

import static com.graphhopper.routing.ev.VehicleAccess.DISMOUNT;
import static com.graphhopper.routing.ev.VehicleAccess.NO;
import static com.graphhopper.routing.util.parsers.AccessResolver.INTENDED;
import static com.graphhopper.routing.util.parsers.AccessResolver.PURPOSE;

/**
 * Writes the bike access: the value of the riding mode, and DISMOUNT where riding is restricted (also against a
 * oneway) but walking with the bike is allowed. Both modes are a ModeAccessParser, walking uses the foot rules.
 * <p>
 * A bike is pushed or carried through a kissing gate, stile or turnstile, use barrier == STILE to block them.
 */
public class BikeAccessParser implements TagParser {
    private static final Set<String> OPPOSITE_LANES = Set.of("opposite", "opposite_lane", "opposite_track");

    private final EnumEncodedValue<VehicleAccess> accessEnc;
    private final BooleanEncodedValue roundaboutEnc;
    private final ModeAccessParser riding;
    private final ModeAccessParser walking;
    private final AccessResolver resolver;

    public BikeAccessParser(EnumEncodedValue<VehicleAccess> accessEnc, BooleanEncodedValue roundaboutEnc, Options options) {
        this.accessEnc = accessEnc;
        this.roundaboutEnc = roundaboutEnc;
        riding = new ModeAccessParser(accessEnc, roundaboutEnc, options);
        resolver = riding.getResolver();
        // private and co. are not opened by getting off
        Set<String> restrict = new HashSet<>(PURPOSE);
        restrict.retainAll(options.getRestricted());
        Options walkingOptions = Options.foot().allow(Set.of(), restrict);
        // a cycleway is walked with the bike, e.g. against its oneway
        Function<ReaderWay, Map<String, String>> footDefaults = walkingOptions.impliedDefaults;
        walkingOptions.impliedDefaults(way -> {
            Map<String, String> defaults = footDefaults.apply(way);
            return way.hasTag("highway", "cycleway") && defaults.equals(Map.of("access", "no")) ? Map.of() : defaults;
        });
        Set<String> allow = new HashSet<>(PURPOSE);
        allow.retainAll(options.getAllowed());
        allow.retainAll(walkingOptions.getRestricted());
        walking = new ModeAccessParser(null, roundaboutEnc, walkingOptions.allow(allow, Set.of()));
    }

    public static BikeAccessParser create(EncodedValueLookup lookup, PMap properties) {
        return new BikeAccessParser(lookup.getEnumEncodedValue(VehicleAccess.key("bike"), VehicleAccess.class),
                lookup.getBooleanEncodedValue(Roundabout.KEY), ModeAccessParser.withProperties(options(), properties));
    }

    /**
     * The riding mode
     */
    public static Options options() {
        Map<String, Map<String, String>> barrierDefaults = new HashMap<>(AccessResolver.BARRIER_TYPE_DEFAULTS);
        barrierDefaults.keySet().removeAll(Set.of("kissing_gate", "stile", "turnstile"));
        Options options = new Options(OSMRoadAccessParser.toOSMRestrictions(TransportationMode.BIKE)).
                addAllowed("dismount", "use_sidepath").
                highways(Options.FOOT_HIGHWAYS).
                barrierDefaults(barrierDefaults).
                otherWays(way -> way.hasTag("railway", "platform") || way.hasTag("man_made", "pier")).
                // cycleway:*:oneway describes the cycle facility, not the carriageway: only no and the contraflow -1 lift the oneway
                contraflow(way -> way.hasTag("cycleway", OPPOSITE_LANES) || way.hasTag("cycleway:left", OPPOSITE_LANES)
                        || way.hasTag("cycleway:right", OPPOSITE_LANES) || way.hasTag("cycleway:left:oneway", "no", "-1")
                        || way.hasTag("cycleway:right:oneway", "no", "-1")).
                backwardLaneKeys(List.of("bicycle")).
                skipEmergency(false).
                impliedFerryAccess(true).
                valueRules(VALUE_RULES);
        return options.impliedDefaults(way -> {
            Map<String, String> defaults = defaults(way);
            // for now an implied no or dismount applies only if no restriction key is tagged, e.g. access=permissive
            // opens a footway and access=yes a bridleway in Germany (as in 11.x)
            if (!"no".equals(defaults.get("bicycle")) && !"dismount".equals(defaults.get("bicycle"))
                    || options.restrictionKeys.stream().noneMatch(way::hasTag))
                return defaults;
            defaults = new HashMap<>(defaults);
            defaults.remove("bicycle");
            return defaults;
        });
    }

    private static Map<String, String> defaults(ReaderWay way) {
        if (way.hasTag("railway", "platform")) return Map.of("bicycle", "dismount");
        Map<String, String> defaults = AccessResolver.osmDefaults(way);
        VehicleAccess country = OSMRoadAccessParser.BIKE_HANDLER.getAccess(way, way.getTag("country", Country.MISSING));
        if (country == null) return defaults;
        defaults = new HashMap<>(defaults);
        defaults.put("bicycle", country.toString());
        return defaults;
    }

    private static final ModeAccessParser.ValueRules VALUE_RULES = new ModeAccessParser.ValueRules() {
        @Override
        public AccessResolver.Result decide(AccessResolver resolver, ReaderWay way, AccessResolver.Result result) {
            if (result.keyIndex() < 0) return result;
            List<String> keys = resolver.getRestrictionKeys();
            // for now an allowed vehicle value does not open a way that access closes, e.g. access=private and
            // vehicle=destination (as in 11.x, where bike access only used bicycle and access)
            if ("vehicle".equals(keys.get(result.keyIndex())) && resolver.isAllowed(result.value())) {
                String access = resolver.recognized(way.getTag("access"));
                if (access != null && resolver.isRestricted(access)) result = new AccessResolver.Result(access, keys.indexOf("access"));
            }
            // for now a temporal conditional like bicycle:conditional=yes @ (Mo-Fr 06:00-11:00) lifts an implied dismount,
            // destination & co. not (as in 11.x)
            if ("dismount".equals(result.value()) && !way.hasTag(keys.get(result.keyIndex()))) {
                String lifting = resolver.getLiftingValue(way, result);
                if (lifting != null && INTENDED.contains(lifting)) result = new AccessResolver.Result(lifting, result.keyIndex());
            }
            return result;
        }

        @Override
        public String unlifted(ReaderWay way, AccessResolver.Result result) {
            // for now a private cycleway stays rideable (as in 11.x, avoided via bike_avoid_private)
            return "private".equals(result.value()) && way.hasTag("highway", "cycleway") ? "private" : null;
        }
    };

    public EnumEncodedValue<VehicleAccess> getAccessEnc() {
        return accessEnc;
    }

    @Override
    public String toString() {
        return accessEnc.getName();
    }

    @Override
    public void handleWayTags(int edgeId, EdgeIntAccess edgeIntAccess, ReaderWay way, IntsRef relationFlags) {
        boolean isRoundabout = roundaboutEnc.getBool(false, edgeId, edgeIntAccess);
        ModeAccessParser.Access ride = riding.getAccess(way, isRoundabout);
        VehicleAccess forward = ride.forward(), backward = ride.backward();
        if ((forward == NO || backward == NO) && isPushable(way, ride.blocked(), ride.value(), isRoundabout)) {
            if (forward == NO && walking.isForwardAccessible(way)) forward = DISMOUNT;
            if (backward == NO && walking.isBackwardAccessible(way, false)) backward = DISMOUNT;
        }
        // for now pushed against a oneway even if foot is not allowed (as in 11.x), except in a roundabout or on a ferry
        if (!isRoundabout && !FerrySpeedCalculator.isFerry(way) && (forward == NO) != (backward == NO)) {
            if (forward == NO) forward = DISMOUNT;
            else backward = DISMOUNT;
        }
        if (forward != NO) accessEnc.setEnum(false, edgeId, edgeIntAccess, forward);
        if (backward != NO) accessEnc.setEnum(true, edgeId, edgeIntAccess, backward);
    }

    /**
     * @return true if the closed direction of the way can be walked, except for ferries, the blocking rules and
     * against a roundabout. Private and co. stay restricted like for riding.
     */
    private boolean isPushable(ReaderWay way, boolean blocked, VehicleAccess value, boolean isRoundabout) {
        if (blocked) {
            // e.g. a lift gate with vehicle=forestry: the bike is pushed like the pedestrian walks
            Map<String, Object> nodeTags = ModeAccessParser.getBarrierTags(way);
            if (riding.isWayBlocked(way) || !resolver.isLegalBarrier(nodeTags)
                    || isClosedByTag(nodeTags::get) || isWayClosed(way))
                return false;
        } else if (isRoundabout || FerrySpeedCalculator.isFerry(way)
                || value == NO && isWayClosed(way)) {
            return false;
        }
        return !walking.isBlocked(way) && walking.getValue(way) != NO;
    }

    /**
     * @return true if a tag, a motorway or motorroad or, without access tags, the country default like bicycle=no for a
     * bridleway in Germany closes the way: for now no pushing there (as in 11.x)
     */
    private boolean isWayClosed(ReaderWay way) {
        if (isClosedByTag(way::getTag)) return true;
        if (way.hasTag("motorroad", "yes") || way.hasTag("highway", "motorway", "motorway_link")) return true;
        return resolver.getRestrictionKeys().stream().noneMatch(key -> resolver.isRecognized(way.getTag(key)))
                && OSMRoadAccessParser.BIKE_HANDLER.getAccess(way, way.getTag("country", Country.MISSING)) == NO;
    }

    /**
     * @return true if an explicit bicycle or access tag closes the way or barrier: for now no pushing there (as in 11.x).
     * For now also for vehicle=no of a way or barrier, which was closed via bike_road_access.
     */
    private boolean isClosedByTag(Function<String, Object> tags) {
        for (String key : resolver.getRestrictionKeys()) {
            if (!(tags.apply(key) instanceof String tag)) continue;
            String value = resolver.recognized(tag);
            if (value == null) continue;
            // only bicycle and access decide (as in 11.x), vehicle=forestry & co. defer to access
            if ("vehicle".equals(key)) {
                if ("no".equals(value)) return true;
                continue;
            }
            if (resolver.isRestricted(value)) return true;
            if (resolver.isAllowed(value)) return false;
        }
        return false;
    }
}
