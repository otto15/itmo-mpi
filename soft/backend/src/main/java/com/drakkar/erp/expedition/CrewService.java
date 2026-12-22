package com.drakkar.erp.expedition;

import com.drakkar.erp.access.AccessApi;
import com.drakkar.erp.access.AuthenticatedUser;
import com.drakkar.erp.access.Role;
import com.drakkar.erp.audit.AuditLog;
import com.drakkar.erp.dto.ApiModels;
import com.drakkar.erp.infrastructure.TransactionSupport;
import com.drakkar.erp.shared.DomainException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Service
public class CrewService implements CrewCommands {
    private static final Set<String> ACTIVE = Set.of("PENDING", "CONFIRMED");

    private final CrewDao dao;
    private final ExpeditionDao expeditions;
    private final AccessApi access;
    private final AuditLog audit;
    private final TransactionSupport transactions;

    public CrewService(CrewDao dao, ExpeditionDao expeditions, AccessApi access, AuditLog audit,
                       TransactionSupport transactions) {
        this.dao = dao;
        this.expeditions = expeditions;
        this.access = access;
        this.audit = audit;
        this.transactions = transactions;
    }

    @Override
    @Transactional
    public Long add(AuthenticatedUser actor, Long expeditionId, ApiModels.AddCrewRequest request) {
        transactions.lockSettlement(actor.settlementId());
        lockPreparation(actor.settlementId(), expeditionId, request.expectedVersion());
        if (!access.lockMember(actor.settlementId(), request.userId(), Role.WARRIOR)) {
            throw DomainException.notFound("Житель");
        }
        CrewDao.Assignment existing = dao.findInExpedition(expeditionId, request.userId());
        if (existing != null && ACTIVE.contains(existing.participationStatus())) {
            throw DomainException.conflict("ALREADY_IN_CREW", "Житель уже включён в команду похода");
        }
        if (dao.occupiedUserIds(actor.settlementId()).contains(request.userId())) {
            throw DomainException.conflict("WARRIOR_ALREADY_ASSIGNED", "Житель уже задействован в другом походе");
        }

        String role = request.expeditionRole().trim();
        Long assignmentId;
        if (existing == null) {
            assignmentId = dao.createAssignment(expeditionId, request.userId(), role);
        } else {
            assignmentId = existing.id();
            dao.reinvite(assignmentId, role);
        }
        expeditions.bumpVersion(expeditionId);
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("assignmentId", assignmentId);
        details.put("userId", request.userId());
        details.put("role", role);
        details.put("from", existing == null ? null : existing.participationStatus());
        details.put("to", "PENDING");
        details.put("result", "APPLIED");
        audit.append(actor, "CREW_MEMBER_ASSIGNED", "EXPEDITION", expeditionId, details);
        return assignmentId;
    }

    @Override
    @Transactional
    public void changeRole(AuthenticatedUser actor, Long assignmentId, ApiModels.ChangeCrewRoleRequest request) {
        CrewDao.Assignment assignment = lockForChange(actor, assignmentId, request.expectedVersion());
        String role = request.expeditionRole().trim();
        dao.changeRole(assignmentId, role);
        expeditions.bumpVersion(assignment.expeditionId());
        audit.append(actor, "CREW_ROLE_CHANGED", "EXPEDITION", assignment.expeditionId(), Map.of(
                "assignmentId", assignmentId,
                "from", assignment.expeditionRole(),
                "to", role,
                "result", "APPLIED"));
    }

    @Override
    @Transactional
    public void remove(AuthenticatedUser actor, Long assignmentId, ApiModels.RemoveCrewRequest request) {
        CrewDao.Assignment assignment = lockForChange(actor, assignmentId, request.expectedVersion());
        dao.remove(assignmentId);
        expeditions.bumpVersion(assignment.expeditionId());
        audit.append(actor, "CREW_MEMBER_REMOVED", "EXPEDITION", assignment.expeditionId(), Map.of(
                "assignmentId", assignmentId,
                "from", assignment.participationStatus(),
                "to", "REMOVED",
                "result", "APPLIED"));
    }

    @Override
    @Transactional
    public void decide(AuthenticatedUser actor, Long assignmentId, ApiModels.CrewDecisionRequest request) {
        transactions.lockSettlement(actor.settlementId());
        Long expeditionId = dao.ownExpedition(actor.settlementId(), actor.id(), assignmentId);
        if (expeditionId == null) throw DomainException.notFound("Назначение");
        ExpeditionState state = expeditions.findState(actor.settlementId(), expeditionId, true);
        if (state == null || !state.isInPreparation()) {
            throw DomainException.conflict("EXPEDITION_NOT_IN_PREPARATION", "Ответить можно только во время подготовки похода");
        }
        String decision = request.decision().toUpperCase(Locale.ROOT);
        if (!decision.equals("CONFIRMED") && !decision.equals("DECLINED")) {
            throw DomainException.conflict("INVALID_DECISION", "Доступны только CONFIRMED и DECLINED");
        }
        if (!dao.updateDecision(actor.settlementId(), actor.id(), assignmentId, decision, request.expectedVersion())) {
            throw DomainException.conflict(
                    "STALE_CREW_ASSIGNMENT",
                    "Изменения не применены: состав экспедиции был изменен Ярлом");
        }
        expeditions.bumpVersion(expeditionId);
        audit.append(actor, "PARTICIPATION_" + decision, "CREW_ASSIGNMENT", assignmentId, Map.of(
                "expeditionId", expeditionId,
                "from", "PENDING",
                "to", decision,
                "expectedVersion", request.expectedVersion(),
                "result", "APPLIED"));
    }

    private CrewDao.Assignment lockForChange(AuthenticatedUser actor, Long assignmentId, int expectedVersion) {
        transactions.lockSettlement(actor.settlementId());
        CrewDao.Assignment assignment = dao.lockAssignment(actor.settlementId(), assignmentId);
        if (assignment == null) {
            throw DomainException.notFound("Назначение");
        }
        lockPreparation(actor.settlementId(), assignment.expeditionId(), expectedVersion);
        if ("REMOVED".equals(assignment.participationStatus())) {
            throw DomainException.conflict("ASSIGNMENT_REMOVED", "Участник уже исключён из команды");
        }
        return assignment;
    }

    private void lockPreparation(Long settlementId, Long expeditionId, int expectedVersion) {
        ExpeditionState state = expeditions.findState(settlementId, expeditionId, true);
        if (state == null) {
            throw DomainException.notFound("Поход");
        }
        if (!state.isInPreparation()) {
            throw DomainException.conflict("EXPEDITION_NOT_IN_PREPARATION", "Состав можно менять только на этапе подготовки");
        }
        if (state.version() != expectedVersion) {
            throw DomainException.conflict("STALE_EXPEDITION", "Состав уже изменён другим пользователем: показан актуальный состав");
        }
    }
}
