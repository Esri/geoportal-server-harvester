/*
 * Copyright 2020 Esri, Inc.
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
package com.esri.geoportal.harvester.stac;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;
import static org.junit.Assert.*;

public class StacBrokerTest {
  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  public void normalizesPublishedDatetimeAndPreservesOtherFields() throws Exception {
    String raw = "{\"id\":\"item\",\"properties\":{\"datetime\":\"2020-12-20 06:21:25.756000+00:00\",\"other\":123},"
        + "\"bbox\":[1,2,3,4],\"extension\":{\"value\":\"unchanged\"}}";
    JsonNode actual = mapper.readTree(StacBroker.normalizeJsonDatetime(raw));
    JsonNode expected = mapper.readTree(raw);
    ((com.fasterxml.jackson.databind.node.ObjectNode) expected.get("properties"))
        .put("datetime", "2020-12-20T06:21:25.756000+00:00");
    assertEquals(expected, actual);
  }

  @Test
  public void handlesExtraQuotesAndPreservesUnchangedValues() throws Exception {
    String quoted = "{\"properties\":{\"datetime\":\"\\\"2020-12-20 06:21:25.756000+00:00\\\"\"}}";
    assertEquals("2020-12-20T06:21:25.756000+00:00",
        mapper.readTree(StacBroker.normalizeJsonDatetime(quoted)).path("properties").path("datetime").asText());
    for (String raw : new String[]{"{\"properties\":{\"datetime\":\"2020-12-20T06:21:25Z\"}}",
        "{\"properties\":{\"datetime\":null}}", "{\"properties\":{}}", "{}"}) {
      assertEquals(raw, StacBroker.normalizeJsonDatetime(raw));
    }
  }

  @Test
  public void normalizesDateLikePropertyValuesWithoutChangingOtherStrings() throws Exception {
    String raw = "{\"properties\":{"
        + "\"datetime\":\"2020-12-20 06:21:25Z\","
        + "\"dtr:start_datetime\":\"2020-12-20 06:21:25.756000+00:00\","
        + "\"dtr:end_datetime\":\"2020-12-21 08:30:45-05:00\","
        + "\"other_date\":\"2020-12-22 12:00:00\","
        + "\"valid\":\"2020-12-20T06:21:25Z\","
        + "\"description\":\"2020-12-20 extra information\","
        + "\"invalid\":\"2020-02-30 06:21:25Z\","
        + "\"number\":42,\"missing\":null,"
        + "\"nested\":{\"datetime\":\"2020-12-20 06:21:25Z\"}}}";
    JsonNode actual = mapper.readTree(StacBroker.normalizeJsonDatetime(raw));
    JsonNode expected = mapper.readTree(raw);
    com.fasterxml.jackson.databind.node.ObjectNode properties =
        (com.fasterxml.jackson.databind.node.ObjectNode) expected.get("properties");
    properties.put("datetime", "2020-12-20T06:21:25Z");
    properties.put("dtr:start_datetime", "2020-12-20T06:21:25.756000+00:00");
    properties.put("dtr:end_datetime", "2020-12-21T08:30:45-05:00");
    properties.put("other_date", "2020-12-22T12:00:00");
    assertEquals(expected, actual);
  }

  @Test(expected = JsonProcessingException.class)
  public void rejectsMalformedJson() throws Exception {
    StacBroker.normalizeJsonDatetime("{");
  }
}
