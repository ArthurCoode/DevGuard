package com.devguard.integrity.source;

import com.devguard.integrity.source.NetworkGuard.BlockedHostException;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.UnknownHostException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Sem rede: o "DNS" é uma função que devolve o IP que o teste quiser. */
class NetworkGuardTest {

    private static NetworkGuard guardResolvingTo(String... ips) {
        return new NetworkGuard(false, host -> {
            InetAddress[] result = new InetAddress[ips.length];
            for (int i = 0; i < ips.length; i++) {
                result[i] = InetAddress.getByName(ips[i]); // IP literal: não consulta DNS
            }
            return result;
        });
    }

    @Test
    void enderecoPublicoEPermitidoEDevolveOIpValidado() {
        InetAddress address = guardResolvingTo("8.8.8.8").check("db.cliente.com");
        assertEquals("8.8.8.8", address.getHostAddress());
    }

    @Test
    void bloqueiaEnderecosInternos() {
        String[] internos = {
                "127.0.0.1", "10.1.2.3", "172.16.0.9", "192.168.0.10", "169.254.169.254",
                "100.64.0.1", "0.0.0.0", "::1", "fd00::1", "fe80::1", "::ffff:10.0.0.1"
        };
        for (String ip : internos) {
            assertThrows(BlockedHostException.class, () -> guardResolvingTo(ip).check("db.cliente.com"));
        }
    }

    /** Um nome com um IP público e um interno é bloqueado: o driver poderia escolher o interno. */
    @Test
    void bloqueiaSeQualquerEnderecoForInterno() {
        assertThrows(BlockedHostException.class, () -> guardResolvingTo("8.8.8.8", "10.0.0.1").check("db.cliente.com"));
    }

    @Test
    void emDesenvolvimentoPodeLiberarRedeInterna() {
        NetworkGuard guard = new NetworkGuard(true, host -> new InetAddress[]{InetAddress.getByName("127.0.0.1")});
        assertEquals("127.0.0.1", guard.check("localhost").getHostAddress());
    }

    @Test
    void hostComCaracteresEstranhosERecusadoAntesDoDns() {
        NetworkGuard guard = new NetworkGuard(true, host -> {
            throw new AssertionError("não deveria nem consultar o DNS");
        });
        assertThrows(BlockedHostException.class, () -> guard.check("db.com/?x=1"));
        assertThrows(BlockedHostException.class, () -> guard.check("db.com;DROP"));
        assertThrows(BlockedHostException.class, () -> guard.check(""));
    }

    @Test
    void hostQueNaoResolveViraMensagemClara() {
        NetworkGuard guard = new NetworkGuard(false, host -> {
            throw new UnknownHostException(host);
        });
        BlockedHostException error = assertThrows(BlockedHostException.class, () -> guard.check("nao-existe.invalid"));
        assertTrue(error.getMessage().contains("resolver"));
    }

    @Test
    void classificacaoDeEnderecos() throws Exception {
        assertTrue(NetworkGuard.isInternal(InetAddress.getByName("192.168.1.1")));
        assertFalse(NetworkGuard.isInternal(InetAddress.getByName("200.147.67.142")));
        assertFalse(NetworkGuard.isInternal(InetAddress.getByName("2001:4860:4860::8888")));
    }
}
