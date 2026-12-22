package com.drakkar.erp.resources;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Map;

@Repository
public class FleetDao {
    private final NamedParameterJdbcTemplate jdbc;

    public FleetDao(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public ShipState findShipForUpdate(Long settlementId, Long shipId) {
        return jdbc.query("""
                select stage, blessed, version
                  from ship
                 where id = :shipId and settlement_id = :settlementId
                   for update
                """, Map.of(
                "shipId", shipId,
                "settlementId", settlementId), rs -> rs.next() ? new ShipState(
                rs.getInt("stage"), rs.getBoolean("blessed"), rs.getInt("version")) : null);
    }

    public List<ShipRequirement> lockStageRequirements(Long settlementId, Long shipId, int stage) {
        return jdbc.query("""
                select r.resource, r.quantity as required, s.quantity as available
                  from ship_stage_requirement r
                  join warehouse_stock s
                    on s.resource = r.resource and s.settlement_id = :settlementId
                 where r.ship_id = :shipId and r.stage = :stage
                 order by r.resource
                   for update of s
                """, Map.of(
                "settlementId", settlementId,
                "shipId", shipId,
                "stage", stage), (rs, rowNum) -> new ShipRequirement(
                rs.getString("resource"), rs.getInt("required"), rs.getInt("available")));
    }

    public void advanceShip(Long settlementId, Long shipId) {
        jdbc.update("""
                update ship set stage = stage + 1, version = version + 1
                 where id = :shipId and settlement_id = :settlementId
                """, Map.of(
                "shipId", shipId,
                "settlementId", settlementId));
    }

    public void markBuildRequestReady(Long settlementId, Long shipId) {
        jdbc.update("""
                update ship_build_request set status = 'READY'
                 where ship_id = :shipId and settlement_id = :settlementId
                   and status = 'IN_CONSTRUCTION'
                """, Map.of(
                "shipId", shipId,
                "settlementId", settlementId));
    }

    public boolean lockReadyShip(Long settlementId, Long shipId) {
        Integer found = jdbc.query("""
                select 1 from ship
                 where id = :shipId and settlement_id = :settlementId and stage = 4
                   for update
                """, Map.of(
                "shipId", shipId,
                "settlementId", settlementId), rs -> rs.next() ? 1 : null);
        return found != null;
    }

    public void detachBuildRequest(Long settlementId, Long expeditionId, Long shipId) {
        jdbc.update("""
                update ship_build_request set expedition_id = null
                 where settlement_id = :settlementId and expedition_id = :expeditionId
                   and ship_id = :shipId
                """, Map.of(
                "settlementId", settlementId,
                "expeditionId", expeditionId,
                "shipId", shipId));
    }

    public ShipTypeDefinition findShipType(String typeCode) {
        return jdbc.query("""
                select code, capacity from ship_type where code = :typeCode
                """, Map.of("typeCode", typeCode), rs -> rs.next() ? new ShipTypeDefinition(
                rs.getString("code"), rs.getInt("capacity")) : null);
    }

    public boolean shipNameExists(Long settlementId, String name) {
        Integer found = jdbc.query("""
                select 1 from ship
                 where settlement_id = :settlementId and lower(name) = lower(:name)
                """, Map.of(
                "settlementId", settlementId,
                "name", name), rs -> rs.next() ? 1 : null);
        return found != null;
    }

    public Long createShip(Long settlementId, String name, String typeCode) {
        return jdbc.queryForObject("""
                insert into ship(settlement_id, name, ship_type_code, stage, blessed)
                values (:settlementId, :name, :typeCode, 0, false)
                returning id
                """, Map.of(
                "settlementId", settlementId,
                "name", name,
                "typeCode", typeCode), Long.class);
    }

    public void snapshotTypeRequirements(Long shipId, String typeCode) {
        jdbc.update("""
                insert into ship_stage_requirement(ship_id, stage, resource, quantity)
                select :shipId, stage, resource, quantity
                  from ship_type_requirement where ship_type_code = :typeCode
                """, Map.of(
                "shipId", shipId,
                "typeCode", typeCode));
    }

    public Long createBuildRequest(
            Long settlementId,
            Long expeditionId,
            String typeCode,
            Long shipId,
            Long requestedBy
    ) {
        return jdbc.queryForObject("""
                insert into ship_build_request(
                    settlement_id, expedition_id, ship_type_code, ship_id, requested_by, status
                ) values (:settlementId, :expeditionId, :typeCode, :shipId, :requestedBy, 'IN_CONSTRUCTION')
                returning id
                """, Map.of(
                "settlementId", settlementId,
                "expeditionId", expeditionId,
                "typeCode", typeCode,
                "shipId", shipId,
                "requestedBy", requestedBy), Long.class);
    }

    public boolean blessShip(Long settlementId, Long shipId) {
        int changed = jdbc.update("""
                update ship set blessed = true, version = version + 1
                 where id = :shipId and settlement_id = :settlementId
                   and blessed = false and stage = 3
                """, Map.of(
                "shipId", shipId,
                "settlementId", settlementId));
        return changed == 1;
    }

    public List<ShipFacts> shipFacts(Long settlementId, Long expeditionId, Collection<Long> shipIds) {
        if (shipIds.isEmpty()) {
            return List.of();
        }
        return jdbc.query("""
                select s.id, s.name, st.name as type_name, st.capacity, s.stage,
                       coalesce(br.status, case when s.stage = 4 then 'READY' else 'IN_CONSTRUCTION' end) as request_status
                  from ship s
                  join ship_type st on st.code = s.ship_type_code
                  left join ship_build_request br on br.ship_id = s.id and br.expedition_id = :expeditionId
                 where s.settlement_id = :settlementId and s.id in (:shipIds)
                 order by s.stage desc, s.name
                """, new MapSqlParameterSource()
                .addValue("settlementId", settlementId)
                .addValue("expeditionId", expeditionId)
                .addValue("shipIds", shipIds), (rs, rowNum) -> new ShipFacts(
                rs.getLong("id"),
                rs.getString("name"),
                rs.getString("type_name"),
                rs.getInt("capacity"),
                rs.getInt("stage"),
                rs.getString("request_status")));
    }

    public record ShipRow(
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
            String requestStatus
    ) {
    }

    public List<ShipRow> ships(Long settlementId) {
        return jdbc.query("""
                select s.id, s.name, s.ship_type_code, st.name as type_name, st.capacity,
                       s.stage, s.blessed, s.version,
                       not exists (
                           select 1 from expedition_ship active_es
                           join expedition active_e on active_e.id = active_es.expedition_id
                            where active_es.ship_id = s.id
                              and active_e.status in ('PREPARATION', 'SAILING')
                       ) as available,
                       br.expedition_id, e.name as expedition_name, br.status as request_status
                  from ship s
                  join ship_type st on st.code = s.ship_type_code
                  left join ship_build_request br on br.ship_id = s.id
                  left join expedition e on e.id = br.expedition_id
                 where s.settlement_id = :settlementId
                 order by s.stage, s.name
                """, Map.of("settlementId", settlementId), (rs, rowNum) -> new ShipRow(
                rs.getLong("id"),
                rs.getString("name"),
                rs.getString("ship_type_code"),
                rs.getString("type_name"),
                rs.getInt("capacity"),
                rs.getInt("stage"),
                rs.getBoolean("blessed"),
                rs.getInt("version"),
                rs.getBoolean("available"),
                rs.getObject("expedition_id", Long.class),
                rs.getString("expedition_name"),
                rs.getString("request_status")));
    }

    public List<ResourceAmount> stageRequirements(Long shipId, int stage) {
        return jdbc.query("""
                select resource, quantity
                  from ship_stage_requirement
                 where ship_id = :shipId and stage = :stage
                 order by resource
                """, Map.of("shipId", shipId, "stage", stage), (rs, rowNum) -> new ResourceAmount(
                rs.getString("resource"), rs.getInt("quantity")));
    }

    public record ShipTypeRow(String code, String name, int capacity) {
    }

    public List<ShipTypeRow> shipTypes() {
        return jdbc.query("select code, name, capacity from ship_type order by capacity", Map.of(),
                (rs, rowNum) -> new ShipTypeRow(rs.getString("code"), rs.getString("name"), rs.getInt("capacity")));
    }

    public List<ResourceAmount> recipe(String typeCode) {
        return jdbc.query("""
                select resource, sum(quantity)::integer as quantity
                  from ship_type_requirement
                 where ship_type_code = :typeCode
                 group by resource
                 order by resource
                """, Map.of("typeCode", typeCode), (rs, rowNum) -> new ResourceAmount(
                rs.getString("resource"), rs.getInt("quantity")));
    }
}
