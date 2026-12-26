package docvault.service.web;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.BeanProperty;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.deser.ContextualDeserializer;
import java.io.IOException;

/** Tells a field with null from a field that is not there. The value has its usual reader. */
final class SentReader extends JsonDeserializer<Sent<?>> implements ContextualDeserializer {

    private final JsonDeserializer<?> ofValue;

    /** For the library. It asks {@link #createContextual} before the first use. */
    SentReader() {
        this(null);
    }

    private SentReader(JsonDeserializer<?> ofValue) {
        this.ofValue = ofValue;
    }

    @Override
    public JsonDeserializer<?> createContextual(DeserializationContext context, BeanProperty field)
            throws JsonMappingException {
        JavaType value = context.getContextualType().containedType(0);
        return new SentReader(context.findContextualValueDeserializer(value, field));
    }

    @Override
    public Sent<?> deserialize(JsonParser json, DeserializationContext context) throws IOException {
        return Sent.of(ofValue.deserialize(json, context));
    }

    @Override
    public Sent<?> getNullValue(DeserializationContext context) {
        return Sent.nothing();
    }

    @Override
    public Object getAbsentValue(DeserializationContext context) {
        return null;
    }
}
