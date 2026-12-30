/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.upgrade;

import org.citygml4j.core.model.CityGMLVersion;
import org.citygml4j.core.model.appearance.Appearance;
import org.citygml4j.core.model.cityobjectgroup.CityObjectGroup;
import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.tools.ExecutionException;
import org.citygml4j.tools.command.Command;
import org.citygml4j.tools.io.InputFile;
import org.citygml4j.tools.io.OutputFile;
import org.citygml4j.tools.logging.Logger;
import org.citygml4j.tools.option.CityGMLOutputOptions;
import org.citygml4j.tools.option.InputOptions;
import org.citygml4j.tools.option.OverwriteInputOptions;
import org.citygml4j.tools.util.CommandHelper;
import org.citygml4j.tools.util.ExternalResourceCopier;
import org.citygml4j.xml.reader.ChunkOptions;
import org.citygml4j.xml.reader.CityGMLInputFactory;
import org.citygml4j.xml.reader.CityGMLReadException;
import org.citygml4j.xml.reader.CityGMLReader;
import org.citygml4j.xml.writer.CityGMLChunkWriter;
import org.citygml4j.xml.writer.CityGMLOutputFactory;
import org.citygml4j.xml.writer.CityGMLWriteException;
import picocli.CommandLine;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@CommandLine.Command(name = "upgrade",
        description = "Upgrade CityGML files to version 3.0.")
public class UpgradeCommand implements Command {
    @CommandLine.Mixin
    private InputOptions inputOptions;

    @CommandLine.Option(names = {"-l", "--use-lod4-as-lod3"},
            description = "Use LoD4 as LoD3, replacing an existing LoD3.")
    private boolean useLod4AsLod3;

    @CommandLine.Option(names = {"-r", "--map-lod0-roof-edge"},
            description = "Map LoD0 roof edges onto roof surfaces.")
    private boolean mapLod0RoofEdge;

    @CommandLine.Option(names = {"-s", "--map-lod1-surface"},
            description = "Map LoD1 multi-surfaces onto generic thematic surfaces.")
    private boolean mapLod1MultiSurfaces;

    @CommandLine.Option(names = "--no-resolve-cross-lod-references", negatable = true, defaultValue = "true",
            description = "Resolve geometry references across LoDs of the same top-level city object " +
                    "(default: ${DEFAULT-VALUE}).")
    private boolean resolveCrossLodReferences;

    @CommandLine.Option(names = "--no-resolve-geometry-references", negatable = true, defaultValue = "true",
            description = "Resolve geometry references between top-level city objects (default: ${DEFAULT-VALUE}).")
    private boolean resolveGeometryReferences;

    @CommandLine.Option(names = {"-a", "--add-object-relations"},
            description = "Add CityObjectRelation links between top-level city objects sharing a common geometry. " +
                    "Use only when resolving geometry references is enabled.")
    private boolean createCityObjectRelations;

    @CommandLine.Mixin
    private CityGMLOutputOptions outputOptions;

    @CommandLine.Mixin
    private OverwriteInputOptions overwriteOptions;

    private final Logger log = Logger.getInstance();
    private final CommandHelper helper = CommandHelper.newInstance();
    private final String suffix = "__v3";

    @Override
    public Integer call() throws ExecutionException {
        Map<InputFile, OutputFile> files = helper.getFiles(inputOptions, suffix, outputOptions, overwriteOptions);
        List<InputFile> inputFiles = new ArrayList<>(files.keySet());
        if (inputFiles.isEmpty()) {
            return CommandLine.ExitCode.OK;
        }

        CityGMLInputFactory in = helper.createCityGMLInputFactory().withChunking(ChunkOptions.defaults());
        CityGMLOutputFactory out = helper.createCityGMLOutputFactory(CityGMLVersion.v3_0);

        for (int i = 0; i < inputFiles.size(); i++) {
            InputFile inputFile = inputFiles.get(i);
            OutputFile outputFile = files.get(inputFile);

            log.info("[" + (i + 1) + "|" + inputFiles.size() + "] Processing file " + inputFile + ".");

            try (CityGMLReader reader = helper.createSkippingCityGMLReader(in, inputFile, inputOptions);
                 ExternalResourceCopier resourceCopier = ExternalResourceCopier.of(inputFile, outputFile)) {
                UpgradeProcessor processor = UpgradeProcessor.newInstance()
                        .useLod4AsLod3(useLod4AsLod3)
                        .mapLod0RoofEdge(mapLod0RoofEdge)
                        .mapLod1MultiSurfaces(mapLod1MultiSurfaces)
                        .resolveCrossLodReferences(resolveCrossLodReferences)
                        .resolveGeometryReferences(resolveGeometryReferences)
                        .createCityObjectRelations(createCityObjectRelations);

                log.debug("Reading global objects from input file.");
                processor.readGlobalObjects(inputFile, inputOptions.getEncoding(), helper.getCityGMLContext());

                if (outputFile.isTemporary()) {
                    log.debug("Writing temporary output file " + outputFile + ".");
                } else {
                    log.info("Writing output to file " + outputFile + ".");
                }

                try (CityGMLChunkWriter writer = helper.createCityGMLChunkWriter(out, outputFile, outputOptions)
                        .withCityModelInfo(helper.getFeatureInfo(reader))) {
                    log.debug("Reading city objects and upgrading them to CityGML 3.0.");
                    int featureId = 0;
                    while (reader.hasNext()) {
                        featureId++;
                        AbstractFeature feature = reader.next();
                        if (processor.upgrade(feature, featureId)) {
                            resourceCopier.process(feature);
                            writer.writeMember(feature);
                        }
                    }

                    processor.postprocess();

                    for (CityObjectGroup cityObjectGroup : processor.getCityObjectGroups()) {
                        resourceCopier.process(cityObjectGroup);
                        writer.writeMember(cityObjectGroup);
                    }

                    for (Appearance appearance : processor.getGlobalAppearances()) {
                        resourceCopier.process(appearance);
                        writer.writeMember(appearance);
                    }
                }

                printResultStatistics(processor.getResultStatistics());
                processor.getSkippedGeometryTracker().report();
            } catch (CityGMLReadException e) {
                throw new ExecutionException("Failed to read file " + inputFile + ".", e);
            } catch (CityGMLWriteException e) {
                throw new ExecutionException("Failed to write file " + outputFile + ".", e);
            }

            if (outputFile.isTemporary()) {
                helper.replaceInputFile(inputFile, outputFile);
            }
        }

        return CommandLine.ExitCode.OK;
    }

    private void printResultStatistics(UpgradeProcessor.ResultStatistics resultStatistics) {
        if (resolveGeometryReferences) {
            if (resultStatistics.getResolvedCrossTopLevelReferences() > 0) {
                log.debug("Resolved geometry references between top-level city objects: "
                        + resultStatistics.getResolvedCrossTopLevelReferences());

                if (createCityObjectRelations) {
                    log.debug("Created city object relations: " + resultStatistics.getCreatedCityObjectRelations());
                }
            } else {
                log.debug("The input file has no geometry references between top-level city objects.");
            }
        }

        if (resolveCrossLodReferences) {
            if (resultStatistics.getResolvedCrossLodReferences() > 0) {
                log.debug("Resolved cross-LoD geometry references: " + resultStatistics.getResolvedCrossLodReferences());
            } else {
                log.debug("The input file has no cross-level geometry references.");
            }
        } else if (resultStatistics.getRemovedCrossLodReferences() > 0) {
            log.debug("Removed cross-LoD geometry references: " + resultStatistics.getRemovedCrossLodReferences());
        }
    }

    @Override
    public void preprocess(CommandLine commandLine) throws Exception {
        if (createCityObjectRelations && !resolveGeometryReferences) {
            throw new CommandLine.ParameterException(commandLine,
                    "Error: --add-object-relations can only be used together with --resolve-geometry-references");
        }
    }
}
