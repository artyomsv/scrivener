package docvault.service.web;

import docvault.service.vault.CheckPurpose;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The REST method needs a passed check for one of these purposes (docs/spec/03, section 2, step
 * 13). The action uses it with FreshChecks, in its own transaction. FreshCheckFilter reads this.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface FreshCheck {

    CheckPurpose[] value();
}
