package com.devguard.integrity.source;

import com.devguard.integrity.source.DataSourceRepository.SourceRow;
import com.devguard.integrity.source.DataSourceRepository.SourceType;
import com.devguard.integrity.source.NetworkGuard.BlockedHostException;
import com.devguard.integrity.source.PostgresConnector.ConnectionSpec;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Lê as linhas de UM lado de uma regra (spec 7.5: "consultar as fontes").
 *
 * Fica no pacote "source" de propósito: é aqui que a senha é decifrada
 * (DataSourceService.connectionSpec é package-private). O motor de
 * verificação recebe só as linhas — nunca vê a senha.
 *
 * LIMITE DE LINHAS: se a tabela passar do limite, a execução FALHA em vez de
 * comparar só um pedaço. Comparar dados parciais seria pior que não comparar:
 * todo registro que ficou de fora viraria um falso "ausente na fonte B".
 * Um falso alarme em massa destrói a confiança na ferramenta.
 */
@Component
public class SourceReader {

    public static final int MAX_POSTGRES_ROWS = 100_000;
    static final int FETCH_SIZE = 2_000;

    /** Erro "explicável" ao usuário: vira o campo error da execução. */
    public static class SourceReadException extends RuntimeException {
        public SourceReadException(String message) {
            super(message);
        }
    }

    private final DataSourceRepository repository;
    private final DataSourceService sourceService;
    private final PostgresConnector connector;

    public SourceReader(DataSourceRepository repository, DataSourceService sourceService, PostgresConnector connector) {
        this.repository = repository;
        this.sourceService = sourceService;
        this.connector = connector;
    }

    /**
     * @param table   "schema.tabela" (PostgreSQL) ou null (CSV)
     * @param columns colunas que a regra usa: lemos SÓ elas (menos dado
     *                trafegando e menos dado sensível passando pela DevGuard)
     */
    public List<Map<String, String>> read(SourceRow source, String table, Collection<String> columns) {
        if (source.type() == SourceType.CSV) {
            // O CSV já está no NOSSO banco (csv_rows), validado na importação.
            return repository.csvRows(source.id(), CsvParser.MAX_ROWS);
        }
        return readPostgres(source, table, new LinkedHashSet<>(columns));
    }

    private List<Map<String, String>> readPostgres(SourceRow source, String table, Set<String> columns) {
        String sql = selectSql(table, columns);
        ConnectionSpec spec = sourceService.connectionSpec(source);
        try (Connection connection = connector.open(spec)) {
            // Sem autocommit, o driver do PostgreSQL busca em LOTES (fetchSize)
            // em vez de carregar o resultado inteiro na memória de uma vez.
            connection.setAutoCommit(false);
            try (Statement statement = connection.createStatement()) {
                statement.setFetchSize(FETCH_SIZE);
                statement.setMaxRows(MAX_POSTGRES_ROWS + 1);
                List<Map<String, String>> rows = new ArrayList<>();
                try (ResultSet rs = statement.executeQuery(sql)) {
                    while (rs.next()) {
                        if (rows.size() == MAX_POSTGRES_ROWS) {
                            throw new SourceReadException("A tabela " + table + " (" + source.name() + ") passa de "
                                    + MAX_POSTGRES_ROWS + " linhas. Comparar só parte dos dados geraria falsos "
                                    + "\"ausentes\"; filtre os dados numa view ou divida a regra.");
                        }
                        Map<String, String> row = new HashMap<>(columns.size() * 2);
                        int index = 1;
                        for (String column : columns) {
                            row.put(column, rs.getString(index++));
                        }
                        rows.add(row);
                    }
                }
                return rows;
            } finally {
                connection.rollback(); // só lemos; encerra a transação sem nada a desfazer
            }
        } catch (BlockedHostException e) {
            throw new SourceReadException(e.getMessage());
        } catch (SQLException e) {
            throw new SourceReadException(friendlyMessage(e, source, table, spec));
        }
    }

    /**
     * Monta o SELECT. Os nomes já foram validados no cadastro (só letras,
     * números, _ e $), e ainda assim vão ENTRE ASPAS: defesa em profundidade,
     * e respeita colunas com maiúsculas ("OrderId" ≠ orderid no PostgreSQL).
     *
     * ::text em cada coluna: comparamos texto (o comparador interpreta números
     * e datas). Assim um numeric(12,2), um timestamptz ou um enum chegam todos
     * no mesmo formato, sem depender do tipo Java de cada coluna.
     */
    static String selectSql(String table, Collection<String> columns) {
        String[] parts = table.split("\\.", 2);
        String select = columns.stream()
                .map(column -> quote(column) + "::text AS " + quote(column))
                .collect(Collectors.joining(", "));
        return "SELECT " + select + " FROM " + quote(parts[0]) + "." + quote(parts[1]);
    }

    /** Identificador entre aspas duplas; aspas internas são dobradas (regra do SQL). */
    static String quote(String identifier) {
        return '"' + identifier.replace("\"", "\"\"") + '"';
    }

    /** SQLState mais comuns nesta etapa, em linguagem de gente. */
    static String friendlyMessage(SQLException e, SourceRow source, String table, ConnectionSpec spec) {
        String state = e.getSQLState() == null ? "" : e.getSQLState();
        String prefix = "Fonte " + source.name() + ": ";
        return switch (state) {
            case "42P01" -> prefix + "a tabela " + table + " não existe (ou o usuário não enxerga o schema).";
            case "42703" -> prefix + "coluna não encontrada em " + table + ". "
                    + (e.getMessage() == null ? "" : e.getMessage().lines().findFirst().orElse(""));
            case "42501" -> prefix + "o usuário " + spec.username() + " não tem permissão de SELECT em " + table + ".";
            case "57014" -> prefix + "a consulta passou do tempo limite (" + PostgresConnector.STATEMENT_TIMEOUT_MS / 1000
                    + "s). Crie um índice ou uma view menor para a regra.";
            default -> prefix + PostgresConnector.friendlyMessage(e, spec);
        };
    }
}
