package com.graphhopper.routing.util.parsers;

import com.graphhopper.routing.ev.RouteNetwork;

import java.util.List;

public class BikeNetworkParserHelper {
    static RouteNetwork determine(List<String> networks) {
        if (networks.contains("icn"))
            return RouteNetwork.INTERNATIONAL;
        if (networks.contains("ncn"))
            return RouteNetwork.NATIONAL;
        if (networks.contains("rcn"))
            return RouteNetwork.REGIONAL;
        return RouteNetwork.LOCAL;
    }
}
