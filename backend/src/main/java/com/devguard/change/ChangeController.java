package com.devguard.change;

import com.devguard.change.ChangeDtos.IntegrationView;
import com.devguard.change.ChangeDtos.Page;
import com.devguard.change.ChangeDtos.PullRequestDetail;
import com.devguard.change.ChangeDtos.PullRequestView;
import com.devguard.change.ChangeDtos.SaveIntegrationRequest;
import com.devguard.change.ChangeDtos.SavedIntegration;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/organizations/{organizationId}/projects/{projectId}")
public class ChangeController {

    private final GitHubIntegrationService integrations;
    private final PullRequestService pullRequests;

    public ChangeController(GitHubIntegrationService integrations, PullRequestService pullRequests) {
        this.integrations = integrations;
        this.pullRequests = pullRequests;
    }

    @GetMapping("/github")
    public IntegrationView integration(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                       @PathVariable UUID projectId) {
        return integrations.get(organizationId, CurrentUser.id(jwt), projectId);
    }

    @PutMapping("/github")
    public SavedIntegration saveIntegration(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                            @PathVariable UUID projectId,
                                            @Valid @RequestBody SaveIntegrationRequest request, HttpServletRequest http) {
        return integrations.save(organizationId, CurrentUser.id(jwt), projectId, request, http.getRemoteAddr());
    }

    @PostMapping("/github/rotate-secret")
    public SavedIntegration rotateSecret(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                         @PathVariable UUID projectId, HttpServletRequest http) {
        return integrations.rotateSecret(organizationId, CurrentUser.id(jwt), projectId, http.getRemoteAddr());
    }

    @DeleteMapping("/github")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteIntegration(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                  @PathVariable UUID projectId, HttpServletRequest http) {
        integrations.delete(organizationId, CurrentUser.id(jwt), projectId, http.getRemoteAddr());
    }

    @GetMapping("/pull-requests")
    public Page<PullRequestView> pullRequests(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                              @PathVariable UUID projectId,
                                              @RequestParam(required = false) String state,
                                              @RequestParam(required = false) String risk,
                                              @RequestParam(required = false) String cursor,
                                              @RequestParam(required = false) Integer limit) {
        return pullRequests.list(organizationId, CurrentUser.id(jwt), projectId, state, risk, cursor, limit);
    }

    @GetMapping("/pull-requests/{pullRequestId}")
    public PullRequestDetail pullRequest(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                         @PathVariable UUID projectId, @PathVariable UUID pullRequestId) {
        return pullRequests.get(organizationId, CurrentUser.id(jwt), projectId, pullRequestId);
    }
}
