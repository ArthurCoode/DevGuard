"""E2E do histórico de atividades (auditoria) contra a API simulada."""
import json, urllib.request
from playwright.sync_api import sync_playwright
from common import BASE, API, launch, shot, visible

ORG = "11111111-1111-1111-1111-111111111111"
VIEWER_ORG = "22222222-2222-2222-2222-222222222222"
V = " >> visible=true"
results = []

def check(name, cond, extra=""):
    results.append((name, bool(cond)))
    print(("OK  " if cond else "FALHOU ") + name + (f"  [{extra}]" if not cond and extra != "" else ""))

def call(path, body=None, token=None):
    req = urllib.request.Request(API + path, data=json.dumps(body).encode() if body is not None else None,
                                 headers={"Content-Type": "application/json", **({"Authorization": f"Bearer {token}"} if token else {})},
                                 method="POST" if body is not None else "GET")
    return json.loads(urllib.request.urlopen(req).read() or "null")

token = call("/api/auth/login", {"email": "arthur@test.dev", "password": "senha12345"})["accessToken"]
call(f"/api/organizations/{ORG}/projects", {"name": "Loja Virtual"}, token)

with sync_playwright() as p:
    browser = launch(p)
    page = browser.new_context(viewport={"width": 1366, "height": 900}).new_page()
    errors = []
    page.on("pageerror", lambda e: errors.append(str(e)))
    page.on("console", lambda m: errors.append(m.text) if m.type == "error" else None)

    page.goto(f"{BASE}/login")
    page.fill("[name=email]" + V, "arthur@test.dev"); page.fill("[name=password]" + V, "senha12345")
    page.click("button[type=submit]")
    page.wait_for_url("**/projects")

    # menu: dono vê "Histórico"
    page.click("nav[aria-label='Navegação principal'] >> text=Histórico")
    page.wait_for_url("**/audit")
    page.wait_for_selector("article" + V)
    check("menu Histórico leva à tela", visible(page, "h1:has-text('Histórico de atividades')"))
    check("ajuda da tela aparece", visible(page, "text=Histórico de atividades: o que é e como usar"))

    # frases legíveis, não códigos
    first = page.locator("article" + V).first.inner_text()
    check("frase: quem + o quê + em quem + de/para", "Arthur Marques mudou o papel de “Joana Dev” de Leitor para Desenvolvedor" in first, first)
    check("frase com projeto vira link", page.locator("article a:has-text('Loja Virtual')" + V).count() > 0)
    check("frase: problema com situação traduzida", visible(page, "text=mudou a situação do problema" + V)
          and page.is_visible("text=de Aberto para Investigando" + V))
    check("frase: revogação usa o prefixo quando não há nome", visible(page, "text=“dg_live_zz99”" + V))
    check("ação desconhecida não some: mostra o código", visible(page, "text=fez a ação “custom.something_new”" + V))
    check("ação sem autor aparece como Sistema", page.locator("article strong:text-is('Sistema')" + V).count() > 0)
    check("agrupado por dia (Hoje)", visible(page, "h2:text-is('Hoje')" + V))
    check("50 por página", page.locator("article" + V).count() == 50, page.locator("article" + V).count())

    # detalhes técnicos escondidos até pedir
    check("IP escondido por padrão", not page.is_visible("text=187.45.12.9"))
    page.locator("article" + V).first.locator("summary:has-text('Detalhes')").click()
    page.wait_for_selector("text=187.45.12.9" + V)
    check("Detalhes mostra ação técnica e IP", visible(page, "dd:text-is('member.role_changed')" + V))

    # paginação
    page.click("text=Ver mais antigos" + V)
    page.wait_for_url("**cursor=50**")
    page.wait_for_selector("article" + V)
    check("página 2 com o resto (7)", page.locator("article" + V).count() == 7, page.locator("article" + V).count())
    page.click("text=Voltar ao início" + V)
    page.wait_for_function("() => !location.search.includes('cursor')")

    # filtro por assunto
    page.click("nav[aria-label='Assunto'] >> text=Chaves de integração")
    page.wait_for_url("**group=keys**")
    page.wait_for_function("() => [...document.querySelectorAll('article')].filter(e => e.offsetParent).every(a => a.innerText.includes('chave de integração'))")
    check("filtro Chaves de integração", page.locator("article" + V).count() == 11, page.locator("article" + V).count())

    # filtro por pessoa (mantém o assunto)
    page.select_option("#actor" + V, "u-dev")
    page.click("form button:has-text('Filtrar')" + V)
    page.wait_for_url("**actor=u-dev**")
    page.wait_for_function("() => [...document.querySelectorAll('article strong')].filter(e => e.offsetParent).every(s => s.innerText === 'Joana Dev')")
    check("filtro por pessoa mantém o assunto", "group=keys" in page.url and page.locator("article" + V).count() > 0)

    # filtro sem resultado: tela vazia que explica
    page.click("nav[aria-label='Assunto'] >> text=Equipe")
    page.wait_for_url("**group=team**")
    page.wait_for_selector("text=Nada registrado com esses filtros" + V)
    check("vazio explica o que fazer", visible(page, "text=Tente outro assunto"))

    # leitor: sem menu e sem dados
    page.select_option("#organization", VIEWER_ORG)
    page.wait_for_url(f"**/o/{VIEWER_ORG}/projects")
    check("leitor não vê o menu Histórico", page.locator("nav[aria-label='Navegação principal'] >> text=Histórico" + V).count() == 0)
    page.goto(f"{BASE}/o/{VIEWER_ORG}/audit")
    page.wait_for_selector("text=Só administradores e o dono" + V)
    check("leitor que digita o endereço recebe explicação, não erro", True)

    real_errors = [e for e in errors if "favicon" not in e]
    check("sem erros no console", not real_errors, real_errors[:3])
    page.goto(f"{BASE}/o/{ORG}/audit")
    page.wait_for_selector("article" + V)
    page.screenshot(path=shot("shot-audit.png"))
    browser.close()

failed = [n for n, ok in results if not ok]
print(f"\n{len(results) - len(failed)}/{len(results)} verificações OK")
raise SystemExit(1 if failed else 0)
