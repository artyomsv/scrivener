package docvault.service.web;

import docvault.service.vault.CheckPurpose;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The REST method needs a passed check for exactly this purpose (docs/spec/03, section 2, step 13).
 * Nothing in the service reads it yet: until the vault session exists, no such method can answer.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface FreshCheck {

    CheckPurpose value();
}
