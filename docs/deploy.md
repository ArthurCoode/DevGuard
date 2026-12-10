# Deploy da DevGuard

Guia para colocar a DevGuard num servidor. **Nada aqui foi executado**: é o caminho preparado e testado em partes (imagem standalone do frontend, perfil `prod` da API, trava de segurança), para você seguir quando decidir publicar.

## Como fica em produção

```
Internet ──HTTPS──> Proxy (Caddy) ──┬──> web  :3000  (Next.js, painel)
                                    └──> api  :8090  (Spring, API + webhooks + ingestão)
                                              │  :8091 health e métricas (só rede interna)
                                              └──> db :5432 (PostgreSQL 17, só rede interna)
```

- Dois domínios: `app.seu-dominio.com` (painel) e `api.seu-dominio.com` (API). A API precisa ser pública porque o **GitHub** manda webhooks e os **sistemas dos clientes** mandam eventos.
- O banco e a porta 8091 **nunca** ficam expostos.

## 1. Servidor

Qualquer VPS com 2 GB de RAM resolve para começar (Hetzner, DigitalOcean, Contabo, Oracle Free Tier, Magalu Cloud). Instale:

```bash
curl -fsSL https://get.docker.com | sh       # Docker + Compose
sudo apt install -y caddy                    # proxy com HTTPS automático (Let's Encrypt)
```

Aponte os dois domínios (registro `A`) para o IP do servidor.

## 2. Segredos

```bash
git clone https://github.com/ArthurCoode/DevGuard.git && cd DevGuard
cp .env.prod.example .env.prod
openssl rand -base64 32   # rode 3 vezes: DB_PASSWORD, DEVGUARD_JWT_SECRET, DEVGUARD_SECRETS_KEY
nano .env.prod
chmod 600 .env.prod
```

| Variável | Para quê | Se perder |
| --- | --- | --- |
| `DB_PASSWORD` | senha do PostgreSQL | troca no banco e no arquivo |
| `DEVGUARD_JWT_SECRET` | assina os logins | todos são deslogados |
| `DEVGUARD_SECRETS_KEY` | cifra senhas de bancos e segredos do GitHub | **esses dados viram lixo**: guarde num cofre (Bitwarden, 1Password) |
| `DEVGUARD_APP_URL` / `DEVGUARD_API_PUBLIC_URL` | links dos e-mails e endereço do webhook | — |
| `DEVGUARD_MAIL_*` | SMTP real (Resend, Brevo, SES, Postmark) | e-mails param de sair |

> A API **se recusa a subir** no perfil `prod` com os valores de desenvolvimento ou com URLs sem `https://` (`ProductionSafetyCheck`). O erro diz exatamente qual variável falta.

## 3. Subir

```bash
docker compose -f compose.prod.yaml --env-file .env.prod up -d --build
docker compose -f compose.prod.yaml ps          # api deve ficar "healthy"
docker compose -f compose.prod.yaml logs -f api # logs em JSON (uma linha por evento)
```

O Flyway aplica as migrations sozinho na primeira partida.

## 4. HTTPS com Caddy

`/etc/caddy/Caddyfile`:

```
app.seu-dominio.com {
    reverse_proxy 127.0.0.1:3000
}

api.seu-dominio.com {
    reverse_proxy 127.0.0.1:8090
}
```

```bash
sudo systemctl reload caddy
```

O Caddy pede e renova o certificado sozinho. A API já confia nos cabeçalhos `X-Forwarded-*` no perfil `prod`, então o IP real do cliente aparece na auditoria. **Por isso a porta 8090 só pode ser alcançada pelo proxy** (o compose publica em `127.0.0.1`).

## 5. Atualizar

```bash
git pull
docker compose -f compose.prod.yaml --env-file .env.prod up -d --build
```

Antes de atualizar, rode o CI (GitHub Actions) verde e faça um backup.

## 6. Backup

O dado mais valioso é o banco. Backup diário com `cron` (`crontab -e`):

```
30 4 * * * cd /home/deploy/DevGuard && docker compose -f compose.prod.yaml exec -T db pg_dump -U devguard -Fc devguard > backups/devguard-$(date +\%F).dump && find backups -mtime +14 -delete
```

Copie a pasta `backups/` para fora do servidor (S3, Backblaze B2, Google Drive). **Teste a restauração** pelo menos uma vez:

```bash
docker compose -f compose.prod.yaml exec -T db pg_restore -U devguard -d devguard --clean < backups/ARQUIVO.dump
```

## 7. Monitoramento

- **Saúde:** `GET :8091/actuator/health/liveness` e `/readiness` (já usados no healthcheck do compose).
- **Métricas Prometheus:** `GET :8091/actuator/prometheus`. Além das métricas da JVM, HTTP e banco, há:
  - `devguard_ingest_events_total{result="accepted|duplicate|rejected|rate_limited|invalid_key"}`
  - `devguard_github_webhooks_total{status="pull_request|ping|bad_signature|..."}`

  Para coletar, adicione um Prometheus na mesma rede do compose:

  ```yaml
  scrape_configs:
    - job_name: devguard-api
      metrics_path: /actuator/prometheus
      static_configs:
        - targets: ["api:8091"]
  ```

  Alertas que valem a pena: taxa de `rejected` subindo, `bad_signature` (alguém tentando forjar webhook), `http_server_requests` com status 5xx.
- **Logs:** JSON no formato ECS. Loki, Datadog, Better Stack e CloudWatch leem direto.
- **Uptime externo:** um monitor gratuito (UptimeRobot, Better Stack) chamando `https://app.seu-dominio.com/login`.

## 8. Checklist antes de abrir para clientes

- [ ] `.env.prod` preenchido, com `chmod 600`, e `DEVGUARD_SECRETS_KEY` guardada num cofre
- [ ] HTTPS funcionando nos dois domínios
- [ ] Backup diário rodando **e restauração testada**
- [ ] SMTP real configurado (teste "Esqueci a senha")
- [ ] Swagger desligado (padrão no `prod`; ligue só se quiser com `DEVGUARD_API_DOCS_ENABLED=true`)
- [ ] Termos de Uso e Política de Privacidade **revisados por um advogado** (as páginas atuais são modelos)
- [ ] Firewall: só 22 (SSH), 80 e 443 abertos (`sudo ufw allow OpenSSH && sudo ufw allow 80,443/tcp && sudo ufw enable`)

## Limites conhecidos desta configuração

- **Uma instância da API.** O limite de eventos por chave é em memória: com várias instâncias, cada uma conta separado. Para escalar horizontalmente, o próximo passo é mover o limite para o Redis.
- **Banco no mesmo servidor.** Simples e barato; quando crescer, um PostgreSQL gerenciado (Neon, Supabase, RDS) tira backup e atualização das suas costas.
- **Cobrança não está integrada.** Os planos e limites existem, mas a troca de plano é manual (ver README).
