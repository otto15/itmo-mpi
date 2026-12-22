package com.drakkar.erp.resources;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Repository
public class ReservationDao {
    private final NamedParameterJdbcTemplate jdbc;

    public ReservationDao(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public int reserved(Long settlementId, String resource, Instant at) {
        return jdbc.queryForObject("""
                select coalesce(sum(i.quantity), 0)::integer from resource_reservation r
                join resource_reservation_item i on i.reservation_id = r.id
                where r.settlement_id = :settlement and r.status = 'ACTIVE'
                  and r.expires_at > :at and i.resource = :resource
                """, Map.of("settlement", settlementId, "resource", resource, "at", Timestamp.from(at)), Integer.class);
    }

    public Map<String, Integer> expeditionReserved(Long expeditionId, Instant at) {
        Map<String, Integer> reserved = new HashMap<>();
        jdbc.query("""
                select i.resource, coalesce(sum(i.quantity), 0)::integer as quantity
                  from resource_reservation r
                  join resource_reservation_item i on i.reservation_id = r.id
                 where r.expedition_id = :id and r.status = 'ACTIVE' and r.expires_at > :at
                 group by i.resource
                """, Map.of("id", expeditionId, "at", Timestamp.from(at)),
                rs -> { reserved.put(rs.getString("resource"), rs.getInt("quantity")); });
        return reserved;
    }

    public int ownStageReserved(Long shipId, int stage, String resource, Instant at) {
        return jdbc.queryForObject("""
                select coalesce(sum(i.quantity), 0)::integer from resource_reservation r
                join resource_reservation_item i on i.reservation_id = r.id
                where r.ship_id = :ship and r.ship_stage = :stage and r.status = 'ACTIVE'
                  and r.expires_at > :at and i.resource = :resource
                """, Map.of("ship", shipId, "stage", stage, "resource", resource, "at", Timestamp.from(at)), Integer.class);
    }

    public List<ReservationInfo> reservations(Long expeditionId, Instant at) {
        return jdbc.query("""
                select id, case when status = 'ACTIVE' and expires_at <= :at then 'EXPIRED' else status end as status,
                       expires_at from resource_reservation where expedition_id = :id order by id desc limit 10
                """, Map.of("id", expeditionId, "at", Timestamp.from(at)), (rs, n) -> new ReservationInfo(
                rs.getLong("id"), rs.getString("status"), rs.getTimestamp("expires_at").toInstant(),
                items(rs.getLong("id"))));
    }

    public Long reserve(Long settlementId, Long expeditionId, Long userId, Instant at, Instant expiry) {
        return jdbc.queryForObject("""
                insert into resource_reservation(settlement_id, expedition_id, created_by, created_at, expires_at)
                values (:settlement, :expedition, :user, :at, :expiry) returning id
                """, Map.of("settlement", settlementId, "expedition", expeditionId, "user", userId,
                "at", Timestamp.from(at), "expiry", Timestamp.from(expiry)), Long.class);
    }

    public void addItem(Long reservationId, ResourceAmount item) {
        jdbc.update("""
                insert into resource_reservation_item(reservation_id, resource, quantity)
                values (:id, :resource, :quantity)
                """, Map.of("id", reservationId, "resource", item.resource(), "quantity", item.quantity()));
    }

    public Instant activeExpeditionExpiry(Long expeditionId, Instant at) {
        Timestamp expiry = jdbc.queryForObject("""
                select max(expires_at) from resource_reservation
                where expedition_id = :id and status = 'ACTIVE' and expires_at > :at
                """, Map.of("id", expeditionId, "at", Timestamp.from(at)), Timestamp.class);
        return expiry == null ? null : expiry.toInstant();
    }

    public void releaseExpedition(Long expeditionId, Instant at) {
        jdbc.update("""
                update resource_reservation set status = 'RELEASED', closed_at = :at
                where expedition_id = :id and status = 'ACTIVE'
                """, Map.of("id", expeditionId, "at", Timestamp.from(at)));
    }

    public void consumeExpedition(Long expeditionId, Instant at) {
        jdbc.update("""
                update resource_reservation set status = 'CONSUMED', closed_at = :at
                where expedition_id = :id and status = 'ACTIVE' and expires_at > :at
                """, Map.of("id", expeditionId, "at", Timestamp.from(at)));
    }

    public void consumeStage(Long shipId, int stage, Instant at) {
        jdbc.update("""
                update resource_reservation set status = 'CONSUMED', closed_at = :at
                where ship_id = :ship and ship_stage = :stage and status = 'ACTIVE' and expires_at > :at
                """, Map.of("ship", shipId, "stage", stage, "at", Timestamp.from(at)));
    }

    public List<ExpiredReservation> expired() {
        return jdbc.query("""
                select id, settlement_id, expedition_id, ship_id from resource_reservation
                where status = 'ACTIVE' and expires_at <= clock_timestamp() order by expires_at, id limit 100
                """, Map.of(), (rs, n) -> new ExpiredReservation(rs.getLong("id"), rs.getLong("settlement_id"),
                rs.getObject("expedition_id", Long.class), rs.getObject("ship_id", Long.class)));
    }

    public boolean expire(Long id, Instant at) {
        return jdbc.update("""
                update resource_reservation set status = 'RELEASED', closed_at = :at
                where id = :id and status = 'ACTIVE' and expires_at <= :at
                """, Map.of("id", id, "at", Timestamp.from(at))) == 1;
    }

    private List<ResourceAmount> items(Long reservationId) {
        return jdbc.query("""
                select resource, quantity from resource_reservation_item where reservation_id = :id order by resource
                """, Map.of("id", reservationId), (rs, n) -> new ResourceAmount(rs.getString("resource"), rs.getInt("quantity")));
    }
}
