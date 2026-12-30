package docvault.service.document;

import com.fasterxml.jackson.annotation.JsonInclude;
import docvault.pack.api.ValueState;
import docvault.service.document.DocumentContentV1.Attribute;
import docvault.service.document.DocumentContentV1.Difference;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * A property of a document as its user sees it (docs/spec/03, section 10).
 *
 * @param value missing when the reading found none, or when a person said that there is none
 * @param state marked here and not at the record, as in {@code Items}
 * @param differs a newer reading that is not equal
 */
// holds content
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AttributeView<T>(
        T value,
        @Schema(required = true) ValueState state,
        Place place,
        DifferenceView<T> differs) {

    /** What the newer reading found. */
    // holds content
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DifferenceView<T>(@Schema(required = true) T value, Place place) {

        static <T> DifferenceView<T> of(Difference<T> stored) {
            return new DifferenceView<>(stored.value(), stored.place().orElse(null));
        }

        @Override
        public String toString() {
            return "DifferenceView[]";
        }
    }

    static <T> AttributeView<T> of(Attribute<T> stored) {
        return new AttributeView<>(
                stored.value().orElse(null),
                stored.state(),
                stored.place().orElse(null),
                stored.differs().map(DifferenceView::of).orElse(null));
    }

    @Override
    public String toString() {
        return "AttributeView[]";
    }
}
