package com.drakkar.erp.expedition;

import com.drakkar.erp.access.AuthenticatedUser;
import com.drakkar.erp.dto.ApiModels;

import java.util.List;

public interface ExpeditionCommands {
    Long create(AuthenticatedUser actor, ApiModels.CreateExpeditionRequest request);

    void start(AuthenticatedUser actor, Long expeditionId, ApiModels.StartExpeditionRequest request);

    List<ApiModels.AllocationView> preview(AuthenticatedUser actor, Long expeditionId, ApiModels.FinalizeRequest request);

    List<ApiModels.AllocationView> finalizeExpedition(AuthenticatedUser actor, Long expeditionId,
                                                      ApiModels.FinalizeRequest request);
}
