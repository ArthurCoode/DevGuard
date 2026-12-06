package com.devguard.integrity.source;

import com.devguard.integrity.source.DataSourceRepository.SourceRow;
import com.devguard.integrity.source.DataSourceRepository.SourceType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class DataSourceDtos {

    private DataSourceDtos() {
    }

    static final String HOST_PATTERN = "^[A-Za-z0-9.:\\-\\[\\]]{1,255}$";
    static final String DATABASE_PATTERN = "^[A-Za-z0-9_.\\-]{1,63}$";
    static final String SSL_PATTERN = "^(disable|prefer|require)$";

    /**
     * Exemplo:
     * {"name": "ERP - produção", "environmentId": "...", "host": "db.empresa.com", "port": 5432,
     *  "database": "erp", "username": "devguard_leitura", "password": "...", "sslMode": "require"}
     */
    public record CreatePostgresRequest(
            @NotBlank @Size(max = 120) String name,
            @NotNull UUID environmentId,
            UUID ownerUserId,
            @NotBlank @Pattern(regexp = HOST_PATTERN, message = "host inválido") String host,
            @NotNull @Min(1) @Max(65535) Integer port,
            @NotBlank @Pattern(regexp = DATABASE_PATTERN, message = "use letras, números, _ . -") String database,
            @NotBlank @Size(max = 120) String username,
            @NotBlank @Size(max = 500) String password,
            @Pattern(regexp = SSL_PATTERN, message = "use disable, prefer ou require") String sslMode
    ) {
        /** Records imprimem todos os campos no toString. Sem isto, um log do request vazaria a senha. */
        @Override
        public String toString() {
            return "CreatePostgresRequest[name=" + name + ", host=" + host + ", password=***]";
        }
    }

    /** PATCH: só os campos enviados mudam. "password" troca a senha (rotação). */
    public record UpdateDataSourceRequest(
            @Size(min = 1, max = 120) String name,
            UUID environmentId,
            UUID ownerUserId,
            @Pattern(regexp = HOST_PATTERN, message = "host inválido") String host,
            @Min(1) @Max(65535) Integer port,
            @Pattern(regexp = DATABASE_PATTERN, message = "use letras, números, _ . -") String database,
            @Size(min = 1, max = 120) String username,
            @Size(min = 1, max = 500) String password,
            @Pattern(regexp = SSL_PATTERN, message = "use disable, prefer ou require") String sslMode
    ) {
        @Override
        public String toString() {
            return "UpdateDataSourceRequest[name=" + name + ", host=" + host + ", password="
                    + (password == null ? "null" : "***") + "]";
        }
    }

    public record Ref(UUID id, String name) {
    }

    /** A senha NUNCA sai: só "passwordSet" e quando foi trocada pela última vez (spec 14.2). */
    public record PostgresView(String host, int port, String database, String username, String sslMode,
                               boolean passwordSet, Instant passwordUpdatedAt) {
    }

    public record CsvView(String fileName, List<String> columns, int rowCount) {
    }

    public record DataSourceView(UUID id, String name, SourceType type, String status, Ref environment, Ref owner,
                                 PostgresView postgres, CsvView csv, Instant lastTestedAt, String lastTestError,
                                 Instant lastUsedAt, Instant createdAt, Instant updatedAt) {
        static DataSourceView from(SourceRow row) {
            PostgresView postgres = row.type() == SourceType.POSTGRESQL
                    ? new PostgresView(row.host(), row.port(), row.databaseName(), row.username(), row.sslMode(),
                    row.passwordCiphertext() != null, row.passwordUpdatedAt())
                    : null;
            CsvView csv = row.type() == SourceType.CSV
                    ? new CsvView(row.fileName(), row.columns(), row.rowCount() == null ? 0 : row.rowCount())
                    : null;
            return new DataSourceView(row.id(), row.name(), row.type(), row.status().name(),
                    new Ref(row.environmentId(), row.environmentSlug()),
                    row.ownerUserId() == null ? null : new Ref(row.ownerUserId(), row.ownerName()),
                    postgres, csv, row.lastTestedAt(), row.lastTestError(), row.lastUsedAt(),
                    row.createdAt(), row.updatedAt());
        }
    }

    public record TestResultView(boolean ok, String status, String serverVersion, long latencyMs,
                                 List<String> tables, String error) {
    }

    public record PreviewView(List<String> columns, List<Map<String, String>> rows, int totalRows) {
    }
}
