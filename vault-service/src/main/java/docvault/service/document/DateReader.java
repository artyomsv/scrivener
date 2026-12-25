package docvault.service.document;

import docvault.text.Fold;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads a date with day, month and year. */
final class DateReader {

    private static final String DAY = "(?<day>[0-9]{1,2})";
    private static final String MONTH = "(?<month>[0-9]{1,2})";
    private static final String NAME = "(?<name>\\p{L}{3,9})\\.?";
    private static final String YEAR = "(?<year>[0-9]{4}|[0-9]{2})";
    private static final String LONG_YEAR = "(?<year>[0-9]{4})";

    private static final Pattern NUMBERS = Pattern.compile(DAY + "\\. ?" + MONTH + "\\. ?" + YEAR);
    private static final Pattern NORMAL_FORM =
            Pattern.compile("(?<year>[0-9]{4})-(?<month>[0-9]{2})-(?<day>[0-9]{2})");
    private static final Pattern DAY_FIRST =
            Pattern.compile(DAY + "(?:\\.|st|nd|rd|th)? ?" + NAME + " ?" + YEAR);

    /** With two digits for the year, a gap in "January 1970" would look like a day. */
    private static final Pattern NAME_FIRST =
            Pattern.compile(NAME + " ?" + DAY + "(?:st|nd|rd|th)?(?:, ?| )" + LONG_YEAR);

    /** German and English names after the fold, and their short forms. */
    private static final Map<String, Integer> MONTHS =
            Map.ofEntries(
                    Map.entry("januar", 1),
                    Map.entry("january", 1),
                    Map.entry("jan", 1),
                    Map.entry("februar", 2),
                    Map.entry("february", 2),
                    Map.entry("feb", 2),
                    Map.entry("maerz", 3),
                    Map.entry("march", 3),
                    Map.entry("maer", 3),
                    Map.entry("mar", 3),
                    Map.entry("april", 4),
                    Map.entry("apr", 4),
                    Map.entry("mai", 5),
                    Map.entry("may", 5),
                    Map.entry("juni", 6),
                    Map.entry("june", 6),
                    Map.entry("jun", 6),
                    Map.entry("juli", 7),
                    Map.entry("july", 7),
                    Map.entry("jul", 7),
                    Map.entry("august", 8),
                    Map.entry("aug", 8),
                    Map.entry("september", 9),
                    Map.entry("sept", 9),
                    Map.entry("sep", 9),
                    Map.entry("oktober", 10),
                    Map.entry("october", 10),
                    Map.entry("okt", 10),
                    Map.entry("oct", 10),
                    Map.entry("november", 11),
                    Map.entry("nov", 11),
                    Map.entry("dezember", 12),
                    Map.entry("december", 12),
                    Map.entry("dez", 12),
                    Map.entry("dec", 12));

    private DateReader() {}

    /** Empty, if this is not one day of the calendar. */
    static Optional<String> read(String text, int currentYear) {
        for (Pattern form : new Pattern[] {NUMBERS, NORMAL_FORM}) {
            Matcher date = form.matcher(text);
            if (date.matches()) {
                return day(date, Integer.parseInt(date.group("month")), currentYear);
            }
        }
        for (Pattern form : new Pattern[] {DAY_FIRST, NAME_FIRST}) {
            Matcher date = form.matcher(text);
            if (date.matches()) {
                Integer month = MONTHS.get(Fold.fold(date.group("name")).text());
                return month == null ? Optional.empty() : day(date, month, currentYear);
            }
        }
        return Optional.empty();
    }

    private static Optional<String> day(Matcher date, int month, int currentYear) {
        int year = fullYear(date.group("year"), currentYear + 1);
        try {
            int day = Integer.parseInt(date.group("day"));
            return Optional.of(LocalDate.of(year, month, day).toString());
        } catch (DateTimeException e) {
            // For example the 30th of February.
            return Optional.empty();
        }
    }

    /** Two digits: the century that gives a year not later than the latest one. */
    private static int fullYear(String printed, int latest) {
        int year = Integer.parseInt(printed);
        if (printed.length() > 2) {
            return year;
        }
        int inThisCentury = latest - latest % 100 + year;
        return inThisCentury > latest ? inThisCentury - 100 : inThisCentury;
    }
}
