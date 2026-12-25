package docvault.service.storage;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import java.net.InetAddress;
import java.net.UnknownHostException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@Covers("NFR-62")
class AddressGuardTest {

    @ParameterizedTest
    @ValueSource(
            strings = {
                "127.0.0.1",
                "127.255.0.1",
                "169.254.169.254",
                "0.0.0.0",
                "::1",
                "::",
                "fe80::1",
                "::ffff:127.0.0.1",
                "::127.0.0.1",
                "64:ff9b::169.254.169.254"
            })
    void anAddressOfThisMachineOrLinkIsRefused(String address) {
        InetAddress good = InetAddress.ofLiteral("10.0.0.1");
        InetAddress bad = InetAddress.ofLiteral(address);
        AddressGuard guard = new AddressGuard(host -> new InetAddress[] {good, bad});

        assertThrows(ForbiddenAddressException.class, () -> guard.resolve("s3.localhost"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"10.0.0.1", "192.0.2.1", "fd00::1", "2001:db8::1", "64:ff9b::a00:1"})
    void anotherAddressIsTheOneThatIsCalled(String address) throws UnknownHostException {
        InetAddress[] found = {InetAddress.ofLiteral(address)};

        assertArrayEquals(found, new AddressGuard(host -> found).resolve("s3.localhost"));
    }

    @Test
    void aNameWithoutAnAddressIsUnknown() {
        AddressGuard guard = new AddressGuard(host -> new InetAddress[0]);

        assertThrows(UnknownHostException.class, () -> guard.resolve("s3.localhost"));
    }
}
