/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.cityjson;

import org.citygml4j.core.model.appearance.Appearance;
import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.core.model.core.ImplicitGeometry;
import org.citygml4j.core.model.core.TransformationMatrix4x4;
import org.citygml4j.core.visitor.ObjectWalker;
import org.citygml4j.tools.util.FeatureHelper;
import org.xmlobjects.gml.model.geometry.AbstractGeometry;
import org.xmlobjects.gml.model.geometry.DirectPosition;
import org.xmlobjects.gml.model.geometry.DirectPositionList;
import org.xmlobjects.gml.model.geometry.Envelope;
import org.xmlobjects.gml.model.geometry.GeometryProperty;
import org.xmlobjects.gml.model.geometry.primitives.LineString;
import org.xmlobjects.gml.model.geometry.primitives.Point;
import org.xmlobjects.gml.model.geometry.primitives.PointProperty;
import org.xmlobjects.gml.util.matrix.Matrix;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

class ExtentBuilder {
    private final Envelope extent = new Envelope();
    private final List<TemplateReference> templateReferences = new ArrayList<>();

    private record TemplateReference(String id, Matrix matrix, List<Double> referencePoint) {
    }

    void add(AbstractFeature feature) {
        if (feature instanceof Appearance) {
            return;
        }

        extent.include(feature.computeEnvelope());
        feature.accept(new ObjectWalker() {
            @Override
            public void visit(ImplicitGeometry implicitGeometry) {
                GeometryProperty<?> property = implicitGeometry.getRelativeGeometry();
                if (property != null
                        && property.getObject() == null
                        && property.getHref() != null
                        && implicitGeometry.getTransformationMatrix() != null
                        && implicitGeometry.getReferencePoint() != null
                        && implicitGeometry.getReferencePoint().getObject() != null) {
                    templateReferences.add(new TemplateReference(
                            FeatureHelper.getIdFromReference(property.getHref()),
                            implicitGeometry.getTransformationMatrix().getValue(),
                            implicitGeometry.getReferencePoint().getObject().toCoordinateList3D()));
                }
            }
        });
    }

    List<Double> build(Map<String, AbstractGeometry> templates, int precision, int heightPrecision) {
        Map<String, Envelope> envelopes = new HashMap<>();
        for (TemplateReference reference : templateReferences) {
            AbstractGeometry template = templates.get(reference.id());
            if (template != null) {
                Envelope envelope = envelopes.computeIfAbsent(reference.id(), v -> template.computeEnvelope());
                if (envelope.isValid()) {
                    extent.include(computeEnvelope(reference, envelope));
                }
            }
        }

        if (!extent.isValid()) {
            return null;
        }

        List<Double> coordinates = extent.toCoordinateList3D();
        for (int i = 0; i < coordinates.size(); i++) {
            double scaleFactor = Math.pow(10, i % 3 == 2 ? heightPrecision : precision);
            coordinates.set(i, Math.round(coordinates.get(i) * scaleFactor) / scaleFactor);
        }

        return coordinates;
    }

    private Envelope computeEnvelope(TemplateReference reference, Envelope template) {
        LineString diagonal = new LineString(new DirectPositionList(template.toCoordinateList3D()));
        return new ImplicitGeometry(new GeometryProperty<>(diagonal),
                new PointProperty(new Point(new DirectPosition(reference.referencePoint()))),
                new TransformationMatrix4x4(reference.matrix())).computeEnvelope();
    }
}
