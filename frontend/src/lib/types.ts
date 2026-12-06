/**
 * Tipos das respostas da API (espelham os DTOs do backend).
 * Datas chegam como string ISO-8601 no JSON.
 */

export type Role = "OWNER" | "ADMIN" | "DEVELOPER" | "VIEWER";

export type OrganizationMembership = {
  id: string;
  name: string;
  slug: string;
  role: Role;
};

export type Me = {
  id: string;
  name: string;
  email: string;
  organizations: OrganizationMembership[];
};

export type Environment = {
  id: string;
  name: string;
  slug: string;
  createdAt: string;
};

export type Project = {
  id: string;
  name: string;
  slug: string;
  description: string | null;
  environments: Environment[];
  createdAt: string;
  updatedAt: string;
};

export type ApiKey = {
  id: string;
  name: string;
  prefix: string;
  createdAt: string;
  lastUsedAt: string | null;
  revokedAt: string | null;
};

export type CreatedApiKey = {
  apiKey: ApiKey;
  key: string;
};

/** Hierarquia igual à do backend (Role.isAtLeast). */
const ROLE_LEVEL: Record<Role, number> = { VIEWER: 1, DEVELOPER: 2, ADMIN: 3, OWNER: 4 };

export function isAtLeast(role: Role, minimum: Role): boolean {
  return ROLE_LEVEL[role] >= ROLE_LEVEL[minimum];
}
