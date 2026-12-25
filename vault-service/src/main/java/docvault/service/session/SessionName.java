package docvault.service.session;

/**
 * What finds the session of one request.
 *
 * @param lookupId made from the session secret of the cookie
 * @param sid the login of the browser
 */
// holds content
@SuppressWarnings("ArrayRecordComponent") // Nobody compares these records, and nobody writes here.
public record SessionName(byte[] lookupId, String sid) {

    @Override
    public String toString() {
        return "SessionName[" + lookupId.length + "]";
    }
}
