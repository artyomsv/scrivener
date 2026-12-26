package docvault.service.session;

/**
 * A session that its user ended in the list.
 *
 * @param isOfThisBrowser true when the browser that asked has the cookie of this session
 */
public record ChosenSession(EndedSession ended, boolean isOfThisBrowser) {}
