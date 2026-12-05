package com.devguard.event.apikey;

import com.devguard.event.apikey.ApiKeyService.ApiKeyView;
import com.devguard.event.apikey.ApiKeyService.CreateApiKeyRequest;
import com.devguard.event.apikey.ApiKeyService.CreatedApiKey;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/organizations/{organizationId}/projects/{projectId}/api-keys")
public class ApiKeyController {

    private final ApiKeyService apiKeyService;

    public ApiKeyController(ApiKeyService apiKeyService) {
        this.apiKeyService = apiKeyService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CreatedApiKey create(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                @PathVariable UUID projectId, @Valid @RequestBody CreateApiKeyRequest request,
                                HttpServletRequest http) {
        return apiKeyService.create(organizationId, CurrentUser.id(jwt), projectId, request.name(),
                http.getRemoteAddr());
    }

    @GetMapping
    public List<ApiKeyView> list(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                 @PathVariable UUID projectId) {
        return apiKeyService.list(organizationId, CurrentUser.id(jwt), projectId);
    }

    @DeleteMapping("/{keyId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                       @PathVariable UUID projectId, @PathVariable UUID keyId, HttpServletRequest http) {
        apiKeyService.revoke(organizationId, CurrentUser.id(jwt), projectId, keyId, http.getRemoteAddr());
    }
}
