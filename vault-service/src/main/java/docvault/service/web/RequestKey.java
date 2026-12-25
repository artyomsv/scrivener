package docvault.service.web;

/**
 * What the service keeps of the header Idempotency-Key and of the request (docs/spec/02, section
 * 6.8).
 *
 * @param route for example "POST /api/uploads", never the real path
 */
@SuppressWarnings("ArrayRecordComponent") // Nobody compares these records, and nobody writes here.
public record RequestKey(byte[] keyHash, String route, byte[] bodyCheck) {}
