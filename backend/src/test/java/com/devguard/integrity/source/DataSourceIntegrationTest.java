package com.devguard.integrity.source;

import com.devguard.organization.Role;
import com.devguard.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Fontes de dados ponta a ponta (spec 7.2 e 14.2).
 *
 * O "banco do cliente" nos testes é o próprio PostgreSQL do Testcontainers:
 * um servidor de verdade, com usuário e senha de verdade. Como ele roda em
 * localhost, os testes ligam devguard.data-sources.allow-private-networks
 * (ver IntegrationTest). O bloqueio de redes internas é testado à parte, em
 * NetworkGuardTest, sem rede nenhuma.
 *
 * Usamos um usuário SÓ DE LEITURA criado para o teste — o mesmo que vamos
 * recomendar aos clientes — com uma senha ÚNICA. Num teste de "a senha não
 * pode vazar", o segredo precisa ser um valor que não apareça em nenhum outro
 * campo; senão o teste falha à toa (ou passa sem provar nada).
 */
class DataSourceIntegrationTest extends IntegrationTest {

    private static final String READ_USER = "devguard_leitura";
    private static final String READ_PASSWORD = "S3nh@-Unic@-Do-Teste-7f3a91";

    @Autowired
    private PostgreSQLContainer postgres;

    private Account arthur;
    private String sourcesUrl;
    private String productionId;

    @BeforeEach
    void setUp() throws Exception {
        // O "jdbc" dos testes aponta para o mesmo container: criamos o usuário de leitura nele.
        jdbc.execute("""
                DO $$
                BEGIN
                    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '%s') THEN
                        CREATE ROLE %s LOGIN PASSWORD '%s';
                    END IF;
                END $$
                """.formatted(READ_USER, READ_USER, READ_PASSWORD));
        jdbc.execute("GRANT SELECT ON ALL TABLES IN SCHEMA public TO " + READ_USER);

        arthur = register("Arthur");
        UUID projectId = createProject(arthur, "Loja");
        String projectUrl = projectsUrl(arthur.organizationId()) + "/" + projectId;
        sourcesUrl = projectUrl + "/data-sources";
        List<String> production = JsonPath.read(body(getAs(arthur, projectUrl)),
                "$.environments[?(@.slug == 'production')].id");
        productionId = production.getFirst();
    }

    // ---------------------------------------------------------- PostgreSQL

    @Test
    void conexaoValidaFicaConnectedEListaAsTabelas() throws Exception {
        String id = createPostgres("ERP", READ_PASSWORD);

        postAs(arthur, sourcesUrl + "/" + id + "/test", "{}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.status").value("CONNECTED"))
                .andExpect(jsonPath("$.serverVersion").value(containsString("17")))
                .andExpect(jsonPath("$.tables").value(hasItem("public.events")));

        getAs(arthur, sourcesUrl + "/" + id)
                .andExpect(jsonPath("$.status").value("CONNECTED"))
                .andExpect(jsonPath("$.lastTestedAt").exists())
                .andExpect(jsonPath("$.lastUsedAt").exists());
    }

    @Test
    void senhaErradaFicaFailedComMensagemClara() throws Exception {
        String id = createPostgres("ERP", "senha-errada");

        postAs(arthur, sourcesUrl + "/" + id + "/test", "{}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.error").value(containsString("Usuário ou senha incorretos")));

        getAs(arthur, sourcesUrl + "/" + id)
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.lastTestError").value(containsString("senha")));
    }

    @Test
    void bancoInexistenteTemMensagemPropria() throws Exception {
        String id = body(postAs(arthur, sourcesUrl, postgresJson("ERP", READ_PASSWORD, "nao_existe"))
                .andExpect(status().isCreated()));
        postAs(arthur, sourcesUrl + "/" + JsonPath.read(id, "$.id") + "/test", "{}")
                .andExpect(jsonPath("$.error").value(containsString("não existe")));
    }

    /** spec 14.2: credenciais "nunca exibidas integralmente após o cadastro". */
    @Test
    void senhaNuncaSaiNaApiEFicaCifradaNoBanco() throws Exception {
        String id = createPostgres("ERP", READ_PASSWORD);

        String response = body(getAs(arthur, sourcesUrl + "/" + id));
        assertThat(response).doesNotContain(READ_PASSWORD);
        assertThat(response).contains("\"passwordSet\":true");
        assertThat(body(getAs(arthur, sourcesUrl))).doesNotContain(READ_PASSWORD);

        String stored = jdbc.queryForObject("SELECT password_ciphertext FROM data_sources WHERE id = ?::uuid",
                String.class, id);
        assertThat(stored).startsWith("v1:").doesNotContain(READ_PASSWORD);

        // A auditoria registra o cadastro, mas também sem a senha.
        String audit = jdbc.queryForObject("SELECT metadata::text FROM audit_logs WHERE target_id = ?::uuid LIMIT 1",
                String.class, id);
        assertThat(audit).doesNotContain(READ_PASSWORD);
    }

    @Test
    void trocarASenhaVoltaParaUntestedEPassaAFuncionar() throws Exception {
        String id = createPostgres("ERP", "senha-errada");
        postAs(arthur, sourcesUrl + "/" + id + "/test", "{}").andExpect(jsonPath("$.ok").value(false));

        patchAs(arthur, sourcesUrl + "/" + id, "{\"password\": \"" + READ_PASSWORD + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNTESTED"))
                .andExpect(jsonPath("$.postgres.passwordUpdatedAt").exists());

        postAs(arthur, sourcesUrl + "/" + id + "/test", "{}").andExpect(jsonPath("$.ok").value(true));
    }

    @Test
    void validacaoDoCadastro() throws Exception {
        postAs(arthur, sourcesUrl, """
                {"name": "X", "environmentId": "%s", "host": "db.com/?ssl=0", "port": 99999,
                 "database": "a b", "username": "u", "password": "p"}
                """.formatted(productionId))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.host").exists())
                .andExpect(jsonPath("$.errors.port").exists())
                .andExpect(jsonPath("$.errors.database").exists());

        createPostgres("ERP", "x");
        postAs(arthur, sourcesUrl, postgresJson("ERP", "x", postgres.getDatabaseName()))
                .andExpect(status().isConflict());
    }

    @Test
    void ambienteDeOutroProjetoERecusado() throws Exception {
        UUID otherProject = createProject(arthur, "Outro");
        String otherEnv = JsonPath.read(body(getAs(arthur, projectsUrl(arthur.organizationId()) + "/" + otherProject)),
                "$.environments[0].id");
        postAs(arthur, sourcesUrl, postgresJson("ERP", "x", postgres.getDatabaseName()).replace(productionId, otherEnv))
                .andExpect(status().isBadRequest());
    }

    // ----------------------------------------------------------------- CSV

    @Test
    void importaCsvDoExcelEMostraPrevia() throws Exception {
        String csv = "pedido_id;valor_total;situação\r\n1001;199,90;pago\r\n1002;\"1.050,00\";pendente\r\n";
        String created = body(uploadCsv(arthur, "Pedidos do ERP", "pedidos.csv", csv.getBytes(Charset.forName("windows-1252")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("CSV"))
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.csv.fileName").value("pedidos.csv"))
                .andExpect(jsonPath("$.csv.rowCount").value(2))
                .andExpect(jsonPath("$.csv.columns[2]").value("situação")));
        String id = JsonPath.read(created, "$.id");

        getAs(arthur, sourcesUrl + "/" + id + "/preview")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRows").value(2))
                .andExpect(jsonPath("$.rows", hasSize(2)))
                .andExpect(jsonPath("$.rows[1].valor_total").value("1.050,00"))
                .andExpect(jsonPath("$.rows[0]['situação']").value("pago"));
    }

    @Test
    void csvInvalidoDiz400ComALinha() throws Exception {
        uploadCsv(arthur, "Quebrado", "x.csv", "a,b\n1,2\n3\n".getBytes(StandardCharsets.UTF_8))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("Linha 3")));
    }

    @Test
    void removerFonteCsvApagaAsLinhas() throws Exception {
        String id = JsonPath.read(body(uploadCsv(arthur, "Pedidos", "p.csv", "a\n1\n2".getBytes(StandardCharsets.UTF_8))
                .andExpect(status().isCreated())), "$.id");
        deleteAs(arthur, sourcesUrl + "/" + id).andExpect(status().isNoContent());

        Integer rows = jdbc.queryForObject("SELECT count(*) FROM csv_rows WHERE source_id = ?::uuid", Integer.class, id);
        assertThat(rows).isZero();
        getAs(arthur, sourcesUrl + "/" + id).andExpect(status().isNotFound());
    }

    // ------------------------------------------------- permissões e isolamento

    @Test
    void viewerVeAListaMasNaoAPreviaNemAltera() throws Exception {
        String id = JsonPath.read(body(uploadCsv(arthur, "Pedidos", "p.csv", "a\n1".getBytes(StandardCharsets.UTF_8))), "$.id");
        Account maria = register("Maria");
        addMember(arthur.organizationId(), maria.userId(), Role.VIEWER);

        getAs(maria, sourcesUrl).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)));
        getAs(maria, sourcesUrl + "/" + id + "/preview").andExpect(status().isForbidden());
        postAs(maria, sourcesUrl, postgresJson("X", "x", "db")).andExpect(status().isForbidden());
        deleteAs(maria, sourcesUrl + "/" + id).andExpect(status().isForbidden());
    }

    @Test
    void developerVeAPreviaMasNaoTestaConexao() throws Exception {
        String csvId = JsonPath.read(body(uploadCsv(arthur, "Pedidos", "p.csv", "a\n1".getBytes(StandardCharsets.UTF_8))), "$.id");
        String pgId = createPostgres("ERP", READ_PASSWORD);
        Account joao = register("Joao");
        addMember(arthur.organizationId(), joao.userId(), Role.DEVELOPER);

        getAs(joao, sourcesUrl + "/" + csvId + "/preview").andExpect(status().isOk());
        postAs(joao, sourcesUrl + "/" + pgId + "/test", "{}").andExpect(status().isForbidden());
    }

    @Test
    void outraOrganizacaoNaoEnxergaAsFontes() throws Exception {
        String id = createPostgres("ERP", READ_PASSWORD);
        Account intrusa = register("Intrusa");

        getAs(intrusa, sourcesUrl).andExpect(status().isNotFound());
        getAs(intrusa, sourcesUrl + "/" + id).andExpect(status().isNotFound());
        postAs(intrusa, sourcesUrl + "/" + id + "/test", "{}").andExpect(status().isNotFound());
    }

    @Test
    void responsavelPrecisaSerMembro() throws Exception {
        Account estranho = register("Estranho");
        postAs(arthur, sourcesUrl, postgresJson("ERP", "x", "db")
                .replace("\"username\"", "\"ownerUserId\": \"" + estranho.userId() + "\", \"username\""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("membro")));
    }

    // ------------------------------------------------------------ utilidades

    private String createPostgres(String name, String password) throws Exception {
        String response = body(postAs(arthur, sourcesUrl, postgresJson(name, password, postgres.getDatabaseName()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("UNTESTED"))
                .andExpect(jsonPath("$.postgres.passwordSet").value(true)));
        return JsonPath.read(response, "$.id");
    }

    private String postgresJson(String name, String password, String database) {
        return """
                {"name": "%s", "environmentId": "%s", "host": "%s", "port": %d,
                 "database": "%s", "username": "%s", "password": "%s", "sslMode": "disable"}
                """.formatted(name, productionId, postgres.getHost(), postgres.getFirstMappedPort(),
                database, READ_USER, password);
    }

    private ResultActions uploadCsv(Account account, String name, String fileName, byte[] content) throws Exception {
        return mvc.perform(multipart(sourcesUrl + "/csv")
                .file(new MockMultipartFile("file", fileName, "text/csv", content))
                .param("name", name)
                .param("environmentId", productionId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + account.accessToken()));
    }
}
