package com.devguard.integrity.divergence;

import com.devguard.integrity.divergence.DivergenceDtos.AssigneeRequest;
import com.devguard.integrity.divergence.DivergenceDtos.CommentRequest;
import com.devguard.integrity.divergence.DivergenceDtos.DivergenceDetail;
import com.devguard.integrity.divergence.DivergenceDtos.DivergenceView;
import com.devguard.integrity.divergence.DivergenceDtos.Page;
import com.devguard.integrity.divergence.DivergenceDtos.SeverityRequest;
import com.devguard.integrity.divergence.DivergenceDtos.StatusRequest;
import com.devguard.integrity.divergence.DivergenceDtos.Summary;
import com.devguard.integrity.divergence.DivergenceService.ListParams;
import com.devguard.integrity.rule.IntegrityComparator.FindingType;
import com.devguard.integrity.run.DivergenceSync.Severity;
import com.devguard.integrity.run.DivergenceSync.Status;
import com.devguard.shared.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.UUID;

/**
 * Ações sobre uma divergência são SUB-RECURSOS (/status, /assignee,
 * /severity, /comments) em vez de um PATCH genérico com tudo junto:
 *  - cada ação tem a sua validação (justificativa só vale para status);
 *  - cada uma vira um evento claro no histórico;
 *  - a permissão de cada uma pode evoluir separadamente.
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/projects/{projectId}/divergences")
public class DivergenceController {

    private final DivergenceService service;

    public DivergenceController(DivergenceService service) {
        this.service = service;
    }

    /**
     * Ex.: ?status=NEW,INVESTIGATING&severity=HIGH,CRITICAL&assignee=me&stillPresent=true&limit=50&cursor=...
     * Listas separadas por vírgula viram Set automaticamente (conversão do Spring).
     */
    @GetMapping
    public Page<DivergenceView> list(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                     @PathVariable UUID projectId,
                                     @RequestParam(required = false) UUID ruleId,
                                     @RequestParam(required = false) Set<Status> status,
                                     @RequestParam(required = false) Set<Severity> severity,
                                     @RequestParam(required = false) FindingType type,
                                     @RequestParam(required = false) String assignee,
                                     @RequestParam(required = false) Boolean stillPresent,
                                     @RequestParam(required = false) String recordKey,
                                     @RequestParam(required = false) String cursor,
                                     @RequestParam(required = false) Integer limit) {
        return service.list(organizationId, CurrentUser.id(jwt), projectId,
                new ListParams(ruleId, status, severity, type, assignee, stillPresent, recordKey, cursor, limit));
    }

    /** Declarado ANTES de /{divergenceId} só por leitura: o Spring prefere o caminho literal de qualquer jeito. */
    @GetMapping("/summary")
    public Summary summary(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                           @PathVariable UUID projectId, @RequestParam(required = false) UUID ruleId) {
        return service.summary(organizationId, CurrentUser.id(jwt), projectId, ruleId);
    }

    @GetMapping("/{divergenceId}")
    public DivergenceDetail get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                @PathVariable UUID projectId, @PathVariable UUID divergenceId) {
        return service.get(organizationId, CurrentUser.id(jwt), projectId, divergenceId);
    }

    @PostMapping("/{divergenceId}/status")
    public DivergenceDetail changeStatus(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                         @PathVariable UUID projectId, @PathVariable UUID divergenceId,
                                         @Valid @RequestBody StatusRequest request, HttpServletRequest http) {
        return service.changeStatus(organizationId, CurrentUser.id(jwt), projectId, divergenceId, request.status(),
                request.note(), http.getRemoteAddr());
    }

    @PutMapping("/{divergenceId}/assignee")
    public DivergenceDetail assign(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                   @PathVariable UUID projectId, @PathVariable UUID divergenceId,
                                   @RequestBody AssigneeRequest request, HttpServletRequest http) {
        return service.assign(organizationId, CurrentUser.id(jwt), projectId, divergenceId, request.userId(),
                http.getRemoteAddr());
    }

    @PutMapping("/{divergenceId}/severity")
    public DivergenceDetail changeSeverity(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                           @PathVariable UUID projectId, @PathVariable UUID divergenceId,
                                           @Valid @RequestBody SeverityRequest request, HttpServletRequest http) {
        return service.changeSeverity(organizationId, CurrentUser.id(jwt), projectId, divergenceId,
                request.severity(), http.getRemoteAddr());
    }

    @PostMapping("/{divergenceId}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    public DivergenceDetail comment(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                    @PathVariable UUID projectId, @PathVariable UUID divergenceId,
                                    @Valid @RequestBody CommentRequest request) {
        return service.comment(organizationId, CurrentUser.id(jwt), projectId, divergenceId, request.note());
    }
}
