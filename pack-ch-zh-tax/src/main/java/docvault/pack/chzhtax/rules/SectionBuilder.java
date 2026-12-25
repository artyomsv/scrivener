package docvault.pack.chzhtax.rules;

import docvault.pack.chzhtax.rules.FormLine.Kind;
import java.util.ArrayList;
import java.util.List;

/** Writes down the lines of a section as the form shows them, one call for each printed line. */
final class SectionBuilder {

    private final String shortId;
    private final String originalName;
    private final List<FormLine> lines = new ArrayList<>();

    SectionBuilder(String shortId, String originalName) {
        this.shortId = shortId;
        this.originalName = originalName;
    }

    /** A line with one column. */
    SectionBuilder one(String number, String code, String name) {
        return add(Column.BOTH, number, code, name, Kind.NORMAL);
    }

    /** A line with a column for the state tax and one for the federal tax. */
    SectionBuilder two(String number, String code, String name) {
        return both(number, code, name, Kind.NORMAL);
    }

    /** A line in a part with two columns that has a field in only one of them. */
    SectionBuilder only(Column column, String number, String code, String name) {
        return add(column, number, code, name, Kind.NORMAL);
    }

    SectionBuilder totalOne(String number, String code, String name) {
        return add(Column.BOTH, number, code, name, Kind.TOTAL);
    }

    SectionBuilder totalTwo(String number, String code, String name) {
        return both(number, code, name, Kind.TOTAL);
    }

    SectionBuilder openOne(String number, String code, String name) {
        return add(Column.BOTH, number, code, name, Kind.OPEN);
    }

    SectionBuilder openTwo(String number, String code, String name) {
        return both(number, code, name, Kind.OPEN);
    }

    SectionBuilder openOnly(Column column, String number, String code, String name) {
        return add(column, number, code, name, Kind.OPEN);
    }

    FormSection build() {
        return new FormSection(shortId, originalName, lines);
    }

    private SectionBuilder both(String number, String code, String name, Kind kind) {
        return add(Column.STATE, number, code, name, kind)
                .add(Column.FEDERAL, number, code, name, kind);
    }

    private SectionBuilder add(Column column, String number, String code, String name, Kind kind) {
        lines.add(new FormLine(shortId, code, column, number, name, kind));
        return this;
    }
}
