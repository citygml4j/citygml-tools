/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.cityjson;

import org.citygml4j.core.model.common.GeometryInfo;
import org.citygml4j.core.model.core.AbstractCityObject;
import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.core.model.core.AbstractSpace;
import org.citygml4j.core.model.core.AbstractSpaceBoundary;
import org.citygml4j.core.model.core.AbstractSpaceBoundaryProperty;
import org.citygml4j.core.model.core.ImplicitGeometry;
import org.citygml4j.core.visitor.ObjectWalker;
import org.citygml4j.tools.logging.Logger;
import org.citygml4j.tools.util.FeatureHelper;
import org.citygml4j.tools.util.GeometryReferenceCollector;
import org.citygml4j.tools.util.GlobalObjects;

import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiPredicate;

class DroppedGeometryTracker {
    private final Logger log = Logger.getInstance();
    private final Set<String> globalReferences;
    private final Set<String> droppedReferences = new TreeSet<>();
    private final Set<String> droppedLods = new TreeSet<>();
    private final Set<String> droppedLibraryObjects = new TreeSet<>();

    DroppedGeometryTracker(GlobalObjects globalObjects) {
        globalReferences = new HashSet<>(globalObjects.getGlobalGeometryReferences());
        globalReferences.removeAll(globalObjects.getTemplateGeometries().keySet());
    }

    void add(AbstractFeature feature) {
        if (!globalReferences.isEmpty()) {
            GeometryReferenceCollector.of(feature).getGeometryIds().stream()
                    .filter(globalReferences::contains)
                    .forEach(droppedReferences::add);
        }

        feature.accept(new ObjectWalker() {
            @Override
            public void visit(AbstractCityObject cityObject) {
                if (isLod4Skipped(cityObject, GeometryInfo::hasGeometries)
                        || isLod4Skipped(cityObject, GeometryInfo::hasImplicitGeometries)) {
                    droppedLods.add(FeatureHelper.getOrCreateId(cityObject));
                }

                super.visit(cityObject);
            }

            @Override
            public void visit(ImplicitGeometry implicitGeometry) {
                if (implicitGeometry.getLibraryObject() != null && implicitGeometry.getRelativeGeometry() == null) {
                    droppedLibraryObjects.add(implicitGeometry.getLibraryObject());
                }

                super.visit(implicitGeometry);
            }
        });
    }

    void report() {
        report(droppedLods, "Skipped the LoD4 geometries of %d city object(s) that also have LoD3 geometries.",
                "Skipped LoD4 geometries of city object");
        report(droppedReferences, "Skipped references to %d geometry object(s) of other top-level city objects.",
                "Skipped references to geometry");
        report(droppedLibraryObjects, "Skipped %d library object(s) because CityJSON does not support them.",
                "Skipped library object");
    }

    private void report(Set<String> objects, String message, String detail) {
        if (!objects.isEmpty()) {
            log.warn(message.formatted(objects.size()));
            objects.forEach(object -> log.debug(detail + ": '" + object + "'."));
        }
    }

    private boolean isLod4Skipped(AbstractCityObject cityObject, BiPredicate<GeometryInfo, Integer> predicate) {
        return hasLod(cityObject, 3, predicate) && hasLod(cityObject, 4, predicate);
    }

    private boolean hasLod(AbstractCityObject cityObject, int lod, BiPredicate<GeometryInfo, Integer> predicate) {
        if (cityObject instanceof AbstractSpaceBoundary
                && cityObject.getParent(AbstractFeature.class) instanceof AbstractCityObject) {
            return false;
        } else if (predicate.test(cityObject.getGeometryInfo(), lod)) {
            return true;
        } else if (cityObject instanceof AbstractSpace space && space.isSetBoundaries()) {
            return space.getBoundaries().stream()
                    .map(AbstractSpaceBoundaryProperty::getObject)
                    .anyMatch(boundary -> boundary != null && predicate.test(boundary.getGeometryInfo(true), lod));
        } else {
            return false;
        }
    }
}
