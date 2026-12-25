package docvault.service.web;

import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.spi.Bean;
import jakarta.enterprise.inject.spi.BeanManager;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.HttpMethod;
import jakarta.ws.rs.Path;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** The state that each REST method needs, read once from the resources of the running service. */
@Singleton
class NeededStates {

    /**
     * One REST method.
     *
     * @param shape the template without the names of its variables, because they make no difference
     * @param method for example GET
     */
    private record Entry(Pattern path, String shape, String method, State state) {

        static Entry of(String template, String method, State state) {
            String shape = template.replaceAll("\\{[A-Za-z]+}", "{}");
            return new Entry(Route.patternOf(template), shape, method, state);
        }

        int fixedCharacters() {
            return shape.replace("{}", "").length();
        }
    }

    private final List<Entry> entries = new ArrayList<>();

    @Inject
    NeededStates(BeanManager beans) {
        this(
                beans.getBeans(Object.class, Any.Literal.INSTANCE).stream()
                        .<Class<?>>map(Bean::getBeanClass)
                        .collect(Collectors.toSet()));
    }

    NeededStates(Collection<Class<?>> types) {
        for (Class<?> type : types) {
            Path start = type.getAnnotation(Path.class);
            if (start != null) {
                addMethods(type, start.value());
            }
        }
    }

    private void addMethods(Class<?> type, String start) {
        Stream.concat(Arrays.stream(type.getDeclaredMethods()), Arrays.stream(type.getMethods()))
                .distinct()
                .forEach(method -> addMethod(method, start));
    }

    private void addMethod(Method method, String start) {
        List<String> names =
                Arrays.stream(method.getAnnotations())
                        .map(found -> found.annotationType().getAnnotation(HttpMethod.class))
                        .filter(Objects::nonNull)
                        .map(HttpMethod::value)
                        .toList();
        Path end = method.getAnnotation(Path.class);
        if (names.isEmpty() && end == null) {
            return;
        }
        Needs needs = method.getAnnotation(Needs.class);
        if (names.size() != 1 || needs == null) {
            throw new IllegalStateException(
                    method + " needs one annotation like @GET, and @Needs with its state");
        }
        String template = end == null ? start : start + end.value();
        entries.add(Entry.of(template, names.getFirst(), needs.value()));
    }

    /**
     * The methods of this path with their states. It is empty for a path without a resource. When
     * two templates fit, the one with more fixed characters wins, as in the choice of the resource.
     */
    Map<String, State> of(String path) {
        Optional<String> best =
                entries.stream()
                        .filter(entry -> entry.path().matcher(path).matches())
                        .max(Comparator.comparingInt(Entry::fixedCharacters))
                        .map(Entry::shape);
        return entries.stream()
                .filter(entry -> best.equals(Optional.of(entry.shape())))
                .collect(Collectors.toMap(Entry::method, Entry::state));
    }
}
