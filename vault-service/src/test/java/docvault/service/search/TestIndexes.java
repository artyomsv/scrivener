package docvault.service.search;

import docvault.pack.api.ValueState;
import docvault.service.document.DocumentId;
import docvault.service.document.ReviewState;
import docvault.service.document.UploadContentV1.ReadingState;
import docvault.service.document.UploadId;
import docvault.service.session.VaultOpened;
import docvault.service.vault.dao.VaultRef;
import docvault.text.SearchQueryBuilder;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Made-up entries, searches and a look into the memory, for the tests of the index. */
public final class TestIndexes {

    /** Far more than any step of a test needs. Only a fault waits so long. */
    private static final Duration LONG = Duration.ofSeconds(30);

    private TestIndexes() {}

    /** An empty index for each of these vaults, as after their unlock. */
    public static VaultIndexes of(VaultRef... vaults) {
        VaultIndexes indexes = new VaultIndexes();
        for (VaultRef vault : vaults) {
            indexes.opened(new VaultOpened(vault.id()));
        }
        return indexes;
    }

    /** A new document of a new upload, with only a name. */
    public static CatalogueEntry document(String name) {
        return document(new DocumentId(UUID.randomUUID()), 1, name, Optional.empty());
    }

    static CatalogueEntry document(
            DocumentId id, int version, String name, Optional<String> issuer) {
        return new CatalogueEntry(
                id,
                version,
                new UploadId(UUID.randomUUID()),
                1,
                Optional.empty(),
                Optional.of(1),
                Optional.of(1),
                name,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                issuer.map(text ->
                        new CatalogueEntry.Attribute<>(
                                Optional.of(text), ValueState.MACHINE, false)),
                List.of(),
                ReadingState.READ,
                Optional.empty(),
                Optional.empty(),
                Instant.EPOCH,
                Optional.empty(),
                Optional.empty(),
                ReviewState.NO_VALUES);
    }

    public static PageEntry page(CatalogueEntry document, int page, String text) {
        return new PageEntry(document.uploadId(), page, document.documentId(), 1, text);
    }

    /** How many entries this text finds, with the query of the product. */
    public static int count(VaultIndex index, String typed) {
        return index.search((searcher, analyzer) ->
                searcher.count(new SearchQueryBuilder(analyzer).build(typed)));
    }

    /** The index, each of its parts and each entry of its catalogue, without holding them. */
    public static List<WeakReference<Object>> weakly(VaultIndex index) {
        List<WeakReference<Object>> parts = new ArrayList<>();
        parts.add(new WeakReference<>(index));
        parts.addAll(weaklyInside(index));
        return parts;
    }

    static List<WeakReference<Object>> weaklyInside(VaultIndex index) {
        List<WeakReference<Object>> parts = new ArrayList<>();
        for (Object part : valuesOf(valueOf(index, "inside"))) {
            parts.add(new WeakReference<>(part));
            if (part instanceof LuceneIndex) {
                valuesOf(part).forEach(inner -> parts.add(new WeakReference<>(inner)));
            } else if (part instanceof Map<?, ?> catalogue) {
                catalogue.values().forEach(entry -> parts.add(new WeakReference<>(entry)));
            }
        }
        return parts;
    }

    /** True when Java itself finds no way to any of them any more. */
    public static boolean areGone(List<WeakReference<Object>> parts) {
        System.gc();
        return parts.stream().allMatch(part -> part.get() == null);
    }

    /** Asks again until it is so. */
    public static void until(BooleanSupplier done) {
        Instant end = Instant.now().plus(LONG);
        while (!done.getAsBoolean()) {
            if (Instant.now().isAfter(end)) {
                throw new IllegalStateException("it did not happen");
            }
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }

    private static Object valueOf(Object owner, String name) {
        try {
            Field field = owner.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(owner);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<Object> valuesOf(Object owner) {
        List<Object> values = new ArrayList<>();
        for (Field field : owner.getClass().getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers())) {
                values.add(valueOf(owner, field.getName()));
            }
        }
        return values;
    }
}
