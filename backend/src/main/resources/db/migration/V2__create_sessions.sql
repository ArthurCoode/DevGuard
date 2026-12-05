-- =============================================================================
-- V2 — Sessões de login (spec 3.2: encerramento de sessão e sessões ativas)
--
-- Cada login cria uma sessão. O access token (JWT, curto) carrega o id da
-- sessão no claim "sid"; o refresh token (longo) é guardado aqui só como HASH.
-- Revogar a sessão (logout) invalida os dois.
--
-- Nunca editamos uma migration já aplicada: a V1 continua como está e esta V2
-- é aplicada por cima. O Flyway guarda um checksum de cada arquivo e recusa
-- subir a aplicação se uma migration antiga tiver sido alterada.
-- =============================================================================

CREATE TABLE sessions (
    id                           UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id                      UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,

    -- SHA-256 em hexadecimal (64 caracteres) do refresh token atual.
    refresh_token_hash           VARCHAR(64)  NOT NULL UNIQUE,
    -- Hash do token ANTERIOR à última rotação. Se ele for usado de novo,
    -- alguém está reutilizando um token antigo -> possível roubo.
    previous_refresh_token_hash  VARCHAR(64)  UNIQUE,

    user_agent                   VARCHAR(255),
    ip_address                   VARCHAR(45),

    created_at                   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    last_used_at                 TIMESTAMPTZ  NOT NULL DEFAULT now(),
    expires_at                   TIMESTAMPTZ  NOT NULL,
    revoked_at                   TIMESTAMPTZ,
    revoked_reason               VARCHAR(40)
);

-- Consulta frequente: "sessões ativas deste usuário".
CREATE INDEX ix_sessions_user ON sessions (user_id);
