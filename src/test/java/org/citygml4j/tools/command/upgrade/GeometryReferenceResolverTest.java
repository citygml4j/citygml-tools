/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.upgrade;

import org.citygml4j.core.model.appearance.*;
import org.citygml4j.core.model.building.Building;
import org.citygml4j.core.model.core.AbstractAppearanceProperty;
import org.junit.jupiter.api.Test;
import org.xmlobjects.gml.model.geometry.aggregates.MultiSurface;
import org.xmlobjects.gml.model.geometry.aggregates.MultiSurfaceProperty;
import org.xmlobjects.gml.model.geometry.primitives.Polygon;
import org.xmlobjects.gml.model.geometry.primitives.SurfaceProperty;

import static org.junit.jupiter.api.Assertions.*;

public class GeometryReferenceResolverTest {

    @Test
    void sourceFeatureIsNotRetainedByCopiedAppearance() {
        Polygon polygon = new Polygon();
        polygon.setId("P");
        X3DMaterial material = new X3DMaterial();
        material.setDiffuseColor(new Color(1, 0, 0));
        material.getTargets().add(new GeometryReference("#P"));
        Appearance appearance = new Appearance();
        appearance.getSurfaceData().add(new AbstractSurfaceDataProperty(material));
        Building source = building(new SurfaceProperty(polygon));
        source.getAppearances().add(new AbstractAppearanceProperty(appearance));
        Building target = building(new SurfaceProperty("#P"));

        GeometryReferenceResolver resolver = GeometryReferenceResolver.newInstance();
        resolver.processGeometryReferences(target, 1);
        resolver.processReferencedGeometries(source);
        assertNull(appearance.getParent());
        assertFalse(material.isSetTargets());

        resolver.resolveGeometryReferences(target, 1);
        Appearance copy = (Appearance) target.getAppearances().get(0).getObject();
        X3DMaterial copiedMaterial = (X3DMaterial) copy.getSurfaceData().get(0).getObject();
        String polygonId = target.getLod2MultiSurface().getObject().getSurfaceMember().get(0).getObject().getId();
        assertEquals("#" + polygonId, copiedMaterial.getTargets().get(0).getHref());
    }

    private Building building(SurfaceProperty property) {
        MultiSurface multiSurface = new MultiSurface();
        multiSurface.getSurfaceMember().add(property);
        Building building = new Building();
        building.setLod2MultiSurface(new MultiSurfaceProperty(multiSurface));
        return building;
    }
}
