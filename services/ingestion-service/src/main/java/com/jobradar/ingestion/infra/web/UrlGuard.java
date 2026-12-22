package com.jobradar.ingestion.infra.web;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Locale;

/**
 * Keeps user-supplied URLs (and every redirect hop) away from our own network: only http(s) on the
 * default ports to hosts that resolve to public addresses. Without this, a pasted link could make
 * the service fetch cloud metadata or an internal API on the user's behalf.
 *
 * <p>The check resolves the name separately from the HTTP client, so a hostile DNS server could
 * still answer differently the second time; egress rules in the deployment are the backstop.
 */
@FunctionalInterface
public interface UrlGuard {

    /** @throws IllegalArgumentException when the URL must not be fetched */
    void check(URI url);

    UrlGuard PUBLIC_ONLY = url -> {
        String scheme = url.getScheme() == null ? "" : url.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw new IllegalArgumentException("only http and https links are read");
        }
        if (url.getPort() != -1 && url.getPort() != 80 && url.getPort() != 443) {
            throw new IllegalArgumentException("links on non-standard ports are not read");
        }
        if (url.getHost() == null) {
            throw new IllegalArgumentException("the link has no host");
        }
        try {
            for (InetAddress address : InetAddress.getAllByName(url.getHost())) {
                if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                        || address.isSiteLocalAddress() || address.isMulticastAddress() || uniqueLocal(address)
                        || sharedOrThisNetwork(address)) {
                    throw new IllegalArgumentException("the link points into a private network");
                }
            }
        } catch (UnknownHostException e) {
            throw new IllegalArgumentException("the link's host does not exist");
        }
    };

    /** IPv6 unique local addresses (fc00::/7), which {@link InetAddress#isSiteLocalAddress()} does not cover. */
    private static boolean uniqueLocal(InetAddress address) {
        byte[] bytes = address.getAddress();
        return bytes.length == 16 && (bytes[0] & 0xfe) == 0xfc;
    }

    /**
     * 100.64.0.0/10 (carrier-grade NAT, which some hosting platforms use for their internal network) and
     * 0.0.0.0/8 ("this network", which reaches the local host on Linux); neither is covered by the
     * {@link InetAddress} checks above.
     */
    private static boolean sharedOrThisNetwork(InetAddress address) {
        byte[] bytes = address.getAddress();
        if (bytes.length != 4) {
            return false;
        }
        int first = bytes[0] & 0xff;
        int second = bytes[1] & 0xff;
        return first == 0 || (first == 100 && second >= 64 && second <= 127);
    }

    /** For tests against a stub server on loopback. */
    UrlGuard ALLOW_ALL = url -> {};
}
