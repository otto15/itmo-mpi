package com.drakkar.erp.expedition;

import com.drakkar.erp.resources.ResourceAmount;

import java.util.List;

public record DepartureSnapshot(
        List<CrewEntry> crew,
        List<FleetEntry> fleet,
        List<RoutePoint> route,
        List<ResourceAmount> resources
) {
    public record CrewEntry(Long id, Long userId, String name, String role) {
    }

    public record FleetEntry(Long id, String name, String type, int capacity) {
    }
}
