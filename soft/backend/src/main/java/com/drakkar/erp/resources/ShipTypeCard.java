package com.drakkar.erp.resources;

import java.util.List;

public record ShipTypeCard(String code, String name, int capacity, List<ResourceAmount> recipe) {
}
