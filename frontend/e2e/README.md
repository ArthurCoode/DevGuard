# Testes ponta a ponta (e2e)

Um navegador de verdade (Chromium, via Playwright) usa o frontend como uma pessoa usaria. O backend é trocado por uma **API simulada** (`mock-api.mjs`) com os mesmos contratos da API Spring, para o teste não depender de banco nem de Docker.

| Suíte | O que cobre |
| --- | --- |
| `core` | login, sessão e renovação do token, projetos, operações, sequências, alertas |
| `integrity` | fontes de dados, regras, execuções e divergências |
| `incidents` | lista, detalhe, diagnóstico e linha do tempo |
| `changes` | integração com o GitHub (segredo exibido uma vez, token), lista e detalhe de PRs com risco, ligação PR → problema |
| `audit` | histórico de ações (filtros, paginação, permissão) |
| `team` | convites, papéis e remoção de membros |
| `account` | recuperação de senha, confirmação de e-mail e sessões |
| `lgpd` | Termos e Privacidade públicos, aceite no cadastro, limite do plano, exportar dados e excluir a conta |

## Rodar

Uma vez:

```powershell
cd frontend
pip install -r e2e/requirements.txt
python -m playwright install chromium
```

Sempre:

```powershell
npm run build
npm run test:e2e              # todas
npm run test:e2e -- team      # só uma (ou várias, separadas por espaço)
```

O script sobe o `next start` (porta 3090) e a API simulada (porta 18090), roda as suítes e desliga tudo. As capturas de tela ficam em `e2e/.out/` (fora do Git).

## Variáveis opcionais

| Variável | Para quê |
| --- | --- |
| `CHROME_PATH` | usar um Chrome já instalado em vez do Chromium do Playwright |
| `E2E_HEADED=1` | abrir o navegador na tela para ver o teste rodando |
| `E2E_VERBOSE=1` | mostrar o log do Next e da API simulada |
| `PYTHON` | caminho do Python, se `python`/`python3` não for o certo |
| `E2E_WEB_PORT`, `MOCK_PORT` | trocar as portas 3090 e 18090 |

> A API simulada não substitui os testes do backend: ela garante que a **interface** fala o contrato certo. O contrato em si é testado do lado do Spring (`./mvnw test`).
