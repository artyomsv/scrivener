package docvault.pack.api;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** The public types of this module. Gradle starts the tests in the folder of the module. */
final class PublicTypes {

    private static final Path FOLDER = Path.of("src", "main", "java", "docvault", "pack", "api");

    private PublicTypes() {}

    static List<Class<?>> all() throws IOException {
        List<String> names;
        try (Stream<Path> files = Files.list(FOLDER)) {
            names =
                    files.map(file -> file.getFileName().toString().replace(".java", ""))
                            .filter(name -> !name.equals("package-info"))
                            .toList();
        }
        List<Class<?>> types = new ArrayList<>();
        for (String name : names) {
            Class<?> type = type(name);
            if (Modifier.isPublic(type.getModifiers())) {
                types.add(type);
            }
        }
        return List.copyOf(types);
    }

    private static Class<?> type(String name) {
        try {
            return Class.forName("docvault.pack.api." + name);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }
}
