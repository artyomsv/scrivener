package docvault.service.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The REST method creates a record and needs the header Idempotency-Key (docs/spec/03, section 5).
 * IdempotencyFilter reads it, and the service makes the record with {@link Idempotency}. The
 * annotation is also in the OpenAPI file.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Idempotent {}
