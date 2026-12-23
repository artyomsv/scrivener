package docvault.spike;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Passes a body on to the store and back, in one thread and with one buffer. No locking, so a leak is readable. */
@Path("/api/uploads/{uploadId}/content")
public class ContentResource {
    private static final int BUFFER = 1 << 16;

    @PUT
    @Consumes(MediaType.APPLICATION_OCTET_STREAM)
    @Produces(MediaType.TEXT_PLAIN)
    public String put(@PathParam("uploadId") String uploadId, @HeaderParam("Content-Length") long length,
            InputStream body) throws IOException, NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        HttpURLConnection store = store(uploadId);
        store.setRequestMethod("PUT");
        store.setDoOutput(true);
        store.setFixedLengthStreamingMode(length);
        try (OutputStream out = store.getOutputStream()) {
            byte[] buffer = new byte[BUFFER];
            for (int read = body.read(buffer); read >= 0; read = body.read(buffer)) {
                digest.update(buffer, 0, read);
                out.write(buffer, 0, read);
            }
        }
        if (store.getResponseCode() != 204) {
            throw new IOException("the store answered " + store.getResponseCode());
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    @GET
    @Produces(MediaType.APPLICATION_OCTET_STREAM)
    public Response get(@PathParam("uploadId") String uploadId) throws IOException {
        HttpURLConnection store = store(uploadId);
        InputStream content = store.getInputStream();
        return Response.ok(content).header("Content-Length", store.getContentLengthLong()).build();
    }

    private static HttpURLConnection store(String uploadId) throws IOException {
        return (HttpURLConnection) URI.create("http://store:8080/" + uploadId).toURL().openConnection();
    }
}
