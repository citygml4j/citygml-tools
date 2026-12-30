/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.reproject;

import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.tools.CityGMLTools;
import org.citygml4j.tools.ExecutionException;
import org.citygml4j.tools.command.Command;
import org.citygml4j.tools.io.InputFile;
import org.citygml4j.tools.io.OutputFile;
import org.citygml4j.tools.logging.LogLevel;
import org.citygml4j.tools.logging.Logger;
import org.citygml4j.tools.option.CityGMLOutputOptions;
import org.citygml4j.tools.option.CityGMLOutputVersion;
import org.citygml4j.tools.option.InputOptions;
import org.citygml4j.tools.option.OverwriteInputOptions;
import org.citygml4j.tools.util.CommandHelper;
import org.citygml4j.tools.util.ExternalResourceCopier;
import org.citygml4j.tools.util.SkippedLod4Tracker;
import org.citygml4j.xml.reader.*;
import org.citygml4j.xml.writer.CityGMLChunkWriter;
import org.citygml4j.xml.writer.CityGMLOutputFactory;
import org.citygml4j.xml.writer.CityGMLWriteException;
import picocli.CommandLine;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

@CommandLine.Command(name = "reproject",
        description = "Reproject city objects to a new coordinate reference system.")
public class ReprojectCommand implements Command {
    @CommandLine.Mixin
    private InputOptions inputOptions;

    @CommandLine.Option(names = {"-t", "--target-crs"}, paramLabel = "<crs>", required = true,
            description = "Target CRS as EPSG code, or in OGC URL, OGC URN, or OGC Well-Known Text (WKT) format.")
    private String targetCRS;

    @CommandLine.Option(names = {"-c", "--crs-name"}, paramLabel = "<name>",
            description = "Name of the target CRS to use in the output files.")
    private String targetName;

    @CommandLine.Option(names = {"-f", "--force-lon-lat"},
            description = "Force target CRS axis order to longitude, latitude.")
    private boolean forceLongitudeFirst;

    @CommandLine.Option(names = {"-s", "--source-crs"}, paramLabel = "<crs>",
            description = "Source CRS as EPSG code, or in OGC URL, OGC URN, or OGC Well-Known Text (WKT) format. " +
                    "Overrides any reference systems in the input files.")
    private String sourceCRS;

    @CommandLine.Option(names = "--swap-axis-order",
            description = "Swap X and Y axes for all input geometries before reprojection.")
    private boolean swapAxisOrder;

    @CommandLine.Option(names = "--keep-height-values",
            description = "Do not transform height values.")
    private boolean keepHeightValues;

    @CommandLine.Option(names = "--height-offset", paramLabel = "<double>",
            description = "Offset to add to height values instead of transforming them.")
    private Double heightOffset;

    @CommandLine.Option(names = "--height-grid", paramLabel = "<file>",
            description = "Grid file for converting height values between different height systems as GeoTIFF in " +
                    "PROJ format. The grid de_bkg_gcg2016.tif for DHHN2016 heights is included.")
    private Path heightGrid;

    @CommandLine.Option(names = "--lenient-transform",
            description = "Allow transformation even without datum shift information.")
    private boolean lenientTransform;

    @CommandLine.Mixin
    private CityGMLOutputOptions outputOptions;

    @CommandLine.Mixin
    OverwriteInputOptions overwriteOptions;

    @CommandLine.Mixin
    private CityGMLOutputVersion version;

    private final Logger log = Logger.getInstance();
    private final CommandHelper helper = CommandHelper.newInstance();
    private final String suffix = "__reprojected";

    @Override
    public Integer call() throws ExecutionException {
        Map<InputFile, OutputFile> files = helper.getFiles(inputOptions, suffix, outputOptions, overwriteOptions);
        List<InputFile> inputFiles = new ArrayList<>(files.keySet());
        if (inputFiles.isEmpty()) {
            return CommandLine.ExitCode.OK;
        }

        CityGMLInputFactory in = helper.createCityGMLInputFactory().withChunking(ChunkOptions.defaults());
        CityGMLOutputFactory out = helper.createCityGMLOutputFactory(version.getVersion());

        Reprojector reprojector = Reprojector.of(targetCRS, targetName, forceLongitudeFirst)
                .swapAxisOrder(swapAxisOrder)
                .keepHeightValues(keepHeightValues)
                .withHeightOffset(heightOffset)
                .withHeightGrid(heightGrid != null ? getHeightGrid() : null)
                .lenientTransform(lenientTransform)
                .withSourceCRS(sourceCRS);

        log.debug("Using the following target CRS definition:");
        log.log(LogLevel.DEBUG, reprojector.getTargetCRS().getCRS().toString());

        for (int i = 0; i < inputFiles.size(); i++) {
            InputFile inputFile = inputFiles.get(i);
            OutputFile outputFile = files.get(inputFile);

            log.info("[" + (i + 1) + "|" + inputFiles.size() + "] Processing file " + inputFile + ".");

            SkippedLod4Tracker lod4Tracker = new SkippedLod4Tracker(out);

            try (CityGMLReader reader = helper.createCityGMLReader(in, inputFile, inputOptions);
                 ExternalResourceCopier resourceCopier = ExternalResourceCopier.of(inputFile, outputFile)) {
                FeatureInfo cityModelInfo = helper.getFeatureInfo(reader);
                reprojector.withCityModelInfo(cityModelInfo);

                if (!version.isSetVersion()) {
                    helper.setCityGMLVersion(reader, out);
                }

                if (outputFile.isTemporary()) {
                    log.debug("Writing temporary output file " + outputFile + ".");
                } else {
                    log.info("Writing output to file " + outputFile + ".");
                }

                try (CityGMLChunkWriter writer = helper.createCityGMLChunkWriter(out, outputFile, outputOptions)
                        .withCityModelInfo(cityModelInfo)) {
                    log.debug("Reading city objects and transforming coordinates to " + reprojector.getTargetName() + ".");
                    while (reader.hasNext()) {
                        AbstractFeature feature = reader.next();
                        reprojector.reproject(feature);
                        lod4Tracker.add(feature);
                        resourceCopier.process(feature);
                        writer.writeMember(feature);
                    }
                }

                reprojector.reportUntransformedContent();
            } catch (CityGMLReadException e) {
                throw new ExecutionException("Failed to read file " + inputFile + ".", e);
            } catch (CityGMLWriteException e) {
                throw new ExecutionException("Failed to write file " + outputFile + ".", e);
            }

            lod4Tracker.report();

            if (outputFile.isTemporary()) {
                helper.replaceInputFile(inputFile, outputFile);
            }
        }

        return CommandLine.ExitCode.OK;
    }

    private Path getHeightGrid() {
        Path file = CityGMLTools.WORKING_DIR.resolve(heightGrid);
        if (!Files.exists(file)) {
            for (String directory : List.of("grids", "resources/grids")) {
                Path includedFile = CityGMLTools.APP_HOME.resolve(directory).resolve(heightGrid);
                if (Files.exists(includedFile)) {
                    return includedFile;
                }
            }
        }

        return file;
    }

    @Override
    public void preprocess(CommandLine commandLine) {
        if (Stream.of(keepHeightValues, heightOffset != null, heightGrid != null).filter(v -> v).count() > 1) {
            throw new CommandLine.ParameterException(commandLine,
                    "Error: --keep-height-values, --height-offset and --height-grid are mutually exclusive " +
                            "(specify only one)");
        }
    }
}
