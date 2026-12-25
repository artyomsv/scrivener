package docvault.service.storage;

import java.net.InetAddress;
import java.net.UnknownHostException;

// Copied from artyomsv/code-spire, commit 676e33affc514e5c303e7380003b6f3bcb5ab7af, and changed:
// spire-object-store/src/main/java/dev/codespire/objectstore/HostLookup.java, licence Apache-2.0.
/** Asks for the addresses of a name. A test gives its own answer. */
@FunctionalInterface
interface HostLookup {

    /** The lookup of this machine. */
    HostLookup SYSTEM = InetAddress::getAllByName;

    InetAddress[] lookup(String host) throws UnknownHostException;
}
