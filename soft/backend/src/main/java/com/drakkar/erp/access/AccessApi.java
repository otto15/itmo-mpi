package com.drakkar.erp.access;

import com.drakkar.erp.dto.ApiModels;

import java.util.Collection;
import java.util.List;
import java.util.Map;

public interface AccessApi {
    ApiModels.LoginResponse login(ApiModels.LoginRequest request);

    void logout(String token);

    AuthenticatedUser authenticate(String token);

    AuthenticatedUser sessionUser(String tokenHash);

    String tokenHash(String token);

    ApiModels.ProvisionSettlementResponse provision(String provisioningKey, ApiModels.ProvisionSettlementRequest request);

    boolean lockMember(Long settlementId, Long userId, Role role);

    List<Member> members(Long settlementId, Role role);

    Map<Long, String> displayNames(Long settlementId, Collection<Long> userIds);
}
