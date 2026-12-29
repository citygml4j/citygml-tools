/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.util;

import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.core.visitor.ObjectWalker;
import org.xmlobjects.gml.model.feature.FeatureProperty;
import org.xmlobjects.gml.model.geometry.AbstractGeometry;
import org.xmlobjects.gml.model.geometry.GeometryProperty;

import java.util.HashSet;
import java.util.Set;

public class GeometryReferenceCollector extends ObjectWalker {
    private final Set<String> geometryIds = new HashSet<>();
    private final Set<String> references = new HashSet<>();

    private GeometryReferenceCollector() {
    }

    public static GeometryReferenceCollector of(AbstractFeature feature) {
        GeometryReferenceCollector collector = new GeometryReferenceCollector();
        feature.accept(collector);
        return collector;
    }

    public static GeometryReferenceCollector of(AbstractGeometry geometry) {
        GeometryReferenceCollector collector = new GeometryReferenceCollector();
        geometry.accept(collector);
        return collector;
    }

    public Set<String> getGeometryIds() {
        return geometryIds;
    }

    public Set<String> getReferences() {
        return references;
    }

    @Override
    public void visit(AbstractGeometry geometry) {
        if (geometry.getId() != null) {
            geometryIds.add(geometry.getId());
        }

        super.visit(geometry);
    }

    @Override
    public void visit(GeometryProperty<?> property) {
        if (property.isSetInlineObject()) {
            super.visit(property);
        } else if (property.getHref() != null) {
            references.add(FeatureHelper.getIdFromReference(property.getHref()));
        }
    }

    @Override
    public void visit(FeatureProperty<?> property) {
        if (property.isSetInlineObject()) {
            super.visit(property);
        }
    }
}
