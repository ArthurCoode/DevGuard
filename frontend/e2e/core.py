"""Teste ponta a ponta do frontend contra a API simulada (navegador headless de verdade)."""
import json, sys, time, urllib.request
from playwright.sync_api import sync_playwright
from common import BASE, API, launch, shot, visible

ORG = "11111111-1111-1111-1111-111111111111"
VIEWER_ORG = "22222222-2222-2222-2222-222222222222"
results = []

def check(name, cond, extra=""):
    results.append((name, bool(cond)))
    print(("OK  " if cond else "FALHOU ") + name + (f"  [{extra}]" if extra and not cond else ""))

with sync_playwright() as p:
    browser = launch(p)
    ctx = browser.new_context(viewport={"width": 1280, "height": 800})
    page = ctx.new_page()
    errors = []
    page.on("pageerror", lambda e: errors.append(str(e)))

    # 1. protegida sem login -> login com next
    page.goto(f"{BASE}/o/{ORG}/projects")
    check("sem sessão redireciona para /login?next=", "/login?next=" in page.url, page.url)

    # 2. login errado
    page.fill("[name=email]:visible", "arthur@test.dev"); page.fill("[name=password]:visible", "errada123")
    page.click("button[type=submit]")
    page.wait_for_selector("text=E-mail ou senha incorretos.")
    check("senha errada mostra mensagem genérica", True)
    check("e-mail continua preenchido", page.input_value("[name=email]:visible") == "arthur@test.dev")

    # 3. validação do zod
    page.fill("[name=email]:visible", "nao-e-email"); page.fill("[name=password]:visible", "x")
    page.click("button[type=submit]")
    page.wait_for_selector("text=Informe um e-mail válido.")
    check("validação de e-mail no servidor", True)

    # 4. login certo -> volta para o next
    page.fill("[name=email]:visible", "arthur@test.dev"); page.fill("[name=password]:visible", "senha12345")
    page.click("button[type=submit]")
    page.wait_for_url(f"**/o/{ORG}/projects")
    page.wait_for_selector("text=Você ainda não tem projetos")
    check("login volta para a página pedida", page.url.endswith(f"/o/{ORG}/projects"))
    cookies = {c["name"]: c for c in ctx.cookies()}
    check("cookies httpOnly criados", cookies.get("dg_access", {}).get("httpOnly") and cookies.get("dg_refresh", {}).get("httpOnly"))
    check("token NÃO acessível ao JavaScript", page.evaluate("document.cookie").find("dg_") == -1)
    page.wait_for_selector("text=Arthur Marques")
    check("sidebar mostra usuário e papel", visible(page, "text=Seu papel: Dono"))
    page.screenshot(path=shot("shot-empty.png"))

    # 5. /login logado -> volta ao painel
    page.goto(f"{BASE}/login")
    page.wait_for_url(f"**/o/{ORG}/projects")
    check("logado não vê /login", "/projects" in page.url)

    # 6. criar projeto (validação + sucesso + 409)
    page.click("button:has-text('Criar')")
    page.wait_for_selector("text=Informe o nome do projeto.")
    check("projeto sem nome: erro de validação", True)
    page.fill("[name=name]:visible", "Loja Virtual"); page.fill("[name=description]:visible", "Checkout e pagamentos")
    page.click("button:has-text('Criar')")
    page.wait_for_url("**/projects/*-*")
    project_url = page.url
    page.wait_for_selector("h1:has-text('Loja Virtual')")
    check("criar projeto leva à página do projeto (aba Operações)", page.get_attribute("nav[aria-label='Seções do projeto'] a[aria-current=page]", "href").endswith(project_url[len(BASE):]))

    # 6b. ajuda em cada tela: aparece, esconde, continua escondida após recarregar, reabre
    page.wait_for_selector("section[aria-label='Ajuda: Operações'] >> visible=true")
    check("ajuda: caixa de Operações aparece", visible(page, "text=Operações: o que é e como usar"))
    page.click("section[aria-label='Ajuda: Operações'] button:has-text('Entendi, esconder')")
    page.wait_for_selector("button:has-text('O que é isto?') >> visible=true")
    page.reload(); page.wait_for_selector("button:has-text('O que é isto?') >> visible=true")
    check("ajuda: continua escondida depois de recarregar", not page.is_visible("text=Operações: o que é e como usar"))
    page.click("nav[aria-label='Seções do projeto'] >> text=Problemas")
    page.wait_for_selector("section[aria-label='Ajuda: Problemas'] >> visible=true")
    check("ajuda: cada tela tem a sua (Problemas ainda aberta)", visible(page, "text=Nome técnico: Incidentes"))
    page.click("nav[aria-label='Seções do projeto'] >> text=Operações")
    page.click("button:has-text('O que é isto?') >> visible=true")
    page.wait_for_selector("section[aria-label='Ajuda: Operações'] >> visible=true")
    check("ajuda: reabre pelo botão", True)

    # 7. F2: operações
    page.wait_for_selector("table tbody tr")
    rows = page.locator("table tbody tr").count()
    check("lista mostra a 1ª página (25 operações)", rows == 25, rows)
    page.click("text=Próxima página")
    page.wait_for_url("**cursor=25**")
    page.wait_for_function("document.querySelectorAll('table tbody tr').length === 5")
    check("paginação por cursor", True)
    page.click("text=Voltar ao início")
    page.wait_for_function("document.querySelectorAll('table tbody tr').length === 25")

    page.click("nav[aria-label='Filtros rápidos'] >> text=Paradas")
    page.wait_for_url("**sequenceStatus=STALLED**")
    page.wait_for_function("document.querySelectorAll('table tbody tr').length === 6")
    check("filtro 'Paradas' mostra só operações paradas", page.locator("text=faltou").count() == 6)
    page.screenshot(path=shot("shot-stalled.png"))

    page.select_option("select[name=environment]", "staging")
    page.click("button:has-text('Filtrar')")
    page.wait_for_url("**environment=staging**")
    check("filtro de ambiente mantém o atalho", "sequenceStatus=STALLED" in page.url, page.url)
    envs = page.locator("table tbody tr td:first-child p").all_inner_texts()
    check("todas as linhas são de staging", envs and all(e == "staging" for e in envs), envs)

    page.click("nav[aria-label='Filtros rápidos'] >> text=Todas")
    page.wait_for_url(lambda u: "sequenceStatus" not in u)
    check("trocar atalho preserva o ambiente", "environment=staging" in page.url, page.url)

    page.goto(project_url + "?correlationId=nao-existe")
    page.wait_for_selector("text=Nenhuma operação com esses filtros.")
    check("busca sem resultado mostra 'Limpar filtros'", visible(page, "text=Limpar filtros"))

    page.goto(project_url + "?correlationId=venda-1001")
    page.wait_for_selector("text=venda-1001")
    check("busca por correlationId", page.locator("table tbody tr").count() == 1)
    page.screenshot(path=shot("shot-operations.png"))

    # 8. timeline de uma operação parada e com falha
    page.click("a:has-text('venda-1001')")
    page.wait_for_selector("text=Linha do tempo")
    check("timeline abre", "/operations/" in page.url)
    check("mostra a primeira falha", visible(page, "text=Cartão recusado pela operadora (código 51) >> nth=0"))
    check("sequência: etapa que não chegou", visible(page, "text=Não chegou"))
    check("aviso de operação parada", visible(page, "text=A operação está parada") or visible(page, "text=está parada"))
    check("aba Operações continua ativa na timeline", page.inner_text("nav[aria-label='Seções do projeto'] a[aria-current=page]") == "Operações")
    page.click("button:has-text('Payload') >> nth=0")
    page.wait_for_selector("pre:has-text('TEN-42')")
    check("payload carregado sob demanda", True)
    page.screenshot(path=shot("shot-timeline.png"), full_page=True)

    page.goto(project_url + "?correlationId=venda-1000")
    page.click("a:has-text('venda-1000')")
    # espera o conteúdo DA NOVA página (a timeline anterior pode continuar
    # montada e escondida pelo Next, e "Linha do tempo" casaria com ela)
    page.wait_for_selector("text=2 duplicatas >> visible=true", timeout=10000)
    check("duplicatas aparecem na timeline", visible(page, "text=2 duplicatas"))
    check("atraso de entrega aparece", visible(page, "text=chegou 1 min 35 s depois"))

    # 8b. primeiros passos: calculado do estado do projeto (o mock já tem operações)
    page.goto(project_url)
    page.wait_for_selector("section[aria-label='Primeiros passos'] >> visible=true")
    check("guia: 3 de 8 (projeto + primeira informação + equipe)", visible(page, "text=3 de 8 concluídos"))
    primary = page.locator("section[aria-label='Primeiros passos'] a.bg-accent >> visible=true")
    check("guia: um só botão laranja, no próximo passo", primary.count() == 1 and primary.inner_text() == "Criar chave", primary.count())
    check("guia: progresso acessível", page.get_attribute("[role=progressbar] >> visible=true", "aria-valuenow") == "38")

    # 9. configurações: ambientes e chave de API
    page.goto(project_url)
    page.click("nav[aria-label='Seções do projeto'] >> text=Configurações")
    page.wait_for_url("**/settings")
    page.wait_for_selector("text=production")
    check("ambientes na aba Configurações", True)
    page.fill("[name=name]:visible", "backend-producao")
    page.click("button:has-text('Gerar chave')")
    page.wait_for_selector("text=Copie agora")
    key = page.inner_text("code.truncate")
    check("chave completa exibida uma vez", key.startswith("dg_live_"), key)
    page.wait_for_selector("td:has-text('backend-producao')")
    check("lista de chaves atualizou (refresh)", True)
    page.wait_for_selector("text=4 de 8 concluídos >> visible=true", timeout=10000)
    check("guia: criar a chave marca o passo sozinho", True)
    page.screenshot(path=shot("shot-project.png"), full_page=True)
    page.click("button:has-text('Revogar')"); page.click("button:has-text('Confirmar')")
    page.wait_for_selector("text=Revogada")
    check("revogar chave com confirmação", True)
    page.wait_for_selector("text=3 de 8 concluídos >> visible=true", timeout=10000)
    check("guia: chave revogada desfaz o passo (estado real, não clique)", True)
    page.click("section[aria-label='Primeiros passos'] button:has-text('Recolher')")
    page.wait_for_selector("text=próximo: criar uma chave de integração >> visible=true")
    page.reload(); page.wait_for_selector("button:has-text('Mostrar guia') >> visible=true")
    check("guia: recolher e continuar recolhido após recarregar", True)

    # 10. F3: sequências
    page.goto(project_url + "/sequences")
    page.wait_for_selector("text=Nenhum fluxo esperado ainda")
    check("aba Fluxos esperados ativa", page.inner_text("nav[aria-label='Seções do projeto'] a[aria-current=page]") == "Fluxos esperados")
    page.click("text=Novo fluxo esperado")
    page.wait_for_url("**/sequences/new")
    page.click("button:has-text('Criar fluxo')")
    page.wait_for_selector("text=Dê um nome para o fluxo.")
    check("sequência vazia: erros de validação", visible(page, "text=Informe o nome do evento. >> nth=0"))
    page.fill("[name=name]:visible", "Venda")
    ev = page.locator("input[name=stepEvent]")
    ev.nth(0).fill("order.created"); ev.nth(1).fill("erp.invoice.created")
    page.locator("input[name=stepAmount][type=number]").nth(0).fill("5")
    page.click("button:has-text('Adicionar etapa')")
    page.locator("input[name=stepEvent]").nth(2).fill("payment.approved")
    page.locator("input[name=stepAmount][type=number]").nth(1).fill("2")
    page.locator("button[aria-label='Subir etapa']").nth(2).click()   # payment.approved sobe para a 2ª posição
    order = page.eval_on_selector_all("input[name=stepEvent]", "els => els.map(e => e.value)")
    check("reordenar etapas mantém os valores", order == ["order.created", "payment.approved", "erp.invoice.created"], order)
    page.locator("input[name=stepEvent]").nth(1).fill("pagamento com espaço")
    page.click("button:has-text('Criar fluxo')")
    page.wait_for_selector("text=Use letras, números e . _ : -")
    check("evento inválido aponta a etapa certa", True)
    check("campos continuam preenchidos após erro", page.locator("input[name=stepEvent]").nth(2).input_value() == "erp.invoice.created")
    page.locator("input[name=stepEvent]").nth(1).fill("payment.approved")
    page.click("button:has-text('Criar fluxo')")
    page.wait_for_url("**/sequences")
    page.wait_for_selector("text=≤ 2 min")
    check("sequência criada aparece com prazos legíveis", visible(page, "text=≤ 5 min") and visible(page, "text=gatilho"))
    page.click("button:has-text('Pausar')")
    page.wait_for_selector("text=Pausado")
    check("pausar sequência", True)
    page.click("text=Editar")
    page.wait_for_url("**/sequences/*-*")
    check("edição carrega a unidade certa (2 min)", page.locator("select[name=stepUnit]:visible").nth(0).input_value() == "min" and page.locator("input[name=stepAmount][type=number]:visible").nth(0).input_value() == "2")
    page.fill("[name=name]:visible", "Venda online")
    page.click("button:has-text('Salvar alterações')")
    page.wait_for_selector("text=Venda online")
    check("editar sequência", True)
    page.goto(project_url + "/sequences/new")
    page.fill("[name=name]:visible", "Outra"); ev = page.locator("input[name=stepEvent]")
    ev.nth(0).fill("order.created"); ev.nth(1).fill("x.y"); page.locator("input[name=stepAmount][type=number]").nth(0).fill("1")
    page.click("button:has-text('Criar fluxo')")
    page.wait_for_selector("text=que começa com 'order.created'")
    check("gatilho repetido (409) mostra a mensagem da API", True)
    page.screenshot(path=shot("shot-sequence-form.png"), full_page=True)
    page.goto(project_url + "/sequences")
    page.click("text=Editar")
    page.wait_for_url("**/sequences/*-*")
    page.click("button:has-text('Excluir fluxo')"); page.click("button:has-text('Sim, excluir')")
    page.wait_for_selector("text=Nenhum fluxo esperado ainda")
    check("excluir sequência com confirmação", True)

    # 11. F3: alertas
    page.goto(project_url + "/alerts")
    page.wait_for_selector("text=Nenhum alerta aberto")
    page.select_option("select[name=type]:visible", "NO_EVENTS")
    check("'Nenhum evento' esconde a quantidade", not page.is_visible("input[name=threshold]"))
    page.fill("[name=name]:visible", "Integração caiu"); page.fill("input[name=windowMinutes]", "2000")
    page.click("form >> button:has-text('Criar')")
    page.wait_for_selector("text=Máximo 1440 minutos")
    check("janela acima do limite: erro", True)
    page.fill("input[name=windowMinutes]", "15")
    page.click("form >> button:has-text('Criar')")
    page.wait_for_selector("td:has-text('nenhum evento em 15 min')")
    check("regra 'nenhum evento' criada com o tipo certo após erro de validação", True)
    check("formulário limpo após criar", page.input_value("[name=name]:visible") == "", page.input_value("[name=name]:visible"))
    page.fill("[name=name]:visible", "Vendas paradas"); page.select_option("select[name=type]:visible", "OPERATIONS_STALLED"); page.fill("input[name=threshold]", "1"); page.fill("input[name=windowMinutes]", "30")
    page.click("form >> button:has-text('Criar')")
    page.wait_for_selector("text=3 operações paradas em Loja Virtual")
    check("alerta aberto aparece com o título", True)
    check("descrição da regra", visible(page, "td:has-text('≥ 1 operação parada em 30 min')"))
    check("histórico de resolvidos", visible(page, "td:has-text('1 operação parada')") and visible(page, "td:has-text('30 min')"))
    page.screenshot(path=shot("shot-alerts.png"), full_page=True)
    page.fill("[name=name]:visible", "Vendas paradas"); page.click("form >> button:has-text('Criar')")
    page.wait_for_selector("text=Já existe uma regra de alerta com esse nome")
    check("regra duplicada (409)", True)
    page.click("a:has-text('venda-1006')")
    page.wait_for_url("**correlationId=venda-1006**")
    page.wait_for_selector("table tbody tr")
    page.wait_for_selector("table:visible tbody tr:has-text('venda-1006')")
    check("exemplo do alerta leva à operação", page.locator("table:visible tbody tr").count() == 1, page.locator("table:visible tbody tr").count())
    page.goto(project_url + "/alerts")
    page.wait_for_selector("text=3 operações paradas em Loja Virtual")
    page.locator("tr:has-text('Vendas paradas') >> button:has-text('Pausar')").click()
    page.wait_for_selector("text=Nenhum alerta aberto")
    check("pausar regra resolve o alerta aberto", visible(page, "tr:has-text('Vendas paradas') >> text=Pausada"))
    page.locator("button[aria-label='Excluir Integração caiu']").click()
    page.click("button:has-text('Confirmar')")
    page.wait_for_selector("td:has-text('nenhum evento em 15 min')", state="detached")
    check("excluir regra", True)

    # 12. F3: preferências
    page.click("nav[aria-label='Navegação principal'] >> text=Preferências")
    page.wait_for_selector("role=switch")
    check("preferência começa ativada", page.get_attribute("role=switch", "aria-checked") == "true")
    page.click("role=switch")
    page.wait_for_selector("text=Desativado")
    page.wait_for_timeout(500)
    page.reload(); page.wait_for_selector("role=switch")
    check("desativar e-mails persiste após recarregar", page.get_attribute("role=switch", "aria-checked") == "false")
    page.click("role=switch"); page.wait_for_selector("text=Ativado"); page.wait_for_timeout(300)

    # 8. voltar e ver na lista; 409
    page.click("text=Projetos >> nth=1") if False else page.goto(f"{BASE}/o/{ORG}/projects")
    page.wait_for_selector("text=Loja Virtual")
    page.fill("[name=name]:visible", "Loja Virtual"); page.click("button:has-text('Criar')")
    page.wait_for_selector("text=Já existe um projeto com esse nome.")
    check("nome duplicado (409) aparece no campo", True)
    check("campo continua preenchido após erro", page.input_value("[name=name]:visible") == "Loja Virtual", page.input_value("[name=name]:visible"))
    page.screenshot(path=shot("shot-list.png"))

    # 9. org onde é VIEWER: sem formulário
    page.select_option("#organization", VIEWER_ORG)
    page.wait_for_url(f"**/o/{VIEWER_ORG}/projects")
    page.wait_for_selector("text=ERP")
    check("troca de organização", True)
    check("VIEWER não vê formulário de criação", not page.is_visible("text=Novo projeto"))
    page.click("a:has-text('ERP')")
    page.wait_for_selector("text=Nenhuma operação ainda >> nth=0", timeout=10000) if False else page.wait_for_selector("nav[aria-label='Seções do projeto']")
    page.click("nav[aria-label='Seções do projeto'] >> text=Alertas")
    page.wait_for_selector("text=Nenhuma regra")
    check("VIEWER vê alertas sem formulário de regra", not page.is_visible("text=Nova regra"))
    page.click("nav[aria-label='Seções do projeto'] >> text=Fluxos esperados")
    page.wait_for_selector("text=Nenhum fluxo esperado ainda")
    check("VIEWER não vê 'Novo fluxo esperado'", not page.is_visible("text=Novo fluxo esperado"))

    # 10. organização inexistente -> 404
    page.goto(f"{BASE}/o/33333333-3333-3333-3333-333333333333/projects")
    page.wait_for_selector("text=Página não encontrada")
    check("org de que não é membro: 404", True)

    # 11. renovação silenciosa + single-flight: espera o token vencer e abre 4 abas ao mesmo tempo
    before = ctx.cookies()
    old_refresh = [c for c in before if c["name"] == "dg_refresh"][0]["value"]
    print("... esperando o access token entrar na margem de renovação (~16s)")
    time.sleep(16)
    pages = [ctx.new_page() for _ in range(4)]
    import threading
    for pg in pages:
        pg.goto(f"{BASE}/o/{ORG}/projects", wait_until="commit")
    for pg in pages:
        pg.wait_for_selector("text=Loja Virtual", timeout=15000)
    new_refresh = [c for c in ctx.cookies() if c["name"] == "dg_refresh"][0]["value"]
    log = json.load(urllib.request.urlopen(f"{API}/__log"))
    refreshes = sum(1 for l in log if l == "POST /api/auth/refresh")
    check("renovou o token sem pedir login", new_refresh != old_refresh)
    check("todas as abas continuaram logadas", all("/login" not in pg.url for pg in pages), [pg.url for pg in pages])
    print(f"    chamadas de refresh na API: {refreshes}")

    # 12. logout
    page.goto(f"{BASE}/o/{ORG}/projects")
    page.click("button[aria-label=Sair]")
    page.wait_for_url("**/login")
    check("logout volta ao login e apaga cookies", not any(c["name"].startswith("dg_") and c["value"] for c in ctx.cookies()))
    page.goto(f"{BASE}/o/{ORG}/projects")
    check("após logout, painel exige login", "/login" in page.url)

    # 13. cadastro
    page.goto(f"{BASE}/register")
    page.fill("[name=name]:visible", "Maria"); page.fill("[name=email]:visible", "arthur@test.dev"); page.fill("[name=password]:visible", "12345678"); page.fill("[name=organizationName]:visible", "X")
    page.click("button[type=submit]")
    page.wait_for_selector("text=Já existe uma conta com este e-mail.")
    check("cadastro com e-mail em uso", True)
    page.fill("[name=email]:visible", "maria@test.dev"); page.fill("[name=password]:visible", "123")
    page.click("button[type=submit]")
    page.wait_for_selector("text=pelo menos 8 caracteres")
    check("senha curta no cadastro", True)
    page.fill("[name=password]:visible", "12345678"); page.click("button[type=submit]")
    page.wait_for_url("**/projects")
    check("cadastro entra no painel", True)

    # 14. sessão expirada no servidor -> /auth/expired
    ctx2 = browser.new_context()
    ctx2.add_cookies([{"name": "dg_refresh", "value": "invalido", "url": BASE}, {"name": "dg_access", "value": "a.eyJleHAiOjk5OTk5OTk5OTl9.b", "url": BASE}])
    p2 = ctx2.new_page()
    p2.goto(f"{BASE}/o/{ORG}/projects")
    p2.wait_for_selector("text=Sua sessão expirou", timeout=15000)
    check("token rejeitado pela API leva a 'sessão expirou' sem loop", "/login?expired=1" in p2.url, p2.url)

    check("sem erros de JavaScript no navegador", not errors, errors)
    browser.close()

failed = [n for n, ok in results if not ok]
print(f"\n{len(results) - len(failed)}/{len(results)} verificações passaram")
sys.exit(1 if failed else 0)
