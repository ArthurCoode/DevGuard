package com.devguard.plan;

import com.devguard.plan.PlanService.Usage;
import com.devguard.shared.security.CurrentUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
public class PlanController {

    private final PlanService plans;

    public PlanController(PlanService plans) {
        this.plans = plans;
    }

    @GetMapping("/api/organizations/{organizationId}/plan")
    public Usage usage(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId) {
        return plans.usage(organizationId, CurrentUser.id(jwt));
    }
}
