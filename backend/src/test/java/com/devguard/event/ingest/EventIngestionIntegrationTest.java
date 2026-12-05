package com.devguard.event.ingest;

import com.devguard.organization.Role;
import com.devguard.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Ingestão de eventos ponta a ponta: chave de API -> POST /api/ingest/events
 * -> consulta pela API autenticada com JWT.
 */
class EventIngestionIntegrationTest extends IntegrationTest {

    private Account arthur;
    private UUID project;
    private String projectUrl;
    private String apiKey;

    @BeforeEach
    void setUp() throws Exception {
        arthur = register("Arthur");
        project = createProject(arthur, "Loja Virtual");
        projectUrl = projectsUrl(arthur.organizationId()) + "/" + project;
        apiKey = createApiKey(arthur, projectUrl);
    }

    // ------------------------------------------------------------- ingestão

    @Test
    void eventoValidoEhAceitoEApareceNaListagem() throws Exception {
        ingest(apiKey, event("evt-1", "order.created", "production"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.duplicate").value(false));

        getAs(arthur, projectUrl + "/events")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].name").value("order.created"))
                .andExpect(jsonPath("$.items[0].environment").value("production"))
                .andExpect(jsonPath("$.items[0].status").value("SUCCESS"));
    }

    /** Spec 6.5: duplicatas são identificadas sem virar eventos novos. */
    @Test
    void mesmoEventIdEnviadoDuasVezesViraUmEventoEUmaDuplicata() throws Exception {
        String first = body(ingest(apiKey, event("evt-1", "order.created", "production"))
                .andExpect(jsonPath("$.duplicate").value(false)));
        ingest(apiKey, event("evt-1", "order.created", "production"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.duplicate").value(true));

        String eventId = JsonPath.read(first, "$.id");
        getAs(arthur, projectUrl + "/events").andExpect(jsonPath("$.items", hasSize(1)));
        getAs(arthur, projectUrl + "/events/" + eventId)
                .andExpect(jsonPath("$.event.duplicateCount").value(1))
                .andExpect(jsonPath("$.payload.amount").value(150.5));
    }

    @Test
    void idempotenciaEhPorProjetoNaoGlobal() throws Exception {
        UUID outroProjeto = createProject(arthur, "Backoffice");
        String outraChave = createApiKey(arthur, projectsUrl(arthur.organizationId()) + "/" + outroProjeto);

        ingest(apiKey, event("evt-1", "order.created", "production")).andExpect(jsonPath("$.duplicate").value(false));
        ingest(outraChave, event("evt-1", "order.created", "production")).andExpect(jsonPath("$.duplicate").value(false));
    }

    @Test
    void chaveAusenteInvalidaOuRevogadaRetorna401() throws Exception {
        ingest(null, event("evt-1", "a.b", "production")).andExpect(status().isUnauthorized());
        ingest("dg_" + "x".repeat(43), event("evt-1", "a.b", "production")).andExpect(status().isUnauthorized());

        String keys = body(getAs(arthur, projectUrl + "/api-keys"));
        String keyId = JsonPath.read(keys, "$[0].id");
        deleteAs(arthur, projectUrl + "/api-keys/" + keyId).andExpect(status().isNoContent());

        ingest(apiKey, event("evt-1", "a.b", "production")).andExpect(status().isUnauthorized());
    }

    // ------------------------------------------------------------ rejeições

    /** Regra 9 da spec: eventos inválidos NÃO são descartados em silêncio. */
    @Test
    void eventoInvalidoEhRecusadoComTodosOsErrosERegistrado() throws Exception {
        String invalido = """
                {"eventId": "evt-x", "source": "checkout", "environment": "prod", "occurredAt": "%s"}
                """.formatted(Instant.now());

        ingest(apiKey, invalido)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasSize(2))); // name ausente + ambiente desconhecido

        getAs(arthur, projectUrl + "/rejected-events")
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].reason").value("Evento inválido"))
                .andExpect(jsonPath("$[0].rawBody").value(org.hamcrest.Matchers.containsString("evt-x")));
        getAs(arthur, projectUrl + "/events").andExpect(jsonPath("$.items", hasSize(0)));
    }

    @Test
    void jsonQuebradoTambemEhRegistrado() throws Exception {
        ingest(apiKey, "{ isso não é json").andExpect(status().isBadRequest());

        getAs(arthur, projectUrl + "/rejected-events")
                .andExpect(jsonPath("$[0].reason").value("JSON inválido"));
    }

    @Test
    void eventoDeFalhaPodeSerFiltrado() throws Exception {
        ingest(apiKey, event("evt-1", "payment.requested", "production"));
        ingest(apiKey, """
                {"eventId": "evt-2", "name": "payment.approved", "source": "gateway", "environment": "production",
                 "occurredAt": "%s", "status": "failure", "errorMessage": "Timeout no gateway"}
                """.formatted(Instant.now()));

        getAs(arthur, projectUrl + "/events?status=failure")
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].eventId").value("evt-2"));
    }

    // ----------------------------------------------------------- paginação

    @Test
    void paginacaoPorCursorPercorreTudoSemRepetir() throws Exception {
        for (int i = 1; i <= 5; i++) {
            ingest(apiKey, event("evt-" + i, "order.created", "production")).andExpect(status().isAccepted());
        }

        Set<String> vistos = new HashSet<>();
        String cursor = null;
        int paginas = 0;
        do {
            String url = projectUrl + "/events?limit=2" + (cursor == null ? "" : "&cursor=" + cursor);
            String page = body(getAs(arthur, url).andExpect(status().isOk()));
            List<String> ids = JsonPath.read(page, "$.items[*].eventId");
            vistos.addAll(ids);
            cursor = JsonPath.read(page, "$.nextCursor");
            paginas++;
        } while (cursor != null);

        assertThat(paginas).isEqualTo(3);           // 2 + 2 + 1
        assertThat(vistos).hasSize(5);              // nenhum repetido, nenhum perdido
    }

    @Test
    void cursorAdulteradoRetorna400() throws Exception {
        getAs(arthur, projectUrl + "/events?cursor=lixo").andExpect(status().isBadRequest());
    }

    // ------------------------------------------------- permissões e isolamento

    @Test
    void viewerListaMasNaoVePayloadNemGerenciaChaves() throws Exception {
        Account maria = register("Maria");
        addMember(arthur.organizationId(), maria.userId(), Role.VIEWER);
        String created = body(ingest(apiKey, event("evt-1", "order.created", "production")));
        String eventId = JsonPath.read(created, "$.id");

        getAs(maria, projectUrl + "/events").andExpect(status().isOk());
        getAs(maria, projectUrl + "/events/" + eventId).andExpect(status().isForbidden());
        getAs(maria, projectUrl + "/rejected-events").andExpect(status().isForbidden());
        postAs(maria, projectUrl + "/api-keys", json("name", "minha")).andExpect(status().isForbidden());
    }

    @Test
    void outraOrganizacaoNaoVeEventos() throws Exception {
        Account maria = register("Maria");
        String created = body(ingest(apiKey, event("evt-1", "order.created", "production")));
        String eventId = JsonPath.read(created, "$.id");

        getAs(maria, projectUrl + "/events").andExpect(status().isNotFound());
        getAs(maria, projectUrl + "/events/" + eventId).andExpect(status().isNotFound());

        // Nem pela URL da própria organização, com o id do projeto e do evento do Arthur.
        String viaMaria = projectsUrl(maria.organizationId()) + "/" + project;
        getAs(maria, viaMaria + "/events").andExpect(status().isNotFound());
        getAs(maria, viaMaria + "/events/" + eventId).andExpect(status().isNotFound());
    }

    @Test
    void listagemDeChavesNuncaMostraAChaveCompleta() throws Exception {
        String keys = body(getAs(arthur, projectUrl + "/api-keys").andExpect(status().isOk()));

        assertThat(keys).doesNotContain(apiKey);
        getAs(arthur, projectUrl + "/api-keys")
                .andExpect(jsonPath("$[*].prefix", hasItem(apiKey.substring(0, 11))));
    }

    // ------------------------------------------------------------ utilidades

    private String createApiKey(Account account, String url) throws Exception {
        String response = body(postAs(account, url + "/api-keys", json("name", "backend"))
                .andExpect(status().isCreated()));
        return JsonPath.read(response, "$.key");
    }

    private ResultActions ingest(String key, String body) throws Exception {
        var request = post("/api/ingest/events").contentType(MediaType.APPLICATION_JSON).content(body);
        if (key != null) {
            request.header("X-API-Key", key);
        }
        return mvc.perform(request);
    }

    private static String event(String eventId, String name, String environment) {
        return """
                {"eventId": "%s", "name": "%s", "source": "checkout", "environment": "%s",
                 "correlationId": "order-1", "occurredAt": "%s", "payload": {"amount": 150.5}}
                """.formatted(eventId, name, environment, Instant.now().minusSeconds(1));
    }
}
