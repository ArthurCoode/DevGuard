package com.devguard.alert;

import com.devguard.alert.AlertDtos.CreateRuleRequest;
import com.devguard.alert.AlertDtos.RuleView;
import com.devguard.alert.AlertDtos.UpdateRuleRequest;
import com.devguard.shared.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/organizations/{organizationId}/projects/{projectId}/alert-rules")
public class AlertRuleController {

    private final AlertRuleService ruleService;

    public AlertRuleController(AlertRuleService ruleService) {
        this.ruleService = ruleService;
    }

    @GetMapping
    public List<RuleView> list(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                               @PathVariable UUID projectId) {
        return ruleService.list(organizationId, CurrentUser.id(jwt), projectId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RuleView create(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                           @PathVariable UUID projectId, @Valid @RequestBody CreateRuleRequest request,
                           HttpServletRequest http) {
        return ruleService.create(organizationId, CurrentUser.id(jwt), projectId, request, http.getRemoteAddr());
    }

    @PutMapping("/{ruleId}")
    public RuleView update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                           @PathVariable UUID projectId, @PathVariable UUID ruleId,
                           @Valid @RequestBody UpdateRuleRequest request, HttpServletRequest http) {
        return ruleService.update(organizationId, CurrentUser.id(jwt), projectId, ruleId, request,
                http.getRemoteAddr());
    }

    @DeleteMapping("/{ruleId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                       @PathVariable UUID projectId, @PathVariable UUID ruleId, HttpServletRequest http) {
        ruleService.delete(organizationId, CurrentUser.id(jwt), projectId, ruleId, http.getRemoteAddr());
    }
}
