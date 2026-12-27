package docvault.service.web;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Reads the query parameters "offset" and "limit" (docs/spec/03, section 4). A resource takes both
 * as a text, because Quarkus answers 404 to a bad number.
 */
@Singleton
public class Paging {

    // L21
    static final int MOST = 200;

    private static final Pattern NUMBER = Pattern.compile("-?[0-9]+");

    private final int usual;

    @Inject
    Paging(WebLimits limits) {
        this(limits.pageSize());
    }

    Paging(int usual) {
        if (usual < 1 || usual > MOST) {
            throw new IllegalArgumentException("docvault.web.page-size is not 1 to " + MOST);
        }
        this.usual = usual;
    }

    /** A missing parameter is null and gets its default. A bad one is refused, never corrected. */
    public PageParams read(String offset, String limit) {
        List<FieldFault> faults = new ArrayList<>();
        int first = number("offset", offset, 0, 0, Integer.MAX_VALUE, faults);
        int size = number("limit", limit, usual, 1, MOST, faults);
        if (!faults.isEmpty()) {
            throw Refusal.ofFields(faults);
        }
        return new PageParams(first, size);
    }

    /** The same for a body, where both are numbers already. */
    public PageParams ofNumbers(Long offset, Long limit) {
        return read(
                offset == null ? null : offset.toString(), limit == null ? null : limit.toString());
    }

    private static int number(
            String name, String text, int usual, int least, int most, List<FieldFault> faults) {
        if (text == null) {
            return usual;
        }
        if (!NUMBER.matcher(text).matches()) {
            faults.add(new FieldFault(name, FieldCode.WRONG_FORMAT));
            return usual;
        }
        BigInteger number = new BigInteger(text);
        if (number.compareTo(BigInteger.valueOf(least)) < 0) {
            faults.add(new FieldFault(name, FieldCode.TOO_SMALL));
            return usual;
        }
        if (number.compareTo(BigInteger.valueOf(most)) > 0) {
            faults.add(new FieldFault(name, FieldCode.TOO_LARGE));
            return usual;
        }
        return number.intValue();
    }
}
