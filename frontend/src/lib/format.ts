/** Formatação de datas em pt-BR, no fuso de São Paulo (o backend grava tudo em UTC). */

const dateTime = new Intl.DateTimeFormat("pt-BR", {
  dateStyle: "short",
  timeStyle: "short",
  timeZone: "America/Sao_Paulo",
});

export function formatDateTime(iso: string | null | undefined): string {
  return iso ? dateTime.format(new Date(iso)) : "—";
}

export const ROLE_LABEL = {
  OWNER: "Dono",
  ADMIN: "Admin",
  DEVELOPER: "Desenvolvedor",
  VIEWER: "Leitor",
} as const;

/** 850 ms · 12,4 s · 3 min 20 s · 2 h 05 min · 3 d 4 h */
export function formatDuration(ms: number | null | undefined): string {
  if (ms === null || ms === undefined) return "—";
  if (ms < 1000) return `${Math.max(0, Math.round(ms))} ms`;
  const seconds = ms / 1000;
  if (seconds < 60) return `${seconds.toLocaleString("pt-BR", { maximumFractionDigits: 1 })} s`;
  const minutes = Math.floor(seconds / 60);
  if (minutes < 60) return `${minutes} min ${String(Math.floor(seconds % 60)).padStart(2, "0")} s`;
  const hours = Math.floor(minutes / 60);
  if (hours < 24) return `${hours} h ${String(minutes % 60).padStart(2, "0")} min`;
  return `${Math.floor(hours / 24)} d ${hours % 24} h`;
}

/** "há 3 min", "há 2 h", "em 5 min" — comparado com o instante informado. */
export function formatRelative(iso: string | null | undefined, now: number): string {
  if (!iso) return "—";
  const diff = new Date(iso).getTime() - now;
  const absolute = formatDuration(Math.abs(diff)).replace(/ \d+ (s|min|h)$/, "");
  if (Math.abs(diff) < 5000) return "agora";
  return diff < 0 ? `há ${absolute}` : `em ${absolute}`;
}

export function formatTime(iso: string | null | undefined): string {
  return iso
    ? new Intl.DateTimeFormat("pt-BR", {
        hour: "2-digit",
        minute: "2-digit",
        second: "2-digit",
        timeZone: "America/Sao_Paulo",
      }).format(new Date(iso))
    : "—";
}

/** Prazos e janelas "redondos": 120 s -> "2 min", 5400 s -> "1 h 30 min", 45 s -> "45 s". */
export function formatSeconds(seconds: number): string {
  return formatDuration(seconds * 1000).replace(/ 00 (s|min)$/, "");
}
