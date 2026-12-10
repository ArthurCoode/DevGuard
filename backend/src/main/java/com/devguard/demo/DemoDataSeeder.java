package com.devguard.demo;

import com.devguard.alert.AlertDtos.CreateRuleRequest;
import com.devguard.alert.AlertEvaluationJob;
import com.devguard.alert.AlertPolicy.Type;
import com.devguard.alert.AlertRuleService;
import com.devguard.auth.AuthService;
import com.devguard.auth.dto.RegisterRequest;
import com.devguard.event.apikey.ApiKeyService;
import com.devguard.event.ingest.EventIngestionService;
import com.devguard.event.sequence.SequenceDtos.SequenceRequest;
import com.devguard.event.sequence.SequenceDtos.StepRequest;
import com.devguard.event.sequence.SequenceEvaluationJob;
import com.devguard.event.sequence.SequenceService;
import com.devguard.integrity.rule.IntegrityRuleDtos.ChecksRequest;
import com.devguard.integrity.rule.IntegrityRuleDtos.ComparisonRequest;
import com.devguard.integrity.rule.IntegrityRuleDtos.KeyRequest;
import com.devguard.integrity.rule.IntegrityRuleDtos.RuleRequest;
import com.devguard.integrity.rule.IntegrityRuleDtos.SideRequest;
import com.devguard.integrity.rule.IntegrityRuleService;
import com.devguard.integrity.rule.RuleSpec.ComparisonType;
import com.devguard.integrity.run.IntegrityRunService;
import com.devguard.integrity.source.DataSourceService;
import com.devguard.project.ProjectService;
import com.devguard.project.dto.ProjectDtos.CreateProjectRequest;
import com.devguard.project.dto.ProjectDtos.ProjectView;
import com.devguard.user.User;
import com.devguard.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Dados de demonstração para portfólio e testes manuais: só roda com o perfil "demo" e só uma vez
 * (se a conta demo já existe, não faz nada). Usa os serviços de verdade, então os dados passam pelas
 * mesmas validações, auditoria e jobs que os de um cliente.
 */
@Component
@Profile("demo")
public class DemoDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);
    private static final String IP = "127.0.0.1";
    private static final String ENVIRONMENT = "production";

    private final UserRepository users;
    private final AuthService auth;
    private final ProjectService projects;
    private final ApiKeyService apiKeys;
    private final EventIngestionService ingestion;
    private final SequenceService sequences;
    private final AlertRuleService alertRules;
    private final DataSourceService dataSources;
    private final IntegrityRuleService integrityRules;
    private final IntegrityRunService integrityRuns;
    private final SequenceEvaluationJob sequenceJob;
    private final AlertEvaluationJob alertJob;
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final String email;
    private final String password;

    public DemoDataSeeder(UserRepository users, AuthService auth, ProjectService projects, ApiKeyService apiKeys,
                          EventIngestionService ingestion, SequenceService sequences,
                          AlertRuleService alertRules, DataSourceService dataSources,
                          IntegrityRuleService integrityRules, IntegrityRunService integrityRuns,
                          SequenceEvaluationJob sequenceJob, AlertEvaluationJob alertJob, JdbcTemplate jdbc,
                          ObjectMapper objectMapper,
                          @Value("${devguard.demo.email:demo@devguard.dev}") String email,
                          @Value("${devguard.demo.password:demo12345}") String password) {
        this.users = users;
        this.auth = auth;
        this.projects = projects;
        this.apiKeys = apiKeys;
        this.ingestion = ingestion;
        this.sequences = sequences;
        this.alertRules = alertRules;
        this.dataSources = dataSources;
        this.integrityRules = integrityRules;
        this.integrityRuns = integrityRuns;
        this.sequenceJob = sequenceJob;
        this.alertJob = alertJob;
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.email = email;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (users.existsByEmail(User.normalizeEmail(email))) {
            log.info("Demo: a conta {} já existe, nada a fazer.", email);
            return;
        }
        seed();
        log.info("Demo pronta. Entre com {} (senha definida em devguard.demo.password).", email);
    }

    void seed() {
        auth.register(new RegisterRequest("Conta Demo", email, password, "Loja Exemplo"), IP, "demo-seeder");
        UUID userId = users.findByEmail(User.normalizeEmail(email)).orElseThrow().getId();
        UUID orgId = jdbc.queryForObject("SELECT organization_id FROM memberships WHERE user_id = ?", UUID.class, userId);

        ProjectView project = projects.create(orgId, userId, new CreateProjectRequest("Checkout",
                "Pedidos da loja: criação, pagamento e envio ao ERP.", List.of(ENVIRONMENT, "staging")), IP);
        UUID projectId = project.id();
        UUID environmentId = project.environments().stream()
                .filter(e -> e.slug().equals(ENVIRONMENT)).findFirst().orElseThrow().id();

        sequences.create(orgId, userId, projectId, new SequenceRequest("Pedido pago chega ao ERP", List.of(
                new StepRequest("order.created", 0L),
                new StepRequest("payment.approved", 600L),
                new StepRequest("erp.synced", 900L)), true), IP);

        alertRules.create(orgId, userId, projectId,
                new CreateRuleRequest("Pedidos parados", Type.OPERATIONS_STALLED, 1, 60, true), IP);
        alertRules.create(orgId, userId, projectId,
                new CreateRuleRequest("Pico de falhas no ERP", Type.FAILURE_SPIKE, 3, 30, true), IP);

        String key = apiKeys.create(orgId, userId, projectId, "Loja (demo)", IP).key();
        sendEvents(key);

        seedIntegrity(orgId, userId, projectId, environmentId);

        // Avalia agora em vez de esperar os jobs: quem abre a demo já vê operações paradas, alertas e o incidente.
        while (sequenceJob.runOnce() > 0) {
            // repete até esvaziar a fila
        }
        alertJob.runOnce();
    }

    /** 30 pedidos nas últimas 3 horas: a maioria completa, 3 parados no pagamento e 4 falhas recentes no ERP. */
    private void sendEvents(String key) {
        Random random = new Random(42); // fixo: a demo sai igual toda vez
        Instant now = Instant.now();
        for (int i = 1; i <= 30; i++) {
            String order = "PED-" + (1000 + i);
            Instant created = now.minus(Duration.ofMinutes(180 - i * 5L));
            BigDecimal total = BigDecimal.valueOf(50 + random.nextInt(900)).add(new BigDecimal("0.90"));
            event(key, order, "order.created", "loja-web", created, "success", null, Map.of("total", total));

            boolean stalled = i == 7 || i == 15 || i == 22;
            if (stalled) {
                continue;
            }
            event(key, order, "payment.approved", "gateway", created.plusSeconds(40 + random.nextInt(200)),
                    "success", null, Map.of("method", i % 3 == 0 ? "pix" : "card"));

            boolean erpFailure = i >= 27;
            Instant synced = created.plusSeconds(300 + random.nextInt(300));
            event(key, order, "erp.synced", "erp-connector", synced, erpFailure ? "failure" : "success",
                    erpFailure ? "ERP respondeu 504 (timeout) ao gravar o pedido" : null, Map.of());
        }
    }

    private void event(String key, String order, String name, String source, Instant at, String status,
                       String error, Map<String, Object> payload) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("eventId", order + ":" + name);
        body.put("name", name);
        body.put("source", source);
        body.put("environment", ENVIRONMENT);
        body.put("correlationId", order);
        body.put("occurredAt", at.toString());
        body.put("status", status);
        if (error != null) {
            body.put("errorMessage", error);
        }
        body.put("payload", payload);
        ingestion.ingest(key, objectMapper.writeValueAsString(body), IP);
    }

    /** Loja x ERP: 2 valores diferentes, 1 status que não bate e 1 pedido que não chegou ao ERP. */
    private void seedIntegrity(UUID orgId, UUID userId, UUID projectId, UUID environmentId) {
        String store = """
                pedido;total;status
                PED-1001;199,90;paid
                PED-1002;89,90;paid
                PED-1003;450,00;paid
                PED-1004;120,50;refunded
                PED-1005;310,00;paid
                PED-1006;75,00;paid
                """;
        String erp = """
                numero;valor;situacao
                PED-1001;199,90;PAGO
                PED-1002;98,90;PAGO
                PED-1003;450,00;PAGO
                PED-1004;120,50;PAGO
                PED-1005;301,00;PAGO
                """;
        UUID left = dataSources.uploadCsv(orgId, userId, projectId, "Pedidos da loja", environmentId,
                new InMemoryCsv("pedidos-loja.csv", store), IP).id();
        UUID right = dataSources.uploadCsv(orgId, userId, projectId, "Pedidos no ERP", environmentId,
                new InMemoryCsv("pedidos-erp.csv", erp), IP).id();

        UUID ruleId = integrityRules.create(orgId, userId, projectId, new RuleRequest(
                "Pedidos da loja batem com o ERP",
                "Confere total e situação de cada pedido nos dois lados.",
                new SideRequest(left, null), new SideRequest(right, null),
                new KeyRequest("pedido", "numero", null),
                new ChecksRequest(true, false, true),
                List.of(
                        new ComparisonRequest("total", "valor", ComparisonType.NUMBER, null,
                                new BigDecimal("0.01"), null, null),
                        new ComparisonRequest("status", "situacao", ComparisonType.STATUS, null, null, null,
                                Map.of("paid", "PAGO", "refunded", "ESTORNADO"))),
                "America/Sao_Paulo", 60, true), IP).id();
        integrityRuns.runNow(orgId, userId, projectId, ruleId, IP);
    }

    /** MultipartFile mínimo: o upload de CSV recebe o mesmo tipo que o controller, sem precisar de HTTP. */
    private record InMemoryCsv(String filename, String content)
            implements org.springframework.web.multipart.MultipartFile {
        @Override
        public String getName() {
            return "file";
        }

        @Override
        public String getOriginalFilename() {
            return filename;
        }

        @Override
        public String getContentType() {
            return "text/csv";
        }

        @Override
        public boolean isEmpty() {
            return content.isEmpty();
        }

        @Override
        public long getSize() {
            return getBytes().length;
        }

        @Override
        public byte[] getBytes() {
            return content.getBytes(StandardCharsets.UTF_8);
        }

        @Override
        public java.io.InputStream getInputStream() {
            return new java.io.ByteArrayInputStream(getBytes());
        }

        @Override
        public void transferTo(java.io.File dest) throws java.io.IOException {
            java.nio.file.Files.write(dest.toPath(), getBytes());
        }
    }
}
