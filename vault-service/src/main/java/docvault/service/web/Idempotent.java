package docvault.service.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The REST method needs the header Idempotency-Key (docs/spec/03, section 6). It is in the OpenAPI
 * file. The check of the key comes with the first method that creates something.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Idempotent {}
