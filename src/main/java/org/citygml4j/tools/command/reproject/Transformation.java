/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.reproject;

import org.citygml4j.tools.ExecutionException;
import org.citygml4j.tools.command.reproject.ReferenceSystem.HeightType;
import org.citygml4j.tools.logging.Logger;
import org.geotools.api.referencing.FactoryException;
import org.geotools.api.referencing.crs.CoordinateReferenceSystem;
import org.geotools.api.referencing.crs.ProjectedCRS;
import org.geotools.api.referencing.crs.SingleCRS;
import org.geotools.api.referencing.crs.VerticalCRS;
import org.geotools.api.referencing.operation.ConcatenatedOperation;
import org.geotools.api.referencing.operation.CoordinateOperation;
import org.geotools.api.referencing.operation.MathTransform;
import org.geotools.api.referencing.operation.TransformException;
import org.geotools.referencing.CRS;
import org.geotools.referencing.crs.DefaultGeographicCRS;
import org.geotools.referencing.operation.AbstractCoordinateOperation;

import java.util.Locale;
import java.util.Set;

class Transformation {
    private static final double DISTANCE = 10;
    private static final double DISTANCE_IN_DEGREES = 0.0001;

    private final Logger log = Logger.getInstance();
    private final ReferenceSystem source;
    private final ReferenceSystem target;
    private final String sourceName;
    private final String targetName;
    private final Options options;
    private MathTransform transform;
    private MathTransform heightTransform;
    private MathTransform gridTransform;
    private int gridSign;
    private double sourceUnit;
    private double targetUnit;

    record Options(boolean swapAxisOrder, boolean keepHeightValues, Double heightOffset, HeightGrid heightGrid,
                   boolean lenientTransform) {
    }

    private Transformation(ReferenceSystem source, ReferenceSystem target, String sourceName, String targetName, Options options) {
        this.source = source;
        this.target = target;
        this.sourceName = sourceName;
        this.targetName = targetName;
        this.options = options;
    }

    static Transformation of(ReferenceSystem source, ReferenceSystem target, String sourceName, String targetName, Options options) throws ExecutionException {
        Transformation transformation = new Transformation(source, target, sourceName, targetName, options);
        try {
            transformation.initialize();
        } catch (FactoryException e) {
            throw new ExecutionException("Failed to find a transformation from '" + sourceName + "' to '" +
                    targetName + "'.", e);
        }

        return transformation;
    }

    private void initialize() throws ExecutionException, FactoryException {
        boolean transformHeights = !options.keepHeightValues() && options.heightOffset() == null;
        HeightType sourceType = source.getHeightType();
        HeightType targetType = target.getHeightType();

        if (transformHeights && sourceType == HeightType.ELLIPSOIDAL && targetType == HeightType.ELLIPSOIDAL) {
            transform = createTransform(source.getCRS(), target.getCRS());
            reportUnusedHeightGrid();
            return;
        }

        CoordinateReferenceSystem sourceCRS = source.getHorizontalCRS();
        CoordinateReferenceSystem targetCRS = target.getHorizontalCRS();
        if (sourceCRS == null || targetCRS == null) {
            throw new ExecutionException("The transformation from '" + sourceName + "' to '" + targetName +
                    "' is not supported.");
        }

        if (transformHeights && targetType != HeightType.NONE) {
            if (sourceType == HeightType.NONE) {
                log.warn("Keeping the height values because '" + sourceName + "' does not define a height system.");
            } else if (sourceType == HeightType.PHYSICAL && targetType == HeightType.PHYSICAL
                    && hasSameHeightSystem(source.getVerticalCRS(), target.getVerticalCRS())) {
                heightTransform = createTransform(source.getVerticalCRS(), target.getVerticalCRS());
            } else if (options.heightGrid() != null) {
                initializeHeightGrid(sourceType, targetType);
            } else {
                throw new ExecutionException("Failed to transform height values because '" + sourceName + "' and '" +
                        targetName + "' use different height systems. Use --height-grid or --height-offset to " +
                        "convert the height values or --keep-height-values to keep them.");
            }
        }

        reportUnusedHeightGrid();
        transform = createTransform(sourceCRS, targetCRS);
    }

    private void initializeHeightGrid(HeightType sourceType, HeightType targetType) throws ExecutionException, FactoryException {
        HeightGrid grid = options.heightGrid();
        HeightGrid.Type type = sourceType == HeightType.PHYSICAL && targetType == HeightType.PHYSICAL ?
                HeightGrid.Type.VERTICAL :
                HeightGrid.Type.GEOID;

        VerticalCRS gridSource = getVerticalCRS(grid.getSourceCode());
        VerticalCRS gridTarget = getVerticalCRS(grid.getTargetCode());
        if (grid.getType() != type) {
            throw createHeightGridException();
        } else if (type == HeightGrid.Type.GEOID) {
            boolean fromEllipsoidal = sourceType == HeightType.ELLIPSOIDAL;
            gridSign = fromEllipsoidal ? -1 : 1;
            if (gridTarget == null) {
                reportUnknownHeightSystem();
            } else if (!hasSameHeightSystem(gridTarget, (fromEllipsoidal ? target : source).getVerticalCRS())) {
                throw createHeightGridException();
            }

            checkReferenceFrame(fromEllipsoidal ? source : target);
        } else if (gridSource == null || gridTarget == null) {
            gridSign = 1;
            reportUnknownHeightSystem();
        } else if (hasSameHeightSystem(gridSource, source.getVerticalCRS())
                && hasSameHeightSystem(gridTarget, target.getVerticalCRS())) {
            gridSign = 1;
        } else if (hasSameHeightSystem(gridSource, target.getVerticalCRS())
                && hasSameHeightSystem(gridTarget, source.getVerticalCRS())) {
            gridSign = -1;
        } else {
            throw createHeightGridException();
        }

        sourceUnit = source.getHeightUnit();
        targetUnit = target.getHeightUnit();
        gridTransform = CRS.findMathTransform(source.getHorizontalCRS(), DefaultGeographicCRS.WGS84, true);
        log.info("Converting height values from '" + sourceName + "' to '" + targetName + "' with the height grid " +
                grid.getFile().getFileName() + ".");
    }

    private VerticalCRS getVerticalCRS(int code) {
        try {
            return code > 0 ? ReferenceSystem.of("EPSG:" + code).getVerticalCRS() : null;
        } catch (ExecutionException e) {
            return null;
        }
    }

    private void checkReferenceFrame(ReferenceSystem ellipsoidal) {
        int code = options.heightGrid().getGeographicCode();
        try {
            String gridFrame = code > 0 ? getReferenceFrame(ReferenceSystem.of("EPSG:" + code).getHorizontalCRS()) : null;
            String frame = getReferenceFrame(ellipsoidal.getHorizontalCRS());
            if (gridFrame != null
                    && !gridFrame.equals(frame)
                    && !Set.of("ETRS89", "WGS84").containsAll(Set.of(gridFrame, frame))) {
                log.warn("The height grid refers to ellipsoidal heights in " + gridFrame + " instead of " + frame +
                        ". Height values may be shifted.");
            }
        } catch (ExecutionException e) {
            log.debug("Failed to interpret the CRS 'EPSG:" + code + "' of the height grid.");
        }
    }

    private String getReferenceFrame(SingleCRS crs) {
        String name = (crs instanceof ProjectedCRS projected ? projected.getBaseCRS() : crs).getName().getCode();
        String frame = name.split("[/(\\[_-]", 2)[0].replace(" ", "").toUpperCase(Locale.ROOT);
        return frame.matches("ITRF\\d+") ? "ITRF" : frame;
    }

    private void reportUnknownHeightSystem() {
        log.warn("Failed to check whether the height grid is valid for '" + sourceName + "' and '" + targetName + "'.");
    }

    private void reportUnusedHeightGrid() {
        if (options.heightGrid() != null && gridTransform == null) {
            log.warn("The height grid is not used for the transformation from '" + sourceName + "' to '" +
                    targetName + "'.");
        }
    }

    private ExecutionException createHeightGridException() {
        return new ExecutionException("The height grid " + options.heightGrid().getFile().getFileName() +
                " does not support the height systems of '" + sourceName + "' and '" + targetName + "'.");
    }

    private boolean hasSameHeightSystem(VerticalCRS source, VerticalCRS target) {
        return CRS.equalsIgnoreMetadata(source.getDatum(), target.getDatum());
    }

    private MathTransform createTransform(CoordinateReferenceSystem source, CoordinateReferenceSystem target) throws FactoryException {
        MathTransform transform = CRS.findMathTransform(source, target, options.lenientTransform());
        if (!transform.isIdentity()) {
            checkAccuracy(CRS.getCoordinateOperationFactory(options.lenientTransform()).createOperation(source, target));
        }

        return transform;
    }

    private void checkAccuracy(CoordinateOperation operation) {
        double accuracy = AbstractCoordinateOperation.getAccuracy(operation);
        if (accuracy >= 1 && hasDatumShift(operation)) {
            log.warn(String.format(Locale.ENGLISH, "The transformation from '%s' to '%s' is only accurate to about " +
                    "%.1f m.", sourceName, targetName, accuracy));
        }
    }

    private boolean hasDatumShift(CoordinateOperation operation) {
        if (operation instanceof ConcatenatedOperation concatenated) {
            return concatenated.getOperations().stream().anyMatch(this::hasDatumShift);
        } else if (operation instanceof org.geotools.api.referencing.operation.Transformation) {
            try {
                double[] position = new double[Math.max(operation.getMathTransform().getSourceDimensions(),
                        operation.getMathTransform().getTargetDimensions())];
                operation.getMathTransform().transform(position, 0, position, 0, 1);
                return Math.abs(position[0]) > 1e-6 || Math.abs(position[1]) > 1e-6;
            } catch (TransformException e) {
                return true;
            }
        } else {
            return false;
        }
    }

    boolean isHorizontalIdentity() {
        return transform.isIdentity() && !options.swapAxisOrder();
    }

    boolean isIdentity() {
        return isHorizontalIdentity()
                && options.heightOffset() == null
                && gridTransform == null
                && (heightTransform == null || heightTransform.isIdentity());
    }

    boolean hasProjectedSource() {
        return source.isProjected();
    }

    boolean usesHeightGrid() {
        return gridTransform != null;
    }

    boolean hasSpatialHeights() {
        return usesHeightGrid() || transform.getSourceDimensions() > 2;
    }

    void transform(double[] position) throws TransformException {
        if (options.swapAxisOrder()) {
            double x = position[0];
            position[0] = position[1];
            position[1] = x;
        }

        if (usesHeightGrid()) {
            position[2] = applyHeightGrid(position);
        } else if (!hasSpatialHeights()) {
            position[2] = transformHeight(position[2]);
        }

        if (!transform.isIdentity()) {
            transform.transform(position, 0, position, 0, 1);
        }
    }

    double transformHeight(double height) throws TransformException {
        if (options.heightOffset() != null) {
            return height + options.heightOffset();
        } else if (heightTransform != null) {
            double[] position = {height};
            heightTransform.transform(position, 0, position, 0, 1);
            return position[0];
        } else {
            return height;
        }
    }

    private double applyHeightGrid(double[] position) throws TransformException {
        double[] location = new double[2];
        gridTransform.transform(position, 0, location, 0, 1);
        double value = options.heightGrid().getValue(location[0], location[1]);
        if (Double.isNaN(value)) {
            throw new TransformException(String.format(Locale.ENGLISH, "The position %.6f, %.6f is outside of the " +
                    "height grid.", location[0], location[1]));
        }

        return (position[2] * sourceUnit + gridSign * value) / targetUnit;
    }

    double[][] getLocalAxes(double[] position) throws TransformException {
        double[][] axes = new double[3][3];
        for (int column = 0; column < 3; column++) {
            double[] lower = position.clone();
            double[] upper = position.clone();
            double distance = column == 2 || hasProjectedSource() ? DISTANCE : DISTANCE_IN_DEGREES;
            lower[column] -= distance;
            upper[column] += distance;
            transform(lower);
            transform(upper);

            for (int row = 0; row < 3; row++) {
                axes[row][column] = (row == 2) == (column == 2) ?
                        (upper[row] - lower[row]) / (2 * distance) :
                        0;
            }
        }

        return axes;
    }
}
