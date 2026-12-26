package docvault.service.period;

import docvault.pack.api.ChecklistItem;
import docvault.pack.api.DocumentTypeDef;
import docvault.pack.api.FieldDef;
import docvault.pack.api.ValueType;
import docvault.pack.api.YearFacts;
import docvault.service.pack.SmallPack;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/** A pack whose checklist is a fixed answer. It keeps what it was asked. */
final class AnsweringPack extends SmallPack {

    static final String ID = "TEST-other";
    static final String LETTER = ID + ".letter";

    /** A type with a key value and one more value. */
    static final String BILL = ID + ".bill";

    static final String KEY_VALUE = ID + ".amount";
    static final String OTHER_VALUE = ID + ".note";

    final List<Optional<YearFacts>> previous = new ArrayList<>();

    private final Supplier<List<ChecklistItem>> answer;

    AnsweringPack(ChecklistItem... answer) {
        this(() -> List.of(answer));
    }

    AnsweringPack(Supplier<List<ChecklistItem>> answer) {
        this.answer = answer;
    }

    @Override
    public List<DocumentTypeDef> documentTypes() {
        return List.of(
                new DocumentTypeDef(LETTER, LETTER, "TEST-letter", List.of(), List.of()),
                new DocumentTypeDef(
                        BILL, BILL, "TEST-bill", List.of(KEY_VALUE, OTHER_VALUE), List.of()));
    }

    @Override
    public List<FieldDef> fields() {
        return List.of(
                new FieldDef(KEY_VALUE, KEY_VALUE, "TEST-amount", ValueType.MONEY, true, false),
                new FieldDef(OTHER_VALUE, OTHER_VALUE, "TEST-note", ValueType.TEXT, false, false));
    }

    @Override
    public List<ChecklistItem> checklist(YearFacts current, Optional<YearFacts> before) {
        previous.add(before);
        return answer.get();
    }
}
