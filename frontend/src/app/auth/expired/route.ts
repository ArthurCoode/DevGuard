import { NextResponse } from "next/server";
import type { NextRequest } from "next/server";
import { clearAuthCookies } from "@/lib/auth-cookies";

/**
 * Chamado quando a API responde 401 no meio de uma página. Apaga os cookies antes de ir para /login:
 * com os cookies antigos, o proxy mandaria de volta ao painel e entraria em loop.
 */
export function GET(request: NextRequest) {
  const response = NextResponse.redirect(new URL("/login?expired=1", request.url));
  clearAuthCookies(response.cookies);
  return response;
}
