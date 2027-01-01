package io.xh.hoist.json.serializer;

import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ser.std.StdSerializer;
import io.xh.hoist.json.JSONFormat;


public class JSONFormatSerializer extends StdSerializer<JSONFormat> {

    public JSONFormatSerializer() {
        this(null);
    }

    public JSONFormatSerializer(Class<JSONFormat> t) {
        super(t);
    }

    @Override
    public void serialize(JSONFormat value, JsonGenerator jgen, SerializationContext context) {
        jgen.writePOJO(value.formatForJSON());
    }
}

