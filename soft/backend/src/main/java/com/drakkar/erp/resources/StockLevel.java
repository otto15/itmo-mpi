package com.drakkar.erp.resources;

public record StockLevel(String resource, int quantity, int version, int reserved, int available) {
}
