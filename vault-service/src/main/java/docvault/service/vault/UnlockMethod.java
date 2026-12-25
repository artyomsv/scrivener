package docvault.service.vault;

/**
 * What the rules of a check need to know of an unlock method.
 *
 * @param listedForDeletion a restore of a backup brought a removed method back (docs/spec/01,
 *     section 6.2)
 */
record UnlockMethod(MethodId id, MethodKind kind, MethodState state, boolean listedForDeletion) {}
