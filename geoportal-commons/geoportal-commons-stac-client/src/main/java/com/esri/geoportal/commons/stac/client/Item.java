/*
 * Copyright 2021 Esri, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.esri.geoportal.commons.stac.client;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import java.io.IOException;

/**
 * STAC item.
 */
public class Item {

    public String id;
    public String type;
    public JsonNode geometry;
    @JsonDeserialize(using = BboxDeserializer.class)
    public Double[] bbox;
    public Map<String, JsonNode> properties;
    public Map<String, JsonNode> assets;

    public static class BboxDeserializer extends JsonDeserializer<Double[]> {

        @Override
        public Double[] deserialize(JsonParser parser, DeserializationContext context)
                throws IOException {
            if (!parser.hasToken(JsonToken.VALUE_STRING)) {
                return context.readValue(parser, Double[].class);
            }

            try (JsonParser nested = parser.getCodec().getFactory().createParser(parser.getText())) {
                nested.setCodec(parser.getCodec());
                if (nested.nextToken() != JsonToken.START_ARRAY) {
                    return context.reportInputMismatch(Double[].class, "String bbox must contain a JSON array");
                }
                Double[] bbox = context.readValue(nested, Double[].class);
                if (nested.nextToken() != null) {
                    return context.reportInputMismatch(Double[].class, "String bbox must contain only a JSON array");
                }
                return bbox;
            }
        }
    }
}
