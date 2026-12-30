/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.merge;

import org.citygml4j.core.model.CityGMLVersion;
import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.core.model.core.CityModel;
import org.citygml4j.tools.CityGMLTools;
import org.citygml4j.tools.ExecutionException;
import org.citygml4j.tools.command.Command;
import org.citygml4j.tools.io.InputFile;
import org.citygml4j.tools.io.InputFiles;
import org.citygml4j.tools.io.OutputFile;
import org.citygml4j.tools.logging.Logger;
import org.citygml4j.tools.option.CityGMLOutputVersion;
import org.citygml4j.tools.util.CommandHelper;
import org.citygml4j.tools.util.SkippedLod4Tracker;
import org.citygml4j.xml.reader.*;
import org.citygml4j.xml.writer.CityGMLChunkWriter;
import org.citygml4j.xml.writer.CityGMLOutputFactory;
import org.citygml4j.xml.writer.CityGMLWriteException;
import org.xmlobjects.gml.model.feature.BoundingShape;
import org.xmlobjects.gml.model.geometry.Envelope;
import org.xmlobjects.gml.util.EnvelopeOptions;
import picocli.CommandLine;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;

@CommandLine.Command(name = "merge",
        description = "Merge multiple CityGML files into a single file.")
public class MergeCommand implements Command {
    @CommandLine.Parameters(paramLabel = "<file>", arity = "1",
            description = "Input files or directories to process (glob patterns supported).")
    private List<String> files;

    @CommandLine.Option(names = "--input-encoding", paramLabel = "<encoding>",
            description = "Encoding of input files.")
    private String inputEncoding;

    @CommandLine.Option(names = {"-o", "--output"}, paramLabel = "<file>", required = true,
            description = "Name of the output file.")
    private Path file;

    @CommandLine.Option(names = "--output-encoding", paramLabel = "<encoding>", defaultValue = "UTF-8",
            description = "Encoding to use for output file (default: ${DEFAULT-VALUE}).")
    private String outputEncoding;

    @CommandLine.Option(names = {"-c", "--compute-extent"},
            description = "Compute the extent over all input files.")
    private boolean computeExtent;

    @CommandLine.Option(names = {"-i", "--id-mode"}, defaultValue = "keep_all",
            description = "Mode for handling gml:ids: ${COMPLETION-CANDIDATES} (default: ${DEFAULT-VALUE}).")
    private MergeProcessor.IdMode idMode;

    @CommandLine.Mixin
    private CityGMLOutputVersion version;

    @CommandLine.Option(names = {"-t", "--textures"}, paramLabel = "<dir>",
            description = "Relative directory to store texture files " +
                    "(default: <output file name>_textures).")
    private String textureDir;

    @CommandLine.Option(names = {"-l", "--library-objects"}, paramLabel = "<dir>",
            description = "Relative directory to store library objects " +
                    "(default: <output file name>_library_objects).")
    private String libraryObjectDir;

    @CommandLine.Option(names = {"-p", "--point-files"}, paramLabel = "<dir>",
            description = "Relative directory to store point cloud files " +
                    "(default: <output file name>_point_files).")
    private String pointFileDir;

    @CommandLine.Option(names = {"-s", "--timeseries"}, paramLabel = "<dir>",
            description = "Relative directory to store timeseries files " +
                    "(default: <output file name>_timeseries).")
    private String timeseriesDir;

    @CommandLine.Option(names = {"-b", "--buckets"}, paramLabel = "<number>",
            description = "Number of subdirectories to create within the resource directories " +
                    "(default: ${DEFAULT-VALUE}).")
    private int buckets = 10;

    @CommandLine.Option(names = "--no-pretty-print", negatable = true, defaultValue = "true",
            description = "Format and indent output files (default: ${DEFAULT-VALUE}).")
    private boolean prettyPrint;

    private final Logger log = Logger.getInstance();
    private final CommandHelper helper = CommandHelper.newInstance();

    @Override
    public Integer call() throws ExecutionException {
        OutputFile outputFile = OutputFile.of(CityGMLTools.WORKING_DIR.resolve(file));
        List<InputFile> inputFiles = getInputFiles(outputFile);
        if (inputFiles.isEmpty()) {
            return CommandLine.ExitCode.OK;
        }

        helper.getOrCreateOutputDirectory(outputFile.getFile().getParent());
        log.info("Writing output to file " + outputFile + ".");

        CityGMLInputFactory in = helper.createCityGMLInputFactory().withChunking(ChunkOptions.defaults());
        Metadata metadata = processMetadata(inputFiles, in);
        CityGMLOutputFactory out = helper.createCityGMLOutputFactory(metadata.version());

        SkippedLod4Tracker lod4Tracker = new SkippedLod4Tracker(out);

        try (CityGMLChunkWriter writer = helper.createCityGMLChunkWriter(out, outputFile, outputEncoding, prettyPrint)
                .withCityModelInfo(metadata.cityModel());
             MergeProcessor processor = MergeProcessor.of(outputFile)
                     .withTextureDir(textureDir)
                     .withLibraryObjectDir(libraryObjectDir)
                     .withPointFileDir(pointFileDir)
                     .withTimeseriesDir(timeseriesDir)
                     .withIdMode(idMode)
                     .withBuckets(buckets)) {
            for (int i = 0; i < inputFiles.size(); i++) {
                InputFile inputFile = inputFiles.get(i);
                log.info("[" + (i + 1) + "|" + inputFiles.size() + "] Merging file " + inputFile + ".");

                try (CityGMLReader reader = helper.createCityGMLReader(in, inputFile, inputEncoding)) {
                    Set<String> topLevelIds = metadata.topLevelIds().getOrDefault(inputFile.toString(), Set.of());
                    if (metadata.cityModel().getBoundedBy() == null) {
                        processor.withCityModelInfo(helper.getFeatureInfo(reader));
                    }

                    while (reader.hasNext()) {
                        AbstractFeature feature = reader.next();
                        processor.process(feature, inputFile, topLevelIds);
                        lod4Tracker.add(feature);
                        writer.writeMember(feature);
                    }
                } catch (CityGMLReadException e) {
                    throw new ExecutionException("Failed to read file " + inputFile + ".", e);
                } finally {
                    processor.reset();
                }
            }
        } catch (CityGMLWriteException e) {
            throw new ExecutionException("Failed to write file " + outputFile + ".", e);
        }

        lod4Tracker.report();
        return CommandLine.ExitCode.OK;
    }

    private List<InputFile> getInputFiles(OutputFile outputFile) throws ExecutionException {
        List<Path> skipped = new ArrayList<>();
        List<InputFile> candidates = helper.getInputFiles(InputFiles.of(files)
                .withFilter(path -> {
                    if (isSameFile(path, outputFile.getFile())) {
                        log.warn("Skipping input file " + path + " because it is the output file.");
                        skipped.add(path);
                        return false;
                    } else {
                        return true;
                    }
                }));

        Map<Path, InputFile> inputFiles = new LinkedHashMap<>();
        for (InputFile candidate : candidates) {
            if (isSameFile(candidate.getFile(), outputFile.getFile())) {
                throw new ExecutionException("The output file " + outputFile + " must not be used as input file.");
            } else if (inputFiles.putIfAbsent(candidate.getFile(), candidate) != null) {
                log.info("Merging input file " + candidate + " only once although it was found multiple times.");
            }
        }

        if (inputFiles.isEmpty() && !skipped.isEmpty()) {
            throw new ExecutionException("The output file " + outputFile + " is the only input file found.");
        }

        return new ArrayList<>(inputFiles.values());
    }

    private boolean isSameFile(Path file, Path other) {
        try {
            return Files.exists(other) && Files.isSameFile(file, other);
        } catch (IOException e) {
            return file.equals(other);
        }
    }

    private record Metadata(CityGMLVersion version, CityModel cityModel, Map<String, Set<String>> topLevelIds) {
    }

    private Metadata processMetadata(List<InputFile> inputFiles, CityGMLInputFactory in) throws ExecutionException {
        CityModel cityModel = new CityModel();
        CityGMLVersion outputVersion = version.getVersion();
        Map<String, Set<String>> topLevelIds = new HashMap<>();

        log.debug("Reading metadata from input files.");
        Set<CityGMLVersion> versions = new HashSet<>();
        Envelope extent = new Envelope();
        Set<String> srsNames = new HashSet<>();
        boolean allHaveRootExtent = true;

        for (InputFile inputFile : inputFiles) {
            try (CityGMLReader reader = helper.createSkippingCityGMLReader(in, inputFile, inputEncoding, "Appearance")) {
                if (!version.isSetVersion()) {
                    CityGMLVersion version = helper.getCityGMLVersion(reader);
                    if (version != null) {
                        versions.add(version);
                    }
                }

                boolean hasRootExtent = false;
                FeatureInfo featureInfo = helper.getFeatureInfo(reader);
                if (featureInfo != null
                        && featureInfo.getBoundedBy() != null
                        && featureInfo.getBoundedBy().isSetEnvelope()) {
                    Envelope envelope = featureInfo.getBoundedBy().getEnvelope();
                    if (envelope.isValid()) {
                        extent.include(envelope);
                        hasRootExtent = true;
                    }

                    if (envelope.getSrsName() != null) {
                        srsNames.add(envelope.getSrsName());
                    } else {
                        allHaveRootExtent = false;
                    }
                }

                allHaveRootExtent &= hasRootExtent;
                boolean computeFromFeatures = computeExtent && !hasRootExtent;

                if (idMode == MergeProcessor.IdMode.KEEP_TOPLEVEL || computeFromFeatures) {
                    Set<String> ids = topLevelIds.computeIfAbsent(inputFile.toString(), v -> new HashSet<>());
                    while (reader.hasNext()) {
                        AbstractFeature feature = reader.next();
                        if (computeFromFeatures) {
                            Envelope envelope = feature.computeEnvelope(EnvelopeOptions.defaults());
                            extent.include(envelope);
                            if (envelope.getSrsName() != null) {
                                srsNames.add(envelope.getSrsName());
                            }
                        }

                        if (idMode == MergeProcessor.IdMode.KEEP_TOPLEVEL && feature.getId() != null) {
                            ids.add(feature.getId());
                        }
                    }
                }
            } catch (CityGMLReadException e) {
                throw new ExecutionException("Failed to read file " + inputFile + ".", e);
            }
        }

        if (!version.isSetVersion()) {
            if (versions.size() == 1) {
                outputVersion = versions.iterator().next();
                log.debug("Using CityGML " + outputVersion + " for the output file.");
            } else {
                String message = versions.isEmpty() ?
                        "Failed to detect CityGML version from input files." :
                        "The input files use multiple CityGML versions: " + versions.stream()
                                .map(CityGMLVersion::toString)
                                .sorted()
                                .collect(Collectors.joining(", ")) + ".";

                log.warn(message + " Using CityGML " + outputVersion + " for the output file.");
            }
        }

        if (srsNames.size() > 1) {
            if (computeExtent) {
                log.warn("Skipping the extent because the input files use multiple CRS names: '" +
                        String.join("', '", srsNames) + "'.");
            }
        } else if ((computeExtent || allHaveRootExtent) && extent.isValid()) {
            extent.setSrsDimension(extent.getDimension());
            srsNames.stream().findFirst().ifPresent(extent::setSrsName);
            cityModel.setBoundedBy(new BoundingShape(extent));
        }

        return new Metadata(outputVersion, cityModel, topLevelIds);
    }

    @Override
    public void preprocess(CommandLine commandLine) throws Exception {
        if (buckets < 0) {
            throw new CommandLine.ParameterException(commandLine,
                    "Error: The number of buckets must be a non-negative integer but was '" + buckets + "'");
        }
    }
}
