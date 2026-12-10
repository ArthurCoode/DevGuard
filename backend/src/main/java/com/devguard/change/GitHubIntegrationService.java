package com.devguard.change;

import com.devguard.audit.AuditService;
import com.devguard.audit.AuditService.AuditEntry;
import com.devguard.change.ChangeDtos.IntegrationView;
import com.devguard.change.ChangeDtos.SaveIntegrationRequest;
import com.devguard.change.ChangeDtos.SavedIntegration;
import com.devguard.change.ChangeRepository.IntegrationRow;
import com.devguard.organization.OrganizationAccess;
import com.devguard.organization.Role;
import com.devguard.project.ProjectRepository;
import com.devguard.shared.security.SecretCipher;
import com.devguard.shared.security.SecureTokens;
import com.devguard.shared.web.ApiExceptions.NotFoundException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

/**
 * Configurar a integração = ADMIN (o segredo e o token dão acesso ao repositório); ver = DEVELOPER.
 * O segredo do webhook é gerado aqui e mostrado UMA vez: quem perder gira um novo.
 */
@Service
public class GitHubIntegrationService {

    private final ChangeRepository repository;
    private final ProjectRepository projects;
    private final OrganizationAccess access;
    private final SecretCipher cipher;
    private final AuditService audit;
    private final String apiPublicUrl;

    public GitHubIntegrationService(ChangeRepository repository, ProjectRepository projects, OrganizationAccess access,
                                    SecretCipher cipher, AuditService audit,
                                    @Value("${devguard.api-public-url:http://localhost:8090}") String apiPublicUrl) {
        this.repository = repository;
        this.projects = projects;
        this.access = access;
        this.cipher = cipher;
        this.audit = audit;
        this.apiPublicUrl = apiPublicUrl.replaceAll("/$", "");
    }

    /** "Associated data" do AES-GCM: um segredo copiado para a linha de outro projeto não decifra. */
    static String secretContext(UUID projectId) {
        return "github-webhook-secret:" + projectId;
    }

    static String tokenContext(UUID projectId) {
        return "github-access-token:" + projectId;
    }

    @Transactional(readOnly = true)
    public IntegrationView get(UUID organizationId, UUID userId, UUID projectId) {
        access.require(organizationId, userId, Role.DEVELOPER);
        requireProject(organizationId, projectId);
        return repository.findIntegration(projectId).map(this::view)
                .orElse(new IntegrationView(false, null, webhookUrl(projectId), false, null, null, null));
    }

    @Transactional
    public SavedIntegration save(UUID organizationId, UUID userId, UUID projectId, SaveIntegrationRequest request,
                                 String ipAddress) {
        access.require(organizationId, userId, Role.ADMIN);
        requireProject(organizationId, projectId);
        String repositoryName = request.repository().trim();

        IntegrationRow existing = repository.findIntegration(projectId).orElse(null);
        if (existing == null) {
            String secret = SecureTokens.generate();
            String token = blankToNull(request.accessToken());
            repository.insertIntegration(organizationId, projectId, repositoryName,
                    cipher.encrypt(secret, secretContext(projectId)),
                    token == null ? null : cipher.encrypt(token, tokenContext(projectId)), userId);
            record(organizationId, userId, "github_integration.created", projectId,
                    Map.of("repository", repositoryName, "accessToken", token != null), ipAddress);
            return new SavedIntegration(view(repository.findIntegration(projectId).orElseThrow()), secret);
        }

        String tokenCipher = existing.tokenCipher();
        boolean tokenChanged = false;
        if (request.accessToken() != null) {
            String token = blankToNull(request.accessToken());
            tokenCipher = token == null ? null : cipher.encrypt(token, tokenContext(projectId));
            tokenChanged = true;
        }
        repository.updateIntegration(projectId, repositoryName, tokenCipher);
        record(organizationId, userId, "github_integration.updated", projectId,
                Map.of("repository", repositoryName, "accessTokenChanged", tokenChanged), ipAddress);
        return new SavedIntegration(view(repository.findIntegration(projectId).orElseThrow()), null);
    }

    @Transactional
    public SavedIntegration rotateSecret(UUID organizationId, UUID userId, UUID projectId, String ipAddress) {
        access.require(organizationId, userId, Role.ADMIN);
        requireProject(organizationId, projectId);
        repository.findIntegration(projectId)
                .orElseThrow(() -> new NotFoundException("Este projeto não tem integração com o GitHub."));
        String secret = SecureTokens.generate();
        repository.updateSecret(projectId, cipher.encrypt(secret, secretContext(projectId)));
        record(organizationId, userId, "github_integration.secret_rotated", projectId, Map.of(), ipAddress);
        return new SavedIntegration(view(repository.findIntegration(projectId).orElseThrow()), secret);
    }

    @Transactional
    public void delete(UUID organizationId, UUID userId, UUID projectId, String ipAddress) {
        access.require(organizationId, userId, Role.ADMIN);
        requireProject(organizationId, projectId);
        IntegrationRow existing = repository.findIntegration(projectId)
                .orElseThrow(() -> new NotFoundException("Este projeto não tem integração com o GitHub."));
        repository.deleteIntegration(projectId);
        // Os PRs já analisados ficam: são histórico, e continuam ligados aos incidentes.
        record(organizationId, userId, "github_integration.deleted", projectId,
                Map.of("repository", existing.repository()), ipAddress);
    }

    private IntegrationView view(IntegrationRow row) {
        return new IntegrationView(true, row.repository(), webhookUrl(row.projectId()), row.tokenCipher() != null,
                row.lastDeliveryAt(), row.lastDeliveryStatus(), row.createdAt());
    }

    private String webhookUrl(UUID projectId) {
        return apiPublicUrl + "/api/integrations/github/webhook/" + projectId;
    }

    private void requireProject(UUID organizationId, UUID projectId) {
        projects.findByIdAndOrganizationId(projectId, organizationId)
                .orElseThrow(() -> new NotFoundException("Projeto não encontrado."));
    }

    private void record(UUID organizationId, UUID userId, String action, UUID projectId, Map<String, Object> details,
                        String ipAddress) {
        audit.record(new AuditEntry(organizationId, userId, action, "project", projectId, details, ipAddress));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
