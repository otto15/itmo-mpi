package com.drakkar.erp.resources;

import com.drakkar.erp.access.AuthenticatedUser;
import com.drakkar.erp.dto.ApiModels;

public interface ShipyardCommands {
    void completeStage(AuthenticatedUser actor, Long shipId, ApiModels.CompleteStageRequest request);

    void bless(AuthenticatedUser actor, Long shipId);
}
