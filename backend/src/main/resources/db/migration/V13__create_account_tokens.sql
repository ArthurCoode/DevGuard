-- Tokens de uso único para a conta do usuário: "esqueci minha senha" e
-- "confirmar e-mail". Uma tabela só para os dois: a mecânica é idêntica
-- (gerar, mandar por e-mail, usar uma vez, vencer); muda só o propósito.
--
-- Guardamos o HASH do token, nunca o token: quem lesse o banco (um backup
-- vazado, um dump de suporte) não conseguiria trocar a senha de ninguém.
-- Mesma decisão das sessões, chaves de API e convites.
CREATE TABLE account_tokens (
    id          UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     UUID         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    purpose     VARCHAR(30)  NOT NULL
                CONSTRAINT ck_account_tokens_purpose CHECK (purpose IN ('PASSWORD_RESET', 'EMAIL_VERIFICATION')),
    -- SHA-256 em hexadecimal (64 caracteres).
    token_hash  VARCHAR(64)  NOT NULL UNIQUE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    expires_at  TIMESTAMPTZ  NOT NULL,
    -- Preenchido quando o token é usado OU invalidado (um pedido novo
    -- invalida os anteriores). Nulo = ainda pode ser usado, se não venceu.
    used_at     TIMESTAMPTZ
);

-- Consultas típicas: "quantos pedidos este usuário fez na última hora?" e
-- "invalidar os tokens abertos deste usuário para este propósito".
CREATE INDEX ix_account_tokens_user_purpose ON account_tokens (user_id, purpose, created_at DESC);
