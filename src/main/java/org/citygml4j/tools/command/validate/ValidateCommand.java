/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.validate;

import org.citygml4j.tools.ExecutionException;
import org.citygml4j.tools.command.Command;
import org.citygml4j.tools.io.InputFile;
import org.citygml4j.tools.logging.LogLevel;
import org.citygml4j.tools.logging.Logger;
import org.citygml4j.tools.option.InputOptions;
import org.citygml4j.tools.util.CommandHelper;
import org.citygml4j.tools.util.SchemaErrorHandler;
import org.xml.sax.ErrorHandler;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xmlobjects.schema.SchemaHandler;
import org.xmlobjects.schema.SchemaHandlerException;
import org.xmlobjects.stream.XMLReader;
import org.xmlobjects.stream.XMLReaderFactory;
import picocli.CommandLine;

import javax.xml.XMLConstants;
import javax.xml.transform.Source;
import javax.xml.transform.sax.SAXSource;
import javax.xml.validation.Schema;
import javax.xml.validation.SchemaFactory;
import javax.xml.validation.Validator;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

@CommandLine.Command(name = "validate",
        description = "Validate CityGML files against the CityGML XML schemas.")
public class ValidateCommand implements Command {
    @CommandLine.Mixin
    private InputOptions inputOptions;

    @CommandLine.Option(names = {"-e", "--suppress-errors"},
            description = "Do not print validation error messages for a more concise report.")
    private boolean suppressMessages;

    @CommandLine.Option(names = {"-s", "--schema"}, split = ",", paramLabel = "<URI>",
            description = "One or more XML schema files or URLs to include. Official CityGML schemas cannot " +
                    "be overridden.")
    private Set<String> schemas;

    private final Logger log = Logger.getInstance();
    private final CommandHelper helper = CommandHelper.newInstance();

    @Override
    public Integer call() throws ExecutionException {
        List<InputFile> inputFiles = helper.getInputFiles(inputOptions);
        if (inputFiles.isEmpty()) {
            return CommandLine.ExitCode.OK;
        }

        log.debug("Loading default CityGML schemas.");
        SchemaHandler rootHandler;
        try {
            rootHandler = helper.getCityGMLContext().getDefaultSchemaHandler();
            helper.loadSchemas(schemas, rootHandler);
        } catch (SchemaHandlerException e) {
            throw new ExecutionException("Failed to load default CityGML schemas.", e);
        }

        ValidationErrorHandler errorHandler = new ValidationErrorHandler();
        List<String> schemaLocations = null;
        Schema schema = null;
        int invalid = 0;

        for (int i = 0; i < inputFiles.size(); i++) {
            InputFile inputFile = inputFiles.get(i);

            log.info("[" + (i + 1) + "|" + inputFiles.size() + "] Validating file " + inputFile + ".");

            SchemaHandler schemaHandler = new ValidationSchemaHandler(rootHandler);

            // read more external schemas from the schemaLocation attribute of the root element
            try (XMLReader reader = XMLReaderFactory.newInstance(helper.getCityGMLContext().getXMLObjects())
                    .withSchemaHandler(schemaHandler)
                    .createReader(inputFile.getFile(), inputOptions.getEncoding())) {
                reader.nextTag();
            } catch (Exception e) {
                log.warn("Failed to read schema locations from the root element: " + getRootMessage(e));
            }

            try (InputStream stream = Files.newInputStream(inputFile.getFile())) {
                Source[] sources = schemaHandler.getSchemas();
                List<String> locations = Arrays.stream(sources).map(Source::getSystemId).toList();
                if (!locations.equals(schemaLocations)) {
                    schema = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI).newSchema(sources);
                    schemaLocations = locations;
                }

                InputSource source = new InputSource(stream);
                source.setSystemId(inputFile.getFile().toFile().toURI().toASCIIString());
                source.setEncoding(inputOptions.getEncoding());
                validate(source, schema, errorHandler);

                if (errorHandler.getErrors() == 0) {
                    log.info("The file is valid.");
                } else {
                    log.warn("The file is invalid. Found " + errorHandler.getErrors() + " error(s).");
                    invalid++;
                }
            } catch (Exception e) {
                throw new ExecutionException("Failed to validate file " + inputFile + ".", e);
            } finally {
                errorHandler.reset();
            }
        }

        if (invalid == 0) {
            log.info("Validation complete. All files are valid.");
            return CommandLine.ExitCode.OK;
        } else {
            log.warn("Validation complete. Found " + invalid + " invalid file(s).");
            return 3;
        }
    }

    private void validate(InputSource source, Schema schema, ValidationErrorHandler errorHandler) throws SAXException, IOException {
        Validator validator = schema.newValidator();
        validator.setErrorHandler(errorHandler);
        validator.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        validator.setProperty("jdk.xml.maxGeneralEntitySizeLimit", "0");
        validator.setProperty("jdk.xml.totalEntitySizeLimit", "0");

        try {
            validator.validate(new SAXSource(source));
        } catch (SAXParseException e) {
            if (!errorHandler.hasFatalError()) {
                errorHandler.fatalError(e);
            }
        }
    }

    private String getRootMessage(Throwable e) {
        while (e.getCause() != null) {
            e = e.getCause();
        }

        return e.getMessage();
    }

    private class ValidationSchemaHandler extends SchemaHandler {

        ValidationSchemaHandler(SchemaHandler other) {
            copyFrom(other);
            setErrorHandler(new SchemaErrorHandler());
        }

        @Override
        public void parseSchema(String namespaceURI, String schemaLocation) {
            if (getTargetNamespaces().contains(namespaceURI)) {
                return;
            }

            String uri;
            try {
                uri = Paths.get(URI.create(schemaLocation)).toAbsolutePath().toString();
            } catch (Exception e) {
                uri = schemaLocation;
            }

            log.debug("Reading external XML schema from " + uri + ".");
            try {
                super.parseSchema(namespaceURI, schemaLocation);
            } catch (SchemaHandlerException e) {
                log.warn("Failed to read external XML schema from " + uri + ": " + getRootMessage(e));
            }
        }
    }

    private class ValidationErrorHandler implements ErrorHandler {
        private String location;
        private int errors;
        private boolean fatalError;

        int getErrors() {
            return errors;
        }

        boolean hasFatalError() {
            return fatalError;
        }

        void reset() {
            location = null;
            errors = 0;
            fatalError = false;
        }

        @Override
        public void warning(SAXParseException exception) {
            reportError(exception, "Warning", LogLevel.WARN);
        }

        @Override
        public void error(SAXParseException exception) {
            reportError(exception, "Invalid content", LogLevel.ERROR);
        }

        @Override
        public void fatalError(SAXParseException exception) {
            fatalError = true;
            reportError(exception, "Invalid content", LogLevel.ERROR);
        }

        private void reportError(SAXParseException exception, String type, LogLevel level) {
            String location = exception.getLineNumber() + ", " + exception.getColumnNumber();
            if (!location.equals(this.location)) {
                this.location = location;
                errors++;
            }

            if (!suppressMessages) {
                log.log(level, type + " at [" + location + "]: " + exception.getMessage());
            }
        }
    }
}
