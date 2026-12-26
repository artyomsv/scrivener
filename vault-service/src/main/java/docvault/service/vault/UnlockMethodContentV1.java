package docvault.service.vault;

import java.util.Objects;
import java.util.Optional;

/**
 * The content of an unlock method (part 02, section 9).
 *
 * @param label empty for a recovery key that got only its number
 * @param keyNumber the number on the printed sheet, only for a {@code RECOVERY_KEY}
 */
// holds content
public record UnlockMethodContentV1(Optional<String> label, Optional<Integer> keyNumber) {

    public UnlockMethodContentV1 {
        Objects.requireNonNull(label);
        Objects.requireNonNull(keyNumber);
    }

    @Override
    public String toString() {
        return "UnlockMethodContentV1[label of "
                + label.map(String::length).orElse(0)
                + " characters]";
    }
}
