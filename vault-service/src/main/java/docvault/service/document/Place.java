package docvault.service.document;

import java.math.BigDecimal;
import java.util.List;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * A place on a page (docs/spec/README, section 6).
 *
 * @param page from 1, counted in the upload
 * @param box left, top, right and bottom, each from 0 to 1, from the top left corner of the page
 */
// holds content
@Schema(requiredProperties = {"page", "box"})
public record Place(int page, List<BigDecimal> box) {

    public Place {
        box = List.copyOf(box);
        if (page < 1 || box.size() != 4 || !box.stream().allMatch(Place::isOnPage)) {
            throw new IllegalArgumentException("not a place on a page");
        }
    }

    private static boolean isOnPage(BigDecimal number) {
        return number.signum() >= 0 && number.compareTo(BigDecimal.ONE) <= 0;
    }

    @Override
    public String toString() {
        return "Place[]";
    }
}
