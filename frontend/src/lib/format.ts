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
