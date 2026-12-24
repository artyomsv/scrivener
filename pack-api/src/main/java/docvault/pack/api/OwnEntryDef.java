package docvault.pack.api;

/** An own entry that a return can hold. With money it has an amount, else a text. */
public record OwnEntryDef(String id, String nameKey, boolean money) {

    public OwnEntryDef {
        Rules.text(id, "id");
        Rules.text(nameKey, "nameKey");
    }
}
