package docvault.service.export;

import docvault.service.account.TestBrowser;
import docvault.service.log.LogLines;
import docvault.service.ops.TestCertificate;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import org.eclipse.microprofile.config.ConfigProvider;

/** A part on its way. The client takes the next bytes only when the test reads them. */
final class PartDownload implements AutoCloseable {

    private final HttpClient client;
    private final HttpResponse<InputStream> answer;

    PartDownload(TestBrowser browser, String path) throws IOException, InterruptedException {
        String certificate =
                ConfigProvider.getConfig().getValue("docvault.tls.certificate", String.class);
        client = TestCertificate.clientFor(Path.of(certificate));
        HttpRequest request =
                HttpRequest.newBuilder(URI.create("https://localhost:8443" + path))
                        .version(HttpClient.Version.HTTP_1_1)
                        .header("Cookie", browser.cookies())
                        .build();
        answer = LogLines.answered(client.send(request, HttpResponse.BodyHandlers.ofInputStream()));
    }

    HttpResponse<InputStream> answer() {
        return answer;
    }

    /** All of it. A connection that is cut is an IOException. */
    byte[] rest() throws IOException {
        return answer.body().readAllBytes();
    }

    /** The browser goes away when the part has not ended. */
    @Override
    public void close() {
        client.shutdownNow();
    }
}
