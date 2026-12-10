package com.devguard.integrity.source;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.regex.Pattern;

/**
 * Anti-SSRF: o host é informado pelo usuário, mas quem conecta é o nosso servidor, de dentro da nossa rede
 * (localhost, 10.x, 169.254.169.254 com as credenciais da nuvem...). Por isso: recusa todo endereço não público
 * e conecta no IP já validado, não de novo pelo nome (DNS rebinding). allowPrivateNetworks só para desenvolvimento.
 */
public final class NetworkGuard {

    private static final Pattern HOST = Pattern.compile("^[A-Za-z0-9.:\\-\\[\\]]{1,255}$");

    @FunctionalInterface
    public interface Resolver {
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    public static final class BlockedHostException extends RuntimeException {
        public BlockedHostException(String message) {
            super(message);
        }
    }

    private final boolean allowPrivateNetworks;
    private final Resolver resolver;

    public NetworkGuard(boolean allowPrivateNetworks, Resolver resolver) {
        this.allowPrivateNetworks = allowPrivateNetworks;
        this.resolver = resolver;
    }

    public InetAddress check(String host) {
        if (host == null || !HOST.matcher(host).matches()) {
            throw new BlockedHostException("Host inválido.");
        }
        String bare = host.startsWith("[") && host.endsWith("]") ? host.substring(1, host.length() - 1) : host;

        InetAddress[] addresses;
        try {
            addresses = resolver.resolve(bare);
        } catch (UnknownHostException e) {
            throw new BlockedHostException("Não foi possível resolver o host '" + host + "'.");
        }
        if (addresses.length == 0) {
            throw new BlockedHostException("Não foi possível resolver o host '" + host + "'.");
        }

        // Todos os endereços precisam ser públicos: o driver poderia escolher justamente o interno.
        if (!allowPrivateNetworks) {
            for (InetAddress address : addresses) {
                if (isInternal(address)) {
                    throw new BlockedHostException("Por segurança, a DevGuard não conecta em endereços internos ("
                            + address.getHostAddress() + "). Use o endereço público do banco.");
                }
            }
        }
        // Prefere IPv4: "localhost" costuma resolver para ::1 primeiro, e muitos bancos só escutam em IPv4.
        for (InetAddress address : addresses) {
            if (address instanceof Inet4Address) {
                return address;
            }
        }
        return addresses[0];
    }

    static boolean isInternal(InetAddress address) {
        if (address.isAnyLocalAddress()        // 0.0.0.0, ::
                || address.isLoopbackAddress()  // 127.0.0.0/8, ::1
                || address.isLinkLocalAddress() // 169.254.0.0/16 (metadados de nuvem), fe80::/10
                || address.isSiteLocalAddress() // 10/8, 172.16/12, 192.168/16
                || address.isMulticastAddress()) {
            return true;
        }
        byte[] bytes = address.getAddress();
        if (address instanceof Inet4Address) {
            int first = bytes[0] & 0xff;
            int second = bytes[1] & 0xff;
            return first == 0                                      // 0.0.0.0/8
                    || (first == 100 && second >= 64 && second <= 127) // 100.64/10 (CGNAT)
                    || (first == 198 && (second == 18 || second == 19)) // 198.18/15 (testes)
                    || first >= 240;                                // reservados e broadcast
        }
        if (address instanceof Inet6Address) {
            int first = bytes[0] & 0xff;
            if ((first & 0xfe) == 0xfc) {
                return true; // fc00::/7 (equivalente IPv6 de rede privada)
            }
            // ::ffff:10.0.0.1 é IPv4 embrulhado em IPv6: valida o IPv4 de dentro.
            boolean mapped = true;
            for (int i = 0; i < 10; i++) {
                if (bytes[i] != 0) {
                    mapped = false;
                    break;
                }
            }
            if (mapped && (bytes[10] & 0xff) == 0xff && (bytes[11] & 0xff) == 0xff) {
                try {
                    return isInternal(InetAddress.getByAddress(new byte[]{bytes[12], bytes[13], bytes[14], bytes[15]}));
                } catch (UnknownHostException e) {
                    return true;
                }
            }
        }
        return false;
    }
}
