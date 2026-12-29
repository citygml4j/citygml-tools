/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.reproject;

import org.citygml4j.tools.logging.Logger;
import org.citygml4j.tools.util.FeatureHelper;
import org.xmlobjects.gml.model.base.AbstractGML;

import java.util.EnumMap;
import java.util.Map;

class UntransformedContent {
    private final Logger log = Logger.getInstance();
    private final Map<Type, Integer> counters = new EnumMap<>(Type.class);

    enum Type {
        IMPLICIT_GEOMETRY("the size and orientation of %d implicit geometries because of a geographic source CRS"),
        GEOREFERENCED_TEXTURE("the orientation or world file of %d georeferenced texture(s)"),
        TEXTURE_MATRIX("%d world-to-texture transformation(s)"),
        GRID("the offset vectors of %d raster grid(s)"),
        POINT_FILE("%d point cloud file(s) without a CRS"),
        ELEVATION("%d elevation value(s)");

        private final String description;

        Type(String description) {
            this.description = description;
        }
    }

    void add(Type type, AbstractGML object) {
        counters.merge(type, 1, Integer::sum);
        log.debug("Did not transform " + type.description.formatted(1) + ": " +
                FeatureHelper.getObjectSignature(object) + ".");
    }

    void report() {
        counters.forEach((type, count) -> log.warn("Did not transform " + type.description.formatted(count) + "."));
    }

    void clear() {
        counters.clear();
    }
}
