package docvault.service.pack;

import docvault.pack.api.DocumentTypeDef;
import docvault.pack.api.FieldDef;
import docvault.pack.api.Pack;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** The enabled packs (docs/spec/README, section 16). The rest of the core knows them only by ID. */
@Singleton
public class Packs {

    private final PacksConfig config;
    private final Supplier<? extends Iterable<Pack>> classPath;

    private List<Pack> enabled = List.of();
    private Map<String, DocumentTypeDef> documentTypes = Map.of();
    private Map<String, FieldDef> fields = Map.of();

    @Inject
    Packs(PacksConfig config) {
        this(config, () -> ServiceLoader.load(Pack.class));
    }

    Packs(PacksConfig config, Supplier<? extends Iterable<Pack>> classPath) {
        this.config = config;
        this.classPath = classPath;
    }

    /**
     * Start check 13: finds the packs and keeps the enabled ones. The answer is false when one is
     * missing or breaks a rule. The start checks call it once, before all other work.
     */
    public boolean open() {
        List<String> ids = config.enabled().orElse(List.of());
        try {
            List<Pack> found = new ArrayList<>();
            classPath.get().forEach(found::add);
            if (!PackRules.isChoiceValid(
                    ids, found.stream().map(pack -> pack.info().id()).toList())) {
                return false;
            }
            List<Pack> chosen =
                    found.stream().filter(pack -> ids.contains(pack.info().id())).toList();
            if (!chosen.stream().allMatch(PackRules::isPackValid)) {
                return false;
            }
            keep(chosen);
            return true;
        } catch (ServiceConfigurationError | RuntimeException e) {
            // A pack that cannot be loaded or asked is not valid.
            return false;
        }
    }

    private void keep(List<Pack> chosen) {
        enabled = chosen;
        documentTypes = byId(chosen, Pack::documentTypes, DocumentTypeDef::id);
        fields = byId(chosen, Pack::fields, FieldDef::id);
    }

    private static <T> Map<String, T> byId(
            List<Pack> packs, Function<Pack, List<T>> list, Function<T, String> id) {
        return packs.stream()
                .flatMap(pack -> list.apply(pack).stream())
                .collect(Collectors.toUnmodifiableMap(id, Function.identity()));
    }

    public List<Pack> all() {
        return enabled;
    }

    /** Empty for an ID that no enabled pack has, for example of a paper from an older version. */
    public Optional<Pack> pack(String id) {
        return enabled.stream().filter(pack -> pack.info().id().equals(id)).findFirst();
    }

    /** Empty as in {@link #pack}. */
    public Optional<DocumentTypeDef> documentType(String id) {
        return Optional.ofNullable(documentTypes.get(id));
    }

    /** Empty as in {@link #pack}. */
    public Optional<FieldDef> field(String id) {
        return Optional.ofNullable(fields.get(id));
    }
}
