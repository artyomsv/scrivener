package docvault.service.deletion;

import docvault.service.deletion.LoginServer.Answer;
import io.vertx.core.json.DecodeException;
import io.vertx.core.json.JsonObject;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/** Takes a token of the client "docvault-accounts" (docs/spec/09, section 11.1). */
final class AccountsLogin {

    private static final String CLIENT = "docvault-accounts";

    private static final String FORM =
            "grant_type=client_credentials&client_id=" + CLIENT + "&client_secret=";

    private static final HexFormat HEX = HexFormat.of().withUpperCase();

    private static final Pattern TOKEN = Pattern.compile("[\\w.-]+");

    private static final int OKAY = 200;
    private static final int WRONG_FORM = 400;
    private static final int NO_LOGIN = 401;

    private final String realm;
    private final Supplier<byte[]> secret;
    private final LoginServer server;

    AccountsLogin(String realm, Supplier<byte[]> secret, LoginServer server) {
        this.realm = realm;
        this.secret = secret;
        this.server = server;
    }

    /**
     * The realm must know our secret. So another realm at this address cannot say "gone".
     *
     * @throws LoginDeletionException when there is no token
     */
    AccountsToken token() {
        byte[] own = secret.get();
        byte[] form = form(own);
        Arrays.fill(own, (byte) 0);
        HttpRequest request =
                HttpRequest.newBuilder(URI.create(realm + "/protocol/openid-connect/token"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(BodyPublishers.ofByteArray(form))
                        .build();
        Answer answer;
        try {
            answer = server.send(request);
        } finally {
            Arrays.fill(form, (byte) 0);
        }
        return switch (answer.status()) {
            case OKAY -> tokenIn(answer.body());
            case WRONG_FORM, NO_LOGIN ->
                    throw new LoginDeletionException(LoginDeletionFault.CLIENT_REFUSED);
            default -> throw new LoginDeletionException(LoginDeletionFault.of(answer.status()));
        };
    }

    /** Each letter of the secret as its number, so none of them has a meaning in the form. */
    static byte[] form(byte[] secret) {
        byte[] start = FORM.getBytes(StandardCharsets.US_ASCII);
        ByteBuffer form = ByteBuffer.allocate(start.length + 3 * secret.length).put(start);
        for (byte letter : secret) {
            form.put((byte) '%')
                    .put((byte) HEX.toHighHexDigit(letter))
                    .put((byte) HEX.toLowHexDigit(letter));
        }
        return form.array();
    }

    private static AccountsToken tokenIn(String body) {
        try {
            JsonObject answer = new JsonObject(body);
            if (answer.getValue("access_token") instanceof String token
                    && TOKEN.matcher(token).matches()) {
                Object scope = answer.getValue("scope");
                return new AccountsToken(token, scope instanceof String words ? words : "");
            }
        } catch (DecodeException _) {
            // The text of the exception can hold a part of the token.
        }
        throw new LoginDeletionException(LoginDeletionFault.OTHER);
    }
}
