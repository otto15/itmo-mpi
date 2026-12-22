package com.drakkar.erp.api;

import com.drakkar.erp.access.AccessApi;
import com.drakkar.erp.access.AuthenticatedUser;
import com.drakkar.erp.access.Role;
import com.drakkar.erp.access.RoleGuard;
import com.drakkar.erp.demo.DemoResetService;
import com.drakkar.erp.dto.ApiModels;
import com.drakkar.erp.expedition.CrewCommands;
import com.drakkar.erp.expedition.ExpeditionCommands;
import com.drakkar.erp.expedition.PreparationCommands;
import com.drakkar.erp.infrastructure.AuthenticationFilter;
import com.drakkar.erp.resources.FleetStockApi;
import com.drakkar.erp.resources.ShipyardCommands;
import com.drakkar.erp.screen.DemoQueryService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api")
public class DrakkarController {
    private final DemoQueryService queries;
    private final AccessApi access;
    private final DemoResetService resetService;
    private final CrewCommands crew;
    private final ShipyardCommands shipyard;
    private final ExpeditionCommands expeditions;
    private final PreparationCommands preparation;
    private final FleetStockApi stock;

    public DrakkarController(
            DemoQueryService queries,
            AccessApi access,
            DemoResetService resetService,
            CrewCommands crew,
            ShipyardCommands shipyard,
            ExpeditionCommands expeditions,
            PreparationCommands preparation,
            FleetStockApi stock
    ) {
        this.queries = queries;
        this.access = access;
        this.resetService = resetService;
        this.crew = crew;
        this.shipyard = shipyard;
        this.expeditions = expeditions;
        this.preparation = preparation;
        this.stock = stock;
    }

    @PostMapping("/auth/login")
    public ApiModels.LoginResponse login(@Valid @RequestBody ApiModels.LoginRequest request) {
        return access.login(request);
    }

    @PostMapping("/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest servletRequest) {
        access.logout(bearer(servletRequest));
    }

    @GetMapping("/demo/state")
    public ApiModels.DemoState state(HttpServletRequest servletRequest) {
        return queries.state(current(servletRequest));
    }

    @PostMapping("/demo/reset")
    public ApiModels.MessageResponse reset(HttpServletRequest servletRequest) {
        AuthenticatedUser actor = current(servletRequest);
        RoleGuard.require(actor.role(), Role.JARL);
        resetService.reset(actor.settlementId());
        return new ApiModels.MessageResponse("DEMO_RESET", "Исходное состояние восстановлено");
    }

    @PostMapping("/provisioning/settlements")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiModels.ProvisionSettlementResponse provisionSettlement(
            @RequestHeader(value = "X-Provisioning-Key", required = false) String provisioningKey,
            @Valid @RequestBody ApiModels.ProvisionSettlementRequest request
    ) {
        return access.provision(provisioningKey, request);
    }

    @GetMapping("/expeditions")
    public List<ApiModels.ExpeditionSummaryView> searchExpeditions(
            @RequestParam(value = "query", required = false) String query,
            @RequestParam(value = "status", required = false) String status,
            HttpServletRequest servletRequest
    ) {
        AuthenticatedUser actor = current(servletRequest);
        RoleGuard.require(actor.role(), Role.JARL);
        return queries.search(actor, query, status);
    }

    @PostMapping("/expeditions")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiModels.MessageResponse createExpedition(
            @Valid @RequestBody ApiModels.CreateExpeditionRequest request,
            HttpServletRequest servletRequest
    ) {
        AuthenticatedUser actor = current(servletRequest);
        RoleGuard.require(actor.role(), Role.JARL);
        Long id = expeditions.create(actor, request);
        return new ApiModels.MessageResponse("EXPEDITION_PLANNED", id.toString());
    }

    @PostMapping("/expeditions/{expeditionId}/crew")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiModels.MessageResponse addCrew(
            @PathVariable Long expeditionId,
            @Valid @RequestBody ApiModels.AddCrewRequest request,
            HttpServletRequest servletRequest
    ) {
        AuthenticatedUser actor = current(servletRequest);
        RoleGuard.require(actor.role(), Role.JARL);
        Long assignmentId = crew.add(actor, expeditionId, request);
        return new ApiModels.MessageResponse("CREW_MEMBER_ASSIGNED", assignmentId.toString());
    }

    @PostMapping("/crew/{assignmentId}/role")
    public ApiModels.MessageResponse changeCrewRole(
            @PathVariable Long assignmentId,
            @Valid @RequestBody ApiModels.ChangeCrewRoleRequest request,
            HttpServletRequest servletRequest
    ) {
        AuthenticatedUser actor = current(servletRequest);
        RoleGuard.require(actor.role(), Role.JARL);
        crew.changeRole(actor, assignmentId, request);
        return new ApiModels.MessageResponse("CREW_ROLE_CHANGED", "Роль участника изменена");
    }

    @PostMapping("/crew/{assignmentId}/remove")
    public ApiModels.MessageResponse removeCrewMember(
            @PathVariable Long assignmentId,
            @Valid @RequestBody ApiModels.RemoveCrewRequest request,
            HttpServletRequest servletRequest
    ) {
        AuthenticatedUser actor = current(servletRequest);
        RoleGuard.require(actor.role(), Role.JARL);
        crew.remove(actor, assignmentId, request);
        return new ApiModels.MessageResponse("CREW_MEMBER_REMOVED", "Участник исключён из команды");
    }

    @PostMapping("/crew/{assignmentId}/decision")
    public ApiModels.MessageResponse decide(
            @PathVariable Long assignmentId,
            @Valid @RequestBody ApiModels.CrewDecisionRequest request,
            HttpServletRequest servletRequest
    ) {
        AuthenticatedUser actor = current(servletRequest);
        RoleGuard.require(actor.role(), Role.WARRIOR);
        crew.decide(actor, assignmentId, request);
        return new ApiModels.MessageResponse("PARTICIPATION_UPDATED", "Статус участия обновлён");
    }

    @PostMapping("/ships/{shipId}/complete-stage")
    public ApiModels.MessageResponse completeStage(
            @PathVariable Long shipId,
            @Valid @RequestBody ApiModels.CompleteStageRequest request,
            HttpServletRequest servletRequest
    ) {
        AuthenticatedUser actor = current(servletRequest);
        RoleGuard.require(actor.role(), Role.SHIPBUILDER);
        shipyard.completeStage(actor, shipId, request);
        return new ApiModels.MessageResponse("SHIP_STAGE_COMPLETED", "Этап завершён, ресурсы списаны атомарно");
    }

    @PostMapping("/expeditions/{expeditionId}/ships")
    public ApiModels.MessageResponse assignShip(
            @PathVariable Long expeditionId,
            @Valid @RequestBody ApiModels.AssignShipRequest request,
            HttpServletRequest servletRequest
    ) {
        AuthenticatedUser actor = current(servletRequest);
        RoleGuard.require(actor.role(), Role.JARL);
        preparation.assignShip(actor, expeditionId, request.shipId());
        return new ApiModels.MessageResponse("SHIP_ASSIGNED", "Корабль добавлен во флот похода");
    }

    @DeleteMapping("/expeditions/{expeditionId}/ships/{shipId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeShip(
            @PathVariable Long expeditionId,
            @PathVariable Long shipId,
            HttpServletRequest servletRequest
    ) {
        AuthenticatedUser actor = current(servletRequest);
        RoleGuard.require(actor.role(), Role.JARL);
        preparation.removeShip(actor, expeditionId, shipId);
    }

    @PostMapping("/expeditions/{expeditionId}/start")
    public ApiModels.MessageResponse startExpedition(
            @PathVariable Long expeditionId,
            @Valid @RequestBody ApiModels.StartExpeditionRequest request,
            HttpServletRequest servletRequest
    ) {
        AuthenticatedUser actor = current(servletRequest);
        RoleGuard.require(actor.role(), Role.JARL);
        expeditions.start(actor, expeditionId, request);
        return new ApiModels.MessageResponse("EXPEDITION_STARTED", "Поход начат");
    }

    @PostMapping("/expeditions/{expeditionId}/ship-requests")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiModels.MessageResponse requestShip(
            @PathVariable Long expeditionId,
            @Valid @RequestBody ApiModels.RequestShipRequest request,
            HttpServletRequest servletRequest
    ) {
        AuthenticatedUser actor = current(servletRequest);
        RoleGuard.require(actor.role(), Role.JARL);
        Long requestId = preparation.requestShip(actor, expeditionId, request);
        return new ApiModels.MessageResponse("SHIP_BUILD_REQUESTED", requestId.toString());
    }

    @PostMapping("/ships/{shipId}/bless")
    public ApiModels.MessageResponse bless(@PathVariable Long shipId, HttpServletRequest servletRequest) {
        AuthenticatedUser actor = current(servletRequest);
        RoleGuard.require(actor.role(), Role.PRIEST);
        shipyard.bless(actor, shipId);
        return new ApiModels.MessageResponse("SHIP_BLESSED", "Блот подтверждён жрецом");
    }

    @PostMapping("/stock/{resource}")
    public ApiModels.MessageResponse updateStock(
            @PathVariable String resource,
            @Valid @RequestBody ApiModels.StockUpdateRequest request,
            HttpServletRequest servletRequest
    ) {
        AuthenticatedUser actor = current(servletRequest);
        RoleGuard.require(actor.role(), Role.VILLAGER, Role.JARL);
        stock.updateStock(actor, resource, request);
        return new ApiModels.MessageResponse("STOCK_UPDATED", "Остаток склада сохранён");
    }

    @PostMapping("/expeditions/{expeditionId}/finalization-preview")
    public List<ApiModels.AllocationView> preview(
            @PathVariable Long expeditionId,
            @Valid @RequestBody ApiModels.FinalizeRequest request,
            HttpServletRequest servletRequest
    ) {
        AuthenticatedUser actor = current(servletRequest);
        RoleGuard.require(actor.role(), Role.JARL);
        return expeditions.preview(actor, expeditionId, request);
    }

    @PostMapping("/expeditions/{expeditionId}/finalize")
    public List<ApiModels.AllocationView> finalizeExpedition(
            @PathVariable Long expeditionId,
            @Valid @RequestBody ApiModels.FinalizeRequest request,
            HttpServletRequest servletRequest
    ) {
        AuthenticatedUser actor = current(servletRequest);
        RoleGuard.require(actor.role(), Role.JARL);
        return expeditions.finalizeExpedition(actor, expeditionId, request);
    }

    private AuthenticatedUser current(HttpServletRequest request) {
        return (AuthenticatedUser) request.getAttribute(AuthenticationFilter.USER_ATTRIBUTE);
    }

    private String bearer(HttpServletRequest request) {
        return request.getHeader("Authorization").substring("Bearer ".length());
    }
}
