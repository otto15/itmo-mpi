package com.drakkar.erp.resources;

public record ShipOrder(Long shipId, Long requestId, String shipName, int capacity) {
}
