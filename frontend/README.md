# DevGuard — Frontend

Interface web da DevGuard em **Next.js 16** (App Router, Cache Components), React 19, TypeScript e Tailwind CSS 4.

## Rodando

Pré-requisitos: Node.js 20.9+ e a API rodando (veja o README da raiz).

```bash
npm install
cp .env.example .env.local   # Windows: copy .env.example .env.local
npm run dev                  # http://localhost:3090
```

| Script | O que faz |
|---|---|
| `npm run dev` | Servidor de desenvolvimento (porta 3090) |
| `npm run build` | Build de produção (também valida as regras de Cache Components) |
| `npm run lint` | ESLint |
| `npm run typecheck` | Checagem de tipos do TypeScript |

## Arquitetura: BFF (Backend for Frontend)

```
Navegador ──cookie httpOnly──▶ Next.js (servidor) ──Bearer token──▶ API Spring Boot
```

- O navegador **nunca vê os tokens**: eles ficam em cookies `httpOnly`, que o JavaScript não consegue ler.
- Login, cadastro e logout são **Server Actions** (`src/app/(auth)/actions.ts`).
- `src/proxy.ts` protege as rotas e **renova o access token** antes de vencer, com *single-flight*
  (várias requisições simultâneas compartilham um único refresh).
- Toda leitura da API passa por `src/lib/data.ts` (Data Access Layer); o cliente HTTP fica em `src/lib/api.ts`,
  marcado como `server-only`.

## Estrutura

```
src/
├── proxy.ts                     Porteiro + renovação de sessão
├── lib/                         API, cookies, tipos, formatação
├── components/ui.tsx            Componentes visuais básicos
└── app/
    ├── (auth)/                  /login e /register
    ├── auth/expired/            Limpa a sessão quando a API responde 401
    ├── o/[orgId]/preferences/   Preferências de notificação do usuário
    └── o/[orgId]/projects/
        ├── page.tsx                         Lista de projetos
        └── [projectId]/
            ├── page.tsx                     Operações (filtros na URL, paginação por cursor)
            ├── operations/[operationId]/    Timeline: resumo, sequência esperada, eventos e payloads
            ├── alerts/                      Alertas abertos, regras e histórico
            ├── sequences/                   Sequências esperadas (etapas e prazos)
            └── settings/                    Ambientes e chaves de API
```
