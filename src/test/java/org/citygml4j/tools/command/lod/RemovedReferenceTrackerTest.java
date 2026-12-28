/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.lod;

import org.citygml4j.core.model.building.Building;
import org.junit.jupiter.api.Test;
import org.xmlobjects.gml.model.geometry.aggregates.MultiSurface;
import org.xmlobjects.gml.model.geometry.aggregates.MultiSurfaceProperty;
import org.xmlobjects.gml.model.geometry.primitives.Polygon;
import org.xmlobjects.gml.model.geometry.primitives.SurfaceProperty;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class RemovedReferenceTrackerTest {
    @Test
    void onlyReferencesToRemovedGeometriesAreReported() {
        Building owner = building(polygon("REMOVED"), polygon("KEPT"));
        Building referencing = building(new SurfaceProperty("#REMOVED"), new SurfaceProperty("#KEPT"),
                new SurfaceProperty("#UNKNOWN"));

        RemovedReferenceTracker tracker = new RemovedReferenceTracker(Set.of("REMOVED", "KEPT", "UNKNOWN"));
        tracker.addInput(referencing);
        tracker.addOutput(referencing);
        tracker.addInput(owner);
        owner.getLod2MultiSurface().getObject().getSurfaceMember().remove(0);
        tracker.addOutput(owner);

        assertEquals(Set.of("REMOVED"), tracker.getRemovedReferences());
    }

    private Building building(SurfaceProperty... members) {
        MultiSurface multiSurface = new MultiSurface();
        for (SurfaceProperty member : members) {
            multiSurface.getSurfaceMember().add(member);
        }

        Building building = new Building();
        building.setLod2MultiSurface(new MultiSurfaceProperty(multiSurface));
        return building;
    }

    private SurfaceProperty polygon(String id) {
        Polygon polygon = new Polygon();
        polygon.setId(id);
        return new SurfaceProperty(polygon);
    }
}
