package docvault.service.vault.dao;

import java.util.Optional;

/**
 * What the vault row holds to test an opened vault key (docs/spec/01, section 6.2). Nothing in it
 * is open.
 *
 * @param methodListCheck empty until the first vault key exists
 * @param lockedContent empty only in the state SETUP
 */
public record VaultProof(Optional<byte[]> methodListCheck, Optional<byte[]> lockedContent) {}
