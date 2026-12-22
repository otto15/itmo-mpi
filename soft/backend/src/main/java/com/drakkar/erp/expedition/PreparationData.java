package com.drakkar.erp.expedition;

import com.drakkar.erp.resources.ResourceAmount;

import java.util.List;

public record PreparationData(
        String status,
        int version,
        CrewCounts crew,
        List<RoutePoint> route,
        List<Long> shipIds,
        List<ResourceAmount> needs
) {
    public boolean isInPreparation() {
        return "PREPARATION".equals(status);
    }
}
