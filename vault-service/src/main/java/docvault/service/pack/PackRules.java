package docvault.service.pack;

import docvault.pack.api.DocumentTypeDef;
import docvault.pack.api.ExtractionDef;
import docvault.pack.api.FieldDef;
import docvault.pack.api.Pack;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Start check 13 as pure functions (docs/spec/09, section 13). True means: the start goes on. What
 * needs a year or the facts of a user is not known at the start.
 */
final class PackRules {

    private static final Pattern PACK_ID = Pattern.compile("[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*");

    /** What follows the pack ID, for example ".test_amount" or ".test_amount.first". */
    private static final Pattern REST = Pattern.compile("(?:\\.[a-z0-9]+(?:_[a-z0-9]+)*)+");

    private PackRules() {}

    /**
     * Each enabled pack is there exactly once. Without a choice no pack may be there, so a
     * forgotten key does not start a service that knows no paper.
     */
    static boolean isChoiceValid(List<String> enabled, List<String> found) {
        if (enabled.isEmpty()) {
            return found.isEmpty();
        }
        return isUnique(enabled)
                && enabled.stream()
                        .allMatch(id ->
                                PACK_ID.matcher(id).matches()
                                        && Collections.frequency(found, id) == 1);
    }

    /** A document type and a field may have the same ID, because nobody asks for both at once. */
    static boolean isPackValid(Pack pack) {
        String packId = pack.info().id();
        List<String> types = pack.documentTypes().stream().map(DocumentTypeDef::id).toList();
        List<String> fields = pack.fields().stream().map(FieldDef::id).toList();
        return areIdsValid(packId, types)
                && areIdsValid(packId, fields)
                && pack.documentTypes().stream().allMatch(type -> areFieldsKnown(type, fields))
                && types.stream()
                        .flatMap(type -> pack.extraction(type).stream())
                        .map(ExtractionDef::answerSchemaJson)
                        .allMatch(AnswerSchema::isPortable);
    }

    private static boolean areIdsValid(String packId, List<String> ids) {
        return isUnique(ids)
                && ids.stream()
                        .allMatch(id ->
                                id.startsWith(packId)
                                        && REST.matcher(id.substring(packId.length())).matches());
    }

    private static boolean areFieldsKnown(DocumentTypeDef type, List<String> fields) {
        return isUnique(type.fieldIds())
                && fields.containsAll(type.fieldIds())
                && isUnique(type.duplicateFieldIds())
                && type.fieldIds().containsAll(type.duplicateFieldIds());
    }

    private static boolean isUnique(List<String> ids) {
        return new HashSet<>(ids).size() == ids.size();
    }
}
