package com.devguard.project;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Projeto monitorado (spec 12). Pertence a exatamente uma organização.
 *
 * organizationId é a "coluna de tenant": toda consulta de projetos filtra
 * por ela. Veja ProjectRepository — não existe método que busque projeto
 * só pelo id.
 */
@Entity
@Table(name = "projects")
public class Project {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(nullable = false, length = 120)
    private String name;

    /**
     * O slug NÃO muda quando o nome muda: ele é um identificador estável,
     * usado em URLs, integrações e SDKs. Renomear o projeto não pode quebrar
     * a integração de ninguém.
     */
    @Column(nullable = false, length = 80, updatable = false)
    private String slug;

    @Column(columnDefinition = "text")
    private String description;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Project() {
    }

    public Project(UUID organizationId, String name, String slug, String description) {
        this.organizationId = organizationId;
        this.name = name.trim();
        this.slug = slug;
        this.description = normalizeDescription(description);
    }

    public void rename(String newName) {
        this.name = newName.trim();
    }

    public void changeDescription(String newDescription) {
        this.description = normalizeDescription(newDescription);
    }

    private static String normalizeDescription(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getOrganizationId() { return organizationId; }
    public String getName() { return name; }
    public String getSlug() { return slug; }
    public String getDescription() { return description; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
