package docvault.service.pack;

import docvault.pack.api.Pack;
import java.util.ServiceLoader;
import java.util.stream.Collectors;

/**
 * The packs of the product. They are on the class path only at run time, and no test of the core
 * may name one.
 */
public final class ProductPacks {

    private ProductPacks() {}

    /** The value for "docvault.packs.enabled": all packs but those of the test code. */
    public static String ids() {
        return ServiceLoader.load(Pack.class).stream()
                .map(pack -> pack.get().info().id())
                .filter(id -> !id.startsWith("TEST-"))
                .collect(Collectors.joining(","));
    }
}
