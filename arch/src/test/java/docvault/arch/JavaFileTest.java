package docvault.arch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.JavaFile.Part;
import java.util.List;
import org.junit.jupiter.api.Test;

class JavaFileTest {

    private static final JavaFile FILE =
            JavaFile.read(
                    """
                    package test;

                    /** A class { with brackets. */
                    @Test(names = {"a", "}"})
                    public final class Outer<T extends List<T>> implements Runnable {
                        private static final int[] NUMBERS = {1, 2};
                        private final Runnable field = () -> { call(); };

                        static { call(); }

                        Outer() throws IOException, Error { super(); }

                        @Override
                        public void run() {
                            if (a) { call(); } else { call('{'); }
                            for (int i = 0; i < 1; i++) { call(() -> { call(); }); }
                            Object other = new Object() {
                                @Override
                                public String toString() { return "}"; }
                            };
                        }

                        <A> Map<A, int[]> generic(
                                List<A> first, @Test("(") boolean second) {
                            return null;
                        }

                        enum Size {
                            SMALL,
                            LARGE("a") {
                                void inLarge() {}
                            };

                            Size(String... names) {}
                        }

                        record Pair<A>(A one, List<A> two) {
                            Pair {
                                call();
                            }
                        }

                        interface Shape {
                            void draw(boolean fill);
                        }
                    }
                    """);

    @Test
    void findsTheTypes() {
        assertEquals(List.of("Outer", "Pair", "Shape", "Size"), names(FILE.types()));
    }

    @Test
    void findsTheMethodsAndConstructors() {
        assertEquals(
                List.of("Outer", "Pair", "Size", "draw", "generic", "inLarge", "run", "toString"),
                names(FILE.methods()));
    }

    @Test
    void readsTheParameters() {
        assertEquals("", FILE.parameters(part(FILE.methods(), "run")));
        assertEquals("boolean fill", FILE.parameters(part(FILE.methods(), "draw")));
        assertEquals("A one, List<A> two", FILE.parameters(part(FILE.types(), "Pair")));
        assertEquals("", FILE.parameters(part(FILE.methods(), "Pair")));
    }

    /** Annotations and comments do not count, so the first line is the one with the name. */
    @Test
    void countsTheLines() {
        assertEquals(5, FILE.firstLine(part(FILE.types(), "Outer")));
        assertEquals(42, FILE.lines(part(FILE.types(), "Outer")));
        assertEquals(14, FILE.firstLine(part(FILE.methods(), "run")));
        assertEquals(8, FILE.lines(part(FILE.methods(), "run")));
        assertEquals(3, FILE.lines(part(FILE.methods(), "Pair")));
        assertEquals(1, FILE.lines(part(FILE.methods(), "draw")));
    }

    @Test
    void refusesBracketsThatDoNotFit() {
        for (String text : List.of("class A {", "class A { } }", "class A { void a( { } }")) {
            assertThrows(IllegalStateException.class, () -> JavaFile.read(text), text);
        }
    }

    /** A class without a name has an empty name and is left out. */
    private static List<String> names(List<Part> parts) {
        return parts.stream()
                .map(part -> part.head().name())
                .filter(name -> !name.isEmpty())
                .sorted()
                .toList();
    }

    private static Part part(List<Part> parts, String name) {
        return parts.stream()
                .filter(part -> part.head().name().equals(name))
                .findFirst()
                .orElseThrow();
    }
}
