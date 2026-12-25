package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@Covers("NFR-68")
class RefusalTest {

    @Test
    void aRefusalHoldsOnlyItsCode() {
        Refusal refusal = new Refusal(ErrorCode.VAULT_LOCKED);

        assertEquals(ErrorCode.VAULT_LOCKED, refusal.code());
        assertEquals("vault_locked", refusal.getMessage());
        assertEquals(List.of(), refusal.fields());
        assertEquals(Optional.empty(), refusal.retryAfter());
    }

    @Test
    void theOwnWaitingTimeWins() {
        Duration own = Duration.ofMinutes(10);

        assertEquals(Optional.of(own), new Refusal(ErrorCode.TOO_MANY_REQUESTS, own).retryAfter());
        assertEquals(
                Optional.of(Duration.ofSeconds(1)),
                new Refusal(ErrorCode.TOO_MANY_REQUESTS).retryAfter());
        assertThrows(IllegalArgumentException.class, () -> new Refusal(ErrorCode.NOT_FOUND, own));
    }

    @Test
    void aPartOfASecondIsAWholeOne() {
        Refusal refusal = new Refusal(ErrorCode.TOO_MANY_REQUESTS, Duration.ofMillis(1));

        assertEquals(Optional.of(Duration.ofSeconds(1)), refusal.retryAfter());
    }

    @Test
    void wrongFieldsAreNamed() {
        Refusal refusal = Refusal.ofField("limit", FieldCode.TOO_LARGE);

        assertEquals(ErrorCode.INVALID_FIELD, refusal.code());
        assertEquals(List.of(new FieldFault("limit", FieldCode.TOO_LARGE)), refusal.fields());
        assertThrows(IllegalArgumentException.class, () -> Refusal.ofFields(List.of()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "CANARY-name", "a b", "Name", "a.b", "a[0]"})
    void anotherTextIsNoNameOfAField(String name) {
        assertThrows(
                IllegalArgumentException.class, () -> new FieldFault(name, FieldCode.REQUIRED));
    }
}
