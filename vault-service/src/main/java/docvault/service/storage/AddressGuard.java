package docvault.service.storage;

import java.net.InetAddress;
import java.net.UnknownHostException;
import org.apache.hc.client5.http.DnsResolver;

// Copied from artyomsv/code-spire, commit 676e33affc514e5c303e7380003b6f3bcb5ab7af, and changed:
// spire-object-store/src/main/java/dev/codespire/objectstore/AddressGuard.java, licence Apache-2.0.
/**
 * The name lookup of the HTTP client. The client connects to the same addresses that were checked
 * here. A check before the call would not see a name whose answer changes in between.
 *
 * <p>One forbidden address refuses the name, because the client tries all of them.
 */
record AddressGuard(HostLookup lookup) implements DnsResolver {

    @Override
    public InetAddress[] resolve(String host) throws UnknownHostException {
        InetAddress[] found = lookup.lookup(host);
        if (found == null || found.length == 0) {
            throw new UnknownHostException("the name has no address");
        }
        for (InetAddress address : found) {
            if (NetworkAddresses.isForbidden(address)) {
                throw new ForbiddenAddressException();
            }
        }
        return found;
    }

    @Override
    public String resolveCanonicalHostname(String host) {
        return host;
    }
}
