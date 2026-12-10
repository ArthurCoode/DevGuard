// API falsa com os MESMOS contratos da DevGuard, só para testar o frontend aqui.
import http from "node:http";
import crypto from "node:crypto";

const ACCESS_TTL = Number(process.env.ACCESS_TTL ?? 45); // segundos (curto de propósito)
const PORT = Number(process.env.MOCK_PORT ?? 18090);
const log = [];
const users = [
  { id: "u1", name: "Arthur Marques", email: "arthur@test.dev", password: "senha12345", emailVerified: true },
  { id: "u-carla", name: "Carla Souza", email: "carla@test.dev", password: "senha12345", emailVerified: false },
];
const orgs = [
  { id: "11111111-1111-1111-1111-111111111111", name: "Foco Tecnologia", slug: "foco", role: "OWNER" },
  { id: "22222222-2222-2222-2222-222222222222", name: "Cliente X", slug: "cliente-x", role: "VIEWER" },
];
// Planos: no simulador as organizações começam sem limite (as outras suítes criam vários projetos).
// A suíte lgpd troca para FREE com POST /__plan/:orgId.
const PLAN_LIMITS = { FREE: { label: "Gratuito", projects: 3, members: 5 }, PRO: { label: "Pro", projects: 20, members: 25 }, BUSINESS: { label: "Business", projects: -1, members: -1 } };
const planByOrg = {};
const projects = { [orgs[0].id]: [], [orgs[1].id]: [{ id: "p-x", name: "ERP", slug: "erp", description: null, environments: [], createdAt: new Date().toISOString(), updatedAt: new Date().toISOString() }] };
const keys = {};
let refreshTokens = new Map(); // token -> {userId, usedAt}

const omit = (obj, keys) => Object.fromEntries(Object.entries(obj).filter(([k]) => !keys.includes(k)));
const b64 = (o) => Buffer.from(JSON.stringify(o)).toString("base64url");
function issue(userId) {
  const now = Math.floor(Date.now() / 1000);
  const access = `${b64({ alg: "HS256" })}.${b64({ sub: userId, exp: now + ACCESS_TTL, iat: Date.now() })}.sig`;
  const refresh = crypto.randomBytes(16).toString("hex");
  refreshTokens.set(refresh, { userId, usedAt: null });
  return { accessToken: access, tokenType: "Bearer", expiresIn: ACCESS_TTL, refreshToken: refresh };
}
function auth(req) {
  const h = req.headers.authorization ?? "";
  const token = h.replace("Bearer ", "");
  try {
    const p = JSON.parse(Buffer.from(token.split(".")[1], "base64url").toString());
    if (p.exp < Date.now() / 1000) return null;
    // "Derrubar todas as sessões" (troca de senha): tokens emitidos antes disso deixam de valer.
    const u = users.find((x) => x.id === p.sub);
    if (u?.revokedBefore && (p.iat ?? 0) < u.revokedBefore) return null;
    return p.sub;
  } catch { return null; }
}
const send = (res, status, body) => {
  res.writeHead(status, { "Content-Type": "application/json" });
  res.end(body === undefined ? "" : JSON.stringify(body));
};
const problem = (res, status, detail, errors) => send(res, status, { title: "Erro", status, detail, ...(errors ? { errors } : {}) });


// ---------------------------------------------------------------- operações (F2)
const operationsByProject = {};
function seedOperations(projectId) {
  if (operationsByProject[projectId]) return operationsByProject[projectId];
  const now = Date.now();
  const ops = [];
  const kinds = ["COMPLETED", "STALLED", "COMPLETED_LATE", "IN_PROGRESS", null];
  for (let i = 0; i < 30; i++) {
    const kind = kinds[i % kinds.length];
    const failed = i % 4 === 1;
    const first = now - (i + 1) * 7 * 60_000;
    const names = kind === "STALLED" ? ["order.created", "payment.approved"] : ["order.created", "payment.approved", "erp.invoice.created"];
    const steps = names.map((name, k) => {
      const occurred = first + k * (kind === "COMPLETED_LATE" && k === 1 ? 200_000 : 30_000);
      const st = failed && k === 1 ? "FAILURE" : "SUCCESS";
      return { index: k, id: crypto.randomUUID(), eventId: `evt-${i}-${k}`, name, source: k === 2 ? "erp" : "checkout", status: st,
        errorMessage: st === "FAILURE" ? "Cartão recusado pela operadora (código 51)" : null,
        occurredAt: new Date(occurred).toISOString(), receivedAt: new Date(occurred + (k === 2 ? 95_000 : 300)).toISOString(),
        sinceStartMs: occurred - first, sincePreviousMs: k === 0 ? null : occurred - (first + (k - 1) * 30_000), deliveryDelayMs: k === 2 ? 95_000 : 300,
        duplicateCount: i === 0 && k === 0 ? 2 : 0 };
    });
    const last = steps[steps.length - 1];
    const fails = steps.filter((x) => x.status === "FAILURE");
    ops.push({
      summary: { id: crypto.randomUUID(), correlationId: `venda-${1000 + i}`, environment: i % 3 === 0 ? "staging" : "production",
        status: fails.length ? "FAILED" : "OK", firstEventAt: steps[0].occurredAt, lastEventAt: last.occurredAt,
        durationMs: Date.parse(last.occurredAt) - first, eventCount: steps.length, failureCount: fails.length,
        lastEventName: last.name, lastEventSource: last.source,
        sequenceId: kind ? "seq-1" : null, sequenceName: kind ? "Venda" : null, sequenceStatus: kind,
        missingStep: kind === "STALLED" ? "erp.invoice.created" : null },
      steps,
      kind,
    });
  }
  return (operationsByProject[projectId] = ops);
}
function detailOf(op) {
  const s = op.summary, steps = op.steps, now = Date.now();
  const last = steps[steps.length - 1], ff = steps.find((x) => x.status === "FAILURE");
  const seqSteps = op.kind ? ["order.created", "payment.approved", "erp.invoice.created"].map((name, k) => {
    const got = steps.find((x) => x.name === name);
    const state = got ? (op.kind === "COMPLETED_LATE" && k === 1 ? "DONE_LATE" : "DONE") : (op.kind === "STALLED" ? "MISSING" : "PENDING");
    return { position: k + 1, eventName: name, state, deadline: k === 0 ? null : new Date(Date.parse(steps[0].occurredAt) + (k === 1 ? 120 : 300) * 1000).toISOString(), occurredAt: got ? got.occurredAt : null };
  }) : [];
  return { id: s.id, correlationId: s.correlationId, environment: s.environment,
    timeline: { summary: { status: s.status, eventCount: s.eventCount, failureCount: s.failureCount, firstEventAt: s.firstEventAt, lastEventAt: s.lastEventAt,
      durationMs: s.durationMs, silentForMs: now - Date.parse(s.lastEventAt), sources: [...new Set(steps.map((x) => x.source))],
      lastStep: { name: last.name, source: last.source, at: last.occurredAt, errorMessage: last.errorMessage },
      firstFailure: ff ? { name: ff.name, source: ff.source, at: ff.occurredAt, errorMessage: ff.errorMessage } : null,
      slowestStep: steps.length > 1 ? { from: steps[0].name, to: steps[1].name, durationMs: steps[1].sincePreviousMs } : null }, steps },
    sequence: op.kind ? { sequenceId: "seq-1", name: "Venda", evaluation: { status: op.kind, steps: seqSteps, missingStep: s.missingStep, nextDeadline: null, lateSteps: [] } } : null,
    truncated: false };
}
function handleOperations(req, res, url, p, orgRole) {
  let m;
  if ((m = p.match(/^\/api\/organizations\/([^/]+)\/projects\/([^/]+)\/operations$/))) {
    let ops = seedOperations(m[2]).map((o) => o.summary);
    const q = url.searchParams;
    const st = q.get("status");
    if (st && !["ok", "failed"].includes(st)) return problem(res, 400, "status: use 'ok' ou 'failed'.");
    if (st === "failed") ops = ops.filter((o) => o.failureCount > 0);
    if (st === "ok") ops = ops.filter((o) => o.failureCount === 0);
    if (q.get("sequenceStatus")) ops = ops.filter((o) => o.sequenceStatus === q.get("sequenceStatus"));
    if (q.get("environment")) ops = ops.filter((o) => o.environment === q.get("environment"));
    if (q.get("correlationId")) ops = ops.filter((o) => o.correlationId === q.get("correlationId"));
    const start = q.get("cursor") ? Number(q.get("cursor")) : 0;
    const limit = Number(q.get("limit") ?? 50);
    const items = ops.slice(start, start + limit);
    send(res, 200, { items, nextCursor: start + limit < ops.length ? String(start + limit) : null });
    return true;
  }
  if ((m = p.match(/^\/api\/organizations\/([^/]+)\/projects\/([^/]+)\/operations\/([^/]+)$/))) {
    const op = seedOperations(m[2]).find((o) => o.summary.id === m[3]);
    if (op) send(res, 200, detailOf(op));
    else problem(res, 404, "Operação não encontrada.");
    return true;
  }
  if ((m = p.match(/^\/api\/organizations\/([^/]+)\/projects\/([^/]+)\/events\/([^/]+)$/))) {
    if (orgRole(m[1]) === "VIEWER") { problem(res, 403, "Sem permissão."); return true; }
    const step = seedOperations(m[2]).flatMap((o) => o.steps).find((x) => x.id === m[3]);
    if (!step) { problem(res, 404, "Evento não encontrado."); return true; }
    send(res, 200, { event: { id: step.id, eventId: step.eventId, name: step.name }, errorMessage: step.errorMessage,
      payload: { orderId: step.eventId, amount: 199.9, currency: "BRL", items: [{ sku: "TEN-42", qty: 1 }] }, metadata: { attempt: 1 }, lastDuplicateAt: null });
    return true;
  }
  return false;
}

// ---------------------------------------------------------------- sequências, alertas e preferências (F3)
const sequencesByProject = {};
const rulesByProject = {};
const alertsByProject = {};
const prefs = {}; // userId:orgId -> boolean
function handleF3(req, res, url, p, body, userId, orgRole) {
  let m;
  if ((m = p.match(/^\/api\/organizations\/([^/]+)\/notification-preferences$/))) {
    const k = `${userId}:${m[1]}`;
    if (req.method === "PUT") prefs[k] = body.emailAlerts;
    send(res, 200, { emailAlerts: prefs[k] ?? true });
    return true;
  }
  if ((m = p.match(/^\/api\/organizations\/([^/]+)\/projects\/([^/]+)\/sequences(?:\/([^/]+))?$/))) {
    const list = (sequencesByProject[m[2]] ??= []);
    const id = m[3];
    if (req.method === "GET" && !id) return send(res, 200, list), true;
    const found = id ? list.find((x) => x.id === id) : null;
    if (id && !found) return problem(res, 404, "Sequência não encontrada."), true;
    if (req.method === "GET") return send(res, 200, found), true;
    if (orgRole(m[1]) === "VIEWER") return problem(res, 403, "Sem permissão."), true;
    if (req.method === "DELETE") { list.splice(list.indexOf(found), 1); return send(res, 204), true; }
    if (!body.steps || body.steps.length < 2) return problem(res, 400, "Um ou mais campos são inválidos.", { steps: "size must be between 2 and 20" }), true;
    if (list.some((x) => x.name === body.name && x.id !== id)) return problem(res, 409, "Já existe uma sequência com esse nome neste projeto."), true;
    if (list.some((x) => x.triggerEvent === body.steps[0].event && x.id !== id)) return problem(res, 409, `Já existe uma sequência neste projeto que começa com '${body.steps[0].event}'.`), true;
    const now = new Date().toISOString();
    const view = { id: id ?? crypto.randomUUID(), name: body.name, enabled: body.enabled ?? true, triggerEvent: body.steps[0].event,
      steps: body.steps.map((st, i) => ({ position: i + 1, event: st.event, withinSeconds: i === 0 ? 0 : st.withinSeconds })),
      createdAt: found?.createdAt ?? now, updatedAt: now };
    if (found) list[list.indexOf(found)] = view; else list.push(view);
    send(res, found ? 200 : 201, view);
    return true;
  }
  if ((m = p.match(/^\/api\/organizations\/([^/]+)\/projects\/([^/]+)\/alert-rules(?:\/([^/]+))?$/))) {
    const list = (rulesByProject[m[2]] ??= []);
    const id = m[3];
    if (req.method === "GET") return send(res, 200, [...list].sort((a, b) => a.name.localeCompare(b.name))), true;
    if (orgRole(m[1]) === "VIEWER") return problem(res, 403, "Sem permissão."), true;
    const found = id ? list.find((x) => x.id === id) : null;
    if (id && !found) return problem(res, 404, "Regra de alerta não encontrada."), true;
    if (req.method === "DELETE") { list.splice(list.indexOf(found), 1); alertsByProject[m[2]] = (alertsByProject[m[2]] ?? []).filter((a) => a.ruleId !== id); return send(res, 204), true; }
    if (list.some((x) => x.name === body.name.trim() && x.id !== id)) return problem(res, 409, "Já existe uma regra de alerta com esse nome neste projeto."), true;
    const now = new Date().toISOString();
    const type = found?.type ?? body.type;
    const rule = { id: id ?? crypto.randomUUID(), name: body.name.trim(), type, threshold: type === "NO_EVENTS" ? 1 : (body.threshold ?? 1),
      windowMinutes: body.windowMinutes, enabled: body.enabled ?? true, createdAt: found?.createdAt ?? now, updatedAt: now };
    if (found) list[list.indexOf(found)] = rule; else {
      list.push(rule);
      // simula o job: uma regra de "operações paradas" já nasce com um alerta aberto e um resolvido no histórico
      if (type === "OPERATIONS_STALLED") {
        const a = (alertsByProject[m[2]] ??= []);
        a.push({ id: crypto.randomUUID(), ruleId: rule.id, ruleName: rule.name, type, status: "OPEN", title: "3 operações paradas em Loja Virtual nos últimos 30 minutos",
          details: { value: 3, windowMinutes: 30, sampleCorrelationIds: ["venda-1001", "venda-1006", "venda-1011"] }, openedAt: new Date(Date.now() - 600000).toISOString(),
          lastSeenAt: now, resolvedAt: null, occurrenceCount: 10 });
        a.push({ id: crypto.randomUUID(), ruleId: rule.id, ruleName: rule.name, type, status: "RESOLVED", title: "1 operação parada em Loja Virtual nos últimos 30 minutos",
          details: { value: 1 }, openedAt: new Date(Date.now() - 7200000).toISOString(), lastSeenAt: now, resolvedAt: new Date(Date.now() - 5400000).toISOString(), occurrenceCount: 30 });
      }
    }
    if (found && !rule.enabled) for (const a of alertsByProject[m[2]] ?? []) if (a.ruleId === id && a.status === "OPEN") { a.status = "RESOLVED"; a.resolvedAt = now; }
    send(res, found ? 200 : 201, rule);
    return true;
  }
  if ((m = p.match(/^\/api\/organizations\/([^/]+)\/projects\/([^/]+)\/alerts$/))) {
    const st = url.searchParams.get("status");
    let list = alertsByProject[m[2]] ?? [];
    if (st) list = list.filter((a) => a.status === st.toUpperCase());
    send(res, 200, list);
    return true;
  }
  return false;
}


// ---------------------------------------------------------------- integridade (F4)
const sourcesByProject = {};
const irulesByProject = {};
const runsByRule = {};
const divsByProject = {};
const members = [
  { userId: "u1", name: "Arthur Marques", email: "arthur@test.dev", role: "OWNER", joinedAt: new Date().toISOString() },
  { userId: "u-dev", name: "Joana Dev", email: "joana@test.dev", role: "DEVELOPER", joinedAt: new Date().toISOString() },
  { userId: "u-viewer", name: "Pedro Leitor", email: "pedro@test.dev", role: "VIEWER", joinedAt: new Date().toISOString() },
];
const OPEN = ["NEW", "INVESTIGATING", "ACKNOWLEDGED"];
function parseMultipart(raw, ct) {
  const boundary = ct.split("boundary=")[1];
  const out = {};
  for (const part of raw.split("--" + boundary)) {
    const nm = part.match(/name="([^"]+)"(?:; filename="([^"]+)")?/);
    if (!nm) continue;
    const value = part.split("\r\n\r\n").slice(1).join("\r\n\r\n").replace(/\r\n$/, "");
    out[nm[1]] = nm[2] ? { filename: nm[2], content: value } : value;
  }
  return out;
}
function detailOfDiv(d, role) {
  const hide = role === "VIEWER";
  return { divergence: { ...d.view, leftValue: hide ? null : d.view.leftValue, rightValue: hide ? null : d.view.rightValue, valuesHidden: hide },
    resolutionNote: d.resolutionNote, resolvedBy: d.resolvedBy, resolvedAt: d.resolvedAt, lastRunId: null, events: d.events };
}
function handleF4(req, res, url, p, body, raw, userId, orgRole) {
  let m;
  const me = members.find((x) => x.userId === userId) ?? { userId, name: "Arthur Marques" };
  const ev = (action, extra = {}) => ({ id: crypto.randomUUID(), action, actor: { id: userId, name: me.name }, fromStatus: null, toStatus: null, note: null, createdAt: new Date().toISOString(), ...extra });
  if ((m = p.match(/^\/api\/organizations\/([^/]+)\/members$/))) return send(res, 200, members), true;

  if ((m = p.match(/^\/api\/organizations\/([^/]+)\/projects\/([^/]+)\/data-sources(?:\/(csv|[^/]+))?(?:\/(test|preview))?$/))) {
    const list = (sourcesByProject[m[2]] ??= []);
    const role = orgRole(m[1]);
    const now = new Date().toISOString();
    if (req.method === "GET" && !m[3]) return send(res, 200, list), true;
    if (req.method === "POST" && m[3] === "csv") {
      if (role !== "OWNER" && role !== "ADMIN") return problem(res, 403, "Sem permissão."), true;
      const form = parseMultipart(raw, req.headers["content-type"]);
      const lines = form.file.content.trim().split(/\r?\n/);
      const sep = lines[0].includes(";") ? ";" : ",";
      const columns = lines[0].split(sep);
      const rows = lines.slice(1).map((l) => Object.fromEntries(l.split(sep).map((v, i) => [columns[i], v])));
      const src = { id: crypto.randomUUID(), name: form.name, type: "CSV", status: "READY", environment: { id: form.environmentId, name: "production" }, owner: null,
        postgres: null, csv: { fileName: form.file.filename, columns, rowCount: rows.length }, lastTestedAt: null, lastTestError: null, lastUsedAt: null, createdAt: now, updatedAt: now, rows };
      list.push(src);
      const view = omit(src, ["rows"]);
      return send(res, 201, view), true;
    }
    if (req.method === "POST" && !m[3]) {
      if (role !== "OWNER" && role !== "ADMIN") return problem(res, 403, "Sem permissão."), true;
      if (list.some((x) => x.name === body.name)) return problem(res, 409, "Já existe uma fonte de dados com esse nome neste projeto."), true;
      const src = { id: crypto.randomUUID(), name: body.name, type: "POSTGRESQL", status: "UNTESTED", environment: { id: body.environmentId, name: "production" }, owner: null,
        postgres: { host: body.host, port: body.port, database: body.database, username: body.username, sslMode: body.sslMode, passwordSet: true, passwordUpdatedAt: now },
        csv: null, lastTestedAt: null, lastTestError: null, lastUsedAt: null, createdAt: now, updatedAt: now };
      list.push(src);
      return send(res, 201, src), true;
    }
    const src = list.find((x) => x.id === m[3]);
    if (!src) return problem(res, 404, "Fonte de dados não encontrada."), true;
    if (m[4] === "test") {
      const ok = src.postgres.host !== "db.quebrado.com";
      src.status = ok ? "CONNECTED" : "FAILED"; src.lastTestedAt = now; src.lastTestError = ok ? null : "Não foi possível conectar em db.quebrado.com:5432. Confira host, porta e se o firewall libera conexões externas.";
      return send(res, 200, { ok, status: src.status, serverVersion: ok ? "17.2" : null, latencyMs: 38, tables: ok ? ["public.orders", "public.payments"] : [], error: src.lastTestError }), true;
    }
    if (m[4] === "preview") return send(res, 200, { columns: src.csv.columns, rows: src.rows.slice(0, 20), totalRows: src.rows.length }), true;
    if (req.method === "DELETE") {
      if ((irulesByProject[m[2]] ?? []).some((r) => r.left.source.id === src.id || r.right.source.id === src.id)) return problem(res, 409, "Esta fonte é usada por regras de integridade. Exclua ou altere as regras primeiro."), true;
      list.splice(list.indexOf(src), 1); return send(res, 204), true;
    }
  }

  if ((m = p.match(/^\/api\/organizations\/([^/]+)\/projects\/([^/]+)\/integrity-rules(?:\/([^/]+))?(?:\/(run|runs))?$/))) {
    const list = (irulesByProject[m[2]] ??= []);
    const sources = sourcesByProject[m[2]] ?? [];
    const role = orgRole(m[1]);
    if (req.method === "GET" && !m[3]) return send(res, 200, list), true;
    const found = m[3] ? list.find((x) => x.id === m[3]) : null;
    if (m[3] && !found) return problem(res, 404, "Regra de integridade não encontrada."), true;
    if (m[4] === "runs") return send(res, 200, (runsByRule[found.id] ?? []).slice(0, Number(url.searchParams.get("limit") ?? 20))), true;
    if (req.method === "GET") return send(res, 200, found), true;
    if (role !== "OWNER" && role !== "ADMIN") return problem(res, 403, "Sem permissão."), true;
    if (m[4] === "run") {
      const now = new Date();
      const run = { id: crypto.randomUUID(), ruleId: found.id, trigger: "MANUAL", status: "SUCCEEDED", leftSource: `${found.left.source.name} (CSV)`, rightSource: `${found.right.source.name} (CSV)`,
        startedAt: new Date(now - 420).toISOString(), finishedAt: now.toISOString(), durationMs: 420, leftRows: 3, rightRows: 2, analyzed: 3, valid: 0, skipped: 0,
        divergences: 3, newDivergences: 0, reappeared: 0, cleared: 0, truncated: false, error: null };
      const divs = (divsByProject[m[2]] ??= []);
      const seeds = [
        ["VALUE_MISMATCH", "1001", "total_amount ↔ valor_total", "199,90", "189,90", "Diferença de 10 em total_amount ↔ valor_total (tolerância 0.01).", "HIGH"],
        ["MISSING_IN_RIGHT", "1002", null, null, null, "Registro 1002 existe na fonte A e não foi encontrado na fonte B.", "HIGH"],
        ["STATUS_MISMATCH", "1003", "payment_status ↔ status_pagamento", "paid", "PENDENTE", "Status diferente em payment_status ↔ status_pagamento: esperado PAGO.", "HIGH"],
      ];
      for (const [type, key, field, a, b, msg, sev] of seeds) {
        const ex = divs.find((d) => d.view.ruleId === found.id && d.view.recordKey === key);
        if (ex) { ex.view.occurrenceCount++; ex.view.lastSeenAt = now.toISOString(); continue; }
        run.newDivergences++;
        divs.push({ view: { id: crypto.randomUUID(), ruleId: found.id, ruleName: found.name, type, severity: sev, recordKey: key, field, leftValue: a, rightValue: b, valuesHidden: false,
          message: msg, status: "NEW", assignee: null, stillPresent: true, firstSeenAt: now.toISOString(), lastSeenAt: now.toISOString(), clearedAt: null, occurrenceCount: 1 },
          resolutionNote: null, resolvedBy: null, resolvedAt: null,
          events: [{ id: crypto.randomUUID(), action: "DETECTED", actor: null, fromStatus: null, toStatus: "NEW", note: null, createdAt: now.toISOString() }] });
      }
      (runsByRule[found.id] ??= []).unshift(run);
      if (run.newDivergences > 0) {
        ingestIncidentSignal(m[2], { id: crypto.randomUUID(), kind: "DIVERGENCES", severity: "HIGH", occurredAt: now.toISOString(),
          title: `${run.newDivergences} registros novos que não batem em "${found.name}"`, alertId: null, alertType: null, integrityRuleId: found.id,
          integrityRuleName: found.name, divergenceCount: run.newDivergences, divergenceTypes: ["MISSING_IN_RIGHT", "STATUS_MISMATCH", "VALUE_MISMATCH"] });
      }
      found.lastRunAt = now.toISOString();
      return send(res, 200, run), true;
    }
    if (req.method === "DELETE") { list.splice(list.indexOf(found), 1); return send(res, 204), true; }
    const ls = sources.find((x) => x.id === body.left?.sourceId), rs = sources.find((x) => x.id === body.right?.sourceId);
    const errs = [];
    if (!ls) errs.push("Fonte A não encontrada neste projeto.");
    if (!rs) errs.push("Fonte B não encontrada neste projeto.");
    if (ls?.type === "CSV" && !ls.csv.columns.includes(body.key.left)) errs.push(`Fonte A (CSV) não tem a(s) coluna(s): ${body.key.left}.`);
    if (ls?.type === "POSTGRESQL" && !body.left.table) errs.push("Fonte A é PostgreSQL: informe a tabela no formato schema.tabela (ex.: public.orders).");
    if (errs.length) return problem(res, 400, errs.join(" ")), true;
    if (list.some((x) => x.name === body.name && x.id !== m[3])) return problem(res, 409, "Já existe uma regra de integridade com esse nome neste projeto."), true;
    const now = new Date().toISOString();
    const rule = { id: m[3] ?? crypto.randomUUID(), name: body.name, description: body.description ?? null,
      left: { source: { id: ls.id, name: ls.name, type: ls.type }, table: body.left.table ?? null },
      right: { source: { id: rs.id, name: rs.name, type: rs.type }, table: body.right.table ?? null },
      spec: { key: body.key, checks: body.checks, comparisons: body.comparisons.map((c) => ({ tolerance: null, toleranceMinutes: null, statusMap: null, ...c })), timeZone: body.timeZone },
      frequencyMinutes: body.frequencyMinutes, enabled: body.enabled, nextRunAt: body.enabled ? now : null, lastRunAt: found?.lastRunAt ?? null, createdAt: found?.createdAt ?? now, updatedAt: now };
    if (found) list[list.indexOf(found)] = rule; else list.push(rule);
    return send(res, found ? 200 : 201, rule), true;
  }

  if ((m = p.match(/^\/api\/organizations\/([^/]+)\/projects\/([^/]+)\/divergences(?:\/([^/]+))?(?:\/(status|assignee|severity|comments))?$/))) {
    const divs = (divsByProject[m[2]] ??= []);
    const role = orgRole(m[1]);
    if (m[3] === "summary") {
      const s = { byStatus: { NEW: 0, INVESTIGATING: 0, ACKNOWLEDGED: 0, RESOLVED: 0, IGNORED: 0 }, open: 0, openBySeverity: { LOW: 0, MEDIUM: 0, HIGH: 0, CRITICAL: 0 }, openUnassigned: 0, openStillPresent: 0 };
      for (const d of divs) { s.byStatus[d.view.status]++; if (OPEN.includes(d.view.status)) { s.open++; s.openBySeverity[d.view.severity]++; if (!d.view.assignee) s.openUnassigned++; if (d.view.stillPresent) s.openStillPresent++; } }
      return send(res, 200, s), true;
    }
    if (!m[3]) {
      const q = url.searchParams;
      let items = divs.map((d) => detailOfDiv(d, role).divergence);
      const st = q.get("status")?.split(","), sv = q.get("severity")?.split(",");
      if (st) items = items.filter((d) => st.includes(d.status));
      if (sv) items = items.filter((d) => sv.includes(d.severity));
      if (q.get("assignee") === "me") items = items.filter((d) => d.assignee?.id === userId);
      if (q.get("assignee") === "none") items = items.filter((d) => !d.assignee);
      if (q.get("ruleId")) items = items.filter((d) => d.ruleId === q.get("ruleId"));
      if (q.get("recordKey")) items = items.filter((d) => d.recordKey === q.get("recordKey"));
      return send(res, 200, { items, nextCursor: null }), true;
    }
    const d = divs.find((x) => x.view.id === m[3]);
    if (!d) return problem(res, 404, "Divergência não encontrada."), true;
    if (req.method === "GET") return send(res, 200, detailOfDiv(d, role)), true;
    if (role === "VIEWER") return problem(res, 403, "Sem permissão."), true;
    if (m[4] === "status") {
      if (d.view.status === body.status) return problem(res, 400, `A divergência já está com o status ${body.status}.`), true;
      if (["RESOLVED", "IGNORED"].includes(body.status) && (body.note ?? "").length < 10) return problem(res, 400, "Escreva uma justificativa de pelo menos 10 caracteres."), true;
      d.events.push(ev("STATUS_CHANGED", { fromStatus: d.view.status, toStatus: body.status, note: body.note ?? null }));
      d.view.status = body.status;
      const closing = ["RESOLVED", "IGNORED"].includes(body.status);
      d.resolutionNote = closing ? body.note : null; d.resolvedAt = closing ? new Date().toISOString() : null; d.resolvedBy = closing ? { id: userId, name: me.name } : null;
    }
    if (m[4] === "assignee") {
      const target = members.find((x) => x.userId === body.userId);
      d.view.assignee = target ? { id: target.userId, name: target.name } : null;
      d.events.push(ev(target ? "ASSIGNED" : "UNASSIGNED", { note: target?.name ?? null }));
    }
    if (m[4] === "severity") { d.events.push(ev("SEVERITY_CHANGED", { note: `${d.view.severity} → ${body.severity}` })); d.view.severity = body.severity; }
    if (m[4] === "comments") d.events.push(ev("COMMENTED", { note: body.note }));
    return send(res, m[4] === "comments" ? 201 : 200, detailOfDiv(d, role)), true;
  }
  return false;
}




// ---------------------------------------------------------------- conta (4.5b/c)
const outbox = []; // e-mails "enviados": { userId, to, purpose, token, at }
const accountTokens = []; // { token, userId, purpose, expiresAt, used }
function issueAccountToken(u, purpose) {
  accountTokens.filter((t) => t.userId === u.id && t.purpose === purpose).forEach((t) => (t.used = true)); // o novo invalida os antigos
  const token = crypto.randomBytes(24).toString("base64url");
  accountTokens.push({ token, userId: u.id, purpose, used: false, expiresAt: Date.now() + (purpose === "PASSWORD_RESET" ? 30 * 60_000 : 86400_000) });
  outbox.push({ userId: u.id, to: u.email, purpose, token, at: Date.now() });
}
function consumeAccountToken(token, purpose) {
  const t = accountTokens.find((x) => x.token === token && x.purpose === purpose && !x.used && x.expiresAt > Date.now());
  if (t) t.used = true;
  return t;
}
const sessionsByUser = {};
function sessionsFor(userId) {
  return (sessionsByUser[userId] ??= [
    { id: "s-phone", userAgent: "Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Mobile/15E148 Safari/604.1", ipAddress: "177.10.20.30", createdAt: new Date(Date.now() - 5 * 86400_000).toISOString(), lastUsedAt: new Date(Date.now() - 3 * 3600_000).toISOString(), expiresAt: new Date(Date.now() + 25 * 86400_000).toISOString(), current: false },
    { id: "s-office", userAgent: "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36 Edg/131.0.0.0", ipAddress: "200.150.1.2", createdAt: new Date(Date.now() - 12 * 86400_000).toISOString(), lastUsedAt: new Date(Date.now() - 26 * 3600_000).toISOString(), expiresAt: new Date(Date.now() + 18 * 86400_000).toISOString(), current: false },
  ]);
}
function handleAccount(req, res, p, userId) {
  let m;
  if (req.method === "GET" && p === "/api/me/sessions") {
    const current = { id: "s-current", userAgent: req.headers["user-agent"] ?? null, ipAddress: "127.0.0.1", createdAt: new Date(Date.now() - 600_000).toISOString(), lastUsedAt: new Date().toISOString(), expiresAt: new Date(Date.now() + 30 * 86400_000).toISOString(), current: true };
    return send(res, 200, [current, ...sessionsFor(userId)]), true;
  }
  if (req.method === "DELETE" && (m = p.match(/^\/api\/me\/sessions\/([^/]+)$/))) {
    const list = sessionsFor(userId);
    const i = list.findIndex((x) => x.id === m[1]);
    if (i < 0) return problem(res, 404, "Sessão não encontrada."), true;
    list.splice(i, 1);
    return send(res, 204), true;
  }
  if (req.method === "POST" && p === "/api/me/email-verification") {
    const u = users.find((x) => x.id === userId);
    if (u.emailVerified) return problem(res, 409, "Seu e-mail já está confirmado."), true;
    if (outbox.filter((x) => x.userId === u.id && x.purpose === "EMAIL_VERIFICATION" && Date.now() - x.at < 3600_000).length >= 3)
      return problem(res, 409, "Já mandamos 3 e-mails de confirmação na última hora. Confira a caixa de entrada e o spam, ou tente de novo mais tarde."), true;
    issueAccountToken(u, "EMAIL_VERIFICATION");
    return send(res, 202), true;
  }
  return false;
}

// ---------------------------------------------------------------- equipe (4.5a)
const invitations = []; // { id, orgId, email, role, token, createdAt, expiresAt, status }
const LEVEL = { VIEWER: 1, DEVELOPER: 2, ADMIN: 3, OWNER: 4 };
function handleTeam(req, res, p, body, userId, orgRole) {
  let m;
  if ((m = p.match(/^\/api\/organizations\/([^/]+)\/members(?:\/([^/]+))?$/))) {
    const role = orgRole(m[1]);
    if (!role) return problem(res, 404, "Organização não encontrada."), true;
    if (req.method === "GET" && !m[2]) return send(res, 200, members), true;
    const target = members.find((x) => x.userId === m[2]);
    if (!target) return problem(res, 404, "Membro não encontrado."), true;
    const leaving = req.method === "DELETE" && m[2] === userId;
    if (!leaving && (LEVEL[role] < LEVEL.ADMIN || LEVEL[role] < LEVEL[target.role]))
      return problem(res, 403, `Seu papel (${role}) não permite alterar um ${target.role}.`), true;
    const owners = members.filter((x) => x.role === "OWNER").length;
    const losesOwner = target.role === "OWNER" && (req.method === "DELETE" || body.role !== "OWNER");
    if (losesOwner && owners <= 1)
      return problem(res, 409, "A organização precisa ter pelo menos um OWNER. Promova outro membro a OWNER antes de fazer esta alteração."), true;
    if (req.method === "PATCH") {
      if (LEVEL[role] < LEVEL[body.role]) return problem(res, 403, "Você não pode conceder um papel acima do seu."), true;
      target.role = body.role;
      return send(res, 200, target), true;
    }
    members.splice(members.indexOf(target), 1);
    return send(res, 204), true;
  }
  if ((m = p.match(/^\/api\/organizations\/([^/]+)\/invitations(?:\/([^/]+))?$/))) {
    const role = orgRole(m[1]);
    if (!role) return problem(res, 404, "Organização não encontrada."), true;
    if (LEVEL[role] < LEVEL.ADMIN) return problem(res, 403, "É necessário ser pelo menos ADMIN."), true;
    const open = () => invitations.filter((x) => x.orgId === m[1] && x.status === "open");
    const view = ({ id, email, role: r, createdAt, expiresAt }) => ({ id, email, role: r, createdAt, expiresAt });
    if (req.method === "GET") return send(res, 200, open().map(view).reverse()), true;
    if (req.method === "DELETE") {
      const inv = open().find((x) => x.id === m[2]);
      if (!inv) return problem(res, 404, "Convite não encontrado."), true;
      inv.status = "revoked";
      return send(res, 204), true;
    }
    const email = String(body.email ?? "").toLowerCase();
    if (members.some((x) => x.email === email)) return problem(res, 409, "Este e-mail já participa da organização."), true;
    if (LEVEL[role] < LEVEL[body.role]) return problem(res, 403, "Você não pode conceder um papel acima do seu."), true;
    open().filter((x) => x.email === email).forEach((x) => (x.status = "revoked")); // novo convite substitui o antigo
    const now = Date.now();
    const inv = { id: crypto.randomUUID(), orgId: m[1], email, role: body.role, token: crypto.randomUUID().replaceAll("-", ""),
      createdAt: new Date(now).toISOString(), expiresAt: new Date(now + 7 * 86400_000).toISOString(), status: "open" };
    invitations.push(inv);
    return send(res, 201, { invitation: view(inv), token: inv.token }), true;
  }
  if (req.method === "POST" && p === "/api/invitations/accept") {
    const inv = invitations.find((x) => x.token === body.token && x.status === "open");
    if (!inv) return problem(res, 404, "Convite inválido, expirado ou já utilizado."), true;
    const user = users.find((u) => u.id === userId);
    if (user.email !== inv.email) return problem(res, 403, "Este convite foi enviado para outro e-mail. Entre com a conta do e-mail convidado para aceitá-lo."), true;
    if (members.some((x) => x.userId === userId)) return problem(res, 409, "Você já participa desta organização."), true;
    inv.status = "accepted";
    members.push({ userId, name: user.name, email: user.email, role: inv.role, joinedAt: new Date().toISOString() });
    const org = orgs.find((o) => o.id === inv.orgId);
    return send(res, 200, { id: org.id, name: org.name, slug: org.slug, role: inv.role }), true;
  }
  return false;
}

// ---------------------------------------------------------------- auditoria (4.4)
const AUDIT_TEMPLATES = [
  ["member.role_changed", "user", "Joana Dev", { from: "VIEWER", to: "DEVELOPER" }, false],
  ["api_key.created", "api_key", "backend-producao", { name: "backend-producao", prefix: "dg_live_ab12" }, true],
  ["incident.status_changed", "incident", "INC-3", { from: "OPEN", to: "INVESTIGATING" }, true],
  ["data_source.tested", "data_source", "ERP (CSV)", { name: "ERP (CSV)", ok: false, latencyMs: 812 }, true],
  ["invitation.created", "invitation", null, { email: "carla@cliente.com", role: "VIEWER" }, false],
  ["divergence.status_changed", "divergence", "1002", { from: "NEW", to: "RESOLVED" }, true],
  ["sequence.updated", "sequence", "Venda", { name: "Venda", trigger: "order.created" }, true],
  ["project.updated", "project", "Loja Virtual", { name: { from: "Loja", to: "Loja Virtual" } }, true],
  ["api_key.revoked", "api_key", null, { prefix: "dg_live_zz99" }, true],
  ["custom.something_new", null, null, {}, false],
];
const auditByOrg = {};
function auditFor(orgId) {
  if (!auditByOrg[orgId]) {
    const base = Date.now();
    auditByOrg[orgId] = Array.from({ length: 57 }, (_, i) => {
      const [action, targetType, targetLabel, details, inProject] = AUDIT_TEMPLATES[i % AUDIT_TEMPLATES.length];
      const actor = i % 4 === 3 ? members[1] : i % 9 === 8 ? null : members[0];
      return { id: `audit-${String(i).padStart(3, "0")}`, at: new Date(base - i * 47 * 60_000).toISOString(), action,
        category: action.split(".")[0], actor: actor && { id: actor.userId, name: actor.name, email: actor.email },
        targetType, targetId: targetType ? crypto.randomUUID() : null, targetLabel, inProject, details,
        ipAddress: actor ? "187.45.12.9" : null };
    });
  }
  return auditByOrg[orgId];
}
function handleAudit(req, res, url, p, orgRole) {
  const m = p.match(/^\/api\/organizations\/([^/]+)\/audit-logs$/);
  if (!m) return false;
  const role = orgRole(m[1]);
  if (!role) return problem(res, 404, "Organização não encontrada."), true;
  if (role !== "OWNER" && role !== "ADMIN") return problem(res, 403, "É necessário ser pelo menos ADMIN."), true;
  const q = url.searchParams;
  let items = auditFor(m[1]);
  const cats = (q.get("category") ?? "").split(",").filter(Boolean);
  const known = ["project", "environment", "api_key", "sequence", "alert_rule", "data_source", "integrity_rule", "divergence", "incident", "member", "invitation", "user"];
  if (cats.some((c) => !known.includes(c))) return problem(res, 400, "Categoria desconhecida."), true;
  if (cats.length) items = items.filter((x) => cats.includes(x.category));
  if (q.get("actor")) items = items.filter((x) => x.actor?.id === q.get("actor"));
  const start = Number(q.get("cursor") ?? 0);
  const limit = Number(q.get("limit") ?? 50);
  const project = projects[m[1]]?.[0];
  const page = items.slice(start, start + limit).map(({ inProject, ...x }) => ({ ...x, project: inProject && project ? { id: project.id, name: project.name } : null }));
  return send(res, 200, { items: page, nextCursor: start + limit < items.length ? String(start + limit) : null }), true;
}

// ---------------------------------------------------------------- incidentes (F5)
const incidentsByProject = {};
const incidentSeq = {};
const ACTIVE_INC = ["OPEN", "INVESTIGATING", "MITIGATED"];
function ingestIncidentSignal(projectId, signal) {
  const list = (incidentsByProject[projectId] ??= []);
  const now = new Date();
  const active = list.filter((i) => ACTIVE_INC.includes(i.status)).sort((a, b) => b.lastSignalAt.localeCompare(a.lastSignalAt))[0];
  const sys = (action, note, extra = {}) => ({ id: crypto.randomUUID(), action, actor: null, fromStatus: null, toStatus: null, note, createdAt: new Date().toISOString(), ...extra });
  if (active && now - new Date(active.lastSignalAt) <= 60 * 60 * 1000) {
    active.signals.push(signal); active.signalCount++; active.lastSignalAt = now.toISOString();
    active.events.push(sys("SIGNAL_ATTACHED", signal.title));
    return;
  }
  const number = (incidentSeq[projectId] = (incidentSeq[projectId] ?? 0) + 1);
  list.push({ id: crypto.randomUUID(), number, key: `INC-${number}`, title: signal.title, status: "OPEN", severity: signal.severity, severityLocked: false,
    assignee: null, openedAt: now.toISOString(), lastSignalAt: now.toISOString(), signalCount: 1, resolvedAt: null, acknowledgedAt: null, mitigatedAt: null,
    resolvedBy: null, rootCause: null, resolutionSummary: null, signals: [signal], events: [sys("OPENED", signal.title, { toStatus: "OPEN" })] });
}
function incidentActiveSignals(projectId, inc) {
  const divs = divsByProject[projectId] ?? [];
  return inc.signals.map((s) => ({ ...s, active: divs.some((d) => d.view.ruleId === s.integrityRuleId && d.view.stillPresent && ["NEW", "INVESTIGATING", "ACKNOWLEDGED"].includes(d.view.status)) }));
}
function incidentView(projectId, inc) {
  const signals = incidentActiveSignals(projectId, inc);
  const view = omit(inc, ["signals", "events", "severityLocked", "acknowledgedAt", "mitigatedAt", "resolvedBy", "rootCause", "resolutionSummary"]);
  return { ...view, activeSignals: signals.filter((s) => s.active).length };
}
function incidentDetail(projectId, inc) {
  const signals = incidentActiveSignals(projectId, inc);
  const types = new Set(signals.flatMap((s) => s.divergenceTypes));
  const hypotheses = [];
  const evidence = signals.map((s) => ({ signalId: s.id, title: s.title, active: s.active }));
  if (types.has("MISSING_IN_RIGHT")) hypotheses.push({ code: "SILENT_SYNC_FAILURE", title: "Sincronização com falha silenciosa", confidence: "MEDIUM",
    explanation: "Registros não chegaram ao destino, mas o fluxo de eventos parece normal.", evidence,
    checks: ["O job de exportação/sincronização rodou no último horário?", "Os registros ausentes têm algo em comum?"] });
  if (types.has("VALUE_MISMATCH") || types.has("STATUS_MISMATCH")) hypotheses.push({ code: "BUSINESS_RULE_MISMATCH", title: "Regra de cálculo ou de mapeamento diferente entre os sistemas", confidence: "MEDIUM",
    explanation: "Os dois lados têm o registro, mas discordam no conteúdo.", evidence, checks: ["A diferença é sempre a mesma?"] });
  const changes = recentChangesFor(projectId, inc).filter((c) => c.minutesBeforeFirstSignal <= 360);
  if (changes.length > 0) {
    const top = [...changes].sort((a, b) => b.riskScore - a.riskScore)[0];
    hypotheses.unshift({ code: "RECENT_CHANGE", title: "Mudança publicada pouco antes do problema",
      confidence: top.riskLevel === "HIGH" || top.riskLevel === "CRITICAL" ? "HIGH" : top.riskLevel === "MEDIUM" ? "MEDIUM" : "LOW",
      explanation: `O PR #${top.number} ("${top.title}") foi integrado ${top.minutesBeforeFirstSignal} min antes do primeiro sinal.`,
      evidence: evidence.slice(0, 1), checks: ["O deploy desse PR aconteceu logo antes do primeiro sinal?"] });
  }
  const observations = [`Primeiro sintoma: ${signals[0].title}.`];
  if (signals.every((s) => !s.active)) observations.push("Todos os sinais pararam. Se a causa foi entendida, o problema pode ser encerrado.");
  return { incident: incidentView(projectId, inc), severityLocked: inc.severityLocked, acknowledgedAt: inc.acknowledgedAt, mitigatedAt: inc.mitigatedAt,
    resolvedBy: inc.resolvedBy, rootCause: inc.rootCause, resolutionSummary: inc.resolutionSummary, diagnosis: { hypotheses, observations }, signals, events: inc.events,
    recentChanges: recentChangesFor(projectId, inc) };
}
// ---------------------------------------------------------------- Fase 4: GitHub e Pull Requests
const githubByProject = {};
const prsByProject = {};
function riskOf(pr) {
  const lines = pr.additions + pr.deletions;
  const factors = [];
  if (lines > 400) factors.push({ code: "SIZE_LARGE", title: "Mudança grande", detail: `${lines} linhas alteradas.`, points: 15 });
  const files = pr.files ?? null;
  if (files === null) factors.push({ code: "FILES_UNKNOWN", title: "Arquivos não analisados", detail: "Sem token de leitura do GitHub, só os totais do PR entram na conta.", points: 0 });
  else {
    if (files.some((f) => /migration|\.sql$/.test(f.path))) factors.push({ code: "DATABASE_MIGRATION", title: "Altera o esquema do banco", detail: "Migrations são difíceis de desfazer.", points: 20 });
    if (files.some((f) => /auth|payment/i.test(f.path))) factors.push({ code: "SENSITIVE_AREA", title: "Mexe em área sensível", detail: "Autenticação ou pagamento.", points: 15 });
    if (!files.some((f) => /test/i.test(f.path))) factors.push({ code: "NO_TESTS", title: "Nenhum teste alterado", detail: "O código mudou e nenhum teste acompanhou.", points: 10 });
  }
  const score = Math.min(100, factors.reduce((a, f) => a + f.points, 0));
  const level = score >= 70 ? "CRITICAL" : score >= 45 ? "HIGH" : score >= 20 ? "MEDIUM" : "LOW";
  return { score, level, factors: factors.sort((a, b) => b.points - a.points) };
}
function prView(pr) {
  return omit(pr, ["files", "factors", "headSha", "analyzedAt"]);
}
function upsertPr(projectId, data) {
  const list = (prsByProject[projectId] ??= []);
  const repository = githubByProject[projectId]?.repository ?? "loja/checkout";
  let pr = list.find((x) => x.number === data.number);
  const now = new Date().toISOString();
  if (!pr) { pr = { id: crypto.randomUUID(), repository, openedAt: now, mergedAt: null, closedAt: null, draft: false, author: "arthur", baseBranch: "main", headBranch: "feature/x", url: `https://github.com/${repository}/pull/${data.number}` }; list.push(pr); }
  Object.assign(pr, { additions: 0, deletions: 0, changedFiles: 0, state: "OPEN", headSha: "abc1234", ...data, analyzedAt: now });
  if (data.mergedAt) pr.state = "MERGED";
  const risk = riskOf(pr);
  pr.riskScore = risk.score; pr.riskLevel = risk.level; pr.factors = risk.factors;
  return pr;
}
function recentChangesFor(projectId, inc) {
  const first = new Date(inc.signals.map((s) => s.occurredAt).sort()[0] ?? inc.openedAt);
  return (prsByProject[projectId] ?? [])
    .filter((pr) => pr.mergedAt && new Date(pr.mergedAt) <= first && first - new Date(pr.mergedAt) <= 24 * 3600_000)
    .sort((a, b) => b.mergedAt.localeCompare(a.mergedAt))
    .map((pr) => ({ id: pr.id, number: pr.number, title: pr.title, url: pr.url, author: pr.author, riskLevel: pr.riskLevel, riskScore: pr.riskScore,
      mergedAt: pr.mergedAt, minutesBeforeFirstSignal: Math.floor((first - new Date(pr.mergedAt)) / 60000) }));
}
function handleChanges(req, res, url, p, body, orgRole) {
  let m;
  if ((m = p.match(/^\/api\/organizations\/([^/]+)\/projects\/([^/]+)\/github(\/rotate-secret)?$/))) {
    const role = orgRole(m[1]);
    const rank = { VIEWER: 0, DEVELOPER: 1, ADMIN: 2, OWNER: 3 }[role] ?? -1;
    if (rank < 1) return problem(res, 403, "Permissão insuficiente."), true;
    const webhookUrl = `http://localhost:8090/api/integrations/github/webhook/${m[2]}`;
    const view = (g) => g ? { configured: true, repository: g.repository, webhookUrl, hasAccessToken: !!g.token, lastDeliveryAt: g.lastDeliveryAt ?? null, lastDeliveryStatus: g.lastDeliveryStatus ?? null, createdAt: g.createdAt }
      : { configured: false, repository: null, webhookUrl, hasAccessToken: false, lastDeliveryAt: null, lastDeliveryStatus: null, createdAt: null };
    const current = githubByProject[m[2]];
    if (req.method === "GET") return send(res, 200, view(current)), true;
    if (rank < 2) return problem(res, 403, "Somente administradores configuram a integração."), true;
    if (m[3]) {
      if (!current) return problem(res, 404, "Este projeto não tem integração com o GitHub."), true;
      return send(res, 200, { integration: view(current), webhookSecret: crypto.randomBytes(24).toString("hex") }), true;
    }
    if (req.method === "DELETE") { delete githubByProject[m[2]]; return send(res, 204), true; }
    if (!/^[A-Za-z0-9_.-]+\/[A-Za-z0-9_.-]+$/.test(body.repository ?? "")) return problem(res, 400, "repository: use o formato dono/repositorio"), true;
    if (!current) {
      githubByProject[m[2]] = { repository: body.repository, token: body.accessToken || null, createdAt: new Date().toISOString() };
      return send(res, 200, { integration: view(githubByProject[m[2]]), webhookSecret: crypto.randomBytes(24).toString("hex") }), true;
    }
    current.repository = body.repository;
    if (body.accessToken !== null && body.accessToken !== undefined) current.token = body.accessToken || null;
    return send(res, 200, { integration: view(current), webhookSecret: null }), true;
  }
  if ((m = p.match(/^\/api\/organizations\/([^/]+)\/projects\/([^/]+)\/pull-requests(?:\/([^/]+))?$/))) {
    const list = prsByProject[m[2]] ?? [];
    if (m[3]) {
      const pr = list.find((x) => x.id === m[3]);
      if (!pr) return problem(res, 404, "Pull request não encontrado."), true;
      return send(res, 200, { pullRequest: prView(pr), headSha: pr.headSha, factors: pr.factors, files: pr.files ?? null, analyzedAt: pr.analyzedAt }), true;
    }
    const state = url.searchParams.get("state");
    const risk = url.searchParams.get("risk")?.split(",");
    const items = list.filter((x) => (!state || x.state === state) && (!risk || risk.includes(x.riskLevel)))
      .sort((a, b) => b.openedAt.localeCompare(a.openedAt)).map(prView);
    return send(res, 200, { items, nextCursor: null }), true;
  }
  return false;
}

function handleF5(req, res, url, p, body, userId, orgRole) {
  const m = p.match(/^\/api\/organizations\/([^/]+)\/projects\/([^/]+)\/incidents(?:\/([^/]+))?(?:\/(status|assignee|severity|comments))?$/);
  if (!m) return false;
  const list = (incidentsByProject[m[2]] ??= []);
  const role = orgRole(m[1]);
  const me = members.find((x) => x.userId === userId) ?? { userId, name: "Arthur Marques" };
  if (m[3] === "summary") {
    const s = { byStatus: { OPEN: 0, INVESTIGATING: 0, MITIGATED: 0, RESOLVED: 0 }, active: 0, activeBySeverity: { LOW: 0, MEDIUM: 0, HIGH: 0, CRITICAL: 0 },
      activeUnassigned: 0, meanMinutesToAcknowledge: null, meanMinutesToResolve: null, resolvedLast30Days: 0 };
    const acks = [], ress = [];
    for (const i of list) {
      s.byStatus[i.status]++;
      if (i.status !== "RESOLVED") { s.active++; s.activeBySeverity[i.severity]++; if (!i.assignee) s.activeUnassigned++; }
      if (i.acknowledgedAt) acks.push((new Date(i.acknowledgedAt) - new Date(i.openedAt)) / 60000);
      if (i.resolvedAt) ress.push((new Date(i.resolvedAt) - new Date(i.openedAt)) / 60000);
    }
    const avg = (a) => (a.length ? Math.round((a.reduce((x, y) => x + y, 0) / a.length) * 10) / 10 : null);
    s.meanMinutesToAcknowledge = avg(acks); s.meanMinutesToResolve = avg(ress); s.resolvedLast30Days = ress.length;
    return send(res, 200, s), true;
  }
  if (!m[3]) {
    const q = url.searchParams;
    let items = [...list].sort((a, b) => b.openedAt.localeCompare(a.openedAt));
    const st = q.get("status")?.split(","), sv = q.get("severity")?.split(",");
    if (st) items = items.filter((i) => st.includes(i.status));
    if (sv) items = items.filter((i) => sv.includes(i.severity));
    if (q.get("assignee") === "me") items = items.filter((i) => i.assignee?.id === userId);
    if (q.get("assignee") === "none") items = items.filter((i) => !i.assignee);
    return send(res, 200, { items: items.map((i) => incidentView(m[2], i)), nextCursor: null }), true;
  }
  const inc = list.find((i) => i.id === m[3]);
  if (!inc) return problem(res, 404, "Incidente não encontrado."), true;
  if (req.method === "GET") return send(res, 200, incidentDetail(m[2], inc)), true;
  if (role === "VIEWER") return problem(res, 403, "Sem permissão."), true;
  const ev = (action, extra = {}) => inc.events.push({ id: crypto.randomUUID(), action, actor: { id: userId, name: me.name }, fromStatus: null, toStatus: null, note: null, createdAt: new Date().toISOString(), ...extra });
  const now = new Date().toISOString();
  if (m[4] === "status") {
    if (inc.status === body.status) return problem(res, 400, `O incidente já está com o status ${body.status}.`), true;
    if (body.status === "RESOLVED" && ((body.rootCause ?? "").length < 10 || (body.resolutionSummary ?? "").length < 10))
      return problem(res, 400, "Para resolver, descreva a causa raiz e o que foi feito (pelo menos 10 caracteres cada)."), true;
    ev("STATUS_CHANGED", { fromStatus: inc.status, toStatus: body.status, note: body.status === "RESOLVED" ? body.resolutionSummary : body.note ?? null });
    inc.status = body.status;
    if (body.status !== "OPEN") inc.acknowledgedAt ??= now;
    if (body.status === "MITIGATED") inc.mitigatedAt ??= now;
    const resolving = body.status === "RESOLVED";
    inc.resolvedAt = resolving ? now : null; inc.resolvedBy = resolving ? { id: userId, name: me.name } : null;
    if (resolving) { inc.rootCause = body.rootCause; inc.resolutionSummary = body.resolutionSummary; }
  }
  if (m[4] === "assignee") {
    const target = members.find((x) => x.userId === body.userId);
    inc.assignee = target ? { id: target.userId, name: target.name } : null;
    ev(target ? "ASSIGNED" : "UNASSIGNED", { note: target?.name ?? null });
  }
  if (m[4] === "severity") { ev("SEVERITY_CHANGED", { note: `${inc.severity} → ${body.severity}` }); inc.severity = body.severity; inc.severityLocked = true; }
  if (m[4] === "comments") ev("COMMENTED", { note: body.note });
  return send(res, m[4] === "comments" ? 201 : 200, incidentDetail(m[2], inc)), true;
}

http.createServer(async (req, res) => {
  const chunks = [];
  for await (const c of req) chunks.push(c);
  const raw = Buffer.concat(chunks).toString("utf8");
  let body = {};
  try { body = raw ? JSON.parse(raw) : {}; } catch { body = {}; } // multipart (CSV) não é JSON
  const url = new URL(req.url, "http://x");
  const p = url.pathname;
  log.push(`${req.method} ${p}`);
  if (p === "/__log") return send(res, 200, log);

  if (req.method === "POST" && p === "/api/auth/login") {
    const u = users.find((x) => x.email === body.email && x.password === body.password);
    return u ? send(res, 200, issue(u.id)) : problem(res, 401, "E-mail ou senha inválidos.");
  }
  if (req.method === "POST" && p === "/api/auth/register") {
    if (users.some((x) => x.email === body.email)) return problem(res, 409, "E-mail em uso.");
    const u = { id: "u" + (users.length + 1), ...body };
    users.push(u);
    return send(res, 201, issue(u.id));
  }
  if (req.method === "POST" && p === "/api/auth/refresh") {
    const r = refreshTokens.get(body.refreshToken);
    if (!r || r.usedAt) return problem(res, 401, "Refresh inválido.");
    r.usedAt = Date.now();
    await new Promise((ok) => setTimeout(ok, 150)); // simula latência: aumenta a chance de corrida
    return send(res, 200, issue(r.userId));
  }

  // ---------------------------------------------------------------- conta (4.5c), rotas públicas
  let planHook;
  if (req.method === "POST" && (planHook = p.match(/^\/__plan\/([^/]+)$/))) {
    planByOrg[planHook[1]] = body.plan;
    return send(res, 204);
  }
  if (req.method === "GET" && p === "/__outbox") return send(res, 200, outbox); // só no simulador: o "Mailpit" dos testes
  // Só no simulador: "chegou um webhook de PR" e "abriu um incidente agora", sem passar pela assinatura nem pelos jobs.
  let hook;
  if (req.method === "POST" && (hook = p.match(/^\/__github\/([^/]+)\/pull-requests$/))) {
    const pr = upsertPr(hook[1], body);
    if (githubByProject[hook[1]]) Object.assign(githubByProject[hook[1]], { lastDeliveryAt: new Date().toISOString(), lastDeliveryStatus: "pull_request.opened" });
    return send(res, 200, prView(pr));
  }
  if (req.method === "POST" && (hook = p.match(/^\/__incidents\/([^/]+)$/))) {
    ingestIncidentSignal(hook[1], { id: crypto.randomUUID(), kind: "ALERT", severity: "HIGH", title: body.title ?? "Pico de falhas", occurredAt: new Date().toISOString(),
      active: true, alertId: crypto.randomUUID(), alertType: "FAILURE_SPIKE", integrityRuleId: null, integrityRuleName: null, divergenceCount: null, divergenceTypes: [] });
    return send(res, 201);
  }
  if (req.method === "POST" && p === "/api/auth/password/forgot") {
    const u = users.find((x) => x.email === String(body.email ?? "").toLowerCase());
    if (u && outbox.filter((m) => m.userId === u.id && m.purpose === "PASSWORD_RESET" && Date.now() - m.at < 3600_000).length < 3) issueAccountToken(u, "PASSWORD_RESET");
    return send(res, 202);
  }
  if (req.method === "POST" && p === "/api/auth/password/reset") {
    if (String(body.password ?? "").length < 8) return problem(res, 400, "Um ou mais campos são inválidos.");
    const t = consumeAccountToken(body.token, "PASSWORD_RESET");
    if (!t) return problem(res, 400, "Este link de redefinição não vale mais: ele venceu, já foi usado ou foi substituído por um pedido mais novo. Peça outro em \"Esqueci minha senha\".");
    const u = users.find((x) => x.id === t.userId);
    u.password = body.password; u.emailVerified = true; u.revokedBefore = Date.now();
    for (const r of refreshTokens.values()) if (r.userId === u.id) r.usedAt = Date.now();
    return send(res, 204);
  }
  if (req.method === "POST" && p === "/api/auth/email/verify") {
    const t = consumeAccountToken(body.token, "EMAIL_VERIFICATION");
    if (!t) return problem(res, 400, "Este link de confirmação não vale mais: ele venceu, já foi usado ou um link mais novo foi enviado. Entre na sua conta e peça outro em \"Minha conta\".");
    users.find((x) => x.id === t.userId).emailVerified = true;
    return send(res, 204);
  }
  const userId = auth(req);
  if (!userId) return problem(res, 401, "Não autenticado.");
  const user = users.find((u) => u.id === userId);
  if (!user) return problem(res, 401, "Não autenticado."); // conta excluída com token ainda válido

  if (req.method === "POST" && p === "/api/auth/logout") return send(res, 204);
  if (req.method === "GET" && p === "/api/me/export") {
    return send(res, 200, { exportedAt: new Date().toISOString(), user: { id: user.id, name: user.name, email: user.email },
      organizations: orgs.map((o) => ({ name: o.name, slug: o.slug, role: o.role })), sessions: sessionsFor(userId), activity: [] });
  }
  if (req.method === "DELETE" && p === "/api/me") {
    if (body.confirmation !== "EXCLUIR") return problem(res, 400, "Digite EXCLUIR para confirmar.");
    if (body.password !== user.password) return problem(res, 400, "Senha incorreta.");
    users.splice(users.indexOf(user), 1);
    return send(res, 204);
  }
  let planMatch;
  if (req.method === "GET" && (planMatch = p.match(/^\/api\/organizations\/([^/]+)\/plan$/))) {
    const plan = planByOrg[planMatch[1]] ?? "BUSINESS";
    const limits = PLAN_LIMITS[plan];
    return send(res, 200, { plan, label: limits.label, projects: (projects[planMatch[1]] ?? []).length, maxProjects: limits.projects,
      members: 2, pendingInvitations: 0, maxMembers: limits.members });
  }
  if (req.method === "GET" && p === "/api/me") {
    return send(res, 200, { id: user.id, name: user.name, email: user.email, emailVerified: !!user.emailVerified, organizations: orgs.map(({ role, ...o }) => ({ ...o, role })) });
  }
  if (handleAccount(req, res, p, userId)) return;
  if (handleTeam(req, res, p, body, userId, (id) => orgs.find((o) => o.id === id)?.role)) return;
  if (handleAudit(req, res, url, p, (id) => orgs.find((o) => o.id === id)?.role)) return;
  if (handleOperations(req, res, url, p, (id) => orgs.find((o) => o.id === id)?.role)) return;
  if (handleF3(req, res, url, p, body, userId, (id) => orgs.find((o) => o.id === id)?.role)) return;
  if (handleF4(req, res, url, p, body, raw, userId, (id) => orgs.find((o) => o.id === id)?.role)) return;
  if (handleF5(req, res, url, p, body, userId, (id) => orgs.find((o) => o.id === id)?.role)) return;
  if (handleChanges(req, res, url, p, body, (id) => orgs.find((o) => o.id === id)?.role)) return;
  let m;
  if ((m = p.match(/^\/api\/organizations\/([^/]+)\/projects$/))) {
    const org = orgs.find((o) => o.id === m[1]);
    if (!org) return problem(res, 404, "Organização não encontrada.");
    if (req.method === "GET") return send(res, 200, projects[org.id]);
    if (org.role === "VIEWER") return problem(res, 403, "Sem permissão.");
    if (projects[org.id].some((x) => x.name === body.name)) return problem(res, 409, "Já existe um projeto com esse nome.");
    const limits = PLAN_LIMITS[planByOrg[org.id] ?? "BUSINESS"];
    if (limits.projects >= 0 && projects[org.id].length >= limits.projects) {
      return send(res, 402, { type: "about:blank", title: "Limite do plano", status: 402, limit: "projects",
        detail: `O plano ${limits.label} permite até ${limits.projects} projetos. Para criar mais, mude para o plano Pro.` });
    }
    const now = new Date().toISOString();
    const proj = { id: crypto.randomUUID(), name: body.name, slug: body.name.toLowerCase(), description: body.description ?? null,
      environments: ["Development", "Staging", "Production"].map((n) => ({ id: crypto.randomUUID(), name: n, slug: n.toLowerCase(), createdAt: now })), createdAt: now, updatedAt: now };
    projects[org.id].push(proj);
    return send(res, 201, proj);
  }
  if ((m = p.match(/^\/api\/organizations\/([^/]+)\/projects\/([^/]+)$/))) {
    const proj = (projects[m[1]] ?? []).find((x) => x.id === m[2]);
    return proj ? send(res, 200, proj) : problem(res, 404, "Projeto não encontrado.");
  }
  if ((m = p.match(/^\/api\/organizations\/([^/]+)\/projects\/([^/]+)\/api-keys(?:\/([^/]+))?$/))) {
    const list = (keys[m[2]] ??= []);
    if (req.method === "GET") return send(res, 200, list);
    if (req.method === "POST") {
      const k = { id: crypto.randomUUID(), name: body.name, prefix: "dg_live_ab12", createdAt: new Date().toISOString(), lastUsedAt: null, revokedAt: null };
      list.push(k);
      return send(res, 201, { apiKey: k, key: "dg_live_ab12" + crypto.randomBytes(12).toString("hex") });
    }
    if (req.method === "DELETE") { const k = list.find((x) => x.id === m[3]); k.revokedAt = new Date().toISOString(); return send(res, 204); }
  }
  problem(res, 404, "Rota não encontrada.");
}).listen(PORT, () => console.log(`mock na ${PORT}`));
