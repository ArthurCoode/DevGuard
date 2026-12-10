"""Configuração comum das suítes e2e. Tudo vem de variáveis de ambiente para rodar igual no Windows, no Linux e no CI."""
import os
from pathlib import Path

BASE = os.environ.get("E2E_BASE_URL", "http://localhost:3090")
API = os.environ.get("E2E_API_URL", "http://localhost:18090")
OUT = Path(os.environ.get("E2E_OUT_DIR", Path(__file__).parent / ".out"))
OUT.mkdir(parents=True, exist_ok=True)


def launch(p):
    # Sem CHROME_PATH, usa o Chromium que o `playwright install chromium` baixou.
    chrome = os.environ.get("CHROME_PATH") or None
    headless = os.environ.get("E2E_HEADED") != "1"
    return p.chromium.launch(executable_path=chrome, headless=headless, args=["--no-sandbox"])


def shot(name):
    return str(OUT / name)


def visible(page, selector, timeout=5000):
    """Espera o elemento aparecer. Conteúdo em Suspense chega em streaming, então is_visible() sozinho corre o risco de olhar cedo demais."""
    try:
        page.wait_for_selector(selector, state="visible", timeout=timeout)
        return True
    except Exception:
        return False


def summary_cards(page, count, scope="div.grid p.text-2xl"):
    """Os cartões de resumo têm o próprio <Suspense>: chegam independentes da lista. Espera os `count` cartões antes de ler."""
    js = "([sel, n]) => { const v = [...document.querySelectorAll(sel)].filter(e => e.offsetParent); return v.length >= n ? v.map(e => e.innerText) : null; }"
    return page.wait_for_function(js, arg=[scope, count]).json_value()


def watch_errors(page):
    """Erros do console e, junto, a URL de cada resposta 4xx/5xx: "Failed to load resource" sozinho não diz qual recurso."""
    errors = []
    page.on("pageerror", lambda e: errors.append(str(e)))
    page.on("console", lambda m: errors.append(m.text) if m.type == "error" else None)
    page.on("response", lambda r: errors.append(f"HTTP {r.status} {r.request.method} {r.url}") if r.status >= 400 else None)
    return errors
