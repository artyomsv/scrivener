package docvault.service.deletion;

import java.net.http.HttpRequest;

/** One question to Keycloak. */
@FunctionalInterface
interface LoginServer {

    // holds content
    /**
     * @param body can hold a token
     */
    record Answer(int status, String body) {

        @Override
        public String toString() {
            return "Answer[" + status + "]";
        }
    }

    /**
     * @throws LoginDeletionException when there is no answer
     */
    Answer send(HttpRequest request);
}
