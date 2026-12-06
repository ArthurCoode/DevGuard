package com.devguard.event.operation;

import com.devguard.event.operation.OperationViews.OperationDetail;
import com.devguard.event.operation.OperationViews.OperationFilter;
import com.devguard.event.operation.OperationViews.OperationSummary;
import com.devguard.event.query.EventViews.Page;
import com.devguard.shared.security.CurrentUser;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

/**
 * Operações de um projeto.
 *
 * A timeline é acessada pelo id (UUID) da operação, e não pelo correlationId
 * na URL: correlationIds vêm dos sistemas do cliente e podem conter "/", "?"
 * ou espaços, que quebrariam a rota. Para achar uma operação pelo
 * correlationId, use o filtro da listagem: /operations?correlationId=order-48213
 *
 * Operações paradas (eventos ausentes): /operations?sequenceStatus=STALLED
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/projects/{projectId}/operations")
public class OperationController {

    private final OperationQueryService queryService;

    public OperationController(OperationQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping
    public Page<OperationSummary> list(@AuthenticationPrincipal Jwt jwt,
                                       @PathVariable UUID organizationId,
                                       @PathVariable UUID projectId,
                                       @RequestParam(required = false) String status,
                                       @RequestParam(required = false) String sequenceStatus,
                                       @RequestParam(required = false) String environment,
                                       @RequestParam(required = false) String correlationId,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
                                       @RequestParam(required = false) String cursor,
                                       @RequestParam(required = false) Integer limit) {
        return queryService.list(organizationId, CurrentUser.id(jwt), projectId,
                new OperationFilter(status, sequenceStatus, environment, correlationId, from, to, cursor, limit));
    }

    @GetMapping("/{operationId}")
    public OperationDetail timeline(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                    @PathVariable UUID projectId, @PathVariable UUID operationId) {
        return queryService.timeline(organizationId, CurrentUser.id(jwt), projectId, operationId);
    }
}
