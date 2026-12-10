# syntax=docker/dockerfile:1
# Imagem do painel DevGuard (Next.js em modo standalone). Build:  docker build -t devguard-web ./frontend

FROM node:22-alpine AS deps
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci

FROM node:22-alpine AS build
WORKDIR /app
COPY --from=deps /app/node_modules ./node_modules
COPY . .
# "standalone" gera um servidor só com os arquivos que o app usa (sem o node_modules inteiro).
ENV NEXT_OUTPUT=standalone NEXT_TELEMETRY_DISABLED=1
RUN npm run build

FROM node:22-alpine
WORKDIR /app
ENV NODE_ENV=production NEXT_TELEMETRY_DISABLED=1 PORT=3000 HOSTNAME=0.0.0.0
RUN addgroup -S devguard && adduser -S -G devguard -u 10001 devguard
COPY --from=build --chown=devguard:devguard /app/.next/standalone ./
COPY --from=build --chown=devguard:devguard /app/.next/static ./.next/static
USER devguard
EXPOSE 3000
# DEVGUARD_API_URL é lida em tempo de execução (no servidor), então a mesma imagem serve qualquer ambiente.
CMD ["node", "server.js"]
