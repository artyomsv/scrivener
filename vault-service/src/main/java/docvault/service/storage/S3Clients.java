package docvault.service.storage;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.time.Duration;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.http.apache5.Apache5HttpClient;
import software.amazon.awssdk.http.apache5.ProxyConfiguration;
import software.amazon.awssdk.profiles.ProfileFile;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.retries.DefaultRetryStrategy;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;

// Copied from artyomsv/code-spire, commit 676e33affc514e5c303e7380003b6f3bcb5ab7af, and changed:
// spire-object-store/src/main/java/dev/codespire/objectstore/S3Clients.java, licence Apache-2.0.
/**
 * Makes the client library use only what it is given, and nothing of the machine: no key, profile,
 * region or proxy. A proxy would look up the name itself, past the {@link AddressGuard}.
 */
final class S3Clients {

    private static final Duration CONNECT_LIMIT = Duration.ofSeconds(5);
    private static final Duration ANSWER_LIMIT = Duration.ofSeconds(10);

    /** For one whole call without a body. */
    private static final Duration CALL_LIMIT = Duration.ofSeconds(15);

    /**
     * L83: so long the storage may take no part of a body. A break of the network of 25 s can still
     * end well, and the answer comes before "web" gives up after 60 s.
     */
    static final Duration WRITE_LIMIT = Duration.ofSeconds(30);

    private S3Clients() {}

    static S3Client client(StorageSettings settings, HostLookup lookup)
            throws IOException, GeneralSecurityException {
        return client(settings, lookup, WRITE_LIMIT);
    }

    /** With another L83, for a test. */
    static S3Client client(StorageSettings settings, HostLookup lookup, Duration writeLimit)
            throws IOException, GeneralSecurityException {
        Apache5HttpClient.Builder http = http(settings, lookup);
        AwsBasicCredentials key =
                AwsBasicCredentials.create(settings.key().name(), settings.key().secret());
        return S3Client.builder()
                .region(Region.of(settings.region()))
                .endpointOverride(URI.create(settings.address()))
                // The bucket is in the path. So the certificate needs only one name.
                .forcePathStyle(true)
                .dualstackEnabled(false)
                .fipsEnabled(false)
                .disableS3ExpressSessionAuth(true)
                .credentialsProvider(StaticCredentialsProvider.create(key))
                // By default the library adds an own checksum, which some servers refuse.
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
                .serviceConfiguration(
                        S3Configuration.builder().chunkedEncodingEnabled(false).build())
                .overrideConfiguration(limits())
                .httpClientBuilder(defaults ->
                        new WatchedHttpClient(http.buildWithDefaults(defaults), writeLimit))
                .build();
    }

    /** One attempt. A stream cannot be read twice, and the caller decides about a new try. */
    private static ClientOverrideConfiguration limits() {
        return ClientOverrideConfiguration.builder()
                .retryStrategy(DefaultRetryStrategy.doNotRetry())
                .apiCallTimeout(CALL_LIMIT)
                .defaultProfileFile(ProfileFile.aggregator().build())
                .build();
    }

    /** This HTTP client follows no redirect and repeats nothing. It has no switch for it. */
    private static Apache5HttpClient.Builder http(StorageSettings settings, HostLookup lookup)
            throws IOException, GeneralSecurityException {
        Apache5HttpClient.Builder http =
                Apache5HttpClient.builder()
                        .connectionTimeout(CONNECT_LIMIT)
                        .socketTimeout(ANSWER_LIMIT)
                        .dnsResolver(new AddressGuard(lookup))
                        .proxyConfiguration(
                                ProxyConfiguration.builder()
                                        .useSystemPropertyValues(false)
                                        .useEnvironmentVariableValues(false)
                                        .build());
        if (settings.ca().isPresent()) {
            TrustManager[] trust = trustOnly(settings.ca().get());
            http.tlsTrustManagersProvider(() -> trust);
        }
        return http;
    }

    private static TrustManager[] trustOnly(Path ca) throws IOException, GeneralSecurityException {
        KeyStore store = KeyStore.getInstance("PKCS12");
        store.load(null, null);
        try (InputStream file = Files.newInputStream(ca)) {
            int number = 0;
            for (Certificate certificate :
                    CertificateFactory.getInstance("X.509").generateCertificates(file)) {
                store.setCertificateEntry("ca-" + number, certificate);
                number++;
            }
            if (number == 0) {
                throw new CertificateException("the file of the CA holds no certificate");
            }
        }
        TrustManagerFactory factory =
                TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init(store);
        return factory.getTrustManagers();
    }
}
