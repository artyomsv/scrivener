package docvault.service.account.dao;

import docvault.service.account.UserState;

/** The settings and the state of one user. */
public record UserRow(String language, UserState state) {}
