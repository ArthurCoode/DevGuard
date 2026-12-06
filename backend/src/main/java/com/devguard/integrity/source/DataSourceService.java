package com.devguard.integrity.source;

import com.devguard.audit.AuditService;
import com.devguard.audit.AuditService.AuditEntry;
import com.devguard.integrity.source.CsvParser.ParsedCsv;
import com.devguard.integrity.source.DataSourceDtos.CreatePostgresRequest;
import com.devguard.integrity.source.DataSourceDtos.DataSourceView;
import com.devguard.integrity.source.DataSourceDtos.PreviewView;
import com.devguard.integrity.source.DataSourceDtos.TestResultView;
import com.devguard.integrity.source.DataSourceDtos.UpdateDataSourceRequest;
import com.devguard.integrity.source.DataSourceRepository.SourceRow;
import com.devguard.integrity.source.DataSourceRepository.SourceStatus;
import com.devguard.integrity.source.DataSourceRepository.SourceType;
import com.devguard.integrity.source.PostgresConnector.ConnectionSpec;
import com.devguard.integrity.source.PostgresConnector.TestResult;
import com.devguard.organization.MembershipRepository;
import com.devguard.organization.OrganizationAccess;
import com.devguard.organization.Role;
import com.devguard.project.EnvironmentRepository;
import com.devguard.project.ProjectRepository;
import com.devguard.shared.security.SecretCipher;
import com.devguard.shared.web.ApiExceptions.BadRequestException;
import com.devguard.shared.web.ApiExceptions.ConflictException;
import com.devguard.shared.web.ApiExceptions.NotFoundException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Fontes de dados (spec 7.2).
 *
 * PERMISSÕES:
 *  - ver a lista (sem segredos): qualquer membro;
 *  - prévia dos dados: DEVELOPER+ (são dados do cliente, como o payload dos eventos);
 *  - criar, alterar, testar, remover: ADMIN+.
 */
@Service
public class DataSourceService {

    static final int PREVIEW_ROWS = 20;
    private static final String SECRET_CONTEXT = "data_source:";

    private final DataSourceRepository repository;
    private final ProjectRepository projectRepository;
    private final EnvironmentRepository environmentRepository;
    private final MembershipRepository membershipRepository;
    private final OrganizationAccess access;
    private final SecretCipher cipher;
    private final PostgresConnector connector;
    private final AuditService auditService;

    public DataSourceService(DataSourceRepository repository, ProjectRepository projectRepository,
                             EnvironmentRepository environmentRepository, MembershipRepository membershipRepository,
                             OrganizationAccess access, SecretCipher cipher, PostgresConnector connector,
                             AuditService auditService) {
        this.repository = repository;
        this.projectRepository = projectRepository;
        this.environmentRepository = environmentRepository;
        this.membershipRepository = membershipRepository;
        this.access = access;
        this.cipher = cipher;
        this.connector = connector;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public List<DataSourceView> list(UUID organizationId, UUID userId, UUID projectId) {
        access.require(organizationId, userId, Role.VIEWER);
        requireProject(organizationId, projectId);
        return repository.findAll(organizationId, projectId).stream().map(DataSourceView::from).toList();
    }

    @Transactional(readOnly = true)
    public DataSourceView get(UUID organizationId, UUID userId, UUID projectId, UUID sourceId) {
        access.require(organizationId, userId, Role.VIEWER);
        return DataSourceView.from(find(organizationId, projectId, sourceId));
    }

    @Transactional
    public DataSourceView createPostgres(UUID organizationId, UUID userId, UUID projectId,
                                         CreatePostgresRequest request, String ipAddress) {
        access.require(organizationId, userId, Role.ADMIN);
        requireProject(organizationId, projectId);
        requireEnvironment(organizationId, projectId, request.environmentId());
        UUID owner = resolveOwner(organizationId, request.ownerUserId(), userId);

        // O id nasce AQUI, antes do INSERT, porque amarra o segredo a esta linha.
        UUID id = UUID.randomUUID();
        String ciphertext = cipher.encrypt(request.password(), SECRET_CONTEXT + id);
        try {
            repository.insertPostgres(id, organizationId, projectId, request.environmentId(), request.name().trim(),
                    owner, request.host().trim(), request.port(), request.database().trim(),
                    request.username().trim(), request.sslMode() == null ? "prefer" : request.sslMode(),
                    ciphertext, userId);
        } catch (DuplicateKeyException e) {
            throw duplicateName();
        }
        SourceRow row = find(organizationId, projectId, id);
        audit(organizationId, userId, "data_source.created", row, ipAddress, Map.of());
        return DataSourceView.from(row);
    }

    @Transactional
    public DataSourceView uploadCsv(UUID organizationId, UUID userId, UUID projectId, String name,
                                    UUID environmentId, MultipartFile file, String ipAddress) {
        access.require(organizationId, userId, Role.ADMIN);
        requireProject(organizationId, projectId);
        requireEnvironment(organizationId, projectId, environmentId);
        if (name == null || name.isBlank() || name.length() > 120) {
            throw new BadRequestException("Informe um nome de até 120 caracteres.");
        }
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Envie um arquivo CSV.");
        }

        ParsedCsv csv;
        try {
            csv = CsvParser.parse(CsvParser.decode(file.getBytes()));
        } catch (IOException e) {
            throw new BadRequestException("Não foi possível ler o arquivo enviado.");
        }

        UUID id = UUID.randomUUID();
        String fileName = file.getOriginalFilename() == null ? "arquivo.csv" : truncate(file.getOriginalFilename(), 255);
        try {
            repository.insertCsv(id, organizationId, projectId, environmentId, name.trim(), userId, fileName,
                    csv.columns(), csv.rows().size(), userId);
        } catch (DuplicateKeyException e) {
            throw duplicateName();
        }
        repository.insertCsvRows(id, csv.rows());

        SourceRow row = find(organizationId, projectId, id);
        audit(organizationId, userId, "data_source.created", row, ipAddress,
                Map.of("fileName", fileName, "rows", csv.rows().size()));
        return DataSourceView.from(row);
    }

    @Transactional
    public DataSourceView update(UUID organizationId, UUID userId, UUID projectId, UUID sourceId,
                                 UpdateDataSourceRequest request, String ipAddress) {
        access.require(organizationId, userId, Role.ADMIN);
        SourceRow current = find(organizationId, projectId, sourceId);

        boolean connectionChanged = request.host() != null || request.port() != null || request.database() != null
                || request.username() != null || request.sslMode() != null || request.password() != null;
        if (current.type() == SourceType.CSV && connectionChanged) {
            throw new BadRequestException("Fontes CSV não têm dados de conexão. Para trocar o arquivo, importe outro.");
        }
        if (request.environmentId() != null) {
            requireEnvironment(organizationId, projectId, request.environmentId());
        }
        UUID owner = request.ownerUserId() == null
                ? current.ownerUserId()
                : resolveOwner(organizationId, request.ownerUserId(), userId);

        // Mudou algo da conexão? O teste anterior não vale mais.
        SourceStatus status = connectionChanged ? SourceStatus.UNTESTED : current.status();
        SourceRow updated = new SourceRow(current.id(), organizationId, projectId,
                coalesce(request.environmentId(), current.environmentId()), null,
                request.name() == null ? current.name() : request.name().trim(), current.type(), status, owner, null,
                request.host() == null ? current.host() : request.host().trim(),
                coalesce(request.port(), current.port()),
                request.database() == null ? current.databaseName() : request.database().trim(),
                request.username() == null ? current.username() : request.username().trim(),
                coalesce(request.sslMode(), current.sslMode()),
                null, null, null, null, null, null, null, null, null, null);
        try {
            repository.update(updated);
        } catch (DuplicateKeyException e) {
            throw duplicateName();
        }
        if (request.password() != null) {
            repository.updatePassword(sourceId, organizationId, cipher.encrypt(request.password(), SECRET_CONTEXT + sourceId));
        }

        SourceRow row = find(organizationId, projectId, sourceId);
        audit(organizationId, userId, "data_source.updated", row, ipAddress,
                Map.of("passwordChanged", request.password() != null));
        return DataSourceView.from(row);
    }

    @Transactional
    public void delete(UUID organizationId, UUID userId, UUID projectId, UUID sourceId, String ipAddress) {
        access.require(organizationId, userId, Role.ADMIN);
        SourceRow row = find(organizationId, projectId, sourceId);
        try {
            repository.delete(sourceId, organizationId); // csv_rows vão junto (ON DELETE CASCADE)
        } catch (DataIntegrityViolationException e) {
            // FK com ON DELETE RESTRICT (V9): a fonte é usada por regras de integridade.
            throw new ConflictException("Esta fonte é usada por regras de integridade. "
                    + "Remova ou altere essas regras antes de apagá-la.");
        }
        audit(organizationId, userId, "data_source.deleted", row, ipAddress, Map.of());
    }

    /**
     * Testa a conexão (spec 7.2: "testar uma conexão antes de utilizá-la").
     * SEM @Transactional de propósito: a conexão com o banco do cliente pode
     * levar segundos; não seguramos uma transação do NOSSO banco aberta
     * esperando um servidor de terceiros.
     */
    public TestResultView test(UUID organizationId, UUID userId, UUID projectId, UUID sourceId, String ipAddress) {
        access.require(organizationId, userId, Role.ADMIN);
        SourceRow row = find(organizationId, projectId, sourceId);
        if (row.type() != SourceType.POSTGRESQL) {
            throw new BadRequestException("Só fontes PostgreSQL têm conexão para testar.");
        }

        TestResult result = connector.test(connectionSpec(row));
        SourceStatus status = result.ok() ? SourceStatus.CONNECTED : SourceStatus.FAILED;
        repository.recordTest(sourceId, organizationId, status, result.error());
        audit(organizationId, userId, "data_source.tested", row, ipAddress,
                Map.of("ok", result.ok(), "latencyMs", result.latencyMs()));
        return new TestResultView(result.ok(), status.name(), result.serverVersion(), result.latencyMs(),
                result.tables(), result.error());
    }

    @Transactional(readOnly = true)
    public PreviewView preview(UUID organizationId, UUID userId, UUID projectId, UUID sourceId) {
        access.require(organizationId, userId, Role.DEVELOPER);
        SourceRow row = find(organizationId, projectId, sourceId);
        if (row.type() != SourceType.CSV) {
            throw new BadRequestException("A prévia de fontes PostgreSQL chega junto com as consultas das regras.");
        }
        return new PreviewView(row.columns(), repository.csvRows(sourceId, PREVIEW_ROWS),
                row.rowCount() == null ? 0 : row.rowCount());
    }

    /** Senha decifrada só aqui, só em memória, só durante o uso. Também usado pelo motor de verificação. */
    ConnectionSpec connectionSpec(SourceRow row) {
        String password = cipher.decrypt(row.passwordCiphertext(), SECRET_CONTEXT + row.id());
        return new ConnectionSpec(row.host(), row.port(), row.databaseName(), row.username(), password, row.sslMode());
    }

    // ----------------------------------------------------------------- apoio

    private SourceRow find(UUID organizationId, UUID projectId, UUID sourceId) {
        return repository.find(organizationId, projectId, sourceId)
                .orElseThrow(() -> new NotFoundException("Fonte de dados não encontrada."));
    }

    private void requireProject(UUID organizationId, UUID projectId) {
        projectRepository.findByIdAndOrganizationId(projectId, organizationId)
                .orElseThrow(() -> new NotFoundException("Projeto não encontrado."));
    }

    private void requireEnvironment(UUID organizationId, UUID projectId, UUID environmentId) {
        environmentRepository.findByIdAndOrganizationIdAndProjectId(environmentId, organizationId, projectId)
                .orElseThrow(() -> new BadRequestException("Ambiente não encontrado neste projeto."));
    }

    /** O responsável precisa ser membro da organização (senão, alguém de fora apareceria como "dono"). */
    private UUID resolveOwner(UUID organizationId, UUID requested, UUID fallback) {
        if (requested == null) {
            return fallback;
        }
        membershipRepository.findByOrganizationAndUser(organizationId, requested)
                .orElseThrow(() -> new BadRequestException("O responsável precisa ser membro da organização."));
        return requested;
    }

    private void audit(UUID organizationId, UUID userId, String action, SourceRow row, String ipAddress,
                       Map<String, Object> extra) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("name", row.name());
        metadata.put("type", row.type().name());
        if (row.host() != null) {
            metadata.put("host", row.host());
        }
        metadata.putAll(extra);
        auditService.record(new AuditEntry(organizationId, userId, action, "data_source", row.id(), metadata, ipAddress));
    }

    private static ConflictException duplicateName() {
        return new ConflictException("Já existe uma fonte de dados com esse nome neste projeto.");
    }

    private static <T> T coalesce(T value, T fallback) {
        return value == null ? fallback : value;
    }

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max);
    }
}
