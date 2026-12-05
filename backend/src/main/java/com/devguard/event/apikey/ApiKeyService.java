package com.devguard.event.apikey;

import com.devguard.audit.AuditService;
import com.devguard.audit.AuditService.AuditEntry;
import com.devguard.organization.OrganizationAccess;
import com.devguard.organization.Role;
import com.devguard.project.ProjectRepository;
import com.devguard.shared.security.SecureTokens;
import com.devguard.shared.web.ApiExceptions.NotFoundException;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Gestão de chaves (só ADMIN ou acima, spec 3.4 "gerenciamento de integrações")
 * e autenticação das chaves na ingestão.
 */
@Service
public class ApiKeyService {

    private final ApiKeyRepository apiKeyRepository;
    private final ProjectRepository projectRepository;
    private final OrganizationAccess access;
    private final AuditService auditService;

    public ApiKeyService(ApiKeyRepository apiKeyRepository, ProjectRepository projectRepository,
                         OrganizationAccess access, AuditService auditService) {
        this.apiKeyRepository = apiKeyRepository;
        this.projectRepository = projectRepository;
        this.access = access;
        this.auditService = auditService;
    }

    public record CreateApiKeyRequest(@NotBlank @Size(max = 80) String name) {
    }

    public record ApiKeyView(UUID id, String name, String prefix, Instant createdAt,
                             Instant lastUsedAt, Instant revokedAt) {
        static ApiKeyView from(ApiKey key) {
            return new ApiKeyView(key.getId(), key.getName(), key.getPrefix(), key.getCreatedAt(),
                    key.getLastUsedAt(), key.getRevokedAt());
        }
    }

    /** A chave completa aparece só aqui, uma vez (spec 14.2: nunca exibida integralmente após o cadastro). */
    public record CreatedApiKey(ApiKeyView apiKey, String key) {
    }

    @Transactional
    public CreatedApiKey create(UUID organizationId, UUID actorId, UUID projectId, String name, String ipAddress) {
        access.require(organizationId, actorId, Role.ADMIN);
        requireProject(organizationId, projectId);

        String rawKey = ApiKeyFormat.generate();
        ApiKey key = apiKeyRepository.save(new ApiKey(organizationId, projectId, name,
                ApiKeyFormat.displayPrefix(rawKey), SecureTokens.hash(rawKey), actorId, Instant.now()));

        auditService.record(new AuditEntry(organizationId, actorId, "api_key.created", "api_key", key.getId(),
                Map.of("projectId", projectId.toString(), "name", key.getName(), "prefix", key.getPrefix()),
                ipAddress));
        return new CreatedApiKey(ApiKeyView.from(key), rawKey);
    }

    @Transactional(readOnly = true)
    public List<ApiKeyView> list(UUID organizationId, UUID actorId, UUID projectId) {
        access.require(organizationId, actorId, Role.ADMIN);
        requireProject(organizationId, projectId);
        return apiKeyRepository.findAllByOrganizationIdAndProjectIdOrderByCreatedAtDesc(organizationId, projectId)
                .stream().map(ApiKeyView::from).toList();
    }

    @Transactional
    public void revoke(UUID organizationId, UUID actorId, UUID projectId, UUID keyId, String ipAddress) {
        access.require(organizationId, actorId, Role.ADMIN);
        ApiKey key = apiKeyRepository.findByIdAndOrganizationIdAndProjectId(keyId, organizationId, projectId)
                .orElseThrow(() -> new NotFoundException("Chave de API não encontrada."));
        key.revoke(Instant.now());
        auditService.record(new AuditEntry(organizationId, actorId, "api_key.revoked", "api_key", keyId,
                Map.of("projectId", projectId.toString(), "prefix", key.getPrefix()), ipAddress));
    }

    /** Devolve a chave se ela existir e estiver ativa. Usada a cada evento recebido. */
    @Transactional(readOnly = true)
    public Optional<ApiKey> authenticate(String rawKey) {
        if (!ApiKeyFormat.looksValid(rawKey)) {
            return Optional.empty();
        }
        return apiKeyRepository.findByKeyHash(SecureTokens.hash(rawKey)).filter(ApiKey::isActive);
    }

    private void requireProject(UUID organizationId, UUID projectId) {
        projectRepository.findByIdAndOrganizationId(projectId, organizationId)
                .orElseThrow(() -> new NotFoundException("Projeto não encontrado."));
    }
}
