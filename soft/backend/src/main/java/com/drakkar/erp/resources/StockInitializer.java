package com.drakkar.erp.resources;

import com.drakkar.erp.access.SettlementProvisioned;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class StockInitializer {
    private static final List<String> STOCK_RESOURCES = List.of(
            "WOOD", "CLOTH", "RESIN", "GOLD", "PROVISIONS", "THRALLS"
    );

    private final StockDao stock;

    public StockInitializer(StockDao stock) {
        this.stock = stock;
    }

    @EventListener
    public void provisioned(SettlementProvisioned event) {
        STOCK_RESOURCES.forEach(resource -> stock.insert(event.settlementId(), resource, 0));
    }
}
