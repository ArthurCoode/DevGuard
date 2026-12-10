package com.devguard.support;

import com.devguard.TestcontainersConfiguration;
import com.devguard.organization.Role;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Aplicação inteira + PostgreSQL real; MockMvc passa por todos os filtros, inclusive o Spring Security.
 * O banco é compartilhado pela suíte: cada teste cria usuários com e-mail único.
 * Os jobs só rodam quando o teste chama runOnce(): rodando sozinhos, poderiam travar (SKIP LOCKED)
 * a operação que o teste confere e gerar falhas intermitentes.
 */
@SpringBootTest(properties = {
        IntegrationTest.DISABLE_SEQUENCES_JOB,
        IntegrationTest.DISABLE_ALERTS_JOB,
        IntegrationTest.DISABLE_INTEGRITY_JOB,
        IntegrationTest.DISABLE_ALERT_EMAILS,
        IntegrationTest.ALLOW_LOCAL_DATA_SOURCES,
        IntegrationTest.DISABLE_RETENTION_JOB
})
@Import(TestcontainersConfiguration.class)
public abstract class IntegrationTest {

    /** Adiam a 1ª execução automática dos jobs para daqui a 1 hora (nunca durante os testes). */
    public static final String DISABLE_SEQUENCES_JOB = "devguard.sequences.initial-delay-ms=3600000";
    public static final String DISABLE_ALERTS_JOB = "devguard.alerts.initial-delay-ms=3600000";
    public static final String DISABLE_INTEGRITY_JOB = "devguard.integrity.initial-delay-ms=3600000";

    public static final String DISABLE_ALERT_EMAILS = "devguard.alerts.email.enabled=false";

    public static final String ALLOW_LOCAL_DATA_SOURCES = "devguard.data-sources.allow-private-networks=true";

    /** O job de retenção roda de madrugada; nos testes, só quando o teste chama runOnce(). */
    public static final String DISABLE_RETENTION_JOB = "devguard.retention.enabled=false";

    protected static final String PASSWORD = "senha-de-teste-123";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    protected JdbcTemplate jdbc;

    protected MockMvc mvc;

    @BeforeEach
    void setUpMockMvc() {
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .apply(springSecurity())
                .build();
    }

    protected record Account(String email, String accessToken, String refreshToken,
                             UUID userId, UUID organizationId) {
    }

    protected Account register(String name) throws Exception {
        String email = name.toLowerCase() + "-" + UUID.randomUUID() + "@test.dev";
        String response = body(mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json("name", name, "email", email, "password", PASSWORD,
                                "organizationName", "Empresa de " + name)))
                .andExpect(status().isCreated()));

        String accessToken = JsonPath.read(response, "$.accessToken");
        String refreshToken = JsonPath.read(response, "$.refreshToken");

        String me = body(mvc.perform(get("/api/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isOk()));

        return new Account(email, accessToken, refreshToken,
                UUID.fromString(JsonPath.read(me, "$.id")),
                UUID.fromString(JsonPath.read(me, "$.organizations[0].id")));
    }

    /** Direto no banco: mais rápido que o fluxo de convite, que tem testes próprios. */
    protected void addMember(UUID organizationId, UUID userId, Role role) {
        jdbc.update("insert into memberships (organization_id, user_id, role) values (?, ?, ?)",
                organizationId, userId, role.name());
    }

    protected void changeRole(UUID organizationId, UUID userId, Role role) {
        jdbc.update("update memberships set role = ? where organization_id = ? and user_id = ?",
                role.name(), organizationId, userId);
    }

    protected String projectsUrl(UUID organizationId) {
        return "/api/organizations/" + organizationId + "/projects";
    }

    protected UUID createProject(Account account, String name) throws Exception {
        String response = body(postAs(account, projectsUrl(account.organizationId()), json("name", name))
                .andExpect(status().isCreated()));
        return UUID.fromString(JsonPath.read(response, "$.id"));
    }

    protected String createApiKey(Account account, String projectUrl) throws Exception {
        String response = body(postAs(account, projectUrl + "/api-keys", json("name", "backend"))
                .andExpect(status().isCreated()));
        return JsonPath.read(response, "$.key");
    }

    protected ResultActions ingest(String apiKey, String jsonBody) throws Exception {
        MockHttpServletRequestBuilder request = post("/api/ingest/events")
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonBody);
        if (apiKey != null) {
            request.header("X-API-Key", apiKey);
        }
        return mvc.perform(request);
    }

    protected ResultActions getAs(Account account, String url) throws Exception {
        return mvc.perform(authenticated(get(url), account));
    }

    protected ResultActions postAs(Account account, String url, String jsonBody) throws Exception {
        return mvc.perform(authenticated(post(url), account)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonBody));
    }

    protected ResultActions patchAs(Account account, String url, String jsonBody) throws Exception {
        return mvc.perform(authenticated(patch(url), account)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonBody));
    }

    protected ResultActions putAs(Account account, String url, String jsonBody) throws Exception {
        return mvc.perform(authenticated(put(url), account)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonBody));
    }

    protected ResultActions deleteAs(Account account, String url) throws Exception {
        return mvc.perform(authenticated(delete(url), account));
    }

    protected ResultActions postPublic(String url, String jsonBody) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(jsonBody));
    }

    private MockHttpServletRequestBuilder authenticated(MockHttpServletRequestBuilder request, Account account) {
        return account == null ? request : request.header(HttpHeaders.AUTHORIZATION, "Bearer " + account.accessToken());
    }

    /** UTF-8: o padrão do servlet seria ISO-8859-1. */
    protected static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    protected static String json(String... keysAndValues) {
        StringBuilder sb = new StringBuilder("{");
        for (int i = 0; i < keysAndValues.length; i += 2) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('"').append(escape(keysAndValues[i])).append("\":\"")
                    .append(escape(keysAndValues[i + 1])).append('"');
        }
        return sb.append('}').toString();
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
