package com.devguard.alert;

import com.devguard.alert.AlertDtos.AlertView;
import com.devguard.alert.AlertDtos.NotificationPreferences;
import com.devguard.organization.OrganizationAccess;
import com.devguard.organization.Role;
import com.devguard.shared.security.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
public class AlertController {

    private final AlertQueryService queryService;
    private final OrganizationAccess access;
    private final JdbcTemplate jdbc;

    public AlertController(AlertQueryService queryService, OrganizationAccess access, JdbcTemplate jdbc) {
        this.queryService = queryService;
        this.access = access;
        this.jdbc = jdbc;
    }

    /** GET .../alerts?status=open */
    @GetMapping("/api/organizations/{organizationId}/projects/{projectId}/alerts")
    public List<AlertView> list(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                @PathVariable UUID projectId, @RequestParam(required = false) String status) {
        return queryService.list(organizationId, CurrentUser.id(jwt), projectId, status);
    }

    /**
     * Preferências de notificação DO PRÓPRIO usuário nesta organização.
     * Não existe "{userId}" na URL: cada um só mexe na sua — o id vem do JWT,
     * então não há como alterar a preferência de outra pessoa (nem por IDOR).
     * Qualquer papel pode (VIEWER também recebe alertas).
     */
    @GetMapping("/api/organizations/{organizationId}/notification-preferences")
    public NotificationPreferences preferences(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId) {
        UUID userId = CurrentUser.id(jwt);
        access.require(organizationId, userId, Role.VIEWER);
        Boolean emailAlerts = jdbc.queryForObject(
                "SELECT email_alerts FROM memberships WHERE organization_id = ? AND user_id = ?",
                Boolean.class, organizationId, userId);
        return new NotificationPreferences(emailAlerts);
    }

    @PutMapping("/api/organizations/{organizationId}/notification-preferences")
    public NotificationPreferences updatePreferences(@AuthenticationPrincipal Jwt jwt,
                                                     @PathVariable UUID organizationId,
                                                     @Valid @RequestBody NotificationPreferences request) {
        UUID userId = CurrentUser.id(jwt);
        access.require(organizationId, userId, Role.VIEWER);
        jdbc.update("UPDATE memberships SET email_alerts = ?, updated_at = now() WHERE organization_id = ? AND user_id = ?",
                request.emailAlerts(), organizationId, userId);
        return request;
    }
}
