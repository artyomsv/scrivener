package docvault.service.storage;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The words after "mark-storage".
 *
 * @param isReal false when the command only looks
 * @param replaced the ID in a marker that may be replaced, or {@link #UNREADABLE}
 */
record MarkWish(boolean isReal, Optional<String> replaced) {

    /** Stands for the ID of a marker that nobody can read. */
    static final String UNREADABLE = "unreadable";

    /** Empty when nobody can know what is wanted. */
    static Optional<MarkWish> parse(List<String> words) {
        if (words.isEmpty()) {
            return Optional.of(new MarkWish(false, Optional.empty()));
        }
        if (words.equals(List.of("--real"))) {
            return Optional.of(new MarkWish(true, Optional.empty()));
        }
        if (words.size() == 3 && words.subList(0, 2).equals(List.of("--real", "--replace"))) {
            return Optional.of(words.get(2))
                    .filter(word -> word.equals(UNREADABLE) || isId(word))
                    .map(word -> new MarkWish(true, Optional.of(word)));
        }
        return Optional.empty();
    }

    boolean permits(String marker) {
        return replaced.filter(marker::equals).isPresent();
    }

    /** Only the full form, as the command shows it. */
    private static boolean isId(String text) {
        try {
            return UUID.fromString(text).toString().equals(text);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
