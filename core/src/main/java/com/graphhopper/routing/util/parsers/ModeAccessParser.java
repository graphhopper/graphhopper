package com.graphhopper.routing.util.parsers;

import com.graphhopper.reader.ReaderWay;
import com.graphhopper.routing.ev.*;
import com.graphhopper.routing.util.FerrySpeedCalculator;
import com.graphhopper.routing.util.TransportationMode;
import com.graphhopper.storage.IntsRef;
import com.graphhopper.util.PMap;

import java.util.*;
import java.util.function.Function;
import java.util.function.Predicate;

import static com.graphhopper.routing.util.parsers.AccessResolver.INTENDED;
import static com.graphhopper.routing.util.parsers.AccessResolver.PURPOSE;
import static com.graphhopper.routing.util.parsers.AccessResolver.RESTRICTED;

/**
 * Writes the access of a mode per direction: NO or the deciding access value like YES, DESTINATION or DISMOUNT.
 * Blocking rules, then the AccessResolver, barrier nodes, ferries and the direction.
 */
public class ModeAccessParser implements TagParser {
    private static final Set<String> ONEWAYS_FW = Set.of("yes", "true", "1");
    private static final List<String> LARGER_VEHICLES = List.of("motorcar", "hgv");
    private static final Set<String> OPPOSITE_LANES = Set.of("opposite", "opposite_lane", "opposite_track");
    private static final Set<String> SIDEWALKS = Set.of("yes", "both", "left", "right");
    private static final Set<String> NO_SIDEWALKS = Set.of("no", "none", "separate");

    /**
     * Everything that distinguishes one mode from another. The defaults describe a generic mode without
     * dimensions; a car-like vehicle restricts highways, adds dimensions etc.
     */
    public static class Options {
        public static final Set<String> CAR_HIGHWAYS = Set.of("motorway", "motorway_link", "trunk", "trunk_link",
                "primary", "primary_link", "secondary", "secondary_link", "tertiary", "tertiary_link",
                "unclassified", "residential", "living_street", "service", "road", "track", "pedestrian");
        public static final Set<String> CAR_BARRIERS = Set.of("kissing_gate", "fence", "bollard", "stile", "turnstile",
                "cycle_barrier", "motorcycle_barrier", "block", "bus_trap", "sump_buster", "jersey_barrier");
        static final Predicate<ReaderWay> IMPASSABLE = way -> way.hasTag("highway") && (way.hasTag("impassable", "yes") || way.hasTag("status", "impassable"));
        static final Predicate<ReaderWay> EMERGENCY_ACCESS = way -> way.hasTag("highway", "service") && way.hasTag("service", "emergency_access");
        public static final Set<String> FOOT_HIGHWAYS = Set.of("footway", "path", "steps", "pedestrian", "living_street",
                "track", "residential", "service", "platform", "trunk", "trunk_link", "primary", "primary_link",
                "secondary", "secondary_link", "tertiary", "tertiary_link", "cycleway", "unclassified", "road", "bridleway");
        public static final Set<String> BIKE_HIGHWAYS;

        static {
            Set<String> set = new HashSet<>(FOOT_HIGHWAYS);
            set.addAll(List.of("motorway", "motorway_link"));
            BIKE_HIGHWAYS = Set.copyOf(set);
        }

        final List<String> restrictionKeys;
        Set<String> allowed = INTENDED;
        Set<String> restricted = RESTRICTED;
        final List<Predicate<ReaderWay>> blocked = new ArrayList<>(List.of(IMPASSABLE, EMERGENCY_ACCESS));
        Set<String> highways;
        Function<ReaderWay, Map<String, String>> impliedDefaults = AccessResolver::osmDefaults;
        Map<String, Map<String, String>> barrierDefaults = AccessResolver.BARRIER_TYPE_DEFAULTS;
        List<String> backwardLaneKeys = List.of();
        boolean impliedFerryAccess;
        boolean separateSidewalk;
        VehicleConditions conditions;
        Predicate<ReaderWay> otherWays = way -> false;
        Predicate<ReaderWay> oneway = way -> true;
        Predicate<ReaderWay> contraflow = way -> false;
        Options dismount;
        Set<String> storeAsYes = Set.of();
        int directionKeys = Integer.MAX_VALUE;

        /**
         * A motor vehicle like the car, see createCar: highway allowlist, pedestrian only if explicitly allowed. The
         * country defaults with destination apply like an implied motor_vehicle=destination if no restriction key is
         * tagged, e.g. a living street in Austria. For now not the other country defaults like forestry for a track in
         * Austria (as in 11.x).
         */
        public static Options motorVehicle(List<String> restrictionKeys) {
            return new Options(restrictionKeys).
                    highways(CAR_HIGHWAYS).
                    impliedDefaults(way -> way.hasTag("highway", "pedestrian") ? Map.of("access", "no")
                            : restrictionKeys.stream().noneMatch(way::hasTag)
                            && OSMRoadAccessParser.CAR_HANDLER.getAccess(way, way.getTag("country", Country.MISSING)) == RoadAccess.DESTINATION
                            ? Map.of("motor_vehicle", "destination") : Map.of()).
                    barrierDefaults(barriers(CAR_BARRIERS)).
                    impliedFerryAccess(true);
        }

        /**
         * The pedestrian: destination, customers, delivery, agricultural and forestry do not restrict walking. The
         * highway allowlist is only an implied foot=no so that an explicit tag or a sidewalk opens the way. Oneway
         * applies only for steps and ferries.
         */
        public static Options foot() {
            return foot(false);
        }

        /**
         * @param pushing true for the pedestrian pushing a bike: a cycleway is used e.g. against its oneway
         */
        private static Options foot(boolean pushing) {
            Options options = new Options(OSMRoadAccessParser.toOSMRestrictions(TransportationMode.FOOT)).
                    allow(Set.of("delivery", "agricultural", "forestry"), Set.of()).
                    storeAsYes(Set.of("delivery", "agricultural", "forestry")).
                    blocked(way -> way.hasTag("highway", "via_ferrata")).
                    otherWays(way -> way.hasTag("railway", "platform") || way.hasTag("man_made", "pier")).
                    oneway(way -> way.hasTag("highway", "steps") || FerrySpeedCalculator.isFerry(way)).
                    skipEmergency(false).
                    // access:backward=no is about vehicles e.g. in a oneway with a bus contraflow
                    directionKeys(1).
                    impliedFerryAccess(true);
            options.separateSidewalk = true;
            return options.addAllowed("use_sidepath").impliedDefaults(way -> {
                String highway = way.getTag("highway");
                if (highway == null) return Map.of();
                Map<String, String> defaults;
                VehicleAccess country = OSMRoadAccessParser.FOOT_HANDLER.getAccess(way, way.getTag("country", Country.MISSING));
                if (country != null) {
                    defaults = Map.of("foot", country.toString());
                } else {
                    // the foot=no of a cycleway is opened by access=yes or designated too, same for the indoor corridor
                    defaults = "corridor".equals(highway) || "cycleway".equals(highway) && !pushing ? Map.of("access", "no")
                            : "cycleway".equals(highway) ? Map.of() : AccessResolver.HIGHWAY_TYPE_DEFAULTS.getOrDefault(highway, Map.of());
                    if (!defaults.containsKey("foot") && !defaults.containsKey("access") && !way.hasTag("sidewalk", SIDEWALKS))
                        // an unknown highway like elevator or rest_area is opened by access=yes too
                        defaults = way.hasTag("motorroad", "yes") ? Map.of("foot", "no") : FOOT_HIGHWAYS.contains(highway) ? Map.of() : Map.of("access", "no");
                }
                if (!"no".equals(defaults.get("foot")) && (!defaults.containsKey("access") || "cycleway".equals(highway))
                        && hasSeparateSidewalk(way))
                    return Map.of("foot", "use_sidepath");
                return defaults;
            });
        }

        /**
         * The bicycle: where riding is restricted (also against a oneway) but walking is allowed the value is
         * DISMOUNT, see dismount.
         *
         * A bike is pushed or carried through a kissing gate, stile or turnstile, use barrier == STILE to block them.
         */
        public static Options bike() {
            Map<String, Map<String, String>> barrierDefaults = new HashMap<>(AccessResolver.BARRIER_TYPE_DEFAULTS);
            barrierDefaults.keySet().removeAll(Set.of("kissing_gate", "stile", "turnstile"));
            Options options = new Options(OSMRoadAccessParser.toOSMRestrictions(TransportationMode.BIKE)).
                    addAllowed("dismount", "use_sidepath").
                    highways(BIKE_HIGHWAYS).
                    barrierDefaults(barrierDefaults).
                    otherWays(way -> way.hasTag("railway", "platform") || way.hasTag("man_made", "pier")).
                    // cycleway:*:oneway describes the cycle facility, not the carriageway: only no and the contraflow -1 lift the oneway
                    contraflow(way -> way.hasTag("cycleway", OPPOSITE_LANES) || way.hasTag("cycleway:left", OPPOSITE_LANES)
                            || way.hasTag("cycleway:right", OPPOSITE_LANES) || way.hasTag("cycleway:left:oneway", "no", "-1")
                            || way.hasTag("cycleway:right:oneway", "no", "-1")).
                    backwardLaneKeys(List.of("bicycle")).
                    skipEmergency(false).
                    impliedFerryAccess(true).
                    dismount(foot(true));
            return options.impliedDefaults(way -> {
                Map<String, String> defaults = bikeDefaults(way);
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

        private static Map<String, String> bikeDefaults(ReaderWay way) {
            if (way.hasTag("railway", "platform")) return Map.of("bicycle", "dismount");
            Map<String, String> defaults = AccessResolver.osmDefaults(way);
            VehicleAccess country = OSMRoadAccessParser.BIKE_HANDLER.getAccess(way, way.getTag("country", Country.MISSING));
            if (country == null) return defaults;
            defaults = new HashMap<>(defaults);
            defaults.put("bicycle", country.toString());
            return defaults;
        }

        /**
         * @return barrier defaults that block every mode unless a restriction key allows it
         */
        public static Map<String, Map<String, String>> barriers(Set<String> barriers) {
            Map<String, Map<String, String>> result = new HashMap<>();
            for (String barrier : barriers) result.put(barrier, Map.of("access", "no"));
            return result;
        }

        public Options(List<String> restrictionKeys) {
            this.restrictionKeys = restrictionKeys;
            allow(Set.of("destination", "customers"), Set.of());
            impliedFerryAccess = restrictionKeys.contains("motorcar");
        }

        /**
         * Moves the given values from restricted to allowed (allow) or adds them to restricted (restrict). The
         * values with a purpose (destination, customers, delivery, private, permit, service, military) can be
         * moved both ways.
         */
        public Options allow(Set<String> allow, Set<String> restrict) {
            Set<String> allowed = new HashSet<>(this.allowed), restricted = new HashSet<>(this.restricted);
            for (String value : allow) {
                if (restricted.remove(value))
                    allowed.add(value);
                else if (!allowed.contains(value))
                    throw new IllegalArgumentException("cannot allow '" + value + "' — not a known restricted value");
            }
            for (String value : restrict) {
                if (allowed.contains(value) && !PURPOSE.contains(value))
                    throw new IllegalArgumentException("cannot restrict '" + value + "' — it is an allowed value");
                allowed.remove(value);
                restricted.add(value);
            }
            return values(allowed, restricted);
        }

        private Options addAllowed(String... values) {
            Set<String> allowed = new HashSet<>(this.allowed);
            allowed.addAll(List.of(values));
            return values(allowed, restricted);
        }

        public Options values(Set<String> allowed, Set<String> restricted) {
            this.allowed = Set.copyOf(allowed);
            this.restricted = Set.copyOf(restricted);
            return this;
        }

        public Set<String> getAllowed() {
            return allowed;
        }

        public Set<String> getRestricted() {
            return restricted;
        }

        /**
         * @param values allowed values that say nothing about this mode like agricultural for foot and are stored as YES
         */
        public Options storeAsYes(Set<String> values) {
            this.storeAsYes = values;
            return this;
        }

        /**
         * @param count the number of leading restriction keys whose :forward and :backward tags are evaluated
         */
        public Options directionKeys(int count) {
            this.directionKeys = count;
            return this;
        }

        public Options skipEmergency(boolean skipEmergency) {
            blocked.remove(EMERGENCY_ACCESS);
            if (skipEmergency) blocked.add(EMERGENCY_ACCESS);
            return this;
        }

        /**
         * @param blocked an additional rule that closes the way regardless of its access values
         */
        public Options blocked(Predicate<ReaderWay> blocked) {
            this.blocked.add(blocked);
            return this;
        }

        /**
         * @param highways the accepted highway values, every other highway is blocked, null for all
         */
        public Options highways(Set<String> highways) {
            this.highways = highways;
            return this;
        }

        List<Predicate<ReaderWay>> blockingRules() {
            List<Predicate<ReaderWay>> rules = new ArrayList<>(blocked);
            if (highways != null)
                rules.add(way -> way.hasTag("highway") && !way.hasTag("highway", highways));
            return rules;
        }

        /**
         * @param impliedDefaults the access values implied by the way tags, per restriction key
         */
        public Options impliedDefaults(Function<ReaderWay, Map<String, String>> impliedDefaults) {
            this.impliedDefaults = impliedDefaults;
            return this;
        }

        /**
         * @param barrierDefaults the access values implied by a barrier node, per barrier value and restriction key
         */
        public Options barrierDefaults(Map<String, Map<String, String>> barrierDefaults) {
            this.barrierDefaults = barrierDefaults;
            return this;
        }

        /**
         * @param backwardLaneKeys the keys like psv for which a lane against the oneway opens the backward direction,
         *                         e.g. oneway:psv=no, psv=opposite_lane, lanes:psv:backward=1 or psv:backward=yes
         */
        public Options backwardLaneKeys(List<String> backwardLaneKeys) {
            this.backwardLaneKeys = backwardLaneKeys;
            return this;
        }

        /**
         * @param impliedFerryAccess true if a ferry without access tags is accessible (unless only a smaller mode,
         *                           i.e. foot or bicycle, is tagged) and, unless hgv is a restriction key, if motorcar
         *                           or else hgv is yes, default: true if motorcar is a restriction key
         */
        public Options impliedFerryAccess(boolean impliedFerryAccess) {
            this.impliedFerryAccess = impliedFerryAccess;
            return this;
        }

        /**
         * @param otherWays the accepted ways without highway tag, ferries are always accepted
         */
        public Options otherWays(Predicate<ReaderWay> otherWays) {
            this.otherWays = otherWays;
            return this;
        }

        /**
         * @param oneway the ways where oneway=yes, the implied oneway of a motorway and the roundabout apply to this
         *               mode, default: all
         */
        public Options oneway(Predicate<ReaderWay> oneway) {
            this.oneway = oneway;
            return this;
        }

        /**
         * @param contraflow the ways that are open in both directions regardless of a oneway
         */
        public Options contraflow(Predicate<ReaderWay> contraflow) {
            this.contraflow = contraflow;
            return this;
        }

        /**
         * @param dismount the mode (foot) used after getting off: a direction that is restricted for this mode but
         *                 open for the dismount mode gets the value DISMOUNT, except for ferries, barriers, the blocking
         *                 rules and against a roundabout. Private and co. stay restricted like for this mode.
         */
        public Options dismount(Options dismount) {
            this.dismount = dismount;
            return this;
        }

        /**
         * @return the vehicle dimensions of this mode: ways with a lower limit like maxweight are blocked and the
         * non-temporal conditionals are evaluated. Call it after the allowed values are final.
         */
        public VehicleConditions createConditions() {
            VehicleConditions conditions = new VehicleConditions(restrictionKeys, allowed);
            this.conditions = conditions;
            blocked(way -> way.hasTag("highway") && conditions.exceedsLimits(way));
            return conditions;
        }
    }

    private final List<String> vehicleForward;
    private final List<String> vehicleBackward;
    private final List<String> onewayModeKeys;
    private final List<String> smallerModeKeys;
    private final EnumEncodedValue<VehicleAccess> accessEnc;
    private final BooleanEncodedValue roundaboutEnc;
    private final AccessResolver resolver;
    private final List<Predicate<ReaderWay>> blockingRules;
    private final boolean largerVehicleFerryAccess;
    private final Options options;
    private final ModeAccessParser dismount;

    public ModeAccessParser(EnumEncodedValue<VehicleAccess> accessEnc, BooleanEncodedValue roundaboutEnc, Options options) {
        this.accessEnc = accessEnc;
        this.roundaboutEnc = roundaboutEnc;
        this.options = options;
        resolver = new AccessResolver(options.restrictionKeys, options.allowed, options.restricted,
                options.impliedDefaults, options.barrierDefaults, options.conditions);
        blockingRules = options.blockingRules();
        largerVehicleFerryAccess = options.impliedFerryAccess && !options.restrictionKeys.contains("hgv");
        vehicleForward = options.restrictionKeys.stream().limit(options.directionKeys).map(r -> r + ":forward").toList();
        vehicleBackward = options.restrictionKeys.stream().limit(options.directionKeys).map(r -> r + ":backward").toList();
        onewayModeKeys = options.restrictionKeys.stream().map(r -> "oneway:" + r).toList();
        smallerModeKeys = options.restrictionKeys.contains("foot") ? List.of()
                : options.restrictionKeys.contains("bicycle") ? List.of("foot") : List.of("foot", "bicycle");
        if (options.dismount == null) {
            dismount = null;
        } else {
            // private and co. are not opened by getting off
            Set<String> restrict = new HashSet<>(PURPOSE);
            restrict.retainAll(options.restricted);
            Options dismountOptions = options.dismount.allow(Set.of(), restrict);
            Set<String> allow = new HashSet<>(PURPOSE);
            allow.retainAll(options.allowed);
            allow.retainAll(dismountOptions.restricted);
            dismount = new ModeAccessParser(null, roundaboutEnc, dismountOptions.allow(allow, Set.of()));
        }
    }

    public ModeAccessParser(List<String> restrictionKeys, EnumEncodedValue<VehicleAccess> accessEnc,
                            boolean skipEmergency, BooleanEncodedValue roundaboutEnc,
                            Set<String> allow, Set<String> restrict) {
        this(accessEnc, roundaboutEnc, new Options(restrictionKeys).skipEmergency(skipEmergency).allow(allow, restrict));
    }

    public ModeAccessParser(List<String> restrictionKeys, EnumEncodedValue<VehicleAccess> accessEnc,
                            boolean skipEmergency, BooleanEncodedValue roundaboutEnc) {
        this(restrictionKeys, accessEnc, skipEmergency, roundaboutEnc, Set.of(), Set.of());
    }

    /**
     * The car: Options.motorVehicle, block_private=false allows private, permit and service. Further values can be
     * moved with allow and restrict.
     */
    public static ModeAccessParser createCar(EncodedValueLookup lookup, PMap properties) {
        return create(lookup, "car", Options.motorVehicle(OSMRoadAccessParser.toOSMRestrictions(TransportationMode.CAR)), properties);
    }

    public static ModeAccessParser createFoot(EncodedValueLookup lookup, PMap properties) {
        return create(lookup, "foot", Options.foot(), properties);
    }

    public static ModeAccessParser createBike(EncodedValueLookup lookup, PMap properties) {
        return create(lookup, "bike", Options.bike(), properties);
    }

    private static ModeAccessParser create(EncodedValueLookup lookup, String name, Options options, PMap properties) {
        Set<String> allow = new HashSet<>(PMap.toSet(properties.getString("allow", "")));
        if (!properties.getBool("block_private", true)) allow.addAll(List.of("private", "permit", "service"));
        options.allow(allow, PMap.toSet(properties.getString("restrict", "")));
        return new ModeAccessParser(lookup.getEnumEncodedValue(VehicleAccess.key(name), VehicleAccess.class),
                lookup.getBooleanEncodedValue(Roundabout.KEY), options);
    }

    public List<String> getRestrictionKeys() {
        return resolver.getRestrictionKeys();
    }

    public EnumEncodedValue<VehicleAccess> getAccessEnc() {
        return accessEnc;
    }

    @Override
    public String toString() {
        return accessEnc.getName();
    }

    @Override
    public void handleWayTags(int edgeId, EdgeIntAccess edgeIntAccess, ReaderWay way, IntsRef relationFlags) {
        boolean blocked = isBlocked(way);
        boolean isRoundabout = roundaboutEnc.getBool(false, edgeId, edgeIntAccess);
        VehicleAccess value = blocked ? VehicleAccess.NO : getValue(way);
        VehicleAccess forward = value != VehicleAccess.NO && isForwardAccessible(way) ? getDirectionValue(way, vehicleForward, value) : VehicleAccess.NO;
        VehicleAccess backward = value != VehicleAccess.NO && isBackwardAccessible(way, isRoundabout) ? getDirectionValue(way, vehicleBackward, value) : VehicleAccess.NO;
        // only a bike has a dismount mode: it is pushed where riding is closed but walking is open
        if (dismount != null && (forward == VehicleAccess.NO || backward == VehicleAccess.NO) && isPushable(way, blocked, value, isRoundabout)) {
            if (forward == VehicleAccess.NO && dismount.isForwardAccessible(way)) forward = VehicleAccess.DISMOUNT;
            if (backward == VehicleAccess.NO && dismount.isBackwardAccessible(way, false)) backward = VehicleAccess.DISMOUNT;
        }
        // for now pushed against a oneway even if foot is not allowed (as in 11.x), except in a roundabout or on a ferry
        if (dismount != null && !isRoundabout && !FerrySpeedCalculator.isFerry(way)
                && (forward == VehicleAccess.NO) != (backward == VehicleAccess.NO)) {
            if (forward == VehicleAccess.NO) forward = VehicleAccess.DISMOUNT;
            else backward = VehicleAccess.DISMOUNT;
        }
        // a separate sidewalk makes every open value USE_SIDEPATH, also foot=yes or private (as in 11.x)
        if (options.separateSidewalk && hasSeparateSidewalk(way)) {
            if (forward != VehicleAccess.NO) forward = VehicleAccess.USE_SIDEPATH;
            if (backward != VehicleAccess.NO) backward = VehicleAccess.USE_SIDEPATH;
        }
        if (forward != VehicleAccess.NO) accessEnc.setEnum(false, edgeId, edgeIntAccess, forward);
        if (backward != VehicleAccess.NO) accessEnc.setEnum(true, edgeId, edgeIntAccess, backward);
    }

    /**
     * @return true if the closed direction of the way can be used with the dismount mode, see Options.dismount
     */
    private boolean isPushable(ReaderWay way, boolean blocked, VehicleAccess value, boolean isRoundabout) {
        if (blocked) {
            // e.g. a lift gate with vehicle=forestry: the bike is pushed like the pedestrian walks
            Map<String, Object> nodeTags = getBarrierTags(way);
            if (isWayBlocked(way) || !resolver.isLegalBarrier(nodeTags)
                    || isClosedByTag(nodeTags::get, true) || isWayClosed(way))
                return false;
        } else if (isRoundabout || FerrySpeedCalculator.isFerry(way)
                || value == VehicleAccess.NO && isWayClosed(way)) {
            return false;
        }
        return !dismount.isBlocked(way) && dismount.getValue(way) != VehicleAccess.NO;
    }

    private static boolean hasSeparateSidewalk(ReaderWay way) {
        return way.hasTag("sidewalk", "separate") || way.hasTag("sidewalk:both", "separate")
                || way.hasTag("sidewalk:left", "separate") && way.hasTag("sidewalk:right", NO_SIDEWALKS)
                || way.hasTag("sidewalk:right", "separate") && way.hasTag("sidewalk:left", NO_SIDEWALKS);
    }

    /**
     * @return true if a tag, a motorway or motorroad or, without access tags, the country default like bicycle=no for a
     * bridleway in Germany closes the way: for now no pushing there (as in 11.x)
     */
    private boolean isWayClosed(ReaderWay way) {
        if (isClosedByTag(way::getTag, true)) return true;
        if (way.hasTag("motorroad", "yes") || way.hasTag("highway", "motorway", "motorway_link")) return true;
        return resolver.getRestrictionKeys().stream().noneMatch(key -> resolver.isRecognized(way.getTag(key)))
                && OSMRoadAccessParser.BIKE_HANDLER.getAccess(way, way.getTag("country", Country.MISSING)) == VehicleAccess.NO;
    }

    /**
     * @return true if an explicit bicycle or access tag closes the way or barrier: for now no pushing there (as in 11.x).
     * For now also for vehicle=no of a way or barrier, which was closed via bike_road_access.
     */
    private boolean isClosedByTag(Function<String, Object> tags, boolean vehicleNo) {
        for (String key : resolver.getRestrictionKeys()) {
            if (!(tags.apply(key) instanceof String tag)) continue;
            String value = resolver.recognized(tag);
            if (value == null) continue;
            // only bicycle and access decide (as in 11.x), vehicle=forestry & co. defer to access
            if ("vehicle".equals(key)) {
                if (vehicleNo && "no".equals(value)) return true;
                continue;
            }
            if (resolver.isRestricted(value)) return true;
            if (resolver.isAllowed(value)) return false;
        }
        return false;
    }

    /**
     * @return true if the way is closed regardless of its access value: no way of this mode, a blocking rule or a
     * barrier node
     */
    private boolean isBlocked(ReaderWay way) {
        if (isWayBlocked(way)) return true;
        Map<String, Object> nodeTags = getBarrierTags(way);
        return nodeTags != null && resolver.isBarrier(nodeTags, resolver.findBarrierValue(nodeTags));
    }

    private boolean isWayBlocked(ReaderWay way) {
        // don't want platforms and other random stuff here for now
        if (!way.hasTag("highway") && !FerrySpeedCalculator.isFerry(way) && !options.otherWays.test(way))
            return true;
        for (Predicate<ReaderWay> rule : blockingRules)
            if (rule.test(way))
                return true;
        return false;
    }

    private static Map<String, Object> getBarrierTags(ReaderWay way) {
        if (!way.hasTag("gh:barrier_edge") || !way.hasTag("node_tags")) return null;
        List<Map<String, Object>> nodeTags = way.getTag("node_tags", null);
        return nodeTags.get(0);
    }

    /**
     * @return the deciding access value of a way that is not blocked, NO if it is restricted
     */
    private VehicleAccess getValue(ReaderWay way) {
        AccessResolver.Result result = resolver.findDecidingValue(way);
        // use_sidepath does not open a way that is closed otherwise like a construction site or a motorroad, except a cycleway
        if ("use_sidepath".equals(result.value()) && !way.hasTag("highway", "cycleway")) {
            if (way.hasTag("motorroad", "yes") || way.hasTag("highway", "motorway", "motorway_link")) return VehicleAccess.NO;
            AccessResolver.Result other = resolver.findDecidingValue(way, result.keyIndex() + 1);
            if (resolver.isRestricted(other.value())) result = other;
        }
        // for now an allowed vehicle value does not open a bike way that access closes, e.g. access=private and
        // vehicle=destination (as in 11.x, where bike access only used bicycle and access)
        List<String> keys = resolver.getRestrictionKeys();
        if (dismount != null && result.keyIndex() >= 0 && "vehicle".equals(keys.get(result.keyIndex())) && resolver.isAllowed(result.value())) {
            String access = resolver.recognized(way.getTag("access"));
            if (access != null && resolver.isRestricted(access)) result = new AccessResolver.Result(access, keys.indexOf("access"));
        }
        // for now a temporal conditional like bicycle:conditional=yes @ (Mo-Fr 06:00-11:00) lifts an implied dismount,
        // destination & co. not (as in 11.x)
        if (dismount != null && "dismount".equals(result.value()) && result.keyIndex() >= 0 && !way.hasTag(keys.get(result.keyIndex()))) {
            String lifting = resolver.getLiftingValue(way, result);
            if (lifting != null && INTENDED.contains(lifting)) result = new AccessResolver.Result(lifting, result.keyIndex());
        }
        String value = result.value();
        boolean lifted = false;
        if (resolver.isRestricted(value)) {
            value = resolver.getLiftingValue(way, result);
            // for now a private cycleway stays rideable for bikes (as in 11.x, avoided via bike_avoid_private)
            if (value == null && dismount != null && "private".equals(result.value()) && way.hasTag("highway", "cycleway"))
                value = "private";
            if (value == null) return VehicleAccess.NO;
            lifted = true;
        }

        if (FerrySpeedCalculator.isFerry(way)) {
            if (!lifted && resolver.isAllowed(value)
                    // a restricted value here was lifted by a temporal conditional and counts like no value,
                    // implied default is allowed only if no smaller mode like foot or bicycle is specified:
                    || options.impliedFerryAccess && (value.isEmpty() || lifted) && smallerModeKeys.stream().noneMatch(way::hasTag)
                    // if cars or hgv are allowed then smaller vehicles are allowed too even if not specified
                    || largerVehicleFerryAccess && "yes".equals(way.getFirstValue(LARGER_VEHICLES))) {
                // ferry is allowed via explicit tag
            } else {
                return VehicleAccess.NO;
            }
        }

        // the edge of a barrier like a private gate gets the value of the node. For now also an explicit yes & co., e.g.
        // access=yes of a gate in a private way (as in 11.x)
        Map<String, Object> nodeTags = getBarrierTags(way);
        if (nodeTags != null) {
            String nodeValue = resolver.findBarrierValue(nodeTags);
            if (!nodeValue.isEmpty() && (!INTENDED.contains(nodeValue)
                    || resolver.getRestrictionKeys().stream().anyMatch(key -> nodeTags.get(key) instanceof String tag && resolver.recognized(tag) != null)))
                value = nodeValue;
        }
        return options.storeAsYes.contains(value) ? VehicleAccess.YES : VehicleAccess.find(value);
    }

    /**
     * The two directions are computed independently so that blockings from different
     * tag families stack: e.g. oneway=yes closing backward plus bus:forward=no closing
     * forward leaves a bus with nowhere to go, rather than being treated as a single
     * backward-oneway by the dominant rule.
     * <p>
     * Within each direction, rules are evaluated top-to-bottom; the first rule that
     * matches wins. More-specific tags come first, so a mode-specific tag always beats
     * a generic one.
     */
    private boolean isForwardAccessible(ReaderWay way) {
        if (options.contraflow.test(way)) return true;
        String modeOneway = way.getFirstValue(onewayModeKeys);
        // 1. explicit per-mode oneway override: oneway:<mode>=yes/-1/no
        if ("no".equals(modeOneway)) return true;
        if (ONEWAYS_FW.contains(modeOneway)) return true;
        if ("-1".equals(modeOneway)) return false;
        for (String key : options.backwardLaneKeys)
            if (way.hasTag(key + ":forward", INTENDED)) return true;
        // 2. mode-specific directional prohibition: <mode>:forward=no
        if (isDirectionRestricted(way, vehicleForward)) return false;
        // 3. generic oneway tag (forward direction is only closed by oneway=-1;
        //    motorway/roundabout imply forward-oneway, which leaves forward open)
        return !way.hasTag("oneway", "-1") || !options.oneway.test(way);
    }

    private boolean isBackwardAccessible(ReaderWay way, boolean isRoundabout) {
        if (options.contraflow.test(way)) return true;
        String modeOneway = way.getFirstValue(onewayModeKeys);
        // 1. explicit per-mode oneway override
        if ("no".equals(modeOneway)) return true;
        if (ONEWAYS_FW.contains(modeOneway)) return false;
        if ("-1".equals(modeOneway)) return true;
        if (hasBackwardLane(way)) return true;
        // 2. mode-specific directional prohibition: <mode>:backward=no
        if (isDirectionRestricted(way, vehicleBackward)) return false;
        if (!options.oneway.test(way)) return true;
        // 3. generic oneway tag, then implied oneway from highway type / roundabout.
        //    oneway=no explicitly relaxes the motorway/roundabout implication.
        if (way.hasTag("oneway", ONEWAYS_FW)) return false;
        if (way.hasTag("oneway", "no") || way.hasTag("oneway", "-1")) return true;
        if (way.hasTag("highway", "motorway")) return false;
        return !isRoundabout;
    }

    /**
     * The first value in key order decides, per key the directional tag before the plain tag: a more specific mode
     * overrules the direction of a less specific one, e.g. psv=yes overrules vehicle:forward=no, see
     * https://wiki.openstreetmap.org/wiki/Conditional_restrictions#Evaluation_of_conflicting_restrictions
     */
    private boolean isDirectionRestricted(ReaderWay way, List<String> directionKeys) {
        for (int i = 0; i < directionKeys.size(); i++) {
            String value = way.getTag(directionKeys.get(i));
            if (value != null) return resolver.isRestricted(value);
            if (resolver.isRecognized(way.getTag(options.restrictionKeys.get(i)))) return false;
        }
        return false;
    }

    /**
     * @return the value of the deciding directional tag like vehicle:backward=destination, otherwise the given value
     * of the way. The key order is the one of isDirectionRestricted.
     */
    private VehicleAccess getDirectionValue(ReaderWay way, List<String> directionKeys, VehicleAccess wayValue) {
        for (int i = 0; i < directionKeys.size(); i++) {
            String value = way.getTag(directionKeys.get(i));
            if (value != null)
                return resolver.isAllowed(value) && !INTENDED.contains(value) ? VehicleAccess.find(value) : wayValue;
            if (resolver.isRecognized(way.getTag(options.restrictionKeys.get(i)))) return wayValue;
        }
        return wayValue;
    }

    private boolean hasBackwardLane(ReaderWay way) {
        for (String key : options.backwardLaneKeys) {
            // lanes:psv:backward is the number of lanes, psv:lanes:backward has a value per lane
            if (way.hasTag("oneway:" + key, "no") || way.hasTag(key, "opposite_lane") || way.hasTag(key + ":backward", INTENDED)
                    || way.hasTag("lanes:" + key + ":backward") && !way.hasTag("lanes:" + key + ":backward", "0")
                    || way.hasTag(key + ":lanes:backward"))
                return true;
        }
        return false;
    }
}
