"""E2E da análise de mudanças (Pull Requests do GitHub) contra a API simulada."""
import json, urllib.request
from datetime import datetime, timedelta, timezone
from playwright.sync_api import sync_playwright
from common import BASE, API, launch, shot, visible, watch_errors

ORG = "11111111-1111-1111-1111-111111111111"
results = []

def check(name, cond, extra=""):
    results.append((name, bool(cond)))
    print(("OK  " if cond else "FALHOU ") + name + (f"  [{extra}]" if not cond and extra != "" else ""))

def call(path, body=None, token=None, method=None):
    req = urllib.request.Request(API + path, data=json.dumps(body).encode() if body is not None else None,
                                 headers={"Content-Type": "application/json", **({"Authorization": f"Bearer {token}"} if token else {})},
                                 method=method or ("POST" if body is not None else "GET"))
    return json.loads(urllib.request.urlopen(req).read() or "null")

def iso(minutes_ago):
    return (datetime.now(timezone.utc) - timedelta(minutes=minutes_ago)).strftime("%Y-%m-%dT%H:%M:%SZ")

token = call("/api/auth/login", {"email": "arthur@test.dev", "password": "senha12345"})["accessToken"]
project = call(f"/api/organizations/{ORG}/projects", {"name": "Loja Mudanças"}, token)
P = f"{BASE}/o/{ORG}/projects/{project['id']}"

with sync_playwright() as p:
    browser = launch(p)
    page = browser.new_context(viewport={"width": 1366, "height": 900}).new_page()
    errors = watch_errors(page)
    V = " >> visible=true"

    page.goto(f"{BASE}/login")
    page.fill("[name=email]:visible", "arthur@test.dev"); page.fill("[name=password]:visible", "senha12345")
    page.click("button[type=submit]")
    page.wait_for_url("**/projects")

    # ----------------------------------------------------------------- aba vazia leva à configuração
    page.goto(P)
    page.click("nav[aria-label='Seções do projeto'] a:has-text('Mudanças')" + V)
    page.wait_for_selector("text=Conecte o GitHub para ver as mudanças aqui" + V)
    check("aba Mudanças sem integração convida a configurar", True)
    check("ajuda da aba usa o termo técnico", visible(page, "text=Pull Requests"))
    page.click("text=Configurar a integração →" + V)
    page.wait_for_url("**/settings#github")
    check("link leva à seção GitHub das configurações", True)

    # ----------------------------------------------------------------- configurar
    page.fill("[name=repository]" + V, "sem barra")
    page.click("button:has-text('Conectar repositório')" + V)
    page.wait_for_selector("text=Use o formato dono/repositorio" + V)
    check("repositório inválido mostra o formato certo", True)

    page.fill("[name=repository]" + V, "loja/checkout")
    page.click("button:has-text('Conectar repositório')" + V)
    page.wait_for_selector("text=Copie agora: o segredo não será exibido novamente." + V)
    secret = page.inner_text("[data-testid='Copiar segredo']" + V)
    url = page.inner_text("[data-testid='Copiar endereço']" + V)
    check("segredo aparece uma vez", len(secret) >= 32, secret)
    check("endereço do webhook aponta para o projeto", url.endswith(f"/api/integrations/github/webhook/{project['id']}"), url)
    check("passo a passo do GitHub", visible(page, "text=Let me select individual events"))
    page.screenshot(path=shot("changes-settings.png"), full_page=True)

    page.reload()
    page.wait_for_selector("text=loja/checkout" + V)
    check("depois de recarregar, o segredo some", not page.is_visible("text=Copie agora: o segredo não será exibido novamente."))
    check("status mostra que não há token", visible(page, "text=não configurado (risco só pelos totais)"))

    page.fill("[name=accessToken]" + V, "github_pat_teste")
    page.click("button:has-text('Salvar alterações')" + V)
    page.wait_for_selector("text=Remover o token salvo" + V)
    check("token salvo e nunca devolvido ao campo", page.input_value("[name=accessToken]" + V) == "")

    page.click("button:has-text('Gerar novo segredo')" + V)
    page.wait_for_selector("text=O segredo atual para de valer na hora" + V)
    page.click("button:has-text('Gerar novo segredo')" + V)
    page.wait_for_selector("text=Copie agora: o segredo não será exibido novamente." + V)
    check("girar o segredo mostra um novo", page.inner_text("[data-testid='Copiar segredo']" + V) != secret)

    # ----------------------------------------------------------------- PRs chegam (webhook simulado)
    call(f"/__github/{project['id']}/pull-requests", {"number": 41, "title": "Corrige texto do rodapé", "additions": 3, "deletions": 1,
         "changedFiles": 1, "files": [{"path": "src/Footer.tsx", "status": "modified", "additions": 3, "deletions": 1},
                                      {"path": "src/Footer.test.tsx", "status": "modified", "additions": 2, "deletions": 0}]})
    call(f"/__github/{project['id']}/pull-requests", {"number": 42, "title": "Novo cálculo de frete no checkout", "additions": 520, "deletions": 80,
         "changedFiles": 3, "mergedAt": iso(35), "files": [
             {"path": "db/migration/V9__frete.sql", "status": "added", "additions": 20, "deletions": 0},
             {"path": "src/payment/Checkout.java", "status": "modified", "additions": 500, "deletions": 80}]})

    page.goto(f"{P}/changes")
    page.wait_for_selector("text=Novo cálculo de frete no checkout" + V)
    check("lista mostra os PRs", visible(page, "text=Corrige texto do rodapé"))
    check("risco alto aparece com a nota", visible(page, "text=Risco crítico") or visible(page, "text=Risco alto"))
    check("PR integrado aparece como Integrado", visible(page, "text=Integrado"))
    page.screenshot(path=shot("changes-list.png"), full_page=True)

    page.click("nav[aria-label='Visões'] >> text=Risco alto e crítico" + V)
    page.wait_for_url("**/changes?view=risky")
    page.wait_for_selector("nav[aria-label='Visões'] a[aria-current='true']:has-text('Risco alto e crítico')" + V)
    page.wait_for_selector("text=Novo cálculo de frete no checkout" + V)
    check("filtro de risco esconde o PR pequeno", not page.is_visible("text=Corrige texto do rodapé"))

    page.click("text=Novo cálculo de frete no checkout" + V)
    page.wait_for_selector("text=Por que esse risco" + V)
    check("detalhe explica a migration", visible(page, "text=Altera o esquema do banco"))
    check("detalhe explica a área sensível", visible(page, "text=Mexe em área sensível"))
    check("detalhe lista os arquivos", visible(page, "text=db/migration/V9__frete.sql"))
    check("link para o GitHub abre em nova aba", page.get_attribute("a:has-text('Abrir no GitHub')" + V, "target") == "_blank")
    page.screenshot(path=shot("changes-detail.png"), full_page=True)

    # ----------------------------------------------------------------- problema logo depois do PR
    call(f"/__incidents/{project['id']}", {"title": "Pico de falhas no checkout"})
    page.goto(f"{P}/incidents")
    page.wait_for_selector("text=Pico de falhas no checkout" + V)
    page.click("text=Pico de falhas no checkout" + V)
    page.wait_for_selector("text=Mudanças antes do problema" + V)
    check("problema lista o PR integrado antes", visible(page, "section >> text=#42"))
    check("hipótese de mudança recente no diagnóstico", visible(page, "text=Mudança publicada pouco antes do problema"))
    check("PR pequeno e não integrado não entra", not page.is_visible("section >> text=Corrige texto do rodapé"))
    page.click("section a:has-text('Novo cálculo de frete no checkout')" + V)
    page.wait_for_url("**/changes/*")
    check("clicar no PR leva ao detalhe da mudança", True)
    page.screenshot(path=shot("changes-incident.png"), full_page=True)

    # ----------------------------------------------------------------- histórico e desconectar
    page.goto(f"{P}/settings#github")
    page.click("button:has-text('Desconectar')" + V)
    page.wait_for_selector("text=Os PRs já analisados ficam no histórico" + V)
    page.click("button:has-text('Desconectar') >> nth=-1")
    page.wait_for_selector("button:has-text('Conectar repositório')" + V)
    check("desconectar volta ao formulário vazio", True)
    page.goto(f"{P}/changes")
    page.wait_for_selector("text=Novo cálculo de frete no checkout" + V)
    check("PRs analisados continuam no histórico", True)

    real_errors = [e for e in errors if "favicon" not in e]
    check("sem erros no console", not real_errors, real_errors[:3])
    browser.close()

failed = [n for n, ok in results if not ok]
print(f"\n{len(results) - len(failed)}/{len(results)} verificações OK")
raise SystemExit(1 if failed else 0)
