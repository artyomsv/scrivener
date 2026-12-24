package docvault.service.export;

import java.math.BigDecimal;

/** One cell of a CSV file. The type decides how it is written, not its content. */
sealed interface CsvCell {

    static CsvCell of(String text) {
        return new TextCell(text);
    }

    static CsvCell of(BigDecimal number) {
        return new NumberCell(number);
    }

    // holds content
    record TextCell(String value) implements CsvCell {
        @Override
        public String toString() {
            return "TextCell[length=" + value.length() + "]";
        }
    }

    // holds content
    record NumberCell(BigDecimal value) implements CsvCell {
        @Override
        public String toString() {
            return "NumberCell[]";
        }
    }

    /** There is no value. It fits in each column. */
    record EmptyCell() implements CsvCell {}
}
