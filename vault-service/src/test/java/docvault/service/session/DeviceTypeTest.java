package docvault.service.session;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The kind of the device is all that stays of the user agent. */
@Covers("NFR-02")
class DeviceTypeTest {

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) TEST | DESKTOP",
                "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) TEST | DESKTOP",
                "Mozilla/5.0 (X11; Linux x86_64) TEST | DESKTOP",
                "Mozilla/5.0 (X11; CrOS x86_64 0.0) TEST | DESKTOP",
                "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) TEST Mobile | PHONE",
                "Mozilla/5.0 (Linux; Android 10; K) TEST Mobile | PHONE",
                "Mozilla/5.0 (iPad; CPU OS 12_0 like Mac OS X) TEST Mobile | TABLET",
                "Mozilla/5.0 (Linux; Android 10; K) TEST | TABLET",
                "TEST-tool/0.0 | OTHER",
                "'' | OTHER",
                "| OTHER"
            })
    void theUserAgentGivesTheDeviceType(String userAgent, DeviceType device) {
        assertEquals(device, DeviceType.of(userAgent));
    }
}
