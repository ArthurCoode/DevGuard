package com.devguard.integrity.source;

import com.devguard.integrity.source.NetworkGuard.BlockedHostException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * Conecta no PostgreSQL DO CLIENTE (não confundir com o banco da DevGuard).
 *
 * Por que DriverManager e não um pool (Hikari)? Cada fonte é um banco
 * diferente, usado de vez em quando (teste, verificação agendada). Um pool por
 * fonte manteria conexões abertas à toa no servidor do cliente. Abrimos,
 * usamos e fechamos.
 *
 * TRÊS CINTOS DE SEGURANÇA:
 *  1. NetworkGuard: só conecta em endereço público já validado (anti-SSRF);
 *  2. sessão SOMENTE LEITURA (default_transaction_read_only=on): mesmo que o
 *     usuário cadastrado tenha permissão de escrita, a DevGuard não consegue
 *     alterar nada — a spec 7.8 proíbe modificar dados externos;
 *  3. timeouts curtos: um banco lento ou um firewall que "engole" pacotes não
 *     prende uma thread nossa por minutos.
 * Mesmo assim, o certo é o cliente criar um usuário só de leitura para nós.
 */
@Component
public class PostgresConnector {

    static final int CONNECT_TIMEOUT_SECONDS = 5;
    static final int SOCKET_TIMEOUT_SECONDS = 30;
    static final int STATEMENT_TIMEOUT_MS = 30_000;
    static final int MAX_TABLES = 200;

    private final NetworkGuard guard;

    public PostgresConnector(@Value("${devguard.data-sources.allow-private-networks:false}") boolean allowPrivateNetworks) {
        this.guard = new NetworkGuard(allowPrivateNetworks, InetAddress::getAllByName);
    }

    /** Dados de conexão já com a senha em texto puro (só existe em memória, durante o uso). */
    public record ConnectionSpec(String host, int port, String database, String username, String password,
                                 String sslMode) {
        /** Um record mostraria TODOS os campos no toString — inclusive a senha, se alguém logar o objeto. */
        @Override
        public String toString() {
            return "ConnectionSpec[" + username + "@" + host + ":" + port + "/" + database + "]";
        }
    }

    public record TestResult(boolean ok, String serverVersion, long latencyMs, List<String> tables, String error) {
        static TestResult failure(String error, long latencyMs) {
            return new TestResult(false, null, latencyMs, List.of(), error);
        }
    }

    public TestResult test(ConnectionSpec spec) {
        long start = System.nanoTime();
        try (Connection connection = open(spec);
             Statement statement = connection.createStatement()) {
            String version;
            try (ResultSet rs = statement.executeQuery("SHOW server_version")) {
                rs.next();
                version = rs.getString(1);
            }
            List<String> tables = new ArrayList<>();
            // Só o que o usuário consegue LER: o mesmo que a DevGuard vai poder comparar.
            try (ResultSet rs = statement.executeQuery("""
                    SELECT table_schema || '.' || table_name
                    FROM information_schema.tables
                    WHERE table_schema NOT IN ('pg_catalog', 'information_schema')
                      AND has_table_privilege(quote_ident(table_schema) || '.' || quote_ident(table_name), 'SELECT')
                    ORDER BY 1
                    LIMIT %d
                    """.formatted(MAX_TABLES))) {
                while (rs.next()) {
                    tables.add(rs.getString(1));
                }
            }
            return new TestResult(true, version, elapsedMs(start), tables, null);
        } catch (BlockedHostException e) {
            return TestResult.failure(e.getMessage(), elapsedMs(start));
        } catch (SQLException e) {
            return TestResult.failure(friendlyMessage(e, spec), elapsedMs(start));
        }
    }

    /** Abre uma conexão somente leitura. Quem chama é responsável por fechá-la (try-with-resources). */
    public Connection open(ConnectionSpec spec) throws SQLException {
        InetAddress address = guard.check(spec.host());
        // Conectamos no IP VALIDADO, não no nome (ver NetworkGuard: DNS rebinding).
        String hostLiteral = address instanceof Inet6Address
                ? "[" + address.getHostAddress() + "]"
                : address.getHostAddress();
        String url = "jdbc:postgresql://" + hostLiteral + ":" + spec.port() + "/" + spec.database();

        // Usuário e senha vão em Properties, NUNCA concatenados na URL: assim
        // um "&" ou "?" na senha não vira parâmetro do driver (injeção).
        Properties properties = new Properties();
        properties.setProperty("user", spec.username());
        properties.setProperty("password", spec.password());
        properties.setProperty("sslmode", spec.sslMode());
        properties.setProperty("connectTimeout", String.valueOf(CONNECT_TIMEOUT_SECONDS));
        properties.setProperty("loginTimeout", String.valueOf(CONNECT_TIMEOUT_SECONDS));
        properties.setProperty("socketTimeout", String.valueOf(SOCKET_TIMEOUT_SECONDS));
        properties.setProperty("ApplicationName", "DevGuard");
        properties.setProperty("readOnly", "true");
        properties.setProperty("options",
                "-c default_transaction_read_only=on -c statement_timeout=" + STATEMENT_TIMEOUT_MS);
        return DriverManager.getConnection(url, properties);
    }

    /**
     * SQLState é o "código de erro" padrão do SQL. Traduzimos os mais comuns
     * para algo que um humano saiba resolver.
     */
    static String friendlyMessage(SQLException e, ConnectionSpec spec) {
        String state = e.getSQLState() == null ? "" : e.getSQLState();
        String message;
        if (state.equals("28P01") || state.equals("28000")) {
            message = "Usuário ou senha incorretos (ou o usuário não tem permissão de acesso).";
        } else if (state.equals("3D000")) {
            message = "O banco de dados '" + spec.database() + "' não existe nesse servidor.";
        } else if (state.startsWith("08")) {
            message = "Não foi possível conectar em " + spec.host() + ":" + spec.port()
                    + ". Confira host, porta e se o firewall libera conexões externas.";
        } else {
            message = "Falha ao conectar: " + (e.getMessage() == null ? state : e.getMessage());
        }
        return message.length() > 480 ? message.substring(0, 480) + "…" : message;
    }

    private static long elapsedMs(long start) {
        return (System.nanoTime() - start) / 1_000_000;
    }
}
