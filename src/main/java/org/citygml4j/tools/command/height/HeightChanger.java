/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.height;

import org.citygml4j.core.model.appearance.Appearance;
import org.citygml4j.core.model.appearance.GeoreferencedTexture;
import org.citygml4j.core.model.appearance.TexCoordGen;
import org.citygml4j.core.model.appearance.TextureAssociation;
import org.citygml4j.core.model.cityobjectgroup.CityObjectGroup;
import org.citygml4j.core.model.construction.AbstractConstruction;
import org.citygml4j.core.model.construction.ElevationProperty;
import org.citygml4j.core.model.core.AbstractCityObject;
import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.core.model.core.AbstractSpaceBoundary;
import org.citygml4j.core.model.core.ImplicitGeometry;
import org.citygml4j.core.model.pointcloud.PointCloud;
import org.citygml4j.core.model.relief.AbstractReliefComponent;
import org.citygml4j.core.model.relief.RasterRelief;
import org.citygml4j.core.visitor.ObjectWalker;
import org.citygml4j.tools.ExecutionException;
import org.citygml4j.tools.io.InputFile;
import org.citygml4j.tools.logging.Logger;
import org.citygml4j.tools.util.FeatureHelper;
import org.citygml4j.tools.util.GeometryReferenceCollector;
import org.citygml4j.xml.CityGMLContext;
import org.citygml4j.xml.reader.FeatureInfo;
import org.xmlobjects.gml.model.base.AbstractInlineOrByReferenceProperty;
import org.xmlobjects.gml.model.geometry.*;
import org.xmlobjects.gml.model.geometry.primitives.*;
import org.xmlobjects.gml.util.matrix.Matrix;

import java.util.List;
import java.util.Locale;

public class HeightChanger {
    private final Logger log = Logger.getInstance();
    private final double offset;
    private final Mode mode;
    private final HeightProcessor heightProcessor = new HeightProcessor();
    private final UnchangedContent unchangedContent = new UnchangedContent();

    private HeightAnalyzer analyzer;
    private double correction;

    public enum Mode {
        RELATIVE,
        ABSOLUTE;

        @Override
        public String toString() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private HeightChanger(double offset, Mode mode) {
        this.offset = offset;
        this.mode = mode;
    }

    public static HeightChanger of(double offset, Mode mode) {
        return new HeightChanger(offset, mode);
    }

    public void prepare(FeatureInfo cityModelInfo, InputFile file, String encoding, CityGMLContext context) throws ExecutionException {
        Envelope envelope = cityModelInfo != null
                && cityModelInfo.getBoundedBy() != null
                && cityModelInfo.getBoundedBy().isSetEnvelope() ?
                cityModelInfo.getBoundedBy().getEnvelope() :
                null;

        if (mode == Mode.ABSOLUTE) {
            analyzer = HeightAnalyzer.analyze(offset, envelope != null, file, encoding, context);
            if (envelope != null && analyzer.getRootExtent() != null) {
                analyzer.getRootExtent().applyTo(envelope);
            }
        } else if (envelope != null) {
            correction = offset;
            heightProcessor.changeEnvelope(envelope);
        }
    }

    public void changeHeight(AbstractFeature feature) {
        if (mode == Mode.RELATIVE) {
            correction = offset;
            feature.accept(heightProcessor);
        } else if (feature instanceof Appearance) {
            reportTextureMatrices(feature);
        } else {
            changeToAbsoluteHeight(feature);
        }
    }

    public void reportUnchangedContent() {
        unchangedContent.report();
    }

    private void changeToAbsoluteHeight(AbstractFeature feature) {
        analyzer.resolveTemplates(feature);
        HeightExtent extent = HeightExtent.ofGeometries(feature);
        correction = extent != null ? offset - extent.minimum() : 0;

        if (correction != 0) {
            feature.accept(heightProcessor);
            reportSharedGeometries(feature);
        } else if (extent != null) {
            log.debug("Skipping " + FeatureHelper.getObjectSignature(feature) + " because the height does not " +
                    "change for the given offset.");
        } else if (feature instanceof AbstractCityObject && !(feature instanceof CityObjectGroup)) {
            unchangedContent.add(UnchangedContent.Type.FEATURE, FeatureHelper.getObjectSignature(feature));
        }

        if (feature instanceof CityObjectGroup group && HeightExtent.ofEnvelope(group) != null) {
            HeightExtent groupExtent = HeightExtent.union(extent != null ? extent.shift(correction) : null,
                    analyzer.getMembersExtent(group));
            if (groupExtent != null) {
                groupExtent.applyTo(group.getBoundedBy().getEnvelope());
            }
        }
    }

    private void reportSharedGeometries(AbstractFeature feature) {
        if (!analyzer.getSharedGeometries().isEmpty()) {
            GeometryReferenceCollector.of(feature).getGeometryIds().stream()
                    .filter(analyzer.getSharedGeometries()::contains)
                    .forEach(id -> unchangedContent.add(UnchangedContent.Type.SHARED_GEOMETRY, "'" + id + "'"));
        }
    }

    private void reportTextureMatrices(AbstractFeature appearance) {
        appearance.accept(new ObjectWalker() {
            @Override
            public void visit(TextureAssociation textureAssociation) {
                if (getTexCoordGen(textureAssociation) != null) {
                    unchangedContent.add(UnchangedContent.Type.TEXTURE_MATRIX,
                            FeatureHelper.getObjectSignature(appearance));
                }
            }
        });
    }

    private TexCoordGen getTexCoordGen(TextureAssociation textureAssociation) {
        return textureAssociation.getTextureParameterization() != null
                && textureAssociation.getTextureParameterization().getObject() instanceof TexCoordGen texCoordGen
                && texCoordGen.getWorldToTexture() != null ?
                texCoordGen :
                null;
    }

    private class HeightProcessor extends ObjectWalker {

        @Override
        public void visit(AbstractFeature feature) {
            if (feature.getBoundedBy() != null && feature.getBoundedBy().isSetEnvelope()) {
                changeEnvelope(feature.getBoundedBy().getEnvelope());
            }

            super.visit(feature);
        }

        @Override
        public void visit(AbstractConstruction construction) {
            super.visit(construction);

            if (construction.isSetElevations()) {
                for (ElevationProperty property : construction.getElevations()) {
                    if (property.getObject() != null && property.getObject().getElevationValue() != null) {
                        List<Double> value = property.getObject().getElevationValue().getValue();
                        if (value.size() == 1 || value.size() == 3) {
                            changeValue(value, value.size() - 1);
                        }
                    }
                }
            }
        }

        @Override
        public void visit(Point point) {
            changePosition(point.getPos());
        }

        @Override
        public void visit(Curve curve) {
            if (curve.getSegments() != null && curve.getSegments().isSetObjects()) {
                for (AbstractCurveSegment segment : curve.getSegments().getObjects()) {
                    if (segment instanceof LineStringSegment lineString) {
                        changePositionList(lineString.getControlPoints());
                    }
                }
            }
        }

        @Override
        public void visit(LineString lineString) {
            changePositionList(lineString.getControlPoints());
        }

        @Override
        public void visit(LinearRing linearRing) {
            changePositionList(linearRing.getControlPoints());
        }

        @Override
        public void visit(Tin tin) {
            super.visit(tin);

            if (tin.isSetControlPoints()) {
                changePositionList(tin.getControlPoints());
            }

            changeSegments(tin.getStopLines());
            changeSegments(tin.getBreakLines());
        }

        @Override
        public void visit(ImplicitGeometry implicitGeometry) {
            PointProperty referencePoint = implicitGeometry.getReferencePoint();
            if (referencePoint == null) {
                if (implicitGeometry.getTransformationMatrix() != null) {
                    Matrix matrix = implicitGeometry.getTransformationMatrix().getValue();
                    matrix.set(2, 3, matrix.get(2, 3) + correction);
                }
            } else if (referencePoint.isSetInlineObject()) {
                DirectPosition position = referencePoint.getObject().getPos();
                if (position != null && position.isSetValue()) {
                    position.setValue(position.toCoordinateList3D());
                    position.setSrsDimension(3);
                    changePosition(position);
                }
            }
        }

        @Override
        public void visit(AbstractReliefComponent reliefComponent) {
            visit((AbstractSpaceBoundary) reliefComponent);
        }

        @Override
        public void visit(RasterRelief rasterRelief) {
            unchangedContent.add(UnchangedContent.Type.RASTER, FeatureHelper.getObjectSignature(rasterRelief));
            super.visit(rasterRelief);
        }

        @Override
        public void visit(PointCloud pointCloud) {
            if (pointCloud.getPointFile() != null) {
                unchangedContent.add(UnchangedContent.Type.POINT_FILE, FeatureHelper.getObjectSignature(pointCloud));
            }

            super.visit(pointCloud);
        }

        @Override
        public void visit(GeoreferencedTexture georeferencedTexture) {
        }

        @Override
        public void visit(TextureAssociation textureAssociation) {
            TexCoordGen texCoordGen = getTexCoordGen(textureAssociation);
            if (texCoordGen != null) {
                Matrix matrix = texCoordGen.getWorldToTexture().getValue();
                for (int row = 0; row < matrix.getRows(); row++) {
                    matrix.set(row, 3, matrix.get(row, 3) - matrix.get(row, 2) * correction);
                }
            }
        }

        @Override
        public void visit(AbstractInlineOrByReferenceProperty<?> property) {
            if (property.isSetInlineObject()) {
                super.visit(property);
            }
        }

        private void changeEnvelope(Envelope envelope) {
            if (HeightExtent.has3DCorners(envelope)) {
                changeValue(envelope.getLowerCorner().getValue(), 2);
                changeValue(envelope.getUpperCorner().getValue(), 2);
            }
        }

        private void changeSegments(List<LineStringSegmentArrayProperty> properties) {
            for (LineStringSegmentArrayProperty property : properties) {
                if (property.isSetObjects()) {
                    property.getObjects().forEach(segment -> changePositionList(segment.getControlPoints()));
                }
            }
        }

        private void changePositionList(GeometricPositionList positionList) {
            if (positionList.isSetPosList()) {
                changePositionList(positionList.getPosList());
            } else if (positionList.isSetGeometricPositions()) {
                for (GeometricPosition position : positionList.getGeometricPositions()) {
                    if (position.isSetPos()) {
                        changePosition(position.getPos());
                    } else if (position.isSetPointProperty() && position.getPointProperty().isSetInlineObject()) {
                        position.getPointProperty().getObject().accept(this);
                    }
                }
            }
        }

        private void changePositionList(DirectPositionList positionList) {
            int dimension = HeightExtent.getDimension(positionList);
            if (positionList.isSetValue() && dimension > 2) {
                for (int i = 2; i < positionList.getValue().size(); i += dimension) {
                    changeValue(positionList.getValue(), i);
                }

                positionList.setSrsDimension(dimension);
            }
        }

        private void changePosition(DirectPosition position) {
            if (position != null && position.getValue().size() > 2) {
                changeValue(position.getValue(), 2);
            }
        }

        private void changeValue(List<Double> values, int index) {
            values.set(index, values.get(index) + correction);
        }
    }
}
