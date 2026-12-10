<div align="center">

# DevGuard

**Confiabilidade de software para times de engenharia: liga mudanças no código, eventos entre sistemas e integridade de dados para achar a causa de um problema mais rápido.**

[![CI](https://github.com/ArthurCoode/DevGuard/actions/workflows/ci.yml/badge.svg)](https://github.com/ArthurCoode/DevGuard/actions/workflows/ci.yml)

Java 25 · Spring Boot 4 · PostgreSQL 17 · Flyway · Next.js 16 · React 19 · Playwright · Docker

<img src="docs/images/problema-diagnostico.png" alt="Tela de um problema no DevGuard: diagnóstico provável 'Falha no sistema de destino' com confiança alta, evidências e o que conferir primeiro" width="900">

</div>

---

## O que é

Quando algo quebra em produção, a pergunta é sempre a mesma: **o que mudou e onde parou?** O DevGuard junta três fontes que normalmente ficam separadas:

| Fonte | O que o DevGuard faz com ela |
|---|---|
| **Eventos** dos seus sistemas (API com chave) | Agrupa por operação (`correlationId`), monta a linha do tempo, detecta operações paradas, atrasadas e com falha |
| **Dados** (PostgreSQL e CSV) | Compara origem x destino em agenda (ex.: loja x ERP) e abre divergências com gravidade e responsável |
| **Código** (webhook do GitHub) | Calcula o risco de cada Pull Request por regras e liga mudanças recentes aos problemas |

Os sinais viram **problemas (incidentes)** com um **diagnóstico provável calculado por regras, sem IA**: cada hipótese mostra as evidências e o que conferir primeiro.

## Telas

| | |
|:--:|:--:|
| <img src="docs/images/operacoes.png" alt="Lista de operações com status do fluxo esperado, falhas e duração" width="440"> | <img src="docs/images/conferencia-dados.png" alt="Divergências entre loja e ERP com gravidade, status e responsável" width="440"> |
| **Operações:** cada pedido com tudo o que aconteceu com ele | **Conferência de dados:** o que não bate entre dois sistemas |
| <img src="docs/images/mudancas.png" alt="Pull Requests com risco calculado e status" width="440"> | <img src="docs/images/mudanca-risco.png" alt="Detalhe de um Pull Request com os fatores de risco: migration, área sensível, sem testes e dependências" width="440"> |
| **Mudanças:** PRs do GitHub com risco de 0 a 100 | **Por que esse risco:** cada ponto vem com o motivo e os arquivos |

> As telas são do perfil `demo` (dados fictícios da "Loja Exemplo").

## Arquitetura

```mermaid
flowchart LR
    subgraph Clientes
        U[Navegador]
        S[Sistemas do cliente<br/>checkout, ERP...]
        GH[GitHub]
    end

    subgraph DevGuard
        W["Painel + BFF<br/>(Next.js, porta 3090)"]
        A["API<br/>(Spring Boot, porta 8090)"]
        J["Jobs agendados<br/>alertas · conferências · retenção"]
        E["Motores por regras<br/>diagnóstico · risco de PR"]
        P[(PostgreSQL)]
    end

    DS[(Bancos e CSVs<br/>do cliente)]
    M[E-mail SMTP]
    O[Prometheus<br/>porta 8091]

    U -- "cookie httpOnly" --> W
    W -- "Bearer (servidor)" --> A
    S -- "X-API-Key" --> A
    GH -- "webhook HMAC-SHA256" --> A
    A --> P
    J --> P
    J -- "leitura" --> DS
    A --> E
    J --> E
    A --> M
    O -. "métricas" .-> A
```

- O **navegador nunca fala com a API Java**: o Next.js guarda a sessão em cookie `httpOnly` e chama a API do lado do servidor (BFF).
- **Multi-tenant por organização:** toda consulta filtra pelo tenant e os testes cobrem tentativa de acesso cruzado (IDOR).
- Jobs rodam **na própria API** (sem fila externa), usando `FOR UPDATE SKIP LOCKED` para que duas instâncias não peguem o mesmo trabalho.

## Decisões técnicas

| Decisão | Por quê | O que custou |
|---|---|---|
| **Monólito modular** em Spring Boot | Um produto com um dev: deploy único, transações simples e pacotes por domínio (`event`, `integrity`, `incident`, `change`) que podem virar serviços depois | Escala só na vertical até separar módulos |
| **Diagnóstico e risco por regras, sem IA** | Explicável (cada ponto tem motivo), determinístico, testável e de custo zero | Não entende o conteúdo do código; as regras precisam de manutenção |
| **Ingestão idempotente** por `eventId` | Sistemas reenviam; contar duplicata em vez de gravar duas vezes evita alarmes falsos | Uma restrição única e um caminho a mais na gravação |
| **Eventos de domínio `AFTER_COMMIT` + threads virtuais** | E-mail e busca de arquivos no GitHub só depois que o dado está salvo, sem segurar a requisição | Se a API cair entre o commit e o envio, aquele e-mail se perde (não há outbox) |
| **Paginação por cursor (keyset)** | Listas grandes sem `OFFSET` lento e sem itens pulados quando entram dados novos | Não dá para pular direto para a página N |
| **Segredos cifrados com AES-GCM** e contexto (AAD) | Senha de banco e token do GitHub ficam ilegíveis no banco e não podem ser trocados de registro | Perder a chave mestra torna os segredos irrecuperáveis |
| **Webhook com HMAC-SHA256** e comparação em tempo constante | Só o GitHub consegue enviar, e o tempo da comparação não vaza o segredo | O segredo aparece uma única vez; perdeu, gira |
| **Rate limit token bucket em memória** | Protege a ingestão sem depender de Redis | Vale por instância (próximo passo: Redis) |
| **BFF com cookies `httpOnly`** | Token nunca fica acessível ao JavaScript do navegador (XSS não rouba sessão) | Toda chamada passa pelo servidor Next.js |
| **Testcontainers com PostgreSQL 17 real** | Testa SQL, locks e migrations de verdade, não um banco em memória diferente | Os testes precisam do Docker |

## Stack

| Camada | Tecnologia |
|---|---|
| Backend | Java 25, Spring Boot 4, Spring Security, Spring Data JPA |
| Banco | PostgreSQL 17, migrations com Flyway |
| Frontend | Next.js 16, React 19, TypeScript, Tailwind CSS 4 |
| Infra | Docker Compose (local e produção), GitHub Actions (CI) |
| Observabilidade | Micrometer + Prometheus, logs estruturados (JSON/ECS), OpenAPI (springdoc) |

## Estrutura

```
DevGuard/
├── .github/workflows/ci.yml  CI: testes do backend, lint, tipos, build e e2e do frontend
├── backend/                  API REST (Spring Boot) + Dockerfile
├── frontend/                 Interface web (Next.js) + Dockerfile + e2e/
├── docs/deploy.md            Guia de deploy (servidor, HTTPS, backup, monitoramento)
├── compose.yaml              Infra local (PostgreSQL e Mailpit)
└── compose.prod.yaml         Produção: banco, API e painel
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

### Dados de demonstração

Para ver o produto cheio sem montar nada: suba a API com o perfil `demo`.

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=demo
# Windows: .\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=demo"
```

Na primeira vez, ele cria a conta `demo@devguard.dev` (senha `demo12345`, troque com `DEVGUARD_DEMO_PASSWORD`) com a organização "Loja Exemplo": um projeto com 30 pedidos (3 parados, 4 falhas no ERP), um fluxo esperado, duas regras de alerta, um problema aberto com diagnóstico e uma conferência loja x ERP com 4 divergências. Nas próximas vezes não faz nada (é idempotente). Usa os serviços reais, então os dados passam pelas mesmas validações que os de um cliente.

### Documentação da API

Com a API rodando: **http://localhost:8090/swagger-ui.html** (OpenAPI em `/v3/api-docs`). Para testar rotas logadas, faça login em `POST /api/auth/login`, copie o `accessToken` e use o botão **Authorize**. Em produção a documentação fica desligada (`DEVGUARD_API_DOCS_ENABLED=true` liga).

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

Cada chave aceita até **1200 eventos por minuto** (`DEVGUARD_INGEST_RATE_LIMIT`). Acima disso, a resposta é `429` com o cabeçalho `Retry-After` dizendo em quantos segundos tentar de novo, e nada é gravado.

**Retenção:** um job diário (03:17) apaga operações cujo último evento tem mais de 90 dias (junto com os eventos), eventos rejeitados com mais de 30 dias e sessões e tokens vencidos. Prazos em `devguard.retention.*`.

## Análise de mudanças (GitHub)

Em **Configurações do projeto → GitHub**, um ADMIN informa o repositório (`dono/repositorio`) e, opcionalmente, um token **somente leitura**. A DevGuard gera o segredo do webhook e mostra **uma única vez**, com o passo a passo para colar no GitHub (evento: *Pull requests*).

- Cada PR aberto, atualizado ou integrado chega por webhook, assinado com HMAC-SHA256 (`X-Hub-Signature-256`). Entrega repetida (mesmo `X-GitHub-Delivery`) é ignorada.
- O **risco (0–100)** é calculado por regras, sem IA e sem ler o código: tamanho, quantidade de arquivos, migrations de banco, áreas sensíveis (auth, pagamento), infraestrutura, dependências e ausência de testes. Cada ponto vem com o motivo.
- Sem token, o risco usa só os totais do PR. Com token, a DevGuard busca a lista de arquivos (depois de responder ao GitHub, para não estourar o tempo dele).
- Se um PR foi integrado até 6 h antes do primeiro sinal de um problema, o diagnóstico ganha a hipótese **"Mudança publicada pouco antes do problema"**, e a página do problema lista as mudanças das 24 h anteriores.

Endpoint público do webhook: `POST /api/integrations/github/webhook/{projectId}` (a URL pública vem de `DEVGUARD_API_PUBLIC_URL`).

## Planos

Cada organização tem um plano (coluna `organizations.plan`):

| Plano | Projetos | Pessoas (com convites pendentes) |
|---|---|---|
| Gratuito (`FREE`) | 3 | 5 |
| Pro (`PRO`) | 20 | 25 |
| Business (`BUSINESS`) | sem limite | sem limite |

Passar do limite devolve `402` com o campo `limit` e a mensagem sugerindo o próximo plano. Uso atual: `GET /api/organizations/{org}/plan`. **Ainda não há gateway de pagamento:** para trocar o plano de um cliente, por enquanto, é no banco:

```sql
UPDATE organizations SET plan = 'PRO', plan_changed_at = now() WHERE slug = 'empresa-do-cliente';
```

## Privacidade (LGPD)

- **Exportar dados:** Minha conta → "Baixar meus dados" (`GET /api/me/export`, JSON).
- **Excluir conta:** Minha conta → "Excluir conta", com senha e a palavra `EXCLUIR` (`DELETE /api/me`). Organizações só da pessoa somem junto; nas outras, o histórico fica sem nome e sem IP. Quem é o único dono de um time com outras pessoas precisa passar a posse antes.
- **Termos de Uso** (`/termos`) e **Política de Privacidade** (`/privacidade`) são **modelos**: precisam de revisão jurídica e dos dados da empresa antes do uso comercial.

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

Frontend (navegador de verdade contra uma API simulada; detalhes em [`frontend/e2e/README.md`](frontend/e2e/README.md)):

```bash
cd frontend
npm run lint && npm run typecheck && npm run build
npm run test:e2e
```

O CI (`.github/workflows/ci.yml`) roda tudo isso a cada push e pull request.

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
| `ChangeRiskEngineTest` | Risco de PR por regras: cada fator, palavras sensíveis em camelCase, só documentação, teto de 100 e faixas |
| `GitHubSignatureTest` | Assinatura HMAC do webhook, inclusive o exemplo oficial do GitHub |
| `ChangeAnalysisIntegrationTest` | Integração com o GitHub: segredo exibido uma vez, token nunca devolvido, assinatura, reentrega, outro repositório, busca de arquivos e ligação PR → problema |
| `IngestRateLimiterTest` / `IngestRateLimitIntegrationTest` | Limite por chave: pico, `429` com `Retry-After`, balde por chave, nada gravado no excesso |
| `RetentionJobIntegrationTest` | Retenção: operação sai inteira com os eventos, rejeitados e sessões vencidas, o recente fica |
| `PlanLimitIntegrationTest` | Limites de plano: projetos, pessoas com convites pendentes, reconvite e plano sem limite |
| `AccountDataIntegrationTest` | LGPD: exportação, exclusão com senha e confirmação, último dono bloqueado, histórico anonimizado |
| `DemoDataSeederIntegrationTest` | Perfil demo: cenário completo e idempotente |
| `OpenApiIntegrationTest` / `MetricsIntegrationTest` / `ProductionSafetyCheckTest` | Documentação pública, métricas e probes, e a API recusando subir em produção com segredos de desenvolvimento |

## Roadmap

- [x] **Fase 0 — Fundação:** autenticação, organizações multi-tenant, papéis, projetos, ambientes, auditoria
- [x] **Fase 1 — Event Intelligence (API):** ingestão, correlação, timeline, eventos ausentes, duplicados e alertas
- [x] **Frontend do Event Intelligence:** login, projetos, chaves de API, operações, timeline, sequências, alertas e preferências
- [x] **Fase 2 — Data Integrity:** fontes de dados (PostgreSQL e CSV) · regras de comparação · motor de verificação agendado · gestão de divergências · telas no Next.js
- [x] **Fase 3 — Unified Intelligence (sem IA):** incidentes com correlação automática de sinais · diagnóstico por regras · gestão com causa raiz, MTTA e MTTR · telas no Next.js
- [x] **Fase 4 — Architecture Intelligence:** webhook do GitHub com HMAC · risco de PR por regras · mudança recente no diagnóstico de problemas · telas no Next.js
- [x] **Pronto para produção:** CI, Docker, métricas e logs estruturados, limite de ingestão, retenção, LGPD, planos, guia de deploy ([`docs/deploy.md`](docs/deploy.md))
- [ ] **Próximos passos:** gateway de pagamento · limite de ingestão no Redis (várias instâncias) · revisão jurídica dos termos

## Autor

Feito por **Arthur Marques** · [LinkedIn](https://www.linkedin.com/in/arthur-marques-317baa38a/) · [Portfólio](https://marquescode.com) · arthurdevmarques@gmail.com

## Licença

Código publicado para avaliação e portfólio. **Todos os direitos reservados**: veja [`LICENSE`](LICENSE).
