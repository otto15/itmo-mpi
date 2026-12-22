package com.drakkar.erp.resources;

public record ShipRequirement(String resource, int required, int available) {
    public boolean isSatisfied() {
        return available >= required;
    }
}
