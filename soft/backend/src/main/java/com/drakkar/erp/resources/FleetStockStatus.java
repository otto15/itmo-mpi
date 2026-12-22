package com.drakkar.erp.resources;

import java.util.List;
import java.util.Map;

public record FleetStockStatus(
        List<ShipFacts> ships,
        Map<String, Integer> reserved,
        Map<String, Integer> available
) {
    public int readyCapacity() {
        return ships.stream().filter(ShipFacts::isReady).mapToInt(ShipFacts::capacity).sum();
    }

    public int plannedCapacity() {
        return ships.stream().mapToInt(ShipFacts::capacity).sum();
    }

    public long unfinishedShips() {
        return ships.stream().filter(ship -> !ship.isReady()).count();
    }

    public int reservedFor(String resource) {
        return reserved.getOrDefault(resource, 0);
    }

    public int availableOf(String resource) {
        return available.getOrDefault(resource, 0);
    }
}
