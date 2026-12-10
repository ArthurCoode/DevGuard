// Roda as suítes e2e: sobe a API simulada e o `next start`, executa cada suíte Python e derruba tudo no fim.
// Uso: npm run build && npm run test:e2e [-- core team]
import { spawn } from "node:child_process";
import { existsSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..");
const ALL = ["core", "integrity", "incidents", "changes", "audit", "team", "account", "lgpd"];
const suites = process.argv.slice(2).length ? process.argv.slice(2) : ALL;

const WEB_PORT = Number(process.env.E2E_WEB_PORT ?? 3090);
const MOCK_PORT = Number(process.env.MOCK_PORT ?? 18090);
const BASE = `http://localhost:${WEB_PORT}`;
const API = `http://localhost:${MOCK_PORT}`;
const PYTHON = process.env.PYTHON ?? (process.platform === "win32" ? "python" : "python3");

for (const s of suites) {
  if (!ALL.includes(s)) fail(`Suíte desconhecida: ${s}. Opções: ${ALL.join(", ")}`);
}
if (!existsSync(join(root, ".next", "BUILD_ID"))) fail("Rode `npm run build` antes (o e2e usa o build de produção).");

const children = new Set();
function start(cmd, args, env, label) {
  const child = spawn(cmd, args, { cwd: root, env: { ...process.env, ...env }, stdio: ["ignore", "pipe", "pipe"] });
  children.add(child);
  child.on("exit", () => children.delete(child));
  if (process.env.E2E_VERBOSE === "1") {
    child.stdout.on("data", (d) => process.stdout.write(`[${label}] ${d}`));
    child.stderr.on("data", (d) => process.stderr.write(`[${label}] ${d}`));
  } else {
    child.stdout.resume();
    child.stderr.on("data", (d) => process.stderr.write(`[${label}] ${d}`));
  }
  return child;
}

function stop(child) {
  return new Promise((resolve) => {
    if (!child || child.exitCode !== null) return resolve();
    child.once("exit", resolve);
    child.kill();
  });
}

async function waitFor(url, label, timeoutMs = 60_000) {
  const until = Date.now() + timeoutMs;
  while (Date.now() < until) {
    try {
      await fetch(url, { redirect: "manual" });
      return;
    } catch {
      await new Promise((r) => setTimeout(r, 250));
    }
  }
  fail(`${label} não respondeu em ${timeoutMs / 1000}s (${url}).`);
}

function run(cmd, args, env) {
  return new Promise((resolve) => {
    const child = spawn(cmd, args, { cwd: here, env: { ...process.env, ...env }, stdio: "inherit" });
    child.on("exit", (code) => resolve(code ?? 1));
    child.on("error", (e) => {
      console.error(`Não consegui executar ${cmd}: ${e.message}. Defina PYTHON com o caminho do Python 3.`);
      resolve(1);
    });
  });
}

async function cleanup() {
  await Promise.all([...children].map(stop));
}

function fail(message) {
  console.error(message);
  cleanup().finally(() => process.exit(1));
  throw new Error(message);
}

process.on("SIGINT", () => cleanup().finally(() => process.exit(130)));

async function ensureFree(url, label) {
  try {
    await fetch(url, { redirect: "manual" });
  } catch {
    return;
  }
  fail(`A porta de ${label} já está em uso (${url}). Feche o processo antigo (ex.: outro \`npm run dev\`) ou troque a porta.`);
}

// Porta ocupada = o teste rodaria contra um servidor velho e daria resultado falso.
await ensureFree(BASE, "Next");
await ensureFree(`${API}/__log`, "API simulada");

const nextBin = join(root, "node_modules", "next", "dist", "bin", "next");
start(process.execPath, [nextBin, "start", "-p", String(WEB_PORT)], { DEVGUARD_API_URL: API }, "next");
await waitFor(`${BASE}/login`, "Next");

const env = { E2E_BASE_URL: BASE, E2E_API_URL: API, PYTHONIOENCODING: "utf-8" };
const results = [];
for (const suite of suites) {
  // API simulada nova por suíte: cada uma começa do mesmo estado.
  // A suíte core testa a renovação do token, então precisa do access token curto (45s).
  const ttl = suite === "core" ? "45" : "900";
  const mock = start(process.execPath, [join(here, "mock-api.mjs")], { ACCESS_TTL: ttl, MOCK_PORT: String(MOCK_PORT) }, "mock");
  await waitFor(`${API}/__log`, "API simulada");
  console.log(`\n=== ${suite} ===`);
  const code = await run(PYTHON, [join(here, `${suite}.py`)], env);
  results.push([suite, code]);
  await stop(mock);
}

await cleanup();
console.log("\nResumo:");
for (const [suite, code] of results) console.log(`  ${code === 0 ? "OK     " : "FALHOU "} ${suite}`);
process.exit(results.some(([, code]) => code !== 0) ? 1 : 0);
