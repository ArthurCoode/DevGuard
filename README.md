# DevGuard

> Understand your code. Trace your systems. Protect your data.

Plataforma de inteligência de confiabilidade de software que relaciona **alterações no código**, **eventos entre sistemas** e **integridade de dados** para ajudar equipes de engenharia a diagnosticar problemas mais rápido.

## Stack

| Camada | Tecnologia |
|---|---|
| Backend | Java 25, Spring Boot 4, Spring Security, Spring Data JPA |
| Banco | PostgreSQL 17, migrations com Flyway |
| Frontend | Next.js 16, React 19, TypeScript, Tailwind CSS 4 |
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
# 1. Sobe o PostgreSQL e o Mailpit (caixa de e-mail de teste em http://localhost:8125)
docker compose up -d

# 2. Sobe a API (aplica as migrations automaticamente)
cd backend
./mvnw spring-boot:run        # Windows: .\mvnw.cmd spring-boot:run

# 3. Confere se está no ar (portas configuráveis: DEVGUARD_DB_PORT=5442, DEVGUARD_API_PORT=8090)
curl http://localhost:8090/actuator/health
# {"status":"UP"}

# 4. Em outro terminal, sobe o frontend (http://localhost:3090)
cd frontend
npm install
npm run dev
```

Detalhes da arquitetura do frontend (BFF, cookies httpOnly, renovação de sessão) em [`frontend/README.md`](frontend/README.md).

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

## Alertas

Regras por projeto em `/api/organizations/{org}/projects/{projeto}/alert-rules` (ADMIN cria e edita):

| Tipo | Dispara quando |
|---|---|
| `OPERATIONS_STALLED` | ≥ `threshold` operações ficaram paradas na janela |
| `FAILURE_SPIKE` | ≥ `threshold` eventos com falha na janela |
| `REJECTED_EVENTS` | ≥ `threshold` eventos rejeitados na janela |
| `NO_EVENTS` | nenhum evento chegou na janela |

```bash
curl -X POST http://localhost:8090/api/organizations/{org}/projects/{projeto}/alert-rules \
  -H "Authorization: Bearer ..." -H "Content-Type: application/json" \
  -d '{"name":"Vendas paradas","type":"OPERATIONS_STALLED","threshold":1,"windowMinutes":30}'
```

Um job avalia as regras a cada minuto. Existe no máximo **um alerta aberto por regra**:
enquanto o problema continua, o mesmo alerta é atualizado; quando some, é resolvido.
Os membros recebem e-mail só ao **abrir** e ao **resolver** (desativável em
`PUT /api/organizations/{org}/notification-preferences`). Alertas do projeto:
`GET .../alerts?status=open`.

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
| `DataSourceIntegrationTest` | Fontes de dados: PostgreSQL com senha cifrada e teste de conexão, CSV com prévia, permissões |
| `IntegrityRuleIntegrationTest` | Regras de integridade: validação de fontes, tabelas e colunas, agenda, fonte em uso protegida |
| `IntegrityRunIntegrationTest` | Motor de verificação: CSV x CSV e CSV x PostgreSQL real, deduplicação, divergência que some e reaparece, execução única por regra, job agendado, valores ocultos para VIEWER |
| `DivergenceIntegrationTest` | Gestão de divergências: status com justificativa, reabertura automática, responsável, gravidade, comentários, histórico, filtros, cursor e resumo |
| `DiagnosisEngineTest` | Diagnóstico por regras: cada padrão de sinais leva à causa provável certa, com confiança, evidências e ordem |
| `IncidentIntegrationTest` | Incidentes: sinais reais de alertas e de integridade, correlação por janela, gravidade mínima, elevação de gravidade, mitigado que reabre, sinais ativos calculados, filtros e cursor |
| `IncidentManagementIntegrationTest` | Gestão de incidentes: ciclo de vida com causa raiz obrigatória, reabertura, responsável, gravidade travada, comentários, resumo com MTTA/MTTR, evento de e-mail e permissões |
| `AlertIntegrationTest` | Regras de alerta: abertura, deduplicação, resolução, preferências de e-mail e isolamento |

## Roadmap

- [x] **Fase 0 — Fundação:** autenticação, organizações multi-tenant, papéis, projetos, ambientes, auditoria
- [x] **Fase 1 — Event Intelligence (API):** ingestão, correlação, timeline, eventos ausentes, duplicados e alertas
- [x] **Frontend do Event Intelligence:** login, projetos, chaves de API, operações, timeline, sequências, alertas e preferências
- [x] **Fase 2 — Data Integrity:** fontes de dados (PostgreSQL e CSV) · regras de comparação · motor de verificação agendado · gestão de divergências · telas no Next.js
- [x] **Fase 3 — Unified Intelligence (sem IA):** incidentes com correlação automática de sinais · diagnóstico por regras · gestão com causa raiz, MTTA e MTTR · telas no Next.js
- [ ] **Fase 4 — Architecture Intelligence:** análise de Pull Requests e risco de alterações
