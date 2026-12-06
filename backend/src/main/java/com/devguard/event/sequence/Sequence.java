package com.devguard.event.sequence;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Sequência esperada de um projeto. É um "agregado": a sequência e suas etapas
 * são criadas, alteradas e apagadas JUNTAS, sempre através da Sequence.
 * Ninguém edita uma SequenceStep sozinha.
 */
@Entity
@Table(name = "sequences")
public class Sequence {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    @Column(name = "project_id", nullable = false, updatable = false)
    private UUID projectId;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(name = "trigger_event", nullable = false, length = 200)
    private String triggerEvent;

    @Column(nullable = false)
    private boolean enabled;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Primeiro @OneToMany do projeto. O que cada opção faz:
     *  - mappedBy = "sequence": quem guarda a FK é a SequenceStep (coluna sequence_id);
     *  - cascade = ALL: salvar/apagar a sequência salva/apaga as etapas junto;
     *  - orphanRemoval = true: tirar uma etapa da lista APAGA a linha no banco;
     *  - @OrderBy: a lista sempre vem ordenada pela posição.
     */
    @OneToMany(mappedBy = "sequence", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position ASC")
    private List<SequenceStep> steps = new ArrayList<>();

    protected Sequence() {
    }

    public Sequence(UUID organizationId, UUID projectId, String name, boolean enabled, List<StepSpec> steps) {
        this.organizationId = organizationId;
        this.projectId = projectId;
        this.name = name.trim();
        this.enabled = enabled;
        replaceSteps(steps);
    }

    /** Uma etapa como vem da requisição, antes de virar entidade. */
    public record StepSpec(String eventName, long maxDelaySeconds) {
    }

    public void rename(String newName) {
        this.name = newName.trim();
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    /**
     * Troca todas as etapas. A 1ª etapa é o gatilho e tem prazo 0 por definição.
     *
     * clear() + add(): com orphanRemoval, as antigas viram DELETE e as novas
     * INSERT. As constraints únicas DEFERRABLE da V6 evitam a colisão entre a
     * "posição 1" antiga e a nova durante o flush.
     */
    public void replaceSteps(List<StepSpec> specs) {
        steps.clear();
        for (int i = 0; i < specs.size(); i++) {
            StepSpec spec = specs.get(i);
            long delay = i == 0 ? 0 : spec.maxDelaySeconds();
            steps.add(new SequenceStep(this, i + 1, spec.eventName().trim(), delay));
        }
        this.triggerEvent = steps.getFirst().getEventName();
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
    public String getTriggerEvent() { return triggerEvent; }
    public boolean isEnabled() { return enabled; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    /** Lista somente-leitura: mudanças passam por replaceSteps(), que mantém as regras. */
    public List<SequenceStep> getSteps() {
        return Collections.unmodifiableList(steps);
    }
}
