package docvault.service.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.net.ssl.SSLSession;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** What the attack on a route with the class SELF sees as a change, and what it does not. */
@Covers("NFR-14")
class OwnAnswersTest {

    private static final String CHANGES = "the answer for B changes after a request of A: ";

    /** As the server writes it when it deletes the cookie of the vault. */
    private static final String DELETED =
            "TEST-name=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:59 GMT; Path=/; Secure;"
                    + " HTTPOnly; SameSite=Strict";

    /** The server wrote the second answer a little later. */
    @ParameterizedTest
    @ValueSource(strings = {"00:00:59", "00:01:00", "00:01:59"})
    void aTimeInExpiresThatWentOnIsNoChange(String time) {
        String later = DELETED.replace("00:00:59", time);

        assertEquals(List.of(), problems(List.of(DELETED), List.of(later)));
    }

    /** Such a time does not come from the clock and Max-Age. The last one is no time at all. */
    @ParameterizedTest
    @ValueSource(strings = {"00:00:58", "00:02:00", "00:02:59", "99:99:99"})
    void anotherTimeInExpiresIsAChange(String time) {
        String other = DELETED.replace("00:00:59", time);

        assertEquals(
                List.of(CHANGES + "header set-cookie"), problems(List.of(DELETED), List.of(other)));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "TEST-other=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:59 GMT; Path=/; Secure;"
                        + " HTTPOnly; SameSite=Strict",
                "TEST-name=CANARY; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:59 GMT; Path=/;"
                        + " Secure; HTTPOnly; SameSite=Strict",
                "TEST-name=; Max-Age=9; Expires=Thu, 01 Jan 1970 00:00:59 GMT; Path=/; Secure;"
                        + " HTTPOnly; SameSite=Strict",
                "TEST-name=; Max-Age=0; Expires=CANARY; Path=/; Secure; HTTPOnly; SameSite=Strict",
                "TEST-name=; Max-Age=0; Path=/; Secure; HTTPOnly; SameSite=Strict",
                "TEST-name=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:59 GMT; Path=/api; Secure;"
                        + " HTTPOnly; SameSite=Strict",
                "TEST-name=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:59 GMT; Path=/; HTTPOnly;"
                        + " SameSite=Strict",
                "TEST-name=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:59 GMT; Path=/; Secure;"
                        + " SameSite=Strict",
                "TEST-name=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:59 GMT; Path=/; Secure;"
                        + " HTTPOnly; SameSite=Lax",
                "TEST-name=; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:59 GMT; Path=/; Secure;"
                        + " HTTPOnly"
            })
    void eachOtherPartOfACookieIsAChange(String changed) {
        assertEquals(
                List.of(CHANGES + "header set-cookie"),
                problems(List.of(DELETED), List.of(changed)));
    }

    @Test
    void aCookieOnlyAfterARequestOfAIsAChange() {
        List<String> found = List.of(CHANGES + "header set-cookie");

        assertEquals(found, problems(List.of(), List.of(DELETED)));
        assertEquals(found, problems(List.of(DELETED), List.of()));
        assertEquals(found, problems(List.of(DELETED), List.of(DELETED, "TEST-more=CANARY")));
    }

    /** A browser keeps the last one of two cookies with the same name. */
    @Test
    void eachOfTwoCookiesIsComparedInItsPlace() {
        List<String> found = List.of(CHANGES + "header set-cookie");
        List<String> two = List.of(DELETED, "TEST-name=1; Path=/");

        assertEquals(List.of(), problems(two, two));
        assertEquals(found, problems(two, List.of(DELETED, "TEST-name=CANARY; Path=/")));
        assertEquals(found, problems(two, two.reversed()));
    }

    /** The text of a parser would repeat a piece of the body. */
    @ParameterizedTest
    @ValueSource(strings = {"CANARY-body", "", "[\"CANARY\"]"})
    void aBodyThatIsNoJsonIsNamedWithoutItsText(String body) {
        HttpResponse<String> good = new Answer(200, Map.of(), "{\"id\":1}");
        HttpResponse<String> bad = new Answer(200, Map.of(), body);

        List<String> found = List.of("the body is no JSON");
        assertEquals(found, OwnAnswers.problems(Set.of("id"), good, bad));
        assertEquals(found, OwnAnswers.problems(Set.of("id"), bad, good));
    }

    /** Without Max-Age this time is the only end of the cookie, so nothing else would show it. */
    @Test
    void anExpiresWithoutMaxAgeIsCompared() {
        String first = "TEST-name=; Expires=Thu, 01 Jan 1970 00:00:59 GMT";
        String later = first.replace("00:00:59", "00:01:00");

        assertEquals(
                List.of(CHANGES + "header set-cookie"), problems(List.of(first), List.of(later)));
    }

    @Test
    void theTextNamesEachPartAndNoValue() {
        HttpResponse<String> first =
                new Answer(
                        200, Map.of(ResponseHeaders.REQUEST_ID, List.of("TEST-1")), "TEST-1 same");
        HttpResponse<String> good =
                new Answer(
                        200, Map.of(ResponseHeaders.REQUEST_ID, List.of("TEST-2")), "TEST-2 same");
        HttpResponse<String> bad =
                new Answer(409, Map.of("ETag", List.of("CANARY-tag")), "CANARY-body");

        assertEquals(List.of(), OwnAnswers.problems(Set.of(), first, good));
        assertEquals(
                List.of(CHANGES + "status, header etag, body"),
                OwnAnswers.problems(Set.of(), first, bad));
    }

    private static List<String> problems(List<String> first, List<String> second) {
        return OwnAnswers.problems(Set.of(), withCookies(first), withCookies(second));
    }

    private static HttpResponse<String> withCookies(List<String> cookies) {
        return new Answer(204, cookies.isEmpty() ? Map.of() : Map.of("set-cookie", cookies), "");
    }

    /** An answer without a server. */
    private static final class Answer implements HttpResponse<String> {

        private final int status;
        private final HttpHeaders headers;
        private final String body;

        Answer(int status, Map<String, List<String>> headers, String body) {
            this.status = status;
            this.headers = HttpHeaders.of(headers, (name, value) -> true);
            this.body = body;
        }

        @Override
        public int statusCode() {
            return status;
        }

        @Override
        public HttpHeaders headers() {
            return headers;
        }

        @Override
        public String body() {
            return body;
        }

        @Override
        public HttpRequest request() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<HttpResponse<String>> previousResponse() {
            return Optional.empty();
        }

        @Override
        public Optional<SSLSession> sslSession() {
            return Optional.empty();
        }

        @Override
        public URI uri() {
            throw new UnsupportedOperationException();
        }

        @Override
        public HttpClient.Version version() {
            return HttpClient.Version.HTTP_1_1;
        }
    }
}
