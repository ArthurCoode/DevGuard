package com.devguard.project;

import com.devguard.project.dto.ProjectDtos.CreateEnvironmentRequest;
import com.devguard.project.dto.ProjectDtos.CreateProjectRequest;
import com.devguard.project.dto.ProjectDtos.EnvironmentView;
import com.devguard.project.dto.ProjectDtos.ProjectView;
import com.devguard.project.dto.ProjectDtos.UpdateProjectRequest;
import com.devguard.shared.security.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Rotas aninhadas na organização: /api/organizations/{organizationId}/projects/...
 *
 * A organização vem na URL (e não no token) porque o usuário pode participar
 * de várias. O controller NÃO decide se o usuário pode acessar: só repassa o
 * organizationId e o userId para o serviço, que faz a checagem.
 */
@RestController
@RequestMapping("/api/organizations/{organizationId}/projects")
public class ProjectController {

    private final ProjectService projectService;

    public ProjectController(ProjectService projectService) {
        this.projectService = projectService;
    }

    @GetMapping
    public List<ProjectView> list(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId) {
        return projectService.list(organizationId, CurrentUser.id(jwt));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ProjectView create(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                              @Valid @RequestBody CreateProjectRequest request, HttpServletRequest http) {
        return projectService.create(organizationId, CurrentUser.id(jwt), request, http.getRemoteAddr());
    }

    @GetMapping("/{projectId}")
    public ProjectView get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                           @PathVariable UUID projectId) {
        return projectService.get(organizationId, CurrentUser.id(jwt), projectId);
    }

    @PatchMapping("/{projectId}")
    public ProjectView update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                              @PathVariable UUID projectId, @Valid @RequestBody UpdateProjectRequest request,
                              HttpServletRequest http) {
        return projectService.update(organizationId, CurrentUser.id(jwt), projectId, request, http.getRemoteAddr());
    }

    @DeleteMapping("/{projectId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                       @PathVariable UUID projectId, HttpServletRequest http) {
        projectService.delete(organizationId, CurrentUser.id(jwt), projectId, http.getRemoteAddr());
    }

    @PostMapping("/{projectId}/environments")
    @ResponseStatus(HttpStatus.CREATED)
    public EnvironmentView addEnvironment(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                          @PathVariable UUID projectId,
                                          @Valid @RequestBody CreateEnvironmentRequest request,
                                          HttpServletRequest http) {
        return projectService.addEnvironment(organizationId, CurrentUser.id(jwt), projectId, request,
                http.getRemoteAddr());
    }

    @DeleteMapping("/{projectId}/environments/{environmentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeEnvironment(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID organizationId,
                                  @PathVariable UUID projectId, @PathVariable UUID environmentId,
                                  HttpServletRequest http) {
        projectService.removeEnvironment(organizationId, CurrentUser.id(jwt), projectId, environmentId,
                http.getRemoteAddr());
    }
}
