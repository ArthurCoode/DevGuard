package com.devguard.user;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/**
 * Usuário global da plataforma. Não pertence a uma organização específica:
 * o vínculo (e o papel) fica em Membership.
 */
@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false, length = 254)
    private String email;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Column(name = "email_verified_at")
    private Instant emailVerifiedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Construtor exigido pela JPA (o Hibernate cria objetos vazios e preenche). */
    protected User() {
    }

    public User(String name, String email, String passwordHash) {
        this.name = name.trim();
        this.email = normalizeEmail(email);
        this.passwordHash = passwordHash;
    }

    /**
     * Guardamos o e-mail sempre em minúsculas. Assim a busca é uma comparação
     * simples e o índice único lower(email) da migration nunca é violado por
     * variações como "Arthur@X.com".
     */
    public static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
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

    /** Troca a senha. Recebe o HASH: a entidade nunca vê a senha em texto. */
    public void changePassword(String newPasswordHash) {
        this.passwordHash = newPasswordHash;
    }

    /** Confirma o e-mail. Idempotente: confirmar de novo mantém a data da primeira vez. */
    public void markEmailVerified(Instant when) {
        if (this.emailVerifiedAt == null) {
            this.emailVerifiedAt = when;
        }
    }

    public boolean isEmailVerified() { return emailVerifiedAt != null; }

    public UUID getId() { return id; }
    public String getName() { return name; }
    public String getEmail() { return email; }
    public String getPasswordHash() { return passwordHash; }
    public Instant getEmailVerifiedAt() { return emailVerifiedAt; }
    public Instant getCreatedAt() { return createdAt; }
}
