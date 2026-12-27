package docvault.service.account.dao;

import docvault.service.account.UserState;
import java.util.Optional;

/**
 * The settings and the state of one user.
 *
 * @param monthLimitMicros empty for the default, which is the maximum of the operator
 */
public record UserRow(String language, Optional<Long> monthLimitMicros, UserState state) {}
