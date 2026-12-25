package docvault.service.job;

import docvault.service.web.Refusal;

/** Runs before each handler and before a byte of the body is read. */
@FunctionalInterface
interface CallerCheck {

    /**
     * Returns only when the caller of this route is known.
     *
     * @throws Refusal for everybody else
     */
    void check(InternalCall call);

    /** Nobody can prove who they are yet, so each call is refused. */
    static void refuseAll(InternalCall call) {
        throw new Refusal(call.route().caller().refusal());
    }
}
