package com.devguard.integrity.run;

import com.devguard.integrity.run.DivergenceSync.Status;
import com.devguard.integrity.run.IntegrityRunDtos.DivergenceView;
import com.devguard.integrity.run.IntegrityRunDtos.RunView;
import com.devguard.shared.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/organizations/{organizationId}/projects/{projectId}")
public class IntegrityRunController {

    private final IntegrityRunService service;

    public IntegrityRunController(IntegrityRunService service) {
        this.service = service;
    }

    /** POST porque executar CRIA algo (uma execução) e não é idempotente. */
    @PostMapping("/integrity-rules/{ruleId}/run")
    public RunView run(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                       @PathVariable UUID projectId, @PathVariable UUID ruleId, HttpServletRequest http) {
        return service.runNow(organizationId, CurrentUser.id(jwt), projectId, ruleId, http.getRemoteAddr());
    }

    @GetMapping("/integrity-rules/{ruleId}/runs")
    public List<RunView> runs(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                              @PathVariable UUID projectId, @PathVariable UUID ruleId,
                              @RequestParam(required = false) Integer limit) {
        return service.runs(organizationId, CurrentUser.id(jwt), projectId, ruleId, limit);
    }

    /** Ex.: GET .../divergences?status=NEW&stillPresent=true&ruleId=... */
    @GetMapping("/divergences")
    public List<DivergenceView> divergences(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                            @PathVariable UUID projectId,
                                            @RequestParam(required = false) UUID ruleId,
                                            @RequestParam(required = false) Status status,
                                            @RequestParam(required = false) Boolean stillPresent,
                                            @RequestParam(required = false) Integer limit) {
        return service.divergences(organizationId, CurrentUser.id(jwt), projectId, ruleId, status, stillPresent,
                limit);
    }
}
