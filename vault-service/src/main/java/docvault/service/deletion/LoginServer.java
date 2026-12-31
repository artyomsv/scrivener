package docvault.service.deletion;

import java.net.http.HttpRequest;

/** One question to Keycloak. */
@FunctionalInterface
interface LoginServer {

    /**
     * What Keycloak said.
     *
     * @param body can hold a token
     */
    // holds content
    record Answer(int status, String body) {

        @Override
        public String toString() {
            return "Answer[" + body.length() + "]";
        }
    }

    /**
     * Asks once and waits for the answer.
     *
     * @throws LoginDeletionException when there is no answer
     */
    Answer send(HttpRequest request);
}
