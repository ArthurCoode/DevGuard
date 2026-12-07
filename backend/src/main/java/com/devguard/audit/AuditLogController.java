package com.devguard.audit;

import com.devguard.audit.AuditLogDtos.AuditLogView;
import com.devguard.audit.AuditLogDtos.Page;
import com.devguard.audit.AuditLogService.ListParams;
import com.devguard.shared.security.CurrentUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.UUID;

/**
 * Histórico de auditoria da organização. Só leitura: auditoria não se edita
 * nem se apaga pela API — é isso que a torna confiável.
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/audit-logs")
public class AuditLogController {

    private final AuditLogService service;

    public AuditLogController(AuditLogService service) {
        this.service = service;
    }

    /** Ex.: ?category=member,invitation&actor={userId}&limit=50&cursor=... */
    @GetMapping
    public Page<AuditLogView> list(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                   @RequestParam(required = false) Set<String> category,
                                   @RequestParam(required = false) UUID actor,
                                   @RequestParam(required = false) String cursor,
                                   @RequestParam(required = false) Integer limit) {
        return service.list(organizationId, CurrentUser.id(jwt), new ListParams(category, actor, cursor, limit));
    }
}
