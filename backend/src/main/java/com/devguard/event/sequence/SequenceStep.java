package com.devguard.event.sequence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.util.UUID;

/** Etapa de uma sequência. Só é criada pela própria Sequence (construtor de pacote). */
@Entity
@Table(name = "sequence_steps")
public class SequenceStep {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sequence_id", nullable = false)
    private Sequence sequence;

    @Column(nullable = false)
    private int position;

    @Column(name = "event_name", nullable = false, length = 200)
    private String eventName;

    @Column(name = "max_delay_seconds", nullable = false)
    private int maxDelaySeconds;

    protected SequenceStep() {
    }

    SequenceStep(Sequence sequence, int position, String eventName, long maxDelaySeconds) {
        this.sequence = sequence;
        this.position = position;
        this.eventName = eventName;
        this.maxDelaySeconds = Math.toIntExact(maxDelaySeconds);
    }

    public UUID getId() { return id; }
    public int getPosition() { return position; }
    public String getEventName() { return eventName; }
    public int getMaxDelaySeconds() { return maxDelaySeconds; }
}
