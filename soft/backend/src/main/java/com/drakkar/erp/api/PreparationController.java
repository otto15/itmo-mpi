package com.drakkar.erp.api;

import com.drakkar.erp.access.AuthenticatedUser;
import com.drakkar.erp.access.Role;
import com.drakkar.erp.access.RoleGuard;
import com.drakkar.erp.dto.ApiModels.MessageResponse;
import com.drakkar.erp.dto.ApiModels.PreparationRequest;
import com.drakkar.erp.dto.ApiModels.ReserveRequest;
import com.drakkar.erp.expedition.PreparationCommands;
import com.drakkar.erp.infrastructure.AuthenticationFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/expeditions/{id}")
public class PreparationController {
    private final PreparationCommands preparation;

    public PreparationController(PreparationCommands preparation) {
        this.preparation = preparation;
    }

    @PostMapping("/preparation")
    public MessageResponse save(@PathVariable Long id, @Valid @RequestBody PreparationRequest request,
                                HttpServletRequest servlet) {
        AuthenticatedUser actor = actor(servlet);
        RoleGuard.require(actor.role(), Role.JARL, Role.NAVIGATOR);
        preparation.savePlan(actor, id, request);
        return request.resources() == null
                ? new MessageResponse("ROUTE_UPDATED", "Маршрут сохранён")
                : new MessageResponse("PREPARATION_UPDATED", "Маршрут и припасы сохранены");
    }

    @PostMapping("/reservations")
    public MessageResponse reserve(@PathVariable Long id, @Valid @RequestBody ReserveRequest request,
                                   HttpServletRequest servlet) {
        AuthenticatedUser actor = actor(servlet);
        RoleGuard.require(actor.role(), Role.JARL);
        preparation.reserve(actor, id, request);
        return new MessageResponse("RESOURCES_RESERVED", "Припасы зарезервированы");
    }

    private AuthenticatedUser actor(HttpServletRequest servlet) {
        return (AuthenticatedUser) servlet.getAttribute(AuthenticationFilter.USER_ATTRIBUTE);
    }
}
