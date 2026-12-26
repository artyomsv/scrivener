package docvault.service.session;

import docvault.crypto.KeyBytes;
import docvault.crypto.MethodList;
import docvault.crypto.SealContext;
import docvault.crypto.Suite1;
import docvault.service.vault.MethodId;
import docvault.service.vault.VaultId;
import java.util.Arrays;

/** Works with a key of the caller, who also closes it. */
public final class VaultKeySealer implements MethodSealer {

    private static final Suite1 SUITE = new Suite1();

    private final VaultId vault;
    private final int epoch;
    private final KeyBytes vaultKey;

    public VaultKeySealer(VaultId vault, int epoch, KeyBytes vaultKey) {
        this.vault = vault;
        this.epoch = epoch;
        this.vaultKey = vaultKey;
    }

    @Override
    public byte[] sealTo(byte[] publicKey, MethodId method) {
        byte[] copy = vaultKey.copy();
        try {
            return SUITE.seal(
                    publicKey, copy, new SealContext.Method(vault.value(), method.value(), epoch));
        } finally {
            Arrays.fill(copy, (byte) 0);
        }
    }

    @Override
    public byte[] methodListCheck(MethodList list) {
        return SUITE.methodListCheck(vaultKey, list);
    }

    @Override
    public boolean isMethodListCheck(MethodList list, byte[] check) {
        return SUITE.isMethodListCheck(vaultKey, list, check);
    }
}
