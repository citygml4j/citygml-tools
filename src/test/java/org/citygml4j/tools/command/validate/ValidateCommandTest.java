/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.validate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.citygml4j.tools.CityGMLTestDataset.execute;
import static org.junit.jupiter.api.Assertions.*;

public class ValidateCommandTest {
    private static final int INVALID = 3;

    @TempDir
    Path tempDir;

    @Test
    void brokenFilesDoNotStopTheRun() throws Exception {
        write("a.gml", building("", ""));
        write("b.gml", building("", "&undefined;"));
        write("c.gml", "");
        write("d.gml", "<core:CityModel <");
        write("e.gml", building("", "<bldg:storeysAboveGround>x</bldg:storeysAboveGround>"));
        write("f.gml", building("", ""));

        Result result = run("validate", tempDir.toString());
        assertEquals(INVALID, result.exitCode());
        assertTrue(result.log().contains("[6|6] Validating file"));
        assertTrue(result.log().contains("Found 4 invalid file(s)."));
        assertEquals(2, count(result, "The file is valid"));
    }

    @Test
    void fatalErrorsAreReportedOnce() throws Exception {
        Path input = write("a.gml", building("",
                "<bldg:storeysAboveGround>x</bldg:storeysAboveGround>\n&undefined;"));

        Result result = run("validate", input.toString());
        assertEquals(INVALID, result.exitCode());
        assertTrue(result.log().contains("Found 2 error(s)."));
        assertEquals(1, count(result, "\"undefined\""));
    }

    @Test
    void inputEncodingIsUsed() throws Exception {
        Path input = tempDir.resolve("a.gml");
        Files.write(input, building("", "<gml:name>Stra\u00dfe</gml:name>").getBytes(StandardCharsets.ISO_8859_1));

        assertEquals(CommandLine.ExitCode.OK,
                run("validate", "--input-encoding", "ISO-8859-1", input.toString()).exitCode());
        assertEquals(INVALID, run("validate", input.toString()).exitCode());
    }

    @Test
    void characterReferencesAreNotLimited() throws Exception {
        Path input = write("a.gml", building("", "<gml:name>" + "&amp;&#228;".repeat(2000) + "</gml:name>"));

        System.setProperty("jdk.xml.maxGeneralEntitySizeLimit", "1000");
        System.setProperty("jdk.xml.totalEntitySizeLimit", "1000");
        try {
            assertEquals(CommandLine.ExitCode.OK, run("validate", input.toString()).exitCode());
        } finally {
            System.clearProperty("jdk.xml.maxGeneralEntitySizeLimit");
            System.clearProperty("jdk.xml.totalEntitySizeLimit");
        }
    }

    @Test
    void externalEntitiesAreNotRead() throws Exception {
        write("secret.txt", "SECRET");
        Path input = write("a.gml", "<!DOCTYPE CityModel [<!ENTITY e SYSTEM \"secret.txt\">]>"
                + building("", "<bldg:storeysAboveGround>&e;</bldg:storeysAboveGround>"));

        Result result = run("validate", input.toString());
        assertEquals(INVALID, result.exitCode());
        assertFalse(result.log().contains("SECRET"));
    }

    @Test
    void additionalSchemasAreLoadedFromFilesAndUrls() throws Exception {
        Path schema = write("my #1 schema.xsd", schema("integer"));
        Path valid = write("valid.gml", building("", "<ade:foo>1</ade:foo>"));
        Path invalid = write("invalid.gml", building("", "<ade:foo>x</ade:foo>"));

        for (String location : List.of(schema.toString(), schema.toUri().toString())) {
            assertEquals(CommandLine.ExitCode.OK,
                    run("validate", "-s", location, valid.toString()).exitCode(), location);
            assertEquals(INVALID, run("validate", "-s", location, invalid.toString()).exitCode(), location);
        }
    }

    @Test
    void unreadableAdditionalSchemasAreAnError() throws Exception {
        Path input = write("a.gml", building("", ""));
        List<Path> schemas = List.of(tempDir.resolve("missing.xsd"),
                write("invalid.xsd", schema("unknown")),
                write("broken.xsd", "<schema"));

        for (Path schema : schemas) {
            for (String command : List.of("validate", "stats")) {
                Result result = run(command, "-s", schema.toString(), input.toString());
                assertEquals(CommandLine.ExitCode.SOFTWARE, result.exitCode(), command + " " + schema);
                assertTrue(result.log().contains("Failed to read XML schema from " + schema), result.log());
            }
        }
    }

    @Test
    void unreadableSchemaLocationsAreReported() throws Exception {
        write("invalid.xsd", schema("unknown"));

        for (String schema : List.of("missing.xsd", "invalid.xsd")) {
            Path input = write("a.gml", building(schemaLocation(schema), ""));
            Result result = run("validate", input.toString());
            assertEquals(CommandLine.ExitCode.OK, result.exitCode(), schema);
            assertTrue(result.log().contains("Failed to read external XML schema from "), result.log());
        }
    }

    @Test
    void schemaLocationsAreEvaluatedPerFile() throws Exception {
        Files.createDirectory(tempDir.resolve("1"));
        Files.createDirectory(tempDir.resolve("2"));
        write("1/ade.xsd", schema("integer"));
        write("2/ade.xsd", schema("string"));
        write("1/a.gml", building(schemaLocation("ade.xsd"), "<ade:foo>x</ade:foo>"));
        write("2/a.gml", building(schemaLocation("ade.xsd"), "<ade:foo>x</ade:foo>"));
        write("2/b.gml", building("", "<ade:foo>x</ade:foo>"));
        write("2/c.gml", building(schemaLocation("ade.xsd"), "<ade:foo>x</ade:foo>"));

        Result result = run("validate", tempDir.toString());
        assertEquals(INVALID, result.exitCode());
        assertTrue(result.log().contains("Found 2 invalid file(s)."));
    }

    private Path write(String name, String content) throws Exception {
        return Files.writeString(tempDir.resolve(name), content);
    }

    private String schemaLocation(String schema) {
        return "xsi:schemaLocation=\"http://example.com/ade " + schema + "\"";
    }

    private String building(String attributes, String content) {
        return """
                <core:CityModel xmlns:core="http://www.opengis.net/citygml/2.0"
                                xmlns:bldg="http://www.opengis.net/citygml/building/2.0"
                                xmlns:gml="http://www.opengis.net/gml"
                                xmlns:ade="http://example.com/ade"
                                xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" %s>
                  <core:cityObjectMember>
                    <bldg:Building gml:id="B">%s</bldg:Building>
                  </core:cityObjectMember>
                </core:CityModel>
                """.formatted(attributes, content);
    }

    private String schema(String type) {
        return """
                <schema xmlns="http://www.w3.org/2001/XMLSchema"
                        xmlns:bldg="http://www.opengis.net/citygml/building/2.0"
                        targetNamespace="http://example.com/ade">
                  <import namespace="http://www.opengis.net/citygml/building/2.0"/>
                  <element name="foo" type="%s"
                           substitutionGroup="bldg:_GenericApplicationPropertyOfBuilding"/>
                </schema>
                """.formatted(type);
    }

    private int count(Result result, String text) {
        return result.log().split(text, -1).length - 1;
    }

    private Result run(String command, String... options) throws Exception {
        List<String> args = new ArrayList<>(List.of(command));
        args.addAll(List.of(options));

        PrintStream out = System.out;
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        System.setOut(new PrintStream(log, true, StandardCharsets.UTF_8));
        try {
            return new Result(execute(args.toArray(new String[0])), log.toString(StandardCharsets.UTF_8));
        } finally {
            System.setOut(out);
        }
    }

    private record Result(int exitCode, String log) {
    }
}
