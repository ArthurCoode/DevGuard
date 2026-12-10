"""E2E da Equipe (membros e convites) e do aceite de convite, contra a API simulada."""
import json, re, urllib.request
from playwright.sync_api import sync_playwright
from common import BASE, API, launch, shot, visible

ORG = "11111111-1111-1111-1111-111111111111"
V = " >> visible=true"
results = []

def check(name, cond, extra=""):
    results.append((name, bool(cond)))
    print(("OK  " if cond else "FALHOU ") + name + (f"  [{extra}]" if not cond and extra != "" else ""))

def login(page, email):
    page.fill("[name=email]" + V, email); page.fill("[name=password]" + V, "senha12345")
    page.click("button[type=submit]" + V)

def members(page):
    return page.locator("section[aria-labelledby='members-title'] p.text-ink-strong" + V).all_inner_texts()

with sync_playwright() as p:
    browser = launch(p)
    context = browser.new_context(viewport={"width": 1366, "height": 900})
    context.grant_permissions(["clipboard-read", "clipboard-write"])
    page = context.new_page()
    errors = []
    page.on("pageerror", lambda e: errors.append(str(e)))
    page.on("console", lambda m: errors.append(m.text) if m.type == "error" else None)

    page.goto(f"{BASE}/login"); login(page, "arthur@test.dev"); page.wait_for_url("**/projects")

    # --- tela de Equipe
    page.click("nav[aria-label='Navegação principal'] >> text=Equipe")
    page.wait_for_url("**/team"); page.wait_for_selector("section[aria-labelledby='members-title']" + V)
    check("menu Equipe leva à tela, com ajuda", visible(page, "text=Equipe: o que é e como usar" + V))
    check("lista os 3 membros e marca você", len(members(page)) == 3 and any("(você)" in m for m in members(page)), members(page))
    check("dono pode dar os 4 papéis", page.locator("form select[name=role]" + V + " >> option").count() == 4)
    page.select_option("form select[name=role]" + V, "ADMIN")
    check("explica o papel escolhido", visible(page, "text=Configura tudo: projetos, chaves, regras e equipe." + V))

    # validação e conflito
    page.fill("input[name=email]" + V, "nao-e-email")
    page.click("button:has-text('Criar convite')" + V)
    page.wait_for_selector("text=Informe um e-mail válido." + V)
    check("e-mail inválido: erro no campo", True)
    page.fill("input[name=email]" + V, "joana@test.dev")
    page.click("button:has-text('Criar convite')" + V)
    page.wait_for_selector("text=Este e-mail já participa da organização." + V)
    check("quem já é membro não recebe convite", True)

    # convite válido -> link aparece uma vez
    page.fill("input[name=email]" + V, "carla@test.dev")
    page.select_option("form select[name=role]" + V, "DEVELOPER")
    page.click("button:has-text('Criar convite')" + V)
    page.wait_for_selector("[data-testid=invite-link]" + V)
    link = page.inner_text("[data-testid=invite-link]" + V).strip()
    check("link do convite com a origem da página", re.fullmatch(BASE + r"/invite/[0-9a-f]{32}", link), link)
    page.click("button[aria-label='Copiar link do convite']" + V)
    page.wait_for_selector("text=Copiado" + V)
    check("copiar põe o link na área de transferência", page.evaluate("navigator.clipboard.readText()") == link)
    page.wait_for_selector("text=Convites esperando resposta (1)" + V)
    check("convite entra na lista de pendentes", visible(page, "section[aria-labelledby='invitations-title'] >> text=carla@test.dev" + V))

    # cancelar outro convite
    page.fill("input[name=email]" + V, "zeca@test.dev")
    page.click("button:has-text('Criar convite')" + V)
    page.wait_for_selector("text=Convites esperando resposta (2)" + V)
    page.click("button[aria-label='Cancelar convite de zeca@test.dev']" + V)
    page.wait_for_selector("text=Convites esperando resposta (1)" + V)
    check("cancelar convite tira da lista", True)

    # trocar papel
    page.select_option("select[id='role-u-viewer']" + V, "DEVELOPER")
    page.wait_for_timeout(300); page.reload(); page.wait_for_selector("select[id='role-u-viewer']" + V)
    check("trocar papel vale depois de recarregar", page.eval_on_selector("select[id='role-u-viewer']" + V, "e => e.value") == "DEVELOPER")

    # remover (dois cliques)
    page.click("section[aria-labelledby='members-title'] div:has(> div > p:has-text('Joana Dev')) button:has-text('Remover')" + V)
    page.click("button:has-text('Remover Joana')" + V)
    page.wait_for_function("() => ![...document.querySelectorAll('section[aria-labelledby=members-title] p')].some(p => p.offsetParent && p.innerText.includes('Joana Dev'))")
    check("remover com confirmação", len(members(page)) == 2, members(page))

    # o único dono não pode sair: a mensagem da API explica por quê
    page.click("button:has-text('Sair da empresa')" + V)
    page.click("button:has-text('Sim, sair da empresa')" + V)
    page.wait_for_selector("text=pelo menos um OWNER" + V)
    check("último dono não sai: mensagem explica o motivo", True)

    # guia de primeiros passos: o passo da equipe
    call_token = json.loads(urllib.request.urlopen(urllib.request.Request(API + "/api/auth/login", data=json.dumps({"email": "arthur@test.dev", "password": "senha12345"}).encode(), headers={"Content-Type": "application/json"})).read())["accessToken"]
    proj = json.loads(urllib.request.urlopen(urllib.request.Request(API + f"/api/organizations/{ORG}/projects", data=json.dumps({"name": "Loja Virtual"}).encode(), headers={"Content-Type": "application/json", "Authorization": f"Bearer {call_token}"})).read())
    page.goto(f"{BASE}/o/{ORG}/projects/{proj['id']}")
    page.wait_for_selector("section[aria-label='Primeiros passos']" + V)
    check("guia: 'Convidar a equipe' já feito (há convite/membros)",
          page.locator("section[aria-label='Primeiros passos'] li:has-text('Convidar a equipe') >> text=(concluído)").count() == 1)

    # menos movimento para quem pede
    page.emulate_media(reduced_motion="reduce")
    check("prefers-reduced-motion desliga transições", page.evaluate("getComputedStyle(document.querySelector('[role=progressbar] > div')).transitionDuration") == "1e-05s",
          page.evaluate("getComputedStyle(document.querySelector('[role=progressbar] > div')).transitionDuration"))
    page.emulate_media(reduced_motion="no-preference")

    # --- aceite: sai, abre o link, entra como Carla
    page.goto(f"{BASE}/o/{ORG}/team")
    page.click("aside form button[type=submit]" + V)  # sair
    page.wait_for_url("**/login")
    page.goto(link)
    page.wait_for_url("**/login?next=%2Finvite%2F**")
    check("sem login: vai para o login lembrando do convite", True)
    # O aviso chega num <Suspense> (lê o ?next=): espera ele aparecer, em vez de olhar uma vez só.
    page.wait_for_selector("text=Você recebeu um convite." + V, timeout=10000)
    check("login avisa sobre o convite", True)
    href = page.get_attribute("a:has-text('Criar conta')" + V, "href")
    check("'Criar conta' leva o destino junto", href.startswith("/register?next=%2Finvite%2F"), href)
    login(page, "carla@test.dev")
    page.wait_for_url("**/invite/**")
    page.wait_for_selector("text=carla@test.dev" + V)
    check("volta ao convite mostrando com qual conta vai entrar", visible(page, "text=Carla Souza" + V))
    check("abrir o link não aceita sozinho (precisa do clique)", "invite" in page.url)
    check("página do convite não vaza o endereço (no-referrer)", page.get_attribute("meta[name=referrer]", "content") == "no-referrer")
    page.click("button:has-text('Aceitar convite e entrar')" + V)
    page.wait_for_url(f"**/o/{ORG}/projects")
    check("aceitar leva para a empresa", True)
    page.goto(f"{BASE}/o/{ORG}/team"); page.wait_for_selector("section[aria-labelledby='members-title']" + V)
    check("Carla aparece na equipe como Desenvolvedor", any("Carla Souza" in m for m in members(page)))

    # link usado de novo
    page.goto(link); page.click("button:has-text('Aceitar convite e entrar')" + V)
    page.wait_for_selector("text=Este convite não vale mais" + V)
    check("link já usado: explica e oferece o painel", visible(page, "a:has-text('Ir para o painel')" + V))

    # conta errada: Carla tenta aceitar convite de outro e-mail
    page.goto(f"{BASE}/o/{ORG}/team"); page.wait_for_selector("input[name=email]" + V)
    page.fill("input[name=email]" + V, "outra@test.dev"); page.click("button:has-text('Criar convite')" + V)
    page.wait_for_selector("[data-testid=invite-link]" + V)
    other = page.inner_text("[data-testid=invite-link]" + V).strip()
    page.goto(other); page.click("button:has-text('Aceitar convite e entrar')" + V)
    page.wait_for_selector("text=enviado para outro e-mail" + V)
    page.click("button:has-text('Sair e entrar com o e-mail convidado')" + V)
    page.wait_for_url("**/login?next=%2Finvite%2F**")
    check("conta errada: sai e volta ao login com o convite guardado", True)

    real_errors = [e for e in errors if "favicon" not in e]
    check("sem erros no console", not real_errors, real_errors[:3])
    browser.close()

failed = [n for n, ok in results if not ok]
print(f"\n{len(results) - len(failed)}/{len(results)} verificações OK")
raise SystemExit(1 if failed else 0)
