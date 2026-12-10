"use client";

import { useActionState, useState, useTransition } from "react";
import { Check, Copy } from "lucide-react";
import { Alert, Button, Card, Field } from "@/components/ui";
import { deliveryLabel } from "@/lib/changes";
import type { GitHubIntegration } from "@/lib/types";
import { deleteGitHubIntegration, rotateGitHubSecret, saveGitHubIntegration, type GitHubState } from "./github-actions";

type Props = { organizationId: string; projectId: string; integration: GitHubIntegration };

export function GitHubIntegrationForm({ organizationId, projectId, integration }: Props) {
  const [state, formAction, pending] = useActionState<GitHubState, FormData>(
    saveGitHubIntegration.bind(null, organizationId, projectId),
    {},
  );
  const [extra, setExtra] = useState<GitHubState>({});
  const secret = extra.secret ?? state.secret;
  const error = extra.error ?? state.error;

  return (
    <Card className="flex flex-col gap-4 p-4">
      {error ? <Alert>{error}</Alert> : null}
      {integration.configured ? <Status integration={integration} /> : null}

      <form action={formAction} className="flex flex-col gap-3" noValidate>
        <div className="grid gap-3 md:grid-cols-2">
          <Field
            label="Repositório"
            name="repository"
            placeholder="minha-empresa/loja"
            maxLength={200}
            defaultValue={state.values?.repository ?? integration.repository ?? ""}
            error={state.fieldErrors?.repository}
            hint="Como aparece na URL do GitHub: dono/repositorio."
          />
          <Field
            label="Token de leitura (opcional)"
            name="accessToken"
            type="password"
            autoComplete="off"
            maxLength={500}
            placeholder={integration.hasAccessToken ? "•••••••• (mantido)" : "github_pat_..."}
            hint={
              integration.hasAccessToken
                ? "Deixe em branco para manter o atual."
                : "Permite ver os arquivos de cada PR. Use um token fine-grained só com leitura de Pull requests."
            }
          />
        </div>
        {integration.hasAccessToken ? (
          <label className="flex items-center gap-2 text-sm text-muted">
            <input type="checkbox" name="removeToken" className="h-4 w-4 accent-[var(--color-accent)]" /> Remover o token salvo
          </label>
        ) : null}
        <div className="flex flex-wrap gap-2">
          <Button type="submit" disabled={pending}>
            {pending ? "Salvando..." : integration.configured ? "Salvar alterações" : "Conectar repositório"}
          </Button>
          {integration.configured ? (
            <IntegrationButtons organizationId={organizationId} projectId={projectId} onResult={setExtra} />
          ) : null}
        </div>
      </form>

      {secret ? <SetupSteps webhookUrl={(state.integration ?? extra.integration ?? integration).webhookUrl} secret={secret} /> : null}
    </Card>
  );
}

function Status({ integration }: { integration: GitHubIntegration }) {
  return (
    <dl className="grid gap-x-6 gap-y-1 text-sm md:grid-cols-2">
      <div className="flex gap-2">
        <dt className="text-faint">Repositório:</dt>
        <dd className="font-mono text-xs leading-5">{integration.repository}</dd>
      </div>
      <div className="flex gap-2">
        <dt className="text-faint">Token:</dt>
        <dd>{integration.hasAccessToken ? "configurado" : "não configurado (risco só pelos totais)"}</dd>
      </div>
      <div className="flex gap-2 md:col-span-2">
        <dt className="text-faint">Última entrega:</dt>
        <dd>
          {deliveryLabel(integration.lastDeliveryStatus)}
          {integration.lastDeliveryAt ? ` · ${new Date(integration.lastDeliveryAt).toLocaleString("pt-BR")}` : ""}
        </dd>
      </div>
    </dl>
  );
}

function IntegrationButtons({
  organizationId,
  projectId,
  onResult,
}: {
  organizationId: string;
  projectId: string;
  onResult: (state: GitHubState) => void;
}) {
  const [confirming, setConfirming] = useState<"rotate" | "delete" | null>(null);
  const [pending, startTransition] = useTransition();

  if (confirming) {
    const rotate = confirming === "rotate";
    return (
      <span className="inline-flex flex-wrap items-center gap-2 text-sm">
        <span className="text-muted">
          {rotate ? "O segredo atual para de valer na hora. Continuar?" : "Os PRs já analisados ficam no histórico. Desconectar?"}
        </span>
        <Button
          type="button"
          variant={rotate ? "secondary" : "danger"}
          disabled={pending}
          onClick={() =>
            startTransition(async () => {
              const result = rotate
                ? await rotateGitHubSecret(organizationId, projectId)
                : await deleteGitHubIntegration(organizationId, projectId);
              onResult(result);
              setConfirming(null);
            })
          }
        >
          {pending ? "Aguarde..." : rotate ? "Gerar novo segredo" : "Desconectar"}
        </Button>
        <Button type="button" variant="ghost" onClick={() => setConfirming(null)} disabled={pending}>
          Cancelar
        </Button>
      </span>
    );
  }
  return (
    <>
      <Button type="button" variant="secondary" onClick={() => setConfirming("rotate")}>
        Gerar novo segredo
      </Button>
      <Button type="button" variant="ghost" onClick={() => setConfirming("delete")}>
        Desconectar
      </Button>
    </>
  );
}

/** O segredo aparece uma vez: o servidor guarda cifrado e não devolve de novo. */
function SetupSteps({ webhookUrl, secret }: { webhookUrl: string; secret: string }) {
  return (
    <div className="rounded-md border border-accent/40 bg-accent/5 p-4 text-sm">
      <p className="mb-3 font-medium text-link">Copie agora: o segredo não será exibido novamente.</p>
      <ol className="flex list-decimal flex-col gap-3 pl-5">
        <li>
          No GitHub, abra o repositório → <b>Settings</b> → <b>Webhooks</b> → <b>Add webhook</b>.
        </li>
        <li>
          Em <b>Payload URL</b>, cole:
          <CopyLine value={webhookUrl} label="Copiar endereço" />
        </li>
        <li>
          Em <b>Content type</b>, escolha <code className="font-mono">application/json</code>.
        </li>
        <li>
          Em <b>Secret</b>, cole:
          <CopyLine value={secret} label="Copiar segredo" />
        </li>
        <li>
          Em <b>Which events</b>, escolha <b>Let me select individual events</b> e marque só <b>Pull requests</b>. Salve.
        </li>
      </ol>
      <p className="mt-3 text-xs text-faint">
        O GitHub manda um teste (ping) na hora. Se der certo, a “Última entrega” acima muda para “teste do GitHub recebido”.
      </p>
    </div>
  );
}

function CopyLine({ value, label }: { value: string; label: string }) {
  const [copied, setCopied] = useState(false);
  async function copy() {
    await navigator.clipboard.writeText(value);
    setCopied(true);
    setTimeout(() => setCopied(false), 2000);
  }
  return (
    <div className="mt-1.5 flex items-center gap-2">
      <code className="min-w-0 flex-1 truncate rounded bg-canvas px-2 py-1.5 font-mono text-xs" data-testid={label}>
        {value}
      </code>
      <Button type="button" variant="secondary" onClick={copy} aria-label={label}>
        {copied ? <Check className="h-4 w-4 text-success" /> : <Copy className="h-4 w-4" />}
        {copied ? "Copiado" : "Copiar"}
      </Button>
    </div>
  );
}
