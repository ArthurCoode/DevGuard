"""E2E de LGPD (exportar e excluir a conta, termos e privacidade) e dos limites de plano."""
import json, urllib.request
from playwright.sync_api import sync_playwright
from common import BASE, API, launch, shot, visible, watch_errors

ORG = "11111111-1111-1111-1111-111111111111"
results = []

def check(name, cond, extra=""):
    results.append((name, bool(cond)))
    print(("OK  " if cond else "FALHOU ") + name + (f"  [{extra}]" if not cond and extra != "" else ""))

def call(path, body=None, token=None):
    req = urllib.request.Request(API + path, data=json.dumps(body).encode() if body is not None else None,
                                 headers={"Content-Type": "application/json", **({"Authorization": f"Bearer {token}"} if token else {})},
                                 method="POST" if body is not None else "GET")
    raw = urllib.request.urlopen(req).read()
    return json.loads(raw) if raw else None

with sync_playwright() as p:
    browser = launch(p)
    page = browser.new_context(viewport={"width": 1366, "height": 900}, accept_downloads=True).new_page()
    errors = watch_errors(page)
    V = " >> visible=true"

    # ----------------------------------------------------------------- páginas públicas
    page.goto(f"{BASE}/termos")
    check("termos abrem sem login", visible(page, "h1:has-text('Termos de Uso')"))
    check("termos avisam que são modelo", visible(page, "text=Modelo em revisão."))
    page.click("footer >> text=Política de Privacidade")
    page.wait_for_url("**/privacidade")
    check("privacidade abre sem login", visible(page, "h1:has-text('Política de Privacidade')"))
    check("privacidade explica a retenção real", visible(page, "text=90 dias depois do último evento"))
    page.screenshot(path=shot("lgpd-privacy.png"), full_page=True)

    page.goto(f"{BASE}/register")
    check("cadastro mostra o aceite com links", visible(page, "form >> a[href='/termos']") and visible(page, "form >> a[href='/privacidade']"))

    # ----------------------------------------------------------------- limite do plano
    page.goto(f"{BASE}/login")
    page.fill("[name=email]:visible", "arthur@test.dev"); page.fill("[name=password]:visible", "senha12345")
    page.click("button[type=submit]")
    page.wait_for_url("**/projects")

    token = call("/api/auth/login", {"email": "arthur@test.dev", "password": "senha12345"})["accessToken"]
    call(f"/__plan/{ORG}", {"plan": "FREE"})
    for name in ["Um", "Dois"]:
        call(f"/api/organizations/{ORG}/projects", {"name": name}, token)
    page.goto(f"{BASE}/o/{ORG}/projects")
    check("uso do plano aparece", visible(page, "[data-testid=plan-usage] >> text=Plano Gratuito: 2 de 3 projetos."))

    page.fill("[name=name]" + V, "Três")
    page.click("form:has([name=name]) button[type=submit]" + V)
    page.wait_for_url(f"**/o/{ORG}/projects/*")  # criar leva para a página do projeto novo
    check("terceiro projeto ainda cabe", True)
    page.goto(f"{BASE}/o/{ORG}/projects")
    check("no limite, o uso avisa", visible(page, "[data-testid=plan-usage] >> text=Limite atingido."))

    page.fill("[name=name]" + V, "Quatro")
    page.click("form:has([name=name]) button[type=submit]" + V)
    check("quarto projeto mostra o limite do plano", visible(page, "text=O plano Gratuito permite até 3 projetos"))
    page.screenshot(path=shot("lgpd-plan-limit.png"), full_page=True)

    # ----------------------------------------------------------------- exportar
    page.goto(f"{BASE}/o/{ORG}/account")
    page.wait_for_selector("text=Seus dados" + V)
    with page.expect_download() as info:
        page.click("text=Baixar meus dados (JSON)" + V)
    download = info.value
    content = json.loads(open(download.path(), encoding="utf-8").read())
    check("arquivo tem nome com a data", download.suggested_filename.startswith("devguard-meus-dados-"), download.suggested_filename)
    check("arquivo traz o e-mail e as organizações", content["user"]["email"] == "arthur@test.dev" and len(content["organizations"]) == 2)

    # ----------------------------------------------------------------- excluir
    check("exclusão começa fechada", not page.is_visible("[name=confirmation]"))
    page.click("button:has-text('Excluir minha conta')" + V)
    page.fill("[name=password]" + V, "senha12345")
    page.fill("[name=confirmation]" + V, "excluir")
    page.click("button:has-text('Excluir definitivamente')" + V)
    check("confirmação errada é barrada no formulário", visible(page, "text=Digite EXCLUIR, em maiúsculas."))

    page.fill("[name=password]" + V, "senha-errada")
    page.fill("[name=confirmation]" + V, "EXCLUIR")
    page.click("button:has-text('Excluir definitivamente')" + V)
    check("senha errada aparece no campo certo", visible(page, "text=Senha incorreta."))
    check("continua logado depois do erro", "/account" in page.url)
    check("confirmação digitada não some depois do erro", page.input_value("[name=confirmation]" + V) == "EXCLUIR")
    check("senha é limpa depois do erro", page.input_value("[name=password]" + V) == "")
    page.screenshot(path=shot("lgpd-delete.png"), full_page=True)

    page.fill("[name=password]" + V, "senha12345")
    page.click("button:has-text('Excluir definitivamente')" + V)
    page.wait_for_url("**/login?conta=excluida")
    check("depois de excluir, volta ao login com aviso", visible(page, "text=Sua conta foi excluída"))

    page.goto(f"{BASE}/o/{ORG}/projects")
    page.wait_for_url("**/login**")
    check("sem sessão depois de excluir", "/login" in page.url)

    page.fill("[name=email]:visible", "arthur@test.dev"); page.fill("[name=password]:visible", "senha12345")
    page.click("button[type=submit]")
    check("não dá mais para entrar", visible(page, "text=E-mail ou senha incorretos."))

    # 402 da criação do 4º projeto é esperado (o form mostra a mensagem); 400 da senha errada também.
    real_errors = [e for e in errors if "favicon" not in e and " 402 " not in e and " 400 " not in e
                   and "status of 402" not in e and "status of 400" not in e]
    check("sem erros inesperados no console", not real_errors, real_errors[:3])
    browser.close()

failed = [n for n, ok in results if not ok]
print(f"\n{len(results) - len(failed)}/{len(results)} verificações OK")
raise SystemExit(1 if failed else 0)
