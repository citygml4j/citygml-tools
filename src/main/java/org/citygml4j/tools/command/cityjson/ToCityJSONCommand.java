/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.cityjson;

import org.citygml4j.cityjson.adapter.appearance.serializer.AppearanceSerializer;
import org.citygml4j.cityjson.adapter.geometry.serializer.GeometrySerializer;
import org.citygml4j.cityjson.model.metadata.Metadata;
import org.citygml4j.cityjson.model.metadata.ReferenceSystem;
import org.citygml4j.cityjson.writer.AbstractCityJSONWriter;
import org.citygml4j.cityjson.writer.CityJSONOutputFactory;
import org.citygml4j.cityjson.writer.CityJSONWriteException;
import org.citygml4j.core.model.appearance.Appearance;
import org.citygml4j.core.model.cityobjectgroup.CityObjectGroup;
import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.core.visitor.ObjectWalker;
import org.citygml4j.tools.ExecutionException;
import org.citygml4j.tools.command.Command;
import org.citygml4j.tools.io.FileHelper;
import org.citygml4j.tools.io.InputFile;
import org.citygml4j.tools.io.InputFiles;
import org.citygml4j.tools.io.OutputFile;
import org.citygml4j.tools.logging.Logger;
import org.citygml4j.tools.option.CityJSONOutputOptions;
import org.citygml4j.tools.option.InputOptions;
import org.citygml4j.tools.util.CommandHelper;
import org.citygml4j.tools.util.ExternalResourceCopier;
import org.citygml4j.tools.util.GlobalObjectReader;
import org.citygml4j.tools.util.GlobalObjects;
import org.citygml4j.xml.reader.*;
import org.xmlobjects.gml.model.geometry.AbstractGeometry;
import org.xmlobjects.gml.model.geometry.Envelope;
import picocli.CommandLine;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

@CommandLine.Command(name = "to-cityjson",
        description = "Convert CityGML files into CityJSON format.")
public class ToCityJSONCommand implements Command {
    // larger values may exceed the range of integer coordinates
    private static final int MAX_VERTEX_PRECISION = 11;

    @CommandLine.Mixin
    private InputOptions inputOptions;

    @CommandLine.Option(names = {"-e", "--epsg"}, paramLabel = "<code>",
            description = "EPSG code to include as CRS in the metadata.")
    private int epsg;

    @CommandLine.Option(names = {"-c", "--compute-extent"},
            description = "Compute city model extent to include in the metadata.")
    private boolean computeExtent;

    @CommandLine.Option(names = "--vertex-precision", paramLabel = "<digits>",
            description = "Number of decimal places to keep for geometry vertices (default: ${DEFAULT-VALUE}).")
    private int vertexPrecision = GeometrySerializer.DEFAULT_VERTEX_PRECISION;

    @CommandLine.Option(names = "--height-precision", paramLabel = "<digits>",
            description = "Number of decimal places to keep for the heights of geometry vertices " +
                    "(default: same as --vertex-precision).")
    private Integer heightPrecision;

    @CommandLine.Option(names = "--template-precision", paramLabel = "<digits>",
            description = "Number of decimal places to keep for template vertices (default: ${DEFAULT-VALUE}).")
    private int templatePrecision = GeometrySerializer.DEFAULT_TEMPLATE_PRECISION;

    @CommandLine.Option(names = "--texture-vertex-precision", paramLabel = "<digits>",
            description = "Number of decimal places to keep for texture vertices (default: ${DEFAULT-VALUE}).")
    private int textureVertexPrecision = AppearanceSerializer.DEFAULT_TEXTURE_VERTEX_PRECISION;

    @CommandLine.Option(names = {"-t", "--transform-coordinates"},
            description = "Transform coordinates to integer values when exporting in CityJSON 1.0.")
    private boolean transformCoordinates;

    @CommandLine.Option(names = {"-r", "--replace-templates"},
            description = "Replace template geometries with real coordinates.")
    private boolean replaceTemplates;

    @CommandLine.Option(names = "--no-material-defaults", negatable = true, defaultValue = "true",
            description = "Use CityGML default values for material properties (default: ${DEFAULT-VALUE}).")
    private boolean useMaterialDefaults;

    @CommandLine.Option(names = "--fallback-theme", paramLabel = "<theme>",
            description = "Theme to use for materials and textures if not defined in the input files " +
                    "(default: ${DEFAULT-VALUE}).")
    private String fallbackTheme = AppearanceSerializer.FALLBACK_THEME;

    @CommandLine.Option(names = "--add-generic-attribute-types",
            description = "Add data types of generic attributes as extension property.")
    private boolean addGenericAttributeTypes;

    @CommandLine.Mixin
    private CityJSONOutputOptions outputOptions;

    private final Logger log = Logger.getInstance();
    private final CommandHelper helper = CommandHelper.newInstance();

    @Override
    public Integer call() throws ExecutionException {
        Map<InputFile, OutputFile> files = getFiles();
        List<InputFile> inputFiles = new ArrayList<>(files.keySet());
        if (inputFiles.isEmpty()) {
            return CommandLine.ExitCode.OK;
        }

        log.debug("Using CityJSON " + outputOptions.getVersion() + " for the output files.");
        if (outputOptions.isJsonLines() && addGenericAttributeTypes) {
            log.warn("The data types of generic attributes are not added because JSON lines output does not support them.");
        }

        CityGMLInputFactory in = helper.createCityGMLInputFactory().withChunking(ChunkOptions.defaults());
        CityJSONOutputFactory out = helper.createCityJSONOutputFactory(outputOptions.getVersion())
                .computeCityModelExtent(false)
                .withVertexPrecision(vertexPrecision)
                .withHeightPrecision(getHeightPrecision())
                .withTemplatePrecision(templatePrecision)
                .withTextureVertexPrecision(textureVertexPrecision)
                .applyTransformation(transformCoordinates)
                .transformTemplateGeometries(replaceTemplates)
                .useMaterialDefaults(useMaterialDefaults)
                .withFallbackTheme(fallbackTheme)
                .writeGenericAttributeTypes(addGenericAttributeTypes);

        for (int i = 0; i < inputFiles.size(); i++) {
            InputFile inputFile = inputFiles.get(i);
            OutputFile outputFile = files.get(inputFile);

            log.info("[" + (i + 1) + "|" + inputFiles.size() + "] Processing file " + inputFile + ".");

            log.debug("Reading global appearances, groups and implicit geometries from input file.");
            ReferenceSystemFinder referenceSystemFinder = new ReferenceSystemFinder();
            TemplateIdAssigner templateIdAssigner = new TemplateIdAssigner();
            ExtentBuilder extentBuilder = new ExtentBuilder();
            GlobalObjects globalObjects = GlobalObjectReader.defaults()
                    .withTemplateAppearances(true)
                    .withGlobalGeometryReferences(true)
                    .withFeatureProcessor(feature -> {
                        referenceSystemFinder.process(feature);
                        if (outputOptions.isJsonLines() && !replaceTemplates) {
                            templateIdAssigner.createIds(feature);
                        }

                        if (computeExtent) {
                            extentBuilder.add(feature);
                        }
                    })
                    .read(inputFile, inputOptions.getEncoding(), helper.getCityGMLContext());

            DroppedGeometryTracker geometryTracker = new DroppedGeometryTracker(globalObjects);

            try (CityGMLReader reader = helper.createSkippingCityGMLReader(in, inputFile, inputOptions,
                    "CityObjectGroup", "Appearance");
                 ExternalResourceCopier resourceCopier = ExternalResourceCopier.of(inputFile, outputFile)) {
                Metadata metadata = createMetadata(helper.getFeatureInfo(reader), referenceSystemFinder.srsName);
                if (computeExtent) {
                    List<Double> extent = extentBuilder.build(globalObjects.getTemplateGeometries(),
                            vertexPrecision, getHeightPrecision());
                    if (extent != null) {
                        metadata.setGeographicalExtent(extent);
                    }
                }

                log.info("Writing output to file " + outputFile + ".");

                try (AbstractCityJSONWriter<?> writer = helper.createCityJSONWriter(out, outputFile, outputOptions)
                        .withMetadata(metadata)) {
                    log.debug("Reading city objects and converting them into CityJSON " +
                            outputOptions.getVersion() + ".");
                    for (Appearance appearance : globalObjects.getAppearances()) {
                        resourceCopier.process(appearance);
                        writer.withGlobalAppearance(appearance);
                    }

                    for (CityObjectGroup group : globalObjects.getCityObjectGroups()) {
                        geometryTracker.add(group);
                        resourceCopier.process(group);
                        writer.withGlobalCityObjectGroup(group);
                    }

                    globalObjects.getTemplateGeometries().values().forEach(geometry ->
                            writer.withGlobalTemplateGeometry(geometry, Math.min(geometry.getLocalProperties()
                                    .getOrDefault(GlobalObjects.TEMPLATE_LOD, Integer.class, () -> 0), 3)));

                    while (reader.hasNext()) {
                        AbstractFeature feature = reader.next();
                        templateIdAssigner.assignIds(feature);
                        geometryTracker.add(feature);
                        resourceCopier.process(feature);
                        writer.writeCityObject(feature);
                    }
                }
            } catch (CityGMLReadException e) {
                throw new ExecutionException("Failed to read file " + inputFile + ".", e);
            } catch (CityJSONWriteException e) {
                throw new ExecutionException("Failed to write file " + outputFile + ".", e);
            }

            geometryTracker.report();
        }

        return CommandLine.ExitCode.OK;
    }

    private int getHeightPrecision() {
        return heightPrecision != null ? heightPrecision : vertexPrecision;
    }

    private Map<InputFile, OutputFile> getFiles() throws ExecutionException {
        // the filter is only applied to files found in directories or through glob patterns
        Set<Path> found = new HashSet<>();
        List<InputFile> inputFiles = helper.getInputFiles(InputFiles.of(inputOptions.getFile())
                .withFilter(path -> {
                    found.add(path);
                    return true;
                }));

        Map<InputFile, OutputFile> files = new LinkedHashMap<>();
        Set<Path> outputPaths = new HashSet<>();
        for (InputFile inputFile : inputFiles) {
            OutputFile outputFile = OutputFile.of(helper.getOutputDirectory(inputFile, outputOptions)
                    .resolve(FileHelper.replaceFileExtension(inputFile.getFile(),
                            outputOptions.isJsonLines() ? "jsonl" : "json")));
            files.put(inputFile, outputFile);
            outputPaths.add(getRealPath(outputFile.getFile()));
        }

        for (InputFile inputFile : inputFiles) {
            if (outputPaths.contains(getRealPath(inputFile.getFile()))) {
                if (found.isEmpty()) {
                    throw new ExecutionException("The input file " + inputFile + " must not be used as output file.");
                }

                log.warn("Skipping input file " + inputFile + " because it is also an output file.");
                files.remove(inputFile);
            }
        }

        if (files.isEmpty() && !inputFiles.isEmpty()) {
            throw new ExecutionException("All input files found are also output files.");
        }

        Map<Path, InputFile> sources = new HashMap<>();
        for (Map.Entry<InputFile, OutputFile> entry : files.entrySet()) {
            InputFile other = sources.putIfAbsent(getRealPath(entry.getValue().getFile()), entry.getKey());
            if (other != null) {
                throw new ExecutionException("The input files " + other + " and " + entry.getKey() +
                        " must not use the same output file " + entry.getValue() + ".");
            }
        }

        return files;
    }

    private Path getRealPath(Path file) {
        try {
            return Files.exists(file) ? file.toRealPath() : file;
        } catch (IOException e) {
            return file;
        }
    }

    private Metadata createMetadata(FeatureInfo info, String srsName) {
        Metadata metadata = new Metadata();
        if (info != null) {
            if (info.getId() != null) {
                metadata.setIdentifier(info.getId());
            }

            if (info.getDescription() != null) {
                metadata.setTitle(info.getDescription().getValue());
            }

            if (info.getBoundedBy() != null
                    && info.getBoundedBy().getEnvelope() != null) {
                Envelope envelope = info.getBoundedBy().getEnvelope();
                metadata.setGeographicalExtent(envelope);
                if (envelope.getSrsName() != null) {
                    srsName = envelope.getSrsName();
                }
            }
        }

        if (epsg > 0) {
            metadata.setReferenceSystem(epsg);
        } else if (srsName != null) {
            metadata.setReferenceSystem(ReferenceSystem.parse(srsName));
            if (metadata.getReferenceSystem() == null) {
                log.warn("The CRS '" + srsName + "' cannot be converted to CityJSON. " +
                        "Use the --epsg option to define the CRS.");
            }
        }

        return metadata;
    }

    @Override
    public void preprocess(CommandLine commandLine) {
        checkPrecision("--vertex-precision", vertexPrecision, MAX_VERTEX_PRECISION, commandLine);
        checkPrecision("--height-precision", getHeightPrecision(), MAX_VERTEX_PRECISION, commandLine);
        checkPrecision("--template-precision", templatePrecision, MAX_VERTEX_PRECISION, commandLine);
        checkPrecision("--texture-vertex-precision", textureVertexPrecision, Integer.MAX_VALUE, commandLine);
    }

    private void checkPrecision(String option, int precision, int maximum, CommandLine commandLine) {
        if (precision < 0) {
            throw new CommandLine.ParameterException(commandLine,
                    "Error: The value of " + option + " must be a non-negative integer but was '" + precision + "'");
        } else if (precision > maximum) {
            throw new CommandLine.ParameterException(commandLine,
                    "Error: The value of " + option + " must not exceed " + maximum + " but was '" + precision + "'");
        }
    }

    private static class ReferenceSystemFinder extends ObjectWalker {
        private String srsName;

        void process(AbstractFeature feature) {
            if (srsName == null) {
                feature.accept(this);
            }
        }

        @Override
        public void visit(AbstractFeature feature) {
            if (feature.getBoundedBy() != null && feature.getBoundedBy().getEnvelope() != null) {
                setSrsName(feature.getBoundedBy().getEnvelope().getSrsName());
            }

            super.visit(feature);
        }

        @Override
        public void visit(AbstractGeometry geometry) {
            setSrsName(geometry.getSrsName());
            super.visit(geometry);
        }

        private void setSrsName(String srsName) {
            if (this.srsName == null) {
                this.srsName = srsName;
            }
        }
    }
}
