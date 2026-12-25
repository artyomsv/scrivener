package docvault.service.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Names the least state of a REST method. NeedsFilter checks it before the method runs. A method
 * without it stops the build (T-ARC-08) and the start of the service.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface Needs {

    State value();
}
