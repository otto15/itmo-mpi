package com.drakkar.erp.expedition;

import com.drakkar.erp.access.AuthenticatedUser;
import com.drakkar.erp.dto.ApiModels;

public interface CrewCommands {
    Long add(AuthenticatedUser actor, Long expeditionId, ApiModels.AddCrewRequest request);

    void changeRole(AuthenticatedUser actor, Long assignmentId, ApiModels.ChangeCrewRoleRequest request);

    void remove(AuthenticatedUser actor, Long assignmentId, ApiModels.RemoveCrewRequest request);

    void decide(AuthenticatedUser actor, Long assignmentId, ApiModels.CrewDecisionRequest request);
}
