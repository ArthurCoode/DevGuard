"""E2E das telas de integridade de dados contra a API simulada."""
import json, re, urllib.request
from playwright.sync_api import sync_playwright
from common import BASE, API, launch, shot, summary_cards, visible

ORG = "11111111-1111-1111-1111-111111111111"
results = []

def check(name, cond, extra=""):
    results.append((name, bool(cond)))
    print(("OK  " if cond else "FALHOU ") + name + (f"  [{extra}]" if extra and not cond else ""))

def call(path, body=None, token=None):
    req = urllib.request.Request(API + path, data=json.dumps(body).encode() if body is not None else None,
                                 headers={"Content-Type": "application/json", **({"Authorization": f"Bearer {token}"} if token else {})},
                                 method="POST" if body is not None else "GET")
    return json.loads(urllib.request.urlopen(req).read() or "null")

token = call("/api/auth/login", {"email": "arthur@test.dev", "password": "senha12345"})["accessToken"]
project = call(f"/api/organizations/{ORG}/projects", {"name": "Loja Integridade"}, token)
P = f"{BASE}/o/{ORG}/projects/{project['id']}"

CHECKOUT = "order_id;total_amount;payment_status\n1001;199,90;paid\n1002;50,00;paid\n1003;80,00;paid\n"
ERP = "pedido_id;valor_total;status_pagamento\n1001;189,90;PAGO\n1003;80,00;PENDENTE\n"

with sync_playwright() as p:
    browser = launch(p)
    page = browser.new_context(viewport={"width": 1366, "height": 900}).new_page()
    errors = []
    page.on("pageerror", lambda e: errors.append(str(e)))
    page.on("console", lambda m: errors.append(m.text) if m.type == "error" else None)

    page.goto(f"{BASE}/login")
    page.fill("[name=email]:visible", "arthur@test.dev"); page.fill("[name=password]:visible", "senha12345")
    page.click("button[type=submit]")
    page.wait_for_url("**/projects")

    # ---------------------------------------------------------------- aba e vazio
    page.goto(P)
    page.click("nav[aria-label='Seções do projeto'] >> text=Conferência de dados")
    page.wait_for_selector("text=Nenhum dado fora do lugar")
    check("aba Integridade abre a central vazia", "/integrity" in page.url)
    check("sub-navegação marca Dados que não batem", page.get_attribute("nav[aria-label='Conferência de dados'] a[aria-current=page]", "href").endswith("/integrity"))

    # ---------------------------------------------------------------- fontes
    page.click("nav[aria-label='Conferência de dados'] >> text=Conexões")
    page.wait_for_selector("text=Nenhuma conexão ainda")
    for name, content in (("Checkout", CHECKOUT), ("ERP", ERP)):
        page.click("button:has-text('Arquivo CSV')")
        page.fill("form [name=name]:visible", name)
        page.set_input_files("form input[type=file]", {"name": f"{name.lower()}.csv", "mimeType": "text/csv", "buffer": content.encode()})
        page.click("button:has-text('Importar CSV')")
        page.wait_for_selector(f"li:has-text('{name.lower()}.csv')")
    check("dois CSVs importados com colunas", visible(page, "text=pedido_id") and visible(page, "text=order_id"))

    page.click("li:has-text('checkout.csv') >> button:has-text('Prévia')")
    page.wait_for_selector("text=Mostrando 3 de 3 linhas")
    check("prévia do CSV mostra as linhas", visible(page, "td:has-text('199,90')"))

    page.click("button:has-text('Arquivo CSV')")
    page.click("button:has-text('Importar CSV')")
    page.wait_for_selector("text=Escolha um arquivo .csv.")
    check("CSV sem arquivo: erro no campo", True)

    page.click("button:has-text('Banco PostgreSQL')")
    page.click("button:has-text('Salvar conexão')")
    page.wait_for_selector("text=Informe o host.")
    check("PostgreSQL vazio: erros por campo", visible(page, "text=Informe a senha."))
    page.fill("form [name=name]:visible", "ERP banco")
    page.fill("form [name=host]:visible", "http://db.quebrado.com/")
    page.fill("form [name=database]:visible", "erp")
    page.fill("form [name=username]:visible", "devguard_leitura")
    page.fill("form [name=password]:visible", "segredo-123")
    page.click("button:has-text('Salvar conexão')")
    page.wait_for_selector("text=sem http:// nem barra")
    check("host com http:// é recusado", True)
    check("senha NÃO volta preenchida depois do erro", page.input_value("form [name=password]:visible") == "")
    page.fill("form [name=host]:visible", "db.quebrado.com")
    page.fill("form [name=password]:visible", "segredo-123")
    page.click("button:has-text('Salvar conexão')")
    page.wait_for_selector("li:has-text('ERP banco')")
    page.click("li:has-text('ERP banco') >> button:has-text('Testar conexão')")
    page.wait_for_selector("li:has-text('ERP banco') >> text=Falha na conexão")
    check("teste de conexão com falha mostra o motivo", visible(page, "li:has-text('ERP banco') >> text=firewall"))
    check("senha nunca aparece na página", "segredo-123" not in page.content())
    page.screenshot(path=shot("shot-int-sources.png"), full_page=True)

    # ---------------------------------------------------------------- regra
    page.click("nav[aria-label='Conferência de dados'] >> text=Regras de conferência")
    page.wait_for_selector("text=Nenhuma regra de conferência ainda")
    page.click("text=Nova regra de conferência")
    page.wait_for_selector("text=O que comparar")
    page.click("button:has-text('Criar regra')")
    page.wait_for_selector("text=Dê um nome para a regra.")
    check("regra vazia: erros do zod no servidor", visible(page, "text=Escolha a fonte A."))

    page.fill("[name=name]:visible", "Pedidos pagos batem com o ERP")
    check("erro do nome some ao digitar", page.locator("text=Dê um nome para a regra. >> visible=true").count() == 0)
    check("erro da fonte A continua até escolher", page.locator("text=Escolha a fonte A. >> visible=true").count() == 1)
    selects = page.locator("select:visible")
    page.select_option("select[name=leftSource]", label="Checkout (CSV)")
    page.select_option("select[name=rightSource]", label="ERP (CSV)")
    check("erro da fonte some ao escolher", page.locator("text=Escolha a fonte A. >> visible=true").count() == 0)
    key_selects = page.locator("section:has-text('Como achar') select")
    key_selects.nth(0).select_option("order_id"); key_selects.nth(1).select_option("pedido_id")

    page.click("button:has-text('Adicionar campo')")
    page.click("button:has-text('Adicionar campo')")
    cards = page.locator("section:has-text('O que verificar') ol > li")
    c1 = cards.nth(0).locator("select")
    c1.nth(0).select_option("total_amount"); c1.nth(1).select_option("valor_total"); c1.nth(2).select_option("NUMBER")
    cards.nth(0).locator("input[name^=tolerance]").fill("0,01")
    c2 = cards.nth(1).locator("select")
    c2.nth(0).select_option("payment_status"); c2.nth(1).select_option("status_pagamento"); c2.nth(2).select_option("STATUS")
    cards.nth(1).locator("textarea").fill("paid=PAGO\nlinha errada")
    check("mapa de status inválido avisado na hora", visible(page, "text=Linha inválida"))
    cards.nth(1).locator("textarea").fill("paid=PAGO\npending=PENDENTE")
    page.screenshot(path=shot("shot-int-rule-form.png"), full_page=True)
    page.click("button:has-text('Criar regra')")
    page.wait_for_url(re.compile(r".*/integrity/rules/[0-9a-f-]{36}$"))
    page.wait_for_selector("text=Esta regra ainda não rodou")
    check("criar regra leva à página da regra", True)

    page.click("button:has-text('Executar agora')")
    page.wait_for_selector("text=3 registros conferidos: 3 não batem (3 novos)")
    page.wait_for_selector("table >> text=manual")
    check("executar agora mostra o resumo e entra no histórico", visible(page, "td:has-text('3 nova(s)')"))
    check("formulário de edição veio preenchido", page.input_value("[name=name]:visible") == "Pedidos pagos batem com o ERP")
    check("tolerância 0,01 preservada", page.locator("input[name^=tolerance]").first.input_value() == "0,01")
    page.screenshot(path=shot("shot-int-rule.png"), full_page=True)

    page.click("nav[aria-label='Conferência de dados'] >> text=Regras de conferência")
    page.wait_for_selector("text=Pedidos pagos batem com o ERP")
    # A última execução vem num <Suspense> próprio (streaming): espera chegar.
    try:
        page.wait_for_selector("text=3 não batem >> visible=true", timeout=5000); ok = True
    except Exception:
        ok = False
    check("lista de regras mostra a última execução", ok)

    # ---------------------------------------------------------------- divergências
    page.click("nav[aria-label='Conferência de dados'] >> text=Dados que não batem")
    page.wait_for_selector("td >> text=1001")
    cards = summary_cards(page, 3)
    check("resumo: 3 abertas, 3 críticas/altas, 3 sem responsável", cards[:3] == ["3", "3", "3"], cards)
    check("lista mostra os 3 tipos", visible(page, "text=Valor diferente") and visible(page, "text=Ausente na fonte B") and visible(page, "text=Status diferente"))
    page.screenshot(path=shot("shot-int-list.png"), full_page=True)

    page.click("td a:has-text('1001')")
    # "Fonte A" também existe no formulário de regra (escondido pelo Activity): esperamos o bloco do detalhe.
    page.wait_for_selector("p.font-mono.text-base >> visible=true")
    vals = page.locator("p.font-mono.text-base >> visible=true").all_inner_texts()
    check("detalhe mostra valor de cada fonte", vals == ["199,90", "189,90"], vals)
    page.select_option("select[name=status]", "RESOLVED")
    check("resolver sem justificativa: botão desabilitado", page.is_disabled("button:has-text('Atualizar status')"))
    page.fill("textarea[name=note]", "Valor corrigido manualmente no ERP")
    page.click("button:has-text('Atualizar status')")
    page.wait_for_selector("text=Resolvida por")
    check("resolvida com justificativa entra no histórico", visible(page, "text=Valor corrigido manualmente no ERP") and visible(page, "text=mudou o status"))

    page.select_option("select[name=assignee]", label="Joana Dev")
    page.wait_for_selector("text=atribuiu a")
    check("atribuição aparece no histórico", visible(page, "p:has-text('atribuiu a') >> text=Joana Dev"))
    check("VIEWER não aparece como opção de responsável", page.locator("select[name=assignee] option", has_text="Pedro Leitor").count() == 0)
    page.select_option("select[name=severity]", "CRITICAL")
    page.wait_for_selector("text=(Alta → Crítica)")
    check("gravidade alterada", True)
    page.fill("textarea[name=comment]", "Avisei o time do ERP sobre a sincronização")
    page.click("button:has-text('Comentar')")
    page.wait_for_selector("text=Avisei o time do ERP sobre a sincronização")
    # A limpeza do campo vem num commit logo depois do histórico: espera em vez de conferir na hora.
    page.wait_for_function("() => [...document.querySelectorAll('textarea[name=comment]')].some(t => t.offsetParent && t.value === '')", timeout=5000)
    comment_value = page.locator("textarea[name=comment] >> visible=true").input_value()
    check("comentário entra no histórico e o campo limpa", comment_value == "", repr(comment_value))
    page.screenshot(path=shot("shot-int-detail.png"), full_page=True)

    page.click("main a:has-text('Dados que não batem') >> visible=true >> nth=-1")
    page.wait_for_selector("td a:has-text('1002') >> visible=true")
    check("resolvida sai da visão Abertas", page.locator("td a:has-text('1001') >> visible=true").count() == 0)
    page.click("nav[aria-label='Visões'] >> visible=true >> text=Resolvidas")
    page.wait_for_selector("td a:has-text('1001') >> visible=true")
    check("visão Resolvidas mostra a 1001", "view=resolved" in page.url)
    page.click("nav[aria-label='Visões'] >> visible=true >> text=Sem responsável")
    page.wait_for_url(re.compile(r".*view=unassigned.*"))
    page.wait_for_selector("td a:has-text('1002') >> visible=true")
    check("visão Sem responsável", page.locator("tbody tr >> visible=true").count() == 2, page.locator("tbody tr >> visible=true").count())

    page.click("nav[aria-label='Visões'] >> visible=true >> text=Todas")
    page.wait_for_url(re.compile(r".*view=all.*"))
    page.fill("[name=recordKey] >> visible=true", "1003")
    page.click("button:has-text('Filtrar') >> visible=true")
    page.wait_for_url(re.compile(r".*recordKey=1003.*"))
    page.wait_for_selector("td a:has-text('1003') >> visible=true")
    rows = page.locator("tbody tr >> visible=true").count()
    check("busca por identificador", rows == 1, rows)

    real_errors = [e for e in errors if "favicon" not in e]
    check("sem erros no console", not real_errors, real_errors[:3])
    browser.close()

failed = [n for n, ok in results if not ok]
print(f"\n{len(results) - len(failed)}/{len(results)} verificações OK")
raise SystemExit(1 if failed else 0)
