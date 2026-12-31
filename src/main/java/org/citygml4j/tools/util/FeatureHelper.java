/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.util;

import org.citygml4j.core.model.cityobjectgroup.CityObjectGroup;
import org.citygml4j.core.model.cityobjectgroup.RoleProperty;
import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.core.model.core.AbstractPhysicalSpace;
import org.citygml4j.core.model.core.ImplicitGeometry;
import org.citygml4j.core.model.core.TransformationMatrix4x4;
import org.citygml4j.core.model.deprecated.bridge.DeprecatedPropertiesOfAbstractBridge;
import org.citygml4j.core.model.deprecated.bridge.DeprecatedPropertiesOfBridgeConstructiveElement;
import org.citygml4j.core.model.deprecated.building.DeprecatedPropertiesOfAbstractBuilding;
import org.citygml4j.core.model.deprecated.cityfurniture.DeprecatedPropertiesOfCityFurniture;
import org.citygml4j.core.model.deprecated.generics.DeprecatedPropertiesOfGenericOccupiedSpace;
import org.citygml4j.core.model.deprecated.tunnel.DeprecatedPropertiesOfAbstractTunnel;
import org.xmlobjects.gml.model.base.AbstractGML;
import org.xmlobjects.gml.model.geometry.DirectPosition;
import org.xmlobjects.gml.model.geometry.DirectPositionList;
import org.xmlobjects.gml.model.geometry.Envelope;
import org.xmlobjects.gml.model.geometry.GeometryProperty;
import org.xmlobjects.gml.model.geometry.primitives.LineString;
import org.xmlobjects.gml.model.geometry.primitives.Point;
import org.xmlobjects.gml.model.geometry.primitives.PointProperty;
import org.xmlobjects.gml.util.id.DefaultIdCreator;
import org.xmlobjects.gml.util.matrix.Matrix;

import java.util.List;

public class FeatureHelper {

    private FeatureHelper() {
    }

    public static String getObjectSignature(AbstractGML object) {
        return object.getClass().getSimpleName()
                + " '" + (object.getId() != null ? object.getId() : "unknown ID") + "'";
    }

    public static String getIdFromReference(String reference) {
        int index = reference.lastIndexOf("#");
        return index != -1 ? reference.substring(index + 1) : reference;
    }

    public static String getTemplateReference(ImplicitGeometry implicitGeometry) {
        GeometryProperty<?> property = implicitGeometry.getRelativeGeometry();
        return property != null && property.getObject() == null && property.getHref() != null ?
                getIdFromReference(property.getHref()) :
                null;
    }

    public static Envelope computeEnvelope(Envelope template, Matrix matrix, List<Double> referencePoint) {
        LineString diagonal = new LineString(new DirectPositionList(template.toCoordinateList3D()));
        return new ImplicitGeometry(new GeometryProperty<>(diagonal),
                new PointProperty(new Point(new DirectPosition(referencePoint))),
                new TransformationMatrix4x4(matrix)).computeEnvelope();
    }

    public static List<String> getGroupMemberIds(CityObjectGroup group) {
        return group.getGroupMembers().stream()
                .map(RoleProperty::getObject)
                .filter(role -> role != null
                        && role.getGroupMember() != null
                        && role.getGroupMember().getHref() != null)
                .map(role -> getIdFromReference(role.getGroupMember().getHref()))
                .toList();
    }

    public static boolean isTerrainIntersectionCurve(GeometryProperty<?> property) {
        return switch (property.getParent()) {
            case AbstractPhysicalSpace space -> property == space.getLod1TerrainIntersectionCurve()
                    || property == space.getLod2TerrainIntersectionCurve()
                    || property == space.getLod3TerrainIntersectionCurve();
            case DeprecatedPropertiesOfAbstractBridge properties ->
                    property == properties.getLod4TerrainIntersectionCurve();
            case DeprecatedPropertiesOfAbstractBuilding properties ->
                    property == properties.getLod4TerrainIntersectionCurve();
            case DeprecatedPropertiesOfAbstractTunnel properties ->
                    property == properties.getLod4TerrainIntersectionCurve();
            case DeprecatedPropertiesOfBridgeConstructiveElement properties ->
                    property == properties.getLod4TerrainIntersectionCurve();
            case DeprecatedPropertiesOfCityFurniture properties ->
                    property == properties.getLod4TerrainIntersectionCurve();
            case DeprecatedPropertiesOfGenericOccupiedSpace properties ->
                    property == properties.getLod0TerrainIntersectionCurve()
                            || property == properties.getLod4TerrainIntersectionCurve();
            case null, default -> false;
        };
    }

    public static String createId() {
        return DefaultIdCreator.getInstance().createId();
    }

    public static String getOrCreateId(AbstractFeature feature) {
        if (feature.getId() == null) {
            feature.setId(createId());
        }

        return feature.getId();
    }
}
