package com.drakkar.erp.resources;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

@Repository
public class StockDao {
    public record StockRow(String resource, int quantity, int version) {
    }

    private final NamedParameterJdbcTemplate jdbc;

    public StockDao(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void lockStock(Long settlementId) {
        jdbc.queryForList("select resource from warehouse_stock where settlement_id = :id order by resource for update",
                Map.of("id", settlementId), String.class);
    }

    public List<StockRow> stock(Long settlementId) {
        return jdbc.query("""
                select resource, quantity, version
                  from warehouse_stock
                 where settlement_id = :settlementId
                 order by resource
                """, Map.of("settlementId", settlementId), (rs, rowNum) -> new StockRow(
                rs.getString("resource"), rs.getInt("quantity"), rs.getInt("version")));
    }

    public StockRow lockRow(Long settlementId, String resource) {
        return jdbc.query("""
                select resource, quantity, version
                  from warehouse_stock
                 where settlement_id = :settlementId and resource = :resource
                   for update
                """, Map.of("settlementId", settlementId, "resource", resource), rs -> rs.next()
                ? new StockRow(rs.getString("resource"), rs.getInt("quantity"), rs.getInt("version"))
                : null);
    }

    public int quantity(Long settlementId, String resource) {
        Integer quantity = jdbc.query("""
                select quantity from warehouse_stock where settlement_id = :settlementId and resource = :resource
                """, Map.of("settlementId", settlementId, "resource", resource), rs -> rs.next() ? rs.getInt(1) : null);
        return quantity == null ? 0 : quantity;
    }

    public boolean deduct(Long settlementId, String resource, int quantity) {
        return jdbc.update("""
                update warehouse_stock set quantity = quantity - :quantity, version = version + 1
                 where settlement_id = :settlementId and resource = :resource and quantity >= :quantity
                """, Map.of("settlementId", settlementId, "resource", resource, "quantity", quantity)) == 1;
    }

    public void add(Long settlementId, String resource, int amount) {
        jdbc.update("""
                insert into warehouse_stock(settlement_id, resource, quantity)
                values (:settlementId, :resource, :amount)
                on conflict (settlement_id, resource)
                do update set quantity = warehouse_stock.quantity + excluded.quantity,
                              version = warehouse_stock.version + 1
                """, Map.of("settlementId", settlementId, "resource", resource, "amount", amount));
    }

    public boolean set(Long settlementId, String resource, int quantity, int expectedVersion) {
        return jdbc.update("""
                update warehouse_stock set quantity = :quantity, version = version + 1
                 where settlement_id = :settlementId and resource = :resource and version = :expectedVersion
                """, Map.of("settlementId", settlementId, "resource", resource,
                "quantity", quantity, "expectedVersion", expectedVersion)) == 1;
    }

    public void insert(Long settlementId, String resource, int quantity) {
        jdbc.update("""
                insert into warehouse_stock(settlement_id, resource, quantity)
                values (:settlementId, :resource, :quantity)
                """, Map.of("settlementId", settlementId, "resource", resource, "quantity", quantity));
    }
}
