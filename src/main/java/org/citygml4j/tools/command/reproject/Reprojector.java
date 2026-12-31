/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.reproject;

import org.citygml4j.core.model.appearance.GeoreferencedTexture;
import org.citygml4j.core.model.appearance.TexCoordGen;
import org.citygml4j.core.model.appearance.TextureAssociation;
import org.citygml4j.core.model.construction.AbstractConstruction;
import org.citygml4j.core.model.construction.ElevationProperty;
import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.core.model.core.AbstractSpaceBoundary;
import org.citygml4j.core.model.core.ImplicitGeometry;
import org.citygml4j.core.model.core.TransformationMatrix4x4;
import org.citygml4j.core.model.pointcloud.PointCloud;
import org.citygml4j.core.model.relief.AbstractReliefComponent;
import org.citygml4j.core.visitor.ObjectWalker;
import org.citygml4j.tools.ExecutionException;
import org.citygml4j.tools.logging.Logger;
import org.citygml4j.tools.util.FeatureHelper;
import org.citygml4j.xml.reader.FeatureInfo;
import org.geotools.api.referencing.FactoryException;
import org.geotools.api.referencing.operation.TransformException;
import org.geotools.referencing.CRS;
import org.xmlobjects.gml.model.base.AbstractGML;
import org.xmlobjects.gml.model.feature.BoundingShape;
import org.xmlobjects.gml.model.geometry.*;
import org.xmlobjects.gml.model.geometry.grids.RectifiedGrid;
import org.xmlobjects.gml.model.geometry.primitives.*;
import org.xmlobjects.gml.util.matrix.Matrix;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

public class Reprojector {
    private static final int ROOT_ENVELOPE_SEGMENTS = 20;
    private static final int FEATURE_ENVELOPE_SEGMENTS = 4;
    private static final double MAX_SCALE_RATIO_IN_DEGREES = 0.001;

    private final Logger log = Logger.getInstance();
    private final Map<String, Transformation> transformations = new HashMap<>();
    private final ReprojectProcessor reprojectProcessor = new ReprojectProcessor();
    private final PostProcessor postProcessor = new PostProcessor();
    private final SrsNameProcessor srsNameProcessor = new SrsNameProcessor();
    private final UntransformedContent untransformedContent = new UntransformedContent();

    private ReferenceSystem target;
    private String targetName;
    private String sourceName;
    private boolean swapAxisOrder;
    private boolean keepHeightValues;
    private Double heightOffset;
    private HeightGrid heightGrid;
    private boolean lenientTransform;
    private String rootSrsName;
    private boolean hasRootEnvelope;
    private boolean isTransformed;

    private Reprojector() {
    }

    public static Reprojector of(String name, String targetName, boolean forceLongitudeFirst) throws ExecutionException {
        return new Reprojector().withTargetCRS(name, targetName, forceLongitudeFirst);
    }

    public ReferenceSystem getTargetCRS() {
        return target;
    }

    private Reprojector withTargetCRS(String name, String targetName, boolean forceLongitudeFirst) throws ExecutionException {
        try {
            target = ReferenceSystem.of(name, forceLongitudeFirst);
            this.targetName = targetName != null ? targetName : target.getName();
            if (this.targetName == null) {
                Integer code = CRS.lookupEpsgCode(target.getCRS(), true);
                if (code == null) {
                    throw new ExecutionException("The target CRS has no EPSG code. Use --crs-name to define the name " +
                            "of the target CRS.");
                }

                target.setCode(code);
                this.targetName = target.getName();
                if (CRS.getAxisOrder(target.getCRS()) != CRS.getAxisOrder(CRS.decode(target.toShortNotation()))) {
                    log.warn("The axis order of the target CRS differs from the definition of '" + this.targetName +
                            "'. Use --crs-name to define a different name.");
                }
            }
        } catch (FactoryException | ExecutionException e) {
            throw new ExecutionException("Failed to set the target CRS.", e);
        }

        return this;
    }

    public String getTargetName() {
        return targetName;
    }

    public Reprojector withSourceCRS(String name) throws ExecutionException {
        if (name != null) {
            sourceName = name;
            getOrCreateTransformation(name);
        }

        return this;
    }

    public Reprojector swapAxisOrder(boolean swapAxisOrder) {
        this.swapAxisOrder = swapAxisOrder;
        return this;
    }

    public Reprojector keepHeightValues(boolean keepHeightValues) {
        this.keepHeightValues = keepHeightValues;
        return this;
    }

    public Reprojector withHeightOffset(Double heightOffset) {
        this.heightOffset = heightOffset;
        return this;
    }

    public Reprojector withHeightGrid(Path file) throws ExecutionException {
        heightGrid = file != null ? HeightGrid.read(file) : null;
        return this;
    }

    public Reprojector lenientTransform(boolean lenientTransform) {
        this.lenientTransform = lenientTransform;
        return this;
    }

    public Reprojector withCityModelInfo(FeatureInfo cityModelInfo) throws ExecutionException {
        rootSrsName = null;
        hasRootEnvelope = false;
        isTransformed = false;

        if (cityModelInfo != null
                && cityModelInfo.getBoundedBy() != null
                && cityModelInfo.getBoundedBy().isSetEnvelope()) {
            Envelope envelope = cityModelInfo.getBoundedBy().getEnvelope();
            rootSrsName = envelope.getSrsName();
            if (rootSrsName != null || sourceName != null) {
                run(() -> reprojectProcessor.transformEnvelope(envelope, ROOT_ENVELOPE_SEGMENTS));
                hasRootEnvelope = true;
            } else {
                log.warn("Removing the extent of the city model because it does not define a CRS.");
                cityModelInfo.getBackingFeature().setBoundedBy(null);
            }
        }

        return this;
    }

    public void reproject(AbstractFeature feature) throws ExecutionException {
        run(() -> {
            feature.accept(reprojectProcessor);
            postProcessor.process(feature);

            if (!hasRootEnvelope && !hasEnvelope(feature)) {
                postProcessor.computeEnvelope(feature);
                if (!hasEnvelope(feature)) {
                    feature.accept(srsNameProcessor);
                }
            }
        });
    }

    public void reportUntransformedContent() {
        if (isTransformed) {
            untransformedContent.report();
        }

        untransformedContent.clear();
    }

    private void run(Runnable runnable) throws ExecutionException {
        try {
            runnable.run();
        } catch (RuntimeException e) {
            for (Throwable cause = e; cause != null; cause = cause.getCause()) {
                if (cause instanceof ReprojectException exception) {
                    throw exception.getCause();
                }
            }

            throw e;
        }
    }

    private boolean hasEnvelope(AbstractFeature feature) {
        return feature.getBoundedBy() != null && feature.getBoundedBy().isSetEnvelope();
    }

    private Transformation getOrCreateTransformation(String name) throws ExecutionException {
        Transformation transformation = transformations.get(name);
        if (transformation == null) {
            ReferenceSystem source;
            try {
                source = ReferenceSystem.of(name);
            } catch (ExecutionException e) {
                throw new ExecutionException(name.equals(sourceName) ?
                        "Failed to set the source CRS." :
                        "Failed to interpret the CRS '" + name + "' of the input file. Use --source-crs to define " +
                                "the CRS.", e);
            }

            String displayName = source.getName() != null ? name : source.getCRS().getName().getCode();
            transformation = Transformation.of(source, target, displayName, targetName,
                    new Transformation.Options(swapAxisOrder, keepHeightValues, heightOffset, heightGrid,
                            lenientTransform));
            transformations.put(name, transformation);
        }

        isTransformed |= !transformation.isHorizontalIdentity();
        return transformation;
    }

    private static class ReprojectException extends RuntimeException {
        ReprojectException(ExecutionException cause) {
            super(cause);
        }

        @Override
        public synchronized ExecutionException getCause() {
            return (ExecutionException) super.getCause();
        }
    }

    private class ReprojectProcessor extends ObjectWalker {

        @Override
        public void visit(Point point) {
            if (point.getPos() != null) {
                transformPosition(point.getPos(), point);
            }
        }

        @Override
        public void visit(Curve curve) {
            if (curve.getSegments() != null && curve.getSegments().isSetObjects()) {
                for (AbstractCurveSegment segment : curve.getSegments().getObjects()) {
                    if (segment instanceof LineStringSegment lineStringSegment) {
                        transformPositionList(lineStringSegment.getControlPoints(), curve);
                    }
                }
            }
        }

        @Override
        public void visit(LineString lineString) {
            if (lineString.isSetControlPoints()) {
                transformPositionList(lineString.getControlPoints(), lineString);
            }
        }

        @Override
        public void visit(LinearRing linearRing) {
            if (linearRing.isSetControlPoints()) {
                transformPositionList(linearRing.getControlPoints(), linearRing);
            }
        }

        @Override
        public void visit(Tin tin) {
            super.visit(tin);

            if (tin.isSetControlPoints()) {
                transformPositionList(tin.getControlPoints(), tin);
            }

            transformSegments(tin.getStopLines(), tin);
            transformSegments(tin.getBreakLines(), tin);
        }

        @Override
        public void visit(RectifiedGrid grid) {
            Point origin = grid.getOrigin() != null ? grid.getOrigin().getObject() : null;
            if (origin != null && origin.getPos() != null) {
                boolean is2D = origin.getPos().getValue().size() == 2;
                if (!getTransformation(origin.getPos(), origin).isHorizontalIdentity()) {
                    untransformedContent.add(UntransformedContent.Type.GRID, grid);
                }

                origin.accept(this);
                if (is2D) {
                    removeHeight(origin.getPos());
                }
            }
        }

        @Override
        public void visit(ImplicitGeometry implicitGeometry) {
            Matrix matrix = implicitGeometry.getTransformationMatrix() != null ?
                    implicitGeometry.getTransformationMatrix().getValue() :
                    null;

            if (implicitGeometry.getReferencePoint() == null && matrix != null) {
                implicitGeometry.setReferencePoint(new PointProperty(new Point(new DirectPosition(0, 0, 0))));
            }

            Point point = implicitGeometry.getReferencePoint() != null ?
                    implicitGeometry.getReferencePoint().getObject() :
                    null;
            if (point == null || point.getPos() == null || !point.getPos().isSetValue()) {
                return;
            }

            DirectPosition position = point.getPos();
            List<Double> coordinates = position.toCoordinateList3D();
            Transformation transformation = getTransformation(position, point);
            boolean transformMatrix = transformation.hasProjectedSource() || isInDegrees(matrix);
            if (matrix != null && (transformMatrix || coordinates.stream().allMatch(value -> value == 0))) {
                for (int i = 0; i < 3; i++) {
                    coordinates.set(i, coordinates.get(i) + matrix.get(i, 3));
                    matrix.set(i, 3, 0);
                }

                position.setValue(coordinates);
            }

            if (!transformation.isIdentity()) {
                if (transformMatrix) {
                    transformMatrix(implicitGeometry, coordinates, transformation);
                } else if (!transformation.isHorizontalIdentity()) {
                    untransformedContent.add(UntransformedContent.Type.IMPLICIT_GEOMETRY,
                            implicitGeometry.getParent(AbstractFeature.class));
                }
            }

            point.accept(this);
        }

        @Override
        public void visit(GeoreferencedTexture georeferencedTexture) {
            if (georeferencedTexture.getReferencePoint() != null
                    && georeferencedTexture.getReferencePoint().getObject() != null) {
                Point point = georeferencedTexture.getReferencePoint().getObject();
                DirectPosition position = point.getPos();
                if (position != null) {
                    if (!getTransformation(position, point).isHorizontalIdentity()) {
                        untransformedContent.add(UntransformedContent.Type.GEOREFERENCED_TEXTURE, georeferencedTexture);
                    }

                    point.accept(this);
                    removeHeight(position);
                }
            } else {
                untransformedContent.add(UntransformedContent.Type.GEOREFERENCED_TEXTURE, georeferencedTexture);
            }
        }

        @Override
        public void visit(TextureAssociation textureAssociation) {
            if (textureAssociation.getTextureParameterization() != null
                    && textureAssociation.getTextureParameterization().getObject() instanceof TexCoordGen) {
                untransformedContent.add(UntransformedContent.Type.TEXTURE_MATRIX,
                        textureAssociation.getParent(AbstractFeature.class));
            }

            super.visit(textureAssociation);
        }

        @Override
        public void visit(PointCloud pointCloud) {
            if (pointCloud.getPointFile() != null && pointCloud.getPointFileSrsName() == null) {
                untransformedContent.add(UntransformedContent.Type.POINT_FILE, pointCloud);
            }

            super.visit(pointCloud);
        }

        @Override
        public void visit(AbstractConstruction construction) {
            super.visit(construction);

            if (construction.isSetElevations()) {
                for (ElevationProperty property : construction.getElevations()) {
                    if (property.getObject() != null && property.getObject().getElevationValue() != null) {
                        transformElevation(property.getObject().getElevationValue(), construction);
                    }
                }
            }
        }

        @Override
        public void visit(AbstractReliefComponent reliefComponent) {
            visit((AbstractSpaceBoundary) reliefComponent);

            if (reliefComponent.getExtent() != null && reliefComponent.getExtent().getObject() != null) {
                Polygon extent = reliefComponent.getExtent().getObject();
                extent.accept(this);
                extent.accept(new ObjectWalker() {
                    @Override
                    public void visit(LinearRing linearRing) {
                        List<Double> coordinates = linearRing.toCoordinateList3D();
                        DirectPositionList positionList = new DirectPositionList(
                                IntStream.range(0, coordinates.size())
                                        .filter(i -> (i + 1) % 3 != 0)
                                        .mapToObj(coordinates::get)
                                        .collect(Collectors.toList()));
                        positionList.setSrsDimension(2);
                        linearRing.getControlPoints().setPosList(positionList);
                    }
                });
            }
        }

        private void transformEnvelope(Envelope envelope, int segments) {
            List<Double> coordinates = envelope.toCoordinateList3D();
            if (coordinates.size() == 6) {
                Transformation transformation = getTransformation(getSrsName(envelope));
                if (!transformation.isIdentity()) {
                    coordinates = transformExtent(coordinates, segments, transformation);
                }

                envelope.setLowerCorner(new DirectPosition(coordinates.subList(0, 3)));
                envelope.setUpperCorner(new DirectPosition(coordinates.subList(3, 6)));
                envelope.setSrsDimension(3);
            }

            envelope.setSrsName(targetName);
        }

        private List<Double> transformExtent(List<Double> corners, int segments, Transformation transformation) {
            Envelope envelope = new Envelope();
            TransformException exception = null;
            for (int x = 0; x <= segments; x++) {
                for (int y = 0; y <= segments; y++) {
                    if (transformation.usesHeightGrid() || x % segments == 0 || y % segments == 0) {
                        try {
                            for (int i = 2; i < 6; i += 3) {
                                double[] position = {
                                        corners.get(0) + x * (corners.get(3) - corners.get(0)) / segments,
                                        corners.get(1) + y * (corners.get(4) - corners.get(1)) / segments,
                                        corners.get(i)
                                };

                                transformation.transform(position);
                                envelope.include(position);
                            }
                        } catch (TransformException e) {
                            exception = e;
                        }
                    }
                }
            }

            if (exception != null && (envelope.isEmpty() || !transformation.usesHeightGrid())) {
                throw new ReprojectException(new ExecutionException("Failed to transform coordinates.", exception));
            }

            return envelope.toCoordinateList3D();
        }

        private boolean isInDegrees(Matrix matrix) {
            return matrix != null && Math.max(getScale(matrix, 0), getScale(matrix, 1)) <
                    MAX_SCALE_RATIO_IN_DEGREES * getScale(matrix, 2);
        }

        private double getScale(Matrix matrix, int row) {
            return Math.hypot(Math.hypot(matrix.get(row, 0), matrix.get(row, 1)), matrix.get(row, 2));
        }

        private void transformMatrix(ImplicitGeometry implicitGeometry, List<Double> coordinates, Transformation transformation) {
            try {
                double[][] axes = transformation.getLocalAxes(coordinates.stream()
                        .mapToDouble(Double::doubleValue)
                        .toArray());
                Matrix matrix = implicitGeometry.getTransformationMatrix() != null ?
                        implicitGeometry.getTransformationMatrix().getValue() :
                        Matrix.identity(4, 4);
                Matrix transformed = matrix.copy();
                for (int row = 0; row < 3; row++) {
                    for (int column = 0; column < 3; column++) {
                        double value = 0;
                        for (int i = 0; i < 3; i++) {
                            value += axes[row][i] * matrix.get(i, column);
                        }

                        transformed.set(row, column, value);
                    }
                }

                implicitGeometry.setTransformationMatrix(new TransformationMatrix4x4(transformed));
            } catch (TransformException e) {
                throw new ReprojectException(new ExecutionException("Failed to transform coordinates.", e));
            }
        }

        private void transformElevation(DirectPosition position, AbstractFeature parent) {
            if (position.getValue().size() == 3) {
                boolean hasSrsName = position.getSrsName() != null;
                transformPosition(position, parent);
                if (hasSrsName) {
                    position.setSrsName(targetName);
                }
            } else if (position.getValue().size() == 1 && position.getSrsName() == null) {
                String srsName = getSrsName(position);
                if (srsName != null) {
                    Transformation transformation = getTransformation(srsName);
                    if (!transformation.hasSpatialHeights()) {
                        try {
                            position.getValue().set(0, transformation.transformHeight(position.getValue().getFirst()));
                        } catch (TransformException e) {
                            throw new ReprojectException(new ExecutionException("Failed to transform coordinates.", e));
                        }
                    } else if (!transformation.isIdentity()) {
                        untransformedContent.add(UntransformedContent.Type.ELEVATION, parent);
                    }
                }
            }
        }

        private void transformSegments(List<LineStringSegmentArrayProperty> properties, Tin tin) {
            if (properties != null) {
                for (LineStringSegmentArrayProperty property : properties) {
                    if (property.isSetObjects()) {
                        property.getObjects().forEach(segment ->
                                transformPositionList(segment.getControlPoints(), tin));
                    }
                }
            }
        }

        private void transformPositionList(GeometricPositionList positionList, AbstractGML parent) {
            if (positionList.isSetPosList()) {
                transformPositionList(positionList.getPosList(), parent);
            } else if (positionList.isSetGeometricPositions()) {
                positionList.getGeometricPositions().forEach(position -> transformPosition(position, parent));
            }
        }

        private void transformPositionList(DirectPositionList positionList, AbstractGML parent) {
            positionList.setValue(transformCoordinates(positionList.toCoordinateList3D(),
                    getTransformation(positionList, parent)));
            positionList.setSrsName(null);
            positionList.setSrsDimension(3);
        }

        private void transformPosition(GeometricPosition position, AbstractGML parent) {
            if (position.isSetPos()) {
                transformPosition(position.getPos(), parent);
            } else if (position.isSetPointProperty() && position.getPointProperty().getObject() != null) {
                position.getPointProperty().getObject().accept(this);
            }
        }

        private void transformPosition(DirectPosition position, AbstractGML parent) {
            position.setValue(transformCoordinates(position.toCoordinateList3D(),
                    getTransformation(position, parent)));
            position.setSrsName(null);
            position.setSrsDimension(3);
        }

        private void removeHeight(DirectPosition position) {
            if (position.getValue().size() > 2) {
                position.setValue(new ArrayList<>(position.getValue().subList(0, 2)));
                position.setSrsDimension(2);
            }
        }

        private List<Double> transformCoordinates(List<Double> coordinates, Transformation transformation) {
            if (!transformation.isIdentity()) {
                double[] position = new double[3];
                for (int i = 0; i < coordinates.size(); i += 3) {
                    for (int j = 0; j < 3; j++) {
                        position[j] = coordinates.get(i + j);
                    }

                    transform(position, transformation);
                    for (int j = 0; j < 3; j++) {
                        coordinates.set(i + j, position[j]);
                    }
                }
            }

            return coordinates;
        }

        private void transform(double[] position, Transformation transformation) {
            try {
                transformation.transform(position);
            } catch (TransformException e) {
                throw new ReprojectException(new ExecutionException("Failed to transform coordinates.", e));
            }
        }

        private Transformation getTransformation(String srsName) {
            try {
                return getOrCreateTransformation(srsName);
            } catch (ExecutionException e) {
                throw new ReprojectException(e);
            }
        }

        private Transformation getTransformation(SRSReference reference, AbstractGML parent) {
            String srsName = getSrsName(reference);
            if (srsName == null) {
                String object = parent instanceof AbstractFeature ?
                        reference.getClass().getSimpleName() :
                        FeatureHelper.getObjectSignature(parent);
                String feature = parent instanceof AbstractFeature ?
                        FeatureHelper.getObjectSignature(parent) :
                        FeatureHelper.getObjectSignature(parent.getParent(AbstractFeature.class));

                throw new ReprojectException(new ExecutionException("Failed to find a CRS definition for " +
                        object + " of " + feature + ". Use --source-crs to define the CRS."));
            }

            return getTransformation(srsName);
        }

        private String getSrsName(SRSReference reference) {
            if (sourceName != null) {
                return sourceName;
            }

            String srsName = reference.getInheritedSRSReference().getSrsName();
            return srsName != null ? srsName : rootSrsName;
        }
    }

    private class PostProcessor extends ObjectWalker {
        private final List<AbstractFeature> features = new ArrayList<>();

        private void process(AbstractFeature feature) {
            features.clear();
            feature.accept(this);
            features.reversed().forEach(this::processEnvelope);
        }

        @Override
        public void visit(AbstractFeature feature) {
            features.add(feature);
            super.visit(feature);
        }

        private void processEnvelope(AbstractFeature feature) {
            if (hasEnvelope(feature)) {
                Envelope envelope = feature.getBoundedBy().getEnvelope();
                if (reprojectProcessor.getSrsName(envelope) != null) {
                    reprojectProcessor.transformEnvelope(envelope, FEATURE_ENVELOPE_SEGMENTS);
                } else {
                    feature.setBoundedBy(null);
                    computeEnvelope(feature);
                }
            }
        }

        @Override
        public void visit(AbstractGeometry geometry) {
            geometry.setSrsName(null);
            super.visit(geometry);
        }

        private void computeEnvelope(AbstractFeature feature) {
            Envelope envelope = feature.computeEnvelope();
            if (!envelope.isEmpty()) {
                envelope.setSrsDimension(3);
                envelope.setSrsName(targetName);
                feature.setBoundedBy(new BoundingShape(envelope));
            }
        }
    }

    private class SrsNameProcessor extends ObjectWalker {

        @Override
        public void visit(AbstractGeometry geometry) {
            if (geometry.getParent(AbstractGeometry.class) == null) {
                geometry.setSrsName(targetName);
            }

            super.visit(geometry);
        }

        @Override
        public void visit(ImplicitGeometry implicitGeometry) {
            if (implicitGeometry.getReferencePoint() != null) {
                visit(implicitGeometry.getReferencePoint());
            }
        }
    }
}
