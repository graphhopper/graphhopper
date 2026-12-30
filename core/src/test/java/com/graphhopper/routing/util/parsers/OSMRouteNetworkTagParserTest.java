package com.graphhopper.routing.util.parsers;

import com.graphhopper.reader.ReaderRelation;
import com.graphhopper.reader.ReaderWay;
import com.graphhopper.routing.ev.*;
import com.graphhopper.routing.util.EncodingManager;
import com.graphhopper.routing.util.OSMParsers;
import com.graphhopper.storage.IntsRef;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.graphhopper.routing.ev.RouteNetwork.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class OSMRouteNetworkTagParserTest {
    private final EnumEncodedValue<RouteNetwork> bikeEnc = RouteNetwork.create(BikeNetwork.KEY);
    private final EnumEncodedValue<RouteNetwork> mtbEnc = RouteNetwork.create(MtbNetwork.KEY);
    private final EnumEncodedValue<RouteNetwork> footEnc = RouteNetwork.create(FootNetwork.KEY);
    private final EncodingManager em = EncodingManager.start().add(bikeEnc).add(mtbEnc).add(footEnc).build();
    private final OSMParsers parsers = new OSMParsers()
            .addRelationTagParser(relConfig -> new OSMBikeNetworkTagParser(bikeEnc, relConfig, "bicycle"))
            .addRelationTagParser(relConfig -> new OSMBikeNetworkTagParser(mtbEnc, relConfig, "mtb"))
            .addRelationTagParser(relConfig -> new OSMFootNetworkTagParser(footEnc, relConfig));

    @Test
    void singleValues() {
        assertNetworks(REGIONAL, MISSING, MISSING, relation("bicycle", "rcn"));
        assertNetworks(MISSING, NATIONAL, MISSING, relation("mtb", "ncn"));
        assertNetworks(MISSING, MISSING, INTERNATIONAL, relation("hiking", "iwn"));
        assertNetworks(MISSING, MISSING, REGIONAL, relation("foot", "RWN"));
        // missing or unsuitable network
        assertNetworks(LOCAL, MISSING, MISSING, relation("bicycle", null));
        assertNetworks(LOCAL, MISSING, MISSING, relation("bicycle", "rwn"));
        assertNetworks(MISSING, MISSING, LOCAL, relation("hiking", "rcn"));
        assertNetworks(MISSING, MISSING, MISSING, relation(null, "rcn"));
        assertNetworks(MISSING, MISSING, MISSING, relation("bus", "rcn"));
    }

    @Test
    void lists() {
        // e.g. https://www.openstreetmap.org/relation/10657432
        assertNetworks(REGIONAL, MISSING, REGIONAL, relation("bicycle;foot", "rcn;rwn"));
        // the position in the list does not matter,
        // e.g. https://www.openstreetmap.org/relation/7300836 has foot;bicycle and rcn;rwn
        assertNetworks(REGIONAL, MISSING, NATIONAL, relation("foot;bicycle", "rcn;nwn"));
        assertNetworks(MISSING, LOCAL, NATIONAL, relation("hiking;mtb", "nwn;lcn"));
        assertNetworks(NATIONAL, NATIONAL, MISSING, relation("bicycle;mtb", "ncn"));
        // only one of the tags is a list
        assertNetworks(REGIONAL, MISSING, MISSING, relation("bicycle", "rcn;rwn"));
        assertNetworks(MISSING, MISSING, REGIONAL, relation("hiking", "rcn;rwn"));
        // no network for one or all of the modes
        assertNetworks(LOCAL, MISSING, REGIONAL, relation("bicycle;hiking", "rwn"));
        assertNetworks(LOCAL, MISSING, LOCAL, relation("bicycle;foot", null));
        assertNetworks(LOCAL, MISSING, LOCAL, relation("bicycle;foot", ";"));
        // several networks for the same mode => pick the lower ordinal, like for several relations
        assertNetworks(NATIONAL, MISSING, INTERNATIONAL, relation("bicycle;foot", "lcn;rwn;ncn;nwn;iwn;rcn"));
        assertNetworks(INTERNATIONAL, MISSING, NATIONAL, relation("bicycle;foot", "ncn;rwn;icn;nwn;lwn"));
        // whitespace, upper case, empty, repeated and unknown values
        assertNetworks(REGIONAL, MISSING, REGIONAL, relation(" bicycle ;; horse; foot;foot;", ";RCN ; xyz;rwn; rwn"));
        // only entire values count
        assertNetworks(MISSING, MISSING, LOCAL, relation("bicycle_road;foot", "rcn;rwn2"));
        assertNetworks(MISSING, MISSING, MISSING, relation("horse;inline_skates", "rcn;rwn"));
    }

    @Test
    void listIsLikeSeparateRelations() {
        List<String> networks = List.of("lcn", "rcn", "ncn", "icn", "lwn", "rwn", "nwn", "iwn");
        for (String bikeNetwork : networks.subList(0, 4))
            for (String footNetwork : networks.subList(4, 8))
                for (String other : networks) {
                    // the way is also part of another relation
                    ReaderRelation otherRelation = relation(other.endsWith("cn") ? "bicycle" : "hiking", other);
                    RouteNetwork[] expected = getNetworks(relation("bicycle", bikeNetwork), relation("mtb", bikeNetwork),
                            relation("foot", footNetwork), otherRelation);
                    ReaderRelation list = relation("mtb;foot;bicycle", footNetwork + ";" + bikeNetwork);
                    assertNetworks(expected[0], expected[1], expected[2], list, otherRelation);
                    assertNetworks(expected[0], expected[1], expected[2], otherRelation, list);
                }
    }

    private void assertNetworks(RouteNetwork bike, RouteNetwork mtb, RouteNetwork foot, ReaderRelation... relations) {
        assertEquals(List.of(bike, mtb, foot), List.of(getNetworks(relations)));
    }

    private RouteNetwork[] getNetworks(ReaderRelation... relations) {
        IntsRef relFlags = parsers.createRelationFlags();
        for (ReaderRelation relation : relations)
            relFlags = parsers.handleRelationTags(relation, relFlags);
        ReaderWay way = new ReaderWay(1);
        way.setTag("highway", "track");
        EdgeIntAccess intAccess = ArrayEdgeIntAccess.createFromBytes(em.getBytesForFlags());
        parsers.handleWayTags(0, intAccess, way, relFlags);
        return new RouteNetwork[]{bikeEnc.getEnum(false, 0, intAccess), mtbEnc.getEnum(false, 0, intAccess),
                footEnc.getEnum(false, 0, intAccess)};
    }

    private static ReaderRelation relation(String route, String network) {
        ReaderRelation relation = new ReaderRelation(1);
        relation.setTag("type", "route");
        if (route != null)
            relation.setTag("route", route);
        if (network != null)
            relation.setTag("network", network);
        return relation;
    }
}
