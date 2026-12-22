package com.drakkar.erp.expedition;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Repository
public class CrewDao {
    public record Assignment(Long id, Long expeditionId, Long userId, String expeditionRole,
                             String participationStatus, int version) {
    }

    public record CrewRow(Long id, Long expeditionId, Long userId, String userName, String expeditionRole,
                          String participationStatus, boolean alive, int version) {
    }

    private final NamedParameterJdbcTemplate jdbc;

    public CrewDao(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Set<Long> occupiedUserIds(Long settlementId) {
        return new HashSet<>(jdbc.queryForList("""
                select ca.user_id
                  from crew_assignment ca
                  join expedition e on e.id = ca.expedition_id
                 where e.settlement_id = :settlementId
                   and ca.participation_status in ('PENDING', 'CONFIRMED')
                   and e.status in ('PREPARATION', 'SAILING')
                """, Map.of("settlementId", settlementId), Long.class));
    }

    public Assignment findInExpedition(Long expeditionId, Long userId) {
        return jdbc.query("""
                select id, expedition_id, user_id, expedition_role, participation_status, version
                  from crew_assignment
                 where expedition_id = :expeditionId and user_id = :userId
                   for update
                """, Map.of("expeditionId", expeditionId, "userId", userId), rs -> rs.next() ? assignment(rs) : null);
    }

    public Assignment lockAssignment(Long settlementId, Long assignmentId) {
        return jdbc.query("""
                select ca.id, ca.expedition_id, ca.user_id, ca.expedition_role, ca.participation_status, ca.version
                  from crew_assignment ca
                  join expedition e on e.id = ca.expedition_id
                 where ca.id = :assignmentId and e.settlement_id = :settlementId
                   for update of ca
                """, Map.of("assignmentId", assignmentId, "settlementId", settlementId),
                rs -> rs.next() ? assignment(rs) : null);
    }

    public Long createAssignment(Long expeditionId, Long userId, String expeditionRole) {
        return jdbc.queryForObject("""
                insert into crew_assignment(expedition_id, user_id, expedition_role, participation_status)
                values (:expeditionId, :userId, :expeditionRole, 'PENDING')
                returning id
                """, Map.of(
                "expeditionId", expeditionId,
                "userId", userId,
                "expeditionRole", expeditionRole), Long.class);
    }

    public void reinvite(Long assignmentId, String expeditionRole) {
        jdbc.update("""
                update crew_assignment
                   set participation_status = 'PENDING', expedition_role = :role, version = version + 1
                 where id = :id
                """, Map.of("id", assignmentId, "role", expeditionRole));
    }

    public void changeRole(Long assignmentId, String expeditionRole) {
        jdbc.update("""
                update crew_assignment set expedition_role = :role, version = version + 1 where id = :id
                """, Map.of("id", assignmentId, "role", expeditionRole));
    }

    public void remove(Long assignmentId) {
        jdbc.update("""
                update crew_assignment set participation_status = 'REMOVED', version = version + 1 where id = :id
                """, Map.of("id", assignmentId));
    }

    public boolean updateDecision(Long settlementId, Long actorId, Long assignmentId, String decision,
                                  int expectedVersion) {
        return jdbc.update("""
                update crew_assignment ca
                   set participation_status = :decision, version = ca.version + 1
                  from expedition e
                 where ca.id = :assignmentId
                   and ca.expedition_id = e.id
                   and ca.user_id = :actorId
                   and e.settlement_id = :settlementId
                   and e.status = 'PREPARATION'
                   and ca.participation_status = 'PENDING'
                   and ca.version = :expectedVersion
                """, Map.of(
                "decision", decision,
                "assignmentId", assignmentId,
                "actorId", actorId,
                "settlementId", settlementId,
                "expectedVersion", expectedVersion)) == 1;
    }

    public Long ownExpedition(Long settlementId, Long userId, Long assignmentId) {
        return jdbc.query("""
                select ca.expedition_id from crew_assignment ca join expedition e on e.id = ca.expedition_id
                 where ca.id = :id and ca.user_id = :user and e.settlement_id = :settlement
                """, Map.of("id", assignmentId, "user", userId, "settlement", settlementId),
                rs -> rs.next() ? rs.getLong(1) : null);
    }

    public CrewCounts crewCounts(Long expeditionId) {
        CrewCounts counts = jdbc.queryForObject("""
                select (count(*) filter (where participation_status = 'CONFIRMED'))::integer as confirmed,
                       (count(*) filter (where participation_status = 'PENDING'))::integer as pending
                  from crew_assignment
                 where expedition_id = :expeditionId
                """, Map.of("expeditionId", expeditionId), (rs, rowNum) -> new CrewCounts(
                rs.getInt("confirmed"), rs.getInt("pending")));
        return counts == null ? new CrewCounts(0, 0) : counts;
    }

    public List<Assignment> confirmed(Long expeditionId) {
        return jdbc.query("""
                select id, expedition_id, user_id, expedition_role, participation_status, version
                  from crew_assignment
                 where expedition_id = :expeditionId and participation_status = 'CONFIRMED'
                 order by id
                """, Map.of("expeditionId", expeditionId), (rs, rowNum) -> assignment(rs));
    }

    public List<CrewMember> confirmedCrew(Long expeditionId) {
        return jdbc.query("""
                select ca.id, u.display_name
                  from crew_assignment ca
                  join app_user u on u.id = ca.user_id
                 where ca.expedition_id = :expeditionId and ca.participation_status = 'CONFIRMED'
                 order by u.display_name
                """, Map.of("expeditionId", expeditionId), (rs, rowNum) -> new CrewMember(
                rs.getLong("id"), rs.getString("display_name")));
    }

    public boolean markFallen(Long expeditionId, Long assignmentId) {
        return jdbc.update("""
                update crew_assignment set alive = false, version = version + 1
                 where expedition_id = :expeditionId and id = :assignmentId
                """, Map.of("expeditionId", expeditionId, "assignmentId", assignmentId)) == 1;
    }

    public List<CrewRow> crew(Long settlementId) {
        return jdbc.query("""
                select ca.id, ca.expedition_id, ca.user_id, u.display_name, ca.expedition_role,
                       ca.participation_status, ca.alive, ca.version
                  from crew_assignment ca
                  join app_user u on u.id = ca.user_id
                  join expedition e on e.id = ca.expedition_id
                 where e.settlement_id = :settlementId and ca.participation_status <> 'REMOVED'
                 order by ca.expedition_id, u.display_name
                """, Map.of("settlementId", settlementId), (rs, rowNum) -> new CrewRow(
                rs.getLong("id"),
                rs.getLong("expedition_id"),
                rs.getLong("user_id"),
                rs.getString("display_name"),
                rs.getString("expedition_role"),
                rs.getString("participation_status"),
                rs.getBoolean("alive"),
                rs.getInt("version")));
    }

    private Assignment assignment(ResultSet rs) throws SQLException {
        return new Assignment(
                rs.getLong("id"),
                rs.getLong("expedition_id"),
                rs.getLong("user_id"),
                rs.getString("expedition_role"),
                rs.getString("participation_status"),
                rs.getInt("version"));
    }
}
