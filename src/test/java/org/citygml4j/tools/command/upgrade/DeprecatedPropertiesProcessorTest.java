/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.upgrade;

import org.citygml4j.core.model.building.Building;
import org.citygml4j.core.model.cityfurniture.CityFurniture;
import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.core.model.vegetation.PlantCover;
import org.junit.jupiter.api.Test;
import org.xmlobjects.gml.model.geometry.AbstractGeometry;
import org.xmlobjects.gml.model.geometry.GeometryProperty;
import org.xmlobjects.gml.model.geometry.aggregates.*;
import org.xmlobjects.gml.model.geometry.primitives.*;

import static org.junit.jupiter.api.Assertions.*;

public class DeprecatedPropertiesProcessorTest {
    private final DeprecatedPropertiesProcessor processor = DeprecatedPropertiesProcessor.newInstance()
            .mapLod0RoofEdge(true)
            .mapLod1MultiSurfaces(true);

    @Test
    void mappedBuildingPropertiesAreUnset() {
        Building building = new Building();
        building.getDeprecatedProperties().setLod0RoofEdge(new MultiSurfaceProperty(new MultiSurface()));
        building.getDeprecatedProperties().setLod1MultiSurface(new MultiSurfaceProperty(new MultiSurface()));

        processor.process(building);

        assertNull(building.getDeprecatedProperties().getLod0RoofEdge());
        assertNull(building.getDeprecatedProperties().getLod1MultiSurface());
        assertEquals(2, building.getBoundaries().size());
    }

    @Test
    void mappedLod1GeometryIsUnset() {
        CityFurniture cityFurniture = new CityFurniture();
        cityFurniture.getDeprecatedProperties().setLod1Geometry(new GeometryProperty<>(new Polygon()));

        processor.process(cityFurniture);

        assertNull(cityFurniture.getDeprecatedProperties().getLod1Geometry());
        assertEquals(1, cityFurniture.getBoundaries().size());
    }

    @Test
    void unsupportedLod1GeometryIsSkipped() {
        CityFurniture cityFurniture = new CityFurniture();
        cityFurniture.getDeprecatedProperties().setLod1Geometry(new GeometryProperty<>(new Solid()));

        processor.process(cityFurniture);

        assertNull(cityFurniture.getDeprecatedProperties().getLod1Geometry());
        assertEquals(1, processor.getSkippedGeometryTracker().getCount(SkippedGeometryTracker.Reason.UNSUPPORTED));
        assertFalse(cityFurniture.isSetBoundaries());
    }

    @Test
    void lod4CurveReplacesLod3() {
        LineString curve = new LineString();
        CityFurniture cityFurniture = cityFurniture(curve);

        processLod4AsLod3(cityFurniture);

        assertNull(cityFurniture.getLod3MultiSurface());
        assertSame(curve, cityFurniture.getLod3MultiCurve().getObject().getCurveMember().get(0).getObject());
        assertNull(cityFurniture.getDeprecatedProperties().getLod4Geometry());
    }

    @Test
    void lod4SurfaceReplacesLod3() {
        Polygon polygon = new Polygon();
        CityFurniture cityFurniture = cityFurniture(polygon);

        processLod4AsLod3(cityFurniture);

        assertSame(polygon, cityFurniture.getLod3MultiSurface().getObject().getSurfaceMember().get(0).getObject());
        assertNull(cityFurniture.getDeprecatedProperties().getLod4Geometry());
    }

    @Test
    void unsupportedLod4PointKeepsLod3() {
        CityFurniture cityFurniture = cityFurniture(new Point());
        MultiSurface lod3 = cityFurniture.getLod3MultiSurface().getObject();

        processLod4AsLod3(cityFurniture);

        assertNotNull(cityFurniture.getLod3MultiSurface());
        assertSame(lod3, cityFurniture.getLod3MultiSurface().getObject());
        assertNull(cityFurniture.getDeprecatedProperties().getLod4Geometry());
    }

    @Test
    void lod4TerrainIntersectionCurveKeepsLod3() {
        CityFurniture cityFurniture = new CityFurniture();
        cityFurniture.setLod3MultiSurface(new MultiSurfaceProperty(new MultiSurface()));
        cityFurniture.getDeprecatedProperties()
                .setLod4TerrainIntersectionCurve(new MultiCurveProperty(new MultiCurve()));

        processLod4AsLod3(cityFurniture);

        assertNotNull(cityFurniture.getLod3MultiSurface());
        assertNull(cityFurniture.getLod3TerrainIntersectionCurve());
        assertNull(cityFurniture.getDeprecatedProperties().getLod4TerrainIntersectionCurve());
    }

    @Test
    void lod4TerrainIntersectionCurveIsMappedWithoutLod3() {
        MultiCurveProperty curve = new MultiCurveProperty(new MultiCurve());
        CityFurniture cityFurniture = new CityFurniture();
        cityFurniture.getDeprecatedProperties().setLod4TerrainIntersectionCurve(curve);

        processLod4AsLod3(cityFurniture);

        assertSame(curve, cityFurniture.getLod3TerrainIntersectionCurve());
    }

    @Test
    void lod4MultiSolidDoesNotOverwriteMultiSurface() {
        PlantCover plantCover = new PlantCover();
        MultiSurface multiSurface = new MultiSurface();
        plantCover.getDeprecatedProperties().setLod4MultiSurface(new MultiSurfaceProperty(multiSurface));
        plantCover.getDeprecatedProperties().setLod4MultiSolid(new MultiSolidProperty(multiSolid()));

        processLod4AsLod3(plantCover);

        assertSame(multiSurface, plantCover.getLod3MultiSurface().getObject());
        assertNull(plantCover.getDeprecatedProperties().getLod4MultiSolid());
    }

    @Test
    void lod4MultiSolidIsMappedToMultiSurface() {
        PlantCover plantCover = new PlantCover();
        plantCover.getDeprecatedProperties().setLod4MultiSolid(new MultiSolidProperty(multiSolid()));

        processLod4AsLod3(plantCover);

        assertEquals(2, plantCover.getLod3MultiSurface().getObject().getSurfaceMember().size());
    }

    private void processLod4AsLod3(AbstractFeature feature) {
        assertTrue(DeprecatedPropertiesProcessor.newInstance().useLod4AsLod3(true).process(feature));
    }

    private CityFurniture cityFurniture(AbstractGeometry lod4Geometry) {
        CityFurniture cityFurniture = new CityFurniture();
        cityFurniture.setLod3MultiSurface(new MultiSurfaceProperty(new MultiSurface()));
        cityFurniture.getDeprecatedProperties().setLod4Geometry(new GeometryProperty<>(lod4Geometry));
        return cityFurniture;
    }

    private MultiSolid multiSolid() {
        MultiSolid multiSolid = new MultiSolid();
        for (int i = 0; i < 2; i++) {
            Shell shell = new Shell();
            shell.getSurfaceMembers().add(new SurfaceProperty(new Polygon()));
            multiSolid.getSolidMember().add(new SolidProperty(new Solid(new ShellProperty(shell))));
        }

        return multiSolid;
    }
}
