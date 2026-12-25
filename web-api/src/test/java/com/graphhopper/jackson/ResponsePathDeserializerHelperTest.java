/*
 *  Licensed to GraphHopper GmbH under one or more contributor
 *  license agreements. See the NOTICE file distributed with this work for
 *  additional information regarding copyright ownership.
 *
 *  GraphHopper GmbH licenses this file to you under the Apache License,
 *  Version 2.0 (the "License"); you may not use this file except in
 *  compliance with the License. You may obtain a copy of the License at
 *
 *       http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */
package com.graphhopper.jackson;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.graphhopper.util.exceptions.PointDistanceExceededException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class ResponsePathDeserializerHelperTest {

    @Test
    public void readPointDistanceExceededException() {
        ObjectMapper objectMapper = Jackson.newObjectMapper();
        PointDistanceExceededException exception = new PointDistanceExceededException("Point 1 is too far from Point 0", Map.of("from", 0, "to", 1));

        List<Throwable> errors = ResponsePathDeserializerHelper.readErrors(objectMapper, objectMapper.valueToTree(new MultiException(exception)));

        assertEquals(1, errors.size());
        assertEquals(PointDistanceExceededException.class, errors.get(0).getClass());
        assertEquals("Point 1 is too far from Point 0", errors.get(0).getMessage());
        PointDistanceExceededException result = (PointDistanceExceededException) errors.get(0);
        assertEquals(0, result.getDetails().get("from"));
        assertEquals(1, result.getDetails().get("to"));
    }
}
