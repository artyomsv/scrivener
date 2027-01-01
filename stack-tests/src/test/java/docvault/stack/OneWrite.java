package docvault.stack;

import static java.nio.charset.StandardCharsets.US_ASCII;

import java.io.IOException;
import java.net.URI;
import java.security.GeneralSecurityException;
import javax.net.ssl.SSLSocket;

/**
 * An upload without a length whose head and body go out in one write. So web has the whole body
 * before it sends a byte on. The client of Java sends the head alone, and then web can be faster.
 */
final class OneWrite {

    private OneWrite() {}

    /** Gives the head of the answer in small letters. */
    static String put(String address, String path, String cookies, byte[] content)
            throws IOException, GeneralSecurityException {
        String head =
                String.join(
                        "\r\n",
                        "PUT " + path + " HTTP/1.1",
                        "Host: " + URI.create(Stack.APP).getAuthority(),
                        "Cookie: " + cookies,
                        "Origin: " + Stack.APP,
                        "X-Docvault-Request: 1",
                        "Content-Type: application/octet-stream",
                        "Transfer-Encoding: chunked",
                        "Connection: close",
                        "",
                        Integer.toHexString(content.length),
                        "");
        String end = "\r\n0\r\n\r\n";
        try (SSLSocket socket = OpenDownload.connect(address)) {
            socket.getOutputStream()
                    .write(Packed.join(head.getBytes(US_ASCII), content, end.getBytes(US_ASCII)));
            return OpenDownload.head(socket.getInputStream());
        }
    }
}
