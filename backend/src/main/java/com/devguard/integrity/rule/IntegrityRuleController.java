package com.devguard.integrity.rule;

import com.devguard.integrity.rule.IntegrityRuleDtos.RuleRequest;
import com.devguard.integrity.rule.IntegrityRuleDtos.RuleView;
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

/** PUT (regra inteira), como nas sequências: comparações são uma lista que se edita em bloco. */
@RestController
@RequestMapping("/api/organizations/{organizationId}/projects/{projectId}/integrity-rules")
public class IntegrityRuleController {

    private final IntegrityRuleService service;

    public IntegrityRuleController(IntegrityRuleService service) {
        this.service = service;
    }

    @GetMapping
    public List<RuleView> list(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                               @PathVariable UUID projectId) {
        return service.list(organizationId, CurrentUser.id(jwt), projectId);
    }

    @GetMapping("/{ruleId}")
    public RuleView get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                        @PathVariable UUID projectId, @PathVariable UUID ruleId) {
        return service.get(organizationId, CurrentUser.id(jwt), projectId, ruleId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RuleView create(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                           @PathVariable UUID projectId, @Valid @RequestBody RuleRequest request,
                           HttpServletRequest http) {
        return service.create(organizationId, CurrentUser.id(jwt), projectId, request, http.getRemoteAddr());
    }

    @PutMapping("/{ruleId}")
    public RuleView update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                           @PathVariable UUID projectId, @PathVariable UUID ruleId,
                           @Valid @RequestBody RuleRequest request, HttpServletRequest http) {
        return service.update(organizationId, CurrentUser.id(jwt), projectId, ruleId, request, http.getRemoteAddr());
    }

    @DeleteMapping("/{ruleId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                       @PathVariable UUID projectId, @PathVariable UUID ruleId, HttpServletRequest http) {
        service.delete(organizationId, CurrentUser.id(jwt), projectId, ruleId, http.getRemoteAddr());
    }
}
