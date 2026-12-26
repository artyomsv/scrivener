package docvault.service.web;

import com.fasterxml.jackson.core.JacksonException;
import com.fasterxml.jackson.databind.JsonMappingException.Reference;
import com.fasterxml.jackson.databind.exc.InvalidDefinitionException;
import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import com.fasterxml.jackson.databind.exc.ValueInstantiationException;
import jakarta.inject.Inject;
import jakarta.ws.rs.ext.Provider;
import jakarta.ws.rs.ext.ReaderInterceptor;
import jakarta.ws.rs.ext.ReaderInterceptorContext;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;

/**
 * Reads a JSON body up to L20 and turns each fault into our codes (docs/spec/03, section 1). The
 * messages of the JSON reader repeat names and values of the client, so they end here.
 */
@Provider
public class JsonBody implements ReaderInterceptor {

    /** A chain of causes can be a circle. */
    private static final int MOST_CAUSES = 20;

    private static final int PART = 8 * 1024;

    private final int limit;

    @Inject
    JsonBody(WebLimits limits) {
        this.limit = Math.toIntExact(limits.maxJson().asLongValue());
    }

    @Override
    public Object aroundReadFrom(ReaderInterceptorContext context) throws IOException {
        if (!"json".equalsIgnoreCase(context.getMediaType().getSubtype())) {
            return context.proceed();
        }
        context.setInputStream(new ByteArrayInputStream(read(context.getInputStream(), limit)));
        Object value;
        try {
            value = context.proceed();
        } catch (IOException | RuntimeException e) {
            throw refusalFor(e);
        }
        if (value == null) {
            // Nothing, or the word "null".
            throw new Refusal(ErrorCode.MALFORMED_REQUEST);
        }
        return value;
    }

    /** Stops with the first byte over the limit, and does not wait for the end of the body. */
    static byte[] read(InputStream body, int limit) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] part = new byte[PART];
        try {
            int count = body.read(part);
            while (count >= 0) {
                if (bytes.size() + count > limit) {
                    throw new Refusal(ErrorCode.FILE_TOO_LARGE);
                }
                bytes.write(part, 0, count);
                count = body.read(part);
            }
        } catch (IOException e) {
            throw new Refusal(ErrorCode.MALFORMED_REQUEST);
        }
        return bytes.toByteArray();
    }

    /** Throws the fault itself when our code is wrong and not the request. */
    private static Refusal refusalFor(Exception failure) throws IOException {
        JacksonException found = null;
        Throwable cause = failure;
        for (int depth = 0; cause != null && depth < MOST_CAUSES; depth++) {
            if (cause instanceof Refusal refusal) {
                return refusal;
            }
            if (found == null && cause instanceof JacksonException fault) {
                found = fault;
            }
            cause = cause.getCause();
        }
        if (found instanceof InvalidDefinitionException
                || found instanceof ValueInstantiationException) {
            throw found;
        }
        if (found instanceof InvalidFormatException fault && hasRightType(fault)) {
            return badValue(fault);
        }
        if (found == null && failure instanceof RuntimeException ownFault) {
            throw ownFault;
        }
        return new Refusal(ErrorCode.MALFORMED_REQUEST);
    }

    /** False for a text that stands in the place of a number or of true and false. */
    private static boolean hasRightType(InvalidFormatException fault) {
        Class<?> target = fault.getTargetType();
        return fault.getValue() instanceof String
                && target != null
                && !target.isPrimitive()
                && !Number.class.isAssignableFrom(target)
                && target != Boolean.class;
    }

    /** Names the innermost field, but never a key of a map, because the client chose it. */
    private static Refusal badValue(InvalidFormatException fault) {
        FieldCode code =
                fault.getTargetType().isEnum() ? FieldCode.NOT_ALLOWED : FieldCode.WRONG_FORMAT;
        for (Reference place : fault.getPath().reversed()) {
            if (isMap(place.getFrom())) {
                break;
            }
            if (place.getFieldName() != null) {
                return Refusal.ofField(place.getFieldName(), code);
            }
        }
        return new Refusal(ErrorCode.MALFORMED_REQUEST);
    }

    /** The reader names the map, or only its class while it is not complete. */
    private static boolean isMap(Object owner) {
        return owner instanceof Map
                || (owner instanceof Class<?> type && Map.class.isAssignableFrom(type));
    }
}
