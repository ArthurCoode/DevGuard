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

## Roadmap

- [ ] **Fase 0 — Fundação:** autenticação, organizações multi-tenant, papéis, projetos, ambientes, auditoria
- [ ] **Fase 1 — Event Intelligence:** ingestão, correlação, timeline, detecção de eventos ausentes e duplicados
- [ ] **Fase 2 — Data Integrity:** conexões, regras de comparação, divergências
- [ ] **Fase 3 — Unified Intelligence:** incidentes e diagnóstico assistido por IA
- [ ] **Fase 4 — Architecture Intelligence:** análise de Pull Requests e risco de alterações
