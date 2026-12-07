"use client";

import { useState, useTransition } from "react";
import { MessageSquare } from "lucide-react";
import { Alert, Button, Card, SelectField, TextAreaField } from "@/components/ui";
import { INCIDENT_STATUS, INCIDENT_STATUSES, MIN_RESOLUTION_TEXT } from "@/lib/incidents";
import { SEVERITIES, SEVERITY } from "@/lib/integrity";
import type { IncidentStatus, Severity } from "@/lib/types";
import { assignIncident, changeIncidentSeverity, changeIncidentStatus, commentIncident } from "../actions";

/**
 * Painel de ações (DEVELOPER+). O formulário de status MUDA conforme o alvo:
 * para "Resolvido" aparecem causa raiz e "o que foi feito", obrigatórios
 * (mesma regra do backend, aqui só para avisar antes de enviar).
 */
export function IncidentActions({
  organizationId,
  projectId,
  incidentId,
  status,
  severity,
  assigneeId,
  assignable,
  activeSignals,
}: {
  organizationId: string;
  projectId: string;
  incidentId: string;
  status: IncidentStatus;
  severity: Severity;
  assigneeId: string | null;
  assignable: { id: string; name: string }[];
  activeSignals: number;
}) {
  const [pending, startTransition] = useTransition();
  const [error, setError] = useState<string>();
  // Sugere o próximo passo natural do ciclo de vida.
  const next: IncidentStatus = status === "OPEN" ? "INVESTIGATING" : status === "INVESTIGATING" ? "MITIGATED" : status === "MITIGATED" ? "RESOLVED" : "INVESTIGATING";
  const [target, setTarget] = useState<IncidentStatus>(next);
  const [note, setNote] = useState("");
  const [rootCause, setRootCause] = useState("");
  const [resolutionSummary, setResolutionSummary] = useState("");
  const [comment, setComment] = useState("");

  const resolving = target === "RESOLVED";
  const missing =
    resolving && (rootCause.trim().length < MIN_RESOLUTION_TEXT || resolutionSummary.trim().length < MIN_RESOLUTION_TEXT);

  const run = (action: () => Promise<{ error?: string }>, onOk?: () => void) =>
    startTransition(async () => {
      const result = await action();
      setError(result.error);
      if (!result.error) onOk?.();
    });

  return (
    <Card className="flex flex-col gap-4 p-4">
      {error ? <Alert>{error}</Alert> : null}

      <div className="flex flex-col gap-2">
        <SelectField label="Status" name="status" value={target} onChange={(e) => setTarget(e.target.value as IncidentStatus)}>
          {INCIDENT_STATUSES.map((value) => (
            <option key={value} value={value}>
              {INCIDENT_STATUS[value].label}
              {value === status ? " (atual)" : ""}
            </option>
          ))}
        </SelectField>
        <p className="text-xs text-faint">{INCIDENT_STATUS[target].help}</p>

        {resolving ? (
          <>
            <TextAreaField
              label="Causa raiz"
              name="rootCause"
              value={rootCause}
              onChange={(e) => setRootCause(e.target.value)}
              maxLength={5000}
              placeholder="O que realmente provocou o problema? Ex.: certificado TLS do ERP expirou."
              hint={`Obrigatória (mín. ${MIN_RESOLUTION_TEXT} caracteres). Sem entender a causa, é mitigar, não resolver.`}
            />
            <TextAreaField
              label="O que foi feito"
              name="resolutionSummary"
              value={resolutionSummary}
              onChange={(e) => setResolutionSummary(e.target.value)}
              maxLength={5000}
              placeholder="Ex.: certificado renovado, pedidos reenviados, alerta de validade criado."
            />
            {activeSignals > 0 ? (
              <p className="text-xs text-warning">
                {activeSignals} sinal(is) ainda ativo(s). Tem certeza de que o problema acabou?
              </p>
            ) : null}
          </>
        ) : (
          <TextAreaField
            label="Nota (opcional)"
            name="note"
            value={note}
            onChange={(e) => setNote(e.target.value)}
            maxLength={2000}
            placeholder={target === "MITIGATED" ? "O que foi feito para parar o impacto?" : ""}
          />
        )}
        <Button
          disabled={pending || target === status || missing}
          onClick={() =>
            run(
              () => changeIncidentStatus(organizationId, projectId, incidentId, { status: target, note, rootCause, resolutionSummary }),
              () => setNote(""),
            )
          }
        >
          {pending ? "Salvando..." : "Atualizar status"}
        </Button>
      </div>

      <SelectField
        label="Responsável"
        name="assignee"
        value={assigneeId ?? ""}
        disabled={pending}
        onChange={(e) => run(() => assignIncident(organizationId, projectId, incidentId, e.target.value || null))}
      >
        <option value="">Ninguém</option>
        {assignable.map((member) => (
          <option key={member.id} value={member.id}>
            {member.name}
          </option>
        ))}
      </SelectField>

      <div className="flex flex-col gap-1">
        <SelectField
          label="Gravidade"
          name="severity"
          value={severity}
          disabled={pending}
          onChange={(e) => run(() => changeIncidentSeverity(organizationId, projectId, incidentId, e.target.value as Severity))}
        >
          {SEVERITIES.map((value) => (
            <option key={value} value={value}>
              {SEVERITY[value].label}
            </option>
          ))}
        </SelectField>
        <p className="text-xs text-faint">Ajustar à mão trava a gravidade: sinais novos não a mudam mais.</p>
      </div>

      <div className="flex flex-col gap-2 border-t border-line pt-4">
        <TextAreaField
          label="Comentário"
          name="comment"
          value={comment}
          onChange={(e) => setComment(e.target.value)}
          maxLength={2000}
          placeholder="Liguei para o suporte do ERP..."
        />
        <Button
          variant="secondary"
          disabled={pending || !comment.trim()}
          onClick={() => run(() => commentIncident(organizationId, projectId, incidentId, comment), () => setComment(""))}
        >
          <MessageSquare className="h-4 w-4" /> Comentar
        </Button>
      </div>
    </Card>
  );
}
