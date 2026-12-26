package docvault.service.storage;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The words after "mark-storage".
 *
 * @param isReal false when the command only looks
 * @param replaced the ID in a marker that may be replaced
 */
record MarkWish(boolean isReal, Optional<UUID> replaced) {

    /** Empty when nobody can know what is wanted. */
    static Optional<MarkWish> parse(List<String> words) {
        if (words.isEmpty()) {
            return Optional.of(new MarkWish(false, Optional.empty()));
        }
        if (words.equals(List.of("--real"))) {
            return Optional.of(new MarkWish(true, Optional.empty()));
        }
        if (words.size() == 3 && words.subList(0, 2).equals(List.of("--real", "--replace"))) {
            return id(words.get(2)).map(id -> new MarkWish(true, Optional.of(id)));
        }
        return Optional.empty();
    }

    /** Only the full form, as the command shows it. */
    private static Optional<UUID> id(String text) {
        try {
            return Optional.of(UUID.fromString(text)).filter(id -> id.toString().equals(text));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
