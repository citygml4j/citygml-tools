/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.upgrade;

import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.tools.logging.Logger;
import org.citygml4j.tools.util.FeatureHelper;
import org.xmlobjects.gml.model.base.AbstractProperty;

import java.util.EnumMap;
import java.util.Map;

public class SkippedGeometryTracker {
    private final Logger log = Logger.getInstance();
    private final Map<Reason, Integer> counter = new EnumMap<>(Reason.class);

    public enum Reason {
        LOD4("Skipped %d LoD4 geometry object(s). Use --use-lod4-as-lod3 to keep them as LoD3.",
                "Skipped LoD4 geometry"),
        LOD1_SURFACE("Skipped %d LoD1 surface geometry object(s). Use --map-lod1-surface to keep them.",
                "Skipped LoD1 surface geometry"),
        LOD0_ROOF_EDGE("Skipped %d LoD0 roof edge(s). Use --map-lod0-roof-edge to keep them.",
                "Skipped LoD0 roof edge"),
        UNSUPPORTED("Skipped %d geometry object(s) that are not supported by CityGML 3.0.",
                "Skipped unsupported geometry");

        private final String message;
        private final String detail;

        Reason(String message, String detail) {
            this.message = message;
            this.detail = detail;
        }
    }

    public void add(AbstractProperty<?> property, Reason reason) {
        counter.merge(reason, 1, Integer::sum);
        AbstractFeature feature = property.getParent(AbstractFeature.class);
        if (feature != null) {
            log.debug(reason.detail + " of " + FeatureHelper.getObjectSignature(feature) + ".");
        }
    }

    public int getCount(Reason reason) {
        return counter.getOrDefault(reason, 0);
    }

    public void report() {
        counter.forEach((reason, count) -> log.warn(reason.message.formatted(count)));
    }
}
