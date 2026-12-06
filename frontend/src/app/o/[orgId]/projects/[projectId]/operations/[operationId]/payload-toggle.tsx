"use client";

import { useState, useTransition } from "react";
import { ChevronDown, ChevronRight } from "lucide-react";
import { loadEventDetail, type EventDetailResult } from "./actions";

/**
 * O payload só é buscado QUANDO o usuário pede. Uma operação pode ter dezenas
 * de eventos com payloads grandes; trazer tudo de uma vez deixaria a timeline
 * lenta e pesada à toa. ("lazy loading")
 */
export function PayloadToggle({ organizationId, projectId, eventId }: { organizationId: string; projectId: string; eventId: string }) {
  const [open, setOpen] = useState(false);
  const [result, setResult] = useState<EventDetailResult>();
  const [pending, startTransition] = useTransition();

  function toggle() {
    const next = !open;
    setOpen(next);
    if (next && !result) {
      startTransition(async () => setResult(await loadEventDetail(organizationId, projectId, eventId)));
    }
  }

  const Icon = open ? ChevronDown : ChevronRight;
  return (
    <div className="mt-1">
      <button type="button" onClick={toggle} aria-expanded={open} className="inline-flex items-center gap-1 text-xs text-muted hover:text-ink">
        <Icon className="h-3.5 w-3.5" /> Payload
      </button>
      {open ? (
        <div className="mt-2">
          {pending || !result ? (
            <p className="text-xs text-faint">Carregando...</p>
          ) : result.error ? (
            <p className="text-xs text-danger">{result.error}</p>
          ) : (
            <div className="grid gap-2 lg:grid-cols-2">
              <JsonBlock title="payload" value={result.detail?.payload} />
              <JsonBlock title="metadata" value={result.detail?.metadata} />
            </div>
          )}
        </div>
      ) : null}
    </div>
  );
}

function JsonBlock({ title, value }: { title: string; value: unknown }) {
  return (
    <div className="min-w-0">
      <p className="mb-1 text-[11px] uppercase tracking-wide text-faint">{title}</p>
      <pre className="max-h-72 overflow-auto rounded-md border border-line bg-canvas p-3 font-mono text-xs leading-relaxed text-muted">
        {value === null || value === undefined ? "—" : JSON.stringify(value, null, 2)}
      </pre>
    </div>
  );
}
