/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.upgrade;

import org.citygml4j.core.model.appearance.Appearance;
import org.citygml4j.core.model.bridge.*;
import org.citygml4j.core.model.building.AbstractBuilding;
import org.citygml4j.core.model.building.BuildingFurniture;
import org.citygml4j.core.model.building.BuildingInstallation;
import org.citygml4j.core.model.building.BuildingRoom;
import org.citygml4j.core.model.cityfurniture.CityFurniture;
import org.citygml4j.core.model.cityobjectgroup.CityObjectGroup;
import org.citygml4j.core.model.common.GeometryInfo;
import org.citygml4j.core.model.construction.AbstractFillingSurface;
import org.citygml4j.core.model.construction.RoofSurface;
import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.core.model.core.AbstractSpace;
import org.citygml4j.core.model.core.AbstractSpaceBoundaryProperty;
import org.citygml4j.core.model.core.AbstractThematicSurface;
import org.citygml4j.core.model.core.ImplicitGeometry;
import org.citygml4j.core.model.deprecated.DeprecatedProperties;
import org.citygml4j.core.model.deprecated.bridge.*;
import org.citygml4j.core.model.deprecated.building.DeprecatedPropertiesOfAbstractBuilding;
import org.citygml4j.core.model.deprecated.building.DeprecatedPropertiesOfBuildingFurniture;
import org.citygml4j.core.model.deprecated.building.DeprecatedPropertiesOfBuildingInstallation;
import org.citygml4j.core.model.deprecated.building.DeprecatedPropertiesOfBuildingRoom;
import org.citygml4j.core.model.deprecated.cityfurniture.DeprecatedPropertiesOfCityFurniture;
import org.citygml4j.core.model.deprecated.construction.DeprecatedPropertiesOfAbstractFillingSurface;
import org.citygml4j.core.model.deprecated.core.DeprecatedPropertiesOfAbstractThematicSurface;
import org.citygml4j.core.model.deprecated.generics.DeprecatedPropertiesOfGenericOccupiedSpace;
import org.citygml4j.core.model.deprecated.transportation.DeprecatedPropertiesOfAbstractTransportationSpace;
import org.citygml4j.core.model.deprecated.tunnel.DeprecatedPropertiesOfAbstractTunnel;
import org.citygml4j.core.model.deprecated.tunnel.DeprecatedPropertiesOfHollowSpace;
import org.citygml4j.core.model.deprecated.tunnel.DeprecatedPropertiesOfTunnelFurniture;
import org.citygml4j.core.model.deprecated.tunnel.DeprecatedPropertiesOfTunnelInstallation;
import org.citygml4j.core.model.deprecated.vegetation.DeprecatedPropertiesOfPlantCover;
import org.citygml4j.core.model.deprecated.vegetation.DeprecatedPropertiesOfSolitaryVegetationObject;
import org.citygml4j.core.model.deprecated.waterbody.DeprecatedPropertiesOfWaterBody;
import org.citygml4j.core.model.generics.GenericOccupiedSpace;
import org.citygml4j.core.model.generics.GenericThematicSurface;
import org.citygml4j.core.model.relief.AbstractReliefComponent;
import org.citygml4j.core.model.relief.AbstractReliefComponentProperty;
import org.citygml4j.core.model.relief.ReliefFeature;
import org.citygml4j.core.model.transportation.AbstractTransportationSpace;
import org.citygml4j.core.model.tunnel.AbstractTunnel;
import org.citygml4j.core.model.tunnel.HollowSpace;
import org.citygml4j.core.model.tunnel.TunnelFurniture;
import org.citygml4j.core.model.tunnel.TunnelInstallation;
import org.citygml4j.core.model.vegetation.PlantCover;
import org.citygml4j.core.model.vegetation.SolitaryVegetationObject;
import org.citygml4j.core.model.waterbody.WaterBody;
import org.citygml4j.core.visitor.ObjectWalker;
import org.citygml4j.tools.util.AppearanceHelper;
import org.citygml4j.tools.util.LodFilter;
import org.citygml4j.tools.util.TemplateAssigner;
import org.xmlobjects.copy.Copier;
import org.xmlobjects.copy.CopierBuilder;
import org.xmlobjects.gml.model.base.AbstractProperty;
import org.xmlobjects.gml.model.geometry.AbstractGeometry;
import org.xmlobjects.gml.model.geometry.GeometryProperty;
import org.xmlobjects.gml.model.geometry.aggregates.*;
import org.xmlobjects.gml.model.geometry.complexes.CompositeSurface;
import org.xmlobjects.gml.model.geometry.primitives.*;

import java.util.ArrayList;
import java.util.List;

public class DeprecatedPropertiesProcessor {
    private final LodFilter lodFilter;
    private final DeprecatedPropertiesWalker deprecatedPropertiesWalker = new DeprecatedPropertiesWalker();
    private final SkippedGeometryTracker skippedGeometryTracker = new SkippedGeometryTracker();

    private TemplateAssigner templateAssigner;
    private boolean useLod4AsLod3;
    private boolean mapLod0RoofEdge;
    private boolean mapLod1MultiSurfaces;

    private DeprecatedPropertiesProcessor(LodFilter lodFilter) {
        this.lodFilter = lodFilter;
    }

    public static DeprecatedPropertiesProcessor newInstance() {
        return new DeprecatedPropertiesProcessor(LodFilter.newInstance()
                .withMode(LodFilter.Mode.REMOVE)
                .withFeatureMode(LodFilter.FeatureMode.KEEP_TOP_LEVEL_FEATURE)
                .updateExtents(false)
                .assignTemplates(false));
    }

    public boolean isUseLod4AsLod3() {
        return useLod4AsLod3;
    }

    public DeprecatedPropertiesProcessor useLod4AsLod3(boolean useLod4AsLod3) {
        this.useLod4AsLod3 = useLod4AsLod3;
        return this;
    }

    public boolean isMapLod0RoofEdge() {
        return mapLod0RoofEdge;
    }

    public DeprecatedPropertiesProcessor mapLod0RoofEdge(boolean mapLod0RoofEdge) {
        this.mapLod0RoofEdge = mapLod0RoofEdge;
        return this;
    }

    public boolean isMapLod1MultiSurfaces() {
        return mapLod1MultiSurfaces;
    }

    public DeprecatedPropertiesProcessor mapLod1MultiSurfaces(boolean mapLod1MultiSurfaces) {
        this.mapLod1MultiSurfaces = mapLod1MultiSurfaces;
        return this;
    }

    public List<Appearance> getGlobalAppearances() {
        return lodFilter.getGlobalAppearances();
    }

    public DeprecatedPropertiesProcessor withGlobalAppearances(List<Appearance> globalAppearances) {
        if (globalAppearances != null && !globalAppearances.isEmpty()) {
            lodFilter.withGlobalAppearances(globalAppearances);
        }

        return this;
    }

    public DeprecatedPropertiesProcessor withGlobalAppearanceHelper(AppearanceHelper globalAppearanceHelper) {
        if (globalAppearanceHelper.hasAppearances()) {
            lodFilter.withGlobalAppearanceHelper(globalAppearanceHelper);
        }

        return this;
    }

    public List<CityObjectGroup> getCityObjectGroups() {
        return lodFilter.getCityObjectGroups();
    }

    public DeprecatedPropertiesProcessor withCityObjectGroups(List<CityObjectGroup> cityObjectGroups) {
        lodFilter.withCityObjectGroups(cityObjectGroups);
        return this;
    }

    public DeprecatedPropertiesProcessor withTemplateAssigner(TemplateAssigner templateAssigner) {
        this.templateAssigner = templateAssigner;
        lodFilter.withTemplateAssigner(templateAssigner);
        return this;
    }

    public SkippedGeometryTracker getSkippedGeometryTracker() {
        return skippedGeometryTracker;
    }

    public boolean process(AbstractFeature feature) {
        if (useLod4AsLod3) {
            GeometryInfo geometryInfo = feature.getGeometryInfo(true);
            if ((geometryInfo.hasGeometries(3) || geometryInfo.hasImplicitGeometries(3))
                    && hasSupportedLod4Geometries(geometryInfo)) {
                lodFilter.withLods(3).filter(feature);
            }
        }

        feature.accept(deprecatedPropertiesWalker);
        List<AbstractProperty<?>> unsupportedGeometries = collectUnsupportedGeometries(feature);
        boolean keep = lodFilter.withLods(4).filter(feature);
        lodFilter.removeGeometries(feature, unsupportedGeometries);
        if (keep && templateAssigner != null) {
            templateAssigner.assign(feature);
        }

        return keep;
    }

    private List<AbstractProperty<?>> collectUnsupportedGeometries(AbstractFeature feature) {
        GeometryInfo geometryInfo = feature.getGeometryInfo(true);
        List<AbstractProperty<?>> geometries = new ArrayList<>();
        for (int lod : geometryInfo.getLods()) {
            collectUnsupportedGeometries(geometryInfo.getGeometries(lod), lod, geometries);
            collectUnsupportedGeometries(geometryInfo.getImplicitGeometries(lod), lod, geometries);
        }

        collectUnsupportedGeometries(geometryInfo.getNonLodGeometries(), -1, geometries);
        return geometries;
    }

    private void collectUnsupportedGeometries(List<? extends AbstractProperty<?>> properties, int lod, List<AbstractProperty<?>> geometries) {
        for (AbstractProperty<?> property : properties) {
            if (lod == 4) {
                skippedGeometryTracker.add(property, getSkipReason(property, lod));
            } else if (property.getParent() instanceof DeprecatedProperties) {
                skippedGeometryTracker.add(property, getSkipReason(property, lod));
                geometries.add(property);
            }
        }
    }

    private SkippedGeometryTracker.Reason getSkipReason(AbstractProperty<?> property, int lod) {
        if (lod == 4 && !useLod4AsLod3) {
            return SkippedGeometryTracker.Reason.LOD4;
        } else if (lod == 1
                && !mapLod1MultiSurfaces
                && (property instanceof MultiSurfaceProperty
                || property.getObject() instanceof MultiSurface
                || property.getObject() instanceof AbstractSurface)) {
            return SkippedGeometryTracker.Reason.LOD1_SURFACE;
        } else if (lod == 0 && property.getParent() instanceof DeprecatedPropertiesOfAbstractBuilding) {
            return SkippedGeometryTracker.Reason.LOD0_ROOF_EDGE;
        } else {
            return SkippedGeometryTracker.Reason.UNSUPPORTED;
        }
    }

    public void postprocess() {
        for (CityObjectGroup group : getCityObjectGroups()) {
            lodFilter.removeGeometries(group, collectUnsupportedGeometries(group));
        }

        lodFilter.postprocess();
    }

    private boolean hasSupportedLod4Geometries(GeometryInfo geometryInfo) {
        return geometryInfo.getGeometries(4).stream()
                .anyMatch(property -> !isTerrainIntersectionCurve(property) && isSupportedLod4Geometry(property))
                || geometryInfo.getImplicitGeometries(4).stream()
                .anyMatch(property -> !(property.getParent(AbstractFeature.class) instanceof AbstractFillingSurface));
    }

    private boolean isTerrainIntersectionCurve(GeometryProperty<?> property) {
        return property == switch (property.getParent()) {
            case DeprecatedPropertiesOfAbstractBridge properties -> properties.getLod4TerrainIntersectionCurve();
            case DeprecatedPropertiesOfAbstractBuilding properties -> properties.getLod4TerrainIntersectionCurve();
            case DeprecatedPropertiesOfAbstractTunnel properties -> properties.getLod4TerrainIntersectionCurve();
            case DeprecatedPropertiesOfBridgeConstructiveElement properties -> properties.getLod4TerrainIntersectionCurve();
            case DeprecatedPropertiesOfCityFurniture properties -> properties.getLod4TerrainIntersectionCurve();
            case DeprecatedPropertiesOfGenericOccupiedSpace properties -> properties.getLod4TerrainIntersectionCurve();
            case null, default -> null;
        };
    }

    private boolean isSupportedLod4Geometry(GeometryProperty<?> property) {
        if (property.getClass() != GeometryProperty.class && !(property instanceof MultiSolidProperty)) {
            return true;
        }

        AbstractGeometry geometry = property.getObject();
        return geometry instanceof AbstractSolid
                || geometry instanceof MultiSurface
                || geometry instanceof MultiCurve
                || geometry instanceof AbstractCurve
                || (geometry != null && !getSurfaces(geometry).isEmpty());
    }

    private static List<AbstractSurface> getSurfaces(AbstractGeometry geometry) {
        if (geometry instanceof AbstractSurface surface) {
            return List.of(surface);
        }

        List<AbstractSurface> surfaces = new ArrayList<>();
        geometry.accept(new ObjectWalker() {
            @Override
            public void visit(AbstractSurface surface) {
                surfaces.add(surface);
            }

            @Override
            public void visit(OrientableSurface orientableSurface) {
                visit((AbstractSurface) orientableSurface);
            }

            @Override
            public void visit(CompositeSurface compositeSurface) {
                visit((AbstractSurface) compositeSurface);
            }

            @Override
            public void visit(Shell shell) {
                visit((AbstractSurface) shell);
            }

            @Override
            public void visit(Surface surface) {
                visit((AbstractSurface) surface);
            }
        });

        return surfaces;
    }

    private class DeprecatedPropertiesWalker extends ObjectWalker {
        private final Copier copier = CopierBuilder.newCopier();

        @Override
        public void visit(AbstractBridge bridge) {
            if (bridge.hasDeprecatedProperties()) {
                DeprecatedPropertiesOfAbstractBridge properties = bridge.getDeprecatedProperties();

                if (mapLod1MultiSurfaces && properties.getLod1MultiSurface() != null) {
                    processLod1MultiSurface(properties.getLod1MultiSurface(), bridge);
                    properties.setLod1MultiSurface(null);
                }

                if (useLod4AsLod3) {
                    if (properties.getLod4MultiCurve() != null) {
                        bridge.setLod3MultiCurve(properties.getLod4MultiCurve());
                        properties.setLod4MultiCurve(null);
                    }

                    if (properties.getLod4MultiSurface() != null) {
                        bridge.setLod3MultiSurface(properties.getLod4MultiSurface());
                        properties.setLod4MultiSurface(null);
                    }

                    if (properties.getLod4Solid() != null) {
                        bridge.setLod3Solid(properties.getLod4Solid());
                        properties.setLod4Solid(null);
                    }

                    if (properties.getLod4TerrainIntersectionCurve() != null) {
                        bridge.setLod3TerrainIntersectionCurve(properties.getLod4TerrainIntersectionCurve());
                        properties.setLod4TerrainIntersectionCurve(null);
                    }
                }
            }

            super.visit(bridge);
        }

        @Override
        public void visit(AbstractBuilding building) {
            if (building.hasDeprecatedProperties()) {
                DeprecatedPropertiesOfAbstractBuilding properties = building.getDeprecatedProperties();

                if (mapLod0RoofEdge && properties.getLod0RoofEdge() != null) {
                    RoofSurface roofSurface = new RoofSurface();
                    roofSurface.setLod0MultiSurface(properties.getLod0RoofEdge());
                    building.addBoundary(new AbstractSpaceBoundaryProperty(roofSurface));
                    properties.setLod0RoofEdge(null);
                }

                if (mapLod1MultiSurfaces && properties.getLod1MultiSurface() != null) {
                    processLod1MultiSurface(properties.getLod1MultiSurface(), building);
                    properties.setLod1MultiSurface(null);
                }

                if (useLod4AsLod3) {
                    if (properties.getLod4MultiCurve() != null) {
                        building.setLod3MultiCurve(properties.getLod4MultiCurve());
                        properties.setLod4MultiCurve(null);
                    }

                    if (properties.getLod4MultiSurface() != null) {
                        building.setLod3MultiSurface(properties.getLod4MultiSurface());
                        properties.setLod4MultiSurface(null);
                    }

                    if (properties.getLod4Solid() != null) {
                        building.setLod3Solid(properties.getLod4Solid());
                        properties.setLod4Solid(null);
                    }

                    if (properties.getLod4TerrainIntersectionCurve() != null) {
                        building.setLod3TerrainIntersectionCurve(properties.getLod4TerrainIntersectionCurve());
                        properties.setLod4TerrainIntersectionCurve(null);
                    }
                }
            }

            super.visit(building);
        }

        @Override
        public void visit(AbstractThematicSurface thematicSurface) {
            if (thematicSurface.hasDeprecatedProperties()) {
                DeprecatedPropertiesOfAbstractThematicSurface properties = thematicSurface.getDeprecatedProperties();

                if (useLod4AsLod3 && properties.getLod4MultiSurface() != null) {
                    thematicSurface.setLod3MultiSurface(properties.getLod4MultiSurface());
                    properties.setLod4MultiSurface(null);
                }
            }

            super.visit(thematicSurface);
        }

        @Override
        public void visit(AbstractTransportationSpace transportationSpace) {
            if (transportationSpace.hasDeprecatedProperties()) {
                DeprecatedPropertiesOfAbstractTransportationSpace properties = transportationSpace.getDeprecatedProperties();

                if (mapLod1MultiSurfaces && properties.getLod1MultiSurface() != null) {
                    processLod1MultiSurface(properties.getLod1MultiSurface(), transportationSpace);
                    properties.setLod1MultiSurface(null);
                }

                if (useLod4AsLod3 && properties.getLod4MultiSurface() != null) {
                    transportationSpace.setLod3MultiSurface(properties.getLod4MultiSurface());
                    properties.setLod4MultiSurface(null);
                }
            }

            super.visit(transportationSpace);
        }

        @Override
        public void visit(AbstractTunnel tunnel) {
            if (tunnel.hasDeprecatedProperties()) {
                DeprecatedPropertiesOfAbstractTunnel properties = tunnel.getDeprecatedProperties();

                if (mapLod1MultiSurfaces && properties.getLod1MultiSurface() != null) {
                    processLod1MultiSurface(properties.getLod1MultiSurface(), tunnel);
                    properties.setLod1MultiSurface(null);
                }

                if (useLod4AsLod3) {
                    if (properties.getLod4MultiCurve() != null) {
                        tunnel.setLod3MultiCurve(properties.getLod4MultiCurve());
                        properties.setLod4MultiCurve(null);
                    }

                    if (properties.getLod4MultiSurface() != null) {
                        tunnel.setLod3MultiSurface(properties.getLod4MultiSurface());
                        properties.setLod4MultiSurface(null);
                    }

                    if (properties.getLod4Solid() != null) {
                        tunnel.setLod3Solid(properties.getLod4Solid());
                        properties.setLod4Solid(null);
                    }

                    if (properties.getLod4TerrainIntersectionCurve() != null) {
                        tunnel.setLod3TerrainIntersectionCurve(properties.getLod4TerrainIntersectionCurve());
                        properties.setLod4TerrainIntersectionCurve(null);
                    }
                }
            }

            super.visit(tunnel);
        }

        @Override
        public void visit(BridgeConstructiveElement bridgeConstructiveElement) {
            if (bridgeConstructiveElement.hasDeprecatedProperties()) {
                DeprecatedPropertiesOfBridgeConstructiveElement properties = bridgeConstructiveElement.getDeprecatedProperties();

                if (mapLod1MultiSurfaces
                        && properties.getLod1Geometry() != null
                        && processLod1Geometry(properties.getLod1Geometry(), bridgeConstructiveElement)) {
                    properties.setLod1Geometry(null);
                }

                if (properties.getLod2Geometry() != null
                        && processGeometry(properties.getLod2Geometry(), bridgeConstructiveElement, 2)) {
                    properties.setLod2Geometry(null);
                }

                if (properties.getLod3Geometry() != null
                        && processGeometry(properties.getLod3Geometry(), bridgeConstructiveElement, 3)) {
                    properties.setLod3Geometry(null);
                }

                if (useLod4AsLod3) {
                    if (properties.getLod4Geometry() != null
                            && processLod4Geometry(properties.getLod4Geometry(), bridgeConstructiveElement)) {
                        properties.setLod4Geometry(null);
                    }

                    if (properties.getLod4TerrainIntersectionCurve() != null) {
                        bridgeConstructiveElement.setLod3TerrainIntersectionCurve(properties.getLod4TerrainIntersectionCurve());
                        properties.setLod4TerrainIntersectionCurve(null);
                    }

                    if (properties.getLod4ImplicitRepresentation() != null) {
                        bridgeConstructiveElement.setLod3ImplicitRepresentation(properties.getLod4ImplicitRepresentation());
                        properties.setLod4ImplicitRepresentation(null);
                    }
                }
            }

            super.visit(bridgeConstructiveElement);
        }

        @Override
        public void visit(BridgeFurniture bridgeFurniture) {
            if (bridgeFurniture.hasDeprecatedProperties()) {
                DeprecatedPropertiesOfBridgeFurniture properties = bridgeFurniture.getDeprecatedProperties();

                if (useLod4AsLod3) {
                    if (properties.getLod4Geometry() != null
                            && processLod4Geometry(properties.getLod4Geometry(), bridgeFurniture)) {
                        properties.setLod4Geometry(null);
                    }

                    if (properties.getLod4ImplicitRepresentation() != null) {
                        bridgeFurniture.setLod3ImplicitRepresentation(properties.getLod4ImplicitRepresentation());
                        properties.setLod4ImplicitRepresentation(null);
                    }
                }
            }

            super.visit(bridgeFurniture);
        }

        @Override
        public void visit(BridgeInstallation bridgeInstallation) {
            if (bridgeInstallation.hasDeprecatedProperties()) {
                DeprecatedPropertiesOfBridgeInstallation properties = bridgeInstallation.getDeprecatedProperties();

                if (properties.getLod2Geometry() != null
                        && processGeometry(properties.getLod2Geometry(), bridgeInstallation, 2)) {
                    properties.setLod2Geometry(null);
                }

                if (properties.getLod3Geometry() != null
                        && processGeometry(properties.getLod3Geometry(), bridgeInstallation, 3)) {
                    properties.setLod3Geometry(null);
                }

                if (useLod4AsLod3) {
                    if (properties.getLod4Geometry() != null
                            && processLod4Geometry(properties.getLod4Geometry(), bridgeInstallation)) {
                        properties.setLod4Geometry(null);
                    }

                    if (properties.getLod4ImplicitRepresentation() != null) {
                        bridgeInstallation.setLod3ImplicitRepresentation(properties.getLod4ImplicitRepresentation());
                        properties.setLod4ImplicitRepresentation(null);
                    }
                }
            }

            super.visit(bridgeInstallation);
        }

        @Override
        public void visit(BridgeRoom bridgeRoom) {
            if (bridgeRoom.hasDeprecatedProperties()) {
                DeprecatedPropertiesOfBridgeRoom properties = bridgeRoom.getDeprecatedProperties();

                if (useLod4AsLod3) {
                    if (properties.getLod4Solid() != null) {
                        bridgeRoom.setLod3Solid(properties.getLod4Solid());
                        properties.setLod4Solid(null);
                    }

                    if (properties.getLod4MultiSurface() != null) {
                        bridgeRoom.setLod3MultiSurface(properties.getLod4MultiSurface());
                        properties.setLod4MultiSurface(null);
                    }
                }
            }

            super.visit(bridgeRoom);
        }

        @Override
        public void visit(BuildingFurniture buildingFurniture) {
            if (buildingFurniture.hasDeprecatedProperties()) {
                DeprecatedPropertiesOfBuildingFurniture properties = buildingFurniture.getDeprecatedProperties();

                if (useLod4AsLod3) {
                    if (properties.getLod4Geometry() != null
                            && processLod4Geometry(properties.getLod4Geometry(), buildingFurniture)) {
                        properties.setLod4Geometry(null);
                    }

                    if (properties.getLod4ImplicitRepresentation() != null) {
                        buildingFurniture.setLod3ImplicitRepresentation(properties.getLod4ImplicitRepresentation());
                        properties.setLod4ImplicitRepresentation(null);
                    }
                }
            }

            super.visit(buildingFurniture);
        }

        @Override
        public void visit(BuildingInstallation buildingInstallation) {
            if (buildingInstallation.hasDeprecatedProperties()) {
                DeprecatedPropertiesOfBuildingInstallation properties = buildingInstallation.getDeprecatedProperties();

                if (properties.getLod2Geometry() != null
                        && processGeometry(properties.getLod2Geometry(), buildingInstallation, 2)) {
                    properties.setLod2Geometry(null);
                }

                if (properties.getLod3Geometry() != null
                        && processGeometry(properties.getLod3Geometry(), buildingInstallation, 3)) {
                    properties.setLod3Geometry(null);
                }

                if (useLod4AsLod3) {
                    if (properties.getLod4Geometry() != null
                            && processLod4Geometry(properties.getLod4Geometry(), buildingInstallation)) {
                        properties.setLod4Geometry(null);
                    }

                    if (properties.getLod4ImplicitRepresentation() != null) {
                        buildingInstallation.setLod3ImplicitRepresentation(properties.getLod4ImplicitRepresentation());
                        properties.setLod4ImplicitRepresentation(null);
                    }
                }
            }

            super.visit(buildingInstallation);
        }

        @Override
        public void visit(BuildingRoom buildingRoom) {
            if (buildingRoom.hasDeprecatedProperties()) {
                DeprecatedPropertiesOfBuildingRoom properties = buildingRoom.getDeprecatedProperties();

                if (useLod4AsLod3) {
                    if (properties.getLod4Solid() != null) {
                        buildingRoom.setLod3Solid(properties.getLod4Solid());
                        properties.setLod4Solid(null);
                    }

                    if (properties.getLod4MultiSurface() != null) {
                        buildingRoom.setLod3MultiSurface(properties.getLod4MultiSurface());
                        properties.setLod4MultiSurface(null);
                    }
                }
            }

            super.visit(buildingRoom);
        }

        @Override
        public void visit(CityFurniture cityFurniture) {
            if (cityFurniture.hasDeprecatedProperties()) {
                DeprecatedPropertiesOfCityFurniture properties = cityFurniture.getDeprecatedProperties();

                if (mapLod1MultiSurfaces
                        && properties.getLod1Geometry() != null
                        && processLod1Geometry(properties.getLod1Geometry(), cityFurniture)) {
                    properties.setLod1Geometry(null);
                }

                if (properties.getLod2Geometry() != null
                        && processGeometry(properties.getLod2Geometry(), cityFurniture, 2)) {
                    properties.setLod2Geometry(null);
                }

                if (properties.getLod3Geometry() != null
                        && processGeometry(properties.getLod3Geometry(), cityFurniture, 3)) {
                    properties.setLod3Geometry(null);
                }

                if (useLod4AsLod3) {
                    if (properties.getLod4Geometry() != null
                            && processLod4Geometry(properties.getLod4Geometry(), cityFurniture)) {
                        properties.setLod4Geometry(null);
                    }

                    if (properties.getLod4TerrainIntersectionCurve() != null) {
                        cityFurniture.setLod3TerrainIntersectionCurve(properties.getLod4TerrainIntersectionCurve());
                        properties.setLod4TerrainIntersectionCurve(null);
                    }

                    if (properties.getLod4ImplicitRepresentation() != null) {
                        cityFurniture.setLod3ImplicitRepresentation(properties.getLod4ImplicitRepresentation());
                        properties.setLod4ImplicitRepresentation(null);
                    }
                }
            }

            super.visit(cityFurniture);
        }

        @Override
        public void visit(GenericOccupiedSpace genericOccupiedSpace) {
            if (genericOccupiedSpace.hasDeprecatedProperties()) {
                DeprecatedPropertiesOfGenericOccupiedSpace properties = genericOccupiedSpace.getDeprecatedProperties();

                if (properties.getLod0Geometry() != null
                        && processGeometry(properties.getLod0Geometry(), genericOccupiedSpace, 0)) {
                    properties.setLod0Geometry(null);
                }

                if (mapLod1MultiSurfaces
                        && properties.getLod1Geometry() != null
                        && processLod1Geometry(properties.getLod1Geometry(), genericOccupiedSpace)) {
                    properties.setLod1Geometry(null);
                }

                if (properties.getLod2Geometry() != null
                        && processGeometry(properties.getLod2Geometry(), genericOccupiedSpace, 2)) {
                    properties.setLod2Geometry(null);
                }

                if (properties.getLod3Geometry() != null
                        && processGeometry(properties.getLod3Geometry(), genericOccupiedSpace, 3)) {
                    properties.setLod3Geometry(null);
                }

                if (useLod4AsLod3) {
                    if (properties.getLod4Geometry() != null
                            && processLod4Geometry(properties.getLod4Geometry(), genericOccupiedSpace)) {
                        properties.setLod4Geometry(null);
                    }

                    if (properties.getLod4TerrainIntersectionCurve() != null) {
                        genericOccupiedSpace.setLod3TerrainIntersectionCurve(properties.getLod4TerrainIntersectionCurve());
                        properties.setLod4TerrainIntersectionCurve(null);
                    }

                    if (properties.getLod4ImplicitRepresentation() != null) {
                        genericOccupiedSpace.setLod3ImplicitRepresentation(properties.getLod4ImplicitRepresentation());
                        properties.setLod4ImplicitRepresentation(null);
                    }
                }
            }

            super.visit(genericOccupiedSpace);
        }

        @Override
        public void visit(HollowSpace hollowSpace) {
            if (hollowSpace.hasDeprecatedProperties()) {
                DeprecatedPropertiesOfHollowSpace properties = hollowSpace.getDeprecatedProperties();

                if (useLod4AsLod3) {
                    if (properties.getLod4Solid() != null) {
                        hollowSpace.setLod3Solid(properties.getLod4Solid());
                        properties.setLod4Solid(null);
                    }

                    if (properties.getLod4MultiSurface() != null) {
                        hollowSpace.setLod3MultiSurface(properties.getLod4MultiSurface());
                        properties.setLod4MultiSurface(null);
                    }
                }
            }

            super.visit(hollowSpace);
        }

        @Override
        public void visit(PlantCover plantCover) {
            if (plantCover.hasDeprecatedProperties()) {
                DeprecatedPropertiesOfPlantCover properties = plantCover.getDeprecatedProperties();

                if (mapLod1MultiSurfaces) {
                    if (properties.getLod1MultiSurface() != null) {
                        processLod1MultiSurface(properties.getLod1MultiSurface(), plantCover);
                        properties.setLod1MultiSurface(null);
                    } else if (properties.getLod1MultiSolid() != null) {
                        processLod1Geometry(properties.getLod1MultiSolid(), plantCover);
                    }
                }

                if (properties.getLod2MultiSolid() != null
                        && processGeometry(properties.getLod2MultiSolid(), plantCover, 2)) {
                    properties.setLod2MultiSolid(null);
                }

                if (properties.getLod3MultiSolid() != null
                        && processGeometry(properties.getLod3MultiSolid(), plantCover, 3)) {
                    properties.setLod3MultiSolid(null);
                }

                if (useLod4AsLod3) {
                    if (properties.getLod4MultiSurface() != null) {
                        plantCover.setLod3MultiSurface(properties.getLod4MultiSurface());
                        properties.setLod4MultiSurface(null);
                    }

                    if (properties.getLod4MultiSolid() != null) {
                        MultiSolidProperty property = properties.getLod4MultiSolid();
                        if (property.getObject() != null && property.getObject().getSolidMember().size() == 1) {
                            plantCover.setLod3Solid(property.getObject().getSolidMember().get(0));
                            properties.setLod4MultiSolid(null);
                        } else if (processLod4Geometry(property, plantCover)) {
                            properties.setLod4MultiSolid(null);
                        }
                    }
                }
            }

            super.visit(plantCover);
        }

        @Override
        public void visit(ReliefFeature reliefFeature) {
            int lod = reliefFeature.getLod();
            for (AbstractReliefComponentProperty property : reliefFeature.getReliefComponents()) {
                if (property.getObject() != null) {
                    AbstractReliefComponent reliefComponent = property.getObject();
                    if (useLod4AsLod3 && reliefComponent.getLod() >= 4) {
                        reliefComponent.setLod(3);
                    }

                    lod = Math.max(lod, reliefComponent.getLod());
                }
            }

            reliefFeature.setLod(Math.min(lod, 3));
            super.visit(reliefFeature);
        }

        @Override
        public void visit(SolitaryVegetationObject solitaryVegetationObject) {
            if (solitaryVegetationObject.hasDeprecatedProperties()) {
                DeprecatedPropertiesOfSolitaryVegetationObject properties = solitaryVegetationObject.getDeprecatedProperties();

                if (mapLod1MultiSurfaces
                        && properties.getLod1Geometry() != null
                        && processLod1Geometry(properties.getLod1Geometry(), solitaryVegetationObject)) {
                    properties.setLod1Geometry(null);
                }

                if (properties.getLod2Geometry() != null
                        && processGeometry(properties.getLod2Geometry(), solitaryVegetationObject, 2)) {
                    properties.setLod2Geometry(null);
                }

                if (properties.getLod3Geometry() != null
                        && processGeometry(properties.getLod3Geometry(), solitaryVegetationObject, 3)) {
                    properties.setLod3Geometry(null);
                }

                if (useLod4AsLod3) {
                    if (properties.getLod4Geometry() != null
                            && processLod4Geometry(properties.getLod4Geometry(), solitaryVegetationObject)) {
                        properties.setLod4Geometry(null);
                    }

                    if (properties.getLod4ImplicitRepresentation() != null) {
                        solitaryVegetationObject.setLod3ImplicitRepresentation(properties.getLod4ImplicitRepresentation());
                        properties.setLod4ImplicitRepresentation(null);
                    }
                }
            }

            super.visit(solitaryVegetationObject);
        }

        @Override
        public void visit(TunnelFurniture tunnelFurniture) {
            if (tunnelFurniture.hasDeprecatedProperties()) {
                DeprecatedPropertiesOfTunnelFurniture properties = tunnelFurniture.getDeprecatedProperties();

                if (useLod4AsLod3) {
                    if (properties.getLod4Geometry() != null
                            && processLod4Geometry(properties.getLod4Geometry(), tunnelFurniture)) {
                        properties.setLod4Geometry(null);
                    }

                    if (properties.getLod4ImplicitRepresentation() != null) {
                        tunnelFurniture.setLod3ImplicitRepresentation(properties.getLod4ImplicitRepresentation());
                        properties.setLod4ImplicitRepresentation(null);
                    }
                }
            }

            super.visit(tunnelFurniture);
        }

        @Override
        public void visit(TunnelInstallation tunnelInstallation) {
            if (tunnelInstallation.hasDeprecatedProperties()) {
                DeprecatedPropertiesOfTunnelInstallation properties = tunnelInstallation.getDeprecatedProperties();

                if (properties.getLod2Geometry() != null
                        && processGeometry(properties.getLod2Geometry(), tunnelInstallation, 2)) {
                    properties.setLod2Geometry(null);
                }

                if (properties.getLod3Geometry() != null
                        && processGeometry(properties.getLod3Geometry(), tunnelInstallation, 3)) {
                    properties.setLod3Geometry(null);
                }

                if (useLod4AsLod3) {
                    if (properties.getLod4Geometry() != null
                            && processLod4Geometry(properties.getLod4Geometry(), tunnelInstallation)) {
                        properties.setLod4Geometry(null);
                    }

                    if (properties.getLod4ImplicitRepresentation() != null) {
                        tunnelInstallation.setLod3ImplicitRepresentation(properties.getLod4ImplicitRepresentation());
                        properties.setLod4ImplicitRepresentation(null);
                    }
                }
            }

            super.visit(tunnelInstallation);
        }

        @Override
        public void visit(WaterBody waterBody) {
            if (waterBody.hasDeprecatedProperties()) {
                DeprecatedPropertiesOfWaterBody properties = waterBody.getDeprecatedProperties();

                if (mapLod1MultiSurfaces && properties.getLod1MultiSurface() != null) {
                    processLod1MultiSurface(properties.getLod1MultiSurface(), waterBody);
                    properties.setLod1MultiSurface(null);
                }

                if (useLod4AsLod3 && properties.getLod4Solid() != null) {
                    waterBody.setLod3Solid(properties.getLod4Solid());
                    properties.setLod4Solid(null);
                }
            }

            super.visit(waterBody);
        }

        @Override
        public void visit(ImplicitGeometry implicitGeometry) {
        }

        @Override
        public void visit(GeometryProperty<?> property) {
        }

        private void processLod1MultiSurface(MultiSurfaceProperty property, AbstractSpace object) {
            GenericThematicSurface thematicSurface = new GenericThematicSurface();
            thematicSurface.setLod1MultiSurface(property);
            object.addBoundary(new AbstractSpaceBoundaryProperty(thematicSurface));
        }

        private boolean processLod1Geometry(GeometryProperty<?> property, AbstractSpace object) {
            if (property.getObject() instanceof MultiSurface) {
                processLod1MultiSurface(new MultiSurfaceProperty((MultiSurface) property.getObject()), object);
                return true;
            } else if (property.getObject() instanceof AbstractSurface) {
                MultiSurface multiSurface = new MultiSurface();
                multiSurface.getSurfaceMember().add(new SurfaceProperty((AbstractSurface) property.getObject()));
                processLod1MultiSurface(new MultiSurfaceProperty(multiSurface), object);
                return true;
            }

            return false;
        }

        private boolean processLod4Geometry(GeometryProperty<?> property, AbstractSpace object) {
            if (!isSupportedLod4Geometry(property)) {
                return false;
            }

            if (property.getObject() instanceof AbstractSolid) {
                object.setLod3Solid(copy(property, new SolidProperty(), GeometryProperty.class));
            } else if (property.getObject() instanceof MultiSurface) {
                object.setLod3MultiSurface(copy(property, new MultiSurfaceProperty(), GeometryProperty.class));
            } else if (property.getObject() instanceof MultiCurve) {
                object.setLod3MultiCurve(copy(property, new MultiCurveProperty(), GeometryProperty.class));
            } else if (property.getObject() instanceof AbstractCurve) {
                MultiCurve multiCurve = new MultiCurve();
                multiCurve.getCurveMember().add(copy(property, new CurveProperty(), GeometryProperty.class));
                object.setLod3MultiCurve(new MultiCurveProperty(multiCurve));
            } else {
                return processGeometry(property, object, 3);
            }

            return true;
        }

        private boolean processGeometry(GeometryProperty<?> property, AbstractSpace object, int lod) {
            if (property.getObject() != null && object.getMultiSurface(lod) == null) {
                MultiSurface multiSurface = toMultiSurface(property.getObject());
                if (multiSurface != null) {
                    object.setMultiSurface(lod, new MultiSurfaceProperty(multiSurface));
                    return true;
                }
            }

            return false;
        }

        private MultiSurface toMultiSurface(AbstractGeometry geometry) {
            if (geometry instanceof MultiSurface) {
                return (MultiSurface) geometry;
            }

            MultiSurface multiSurface = new MultiSurface();
            getSurfaces(geometry).forEach(surface -> multiSurface.getSurfaceMember().add(new SurfaceProperty(surface)));
            return multiSurface.isSetSurfaceMember() ? multiSurface : null;
        }

        public <S extends T, D extends T, T> D copy(S src, D dest, Class<T> template) {
            return copier.shallowCopy(src, dest, template);
        }
    }
}
