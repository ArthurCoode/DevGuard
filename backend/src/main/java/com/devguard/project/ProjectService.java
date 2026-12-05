package com.devguard.project;

import com.devguard.audit.AuditService;
import com.devguard.audit.AuditService.AuditEntry;
import com.devguard.organization.OrganizationAccess;
import com.devguard.organization.Role;
import com.devguard.organization.SlugGenerator;
import com.devguard.project.dto.ProjectDtos.CreateEnvironmentRequest;
import com.devguard.project.dto.ProjectDtos.CreateProjectRequest;
import com.devguard.project.dto.ProjectDtos.EnvironmentView;
import com.devguard.project.dto.ProjectDtos.ProjectView;
import com.devguard.project.dto.ProjectDtos.UpdateProjectRequest;
import com.devguard.shared.web.ApiExceptions.ConflictException;
import com.devguard.shared.web.ApiExceptions.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Regras de projetos e ambientes.
 *
 * Padrão de TODO método público:
 *   1. access.require(org, usuário, papel mínimo)  -> autorização
 *   2. buscar dados SEMPRE filtrando por organização -> isolamento
 *   3. executar a regra e auditar as alterações
 *
 * Permissões (spec 3.4):
 *   - ver projetos:              VIEWER ou acima (todo membro)
 *   - criar/editar/remover:      ADMIN ou acima
 */
@Service
public class ProjectService {

    static final List<String> DEFAULT_ENVIRONMENTS = List.of("Development", "Staging", "Production");

    private final ProjectRepository projectRepository;
    private final EnvironmentRepository environmentRepository;
    private final OrganizationAccess access;
    private final AuditService auditService;

    public ProjectService(ProjectRepository projectRepository, EnvironmentRepository environmentRepository,
                          OrganizationAccess access, AuditService auditService) {
        this.projectRepository = projectRepository;
        this.environmentRepository = environmentRepository;
        this.access = access;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public List<ProjectView> list(UUID organizationId, UUID userId) {
        access.require(organizationId, userId, Role.VIEWER);

        List<Project> projects = projectRepository.findAllByOrganizationIdOrderByNameAsc(organizationId);

        // Uma consulta para os projetos + UMA para todos os ambientes, agrupados
        // em memória. A alternativa ingênua (buscar os ambientes dentro do loop)
        // faria 1 + N consultas: com 50 projetos, 51 idas ao banco.
        Map<UUID, List<Environment>> environmentsByProject = environmentRepository
                .findAllByOrganizationIdOrderByCreatedAtAsc(organizationId).stream()
                .collect(Collectors.groupingBy(Environment::getProjectId));

        return projects.stream()
                .map(p -> ProjectView.from(p, environmentsByProject.getOrDefault(p.getId(), List.of())))
                .toList();
    }

    @Transactional(readOnly = true)
    public ProjectView get(UUID organizationId, UUID userId, UUID projectId) {
        access.require(organizationId, userId, Role.VIEWER);
        Project project = findProject(organizationId, projectId);
        return ProjectView.from(project, environmentsOf(project));
    }

    @Transactional
    public ProjectView create(UUID organizationId, UUID userId, CreateProjectRequest request, String ipAddress) {
        access.require(organizationId, userId, Role.ADMIN);

        String slug = SlugGenerator.unique(request.name(),
                candidate -> projectRepository.existsByOrganizationIdAndSlug(organizationId, candidate));
        Project project = projectRepository.save(
                new Project(organizationId, request.name(), slug, request.description()));

        List<String> environmentNames = request.environments() == null
                ? DEFAULT_ENVIRONMENTS
                : distinctIgnoringCase(request.environments());

        // Slugs de ambientes do MESMO projeto: controlamos a unicidade em memória,
        // já que todos estão sendo criados agora e nada foi gravado ainda.
        Set<String> usedSlugs = new HashSet<>();
        List<Environment> environments = new ArrayList<>();
        for (String name : environmentNames) {
            String environmentSlug = SlugGenerator.unique(name, usedSlugs::contains);
            usedSlugs.add(environmentSlug);
            environments.add(new Environment(project, name, environmentSlug));
        }
        environmentRepository.saveAll(environments);

        audit(organizationId, userId, "project.created", "project", project.getId(),
                Map.of("name", project.getName(), "slug", project.getSlug(),
                        "environments", environmentNames), ipAddress);

        return ProjectView.from(project, environments);
    }

    @Transactional
    public ProjectView update(UUID organizationId, UUID userId, UUID projectId,
                              UpdateProjectRequest request, String ipAddress) {
        access.require(organizationId, userId, Role.ADMIN);
        Project project = findProject(organizationId, projectId);

        // Guardamos o "antes e depois" de cada campo alterado: é isso que torna a
        // auditoria útil numa investigação ("quem renomeou isso, e de quê?").
        Map<String, Object> changes = new HashMap<>();
        if (request.name() != null && !request.name().isBlank() && !request.name().trim().equals(project.getName())) {
            changes.put("name", Map.of("from", project.getName(), "to", request.name().trim()));
            project.rename(request.name());
        }
        if (request.description() != null) {
            changes.put("description", "changed");
            project.changeDescription(request.description());
        }

        if (!changes.isEmpty()) {
            // flush() executa o UPDATE agora (e o @PreUpdate que atualiza updatedAt),
            // para a resposta já sair com a data de alteração correta.
            projectRepository.flush();
            audit(organizationId, userId, "project.updated", "project", projectId, changes, ipAddress);
        }
        return ProjectView.from(project, environmentsOf(project));
    }

    @Transactional
    public void delete(UUID organizationId, UUID userId, UUID projectId, String ipAddress) {
        access.require(organizationId, userId, Role.ADMIN);
        Project project = findProject(organizationId, projectId);

        // Os ambientes são removidos pelo próprio banco (ON DELETE CASCADE da V1).
        projectRepository.delete(project);
        audit(organizationId, userId, "project.deleted", "project", projectId,
                Map.of("name", project.getName(), "slug", project.getSlug()), ipAddress);
    }

    @Transactional
    public EnvironmentView addEnvironment(UUID organizationId, UUID userId, UUID projectId,
                                          CreateEnvironmentRequest request, String ipAddress) {
        access.require(organizationId, userId, Role.ADMIN);
        Project project = findProject(organizationId, projectId);

        String slug = SlugGenerator.slugify(request.name());
        if (environmentRepository.existsByProjectIdAndSlug(projectId, slug)) {
            // Aqui NÃO geramos sufixo aleatório como nos projetos: dois ambientes
            // "Production" e "production-3f9a" no mesmo projeto só confundiriam.
            throw new ConflictException("Já existe um ambiente com esse nome neste projeto.");
        }

        Environment environment = environmentRepository.save(new Environment(project, request.name(), slug));
        audit(organizationId, userId, "environment.created", "environment", environment.getId(),
                Map.of("projectId", projectId.toString(), "name", environment.getName()), ipAddress);
        return EnvironmentView.from(environment);
    }

    @Transactional
    public void removeEnvironment(UUID organizationId, UUID userId, UUID projectId,
                                  UUID environmentId, String ipAddress) {
        access.require(organizationId, userId, Role.ADMIN);
        Environment environment = environmentRepository
                .findByIdAndOrganizationIdAndProjectId(environmentId, organizationId, projectId)
                .orElseThrow(() -> new NotFoundException("Ambiente não encontrado."));

        environmentRepository.delete(environment);
        audit(organizationId, userId, "environment.deleted", "environment", environmentId,
                Map.of("projectId", projectId.toString(), "name", environment.getName()), ipAddress);
    }

    private Project findProject(UUID organizationId, UUID projectId) {
        return projectRepository.findByIdAndOrganizationId(projectId, organizationId)
                .orElseThrow(() -> new NotFoundException("Projeto não encontrado."));
    }

    private List<Environment> environmentsOf(Project project) {
        return environmentRepository.findAllByOrganizationIdAndProjectIdOrderByCreatedAtAsc(
                project.getOrganizationId(), project.getId());
    }

    /** Remove nomes repetidos ("Production" e "production"), mantendo a ordem. */
    static List<String> distinctIgnoringCase(List<String> names) {
        Map<String, String> byLowerCase = new LinkedHashMap<>();
        for (String name : names) {
            byLowerCase.putIfAbsent(name.trim().toLowerCase(Locale.ROOT), name.trim());
        }
        return List.copyOf(byLowerCase.values());
    }

    private void audit(UUID organizationId, UUID userId, String action, String targetType,
                       UUID targetId, Map<String, Object> metadata, String ipAddress) {
        auditService.record(new AuditEntry(organizationId, userId, action, targetType, targetId, metadata, ipAddress));
    }
}
