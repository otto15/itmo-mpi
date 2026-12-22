package com.drakkar.erp.expedition;

import java.util.List;

final class RouteRules {
    private RouteRules() {
    }

    static boolean isComplete(List<RoutePoint> route) {
        return route.size() >= 2
                && route.get(0).distanceKm() == 0
                && route.stream().skip(1).allMatch(point -> point.distanceKm() > 0)
                && route.stream().allMatch(point -> point.name() != null && !point.name().isBlank());
    }
}
