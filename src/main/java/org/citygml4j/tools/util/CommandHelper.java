/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.util;

import org.citygml4j.cityjson.CityJSONContext;
import org.citygml4j.cityjson.CityJSONContextException;
import org.citygml4j.cityjson.model.CityJSONVersion;
import org.citygml4j.cityjson.reader.CityJSONInputFactory;
import org.citygml4j.cityjson.reader.CityJSONReadException;
import org.citygml4j.cityjson.reader.CityJSONReader;
import org.citygml4j.cityjson.writer.AbstractCityJSONWriter;
import org.citygml4j.cityjson.writer.CityJSONOutputFactory;
import org.citygml4j.cityjson.writer.CityJSONWriteException;
import org.citygml4j.core.ade.ADERegistry;
import org.citygml4j.core.model.CityGMLVersion;
import org.citygml4j.tools.CityGMLTools;
import org.citygml4j.tools.ExecutionException;
import org.citygml4j.tools.io.FileHelper;
import org.citygml4j.tools.io.InputFile;
import org.citygml4j.tools.io.InputFiles;
import org.citygml4j.tools.io.OutputFile;
import org.citygml4j.tools.logging.Logger;
import org.citygml4j.tools.option.CityGMLOutputOptions;
import org.citygml4j.tools.option.CityJSONOutputOptions;
import org.citygml4j.tools.option.InputOptions;
import org.citygml4j.tools.option.OverwriteInputOptions;
import org.citygml4j.xml.CityGMLADELoader;
import org.citygml4j.xml.CityGMLContext;
import org.citygml4j.xml.CityGMLContextException;
import org.citygml4j.xml.module.citygml.CityGMLModules;
import org.citygml4j.xml.module.citygml.CoreModule;
import org.citygml4j.xml.reader.*;
import org.citygml4j.xml.writer.CityGMLChunkWriter;
import org.citygml4j.xml.writer.CityGMLOutputFactory;
import org.citygml4j.xml.writer.CityGMLWriteException;
import org.xml.sax.ErrorHandler;
import org.xmlobjects.schema.SchemaHandler;
import org.xmlobjects.util.xml.SecureXMLProcessors;

import javax.xml.XMLConstants;
import javax.xml.namespace.QName;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamReader;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

public class CommandHelper {
    private static final Pattern URI_PATTERN = Pattern.compile("[a-zA-Z][a-zA-Z0-9+.-]+:.*");
    private final Logger log = Logger.getInstance();
    private final Set<String> outputDirs = new HashSet<>();
    private final Set<Path> skippedInputFiles = new HashSet<>();
    private CityGMLContext cityGMLContext;
    private CityJSONContext cityJSONContext;

    private CommandHelper() {
    }

    public static CommandHelper newInstance() {
        return new CommandHelper();
    }

    public CityGMLContext getCityGMLContext() throws ExecutionException {
        if (cityGMLContext == null) {
            try {
                cityGMLContext = CityGMLContext.newInstance();
            } catch (CityGMLContextException e) {
                throw new ExecutionException("Failed to create CityGML context.", e);
            }
        }

        return cityGMLContext;
    }

    public CityJSONContext getCityJSONContext() throws ExecutionException {
        if (cityJSONContext == null) {
            try {
                cityJSONContext = CityJSONContext.newInstance();
            } catch (CityJSONContextException e) {
                throw new ExecutionException("Failed to create CityJSON context.", e);
            }
        }

        return cityJSONContext;
    }

    public CityGMLInputFactory createCityGMLInputFactory() throws ExecutionException {
        try {
            return getCityGMLContext().createCityGMLInputFactory().withIdCreator(new IdCreator());
        } catch (CityGMLReadException e) {
            throw new ExecutionException("Failed to create CityGML input factory.", e);
        }
    }

    public CityGMLReader createCityGMLReader(CityGMLInputFactory in, InputFile file, InputOptions options) throws ExecutionException, CityGMLReadException {
        return createCityGMLReader(in, file, options.getEncoding(), null);
    }

    public CityGMLReader createCityGMLReader(CityGMLInputFactory in, InputFile file, String encoding) throws ExecutionException, CityGMLReadException {
        return createCityGMLReader(in, file, encoding, null);
    }

    public CityGMLReader createSkippingCityGMLReader(CityGMLInputFactory in, InputFile file, InputOptions options, String... localNames) throws ExecutionException, CityGMLReadException {
        return createSkippingCityGMLReader(in, file, options.getEncoding(), localNames);
    }

    public CityGMLReader createSkippingCityGMLReader(CityGMLInputFactory in, InputFile file, String encoding, String... localNames) throws ExecutionException, CityGMLReadException {
        CityGMLInputFilter filter = null;
        if (localNames != null) {
            Set<String> names = new HashSet<>(Arrays.asList(localNames));
            filter = name -> !names.contains(name.getLocalPart())
                    || !CityGMLModules.isCityGMLNamespace(name.getNamespaceURI());
        }

        return createCityGMLReader(in, file, encoding, filter);
    }

    private CityGMLReader createCityGMLReader(CityGMLInputFactory in, InputFile file, String encoding, CityGMLInputFilter filter) throws ExecutionException, CityGMLReadException {
        CityGMLReader reader;
        try {
            reader = in.createCityGMLReader(file.getFile(), encoding);
            if (filter != null) {
                reader = in.createFilteredCityGMLReader(reader, filter);
            }
        } catch (CityGMLReadException e) {
            throw new ExecutionException("Failed to create CityGML reader.", e);
        }

        reportUnsupportedNamespaces(reader);
        return reader;
    }

    public CityGMLOutputFactory createCityGMLOutputFactory(CityGMLVersion version) throws ExecutionException {
        return getCityGMLContext().createCityGMLOutputFactory(version);
    }

    public CityGMLChunkWriter createCityGMLChunkWriter(CityGMLOutputFactory out, OutputFile file, CityGMLOutputOptions options) throws ExecutionException {
        return createCityGMLChunkWriter(out, file, options.getEncoding(), options.isPrettyPrint());
    }

    public CityGMLChunkWriter createCityGMLChunkWriter(CityGMLOutputFactory out, OutputFile file, String encoding, boolean prettyPrint) throws ExecutionException {
        try {
            return out.createCityGMLChunkWriter(file.getFile(), encoding)
                    .withDefaultPrefixes()
                    .withDefaultSchemaLocations()
                    .withDefaultNamespace(CoreModule.of(out.getVersion()).getNamespaceURI())
                    .withIndent(prettyPrint ? "  " : null);
        } catch (CityGMLWriteException e) {
            throw new ExecutionException("Failed to create CityGML writer.", e);
        }
    }

    public CityJSONInputFactory createCityJSONInputFactory() throws ExecutionException {
        return getCityJSONContext().createCityJSONInputFactory();
    }

    public CityJSONReader createCityJSONReader(CityJSONInputFactory in, InputFile file, InputOptions options) throws ExecutionException {
        try {
            return options.isSetEncoding() ?
                    in.createCityJSONReader(file.getFile(), options.getEncoding()) :
                    in.createCityJSONReader(file.getFile());
        } catch (CityJSONReadException e) {
            throw new ExecutionException("Failed to create CityJSON reader.", e);
        }
    }

    public CityJSONOutputFactory createCityJSONOutputFactory(CityJSONVersion version) throws ExecutionException {
        return getCityJSONContext().createCityJSONOutputFactory(version);
    }

    public AbstractCityJSONWriter<?> createCityJSONWriter(CityJSONOutputFactory out, OutputFile file, CityJSONOutputOptions options) throws ExecutionException {
        try {
            AbstractCityJSONWriter<?> writer = options.isJsonLines() ?
                    out.createCityJSONFeatureWriter(file.getFile(), options.getEncoding()) :
                    out.createCityJSONWriter(file.getFile(), options.getEncoding())
                    .withIndent(options.isPrettyPrint() ? "  " : null);

            return writer.setHtmlSafe(options.isHtmlSafe());
        } catch (CityJSONWriteException e) {
            throw new ExecutionException("Failed to create CityJSON writer.", e);
        }
    }

    public void setCityGMLVersion(CityGMLReader reader, CityGMLOutputFactory out) throws CityGMLReadException {
        reader.hasNext();
        CityGMLVersion version = getCityGMLVersion(reader);
        if (version != null) {
            log.debug("Using CityGML " + version + " for the output file.");
            out.withCityGMLVersion(version);
        } else {
            log.warn("Failed to detect CityGML version from input file. " +
                    "Using CityGML " + out.getVersion() + " for the output file.");
        }
    }

    public CityGMLVersion getCityGMLVersion(CityGMLReader reader) throws CityGMLReadException {
        reader.hasNext();
        return reader.getNamespaces().get().stream()
                .filter(CityGMLModules::isCityGMLNamespace)
                .map(CityGMLModules::getCityGMLVersion)
                .filter(Objects::nonNull)
                .findFirst().orElse(null);
    }

    public FeatureInfo getFeatureInfo(CityGMLReader reader) throws CityGMLReadException {
        reader.hasNext();
        return reader.getParentInfo();
    }

    private void reportUnsupportedNamespaces(CityGMLReader reader) throws CityGMLReadException {
        reader.hasNext();
        Set<String> namespaces = CityGMLModules.of(CityGMLVersion.v3_0).getNamespaces();
        namespaces.addAll(CityGMLModules.of(CityGMLVersion.v2_0).getNamespaces());
        namespaces.addAll(CityGMLModules.of(CityGMLVersion.v1_0).getNamespaces());
        namespaces.add("http://www.opengis.net/citygml/profiles/base/2.0");
        namespaces.add("http://www.opengis.net/citygml/texturedsurface/2.0");
        namespaces.add("http://www.opengis.net/citygml/profiles/base/1.0");
        namespaces.add("http://www.opengis.net/citygml/texturedsurface/1.0");

        CityGMLADELoader loader = ADERegistry.getInstance().getADELoader(CityGMLADELoader.class);
        Set<String> unsupported = new HashSet<>();
        for (String namespace : reader.getNamespaces().get()) {
            if (!XMLConstants.W3C_XML_SCHEMA_NS_URI.equals(namespace)
                    && !XMLConstants.W3C_XML_SCHEMA_INSTANCE_NS_URI.equals(namespace)
                    && !XMLConstants.XMLNS_ATTRIBUTE_NS_URI.equals(namespace)
                    && !XMLConstants.XML_NS_URI.equals(namespace)
                    && !namespaces.contains(namespace)
                    && loader.getADEModule(namespace) == null) {
                unsupported.add(namespace);
            }
        }

        if (!unsupported.isEmpty()) {
            log.warn("The input file uses unsupported non-CityGML namespaces: " + String.join(", ", unsupported) + ".");
            log.info("Non-CityGML content is skipped unless a matching ADE extension has been loaded.");
        }
    }

    public List<InputFile> getInputFiles(InputOptions options) throws ExecutionException {
        return getInputFiles(createInputFiles(options.getFiles()));
    }

    public List<InputFile> getInputFiles(InputOptions options, String suffix) throws ExecutionException {
        return getInputFiles(createInputFiles(options, suffix));
    }

    private InputFiles createInputFiles(InputOptions options, String suffix) {
        Pattern suffixPattern = Pattern.compile("(" + suffix + ")$");
        return InputFiles.of(options.getFiles())
                .withFilter(path -> {
                    String fileName = FileHelper.stripFileExtension(path);
                    return !suffixPattern.matcher(fileName).find();
                }, true)
                .withFilter(this::isCityGMLFile, true);
    }

    public InputFiles createInputFiles(List<String> files) {
        return InputFiles.of(files).withFilter(this::isCityGMLFile, true);
    }

    private boolean isCityGMLFile(Path file) {
        QName root = getRootElement(file);
        if (root == null
                || "CityModel".equals(root.getLocalPart())
                || "FeatureCollection".equals(root.getLocalPart())
                || CityGMLModules.isCityGMLNamespace(root.getNamespaceURI())
                || ADERegistry.getInstance().getADELoader(CityGMLADELoader.class)
                .getADEModule(root.getNamespaceURI()) != null) {
            return true;
        } else {
            skippedInputFiles.add(file.toAbsolutePath().normalize());
            return false;
        }
    }

    private QName getRootElement(Path file) {
        try (InputStream stream = new BufferedInputStream(Files.newInputStream(file))) {
            XMLStreamReader reader = SecureXMLProcessors.newXMLInputFactory().createXMLStreamReader(stream);
            while (reader.hasNext()) {
                if (reader.next() == XMLStreamConstants.START_ELEMENT) {
                    return reader.getName();
                }
            }
        } catch (Exception e) {
            log.debug("Failed to read the root element of file " + file + ".");
        }

        return null;
    }

    public Map<InputFile, OutputFile> getFiles(InputOptions options, String suffix, CityGMLOutputOptions outputOptions, OverwriteInputOptions overwriteOptions) throws ExecutionException {
        return new FileMapper(this).getFiles(createInputFiles(options, suffix),
                file -> getOutputFile(file, suffix, outputOptions, overwriteOptions));
    }

    public Map<InputFile, OutputFile> getFiles(InputOptions options, String suffix, CityGMLOutputOptions outputOptions, OverwriteInputOptions overwriteOptions, Function<OutputFile, List<OutputFile>> splitter) throws ExecutionException {
        return new FileMapper(this)
                .withSplitter(splitter)
                .getFiles(createInputFiles(options, suffix + ".*"),
                        file -> getOutputFile(file, suffix, outputOptions, overwriteOptions));
    }

    public List<InputFile> getInputFiles(InputFiles builder) throws ExecutionException {
        log.debug("Searching for CityGML input files.");
        skippedInputFiles.clear();
        List<InputFile> inputFiles = builder.find();
        if (!skippedInputFiles.isEmpty()) {
            log.info("Skipped " + skippedInputFiles.size() + " file(s) that are not CityGML files.");
        }

        if (inputFiles.isEmpty()) {
            log.warn("No files found at " + String.join(", ", builder.getFiles()) + ".");
        } else if (inputFiles.size() > 1) {
            log.info("Found " + inputFiles.size() + " file(s)" +
                    (builder.getFiles().size() == 1 ? " at " + builder.getFiles().getFirst() : "") + ".");
        }

        return inputFiles;
    }

    public Path getOutputDirectory(InputFile file, CityGMLOutputOptions outputOptions) {
        return getOutputDirectory(file, outputOptions.getOutputDirectory());
    }

    public Path getOutputDirectory(InputFile file, CityJSONOutputOptions outputOptions) {
        return getOutputDirectory(file, outputOptions.getOutputDirectory());
    }

    private Path getOutputDirectory(InputFile file, Path outputDir) {
        if (outputDir == null || outputDir.equals(file.getBasePath())) {
            return file.getFile().getParent();
        } else if (!file.getBasePath().equals(file.getFile().getParent())) {
            outputDir = outputDir.resolve(file.getBasePath().relativize(file.getFile().getParent()));
        }

        return outputDir;
    }

    public Path getOrCreateOutputDirectory(Path outputDir) throws ExecutionException {
        if (outputDirs.add(outputDir.toString()) && !Files.exists(outputDir)) {
            try {
                Files.createDirectories(outputDir);
            } catch (Exception e) {
                throw new ExecutionException("Failed to create output directory " + outputDir + ".", e);
            }
        }

        return outputDir;
    }

    public OutputFile getOutputFile(InputFile file, String suffix, CityGMLOutputOptions outputOptions, OverwriteInputOptions overwriteInputOptions) {
        if (outputOptions.getOutputDirectory() != null
                && !outputOptions.getOutputDirectory().equals(file.getBasePath())) {
            return OutputFile.of(getOutputDirectory(file, outputOptions.getOutputDirectory())
                    .resolve(file.getFile().getFileName()));
        } else if (overwriteInputOptions.isOverwrite()) {
            return OutputFile.temp(file.getFile().getParent());
        } else {
            return OutputFile.of(file.getFile()
                    .resolveSibling(FileHelper.appendFileNameSuffix(file.getFile(), suffix)));
        }
    }

    public void logOutputFile(OutputFile file) {
        logOutputFile(file, UnaryOperator.identity());
    }

    public void logOutputFile(OutputFile file, UnaryOperator<String> formatter) {
        if (file.isTemporary()) {
            log.debug(formatter.apply("Writing temporary output file " + file + "."));
        } else {
            log.info(formatter.apply("Writing output to file " + file + "."));
        }
    }

    public void replaceInputFile(InputFile targetFile, OutputFile sourceFile) throws ExecutionException {
        if (sourceFile.isTemporary()) {
            try {
                log.debug("Replacing input file with temporary output file.");
                Files.move(sourceFile.getFile(), targetFile.getFile(), StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                throw new ExecutionException("Failed to replace input file.", e);
            }
        }
    }

    public void loadSchemas(Set<String> schemas, SchemaHandler schemaHandler) throws ExecutionException {
        if (schemas != null) {
            ErrorHandler errorHandler = schemaHandler.getErrorHandler();
            schemaHandler.setErrorHandler(new SchemaErrorHandler());
            try {
                for (String schema : schemas) {
                    try {
                        String location = getSchemaLocation(schema);
                        log.debug("Reading additional XML schema from " + location + ".");
                        schemaHandler.parseSchema(location);
                    } catch (Exception e) {
                        throw new ExecutionException("Failed to read XML schema from " + schema + ".", e);
                    }
                }
            } finally {
                schemaHandler.setErrorHandler(errorHandler);
            }
        }
    }

    private String getSchemaLocation(String schema) {
        return URI_PATTERN.matcher(schema).matches() ?
                schema :
                CityGMLTools.WORKING_DIR.resolve(schema).normalize().toFile().toURI().toString();
    }
}
