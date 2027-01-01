package docvault.service.web;

import io.quarkus.smallrye.openapi.OpenApiFilter;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.eclipse.microprofile.openapi.OASFilter;
import org.eclipse.microprofile.openapi.annotations.Operation;
import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.AnnotationTarget;
import org.jboss.jandex.AnnotationValue;
import org.jboss.jandex.DotName;
import org.jboss.jandex.IndexView;
import org.jboss.jandex.MethodInfo;

/**
 * Writes our annotations into the OpenAPI file (docs/spec/03, section 16). Quarkus runs it only in
 * the build, never in the running service.
 */
@OpenApiFilter(stages = OpenApiFilter.RunStage.BUILD)
public class ApiFileFilter implements OASFilter {

    private final Map<String, MethodInfo> methods = new HashMap<>();

    /** Quarkus gives the index of all our classes. */
    public ApiFileFilter(IndexView index) {
        for (AnnotationInstance found : index.getAnnotations(nameOf(Operation.class))) {
            AnnotationValue id = found.value("operationId");
            if (id != null && found.target().kind() == AnnotationTarget.Kind.METHOD) {
                methods.put(id.asString(), found.target().asMethod());
            }
        }
    }

    /** The operation ID leads from the entry of the file to our method. */
    @Override
    public org.eclipse.microprofile.openapi.models.Operation filterOperation(
            org.eclipse.microprofile.openapi.models.Operation operation) {
        MethodInfo method = methods.get(operation.getOperationId());
        if (method != null) {
            onValue(
                    method,
                    Needs.class,
                    state -> operation.addExtension("x-needs", state.asEnum()));
            onValue(
                    method,
                    FreshCheck.class,
                    purposes ->
                            operation.addExtension(
                                    "x-fresh-check", List.of(purposes.asEnumArray())));
            onValue(
                    method,
                    SpecialErrors.class,
                    codes -> operation.addExtension("x-errors", inJson(codes)));
            if (method.hasAnnotation(nameOf(Idempotent.class))) {
                operation.addExtension("x-idempotent", true);
            }
            if (method.hasAnnotation(nameOf(NeedsLoginMark.class))) {
                operation.addExtension("x-login-mark", true);
            }
        }
        return operation;
    }

    private static List<String> inJson(AnnotationValue codes) {
        return Arrays.stream(codes.asEnumArray())
                .map(code -> ErrorCode.valueOf(code).toString())
                .sorted()
                .toList();
    }

    private static void onValue(
            MethodInfo method, Class<?> annotation, Consumer<AnnotationValue> use) {
        AnnotationInstance found = method.annotation(nameOf(annotation));
        if (found != null) {
            use.accept(found.value());
        }
    }

    private static DotName nameOf(Class<?> type) {
        return DotName.createSimple(type.getName());
    }
}
