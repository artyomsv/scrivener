package docvault.service.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The special error codes of a REST method, as in the endpoint tables of docs/spec/03. They are
 * only for the OpenAPI file. A code that is always possible is not named.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface SpecialErrors {

    ErrorCode[] value();
}
