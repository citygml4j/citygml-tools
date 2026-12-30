/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.subset;

import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.tools.ExecutionException;
import org.citygml4j.tools.command.Command;
import org.citygml4j.tools.io.FileHelper;
import org.citygml4j.tools.io.InputFile;
import org.citygml4j.tools.io.OutputFile;
import org.citygml4j.tools.logging.Logger;
import org.citygml4j.tools.option.CityGMLOutputOptions;
import org.citygml4j.tools.option.CityGMLOutputVersion;
import org.citygml4j.tools.option.InputOptions;
import org.citygml4j.tools.option.OverwriteInputOptions;
import org.citygml4j.tools.util.CommandHelper;
import org.citygml4j.tools.util.ExternalResourceCopier;
import org.citygml4j.tools.util.GlobalObjectReader;
import org.citygml4j.tools.util.GlobalObjects;
import org.citygml4j.tools.util.RemovedReferenceTracker;
import org.citygml4j.tools.util.SkippedLod4Tracker;
import org.citygml4j.xml.reader.*;
import org.citygml4j.xml.writer.CityGMLChunkWriter;
import org.citygml4j.xml.writer.CityGMLOutputFactory;
import org.xmlobjects.copy.Copier;
import org.xmlobjects.copy.CopierBuilder;
import picocli.CommandLine;

import javax.xml.namespace.QName;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

@CommandLine.Command(name = "subset",
        description = "Create subsets of top-level city objects.",
        customSynopsis = {
                "citygml-tools subset [OPTIONS] [FILTER_OPTIONS] <file>",
                "       citygml-tools subset [OPTIONS] <file> group [FILTER_OPTIONS] ..."
        },
        footer = {
                "%nModes:",
                "  Single subset (one output file)",
                "    Define filters directly on 'subset'.",
                "  Multiple subsets (one output file per group)",
                "    Add one or more 'group' subcommands with their own filters.",
                "    In this mode, filter options on 'subset' are not allowed.",
                "%nExamples:",
                "  citygml-tools subset city.gml --bbox=10,10,20,20%n",
                "  citygml-tools subset city.gml \\",
                "    group --name=buildings --type-name=Building \\",
                "    group --name=roads --type-name=Road"
        },
        subcommandsRepeatable = true,
        subcommands = {
                CommandLine.HelpCommand.class,
                GroupCommand.class
        })
public class SubsetCommand implements Command {
    static final String DEFAULT_GROUP_NAME = "";

    @CommandLine.Mixin
    private InputOptions inputOptions;

    @CommandLine.Option(names = {"-d", "--duplicate-mode"}, paramLabel = "<mode>", defaultValue = "allow",
            description = "Duplicate mode: ${COMPLETION-CANDIDATES} (default: ${DEFAULT-VALUE}).")
    private Filter.DuplicateMode duplicateMode;

    @CommandLine.Mixin
    private CityGMLOutputOptions outputOptions;

    @CommandLine.Mixin
    OverwriteInputOptions overwriteOptions;

    @CommandLine.Mixin
    private CityGMLOutputVersion version;

    @CommandLine.ArgGroup(exclusive = false,
            heading = "Filter options (single-subset mode only):%n")
    private FilterOptions filterOptions;

    @CommandLine.Spec
    private CommandLine.Model.CommandSpec spec;

    private final Logger log = Logger.getInstance();
    private final CommandHelper helper = CommandHelper.newInstance();
    private final String suffix = "__subset";
    private List<GroupCommand> filterGroups;

    @Override
    public Integer call() throws ExecutionException {
        validateTypeNames();

        Map<InputFile, OutputFile> files = helper.getFiles(inputOptions, suffix, outputOptions, overwriteOptions,
                this::getOutputFiles);
        List<InputFile> inputFiles = new ArrayList<>(files.keySet());
        if (inputFiles.isEmpty()) {
            return CommandLine.ExitCode.OK;
        }

        CityGMLInputFactory in = helper.createCityGMLInputFactory().withChunking(ChunkOptions.defaults());
        CityGMLOutputFactory out = helper.createCityGMLOutputFactory(version.getVersion());

        for (int i = 0; i < inputFiles.size(); i++) {
            InputFile inputFile = inputFiles.get(i);
            OutputFile outputFile = files.get(inputFile);

            log.info("[" + (i + 1) + "|" + inputFiles.size() + "] Processing file " + inputFile + ".");

            log.debug("Reading global appearances, groups and implicit geometries from input file.");
            GlobalObjects globalObjects = GlobalObjectReader.defaults()
                    .withGlobalGeometryReferences(true)
                    .read(inputFile, inputOptions.getEncoding(), helper.getCityGMLContext());

            boolean readAll = !globalObjects.getAppearances().isEmpty()
                    || !globalObjects.getGlobalGeometryReferences().isEmpty();

            List<SubsetContext> contexts = new ArrayList<>();
            try (ExternalResourceCopier resourceCopier = ExternalResourceCopier.of(inputFile, outputFile);
                 CityGMLReader reader = helper.createSkippingCityGMLReader(in, inputFile, inputOptions,
                         "CityObjectGroup", "Appearance")) {
                FeatureInfo cityModelInfo = helper.getFeatureInfo(reader);
                if (!version.isSetVersion()) {
                    helper.setCityGMLVersion(reader, out);
                }

                buildContexts(contexts, outputFile, globalObjects, cityModelInfo, out);
                contexts.forEach(context -> {
                    if (context.getOutputFile().isTemporary()) {
                        log.debug(context.format("Writing temporary output file " + context.getOutputFile() + "."));
                    } else {
                        log.info(context.format("Writing output to file " + context.getOutputFile() + "."));
                    }
                });

                while ((readAll || contexts.stream().anyMatch(SubsetContext::isCountWithinLimit))
                        && reader.hasNext()) {
                    AbstractFeature feature = reader.next();
                    contexts.forEach(context -> context.addInput(feature));
                    boolean first = true;

                    for (SubsetContext context : contexts) {
                        if (context.filter(feature, reader, first)) {
                            context.write(feature, resourceCopier);
                            first = false;
                        }
                    }
                }

                Set<Integer> usedGroups = new HashSet<>();
                for (SubsetContext context : contexts) {
                    context.postprocess(resourceCopier, usedGroups);
                    context.close();
                }
            } catch (CityGMLReadException e) {
                throw new ExecutionException("Failed to read file " + inputFile + ".", e);
            } finally {
                contexts.forEach(SubsetContext::closeQuietly);
            }

            if (contexts.size() == 1 && contexts.get(0).getOutputFile().isTemporary()) {
                helper.replaceInputFile(inputFile, contexts.get(0).getOutputFile());
            }

            for (SubsetContext context : contexts) {
                if (!context.getCounter().isEmpty()) {
                    log.debug(context.format("Top-level city objects satisfying the filter criteria:"));
                    context.getCounter().forEach((key, value) ->
                            log.debug(context.format(key + ": " + value)));
                } else {
                    log.info(context.format("No top-level city objects satisfy the filter criteria."));
                }

                context.reportSkippedLod4Geometries();

                Set<String> removedReferences = context.getRemovedReferences();
                if (!removedReferences.isEmpty()) {
                    log.warn(context.format("The output contains unresolvable references to " +
                            removedReferences.size() + " removed geometry object(s) of other top-level city objects."));
                    removedReferences.forEach(id ->
                            log.debug(context.format("Removed but still referenced geometry: '" + id + "'.")));
                }
            }
        }

        return CommandLine.ExitCode.OK;
    }

    private void buildContexts(
            List<SubsetContext> contexts, OutputFile outputFile, GlobalObjects globalObjects, FeatureInfo cityModelInfo,
            CityGMLOutputFactory out) throws ExecutionException {
        Copier copier = CopierBuilder.newInstance()
                .withSelfCopy(QName.class)
                .build();

        for (int i = 0; i < filterGroups.size(); i++) {
            GroupCommand group = filterGroups.get(i);
            FilterOptions filterOptions = group.getFilterOptions();
            Filter filter = Filter.newInstance()
                    .withGlobalObjectHelper(i == 0 ? globalObjects : copier.deepCopy(globalObjects))
                    .withTypeNamesFilter(filterOptions.getTypeNameOptions(), helper.getCityGMLContext())
                    .withIdFilter(filterOptions.getIdOptions())
                    .withBoundingBoxFilter(filterOptions.getBoundingBoxOptions(), cityModelInfo)
                    .invertFilterCriteria(filterOptions.isInvert())
                    .withCounterOption(filterOptions.getCountOptions())
                    .withDuplicateMode(duplicateMode)
                    .removeGroupMembers(filterOptions.isRemoveGroupMembers());

            OutputFile targetFile = getOutputFile(outputFile, group, i);
            CityGMLChunkWriter writer = helper.createCityGMLChunkWriter(out, targetFile, outputOptions)
                    .withCityModelInfo(cityModelInfo);

            contexts.add(SubsetContext.of(group, i + 1, filter, targetFile, writer,
                    new RemovedReferenceTracker(globalObjects.getGlobalGeometryReferences()),
                    new SkippedLod4Tracker(out)));
        }
    }

    private List<OutputFile> getOutputFiles(OutputFile outputFile) {
        return IntStream.range(0, filterGroups.size())
                .mapToObj(i -> getOutputFile(outputFile, filterGroups.get(i), i))
                .toList();
    }

    private OutputFile getOutputFile(OutputFile outputFile, GroupCommand group, int index) {
        if (DEFAULT_GROUP_NAME.equals(group.getName()) || outputFile.isTemporary()) {
            return outputFile;
        }

        String filename = FileHelper.appendFileNameSuffix(outputFile.getFile(), "_" + getGroupSuffix(group, index));
        return OutputFile.of(outputFile.getFile().resolveSibling(filename));
    }

    private String getGroupSuffix(GroupCommand group, int index) {
        return group.getName() != null ?
                group.getName() :
                String.valueOf(index + 1);
    }

    private void validateTypeNames() throws ExecutionException {
        for (GroupCommand group : filterGroups) {
            TypeNameOptions typeNameOptions = group.getFilterOptions().getTypeNameOptions();
            if (typeNameOptions != null) {
                List<String> unknown = typeNameOptions.getUnknownTypeNames(helper.getCityGMLContext());
                if (!unknown.isEmpty()) {
                    throw new CommandLine.ParameterException(spec.commandLine(),
                            "Error: Unknown type name(s): '" + String.join("', '", unknown) + "'");
                }
            }
        }
    }

    @Override
    public void preprocess(CommandLine commandLine) throws Exception {
        List<GroupCommand> groups = commandLine.getParseResult().asCommandLineList().stream()
                .map(CommandLine::getCommand)
                .filter(GroupCommand.class::isInstance)
                .map(GroupCommand.class::cast)
                .toList();

        if (filterOptions != null
                && !filterOptions.isEmpty()
                && !groups.isEmpty()) {
            throw new CommandLine.ParameterException(commandLine,
                    "Error: Filter options on 'subset' cannot be used when 'group' subcommands are present. " +
                            "Move all filter options into a 'group' subcommand.");
        }

        Set<String> names = new HashSet<>(groups.size());
        for (int i = 0; i < groups.size(); i++) {
            String suffix = getGroupSuffix(groups.get(i), i);
            if (!names.add(suffix.toLowerCase(Locale.ROOT))) {
                throw new CommandLine.ParameterException(commandLine,
                        "Error: Group names must be unique (ignoring case) but '" + suffix + "' is used more " +
                                "than once. The name of an unnamed group is its index, starting at 1.");
            }
        }

        if (overwriteOptions.isOverwrite() && groups.size() > 1) {
            throw new CommandLine.ParameterException(commandLine,
                    "Error: --overwrite cannot be used when more than one 'group' subcommand is present");
        }

        filterGroups = groups.isEmpty() ?
                List.of(new GroupCommand(DEFAULT_GROUP_NAME, filterOptions)) :
                groups;
    }
}
