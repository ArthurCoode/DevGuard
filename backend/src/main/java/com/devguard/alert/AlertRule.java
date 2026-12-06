package com.devguard.alert;

import com.devguard.alert.AlertPolicy.Type;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * Regra de alerta de um projeto. A configuração é JPA (CRUD de tela); a
 * avaliação periódica é feita pelo AlertEvaluationJob via SQL direto.
 * last_evaluated_at é escrito só pelo job, por isso não está mapeado aqui.
 */
@Entity
@Table(name = "alert_rules")
public class AlertRule {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "project_id", nullable = false, updatable = false)
    private UUID projectId;

    @Column(nullable = false, length = 120)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30, updatable = false)
    private Type type;

    @Column(nullable = false)
    private int threshold;

    @Column(name = "window_minutes", nullable = false)
    private int windowMinutes;

    @Column(nullable = false)
    private boolean enabled;

    @Column(name = "created_by_user_id", updatable = false)
    private UUID createdByUserId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AlertRule() {
    }

    public AlertRule(UUID organizationId, UUID projectId, String name, Type type, int threshold,
                     int windowMinutes, boolean enabled, UUID createdByUserId) {
        this.organizationId = organizationId;
        this.projectId = projectId;
        this.type = type;
        this.createdByUserId = createdByUserId;
        update(name, threshold, windowMinutes, enabled);
    }

    /** O tipo não muda depois de criado: mudar o tipo é, na prática, outra regra. */
    public void update(String name, int threshold, int windowMinutes, boolean enabled) {
        this.name = name.trim();
        // Para NO_EVENTS o limiar não se aplica (dispara com zero); guardamos 1.
        this.threshold = type == Type.NO_EVENTS ? 1 : threshold;
        this.windowMinutes = windowMinutes;
        this.enabled = enabled;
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
    public UUID getProjectId() { return projectId; }
    public String getName() { return name; }
    public Type getType() { return type; }
    public int getThreshold() { return threshold; }
    public int getWindowMinutes() { return windowMinutes; }
    public boolean isEnabled() { return enabled; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
