/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.merge;

import org.citygml4j.core.model.appearance.GeoreferencedTexture;
import org.citygml4j.core.model.appearance.ParameterizedTexture;
import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.core.model.core.ImplicitGeometry;
import org.citygml4j.core.model.dynamizer.StandardFileTimeseries;
import org.citygml4j.core.model.dynamizer.TabulatedFileTimeseries;
import org.citygml4j.core.model.pointcloud.PointCloud;
import org.citygml4j.core.visitor.ObjectWalker;
import org.citygml4j.tools.ExecutionException;
import org.citygml4j.tools.io.FileCopier;
import org.citygml4j.tools.io.FileHelper;
import org.citygml4j.tools.io.InputFile;
import org.citygml4j.tools.io.OutputFile;
import org.citygml4j.tools.logging.Logger;
import org.citygml4j.tools.util.FeatureHelper;
import org.citygml4j.xml.reader.FeatureInfo;
import org.xmlobjects.gml.model.base.AbstractGML;
import org.xmlobjects.gml.model.base.AbstractInlineOrByReferenceProperty;
import org.xmlobjects.gml.model.base.AbstractReference;
import org.xmlobjects.gml.model.base.ResolvableAssociation;
import org.xmlobjects.gml.model.feature.BoundingShape;
import org.xmlobjects.gml.model.geometry.Envelope;
import org.xmlobjects.gml.util.EnvelopeOptions;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class MergeProcessor implements AutoCloseable {
    private static final int MAX_LISTED_RESOURCES = 5;
    private static final Pattern LOCATION_PATTERN = Pattern.compile("[#:/?]");

    private final Logger log = Logger.getInstance();
    private final Path outputDir;
    private final String defaultDirPrefix;
    private final Map<Type, String> customDirs = new EnumMap<>(Type.class);
    private final Processor processor = new Processor();

    private IdMode idMode = IdMode.KEEP_ALL;
    private int buckets = 10;
    private String rootSrsName;

    private boolean shouldProcess = true;
    private Exception exception;

    public enum IdMode {
        KEEP_ALL,
        KEEP_TOPLEVEL,
        REPLACE_ALL;

        @Override
        public String toString() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private enum Type {
        TEXTURE("tex_", "_textures"),
        LIBRARY_OBJECT("lib_", "_library_objects"),
        POINT_CLOUD_FILE("pnt_", "_point_files"),
        TIMESERIES_FILE("tms_", "_timeseries");

        private final String prefix;
        private final String defaultDirSuffix;

        Type(String prefix, String defaultDirSuffix) {
            this.prefix = prefix;
            this.defaultDirSuffix = defaultDirSuffix;
        }
    }

    private MergeProcessor(Path outputFile) {
        outputDir = outputFile.getParent();
        defaultDirPrefix = FileHelper.stripFileExtension(outputFile);
    }

    public static MergeProcessor of(OutputFile outputFile) {
        return new MergeProcessor(outputFile.getFile());
    }

    public MergeProcessor withTextureDir(String textureDir) {
        return withCustomDir(Type.TEXTURE, textureDir);
    }

    public MergeProcessor withLibraryObjectDir(String libraryObjectDir) {
        return withCustomDir(Type.LIBRARY_OBJECT, libraryObjectDir);
    }

    public MergeProcessor withPointFileDir(String pointFileDir) {
        return withCustomDir(Type.POINT_CLOUD_FILE, pointFileDir);
    }

    public MergeProcessor withTimeseriesDir(String timeseriesDir) {
        return withCustomDir(Type.TIMESERIES_FILE, timeseriesDir);
    }

    private MergeProcessor withCustomDir(Type type, String customDir) {
        if (customDir != null) {
            customDirs.put(type, customDir);
        }

        return this;
    }

    public MergeProcessor withIdMode(IdMode idMode) {
        if (idMode != null) {
            this.idMode = idMode;
        }

        return this;
    }

    public MergeProcessor withBuckets(int buckets) {
        if (buckets >= 0) {
            this.buckets = buckets;
        }

        return this;
    }

    public MergeProcessor withCityModelInfo(FeatureInfo cityModelInfo) {
        if (cityModelInfo != null
                && cityModelInfo.getBoundedBy() != null
                && cityModelInfo.getBoundedBy().isSetEnvelope()) {
            rootSrsName = cityModelInfo.getBoundedBy().getEnvelope().getSrsName();
        } else {
            rootSrsName = null;
        }

        return this;
    }

    public void process(AbstractFeature feature, InputFile inputFile, Set<String> topLevelIds) throws ExecutionException {
        if (shouldProcess) {
            processor.process(feature, inputFile, topLevelIds);
        }

        if (exception != null) {
            throw new ExecutionException("Failed to process external resources.", exception);
        }
    }

    public void reset() {
        processor.reset();
    }

    @Override
    public void close() throws ExecutionException {
        try {
            processor.close();
        } catch (Exception e) {
            throw new ExecutionException("Failed to process external resources.", e);
        }
    }

    private class Processor extends ObjectWalker implements AutoCloseable {
        private final FileCopier fileCopier = new FileCopier();
        private final Map<String, String> copied = new HashMap<>();
        private final Set<String> missing = new LinkedHashSet<>();
        private final Map<String, String> idMappings = new HashMap<>();
        private final Map<Type, Long> counter = new HashMap<>();

        private InputFile inputFile;
        private Set<String> topLevelIds;

        void process(AbstractFeature feature, InputFile inputFile, Set<String> topLevelIds) {
            this.inputFile = inputFile;
            this.topLevelIds = topLevelIds != null ? topLevelIds : Set.of();
            addMissingEnvelope(feature);
            feature.accept(this);
        }

        private void addMissingEnvelope(AbstractFeature feature) {
            if (rootSrsName != null
                    && (feature.getBoundedBy() == null || !feature.getBoundedBy().isSetEnvelope())) {
                Envelope envelope = feature.computeEnvelope(EnvelopeOptions.defaults());
                if (envelope.isValid()) {
                    feature.setBoundedBy(new BoundingShape(envelope));
                }
            }
        }

        @Override
        public void visit(AbstractGML object) {
            if (idMode != IdMode.KEEP_ALL
                    && object.getId() != null
                    && !topLevelIds.contains(object.getId())) {
                object.setId(idMappings.computeIfAbsent(object.getId(), v -> FeatureHelper.createId()));
            }

            super.visit(object);
        }

        @Override
        public void visit(AbstractFeature feature) {
            if (rootSrsName != null
                    && feature.getBoundedBy() != null
                    && feature.getBoundedBy().isSetEnvelope()
                    && feature.getBoundedBy().getEnvelope().getSrsName() == null) {
                feature.getBoundedBy().getEnvelope().setSrsName(rootSrsName);
            }

            super.visit(feature);
        }

        @Override
        public void visit(AbstractInlineOrByReferenceProperty<?> property) {
            if (idMode != IdMode.KEEP_ALL && !property.isSetInlineObject()) {
                updateReference(property, property.getHref());
            }

            super.visit(property);
        }

        @Override
        public void visit(AbstractReference<?> reference) {
            if (idMode != IdMode.KEEP_ALL && reference != null) {
                updateReference(reference, reference.getHref());
            }
        }

        private void updateReference(ResolvableAssociation<?> association, String reference) {
            if (reference != null && isLocalReference(reference)) {
                String id = FeatureHelper.getIdFromReference(reference);
                if (!topLevelIds.contains(id)) {
                    association.setHref("#" + idMappings.computeIfAbsent(id, v -> FeatureHelper.createId()));
                }
            }
        }

        private boolean isLocalReference(String reference) {
            return reference.startsWith("#") || !LOCATION_PATTERN.matcher(reference).find();
        }

        @Override
        public void visit(ParameterizedTexture texture) {
            texture.setImageURI(process(texture.getImageURI(), Type.TEXTURE));
            super.visit(texture);
        }

        @Override
        public void visit(GeoreferencedTexture texture) {
            String imageURI = texture.getImageURI();
            texture.setImageURI(process(imageURI, Type.TEXTURE));
            copyWorldFile(imageURI, texture.getImageURI());
            super.visit(texture);
        }

        @Override
        public void visit(ImplicitGeometry implicitGeometry) {
            implicitGeometry.setLibraryObject(process(implicitGeometry.getLibraryObject(), Type.LIBRARY_OBJECT));
            super.visit(implicitGeometry);
        }

        @Override
        public void visit(PointCloud pointCloud) {
            pointCloud.setPointFile(process(pointCloud.getPointFile(), Type.POINT_CLOUD_FILE));
            super.visit(pointCloud);
        }

        @Override
        public void visit(StandardFileTimeseries timeseries) {
            timeseries.setFileLocation(process(timeseries.getFileLocation(), Type.TIMESERIES_FILE));
            super.visit(timeseries);
        }

        @Override
        public void visit(TabulatedFileTimeseries timeseries) {
            timeseries.setFileLocation(process(timeseries.getFileLocation(), Type.TIMESERIES_FILE));
            super.visit(timeseries);
        }

        @Override
        public void reset() {
            if (!missing.isEmpty()) {
                log.warn("Failed to find " + missing.size() + " external resource(s) of " + inputFile +
                        ". Keeping the original location: " + missing.stream()
                        .limit(MAX_LISTED_RESOURCES)
                        .collect(Collectors.joining(", ")) +
                        (missing.size() > MAX_LISTED_RESOURCES ? ", ..." : "."));
            }

            missing.clear();
            copied.clear();
            idMappings.clear();
            topLevelIds = null;
        }

        @Override
        public void close() throws Exception {
            try {
                fileCopier.close();
            } finally {
                reset();
            }
        }

        private String process(String location, Type type) {
            if (location == null || location.isEmpty() || FileHelper.isURL(location)) {
                return location;
            }

            Path source = getSourcePath(location);
            String targetURI = source != null ? copied.get(source.toString()) : null;
            if (targetURI == null) {
                if (source == null || !Files.isRegularFile(source)) {
                    missing.add(location);
                    return location;
                }

                Path target = getTargetPath(source, type);
                targetURI = outputDir.relativize(target).toString().replace("\\", "/");
                copied.put(source.toString(), targetURI);
                copy(source, target);
            }

            return targetURI;
        }

        private Path getSourcePath(String location) {
            try {
                return inputFile.getFile().resolveSibling(location.replace("\\", "/")).toAbsolutePath().normalize();
            } catch (InvalidPathException e) {
                return null;
            }
        }

        private Path getTargetPath(Path source, Type type) {
            String customDir = customDirs.get(type);
            Path resourceDir = outputDir.resolve(customDir != null ?
                    customDir :
                    defaultDirPrefix + type.defaultDirSuffix);

            if (customDir == null && source.startsWith(resourceDir)) {
                fail(new IOException("The input file " + inputFile + " uses resources from " + resourceDir +
                        ", which is overwritten by this command."));
            }

            String extension = FileHelper.getFileExtension(source);
            Path target;
            do {
                long counter = this.counter.merge(type, 1L, Long::sum);
                Path bucketDir = buckets > 0 ?
                        resourceDir.resolve(String.valueOf((counter - 1) % buckets + 1)) :
                        resourceDir;
                target = bucketDir.resolve(type.prefix + counter + (extension.isEmpty() ? "" : "." + extension));
            } while (customDir != null && Files.exists(target));

            return target;
        }

        private void copyWorldFile(String location, String targetURI) {
            Path source = location != null && !FileHelper.isURL(location) ? getSourcePath(location) : null;
            if (source != null && copied.containsKey(source.toString())) {
                for (String worldFile : FileHelper.getWorldFiles(source.getFileName().toString())) {
                    Path candidate = source.resolveSibling(worldFile);
                    if (Files.isRegularFile(candidate)) {
                        if (copied.put(candidate.toString(), "") == null) {
                            copy(candidate, outputDir.resolve(targetURI + "w").toAbsolutePath());
                        }

                        break;
                    }
                }
            }
        }

        private void copy(Path source, Path target) {
            if (shouldProcess) {
                log.debug("Copying external resource " + source + " to " + target + ".");
                try {
                    fileCopier.copy(source, target);
                } catch (Exception e) {
                    fail(e);
                }
            }
        }

        private void fail(Exception e) {
            shouldProcess = false;
            if (exception == null) {
                exception = e;
            }
        }
    }
}
