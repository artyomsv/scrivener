package docvault.service.document;

import docvault.service.web.FieldCode;
import docvault.service.web.FieldFault;
import docvault.service.web.PageParams;
import docvault.service.web.Paging;
import docvault.service.web.Refusal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The body of POST /api/documents/query (docs/spec/03, section 10). Its first form has only the
 * place of the page. The rest is refused, so nobody takes a full list for a filtered one.
 *
 * @param filter only an empty one
 * @param withCounts only false
 * @param sort only the default
 */
// holds content
public record DocumentQuery(
        Map<String, Object> filter,
        Boolean withCounts,
        DocumentSort sort,
        Long offset,
        Long limit) {

    /** The order of the list. */
    public record DocumentSort(DocumentSortBy by, SortDirection direction) {

        private static final DocumentSort USUAL =
                new DocumentSort(DocumentSortBy.UPLOADED, SortDirection.DESC);
    }

    public enum DocumentSortBy {
        UPLOADED,
        NAME,
        YEAR,
        TYPE,
        ISSUER,
        REVIEW_STATE
    }

    public enum SortDirection {
        ASC,
        DESC
    }

    /** Refuses what is not built yet, and gives the page. */
    PageParams check(Paging paging) {
        List<FieldFault> faults = new ArrayList<>();
        if (filter != null && filter.size() > 100) {
            // The name inside is a text of the client, so the answer does not repeat it.
            faults.add(new FieldFault("filter", FieldCode.NOT_ALLOWED));
        }
        if (withCounts != null && withCounts) {
            faults.add(new FieldFault("withCounts", FieldCode.NOT_ALLOWED));
        }
        if (sort != null && !sort.equals(DocumentSort.USUAL)) {
            faults.add(new FieldFault("sort", FieldCode.NOT_ALLOWED));
        }
        if (!faults.isEmpty()) {
            throw Refusal.ofFields(faults);
        }
        return paging.ofNumbers(offset, limit);
    }

    @Override
    public String toString() {
        return "DocumentQuery";
    }
}
