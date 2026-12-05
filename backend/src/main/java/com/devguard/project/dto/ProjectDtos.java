package com.devguard.project.dto;

import com.devguard.project.Environment;
import com.devguard.project.Project;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * DTOs do módulo de projetos agrupados num arquivo só, por serem pequenos.
 * Records aninhados ficam acessíveis como ProjectDtos.CreateProjectRequest etc.
 */
public final class ProjectDtos {

    private ProjectDtos() {
    }

    /**
     * environments é opcional: se vier nulo, criamos Development, Staging e
     * Production — o caso mais comum, sem obrigar o usuário a digitar.
     * Se vier uma lista vazia, o projeto nasce sem ambientes.
     */
    public record CreateProjectRequest(
            @NotBlank @Size(max = 120) String name,
            @Size(max = 2000) String description,
            @Size(max = 20) List<@NotBlank @Size(max = 60) String> environments
    ) {
    }

    /** PATCH: só os campos enviados (não nulos) são alterados. */
    public record UpdateProjectRequest(
            @Size(min = 1, max = 120) String name,
            @Size(max = 2000) String description
    ) {
    }

    public record CreateEnvironmentRequest(
            @NotBlank @Size(max = 60) String name
    ) {
    }

    public record EnvironmentView(UUID id, String name, String slug, Instant createdAt) {
        public static EnvironmentView from(Environment environment) {
            return new EnvironmentView(environment.getId(), environment.getName(),
                    environment.getSlug(), environment.getCreatedAt());
        }
    }

    public record ProjectView(UUID id, String name, String slug, String description,
                              List<EnvironmentView> environments, Instant createdAt, Instant updatedAt) {
        public static ProjectView from(Project project, List<Environment> environments) {
            return new ProjectView(project.getId(), project.getName(), project.getSlug(),
                    project.getDescription(),
                    environments.stream().map(EnvironmentView::from).toList(),
                    project.getCreatedAt(), project.getUpdatedAt());
        }
    }
}
