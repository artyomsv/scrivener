package docvault.service.web;

import docvault.service.account.Role;
import java.util.Optional;

/** The least state that a REST method needs (docs/spec/README.md, section 8). */
public enum State {
    /** Anonymous: everybody. */
    A,
    /** Logged in. */
    L,
    /** Logged in, and a vault exists. It may be locked. */
    S,
    /** The vault is open in this browser. */
    V,
    /** Logged in with the role of an editor of the corpus. */
    CE(Role.CORPUS_EDITOR),
    /** Logged in with the role of an operator. */
    OP(Role.OPERATOR);

    private final Role role;

    State() {
        this(null);
    }

    State(Role role) {
        this.role = role;
    }

    Optional<Role> role() {
        return Optional.ofNullable(role);
    }
}
