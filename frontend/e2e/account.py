"""E2E de conta: esqueci/redefinir senha, confirmar e-mail e aparelhos conectados (API simulada)."""
import json, urllib.request
from playwright.sync_api import sync_playwright
from common import BASE, API, launch, shot, visible

ORG = "11111111-1111-1111-1111-111111111111"
V = " >> visible=true"
results = []

def check(name, cond, extra=""):
    results.append((name, bool(cond)))
    print(("OK  " if cond else "FALHOU ") + name + (f"  [{extra}]" if not cond and extra != "" else ""))

def outbox():
    return json.loads(urllib.request.urlopen(API + "/__outbox").read())

def last_link(purpose, to):
    mails = [m for m in outbox() if m["purpose"] == purpose and m["to"] == to]
    return mails[-1]["token"] if mails else None

def login(page, email, password="senha12345"):
    page.fill("[name=email]" + V, email); page.fill("[name=password]" + V, password)
    page.click("button[type=submit]" + V)

with sync_playwright() as p:
    browser = launch(p)
    context = browser.new_context(viewport={"width": 1366, "height": 900})
    page = context.new_page()
    errors = []
    page.on("pageerror", lambda e: errors.append(str(e)))
    page.on("console", lambda m: errors.append(m.text) if m.type == "error" else None)

    # --- esqueci a senha (sem login)
    page.goto(f"{BASE}/login")
    page.click("a:has-text('Esqueci minha senha')" + V)
    page.wait_for_url("**/forgot-password")
    page.fill("[name=email]" + V, "ninguem@test.dev"); page.click("button:has-text('Mandar link')" + V)
    page.wait_for_selector("text=Pronto! Confira seu e-mail." + V)
    check("e-mail inexistente: mesma mensagem, nenhum e-mail sai", last_link("PASSWORD_RESET", "ninguem@test.dev") is None)
    page.goto(f"{BASE}/forgot-password")
    page.fill("[name=email]" + V, "carla@test.dev"); page.click("button:has-text('Mandar link')" + V)
    page.wait_for_selector("text=Pronto! Confira seu e-mail." + V)
    token = last_link("PASSWORD_RESET", "carla@test.dev")
    check("e-mail existente: mesma mensagem, link enviado", token is not None)

    # --- redefinir
    page.goto(f"{BASE}/reset-password")
    page.wait_for_selector("text=Este endereço está incompleto" + V)
    check("sem token: explica e oferece link novo", visible(page, "a:has-text('Pedir um link novo')" + V))
    page.goto(f"{BASE}/reset-password?token={token}")
    check("página de nova senha não vaza o endereço", page.get_attribute("meta[name=referrer]", "content") == "no-referrer")
    page.fill("[name=password]" + V, "senha-nova-123"); page.fill("[name=confirm]" + V, "senha-diferente")
    page.click("button:has-text('Salvar senha nova')" + V)
    page.wait_for_selector("text=As duas senhas não são iguais." + V)
    check("confirmação diferente: erro no campo", True)
    page.fill("[name=password]" + V, "senha-nova-123"); page.fill("[name=confirm]" + V, "senha-nova-123")
    page.click("button:has-text('Salvar senha nova')" + V)
    page.wait_for_url("**/login?reset=1")
    check("senha trocada: vai para o login com aviso", visible(page, "text=Senha trocada! Entre com a senha nova." + V))
    login(page, "carla@test.dev", "senha12345")
    page.wait_for_selector("text=E-mail ou senha incorretos." + V)
    check("senha antiga não entra mais", True)
    login(page, "carla@test.dev", "senha-nova-123")
    page.wait_for_url("**/projects")
    check("senha nova entra", True)
    page.goto(f"{BASE}/reset-password?token={token}")
    page.fill("[name=password]" + V, "outra-senha-456"); page.fill("[name=confirm]" + V, "outra-senha-456")
    page.click("button:has-text('Salvar senha nova')" + V)
    page.wait_for_selector("text=Este link de redefinição não vale mais" + V)
    check("link usado não vale de novo", True)

    # --- Minha conta (Arthur: e-mail confirmado; Carla ficou confirmada ao trocar a senha)
    context.clear_cookies(); page.goto(f"{BASE}/login"); login(page, "arthur@test.dev"); page.wait_for_url("**/projects")
    page.click("a[title='Minha conta']" + V)
    page.wait_for_url("**/account"); page.wait_for_selector("text=Aparelhos conectados" + V)
    check("rodapé do menu leva a Minha conta", visible(page, "text=Confirmado" + V))
    devices = page.locator("section[aria-labelledby='sessions-title'] p.font-medium" + V).all_inner_texts()
    check("aparelhos com nome legível e o atual primeiro", devices[0].startswith("Chrome no ") and "Este aparelho" in devices[0]
          and any(d.startswith("Safari no iPhone/iPad") for d in devices) and any(d.startswith("Edge no Windows") for d in devices), devices)
    page.click("button[aria-label='Desconectar Edge no Windows']" + V)
    page.wait_for_selector("text=Aparelhos conectados (2)" + V)
    check("desconectar outro aparelho", not page.is_visible("text=Edge no Windows" + V))
    page.click("button:has-text('Mandar link para trocar a senha')" + V)
    page.wait_for_selector("text=Mandamos um link para arthur@test.dev" + V)
    check("trocar senha logado manda link para o PRÓPRIO e-mail", last_link("PASSWORD_RESET", "arthur@test.dev") is not None)

    # --- e-mail não confirmado (usuário novo)
    context.clear_cookies(); page.goto(f"{BASE}/register")
    page.fill("[name=name]" + V, "Bia Nova"); page.fill("[name=email]" + V, "bia@test.dev")
    page.fill("[name=password]" + V, "senha12345"); page.fill("[name=organizationName]" + V, "Empresa da Bia")
    page.click("button[type=submit]" + V); page.wait_for_url("**/projects")
    check("menu avisa: confirme seu e-mail", visible(page, "a[title='Minha conta'] >> text=Confirme seu e-mail"))
    page.click("a[title='Minha conta']" + V); page.wait_for_selector("text=Não confirmado" + V)
    page.click("button:has-text('Mandar link de confirmação')" + V)
    page.wait_for_selector("text=Mandamos o link de confirmação." + V)
    vtoken = last_link("EMAIL_VERIFICATION", "bia@test.dev")
    check("link de confirmação enviado", vtoken is not None)

    # abrir o link em outro aparelho (sem login) e confirmar com um clique
    other = browser.new_context().new_page()
    other.goto(f"{BASE}/verify-email?token={vtoken}")
    other.wait_for_selector("button:has-text('Confirmar meu e-mail')" + V)
    check("abrir o link não confirma sozinho", not other.is_visible("text=E-mail confirmado. Obrigado!" + V))
    other.click("button:has-text('Confirmar meu e-mail')" + V)
    other.wait_for_selector("text=E-mail confirmado. Obrigado!" + V)
    check("confirma sem estar logado", True)
    other.goto(f"{BASE}/verify-email?token={vtoken}"); other.click("button:has-text('Confirmar meu e-mail')" + V)
    other.wait_for_selector("text=Este link de confirmação não vale mais" + V)
    check("link de confirmação usado não vale de novo", True)
    page.reload(); page.wait_for_selector("text=Confirmado" + V)
    check("Minha conta mostra Confirmado depois do clique", not page.is_visible("text=Confirme seu e-mail" + V))

    real_errors = [e for e in errors if "favicon" not in e]
    check("sem erros no console", not real_errors, real_errors[:3])
    browser.close()

failed = [n for n, ok in results if not ok]
print(f"\n{len(results) - len(failed)}/{len(results)} verificações OK")
raise SystemExit(1 if failed else 0)
