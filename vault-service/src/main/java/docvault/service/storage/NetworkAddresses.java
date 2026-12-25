package docvault.service.storage;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.Optional;

// Copied from artyomsv/code-spire, commit 676e33affc514e5c303e7380003b6f3bcb5ab7af, and changed:
// spire-secrets/src/main/java/dev/codespire/secrets/NetworkAddresses.java, licence Apache-2.0.
/**
 * The addresses that S3 can never have: loopback, link-local and unspecified. They reach what
 * listens only for this machine, or the metadata service of the cloud. An IPv6 address that holds
 * an IPv4 one is judged by the IPv4 one.
 */
final class NetworkAddresses {

    private static final int IPV4_START = 12;

    /** ::ffff:0:0/96, ::/96 and 64:ff9b::/96: mapped, compatible and NAT64. */
    private static final byte[][] PREFIXES_WITH_IPV4 = {
        {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, (byte) 0xFF, (byte) 0xFF},
        {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0},
        {0, 0x64, (byte) 0xFF, (byte) 0x9B, 0, 0, 0, 0, 0, 0, 0, 0},
    };

    private NetworkAddresses() {}

    static boolean isForbidden(InetAddress address) {
        return isThisMachineOrLinkLocal(address)
                || embeddedIpv4(address)
                        .filter(NetworkAddresses::isThisMachineOrLinkLocal)
                        .isPresent();
    }

    private static boolean isThisMachineOrLinkLocal(InetAddress address) {
        return address.isLoopbackAddress()
                || address.isLinkLocalAddress()
                || address.isAnyLocalAddress();
    }

    private static Optional<InetAddress> embeddedIpv4(InetAddress address) {
        if (!(address instanceof Inet6Address)) {
            return Optional.empty();
        }
        byte[] bytes = address.getAddress();
        boolean holdsIpv4 =
                Arrays.stream(PREFIXES_WITH_IPV4)
                        .anyMatch(prefix ->
                                Arrays.equals(bytes, 0, IPV4_START, prefix, 0, IPV4_START));
        return holdsIpv4 ? Optional.of(ipv4(bytes)) : Optional.empty();
    }

    private static InetAddress ipv4(byte[] ipv6) {
        try {
            return InetAddress.getByAddress(Arrays.copyOfRange(ipv6, IPV4_START, ipv6.length));
        } catch (UnknownHostException e) {
            throw new IllegalStateException("four bytes are always an IPv4 address", e);
        }
    }
}
