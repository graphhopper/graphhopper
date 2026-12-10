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

package com.graphhopper.routing.ev;

import com.graphhopper.routing.util.EncodingManager;
import com.graphhopper.util.Helper;

import java.util.HashMap;
import java.util.Map;

/**
 * The access of a mode (car, bike, foot, ...) per direction: NO or the deciding OSM access value. Stored in the
 * xy_access encoded values, see ModeAccessParser.
 */
public enum VehicleAccess {
    NO, YES, DESIGNATED, DISMOUNT, USE_SIDEPATH, DESTINATION, CUSTOMERS, DELIVERY, PRIVATE, MILITARY, AGRICULTURAL, FORESTRY;

    private static final Map<String, VehicleAccess> MAP = new HashMap<>();

    static {
        for (VehicleAccess value : values()) MAP.put(value.toString(), value);
        MAP.put("official", DESIGNATED);
        MAP.put("permit", PRIVATE);
        MAP.put("service", PRIVATE);
    }

    public static String key(String name) {
        return EncodingManager.getKey(name, "access");
    }

    public static EnumEncodedValue<VehicleAccess> create(String name) {
        return new EnumEncodedValue<>(key(name), VehicleAccess.class, true);
    }

    @Override
    public String toString() {
        return Helper.toLowerCase(super.toString());
    }

    /**
     * @return the value for an allowed OSM access value, YES if empty or unknown (e.g. permissive)
     */
    public static VehicleAccess find(String name) {
        if (name == null) return YES;
        VehicleAccess value = MAP.get(name);
        return value != null ? value : MAP.getOrDefault(Helper.toLowerCase(name), YES);
    }
}
