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
package com.graphhopper.gtfs;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class GtfsHelperTest {

    @Test
    public void localDateTimeFromDateAroundNewYear() {
        LocalDateTime expected = LocalDateTime.of(2024, 12, 28, 23, 50);
        for (int i = 0; i < 10; i++) {
            Date date = Date.from(expected.atZone(ZoneId.systemDefault()).toInstant());
            assertEquals(expected, GtfsHelper.localDateTimeFromDate(date));
            expected = expected.plusDays(1);
        }
    }

    @Test
    public void localDateTimeFromDateDropsSeconds() {
        LocalDateTime time = LocalDateTime.of(2024, 12, 31, 23, 59, 30, 500_000_000);
        Date date = Date.from(time.atZone(ZoneId.systemDefault()).toInstant());
        assertEquals(LocalDateTime.of(2024, 12, 31, 23, 59), GtfsHelper.localDateTimeFromDate(date));
    }
}
