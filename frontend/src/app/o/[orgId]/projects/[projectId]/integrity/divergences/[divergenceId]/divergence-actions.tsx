"use client";

import { useState, useTransition } from "react";
import { MessageSquare } from "lucide-react";
import { Alert, Button, Card, SelectField, TextAreaField } from "@/components/ui";
import { CLOSED_STATUSES, DIVERGENCE_STATUS, MIN_JUSTIFICATION, SEVERITIES, SEVERITY } from "@/lib/integrity";
import type { DivergenceStatus, Severity } from "@/lib/types";
import { assignDivergence, changeDivergenceSeverity, changeDivergenceStatus, commentDivergence } from "../actions";

/**
 * Painel de ações (DEVELOPER+). Cada bloco chama a sua action. Os selects
 * de responsável e gravidade aplicam na hora (sem botão "salvar"): é uma
 * mudança pequena, reversível e que fica no histórico.
 *
 * Status é diferente: fechar exige justificativa, então tem botão e o
 * campo de nota só fica obrigatório para "Resolvida" e "Ignorada".
 */
export function DivergenceActions({
  organizationId,
  projectId,
  divergenceId,
  status,
  severity,
  assigneeId,
  assignable,
}: {
  organizationId: string;
  projectId: string;
  divergenceId: string;
  status: DivergenceStatus;
  severity: Severity;
  assigneeId: string | null;
  assignable: { id: string; name: string }[];
}) {
  const [pending, startTransition] = useTransition();
  const [error, setError] = useState<string>();
  const [target, setTarget] = useState<DivergenceStatus>(status === "NEW" ? "INVESTIGATING" : status);
  const [note, setNote] = useState("");
  const [comment, setComment] = useState("");

  const closing = CLOSED_STATUSES.includes(target);
  const noteTooShort = closing && note.trim().length < MIN_JUSTIFICATION;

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
        <SelectField label="Status" name="status" value={target} onChange={(e) => setTarget(e.target.value as DivergenceStatus)}>
          {(Object.keys(DIVERGENCE_STATUS) as DivergenceStatus[]).map((value) => (
            <option key={value} value={value}>
              {DIVERGENCE_STATUS[value].label}
              {value === status ? " (atual)" : ""}
            </option>
          ))}
        </SelectField>
        <TextAreaField
          label={closing ? "Justificativa (obrigatória)" : "Nota (opcional)"}
          name="note"
          value={note}
          onChange={(e) => setNote(e.target.value)}
          maxLength={2000}
          placeholder={target === "IGNORED" ? "Por que isso não é um problema?" : closing ? "O que foi feito para corrigir?" : ""}
          hint={closing ? `Mínimo ${MIN_JUSTIFICATION} caracteres. Fica no histórico.` : undefined}
        />
        <Button
          disabled={pending || target === status || noteTooShort}
          onClick={() => run(() => changeDivergenceStatus(organizationId, projectId, divergenceId, target, note), () => setNote(""))}
        >
          {pending ? "Salvando..." : "Atualizar status"}
        </Button>
        {target === "RESOLVED" ? (
          <p className="text-xs text-faint">Se o dado continuar errado, a próxima execução da regra reabre a divergência.</p>
        ) : null}
      </div>

      <SelectField
        label="Responsável"
        name="assignee"
        value={assigneeId ?? ""}
        disabled={pending}
        onChange={(e) => run(() => assignDivergence(organizationId, projectId, divergenceId, e.target.value || null))}
      >
        <option value="">Ninguém</option>
        {assignable.map((member) => (
          <option key={member.id} value={member.id}>
            {member.name}
          </option>
        ))}
      </SelectField>

      <SelectField
        label="Gravidade"
        name="severity"
        value={severity}
        disabled={pending}
        onChange={(e) => run(() => changeDivergenceSeverity(organizationId, projectId, divergenceId, e.target.value as Severity))}
      >
        {SEVERITIES.map((value) => (
          <option key={value} value={value}>
            {SEVERITY[value].label}
          </option>
        ))}
      </SelectField>

      <div className="flex flex-col gap-2 border-t border-line pt-4">
        <TextAreaField
          label="Comentário"
          name="comment"
          value={comment}
          onChange={(e) => setComment(e.target.value)}
          maxLength={2000}
          placeholder="Falei com o time do ERP..."
        />
        <Button
          variant="secondary"
          disabled={pending || !comment.trim()}
          onClick={() => run(() => commentDivergence(organizationId, projectId, divergenceId, comment), () => setComment(""))}
        >
          <MessageSquare className="h-4 w-4" /> Comentar
        </Button>
      </div>
    </Card>
  );
}
