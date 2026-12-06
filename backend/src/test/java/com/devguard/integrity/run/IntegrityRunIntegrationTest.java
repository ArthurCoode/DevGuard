package com.devguard.integrity.run;

import com.devguard.organization.Role;
import com.devguard.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Motor de verificação ponta a ponta (spec 7.5, 7.6 e 7.7): executa regras de
 * verdade, contra CSVs e contra um PostgreSQL de verdade (o do Testcontainers).
 *
 * Cenário base (checkout x ERP):
 *   pedido 1: valor diferente (10,00 x 9,00)   -> VALUE_MISMATCH
 *   pedido 2: só existe no checkout            -> MISSING_IN_RIGHT
 *   pedido 3: status diferente (paid x PENDENTE)-> STATUS_MISMATCH
 *   pedido 4: tudo certo                        -> válido
 */
class IntegrityRunIntegrationTest extends IntegrationTest {

    private static final String READ_USER = "devguard_integridade";
    private static final String READ_PASSWORD = "Integr1d@de-Do-Teste-4c8e";

    private static final String CHECKOUT = """
            order_id;total_amount;payment_status
            1;10,00;paid
            2;20,00;paid
            3;30,00;paid
            4;40,00;pending
            """;
    private static final String ERP = """
            pedido_id;valor_total;status_pagamento
            1;9,00;PAGO
            3;30,00;PENDENTE
            4;40,00;PENDENTE
            """;
    private static final String COMPARISONS = """
            [
              {"left": "total_amount", "right": "valor_total", "type": "NUMBER", "tolerance": 0.01},
              {"left": "payment_status", "right": "status_pagamento", "type": "STATUS",
               "statusMap": {"paid": "PAGO", "pending": "PENDENTE"}}
            ]
            """;

    @Autowired
    private PostgreSQLContainer postgres;

    @Autowired
    private IntegrityVerificationJob job;

    private Account arthur;
    private String projectUrl;
    private String productionId;
    private String checkoutCsv;
    private String erpCsv;

    @BeforeEach
    void setUp() throws Exception {
        arthur = register("Arthur");
        UUID projectId = createProject(arthur, "Loja");
        projectUrl = projectsUrl(arthur.organizationId()) + "/" + projectId;
        List<String> production = JsonPath.read(body(getAs(arthur, projectUrl)),
                "$.environments[?(@.slug == 'production')].id");
        productionId = production.getFirst();
        checkoutCsv = uploadCsv("Checkout", CHECKOUT);
        erpCsv = uploadCsv("ERP", ERP);
    }

    // ------------------------------------------------------------- execução

    @Test
    void execucaoManualRegistraNumerosEDivergencias() throws Exception {
        String ruleId = createRule("Pedidos x ERP", checkoutCsv, null, erpCsv, null);

        postAs(arthur, runUrl(ruleId), "{}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.trigger").value("MANUAL"))
                .andExpect(jsonPath("$.leftSource").value("Checkout (CSV)"))
                .andExpect(jsonPath("$.leftRows").value(4))
                .andExpect(jsonPath("$.rightRows").value(3))
                .andExpect(jsonPath("$.analyzed").value(4))
                .andExpect(jsonPath("$.valid").value(1))
                .andExpect(jsonPath("$.divergences").value(3))
                .andExpect(jsonPath("$.newDivergences").value(3))
                .andExpect(jsonPath("$.finishedAt").exists())
                .andExpect(jsonPath("$.error").value(nullValue()));

        getAs(arthur, divergencesUrl() + "?ruleId=" + ruleId)
                .andExpect(jsonPath("$.items", hasSize(3)))
                .andExpect(jsonPath("$.items[*].type").value(containsInAnyOrder(
                        "VALUE_MISMATCH", "MISSING_IN_RIGHT", "STATUS_MISMATCH")))
                .andExpect(jsonPath("$.items[?(@.type == 'VALUE_MISMATCH')].recordKey").value("1"))
                .andExpect(jsonPath("$.items[?(@.type == 'VALUE_MISMATCH')].leftValue").value("10,00"))
                .andExpect(jsonPath("$.items[?(@.type == 'VALUE_MISMATCH')].rightValue").value("9,00"))
                .andExpect(jsonPath("$.items[?(@.type == 'MISSING_IN_RIGHT')].severity").value("HIGH"))
                .andExpect(jsonPath("$.items[?(@.type == 'STATUS_MISMATCH')].status").value("NEW"));

        // Histórico: cada divergência nasce com um evento DETECTED.
        assertEquals(3, countEvents(ruleId, "DETECTED"));
    }

    /** O coração da deduplicação: rodar de novo não cria divergências novas. */
    @Test
    void mesmaDivergenciaEmDuasExecucoesViraUmRegistroSo() throws Exception {
        String ruleId = createRule("R", checkoutCsv, null, erpCsv, null);
        postAs(arthur, runUrl(ruleId), "{}").andExpect(status().isOk());

        postAs(arthur, runUrl(ruleId), "{}")
                .andExpect(jsonPath("$.divergences").value(3))
                .andExpect(jsonPath("$.newDivergences").value(0));

        getAs(arthur, divergencesUrl() + "?ruleId=" + ruleId)
                .andExpect(jsonPath("$.items", hasSize(3)))
                .andExpect(jsonPath("$.items[*].occurrenceCount").value(containsInAnyOrder(2, 2, 2)));

        getAs(arthur, runUrl(ruleId) + "s")
                .andExpect(jsonPath("$", hasSize(2)));
    }

    /**
     * Corrigiu o dado: a divergência SOME (still_present = false), mas o status
     * continua o que era — resolver é decisão humana. Se o problema voltar,
     * ela reaparece no mesmo registro; se estava RESOLVIDA, reabre como NEW.
     */
    @Test
    void divergenciaCorrigidaSomeEQuandoVoltaReaparece() throws Exception {
        String ruleId = createRule("R", checkoutCsv, null, erpCsv, null);
        postAs(arthur, runUrl(ruleId), "{}").andExpect(status().isOk());

        setErpValue("1", "10,00"); // alguém corrigiu o ERP
        postAs(arthur, runUrl(ruleId), "{}")
                .andExpect(jsonPath("$.divergences").value(2))
                .andExpect(jsonPath("$.cleared").value(1));
        getAs(arthur, divergencesUrl() + "?ruleId=" + ruleId + "&stillPresent=false")
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].recordKey").value("1"))
                .andExpect(jsonPath("$.items[0].status").value("NEW"))
                .andExpect(jsonPath("$.items[0].clearedAt").exists());

        // Alguém marcou como resolvida (o fluxo pela API chega na etapa 2.4)...
        jdbc.update("UPDATE divergences SET status = 'RESOLVED' WHERE rule_id = ?::uuid AND record_key = '1'", ruleId);
        setErpValue("1", "8,00"); // ...e o problema voltou.
        postAs(arthur, runUrl(ruleId), "{}")
                .andExpect(jsonPath("$.reappeared").value(1))
                .andExpect(jsonPath("$.newDivergences").value(0));

        getAs(arthur, divergencesUrl() + "?ruleId=" + ruleId + "&status=NEW&stillPresent=true")
                .andExpect(jsonPath("$.items[?(@.recordKey == '1')].rightValue").value("8,00"))
                // Filtro [?()] sempre devolve uma LISTA: [null], não null. Por isso contains(nullValue()).
                .andExpect(jsonPath("$.items[?(@.recordKey == '1')].clearedAt").value(contains(nullValue())));
        assertEquals(1, countEvents(ruleId, "CLEARED"));
        assertEquals(1, countEvents(ruleId, "REAPPEARED"));
    }

    @Test
    void segundaExecucaoSimultaneaDa409() throws Exception {
        String ruleId = createRule("R", checkoutCsv, null, erpCsv, null);
        // Simula uma execução em andamento (o job pegou a regra neste instante).
        jdbc.update("""
                INSERT INTO integrity_runs (organization_id, project_id, rule_id, trigger, status,
                                            left_source_label, right_source_label)
                SELECT organization_id, project_id, id, 'SCHEDULED', 'RUNNING', 'a', 'b'
                FROM integrity_rules WHERE id = ?::uuid
                """, ruleId);

        postAs(arthur, runUrl(ruleId), "{}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("já está em execução")));
    }

    /** O job pega a regra vencida, roda e já agenda a próxima. */
    @Test
    void jobExecutaRegrasVencidasEAgendaAProxima() throws Exception {
        String ruleId = createRule("R", checkoutCsv, null, erpCsv, null);
        // O banco é compartilhado pela suíte: empurra as regras dos OUTROS testes para longe.
        jdbc.update("UPDATE integrity_rules SET next_run_at = now() + interval '1 day' WHERE id <> ?::uuid", ruleId);
        jdbc.update("UPDATE integrity_rules SET next_run_at = now() - interval '1 minute' WHERE id = ?::uuid", ruleId);

        assertEquals(1, job.runOnce());
        assertEquals(0, job.runOnce()); // já foi reagendada: não roda de novo

        getAs(arthur, runUrl(ruleId) + "s")
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].trigger").value("SCHEDULED"))
                .andExpect(jsonPath("$[0].status").value("SUCCEEDED"));
        Boolean scheduled = jdbc.queryForObject("""
                SELECT next_run_at > now() + interval '59 minutes' AND last_run_at IS NOT NULL
                FROM integrity_rules WHERE id = ?::uuid
                """, Boolean.class, ruleId);
        assertTrue(scheduled);
    }

    @Test
    void execucaoTravadaHaMuitoTempoViraFalha() throws Exception {
        String ruleId = createRule("R", checkoutCsv, null, erpCsv, null);
        jdbc.update("""
                INSERT INTO integrity_runs (organization_id, project_id, rule_id, trigger, status, started_at,
                                            left_source_label, right_source_label)
                SELECT organization_id, project_id, id, 'SCHEDULED', 'RUNNING', now() - interval '2 hours', 'a', 'b'
                FROM integrity_rules WHERE id = ?::uuid
                """, ruleId);
        jdbc.update("UPDATE integrity_rules SET next_run_at = now() + interval '1 day'");

        job.scheduledRun();

        getAs(arthur, runUrl(ruleId) + "s")
                .andExpect(jsonPath("$[0].status").value("FAILED"))
                .andExpect(jsonPath("$[0].error").value(containsString("interrompida")));
        postAs(arthur, runUrl(ruleId), "{}").andExpect(status().isOk()); // regra liberada de novo
    }

    // ------------------------------------------------------------ PostgreSQL

    /** Banco "do cliente" de verdade, lido por um usuário SÓ DE LEITURA. */
    @Test
    void comparaCsvComTabelaDoPostgres() throws Exception {
        String table = "erp_pedidos_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        createReadOnlyUser();
        jdbc.execute("CREATE TABLE public." + table + " (pedido_id INTEGER PRIMARY KEY, valor_total NUMERIC(12, 2), "
                + "status_pagamento TEXT, observacao TEXT)");
        jdbc.execute("INSERT INTO public." + table + " VALUES (1, 9.00, 'PAGO', 'x'), (3, 30.00, 'PENDENTE', 'y'), "
                + "(4, 40.00, 'PENDENTE', 'z')");
        jdbc.execute("GRANT SELECT ON public." + table + " TO " + READ_USER);
        String erpDb = createPostgresSource("ERP banco");

        String ruleId = createRule("CSV x banco", checkoutCsv, null, erpDb, "public." + table);
        postAs(arthur, runUrl(ruleId), "{}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.rightSource").value("ERP banco (PostgreSQL) · public." + table))
                .andExpect(jsonPath("$.rightRows").value(3))
                .andExpect(jsonPath("$.divergences").value(3));

        // numeric chega como texto "9.00" (via ::text) e o comparador entende os dois formatos.
        getAs(arthur, divergencesUrl() + "?ruleId=" + ruleId)
                .andExpect(jsonPath("$.items[?(@.type == 'VALUE_MISMATCH')].rightValue").value("9.00"));
    }

    @Test
    void tabelaInexistenteViraExecucaoComFalhaExplicada() throws Exception {
        createReadOnlyUser();
        String erpDb = createPostgresSource("ERP banco");
        String ruleId = createRule("R", checkoutCsv, null, erpDb, "public.tabela_que_nao_existe");

        postAs(arthur, runUrl(ruleId), "{}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.error").value(containsString("não existe")))
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.not(containsString(READ_PASSWORD))));
    }

    // ------------------------------------------------------------ permissões

    @Test
    void viewerVeDivergenciasSemValoresEDeveloperVeTudo() throws Exception {
        String ruleId = createRule("R", checkoutCsv, null, erpCsv, null);
        postAs(arthur, runUrl(ruleId), "{}").andExpect(status().isOk());

        Account viewer = register("Visitante");
        addMember(arthur.organizationId(), viewer.userId(), Role.VIEWER);
        getAs(viewer, divergencesUrl())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(3)))
                .andExpect(jsonPath("$.items[0].leftValue").value(nullValue()))
                .andExpect(jsonPath("$.items[0].valuesHidden").value(true));
        getAs(viewer, runUrl(ruleId) + "s").andExpect(status().isOk());

        Account dev = register("Dev");
        addMember(arthur.organizationId(), dev.userId(), Role.DEVELOPER);
        getAs(dev, divergencesUrl() + "?status=NEW")
                .andExpect(jsonPath("$.items[?(@.type == 'VALUE_MISMATCH')].leftValue").value("10,00"))
                .andExpect(jsonPath("$.items[0].valuesHidden").value(false));
        postAs(dev, runUrl(ruleId), "{}").andExpect(status().isForbidden());

        Account intrusa = register("Intrusa");
        getAs(intrusa, divergencesUrl()).andExpect(status().isNotFound());
        postAs(intrusa, runUrl(ruleId), "{}").andExpect(status().isNotFound());
    }

    @Test
    void excluirRegraLevaJuntoExecucoesEDivergencias() throws Exception {
        String ruleId = createRule("R", checkoutCsv, null, erpCsv, null);
        postAs(arthur, runUrl(ruleId), "{}").andExpect(status().isOk());

        deleteAs(arthur, projectUrl + "/integrity-rules/" + ruleId).andExpect(status().isNoContent());

        Integer left = jdbc.queryForObject("""
                SELECT (SELECT count(*) FROM integrity_runs WHERE rule_id = ?::uuid)
                     + (SELECT count(*) FROM divergences WHERE rule_id = ?::uuid)
                """, Integer.class, ruleId, ruleId);
        assertEquals(0, left);
    }

    // ----------------------------------------------------------------- apoio

    private String runUrl(String ruleId) {
        return projectUrl + "/integrity-rules/" + ruleId + "/run";
    }

    private String divergencesUrl() {
        return projectUrl + "/divergences";
    }

    private String createRule(String name, String leftSource, String leftTable, String rightSource,
                              String rightTable) throws Exception {
        String json = """
                {"name": "%s",
                 "left":  {"sourceId": "%s"%s},
                 "right": {"sourceId": "%s"%s},
                 "key": {"left": "order_id", "right": "pedido_id"},
                 "comparisons": %s,
                 "frequencyMinutes": 60}
                """.formatted(name, leftSource, leftTable == null ? "" : ", \"table\": \"" + leftTable + "\"",
                rightSource, rightTable == null ? "" : ", \"table\": \"" + rightTable + "\"", COMPARISONS);
        return JsonPath.read(body(postAs(arthur, projectUrl + "/integrity-rules", json)
                .andExpect(status().isCreated())), "$.id");
    }

    private String uploadCsv(String name, String content) throws Exception {
        String response = body(mvc.perform(multipart(projectUrl + "/data-sources/csv")
                        .file(new MockMultipartFile("file", name + ".csv", "text/csv",
                                content.getBytes(StandardCharsets.UTF_8)))
                        .param("name", name)
                        .param("environmentId", productionId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + arthur.accessToken()))
                .andExpect(status().isCreated()));
        return JsonPath.read(response, "$.id");
    }

    /** Simula a correção (ou a volta) do dado no ERP alterando a linha importada. */
    private void setErpValue(String pedidoId, String valor) {
        int updated = jdbc.update("""
                UPDATE csv_rows SET data = jsonb_set(data, '{valor_total}', to_jsonb(?::text))
                WHERE source_id = ?::uuid AND data->>'pedido_id' = ?
                """, valor, erpCsv, pedidoId);
        assertEquals(1, updated);
    }

    private int countEvents(String ruleId, String action) {
        Integer count = jdbc.queryForObject("""
                SELECT count(*) FROM divergence_events e JOIN divergences d ON d.id = e.divergence_id
                WHERE d.rule_id = ?::uuid AND e.action = ?
                """, Integer.class, ruleId, action);
        return count == null ? 0 : count;
    }

    private void createReadOnlyUser() {
        jdbc.execute("""
                DO $$
                BEGIN
                    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '%s') THEN
                        CREATE ROLE %s LOGIN PASSWORD '%s';
                    END IF;
                END $$
                """.formatted(READ_USER, READ_USER, READ_PASSWORD));
    }

    private String createPostgresSource(String name) throws Exception {
        String json = """
                {"name": "%s", "environmentId": "%s", "host": "%s", "port": %d,
                 "database": "%s", "username": "%s", "password": "%s", "sslMode": "disable"}
                """.formatted(name, productionId, postgres.getHost(), postgres.getFirstMappedPort(),
                postgres.getDatabaseName(), READ_USER, READ_PASSWORD);
        return JsonPath.read(body(postAs(arthur, projectUrl + "/data-sources", json)
                .andExpect(status().isCreated())), "$.id");
    }
}
