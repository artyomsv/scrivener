package docvault.service.ai;

import docvault.service.log.ProviderId;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.inject.ConfigProperty;

/**
 * The AI providers and prices of the configuration (docs/spec/06, section 3.4). The list can be
 * empty: then the app works without AI. No code chooses another provider than the one that was
 * asked for.
 */
@Singleton
public class AiProviders {

    private final Duration priceMaxAge;
    private final List<AiProvider> enabled;
    private final Optional<AiProvider> defaultProvider;
    private final List<ProviderNote> faults;

    @Inject
    AiProviders(
            Config config,
            @ConfigProperty(name = "docvault.ai.price-max-age", defaultValue = "90d")
                    Duration priceMaxAge) {
        this(new AiSettings(config), priceMaxAge, LocalDate.now(ZoneOffset.UTC));
    }

    AiProviders(AiSettings settings, Duration priceMaxAge, LocalDate today) {
        this.priceMaxAge = priceMaxAge;
        List<ProviderEntry> all = settings.providers();
        List<AiProvider> good = new ArrayList<>();
        List<ProviderNote> bad = new ArrayList<>();
        for (ProviderEntry entry : all) {
            if (entry.isSwitchedOff()) {
                continue;
            }
            List<ProviderFault> found = new ArrayList<>(ProviderRules.faultsOf(entry, today));
            if (ProviderRules.isTwice(entry, all)) {
                found.add(ProviderFault.ID_TWICE);
            }
            if (found.isEmpty()) {
                good.add(ProviderRules.read(entry));
            }
            Optional<ProviderId> id = ProviderId.of(entry.id());
            found.forEach(fault -> bad.add(new ProviderNote(id, fault)));
        }
        this.enabled = List.copyOf(good);
        String chosen = settings.defaultProvider();
        this.defaultProvider = find(good, chosen);
        if (!chosen.isEmpty() && defaultProvider.isEmpty()) {
            bad.add(new ProviderNote(ProviderId.of(chosen), ProviderFault.DEFAULT_NOT_USABLE));
        }
        this.faults = bad.stream().distinct().toList();
    }

    private static Optional<AiProvider> find(List<AiProvider> providers, String id) {
        return providers.stream().filter(provider -> provider.id().text().equals(id)).findFirst();
    }

    /** Those that are on and passed each check. */
    public List<AiProvider> enabled() {
        return enabled;
    }

    /** Empty when the configuration names none, or one that is off. */
    public Optional<AiProvider> defaultProvider() {
        return defaultProvider;
    }

    /** What the operator has to look at on this day. A price gets old while the service runs. */
    public List<ProviderNote> notes(LocalDate today) {
        List<ProviderNote> notes = new ArrayList<>(faults);
        for (AiProvider provider : enabled) {
            if (ProviderRules.isPriceOld(provider, priceMaxAge, today)) {
                notes.add(new ProviderNote(Optional.of(provider.id()), ProviderFault.PRICE_OLD));
            }
        }
        return List.copyOf(notes);
    }
}
