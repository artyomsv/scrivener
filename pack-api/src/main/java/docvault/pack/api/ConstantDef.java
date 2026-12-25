package docvault.pack.api;

/** Where a constant comes from. The place is a text of the source, not a page number of a file. */
public record ConstantDef(String id, String sourceNeedId, String place) {

    public ConstantDef {
        Rules.text(id, "id");
        Rules.text(sourceNeedId, "sourceNeedId");
        Rules.text(place, "place");
    }
}
