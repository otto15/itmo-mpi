package com.drakkar.erp.access;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Repository
public class SettlementDao {
    private final NamedParameterJdbcTemplate jdbc;

    public SettlementDao(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean usernameExists(String username) {
        Integer found = jdbc.query("""
                select 1 from app_user where lower(username) = lower(:username)
                """, Map.of("username", username), rs -> rs.next() ? 1 : null);
        return found != null;
    }

    public Long createSettlement(String name) {
        return jdbc.queryForObject(
                "insert into settlement(name) values (:name) returning id",
                Map.of("name", name),
                Long.class);
    }

    public Long createUser(String displayName, String username, byte[] salt, byte[] hash) {
        return jdbc.queryForObject("""
                insert into app_user(display_name, username, password_salt, password_hash)
                values (:displayName, :username, :salt, :hash)
                returning id
                """, Map.of(
                "displayName", displayName,
                "username", username,
                "salt", salt,
                "hash", hash), Long.class);
    }

    public void addJarlMembership(Long settlementId, Long userId) {
        jdbc.update("""
                insert into settlement_membership(settlement_id, user_id, member_role)
                values (:settlementId, :userId, 'JARL')
                """, Map.of(
                "settlementId", settlementId,
                "userId", userId));
    }

    public boolean lockMember(Long settlementId, Long userId, Role role) {
        Integer found = jdbc.query("""
                select 1 from settlement_membership
                 where settlement_id = :settlementId and user_id = :userId and member_role = :role
                   for update
                """, Map.of(
                "settlementId", settlementId,
                "userId", userId,
                "role", role.name()), rs -> rs.next() ? 1 : null);
        return found != null;
    }

    public List<Member> members(Long settlementId, Role role) {
        return jdbc.query("""
                select u.id, u.display_name, sm.member_role
                  from settlement_membership sm
                  join app_user u on u.id = sm.user_id
                 where sm.settlement_id = :settlementId and sm.member_role = :role and u.enabled = true
                 order by u.display_name
                """, Map.of(
                "settlementId", settlementId,
                "role", role.name()), (rs, rowNum) -> new Member(
                rs.getLong("id"),
                rs.getString("display_name"),
                Role.valueOf(rs.getString("member_role"))));
    }

    public Map<Long, String> displayNames(Long settlementId, Collection<Long> userIds) {
        Map<Long, String> names = new HashMap<>();
        if (userIds.isEmpty()) {
            return names;
        }
        jdbc.query("""
                select u.id, u.display_name
                  from app_user u
                  join settlement_membership sm on sm.user_id = u.id
                 where sm.settlement_id = :settlementId and u.id in (:userIds)
                """, Map.of(
                "settlementId", settlementId,
                "userIds", userIds), rs -> {
            names.put(rs.getLong("id"), rs.getString("display_name"));
        });
        return names;
    }
}
