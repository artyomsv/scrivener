package docvault.service.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The REST method takes something that waited in the page, so the request must say for which login
 * it is, in the header X-Docvault-Login (docs/spec/03, section 10). LoginMarkFilter refuses it for
 * another login. The annotation is also in the OpenAPI file.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface NeedsLoginMark {}
