package com.devguard.integrity.rule;

import com.devguard.organization.Role;
import com.devguard.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Regras de integridade (spec 7.3 e 7.4): cadastro e validação.
 * A EXECUÇÃO das regras chega na etapa 2.3; a lógica de comparação já está
 * coberta por IntegrityComparatorTest.
 */
class IntegrityRuleIntegrationTest extends IntegrationTest {

    private Account arthur;
    private UUID projectId;
    private String projectUrl;
    private String rulesUrl;
    private String productionId;
    private String checkoutCsv;   // order_id, total_amount, payment_status
    private String erpCsv;        // pedido_id, valor_total, status_pagamento
    private String postgresId;

    @BeforeEach
    void setUp() throws Exception {
        arthur = register("Arthur");
        projectId = createProject(arthur, "Loja");
        projectUrl = projectsUrl(arthur.organizationId()) + "/" + projectId;
        rulesUrl = projectUrl + "/integrity-rules";
        List<String> production = JsonPath.read(body(getAs(arthur, projectUrl)),
                "$.environments[?(@.slug == 'production')].id");
        productionId = production.getFirst();

        checkoutCsv = uploadCsv(projectUrl, "Checkout", "order_id;total_amount;payment_status\n1;10,00;paid\n");
        erpCsv = uploadCsv(projectUrl, "ERP", "pedido_id;valor_total;status_pagamento\n1;10,00;PAGO\n");
        // A fonte PostgreSQL não precisa conectar nesta etapa: a regra só é validada e salva.
        postgresId = JsonPath.read(body(postAs(arthur, projectUrl + "/data-sources", """
                {"name": "Banco do checkout", "environmentId": "%s", "host": "db.exemplo.com", "port": 5432,
                 "database": "loja", "username": "leitura", "password": "x"}
                """.formatted(productionId)).andExpect(status().isCreated())), "$.id");
    }

    // --------------------------------------------------------------- cadastro

    @Test
    void criaRegraComChecagensPadraoEJaAgendada() throws Exception {
        postAs(arthur, rulesUrl, ruleJson("Pedidos batem com o ERP", checkoutCsv, null, erpCsv, null, COMPARISONS))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Pedidos batem com o ERP"))
                .andExpect(jsonPath("$.left.source.name").value("Checkout"))
                .andExpect(jsonPath("$.right.source.type").value("CSV"))
                .andExpect(jsonPath("$.spec.key.left").value("order_id"))
                .andExpect(jsonPath("$.spec.checks.missingInRight").value(true))
                .andExpect(jsonPath("$.spec.checks.missingInLeft").value(false))
                .andExpect(jsonPath("$.spec.checks.duplicates").value(true))
                .andExpect(jsonPath("$.spec.comparisons", hasSize(2)))
                .andExpect(jsonPath("$.spec.comparisons[0].tolerance").value(0.01))
                .andExpect(jsonPath("$.spec.comparisons[1].statusMap.paid").value("PAGO"))
                .andExpect(jsonPath("$.spec.timeZone").value("America/Sao_Paulo"))
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.nextRunAt").exists());

        getAs(arthur, rulesUrl).andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void postgresExigeTabelaNoFormatoSchemaTabela() throws Exception {
        postAs(arthur, rulesUrl, ruleJson("R", postgresId, null, erpCsv, null, "[]"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("informe a tabela")));

        postAs(arthur, rulesUrl, ruleJson("R", postgresId, "orders; DROP TABLE x", erpCsv, null, "[]"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("tabela inválida")));

        postAs(arthur, rulesUrl, ruleJson("R", postgresId, "public.orders", erpCsv, null, "[]"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.left.table").value("public.orders"));
    }

    @Test
    void colunaQueNaoExisteNoCsvListaAsDisponiveis() throws Exception {
        String comparisons = """
                [{"left": "total_amount", "right": "valor_errado", "type": "NUMBER"}]
                """;
        postAs(arthur, rulesUrl, ruleJson("R", checkoutCsv, null, erpCsv, null, comparisons))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(allOf(
                        containsString("não tem a(s) coluna(s): valor_errado"),
                        containsString("Colunas disponíveis: pedido_id, valor_total, status_pagamento"))));
    }

    /** Todos os erros de uma vez: o usuário corrige tudo numa rodada só. */
    @Test
    void variosErrosVoltamJuntos() throws Exception {
        String comparisons = """
                [{"left": "total amount", "right": "valor_total", "type": "DATE", "tolerance": 1}]
                """;
        postAs(arthur, rulesUrl, ruleJson("R", postgresId, "public.orders", erpCsv, "tabela", comparisons)
                .replace("\"frequencyMinutes\"", "\"timeZone\": \"Marte/Base\", \"frequencyMinutes\""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(allOf(
                        containsString("é um CSV: não informe tabela"),
                        containsString("\"tolerance\" só vale para NUMBER"),
                        containsString("nome(s) de coluna inválido(s) para PostgreSQL: total amount"),
                        containsString("Fuso horário inválido"))));
    }

    @Test
    void regraQueNaoVerificaNadaERecusada() throws Exception {
        postAs(arthur, rulesUrl, ruleJson("R", checkoutCsv, null, erpCsv, null, "[]")
                .replace("\"frequencyMinutes\"",
                        "\"checks\": {\"missingInRight\": false, \"missingInLeft\": false, \"duplicates\": false}, \"frequencyMinutes\""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("não verifica nada")));
    }

    @Test
    void mesmaFonteDosDoisLadosERecusada() throws Exception {
        postAs(arthur, rulesUrl, ruleJson("R", checkoutCsv, null, checkoutCsv, null, "[]"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("são iguais")));
    }

    @Test
    void frequenciaForaDoLimite() throws Exception {
        postAs(arthur, rulesUrl, ruleJson("R", checkoutCsv, null, erpCsv, null, "[]").replace("\"frequencyMinutes\": 60", "\"frequencyMinutes\": 1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.frequencyMinutes").exists());
    }

    @Test
    void nomeRepetidoRetorna409() throws Exception {
        postAs(arthur, rulesUrl, ruleJson("R", checkoutCsv, null, erpCsv, null, "[]")).andExpect(status().isCreated());
        postAs(arthur, rulesUrl, ruleJson("R", checkoutCsv, null, erpCsv, null, "[]")).andExpect(status().isConflict());
    }

    @Test
    void fonteDeOutroProjetoNaoEEncontrada() throws Exception {
        UUID other = createProject(arthur, "Outro");
        String otherUrl = projectsUrl(arthur.organizationId()) + "/" + other;
        // Caminho DEFINIDO ([0]) devolve o valor direto (String); com filtro ?() viria uma List.
        productionId = JsonPath.read(body(getAs(arthur, otherUrl)), "$.environments[0].id");
        String foreignCsv = uploadCsv(otherUrl, "Outro CSV", "pedido_id\n1\n");

        postAs(arthur, rulesUrl, ruleJson("R", checkoutCsv, null, foreignCsv, null, "[]"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("Fonte B não encontrada neste projeto")));
    }

    // ------------------------------------------------------ edição e agenda

    /** Desativar tira da agenda; reativar agenda para já (em vez de esperar o horário antigo). */
    @Test
    void desativarEReativarControlaAAgenda() throws Exception {
        String id = JsonPath.read(body(postAs(arthur, rulesUrl, ruleJson("R", checkoutCsv, null, erpCsv, null, "[]"))), "$.id");

        putAs(arthur, rulesUrl + "/" + id, ruleJson("R", checkoutCsv, null, erpCsv, null, "[]")
                .replace("\"frequencyMinutes\"", "\"enabled\": false, \"frequencyMinutes\""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.nextRunAt").value(nullValue()));

        putAs(arthur, rulesUrl + "/" + id, ruleJson("R renomeada", checkoutCsv, null, erpCsv, null, COMPARISONS))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("R renomeada"))
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.nextRunAt").exists())
                .andExpect(jsonPath("$.spec.comparisons", hasSize(2)));
    }

    /** ON DELETE RESTRICT: a fonte em uso não some levando as regras junto sem ninguém perceber. */
    @Test
    void fonteUsadaPorRegraNaoPodeSerApagada() throws Exception {
        String id = JsonPath.read(body(postAs(arthur, rulesUrl, ruleJson("R", checkoutCsv, null, erpCsv, null, "[]"))), "$.id");

        deleteAs(arthur, projectUrl + "/data-sources/" + erpCsv)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("usada por regras")));

        deleteAs(arthur, rulesUrl + "/" + id).andExpect(status().isNoContent());
        deleteAs(arthur, projectUrl + "/data-sources/" + erpCsv).andExpect(status().isNoContent());
    }

    // ------------------------------------------------- permissões e isolamento

    @Test
    void viewerLeMasNaoCria() throws Exception {
        postAs(arthur, rulesUrl, ruleJson("R", checkoutCsv, null, erpCsv, null, "[]")).andExpect(status().isCreated());
        Account maria = register("Maria");
        addMember(arthur.organizationId(), maria.userId(), Role.VIEWER);

        getAs(maria, rulesUrl).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)));
        postAs(maria, rulesUrl, ruleJson("Outra", checkoutCsv, null, erpCsv, null, "[]")).andExpect(status().isForbidden());
    }

    @Test
    void outraOrganizacaoNaoEnxergaAsRegras() throws Exception {
        String id = JsonPath.read(body(postAs(arthur, rulesUrl, ruleJson("R", checkoutCsv, null, erpCsv, null, "[]"))), "$.id");
        Account intrusa = register("Intrusa");

        getAs(intrusa, rulesUrl).andExpect(status().isNotFound());
        getAs(intrusa, rulesUrl + "/" + id).andExpect(status().isNotFound());
        deleteAs(intrusa, rulesUrl + "/" + id).andExpect(status().isNotFound());
    }

    // ------------------------------------------------------------ utilidades

    private static final String COMPARISONS = """
            [
              {"left": "total_amount", "right": "valor_total", "type": "NUMBER", "tolerance": 0.01},
              {"left": "payment_status", "right": "status_pagamento", "type": "STATUS",
               "statusMap": {"paid": "PAGO", "pending": "PENDENTE"}}
            ]
            """;

    private static String ruleJson(String name, String leftSource, String leftTable, String rightSource,
                                   String rightTable, String comparisons) {
        return """
                {"name": "%s",
                 "left":  {"sourceId": "%s"%s},
                 "right": {"sourceId": "%s"%s},
                 "key": {"left": "order_id", "right": "pedido_id"},
                 "comparisons": %s,
                 "frequencyMinutes": 60}
                """.formatted(name, leftSource, leftTable == null ? "" : ", \"table\": \"" + leftTable + "\"",
                rightSource, rightTable == null ? "" : ", \"table\": \"" + rightTable + "\"", comparisons);
    }

    private String uploadCsv(String projectUrl, String name, String content) throws Exception {
        String response = body(mvc.perform(multipart(projectUrl + "/data-sources/csv")
                        .file(new MockMultipartFile("file", name + ".csv", "text/csv", content.getBytes(StandardCharsets.UTF_8)))
                        .param("name", name)
                        .param("environmentId", productionId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + arthur.accessToken()))
                .andExpect(status().isCreated()));
        return JsonPath.read(response, "$.id");
    }
}
