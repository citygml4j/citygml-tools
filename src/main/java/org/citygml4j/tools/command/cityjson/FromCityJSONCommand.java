/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.cityjson;

import org.citygml4j.cityjson.model.metadata.Metadata;
import org.citygml4j.cityjson.reader.CityJSONInputFactory;
import org.citygml4j.cityjson.reader.CityJSONReadException;
import org.citygml4j.cityjson.reader.CityJSONReader;
import org.citygml4j.core.model.CityGMLVersion;
import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.core.model.core.CityModel;
import org.citygml4j.tools.ExecutionException;
import org.citygml4j.tools.command.Command;
import org.citygml4j.tools.io.FileHelper;
import org.citygml4j.tools.io.InputFile;
import org.citygml4j.tools.io.InputFiles;
import org.citygml4j.tools.io.OutputFile;
import org.citygml4j.tools.logging.Logger;
import org.citygml4j.tools.option.CityGMLOutputOptions;
import org.citygml4j.tools.option.CityGMLOutputVersion;
import org.citygml4j.tools.option.InputOptions;
import org.citygml4j.tools.util.CommandHelper;
import org.citygml4j.tools.util.FileMapper;
import org.citygml4j.tools.util.ExternalResourceCopier;
import org.citygml4j.xml.writer.CityGMLChunkWriter;
import org.citygml4j.xml.writer.CityGMLOutputFactory;
import org.citygml4j.xml.writer.CityGMLWriteException;
import org.xmlobjects.gml.model.deprecated.StringOrRef;
import org.xmlobjects.gml.model.feature.BoundingShape;
import org.xmlobjects.gml.model.geometry.DirectPosition;
import org.xmlobjects.gml.model.geometry.Envelope;
import org.xmlobjects.gml.util.EnvelopeOptions;
import picocli.CommandLine;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@CommandLine.Command(name = "from-cityjson",
        description = "Convert CityJSON files into CityGML format.")
public class FromCityJSONCommand implements Command {
    @CommandLine.Mixin
    InputOptions inputOptions;

    @CommandLine.Option(names = "--no-map-unknown-types", negatable = true, defaultValue = "true",
            description = "Map city objects from unsupported extensions onto generic city objects " +
                    "(default: ${DEFAULT-VALUE}).")
    private boolean mapUnknownTypes;

    @CommandLine.Option(names = {"-r", "--replace-templates"},
            description = "Replace template geometries with real coordinates.")
    private boolean replaceTemplates;

    @CommandLine.Option(names = {"-i", "--implicit-appearances"},
            description = "Assign appearances to implicit geometries instead of using global appearances. " +
                    "This option can only be used with CityGML 3.0.")
    private boolean assignAppearancesToImplicitGeometries;

    @CommandLine.Option(names = {"-m", "--lod-mode"}, defaultValue = "maximum",
            description = "Default mode for selecting the CityGML LoD from multiple CityJSON LoDs formatted as X.Y: " +
                    "${COMPLETION-CANDIDATES} (default: ${DEFAULT-VALUE}).")
    private LodMapper.Mode mode;

    @CommandLine.Option(names = {"-l", "--lod-mapping"}, split = ",", paramLabel = "<lod=x.y>",
            description = "CityJSON LoD formatted as X.Y to use for the corresponding CityGML LoD " +
                    "(e.g. '2=2.3'). The default selection mode is used as fallback if a city object " +
                    "lacks the defined CityJSON LoD.")
    private Map<Integer, Double> lodMappings;

    @CommandLine.Option(names = {"--crs-name"},
            description = "Name of the CRS to use in the output files.")
    private String srsName;

    @CommandLine.Option(names = "--fix-ids",
            description = "Replace IDs that are not valid in CityGML and update the references to them.")
    private boolean fixIds;

    @CommandLine.Mixin
    private CityGMLOutputOptions outputOptions;

    @CommandLine.Mixin
    private CityGMLOutputVersion version;

    private final Logger log = Logger.getInstance();
    private final CommandHelper helper = CommandHelper.newInstance();

    @Override
    public Integer call() throws ExecutionException {
        Map<InputFile, OutputFile> files = new FileMapper(helper).getFiles(InputFiles.of(inputOptions.getFiles())
                        .withDefaultGlob("**.{json,jsonl,cityjson}"),
                file -> OutputFile.of(helper.getOutputDirectory(file, outputOptions)
                        .resolve(FileHelper.replaceFileExtension(file.getFile(), "gml"))));
        List<InputFile> inputFiles = new ArrayList<>(files.keySet());
        if (inputFiles.isEmpty()) {
            return CommandLine.ExitCode.OK;
        }

        log.debug("Using CityGML " + version.getVersion() + " for the output files.");

        LodMapper lodMapper = LodMapper.newInstance()
                .withMode(mode)
                .withMapping(lodMappings);

        CityJSONInputFactory in = helper.createCityJSONInputFactory()
                .chunkByTopLevelCityObjects(true)
                .mapUnsupportedTypesToGenerics(mapUnknownTypes)
                .transformTemplateGeometries(replaceTemplates)
                .assignAppearancesToImplicitGeometries(assignAppearancesToImplicitGeometries)
                .withLodMapper(lodMapper)
                .withTargetCityGMLVersion(version.getVersion());
        CityGMLOutputFactory out = helper.createCityGMLOutputFactory(version.getVersion());

        for (int i = 0; i < inputFiles.size(); i++) {
            InputFile inputFile = inputFiles.get(i);
            OutputFile outputFile = files.get(inputFile);

            log.info("[" + (i + 1) + "|" + inputFiles.size() + "] Processing file " + inputFile + ".");

            IdConverter idConverter = new IdConverter(fixIds);

            try (CityJSONReader reader = helper.createCityJSONReader(in, inputFile, inputOptions);
                 ExternalResourceCopier resourceCopier = ExternalResourceCopier.of(inputFile, outputFile)) {
                Metadata metadata = reader.getMetadata();
                String srsName = getSrsName(metadata);
                if (srsName == null) {
                    log.warn("No CRS found in the input file. Use the --crs-name option to define the CRS.");
                }

                CityModel cityModel = new CityModel();
                setMetadata(cityModel, metadata, srsName, idConverter);

                log.info("Writing output to file " + outputFile + ".");

                try (CityGMLChunkWriter writer = helper.createCityGMLChunkWriter(out, outputFile, outputOptions)
                        .withCityModelInfo(cityModel)) {
                    log.debug("Reading city objects and converting them into CityGML " + version.getVersion() + ".");
                    while (reader.hasNext()) {
                        AbstractFeature feature = reader.next();
                        if (srsName != null && cityModel.getBoundedBy() == null) {
                            setSrsName(feature, srsName);
                        }

                        idConverter.process(feature);
                        resourceCopier.process(feature);
                        writer.writeMember(feature);
                    }
                }

                idConverter.report();
            } catch (CityJSONReadException e) {
                throw new ExecutionException("Failed to read file " + inputFile + ".", e);
            } catch (CityGMLWriteException e) {
                throw new ExecutionException("Failed to write file " + outputFile + ".", e);
            }
        }

        return CommandLine.ExitCode.OK;
    }

    private void setMetadata(CityModel cityModel, Metadata metadata, String srsName, IdConverter idConverter) {
        if (metadata != null) {
            if (metadata.getIdentifier() != null) {
                cityModel.setId(idConverter.convert(metadata.getIdentifier()));
            }

            if (metadata.getTitle() != null) {
                cityModel.setDescription(new StringOrRef(metadata.getTitle()));
            }

            if (metadata.isSetGeographicalExtent()) {
                Envelope envelope = new Envelope(
                        new DirectPosition(metadata.getGeographicalExtent().subList(0, 3)),
                        new DirectPosition(metadata.getGeographicalExtent().subList(3, 6)));
                envelope.setSrsDimension(3);
                envelope.setSrsName(srsName);
                cityModel.setBoundedBy(new BoundingShape(envelope));
            }
        }
    }

    private String getSrsName(Metadata metadata) {
        if (srsName != null) {
            return srsName;
        } else if (metadata != null && metadata.getReferenceSystem() != null) {
            return metadata.getReferenceSystem().toURL();
        } else {
            return null;
        }
    }

    private void setSrsName(AbstractFeature feature, String srsName) {
        if (feature.getBoundedBy() != null
                && feature.getBoundedBy().isSetEnvelope()) {
            feature.getBoundedBy().getEnvelope().setSrsName(srsName);
        } else {
            Envelope envelope = feature.computeEnvelope(EnvelopeOptions.defaults()
                    .reuseExistingEnvelopes(true));
            if (envelope.isValid()) {
                envelope.setSrsName(srsName);
                feature.setBoundedBy(new BoundingShape(envelope));
            }
        }
    }

    @Override
    public void preprocess(CommandLine commandLine) {
        if (assignAppearancesToImplicitGeometries && version.getVersion() != CityGMLVersion.v3_0) {
            throw new CommandLine.ParameterException(commandLine,
                    "Error: --implicit-appearances can only be used with CityGML version 3.0");
        }

        if (assignAppearancesToImplicitGeometries && replaceTemplates) {
            throw new CommandLine.ParameterException(commandLine,
                    "Error: --implicit-appearances and --replace-templates are mutually " +
                            "exclusive (specify only one)");
        }

        if (lodMappings != null) {
            for (Map.Entry<Integer, Double> entry : lodMappings.entrySet()) {
                if (entry.getKey() < 0 || entry.getKey() > 3) {
                    throw new CommandLine.ParameterException(commandLine,
                            "Invalid value for option '--lod-mapping' (<lod=x.y>): LOD must be an " +
                                    "integer between 0 and 3 but was '" + entry.getKey() + "'.");
                }

                if (entry.getValue().intValue() != entry.getKey()) {
                    throw new CommandLine.ParameterException(commandLine,
                            "Invalid value for option '--lod-mapping' (<lod=x.y>): X must match the LOD value '" +
                                    entry.getKey() + "' but was '" + entry.getValue().intValue() + "'.");
                }
            }
        }
    }
}
