/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.util;

import org.citygml4j.core.model.CityGMLVersion;
import org.citygml4j.core.model.common.GeometryInfo;
import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.core.model.deprecated.DeprecatedProperties;
import org.citygml4j.tools.logging.Logger;
import org.citygml4j.xml.writer.CityGMLOutputFactory;
import org.xmlobjects.gml.model.base.AbstractProperty;

import java.util.function.UnaryOperator;
import java.util.stream.Stream;

public class SkippedLod4Tracker {
    private final Logger log = Logger.getInstance();
    private final CityGMLOutputFactory out;
    private int counter;

    public SkippedLod4Tracker(CityGMLOutputFactory out) {
        this.out = out;
    }

    public void add(AbstractFeature feature) {
        if (out.getVersion() == CityGMLVersion.v3_0) {
            GeometryInfo geometryInfo = feature.getGeometryInfo(true);
            Stream.<AbstractProperty<?>>concat(
                            geometryInfo.getGeometries(4).stream(),
                            geometryInfo.getImplicitGeometries(4).stream())
                    .filter(property -> property.getParent() instanceof DeprecatedProperties)
                    .forEach(property -> {
                        counter++;
                        log.debug("Skipped LoD4 geometry of " +
                                FeatureHelper.getObjectSignature(property.getParent(AbstractFeature.class)) + ".");
                    });
        }
    }

    public void report() {
        report(UnaryOperator.identity());
    }

    public void report(UnaryOperator<String> formatter) {
        if (counter > 0) {
            log.warn(formatter.apply("Skipped " + counter + " LoD4 geometry object(s) because CityGML 3.0 does " +
                    "not support LoD4. Use the upgrade command with --use-lod4-as-lod3 to keep them as LoD3."));
        }
    }
}
