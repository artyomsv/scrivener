package docvault.service.content;

import java.math.BigDecimal;
import java.util.List;

/**
 * A place on a page (docs/spec/README, section 6).
 *
 * @param page counted from 1 in the upload
 * @param box x0, y0, x1 and y1 from 0 to 1, from the top left corner of the upright page
 */
// holds content
public record Place(int page, List<BigDecimal> box) {

    public Place {
        box = List.copyOf(box);
        if (page < 1 || box.size() != 4 || !box.stream().allMatch(Place::isOnThePage)) {
            throw new IllegalArgumentException("not a place on a page");
        }
    }

    private static boolean isOnThePage(BigDecimal part) {
        return part.signum() >= 0 && part.compareTo(BigDecimal.ONE) <= 0;
    }

    @Override
    public String toString() {
        return "Place[]";
    }
}
