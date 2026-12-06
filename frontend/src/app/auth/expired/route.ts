import { NextResponse } from "next/server";
import type { NextRequest } from "next/server";
import { clearAuthCookies } from "@/lib/auth-cookies";

/**
 * Route Handler (um "endpoint" do próprio Next). Chamado quando a API
 * responde 401 no meio de uma página: a sessão acabou do lado do servidor.
 *
 * Por que não redirecionar direto para /login? Os cookies antigos ainda
 * estariam lá; o proxy veria "tem sessão" e mandaria de volta para o painel,
 * que daria 401 de novo — um loop. Aqui apagamos os cookies primeiro.
 */
export function GET(request: NextRequest) {
  const response = NextResponse.redirect(new URL("/login?expired=1", request.url));
  clearAuthCookies(response.cookies);
  return response;
}
