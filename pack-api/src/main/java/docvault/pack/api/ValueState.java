package docvault.pack.api;

/** Who stands behind a value. A pack never sets CHECKED: only a person does. */
public enum ValueState {
    MACHINE,
    UNCLEAR,
    CALCULATED,
    CHECKED
}
