-- Índices para o job de retenção (RetentionJob), que apaga dados antigos todo dia.
--
-- Sem eles, "apague o que é mais velho que 90 dias" leria a tabela inteira de
-- eventos (a maior do sistema) a cada execução. Os índices existentes começam por
-- project_id, então não servem para uma busca só por data.

-- Operações antigas: a operação sai junto com os eventos dela.
CREATE INDEX ix_operations_last_event ON operations (last_event_at);

-- Eventos sem correlation_id não pertencem a nenhuma operação: saem pela data de chegada.
-- Índice parcial: só essas linhas entram, então ele fica pequeno.
CREATE INDEX ix_events_received_uncorrelated ON events (received_at) WHERE correlation_id IS NULL;

CREATE INDEX ix_rejected_events_received ON rejected_events (received_at);

CREATE INDEX ix_sessions_expires ON sessions (expires_at);

CREATE INDEX ix_account_tokens_expires ON account_tokens (expires_at);
