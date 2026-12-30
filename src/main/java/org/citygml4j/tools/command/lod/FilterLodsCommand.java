/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.lod;

import org.citygml4j.core.model.CityGMLVersion;
import org.citygml4j.core.model.appearance.Appearance;
import org.citygml4j.core.model.cityobjectgroup.CityObjectGroup;
import org.citygml4j.core.model.common.GeometryInfo;
import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.core.model.deprecated.DeprecatedProperties;
import org.citygml4j.core.util.reference.DefaultReferenceResolver;
import org.citygml4j.core.util.reference.ResolveMode;
import org.citygml4j.tools.ExecutionException;
import org.citygml4j.tools.command.Command;
import org.citygml4j.tools.io.InputFile;
import org.citygml4j.tools.io.OutputFile;
import org.citygml4j.tools.logging.Logger;
import org.citygml4j.tools.option.CityGMLOutputOptions;
import org.citygml4j.tools.option.CityGMLOutputVersion;
import org.citygml4j.tools.option.InputOptions;
import org.citygml4j.tools.option.OverwriteInputOptions;
import org.citygml4j.tools.util.*;
import org.citygml4j.xml.reader.ChunkOptions;
import org.citygml4j.xml.reader.CityGMLInputFactory;
import org.citygml4j.xml.reader.CityGMLReadException;
import org.citygml4j.xml.reader.CityGMLReader;
import org.citygml4j.xml.writer.CityGMLChunkWriter;
import org.citygml4j.xml.writer.CityGMLOutputFactory;
import org.citygml4j.xml.writer.CityGMLWriteException;
import org.xmlobjects.gml.model.base.AbstractProperty;
import org.xmlobjects.gml.util.reference.ReferenceResolver;
import picocli.CommandLine;

import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

@CommandLine.Command(name = "filter-lods",
        description = "Filter LoD representations of city objects.")
public class FilterLodsCommand implements Command {
    @CommandLine.Mixin
    private InputOptions inputOptions;

    @CommandLine.Option(names = {"-l", "--lod"}, split = ",", paramLabel = "<0..4>",
            description = "LoD levels to filter. Optional for the modes minimum and maximum, which use all " +
                    "LoD levels by default.")
    private int[] lods;

    @CommandLine.Option(names = {"-m", "--mode"}, defaultValue = "keep",
            description = "LoD filter mode: ${COMPLETION-CANDIDATES} (default: ${DEFAULT-VALUE}). The " +
                    "minimum and maximum LoD is determined per top-level city object.")
    private LodFilter.Mode mode;

    @CommandLine.Option(names = {"-k", "--keep-empty-objects"},
            description = "Keep city objects even if all their LoD representations have been removed.")
    private boolean keepEmptyObjects;

    @CommandLine.Option(names = "--no-update-extents", negatable = true, defaultValue = "true",
            description = "Update the extents of city objects after removing LoDs (default: ${DEFAULT-VALUE}).")
    private boolean updateExtents;

    @CommandLine.Mixin
    private CityGMLOutputOptions outputOptions;

    @CommandLine.Mixin
    private OverwriteInputOptions overwriteOptions;

    @CommandLine.Mixin
    private CityGMLOutputVersion version;

    private final Logger log = Logger.getInstance();
    private final CommandHelper helper = CommandHelper.newInstance();
    private final String suffix = "__filtered_lods";

    @Override
    public Integer call() throws ExecutionException {
        List<InputFile> inputFiles = helper.getInputFiles(inputOptions, suffix);
        if (inputFiles.isEmpty()) {
            return CommandLine.ExitCode.OK;
        }

        CityGMLInputFactory in = helper.createCityGMLInputFactory().withChunking(ChunkOptions.defaults());
        CityGMLOutputFactory out = helper.createCityGMLOutputFactory(version.getVersion());
        ReferenceResolver referenceResolver = DefaultReferenceResolver.newInstance()
                .withResolveMode(ResolveMode.GEOMETRIES_ONLY);

        for (int i = 0; i < inputFiles.size(); i++) {
            InputFile inputFile = inputFiles.get(i);
            OutputFile outputFile = helper.getOutputFile(inputFile, suffix, outputOptions, overwriteOptions);

            log.info("[" + (i + 1) + "|" + inputFiles.size() + "] Processing file " + inputFile + ".");

            log.debug("Reading global appearances, groups and implicit geometries from input file.");
            GlobalObjects globalObjects = GlobalObjectReader.defaults()
                    .withGlobalGeometryReferences(true)
                    .read(inputFile, inputOptions.getEncoding(), helper.getCityGMLContext());

            LodFilter lodFilter = LodFilter.of(lods)
                    .withMode(mode)
                    .withGlobalAppearances(globalObjects.getAppearances())
                    .withCityObjectGroups(globalObjects.getCityObjectGroups())
                    .withTemplateAssigner(TemplateAssigner.of(globalObjects))
                    .updateExtents(updateExtents)
                    .filterRasterReliefs(true)
                    .withFeatureMode(keepEmptyObjects ?
                            LodFilter.FeatureMode.KEEP_EMPTY_FEATURES :
                            LodFilter.FeatureMode.DELETE_EMPTY_FEATURES);

            RemovedReferenceTracker referenceTracker = new RemovedReferenceTracker(
                    globalObjects.getGlobalGeometryReferences());
            int skippedLod4Geometries = 0;
            boolean isEmpty = true;

            try (CityGMLReader reader = helper.createSkippingCityGMLReader(in, inputFile, inputOptions,
                    "CityObjectGroup", "Appearance");
                 ExternalResourceCopier resourceCopier = ExternalResourceCopier.of(inputFile, outputFile)) {
                if (!version.isSetVersion()) {
                    helper.setCityGMLVersion(reader, out);
                }

                if (outputFile.isTemporary()) {
                    log.debug("Writing temporary output file " + outputFile + ".");
                } else {
                    log.info("Writing output to file " + outputFile + ".");
                }

                try (CityGMLChunkWriter writer = helper.createCityGMLChunkWriter(out, outputFile, outputOptions)
                        .withCityModelInfo(helper.getFeatureInfo(reader))) {
                    log.debug("Reading city objects and filtering LoD representations.");
                    boolean skipsLod4 = out.getVersion() == CityGMLVersion.v3_0;
                    while (reader.hasNext()) {
                        AbstractFeature feature = reader.next();
                        referenceResolver.resolveReferences(feature);
                        referenceTracker.addInput(feature);
                        if (lodFilter.filter(feature)) {
                            if (skipsLod4) {
                                skippedLod4Geometries += countLod4Geometries(feature);
                            }

                            referenceTracker.addOutput(feature);
                            resourceCopier.process(feature);
                            writer.writeMember(feature);
                            isEmpty = false;
                        }
                    }

                    globalObjects.getCityObjectGroups().forEach(referenceTracker::addInput);
                    lodFilter.postprocess();

                    for (CityObjectGroup group : globalObjects.getCityObjectGroups()) {
                        referenceTracker.addOutput(group);
                        resourceCopier.process(group);
                        writer.writeMember(group);
                        isEmpty = false;
                    }

                    for (Appearance appearance : globalObjects.getAppearances()) {
                        resourceCopier.process(appearance);
                        writer.writeMember(appearance);
                    }
                }
            } catch (CityGMLReadException e) {
                throw new ExecutionException("Failed to read file " + inputFile + ".", e);
            } catch (CityGMLWriteException e) {
                throw new ExecutionException("Failed to write file " + outputFile + ".", e);
            }

            if (isEmpty) {
                log.info("No city objects remain after filtering the LoD representations.");
            }

            if (skippedLod4Geometries > 0) {
                log.warn("Skipped " + skippedLod4Geometries + " LoD4 geometry object(s) because CityGML 3.0 does " +
                        "not support LoD4. Use the upgrade command with --use-lod4-as-lod3 to keep them as LoD3.");
            }

            Set<String> removedReferences = referenceTracker.getRemovedReferences();
            if (!removedReferences.isEmpty()) {
                log.warn("The output contains unresolvable references to " + removedReferences.size() +
                        " removed geometry object(s) of other top-level city objects.");
                removedReferences.forEach(id -> log.debug("Removed but still referenced geometry: '" + id + "'."));
            }

            if (outputFile.isTemporary()) {
                helper.replaceInputFile(inputFile, outputFile);
            }
        }

        return CommandLine.ExitCode.OK;
    }

    private int countLod4Geometries(AbstractFeature feature) {
        GeometryInfo geometryInfo = feature.getGeometryInfo(true);
        List<AbstractProperty<?>> geometries = Stream.<AbstractProperty<?>>concat(
                        geometryInfo.getGeometries(4).stream(),
                        geometryInfo.getImplicitGeometries(4).stream())
                .filter(property -> property.getParent() instanceof DeprecatedProperties)
                .toList();

        geometries.forEach(property -> log.debug("Skipped LoD4 geometry of " +
                FeatureHelper.getObjectSignature(property.getParent(AbstractFeature.class)) + "."));
        return geometries.size();
    }

    @Override
    public void preprocess(CommandLine commandLine) {
        if (lods == null) {
            if (mode == LodFilter.Mode.KEEP || mode == LodFilter.Mode.REMOVE) {
                throw new CommandLine.ParameterException(commandLine,
                        "Error: The option '--lod' is required for the mode '" + mode + "'");
            }

            lods = new int[]{0, 1, 2, 3, 4};
        }

        for (int lod : lods) {
            if (lod < 0 || lod > 4) {
                throw new CommandLine.ParameterException(commandLine,
                        "Error: An LoD value must be between 0 and 4 but was '" + lod + "'");
            }
        }
    }
}
