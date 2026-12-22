package com.drakkar.erp.expedition;

import com.drakkar.erp.resources.ResourceAmount;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Repository
public class ExpeditionDao {
    public record ExpeditionRow(
            Long id,
            String name,
            String target,
            String status,
            LocalDate plannedDeparture,
            int crewSize,
            int version,
            boolean immutable,
            Integer lootGold,
            Integer lootProvisions,
            Integer lootThralls,
            Instant startedAt,
            Instant finalizedAt
    ) {
    }

    public record Departure(Instant startedAt, String snapshot) {
    }

    public record AllocationRow(Long expeditionId, String recipient, String category, int gold, int provisions,
                                int thralls) {
    }

    private static final String EXPEDITION_COLUMNS = """
            select e.id, e.name, e.target, e.status, e.planned_departure,
                   (select count(*)::integer
                      from crew_assignment ca
                     where ca.expedition_id = e.id
                       and ca.participation_status in ('PENDING', 'CONFIRMED')) as crew_size,
                   e.version, e.finalized_at is not null as immutable,
                   e.loot_gold, e.loot_provisions, e.loot_thralls, e.started_at, e.finalized_at
              from expedition e
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public ExpeditionDao(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public ExpeditionState findState(Long settlementId, Long expeditionId, boolean lock) {
        String lockClause = lock ? " for update" : "";
        return jdbc.query("""
                select status, version, finalized_at is not null as immutable
                  from expedition
                 where id = :expeditionId and settlement_id = :settlementId
                """ + lockClause, Map.of(
                "expeditionId", expeditionId,
                "settlementId", settlementId), rs -> rs.next()
                ? new ExpeditionState(rs.getString("status"), rs.getInt("version"), rs.getBoolean("immutable"))
                : null);
    }

    public Long create(Long settlementId, String name, String target, LocalDate plannedDeparture) {
        return jdbc.queryForObject("""
                insert into expedition(settlement_id, name, target, status, planned_departure)
                values (:settlementId, :name, :target, 'PREPARATION', :plannedDeparture)
                returning id
                """, Map.of(
                "settlementId", settlementId,
                "name", name,
                "target", target,
                "plannedDeparture", plannedDeparture), Long.class);
    }

    public PreparationData preparation(Long expeditionId, ExpeditionState state, CrewCounts crew) {
        return new PreparationData(state.status(), state.version(), crew, route(expeditionId),
                shipIds(expeditionId), requirements(expeditionId));
    }

    public List<RoutePoint> route(Long expeditionId) {
        return jdbc.query("""
                select name, distance_km from expedition_route_point where expedition_id = :id order by position
                """, Map.of("id", expeditionId), (rs, n) -> new RoutePoint(rs.getString("name"), rs.getInt("distance_km")));
    }

    public List<ResourceAmount> requirements(Long expeditionId) {
        return jdbc.query("""
                select resource, quantity from expedition_resource_requirement where expedition_id = :id order by resource
                """, Map.of("id", expeditionId), (rs, n) -> new ResourceAmount(rs.getString("resource"), rs.getInt("quantity")));
    }

    public List<Long> shipIds(Long expeditionId) {
        return jdbc.queryForList("""
                select ship_id from expedition_ship where expedition_id = :id order by ship_id
                """, Map.of("id", expeditionId), Long.class);
    }

    public void replaceRoute(Long expeditionId, List<RoutePoint> route) {
        jdbc.update("delete from expedition_route_point where expedition_id = :id", Map.of("id", expeditionId));
        for (int position = 0; position < route.size(); position++) {
            RoutePoint point = route.get(position);
            jdbc.update("""
                    insert into expedition_route_point(expedition_id, position, name, distance_km)
                    values (:id, :position, :name, :distance)
                    """, Map.of("id", expeditionId, "position", position,
                    "name", point.name().trim(), "distance", point.distanceKm()));
        }
    }

    public void replaceRequirements(Long expeditionId, List<ResourceAmount> needs) {
        jdbc.update("delete from expedition_resource_requirement where expedition_id = :id", Map.of("id", expeditionId));
        for (ResourceAmount need : needs) {
            jdbc.update("""
                    insert into expedition_resource_requirement(expedition_id, resource, quantity)
                    values (:id, :resource, :quantity)
                    """, Map.of("id", expeditionId, "resource", need.resource(), "quantity", need.quantity()));
        }
    }

    public void bumpVersion(Long expeditionId) {
        jdbc.update("update expedition set version = version + 1 where id = :id and status = 'PREPARATION'",
                Map.of("id", expeditionId));
    }

    public void saveDeparture(Long expeditionId, Instant at, String snapshot) {
        jdbc.update("""
                update expedition set started_at = :at, departure_snapshot = cast(:snapshot as jsonb) where id = :id
                """, Map.of("id", expeditionId, "at", Timestamp.from(at), "snapshot", snapshot));
    }

    public Departure departure(Long expeditionId) {
        return jdbc.query("""
                select started_at, departure_snapshot::text as snapshot from expedition where id = :id
                """, Map.of("id", expeditionId), rs -> rs.next()
                ? new Departure(
                rs.getTimestamp("started_at") == null ? null : rs.getTimestamp("started_at").toInstant(),
                rs.getString("snapshot"))
                : null);
    }

    public boolean markSailing(Long settlementId, Long expeditionId, int expectedVersion) {
        return jdbc.update("""
                update expedition set status = 'SAILING', version = version + 1
                 where id = :expeditionId and settlement_id = :settlementId
                   and status = 'PREPARATION' and version = :expectedVersion
                """, Map.of(
                "expeditionId", expeditionId,
                "settlementId", settlementId,
                "expectedVersion", expectedVersion)) == 1;
    }

    public boolean complete(Long settlementId, Long expeditionId, int expectedVersion, int gold, int provisions,
                            int thralls) {
        return jdbc.update("""
                update expedition
                   set status = 'COMPLETED', finalized_at = now(),
                       loot_gold = :gold, loot_provisions = :provisions,
                       loot_thralls = :thralls, version = version + 1
                 where id = :expeditionId and settlement_id = :settlementId
                   and version = :expectedVersion and finalized_at is null
                """, Map.of(
                "gold", gold,
                "provisions", provisions,
                "thralls", thralls,
                "expeditionId", expeditionId,
                "settlementId", settlementId,
                "expectedVersion", expectedVersion)) == 1;
    }

    public void addAllocation(Long expeditionId, String recipient, String category, int gold, int provisions,
                              int thralls) {
        jdbc.update("""
                insert into wergild_allocation(expedition_id, recipient, category, gold, provisions, thralls)
                values (:expeditionId, :recipient, :category, :gold, :provisions, :thralls)
                """, Map.of(
                "expeditionId", expeditionId,
                "recipient", recipient,
                "category", category,
                "gold", gold,
                "provisions", provisions,
                "thralls", thralls));
    }

    public List<AllocationRow> allocations(Long settlementId) {
        return jdbc.query("""
                select wa.expedition_id, recipient, category, gold, provisions, thralls
                  from wergild_allocation wa
                  join expedition e on e.id = wa.expedition_id
                 where e.settlement_id = :settlementId
                 order by wa.id
                """, Map.of("settlementId", settlementId), (rs, rowNum) -> new AllocationRow(
                rs.getLong("expedition_id"),
                rs.getString("recipient"),
                rs.getString("category"),
                rs.getInt("gold"),
                rs.getInt("provisions"),
                rs.getInt("thralls")));
    }

    public Long activeExpeditionForShip(Long shipId) {
        return jdbc.query("""
                select e.id
                  from expedition_ship es
                  join expedition e on e.id = es.expedition_id
                 where es.ship_id = :shipId and e.status in ('PREPARATION', 'SAILING')
                 limit 1
                """, Map.of("shipId", shipId), rs -> rs.next() ? rs.getLong("id") : null);
    }

    public void addShip(Long expeditionId, Long shipId) {
        jdbc.update("""
                insert into expedition_ship(expedition_id, ship_id) values (:expeditionId, :shipId)
                """, Map.of("expeditionId", expeditionId, "shipId", shipId));
    }

    public boolean removeShip(Long expeditionId, Long shipId) {
        return jdbc.update("""
                delete from expedition_ship where expedition_id = :expeditionId and ship_id = :shipId
                """, Map.of("expeditionId", expeditionId, "shipId", shipId)) == 1;
    }

    public List<ExpeditionRow> expeditions(Long settlementId) {
        return jdbc.query(EXPEDITION_COLUMNS + """
                 where e.settlement_id = :settlementId
                 order by e.planned_departure desc
                """, Map.of("settlementId", settlementId), (rs, rowNum) -> expeditionRow(rs));
    }

    public List<ExpeditionRow> search(Long settlementId, String query, String status) {
        return jdbc.query(EXPEDITION_COLUMNS + """
                 where e.settlement_id = :settlementId
                   and (:query = '' or strpos(lower(e.name), lower(:query)) > 0)
                   and (:status = '' or e.status = :status)
                 order by e.planned_departure desc
                 limit 100
                """, new MapSqlParameterSource()
                .addValue("settlementId", settlementId)
                .addValue("query", query)
                .addValue("status", status), (rs, rowNum) -> expeditionRow(rs));
    }

    private ExpeditionRow expeditionRow(ResultSet rs) throws SQLException {
        Timestamp started = rs.getTimestamp("started_at");
        Timestamp finalized = rs.getTimestamp("finalized_at");
        return new ExpeditionRow(
                rs.getLong("id"),
                rs.getString("name"),
                rs.getString("target"),
                rs.getString("status"),
                rs.getObject("planned_departure", LocalDate.class),
                rs.getInt("crew_size"),
                rs.getInt("version"),
                rs.getBoolean("immutable"),
                rs.getObject("loot_gold", Integer.class),
                rs.getObject("loot_provisions", Integer.class),
                rs.getObject("loot_thralls", Integer.class),
                started == null ? null : started.toInstant(),
                finalized == null ? null : finalized.toInstant());
    }
}
