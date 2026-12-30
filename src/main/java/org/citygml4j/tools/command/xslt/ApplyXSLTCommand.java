/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.xslt;

import net.sf.saxon.TransformerFactoryImpl;
import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.tools.ExecutionException;
import org.citygml4j.tools.command.Command;
import org.citygml4j.tools.io.InputFile;
import org.citygml4j.tools.io.OutputFile;
import org.citygml4j.tools.logging.Logger;
import org.citygml4j.tools.option.CityGMLOutputOptions;
import org.citygml4j.tools.option.CityGMLOutputVersion;
import org.citygml4j.tools.option.InputOptions;
import org.citygml4j.tools.option.OverwriteInputOptions;
import org.citygml4j.tools.util.CommandHelper;
import org.citygml4j.tools.util.ExternalResourceCopier;
import org.citygml4j.tools.util.SkippedLod4Tracker;
import org.citygml4j.xml.reader.ChunkOptions;
import org.citygml4j.xml.reader.CityGMLInputFactory;
import org.citygml4j.xml.reader.CityGMLReadException;
import org.citygml4j.xml.reader.CityGMLReader;
import org.citygml4j.xml.transform.TransformerPipeline;
import org.citygml4j.xml.writer.CityGMLChunkWriter;
import org.citygml4j.xml.writer.CityGMLOutputFactory;
import org.citygml4j.xml.writer.CityGMLWriteException;
import picocli.CommandLine;

import javax.xml.XMLConstants;
import javax.xml.transform.Source;
import javax.xml.transform.TransformerConfigurationException;
import javax.xml.transform.TransformerException;
import javax.xml.transform.sax.SAXTransformerFactory;
import javax.xml.transform.stream.StreamSource;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

@CommandLine.Command(name = "apply-xslt",
        description = "Transform city objects based on XSLT stylesheets.")
public class ApplyXSLTCommand implements Command {
    @CommandLine.Mixin
    private InputOptions inputOptions;

    @CommandLine.Option(names = {"-x", "--xsl-transform"}, split = ",", paramLabel = "<stylesheet>", required = true,
            description = "One or more XSLT stylesheets to transform top-level city objects, applied in " +
                    "the specified order.")
    private Path[] stylesheets;

    @CommandLine.Mixin
    private CityGMLOutputOptions outputOptions;

    @CommandLine.Mixin
    private OverwriteInputOptions overwriteOptions;

    @CommandLine.Mixin
    private CityGMLOutputVersion version;

    private final Logger log = Logger.getInstance();
    private final CommandHelper helper = CommandHelper.newInstance();
    private final String suffix = "__transformed";

    @Override
    public Integer call() throws ExecutionException {
        Map<InputFile, OutputFile> files = helper.getFiles(inputOptions, suffix, outputOptions, overwriteOptions);
        List<InputFile> inputFiles = new ArrayList<>(files.keySet());
        if (inputFiles.isEmpty()) {
            return CommandLine.ExitCode.OK;
        }

        CityGMLInputFactory in = helper.createCityGMLInputFactory().withChunking(ChunkOptions.defaults());
        CityGMLOutputFactory out = helper.createCityGMLOutputFactory(version.getVersion());

        try {
            out.withTransformer(TransformerPipeline.newInstance(createTransformerFactory(), Arrays.stream(stylesheets)
                    .map(path -> new StreamSource(path.toFile()))
                    .toArray(Source[]::new)));
        } catch (TransformerConfigurationException e) {
            throw new ExecutionException("Failed to read XSLT stylesheet.", e);
        }

        for (int i = 0; i < inputFiles.size(); i++) {
            InputFile inputFile = inputFiles.get(i);
            OutputFile outputFile = files.get(inputFile);

            log.info("[" + (i + 1) + "|" + inputFiles.size() + "] Processing file " + inputFile + ".");

            SkippedLod4Tracker lod4Tracker = new SkippedLod4Tracker(out);

            try (CityGMLReader reader = helper.createCityGMLReader(in, inputFile, inputOptions);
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
                    log.debug("Reading and transforming city objects using the specified XSLT stylesheets.");
                    while (reader.hasNext()) {
                        AbstractFeature feature = reader.next();
                        lod4Tracker.add(feature);
                        resourceCopier.process(feature);
                        writer.writeMember(feature);
                    }
                }
            } catch (CityGMLReadException e) {
                throw new ExecutionException("Failed to read file " + inputFile + ".", e);
            } catch (CityGMLWriteException e) {
                TransformerException cause = getTransformerException(e);
                throw new ExecutionException(cause != null ?
                        "Failed to transform city objects: " + cause.getMessageAndLocation() :
                        "Failed to write file " + outputFile + ".", e);
            }

            lod4Tracker.report();

            if (outputFile.isTemporary()) {
                helper.replaceInputFile(inputFile, outputFile);
            }
        }

        return CommandLine.ExitCode.OK;
    }

    private SAXTransformerFactory createTransformerFactory() throws TransformerConfigurationException {
        TransformerFactoryImpl factory = new TransformerFactoryImpl();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_STYLESHEET, "file");

        XSLTLogger logger = new XSLTLogger();
        factory.setErrorListener(logger);
        factory.getConfiguration().setLogger(logger);
        return factory;
    }

    private TransformerException getTransformerException(Throwable e) {
        while (e != null && !(e instanceof TransformerException)) {
            e = e.getCause();
        }

        return (TransformerException) e;
    }
}
