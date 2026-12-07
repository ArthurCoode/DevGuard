"use client";

import Link from "next/link";
import { useActionState, useId, useState } from "react";
import { ArrowRight, Plus, Trash2 } from "lucide-react";
import {
  Alert,
  Button,
  Card,
  Field,
  SelectField,
  TextAreaField,
  cn,
} from "@/components/ui";
import { COMPARISON_TYPE, FREQUENCIES, TRANSFORM } from "@/lib/integrity";
import type {
  ComparisonType,
  IntegrityRule,
  SourceType,
  Transform,
} from "@/lib/types";
import { submitWithoutReset } from "@/lib/use-form-action";
import { saveIntegrityRule, type RuleFormState } from "./actions";

export type SourceOption = {
  id: string;
  name: string;
  type: SourceType;
  columns: string[] | null;
};

type ComparisonDraft = {
  key: number;
  left: string;
  right: string;
  type: ComparisonType;
  transform: Transform;
  tolerance: string;
  toleranceMinutes: string;
  /** Uma equivalência por linha: "paid=PAGO". Mais fácil de digitar do que pares de inputs. */
  statusMap: string;
};

let nextKey = 0;
const newKey = () => ++nextKey;

const emptyComparison = (): ComparisonDraft => ({
  key: newKey(),
  left: "",
  right: "",
  type: "TEXT",
  transform: "NONE",
  tolerance: "",
  toleranceMinutes: "",
  statusMap: "",
});

/** "paid=PAGO\npending = PENDENTE" -> {paid: "PAGO", pending: "PENDENTE"}; linha sem "=" é erro. */
function parseStatusMap(text: string): {
  map: Record<string, string> | null;
  error?: string;
} {
  const lines = text
    .split("\n")
    .map((line) => line.trim())
    .filter(Boolean);
  if (lines.length === 0) return { map: null };
  const map: Record<string, string> = {};
  for (const line of lines) {
    const [from, ...rest] = line.split("=");
    const to = rest.join("=").trim();
    if (!from.trim() || !to)
      return {
        map: null,
        error: `Linha inválida: "${line}". Use valorA=valorB.`,
      };
    map[from.trim()] = to;
  }
  return { map };
}

/** "0,01" e "0.01" são o mesmo número para quem digita no Brasil. */
const toNumber = (value: string) =>
  value.trim() === "" ? null : Number(value.replace(",", "."));

/**
 * Formulário de regra de integridade (spec 7.3 e 7.4).
 *
 * Tudo é ESTADO do React (fontes, chave, comparações dinâmicas). No envio,
 * um <input hidden name="payload"> leva o JSON pronto. As colunas mudam
 * conforme a fonte: CSV mostra um select com as colunas do arquivo; banco
 * mostra um campo de texto (as colunas só são conferidas quando a regra roda).
 */
export function RuleForm({
  organizationId,
  projectId,
  sources,
  rule,
}: {
  organizationId: string;
  projectId: string;
  sources: SourceOption[];
  rule?: IntegrityRule;
}) {
  const [name, setName] = useState(rule?.name ?? "");
  const [description, setDescription] = useState(rule?.description ?? "");
  const [left, setLeft] = useState({
    sourceId: rule?.left.source.id ?? "",
    table: rule?.left.table ?? "",
  });
  const [right, setRight] = useState({
    sourceId: rule?.right.source.id ?? "",
    table: rule?.right.table ?? "",
  });
  const [key, setKey] = useState(
    rule?.spec.key ?? { left: "", right: "", transform: "NONE" as Transform },
  );
  const [checks, setChecks] = useState(
    rule?.spec.checks ?? {
      missingInRight: true,
      missingInLeft: false,
      duplicates: true,
    },
  );
  const [comparisons, setComparisons] = useState<ComparisonDraft[]>(() =>
    (rule?.spec.comparisons ?? []).map((c) => ({
      key: newKey(),
      left: c.left,
      right: c.right,
      type: c.type,
      transform: c.transform,
      tolerance:
        c.tolerance == null ? "" : String(c.tolerance).replace(".", ","),
      toleranceMinutes:
        c.toleranceMinutes == null ? "" : String(c.toleranceMinutes),
      statusMap: c.statusMap
        ? Object.entries(c.statusMap)
            .map(([a, b]) => `${a}=${b}`)
            .join("\n")
        : "",
    })),
  );
  const [frequencyMinutes, setFrequencyMinutes] = useState(
    rule?.frequencyMinutes ?? 60,
  );
  const [timeZone, setTimeZone] = useState(
    rule?.spec.timeZone ?? "America/Sao_Paulo",
  );
  const [enabled, setEnabled] = useState(rule?.enabled ?? true);

  const [state, formAction, pending] = useActionState<RuleFormState, FormData>(
    saveIntegrityRule.bind(null, organizationId, projectId, rule?.id ?? null),
    {},
  );
  /*
   * Erro some quando o campo dele muda. "touched" guarda os campos alterados
   * DEPOIS da última resposta do servidor, junto com a resposta a que se
   * refere: quando chega uma resposta nova, a lista antiga deixa de valer
   * sozinha — sem useEffect para "zerar" estado.
   */
  const [touched, setTouched] = useState<{
    forState: RuleFormState;
    paths: Set<string>;
  }>({ forState: state, paths: new Set() });
  const touchedPaths =
    touched.forState === state ? touched.paths : new Set<string>();
  const touch = (...paths: string[]) =>
    setTouched({
      forState: state,
      paths: new Set([...touchedPaths, ...paths]),
    });
  const errors = Object.fromEntries(
    Object.entries(state.fieldErrors ?? {}).filter(
      ([path]) => !touchedPaths.has(path),
    ),
  );

  const leftSource = sources.find((source) => source.id === left.sourceId);
  const rightSource = sources.find((source) => source.id === right.sourceId);

  const statusMapErrors = comparisons.map((c) =>
    c.type === "STATUS" ? parseStatusMap(c.statusMap).error : undefined,
  );
  const payload = JSON.stringify({
    name,
    description,
    left,
    right,
    key,
    checks,
    comparisons: comparisons.map((c) => ({
      left: c.left,
      right: c.right,
      type: c.type,
      transform: c.transform,
      tolerance: c.type === "NUMBER" ? toNumber(c.tolerance) : null,
      toleranceMinutes: c.type === "DATE" ? toNumber(c.toleranceMinutes) : null,
      statusMap: c.type === "STATUS" ? parseStatusMap(c.statusMap).map : null,
    })),
    frequencyMinutes,
    timeZone,
    enabled,
  });

  function updateComparison(index: number, patch: Partial<ComparisonDraft>) {
    touch(
      ...Object.keys(patch).map((field) => `comparisons.${index}.${field}`),
    );
    setComparisons((current) =>
      current.map((c, i) => (i === index ? { ...c, ...patch } : c)),
    );
  }

  if (sources.length < 1) {
    return (
      <Card className="p-6 text-sm text-muted">
        Uma regra compara duas conexões (por exemplo, o banco da loja e a planilha do ERP). Cadastre-as primeiro em{" "}
        <Link
          href={`/o/${organizationId}/projects/${projectId}/integrity/sources`}
          className="font-medium text-link hover:underline"
        >
          Conexões
        </Link>
        .
      </Card>
    );
  }

  return (
    <form
      onSubmit={(event) => {
        // Erro no mapa de status: nem vale a ida ao servidor.
        if (statusMapErrors.some(Boolean)) {
          event.preventDefault();
          return;
        }
        submitWithoutReset(formAction)(event);
      }}
      className="flex flex-col gap-5"
      noValidate
    >
      <input type="hidden" name="payload" value={payload} />
      {state.error ? <Alert>{state.error}</Alert> : null}

      <Card className="flex flex-col gap-3 p-4">
        <Field
          label="Nome"
          name="name"
          value={name}
          onChange={(e) => {
            setName(e.target.value);
            touch("name");
          }}
          placeholder="Pedidos pagos batem com o ERP"
          maxLength={120}
          error={errors.name}
        />
        <Field
          label="Descrição (opcional)"
          name="description"
          value={description}
          onChange={(e) => setDescription(e.target.value)}
          placeholder="Todo pedido pago no checkout precisa existir no ERP com o mesmo valor."
          maxLength={500}
        />
      </Card>

      {/* 1. As duas fontes */}
      <section>
        <SectionTitle
          step={1}
          title="O que comparar"
          help="A fonte A é a referência: um registro de A que não existe em B é o caso mais comum de problema."
        />
        <div className="grid items-start gap-3 md:grid-cols-[1fr_auto_1fr]">
          <SideCard
            label="Fonte A"
            side={left}
            onChange={(side) => {
              setLeft(side);
              touch("left.sourceId", "left.table");
            }}
            sources={sources}
            errors={errors}
            prefix="left"
          />
          <ArrowRight className="mx-auto hidden h-5 w-5 self-center text-faint md:block" />
          <SideCard
            label="Fonte B"
            side={right}
            onChange={(side) => {
              setRight(side);
              touch("right.sourceId", "right.table");
            }}
            sources={sources}
            errors={errors}
            prefix="right"
          />
        </div>
      </section>

      {/* 2. Chave */}
      <section>
        <SectionTitle
          step={2}
          title="Como achar o mesmo registro nos dois lados"
          help="O identificador comum: o id do pedido no checkout e o código do pedido no ERP."
        />
        <Card className="grid items-start gap-3 p-4 md:grid-cols-[1fr_1fr_1fr]">
          <ColumnInput
            label="Chave em A"
            source={leftSource}
            value={key.left}
            onChange={(value) => {
              setKey({ ...key, left: value });
              touch("key.left");
            }}
            error={errors["key.left"]}
          />
          <ColumnInput
            label="Chave em B"
            source={rightSource}
            value={key.right}
            onChange={(value) => {
              setKey({ ...key, right: value });
              touch("key.right");
            }}
            error={errors["key.right"]}
          />
          <SelectField
            label="Normalizar a chave"
            name="keyTransform"
            value={key.transform}
            onChange={(e) =>
              setKey({ ...key, transform: e.target.value as Transform })
            }
          >
            {Object.entries(TRANSFORM).map(([value, label]) => (
              <option key={value} value={value}>
                {label}
              </option>
            ))}
          </SelectField>
        </Card>
      </section>

      {/* 3. Checagens + comparações */}
      <section>
        <SectionTitle step={3} title="O que verificar" />
        <Card className="flex flex-col gap-2 p-4 text-sm">
          <Check
            checked={checks.missingInRight}
            onChange={(v) => setChecks({ ...checks, missingInRight: v })}
            label="Registro de A ausente em B"
            hint="ex.: pedido pago que não chegou no ERP"
          />
          <Check
            checked={checks.missingInLeft}
            onChange={(v) => setChecks({ ...checks, missingInLeft: v })}
            label="Registro de B ausente em A"
            hint="ex.: nota fiscal sem pedido de origem"
          />
          <Check
            checked={checks.duplicates}
            onChange={(v) => setChecks({ ...checks, duplicates: v })}
            label="Identificador duplicado em qualquer lado"
          />
        </Card>

        <h4 className="mb-2 mt-4 text-sm font-medium">
          Campos que devem bater
        </h4>
        {comparisons.length === 0 ? (
          <p className="mb-2 text-xs text-faint">
            Nenhuma comparação: a regra só confere existência e duplicidade.
          </p>
        ) : null}
        <ol className="flex flex-col gap-2">
          {comparisons.map((comparison, index) => (
            <li key={comparison.key}>
              <Card className="flex flex-col gap-3 p-3">
                <div className="grid items-start gap-3 md:grid-cols-[1fr_1fr_0.8fr_0.9fr_auto]">
                  <ColumnInput
                    label="Campo em A"
                    source={leftSource}
                    value={comparison.left}
                    onChange={(value) =>
                      updateComparison(index, { left: value })
                    }
                    error={errors[`comparisons.${index}.left`]}
                  />
                  <ColumnInput
                    label="Campo em B"
                    source={rightSource}
                    value={comparison.right}
                    onChange={(value) =>
                      updateComparison(index, { right: value })
                    }
                    error={errors[`comparisons.${index}.right`]}
                  />
                  <SelectField
                    label="Tipo"
                    name={`type-${comparison.key}`}
                    value={comparison.type}
                    onChange={(e) =>
                      updateComparison(index, {
                        type: e.target.value as ComparisonType,
                      })
                    }
                  >
                    {Object.entries(COMPARISON_TYPE).map(
                      ([value, { label }]) => (
                        <option key={value} value={value}>
                          {label}
                        </option>
                      ),
                    )}
                  </SelectField>
                  {comparison.type === "NUMBER" ? (
                    <Field
                      label="Tolerância"
                      name={`tolerance-${comparison.key}`}
                      inputMode="decimal"
                      placeholder="0,01"
                      value={comparison.tolerance}
                      onChange={(e) =>
                        updateComparison(index, { tolerance: e.target.value })
                      }
                      error={errors[`comparisons.${index}.tolerance`]}
                    />
                  ) : comparison.type === "DATE" ? (
                    <Field
                      label="Tolerância (min)"
                      name={`toleranceMinutes-${comparison.key}`}
                      type="number"
                      min={0}
                      placeholder="60"
                      value={comparison.toleranceMinutes}
                      onChange={(e) =>
                        updateComparison(index, {
                          toleranceMinutes: e.target.value,
                        })
                      }
                      error={errors[`comparisons.${index}.toleranceMinutes`]}
                    />
                  ) : (
                    <SelectField
                      label="Normalizar"
                      name={`transform-${comparison.key}`}
                      value={comparison.transform}
                      onChange={(e) =>
                        updateComparison(index, {
                          transform: e.target.value as Transform,
                        })
                      }
                    >
                      {Object.entries(TRANSFORM).map(([value, label]) => (
                        <option key={value} value={value}>
                          {label}
                        </option>
                      ))}
                    </SelectField>
                  )}
                  <Button
                    type="button"
                    variant="ghost"
                    className="md:mt-[26px]"
                    aria-label={`Remover comparação ${index + 1}`}
                    onClick={() =>
                      setComparisons((current) =>
                        current.filter((_, i) => i !== index),
                      )
                    }
                  >
                    <Trash2 className="h-4 w-4" />
                  </Button>
                </div>
                {comparison.type === "STATUS" ? (
                  <TextAreaField
                    label="Equivalências (uma por linha)"
                    name={`statusMap-${comparison.key}`}
                    value={comparison.statusMap}
                    onChange={(e) =>
                      updateComparison(index, { statusMap: e.target.value })
                    }
                    placeholder={"paid=PAGO\npending=PENDENTE"}
                    className="[&_textarea]:font-mono"
                    error={statusMapErrors[index]}
                    hint="Valor em A = valor equivalente em B. Sem equivalência, os valores precisam ser iguais (sem diferenciar maiúsculas)."
                  />
                ) : null}
                <p className="text-xs text-faint">
                  {COMPARISON_TYPE[comparison.type].help}
                </p>
              </Card>
            </li>
          ))}
        </ol>
        <Button
          type="button"
          variant="ghost"
          className="mt-2"
          onClick={() =>
            setComparisons((current) => [...current, emptyComparison()])
          }
        >
          <Plus className="h-4 w-4" /> Adicionar campo
        </Button>
      </section>

      {/* 4. Agenda */}
      <section>
        <SectionTitle step={4} title="Quando rodar" />
        <Card className="grid items-start gap-3 p-4 md:grid-cols-2">
          <SelectField
            label="Frequência"
            name="frequencyMinutes"
            value={frequencyMinutes}
            onChange={(e) => setFrequencyMinutes(Number(e.target.value))}
          >
            {FREQUENCIES.map((f) => (
              <option key={f.minutes} value={f.minutes}>
                {f.label}
              </option>
            ))}
          </SelectField>
          <Field
            label="Fuso das datas sem fuso"
            name="timeZone"
            value={timeZone}
            onChange={(e) => setTimeZone(e.target.value)}
            hint="Usado só quando a data não diz o fuso (ex.: 06/12/2026 10:00)."
          />
          <label className="flex items-center gap-2 text-sm md:col-span-2">
            <input
              type="checkbox"
              checked={enabled}
              onChange={(e) => setEnabled(e.target.checked)}
              className="h-4 w-4 accent-[var(--color-accent)]"
            />
            Ativa (roda sozinha na frequência escolhida)
          </label>
        </Card>
      </section>

      <div className="flex items-center justify-end gap-2">
        <Link
          href={`/o/${organizationId}/projects/${projectId}/integrity/rules`}
          className="px-3 text-sm text-muted hover:text-ink"
        >
          Cancelar
        </Link>
        <Button type="submit" disabled={pending}>
          {pending ? "Salvando..." : rule ? "Salvar alterações" : "Criar regra"}
        </Button>
      </div>
    </form>
  );
}

function SectionTitle({
  step,
  title,
  help,
}: {
  step: number;
  title: string;
  help?: string;
}) {
  return (
    <div className="mb-2">
      <h3 className="flex items-center gap-2 text-sm font-semibold">
        <span className="flex h-5 w-5 items-center justify-center rounded-full bg-surface-2 text-xs text-muted">
          {step}
        </span>
        {title}
      </h3>
      {help ? <p className="ml-7 mt-0.5 text-xs text-muted">{help}</p> : null}
    </div>
  );
}

function SideCard({
  label,
  side,
  onChange,
  sources,
  errors,
  prefix,
}: {
  label: string;
  side: { sourceId: string; table: string };
  onChange: (side: { sourceId: string; table: string }) => void;
  sources: SourceOption[];
  errors: Record<string, string>;
  prefix: "left" | "right";
}) {
  const source = sources.find((s) => s.id === side.sourceId);
  return (
    <Card className="flex flex-col gap-3 p-4">
      <SelectField
        label={label}
        name={`${prefix}Source`}
        value={side.sourceId}
        onChange={(e) => onChange({ sourceId: e.target.value, table: "" })}
        error={errors[`${prefix}.sourceId`]}
      >
        <option value="">Escolha…</option>
        {sources.map((s) => (
          <option key={s.id} value={s.id}>
            {s.name} ({s.type === "CSV" ? "CSV" : "PostgreSQL"})
          </option>
        ))}
      </SelectField>
      {source?.type === "POSTGRESQL" ? (
        <Field
          label="Tabela"
          name={`${prefix}Table`}
          value={side.table}
          onChange={(e) => onChange({ ...side, table: e.target.value })}
          placeholder="public.orders"
          className="[&_input]:font-mono"
          hint="schema.tabela — dica: crie uma view só com o que interessa."
          error={errors[`${prefix}.table`]}
        />
      ) : source?.type === "CSV" ? (
        <p className="text-xs text-faint">
          Colunas: {source.columns?.join(", ")}
        </p>
      ) : null}
    </Card>
  );
}

/** CSV: select com as colunas reais do arquivo (não tem como errar o nome). Banco: texto livre. */
function ColumnInput({
  label,
  source,
  value,
  onChange,
  error,
}: {
  label: string;
  source?: SourceOption;
  value: string;
  onChange: (value: string) => void;
  error?: string;
}) {
  const name = `column-${useId()}`;
  if (source?.type === "CSV" && source.columns) {
    return (
      <SelectField
        label={label}
        name={name}
        value={value}
        onChange={(e) => onChange(e.target.value)}
        error={error}
      >
        <option value="">Escolha…</option>
        {source.columns.map((column) => (
          <option key={column} value={column}>
            {column}
          </option>
        ))}
      </SelectField>
    );
  }
  return (
    <Field
      label={label}
      name={name}
      value={value}
      onChange={(e) => onChange(e.target.value)}
      placeholder={source ? "nome_da_coluna" : "escolha a fonte primeiro"}
      disabled={!source}
      className="[&_input]:font-mono"
      error={error}
    />
  );
}

function Check({
  checked,
  onChange,
  label,
  hint,
}: {
  checked: boolean;
  onChange: (value: boolean) => void;
  label: string;
  hint?: string;
}) {
  return (
    <label className={cn("flex items-start gap-2", !checked && "text-muted")}>
      <input
        type="checkbox"
        checked={checked}
        onChange={(e) => onChange(e.target.checked)}
        className="mt-0.5 h-4 w-4 accent-[var(--color-accent)]"
      />
      <span>
        {label}
        {hint ? <span className="text-xs text-faint"> — {hint}</span> : null}
      </span>
    </label>
  );
}
