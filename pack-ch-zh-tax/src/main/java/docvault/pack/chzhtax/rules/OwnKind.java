package docvault.pack.chzhtax.rules;

import java.util.regex.Pattern;

/** The form of an own entry (docs/spec/07, section 4.2). All but MONEY are a text. */
enum OwnKind {
    MONEY("(?!)"),
    YES_NO("YES|NO"),
    YES("YES"),
    PERSON("[0-9a-f-]{36}"),
    COUNT("\\d{1,9}"),
    DECIMAL("\\d{1,9}(?:\\.\\d{1,9})?"),
    TRAVEL_KIND("NONE|PUBLIC|BICYCLE|CAR|MOTORCYCLE"),
    TRAVEL_REASON("NO_PUBLIC_TRANSPORT|SAVES_ONE_HOUR|EMPLOYER_NEEDS_IT|HEALTH"),
    ASSET_COST_KIND("FLAT|ACTUAL"),
    CHILD_UPKEEP("[0-9a-f-]{36}=(?:YES|NO)(?:,[0-9a-f-]{36}=(?:YES|NO))*");

    private final Pattern form;

    OwnKind(String form) {
        this.form = Pattern.compile(form);
    }

    boolean reads(String text) {
        return form.matcher(text).matches();
    }
}
