"""E2E das telas de incidentes contra a API simulada."""
import json, re, uuid, urllib.request
from playwright.sync_api import sync_playwright
from common import BASE, API, launch, shot, summary_cards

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

def upload(path, token, name, filename, content):
    boundary = uuid.uuid4().hex
    parts = []
    for key, value in (("name", name), ("environmentId", "env-prod")):
        parts.append(f'--{boundary}\r\nContent-Disposition: form-data; name="{key}"\r\n\r\n{value}\r\n')
    parts.append(f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{filename}"\r\nContent-Type: text/csv\r\n\r\n{content}\r\n')
    parts.append(f"--{boundary}--\r\n")
    req = urllib.request.Request(API + path, data="".join(parts).encode(), method="POST",
                                 headers={"Content-Type": f"multipart/form-data; boundary={boundary}", "Authorization": f"Bearer {token}"})
    return json.loads(urllib.request.urlopen(req).read())

# --- dados: projeto, duas fontes CSV, regra executada -> abre o INC-1
token = call("/api/auth/login", {"email": "arthur@test.dev", "password": "senha12345"})["accessToken"]
project = call(f"/api/organizations/{ORG}/projects", {"name": "Loja Incidentes"}, token)
PP = f"/api/organizations/{ORG}/projects/{project['id']}"
checkout = upload(f"{PP}/data-sources/csv", token, "Checkout", "checkout.csv", "order_id;total_amount\n1;10,00\n2;20,00\n")
erp = upload(f"{PP}/data-sources/csv", token, "ERP", "erp.csv", "pedido_id;valor_total\n1;9,00\n")
rule = call(f"{PP}/integrity-rules", {"name": "Pedidos x ERP", "left": {"sourceId": checkout["id"]}, "right": {"sourceId": erp["id"]},
            "key": {"left": "order_id", "right": "pedido_id", "transform": "NONE"},
            "checks": {"missingInRight": True, "missingInLeft": False, "duplicates": True}, "comparisons": [],
            "frequencyMinutes": 60, "timeZone": "America/Sao_Paulo", "enabled": True}, token)
call(f"{PP}/integrity-rules/{rule['id']}/run", {}, token)
P = f"{BASE}/o/{ORG}/projects/{project['id']}"

with sync_playwright() as p:
    browser = launch(p)
    page = browser.new_context(viewport={"width": 1366, "height": 900}).new_page()
    errors = []
    page.on("pageerror", lambda e: errors.append(str(e)))
    page.on("console", lambda m: errors.append(m.text) if m.type == "error" else None)
    V = " >> visible=true"

    page.goto(f"{BASE}/login")
    page.fill("[name=email]:visible", "arthur@test.dev"); page.fill("[name=password]:visible", "senha12345")
    page.click("button[type=submit]")
    page.wait_for_url("**/projects")

    # ----------------------------------------------------------------- lista
    page.goto(P)
    page.click("nav[aria-label='Seções do projeto'] a:has-text('Problemas')" + V)
    page.wait_for_selector("text=INC-1" + V)
    cards = summary_cards(page, 5)
    check("aba Problemas: resumo com 1 ativo, 1 crítico/alto, 1 sem responsável", cards[:3] == ["1", "1", "1"], cards)
    check("MTTA e MTTR vazios sem histórico", cards[3:5] == ["—", "—"], cards)
    check("lista mostra sinais ainda ativos", page.locator("text=1 ainda ativo(s)" + V).count() == 1)
    page.screenshot(path=shot("shot-inc-list.png"), full_page=True)

    # ---------------------------------------------------------------- detalhe
    page.click("a:has-text('INC-1')" + V)
    page.wait_for_selector("text=Diagnóstico provável" + V)
    check("diagnóstico mostra a hipótese principal aberta", page.locator("details[open] >> text=Sincronização com falha silenciosa" + V).count() == 1)
    check("hipótese tem o que conferir", page.locator("text=O job de exportação/sincronização rodou no último horário?" + V).count() == 1)
    check("observação do primeiro sintoma", page.locator("text=Primeiro sintoma:" + V).count() == 1)
    check("sinal aparece como acontecendo com link para a origem",
          page.locator("text=acontecendo" + V).count() >= 1 and page.locator("a:has-text('ver origem')" + V).count() == 1)
    check("linha do tempo: DevGuard abriu o incidente", page.locator("text=abriu o problema" + V).count() == 1)
    check("painel sugere o próximo passo (Investigando)", page.locator("select[name=status]" + V).input_value() == "INVESTIGATING")

    page.click("button:has-text('Atualizar status')" + V)
    page.wait_for_selector("text=Alguém está procurando a causa." + V)
    page.wait_for_function("() => [...document.querySelectorAll('select[name=status]')].some(s => s.offsetParent && s.value === 'MITIGATED')", timeout=5000)
    check("depois de assumir, painel recriado sugere Mitigado (key={status})", True)
    check("marco 'Assumido em' preenchido", page.locator("p:has-text('Assumido em') >> span.text-right" + V).inner_text() != "—")

    page.fill("textarea[name=note]" + V, "Pedidos reenviados manualmente ao ERP")
    page.click("button:has-text('Atualizar status')" + V)
    # Espera a NOTA na linha do tempo (a frase de ajuda do status também aparece no painel e enganaria a espera).
    page.wait_for_selector("ol p:text-is('Pedidos reenviados manualmente ao ERP')" + V)
    n = page.locator("ol p:text-is('Pedidos reenviados manualmente ao ERP')" + V).count()
    check("mitigado com nota na linha do tempo", n == 1, n)

    # Resolver: exige causa raiz e resumo; avisa que há sinal ativo.
    page.wait_for_function("() => [...document.querySelectorAll('select[name=status]')].some(s => s.offsetParent && s.value === 'RESOLVED')", timeout=5000)
    check("form de resolução pede causa raiz", page.locator("textarea[name=rootCause]" + V).count() == 1)
    check("aviso de sinal ainda ativo", page.locator("text=ainda ativo(s). Tem certeza" + V).count() == 1)
    check("botão bloqueado sem causa raiz", page.locator("button:has-text('Atualizar status')" + V).is_disabled())
    page.fill("textarea[name=rootCause]" + V, "Job de exportação do ERP parou após troca de senha")
    page.fill("textarea[name=resolutionSummary]" + V, "Senha atualizada no job e exportação reprocessada")
    page.click("button:has-text('Atualizar status')" + V)
    page.wait_for_selector("p:text-is('Job de exportação do ERP parou após troca de senha')" + V)
    check("resolvido mostra causa raiz e o que foi feito",
          page.locator("p:text-is('Senha atualizada no job e exportação reprocessada')" + V).count() >= 1)

    page.select_option("select[name=assignee]" + V, label="Joana Dev")
    page.wait_for_selector("p:has-text('atribuiu a') >> text=Joana Dev" + V)
    check("atribuição na linha do tempo", True)
    page.select_option("select[name=severity]" + V, "CRITICAL")
    page.wait_for_selector("text=(Alta → Crítica)" + V)
    check("gravidade ajustada: cadeado e nota traduzida", page.locator("text=gravidade ajustada" + V).count() == 1)
    page.fill("textarea[name=comment]" + V, "Criado alerta para expiração de senha")
    page.click("button:has-text('Comentar')" + V)
    page.wait_for_selector("text=Criado alerta para expiração de senha" + V)
    check("comentário na linha do tempo", True)
    page.screenshot(path=shot("shot-inc-detail.png"), full_page=True)

    # ------------------------------------------------------- volta à lista
    page.click("main a:text-is('Problemas')" + V + " >> nth=-1")
    page.wait_for_selector("text=Nenhum problema agora" + V)
    check("resolvido sai da visão Ativos", True)
    cards = summary_cards(page, 5)
    check("resumo: 0 ativos e MTTA/MTTR medidos", cards[0] == "0" and cards[3] != "—" and cards[4] != "—", cards)
    page.click("nav[aria-label='Visões'] >> text=Resolvidos" + V)
    page.wait_for_selector("a:has-text('INC-1')" + V)
    check("visão Resolvidos mostra o INC-1", "view=resolved" in page.url)

    real_errors = [e for e in errors if "favicon" not in e]
    check("sem erros no console", not real_errors, real_errors[:3])
    browser.close()

failed = [n for n, ok in results if not ok]
print(f"\n{len(results) - len(failed)}/{len(results)} verificações OK")
raise SystemExit(1 if failed else 0)
