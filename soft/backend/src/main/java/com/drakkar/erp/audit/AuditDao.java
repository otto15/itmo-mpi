package com.drakkar.erp.audit;

import com.drakkar.erp.access.AuthenticatedUser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;

@Repository
public class AuditDao implements AuditLog {
    private final NamedParameterJdbcTemplate jdbc;
    private final ApplicationEventPublisher events;
    private final ObjectMapper json;

    public AuditDao(NamedParameterJdbcTemplate jdbc, ApplicationEventPublisher events, ObjectMapper json) {
        this.jdbc = jdbc;
        this.events = events;
        this.json = json;
    }

    @Override
    public void append(AuthenticatedUser actor, String eventType, String aggregateType, Long aggregateId,
                       Map<String, ?> details) {
        insert(actor.settlementId(), actor.id(), actor.role().name(), eventType, aggregateType, aggregateId, details);
    }

    @Override
    public void appendSystem(Long settlementId, String eventType, String aggregateType, Long aggregateId,
                             Map<String, ?> details) {
        insert(settlementId, null, "SYSTEM", eventType, aggregateType, aggregateId, details);
    }

    @Override
    public List<AuditEntry> expeditionHistory(Long settlementId, Long expeditionId) {
        return jdbc.query("""
                select distinct ae.id, ae.happened_at, ae.actor_role, ae.event_type,
                       ae.aggregate_type, ae.aggregate_id, ae.details::text, u.display_name as actor_name
                  from audit_event ae
                  left join app_user u on u.id = ae.actor_user_id
                 where ae.settlement_id = :settlementId
                   and (
                       (ae.aggregate_type = 'EXPEDITION' and ae.aggregate_id = :expeditionId)
                       or (ae.aggregate_type = 'CREW_ASSIGNMENT' and exists (
                           select 1 from crew_assignment ca
                            where ca.id = ae.aggregate_id and ca.expedition_id = :expeditionId
                       ))
                       or (ae.aggregate_type = 'SHIP' and exists (
                           select 1 from expedition_ship es
                            where es.ship_id = ae.aggregate_id and es.expedition_id = :expeditionId
                       ))
                   )
                 order by ae.happened_at desc, ae.id desc
                 limit 10
                """, Map.of(
                "settlementId", settlementId,
                "expeditionId", expeditionId), (rs, rowNum) -> new AuditEntry(
                rs.getLong("id"),
                rs.getTimestamp("happened_at").toInstant(),
                rs.getString("actor_role"),
                rs.getString("actor_name"),
                rs.getString("event_type"),
                rs.getString("aggregate_type"),
                rs.getLong("aggregate_id"),
                rs.getString("details")));
    }

    private void insert(Long settlementId, Long userId, String role, String eventType,
                        String aggregateType, Long aggregateId, Map<String, ?> details) {
        jdbc.update("""
                insert into audit_event(settlement_id, actor_user_id, actor_role, event_type, aggregate_type, aggregate_id, details)
                values (:settlement, :user, :role, :event, :type, :id, cast(:details as jsonb))
                """, new MapSqlParameterSource().addValue("settlement", settlementId).addValue("user", userId)
                .addValue("role", role).addValue("event", eventType).addValue("type", aggregateType)
                .addValue("id", aggregateId).addValue("details", toJson(details)));
        events.publishEvent(new StateChanged(settlementId, aggregateType, aggregateId));
    }

    private String toJson(Map<String, ?> details) {
        try {
            return json.writeValueAsString(details);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Детали аудита не сериализуются в JSON", exception);
        }
    }
}
