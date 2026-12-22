package com.drakkar.erp.resources;

import java.util.List;

public record ShipCard(
        Long id,
        String name,
        String typeCode,
        String typeName,
        int capacity,
        int stage,
        boolean blessed,
        int version,
        boolean available,
        Long expeditionId,
        String expeditionName,
        String requestStatus,
        List<StageNeed> requirements
) {
    public record StageNeed(String resource, int quantity, int available) {
    }
}
