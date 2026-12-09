package com.specshield.agentgate.auth.clients;

import java.net.InetAddress;
import java.net.UnknownHostException;
import org.apache.hc.client5.http.DnsResolver;

/**
 * The only name resolution the metadata fetcher does. Resolves a host once and returns its addresses only if every one
 * of them is public ({@link PublicAddressGuard}); the HTTP client then connects to exactly these addresses. Checking and
 * connecting with the same answer is what closes the DNS rebinding gap of a separate pre-check.
 */
class PublicAddressResolver implements DnsResolver {

    /** The system lookup; replaceable in tests. */
    @FunctionalInterface
    interface Lookup {
        InetAddress[] all(String host) throws UnknownHostException;
    }

    private final Lookup lookup;

    PublicAddressResolver() {
        this(InetAddress::getAllByName);
    }

    PublicAddressResolver(Lookup lookup) {
        this.lookup = lookup;
    }

    @Override
    public InetAddress[] resolve(String host) throws UnknownHostException {
        InetAddress[] addresses = lookup.all(host);
        if (addresses.length == 0) {
            throw new UnknownHostException(host + " has no addresses");
        }
        for (InetAddress address : addresses) {
            if (!PublicAddressGuard.isPublic(address)) {
                throw new UnknownHostException("metadata host does not resolve to a public address");
            }
        }
        return addresses.clone();
    }

    /** No reverse lookup: the name in the URL is the one TLS verifies. */
    @Override
    public String resolveCanonicalHostname(String host) {
        return host;
    }
}
