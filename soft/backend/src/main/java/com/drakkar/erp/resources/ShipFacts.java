package com.drakkar.erp.resources;

public record ShipFacts(Long id, String name, String typeName, int capacity, int stage, String requestStatus) {
    public boolean isReady() {
        return stage == 4;
    }
}
