package com.graphhopper.routing.util.parsers;

import com.graphhopper.reader.ReaderWay;
import com.graphhopper.routing.ev.BooleanEncodedValue;
import com.graphhopper.routing.ev.EdgeIntAccess;
import com.graphhopper.routing.ev.EnumEncodedValue;
import com.graphhopper.routing.ev.VehicleAccess;
import com.graphhopper.storage.IntsRef;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

/**
 * This parser scans different OSM tags to identify ways where a cyclist has to get off her bike. Like on footway but
 * also in reverse oneway direction.
 */
public class OSMGetOffBikeParser implements TagParser {

    private final List<String> INTENDED = Arrays.asList("designated", "yes", "official", "permissive");
    // steps -> special handling, path -> see #2777
    private final HashSet<String> GET_OFF_BIKE = new HashSet<>(Arrays.asList("footway", "pedestrian", "platform"));
    private final BooleanEncodedValue getOffBikeEnc;
    private final EnumEncodedValue<VehicleAccess> bikeAccessEnc;

    /**
     * @param bikeAccessEnc used to find out where to dismount like against a oneway and so it does not matter which bike type is used.
     */
    public OSMGetOffBikeParser(BooleanEncodedValue getOffBikeEnc, EnumEncodedValue<VehicleAccess> bikeAccessEnc) {
        this.getOffBikeEnc = getOffBikeEnc;
        this.bikeAccessEnc = bikeAccessEnc;
    }

    @Override
    public void handleWayTags(int edgeId, EdgeIntAccess edgeIntAccess, ReaderWay way, IntsRef relationFlags) {
        String highway = way.getTag("highway");
        String vehicle = way.getTag("vehicle", "");
        boolean notIntended = !way.hasTag("bicycle", INTENDED) &&
                (GET_OFF_BIKE.contains(highway)
                        || way.hasTag("railway", "platform")
                        || !"cycleway".equals(highway) && way.hasTag("vehicle", "no")
                        || vehicle.contains("forestry")
                        || vehicle.contains("agricultural")
                        || "path".equals(highway) && way.hasTag("foot", "designated") && !way.hasTag("segregated", "yes"));
        if ("steps".equals(highway) || way.hasTag("bicycle", "dismount") || notIntended) {
            getOffBikeEnc.setBool(false, edgeId, edgeIntAccess, true);
            getOffBikeEnc.setBool(true, edgeId, edgeIntAccess, true);
        }
        // get off bike for reverse oneways, for now not where both directions are DISMOUNT (as in 11.x)
        boolean fwd = bikeAccessEnc.getEnum(false, edgeId, edgeIntAccess) == VehicleAccess.DISMOUNT;
        boolean bwd = bikeAccessEnc.getEnum(true, edgeId, edgeIntAccess) == VehicleAccess.DISMOUNT;
        if (fwd != bwd) {
            if (fwd) getOffBikeEnc.setBool(false, edgeId, edgeIntAccess, true);
            if (bwd) getOffBikeEnc.setBool(true, edgeId, edgeIntAccess, true);
        }
    }
}
