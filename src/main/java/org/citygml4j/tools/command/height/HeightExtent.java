/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.height;

import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.core.model.core.ImplicitGeometry;
import org.citygml4j.core.visitor.ObjectWalker;
import org.xmlobjects.gml.model.base.AbstractInlineOrByReferenceProperty;
import org.xmlobjects.gml.model.geometry.DirectPosition;
import org.xmlobjects.gml.model.geometry.DirectPositionList;
import org.xmlobjects.gml.model.geometry.Envelope;
import org.xmlobjects.gml.model.geometry.GeometricPosition;
import org.xmlobjects.gml.model.geometry.GeometricPositionList;
import org.xmlobjects.gml.model.geometry.grids.GridLimits;
import org.xmlobjects.gml.model.geometry.grids.RectifiedGrid;
import org.xmlobjects.gml.model.geometry.primitives.*;

import java.util.ArrayList;
import java.util.List;

record HeightExtent(double minimum, double maximum) {

    static HeightExtent ofGeometries(AbstractFeature feature) {
        EnvelopePreparer preparer = new EnvelopePreparer();
        feature.accept(preparer);
        try {
            return of(feature.computeEnvelope());
        } finally {
            preparer.restore();
        }
    }

    static HeightExtent ofEnvelope(AbstractFeature feature) {
        return feature.getBoundedBy() != null && feature.getBoundedBy().isSetEnvelope() ?
                of(feature.getBoundedBy().getEnvelope()) :
                null;
    }

    private static HeightExtent of(Envelope envelope) {
        return has3DCorners(envelope) ?
                new HeightExtent(envelope.getLowerCorner().getValue().get(2),
                        envelope.getUpperCorner().getValue().get(2)) :
                null;
    }

    static boolean has3DCorners(Envelope envelope) {
        return envelope.getLowerCorner().getValue().size() > 2 && envelope.getUpperCorner().getValue().size() > 2;
    }

    static int getDimension(DirectPositionList positionList) {
        if (positionList.getSrsDimension() != null) {
            return positionList.getSrsDimension();
        } else if (positionList.getCount() != null && positionList.getCount() <= positionList.getValue().size()) {
            return positionList.getValue().size() / positionList.getCount();
        } else {
            Integer dimension = positionList.getInheritedSrsDimension();
            return dimension != null ? dimension : 3;
        }
    }

    static HeightExtent union(HeightExtent first, HeightExtent second) {
        if (first == null || second == null) {
            return first != null ? first : second;
        }

        return new HeightExtent(Math.min(first.minimum, second.minimum), Math.max(first.maximum, second.maximum));
    }

    HeightExtent shift(double correction) {
        return new HeightExtent(minimum + correction, maximum + correction);
    }

    void applyTo(Envelope envelope) {
        if (has3DCorners(envelope)) {
            envelope.getLowerCorner().getValue().set(2, minimum);
            envelope.getUpperCorner().getValue().set(2, maximum);
        }
    }

    private static class EnvelopePreparer extends ObjectWalker {
        private final List<Runnable> restorers = new ArrayList<>();

        private void restore() {
            restorers.forEach(Runnable::run);
        }

        @Override
        public void visit(Point point) {
            hide(point.getPos());
        }

        @Override
        public void visit(Curve curve) {
            if (curve.getSegments() != null && curve.getSegments().isSetObjects()) {
                for (AbstractCurveSegment segment : curve.getSegments().getObjects()) {
                    if (segment instanceof LineStringSegment lineString) {
                        hide(lineString.getControlPoints());
                    }
                }
            }
        }

        @Override
        public void visit(LineString lineString) {
            hide(lineString.getControlPoints());
        }

        @Override
        public void visit(LinearRing linearRing) {
            hide(linearRing.getControlPoints());
        }

        @Override
        public void visit(Tin tin) {
            super.visit(tin);

            if (tin.isSetControlPoints()) {
                hide(tin.getControlPoints());
            }
        }

        @Override
        public void visit(RectifiedGrid grid) {
            Point origin = grid.getOrigin() != null ? grid.getOrigin().getObject() : null;
            if (origin != null && origin.getPos() != null && origin.getPos().getValue().size() < 3) {
                GridLimits limits = grid.getLimits();
                grid.setLimits(null);
                restorers.add(() -> grid.setLimits(limits));
            }
        }

        @Override
        public void visit(ImplicitGeometry implicitGeometry) {
            if (implicitGeometry.getReferencePoint() == null && implicitGeometry.getTransformationMatrix() != null) {
                implicitGeometry.setReferencePoint(new PointProperty(new Point(new DirectPosition(0, 0, 0))));
                restorers.add(() -> implicitGeometry.setReferencePoint(null));
            }
        }

        @Override
        public void visit(AbstractInlineOrByReferenceProperty<?> property) {
            if (property.isSetInlineObject()) {
                super.visit(property);
            }
        }

        private void hide(GeometricPositionList positionList) {
            if (positionList.isSetPosList()) {
                hide(positionList.getPosList());
            } else if (positionList.isSetGeometricPositions()) {
                for (GeometricPosition position : positionList.getGeometricPositions()) {
                    if (position.isSetPos()) {
                        hide(position.getPos());
                    } else if (position.isSetPointProperty() && position.getPointProperty().isSetInlineObject()) {
                        position.getPointProperty().getObject().accept(this);
                    }
                }
            }
        }

        private void hide(DirectPosition position) {
            if (position != null && position.isSetValue() && position.getValue().size() < 3) {
                List<Double> value = position.getValue();
                position.setValue(null);
                restorers.add(() -> position.setValue(value));
            }
        }

        private void hide(DirectPositionList positionList) {
            if (positionList.isSetValue() && getDimension(positionList) < 3) {
                List<Double> value = positionList.getValue();
                positionList.setValue(null);
                restorers.add(() -> positionList.setValue(value));
            }
        }
    }
}
