# DevGuard

> Understand your code. Trace your systems. Protect your data.

Plataforma de inteligência de confiabilidade de software que relaciona **alterações no código**, **eventos entre sistemas** e **integridade de dados** para ajudar equipes de engenharia a diagnosticar problemas mais rápido.

## Stack

| Camada | Tecnologia |
|---|---|
| Backend | Java 25, Spring Boot 4, Spring Security, Spring Data JPA |
| Banco | PostgreSQL 17, migrations com Flyway |
| Frontend | Next.js *(em breve)* |
| Infra local | Docker Compose |

## Estrutura

```
DevGuard/
├── backend/      API REST (Spring Boot)
├── frontend/     Interface web (Next.js)
└── compose.yaml  Serviços de infraestrutura local
```

## Rodando localmente

Pré-requisitos: Java 25 e Docker Desktop.

```bash
# 1. Sobe o PostgreSQL
docker compose up -d

# 2. Sobe a API (aplica as migrations automaticamente)
cd backend
./mvnw spring-boot:run        # Windows: .\mvnw.cmd spring-boot:run

# 3. Confere se está no ar (portas configuráveis: DEVGUARD_DB_PORT=5442, DEVGUARD_API_PORT=8090)
curl http://localhost:8090/actuator/health
# {"status":"UP"}
```

## Enviando eventos

Crie uma chave em `POST /api/organizations/{org}/projects/{projeto}/api-keys` e envie:

```bash
curl -X POST http://localhost:8090/api/ingest/events \
  -H "X-API-Key: dg_..." -H "Content-Type: application/json" \
  -d '{"eventId":"evt-1","name":"order.created","source":"checkout",
       "environment":"production","correlationId":"order-48213",
       "occurredAt":"2026-12-05T13:02:26Z","payload":{"total":150.5}}'
```

Reenviar o mesmo `eventId` é seguro: o evento é contado como duplicata, nunca gravado duas vezes.

## Testes

```bash
cd backend
./mvnw test        # Windows: .\mvnw.cmd test
```

Requer o Docker aberto: os testes de integração sobem um PostgreSQL 17 descartável
com [Testcontainers](https://testcontainers.com) — não usam o banco do `compose.yaml`.

| Suíte | O que garante |
|---|---|
| `TenantIsolationIntegrationTest` | Nenhuma organização acessa dados de outra (inclusive via IDOR) |
| `RoleAuthorizationIntegrationTest` | Permissões por papel (VIEWER, DEVELOPER, ADMIN, OWNER) |
| `AuthFlowIntegrationTest` | Login, bloqueio por tentativas, refresh rotativo, detecção de roubo, logout |
| `MemberManagementIntegrationTest` | Convites, mudança de papel, remoção e proteção do último OWNER |
| `EventIngestionIntegrationTest` | Ingestão com chave de API, idempotência, rejeições, paginação e isolamento |
| `OperationIntegrationTest` | Operações por correlationId, eventos fora de ordem, timeline e falhas |
| `SequenceIntegrationTest` | Sequências esperadas: operações concluídas, atrasadas e paradas |

## Roadmap

- [x] **Fase 0 — Fundação:** autenticação, organizações multi-tenant, papéis, projetos, ambientes, auditoria
- [ ] **Fase 1 — Event Intelligence:** ingestão, correlação, timeline, detecção de eventos ausentes e duplicados
- [ ] **Fase 2 — Data Integrity:** conexões, regras de comparação, divergências
- [ ] **Fase 3 — Unified Intelligence:** incidentes e diagnóstico assistido por IA
- [ ] **Fase 4 — Architecture Intelligence:** análise de Pull Requests e risco de alterações
