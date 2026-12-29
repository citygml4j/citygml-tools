/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.height;

import org.citygml4j.tools.logging.Logger;

import java.util.EnumMap;
import java.util.Map;

class UnchangedContent {
    private final Logger log = Logger.getInstance();
    private final Map<Type, Integer> counters = new EnumMap<>(Type.class);

    enum Type {
        FEATURE("Did not change %d city object(s) without own 3D geometries"),
        RASTER("Did not change the height values of %d raster relief(s)"),
        POINT_FILE("Did not change the height values of %d point cloud file(s)"),
        TEXTURE_MATRIX("Did not adapt %d world-to-texture transformation(s) of global appearances"),
        SHARED_GEOMETRY("Changed %d geometry object(s) referenced from other top-level city objects only based on " +
                "the city object containing them");

        private final String description;

        Type(String description) {
            this.description = description;
        }
    }

    void add(Type type, String object) {
        counters.merge(type, 1, Integer::sum);
        log.debug(type.description.formatted(1) + ": " + object + ".");
    }

    void report() {
        counters.forEach((type, count) -> log.warn(type.description.formatted(count) + "."));
    }
}
