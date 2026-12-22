package com.drakkar.erp.dto;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class ApiModels {
    private ApiModels() {
    }

    public record DemoState(
            List<ExpeditionView> expeditions,
            List<CrewView> crew,
            List<UserView> availableUsers,
            List<ShipView> ships,
            List<ShipTypeView> shipTypes,
            List<StockView> stock,
            List<AllocationView> allocations,
            String activeSettlementName,
            boolean demoResetAvailable
    ) {
    }

    public record ExpeditionView(
            Long id,
            String name,
            String target,
            String status,
            LocalDate plannedDeparture,
            int crewSize,
            int readyCapacity,
            int plannedCapacity,
            List<FleetShipView> fleet,
            List<AuditView> audit,
            int version,
            boolean immutable,
            LootRequest loot,
            PreparationView preparation,
            Instant startedAt,
            Instant finalizedAt
    ) {
    }

    public record ExpeditionSummaryView(
            Long id,
            String name,
            String target,
            String status,
            LocalDate plannedDeparture,
            Instant startedAt,
            Instant finalizedAt,
            LootRequest loot
    ) {
    }

    public record CrewView(
            Long id,
            Long expeditionId,
            Long userId,
            String userName,
            String expeditionRole,
            String participationStatus,
            boolean alive,
            int version
    ) {
    }

    public record UserView(Long id, String displayName, String systemRole) {
    }

    public record ShipView(
            Long id,
            String name,
            String typeCode,
            String typeName,
            int capacity,
            int stage,
            String stageName,
            int progress,
            boolean blessed,
            int version,
            boolean available,
            Long expeditionId,
            String expeditionName,
            String requestStatus,
            List<RequirementView> requirements
    ) {
    }

    public record FleetShipView(
            Long id,
            String name,
            String typeName,
            int capacity,
            int stage,
            boolean ready,
            String requestStatus
    ) {
    }

    public record ShipTypeView(
            String code,
            String name,
            int capacity,
            List<RecipeResourceView> recipe
    ) {
    }

    public record RecipeResourceView(String resource, int quantity) {
    }

    public record RequirementView(String resource, int quantity, int available) {
    }

    public record StockView(String resource, int quantity, int version, int reserved, int available) {
    }

    public record RoutePoint(@NotBlank(message = "укажите название точки") @Size(max = 160) String name,
                             @Min(value = 0, message = "расстояние не может быть отрицательным") int distanceKm) {}
    public record Blocker(String code, String message) {}
    public record ReadinessView(boolean ready, List<Blocker> blockers) {}
    public record ReservationView(Long id, String status, Instant expiresAt, List<RecipeResourceView> resources) {}
    public record PreparationView(List<RoutePoint> route, List<RecipeResourceView> requirements,
                                  List<ReservationView> reservations, ReadinessView readiness,
                                  Instant startedAt, JsonNode snapshot) {}
    public record ReserveRequest(@Min(0) int expectedVersion) {}
    public record PreparationRequest(@NotNull @Size(min = 2, max = 30) List<@NotNull @Valid RoutePoint> route,
                                     @Size(min = 1, max = 32) List<@NotNull @Valid SupplyRequest> resources,
                                     @Min(0) int expectedVersion) {}
    public record StockUpdateRequest(@Min(value = 0, message = "количество не может быть отрицательным") int quantity,
                                     @Min(0) Integer expectedVersion) {}
    public record SupplyRequest(@NotBlank String resource, @Min(1) int quantity) {}

    public record AllocationView(Long expeditionId, String recipient, String category, LootRequest loot) {
    }

    public record AuditView(
            long id,
            Instant happenedAt,
            String actorRole,
            String actorName,
            String eventType,
            String aggregateType,
            Long aggregateId,
            String details
    ) {
    }

    public record LootRequest(
            @Min(0) int gold,
            @Min(0) int provisions,
            @Min(0) int thralls
    ) {
    }

    public record CrewDecisionRequest(
            @NotBlank String decision,
            @Min(0) int expectedVersion
    ) {
    }

    public record AddCrewRequest(
            @NotNull Long userId,
            @NotBlank @Size(max = 80) String expeditionRole,
            @NotNull @Min(0) Integer expectedVersion
    ) {
    }

    public record ChangeCrewRoleRequest(
            @NotBlank @Size(max = 80) String expeditionRole,
            @Min(0) int expectedVersion
    ) {
    }

    public record RemoveCrewRequest(@Min(0) int expectedVersion) {
    }

    public record CreateExpeditionRequest(
            @NotBlank(message = "укажите название похода") @Size(max = 160) String name,
            @NotBlank(message = "укажите цель похода") @Size(max = 240) String target,
            @NotNull(message = "укажите планируемую дату выхода") LocalDate plannedDeparture
    ) {
    }

    public record CompleteStageRequest(@Min(0) int expectedVersion) {
    }

    public record AssignShipRequest(@NotNull Long shipId) {
    }

    public record StartExpeditionRequest(@Min(0) int expectedVersion) {
    }

    public record RequestShipRequest(
            @NotBlank @Size(max = 120) String shipName,
            @NotBlank String shipTypeCode
    ) {
    }

    public record FinalizeRequest(
            @Valid @NotNull LootRequest loot,
            List<Long> fallenAssignmentIds,
            @Min(0) int expectedVersion
    ) {
        public FinalizeRequest {
            fallenAssignmentIds = fallenAssignmentIds == null ? List.of() : List.copyOf(fallenAssignmentIds);
        }
    }

    public record MessageResponse(String code, String message) {
    }

    public record LoginRequest(
            @NotBlank String username,
            @NotBlank String password
    ) {
    }

    public record LoginResponse(
            String token,
            Instant expiresAt,
            Long userId,
            String displayName,
            String role
    ) {
    }

    public record ProvisionSettlementRequest(
            @NotBlank @Size(max = 160) String settlementName,
            @NotBlank @Size(max = 120) String jarlDisplayName,
            @NotBlank @Size(max = 80)
            @Pattern(regexp = "[A-Za-z0-9._-]+", message = "допустимы латинские буквы, цифры, точка, дефис и подчёркивание")
            String username,
            @NotBlank @Size(min = 10, max = 200) String password
    ) {
    }

    public record ProvisionSettlementResponse(Long settlementId, String settlementName, String username) {
    }

    public record ErrorResponse(String code, String message, Instant timestamp) {
    }
}
