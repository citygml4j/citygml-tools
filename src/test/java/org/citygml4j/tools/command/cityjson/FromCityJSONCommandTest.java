/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.cityjson;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.citygml4j.tools.CityGMLTestDataset.execute;
import static org.junit.jupiter.api.Assertions.*;

public class FromCityJSONCommandTest {
    private static final String INVALID_IDS = """
            "1 b":{"type":"Building","children":["7x"]},
            "7x":{"type":"BuildingPart","parents":["1 b"]},
            "valid":{"type":"Building"},
            "G":{"type":"CityObjectGroup","children":["1 b","valid"]}""";
    private static final String INVALID_IDENTIFIER = ",\"metadata\":{\"identifier\":\"http://x.y/a b\"}";

    @TempDir
    Path tempDir;
    private Path inputDir;
    private Path outputDir;

    @BeforeEach
    void setUp() throws Exception {
        inputDir = Files.createDirectory(tempDir.resolve("input"));
        outputDir = tempDir.resolve("output");
    }

    @Test
    void invalidIdsAreFixed() throws Exception {
        String result = convert(INVALID_IDS, INVALID_IDENTIFIER, "--fix-ids");

        for (String id : List.of("http___x.y_a_b", "ID_1_b", "ID_7x", "valid", "G")) {
            assertTrue(result.contains("gml:id=\"" + id + "\""), id);
        }

        assertTrue(result.contains("xlink:href=\"#ID_1_b\""));
        assertTrue(result.contains("xlink:href=\"#valid\""));
        assertTrue(log().contains("Fixed 2 ID(s)"));
    }

    @Test
    void invalidIdsAreKeptByDefault() throws Exception {
        String result = convert(INVALID_IDS, INVALID_IDENTIFIER);

        for (String id : List.of("http___x.y_a_b", "1 b", "7x", "valid", "G")) {
            assertTrue(result.contains("gml:id=\"" + id + "\""), id);
        }

        assertTrue(result.contains("xlink:href=\"#1 b\""));
        assertTrue(log().contains("Found 2 ID(s)"));
        assertTrue(log().contains("--fix-ids"));
    }

    @Test
    void missingCrsIsReported() throws Exception {
        for (String metadata : List.of("", ",\"metadata\":{\"referenceSystem\":\"EPSG 7415\"}")) {
            Files.deleteIfExists(tempDir.resolve("log.txt"));
            convert("\"A\":{\"type\":\"Building\"}", metadata);
            assertTrue(log().contains("No CRS found in the input file"));
        }
    }

    @Test
    void validFilesAreConvertedWithoutWarnings() throws Exception {
        convert("\"A\":{\"type\":\"Building\"}", ",\"metadata\":{\"referenceSystem\":\"EPSG 7415\"}", "--crs-name", "EPSG:7415");
        assertFalse(log().contains("WARN"), log());
    }

    @Test
    void metadataIsWrittenWithoutCityObjects() throws Exception {
        String result = convert("", """
                ,"metadata":{"title":"T","geographicalExtent":[0,0,0,1,1,1],
                 "referenceSystem":"https://www.opengis.net/def/crs/EPSG/0/7415"}""");
        assertTrue(result.contains("<gml:description>T</gml:description>"));
        assertTrue(result.contains("EPSG/0/7415"));
    }

    @Test
    void filesAreNotOverwritten() throws Exception {
        write("a.json", "\"A\":{\"type\":\"Building\"}", "");
        write("a.jsonl", "\"B\":{\"type\":\"Building\"}", "");
        assertNotEquals(CommandLine.ExitCode.OK, execute("from-cityjson", inputDir.toString()));
        assertFalse(Files.exists(inputDir.resolve("a.gml")));

        Path input = write("b.gml", "", "");
        String content = Files.readString(input);
        assertNotEquals(CommandLine.ExitCode.OK, execute("from-cityjson", input.toString()));
        assertEquals(content, Files.readString(input));
    }

    @Test
    void invalidLodMappingIsRejected() throws Exception {
        Path input = write("a.json", "", "");
        assertEquals(CommandLine.ExitCode.USAGE, execute("from-cityjson", "-l", "4=4.0", input.toString()));
    }

    private String log() throws Exception {
        return Files.readString(tempDir.resolve("log.txt"));
    }

    private String convert(String cityObjects, String properties, String... options) throws Exception {
        List<String> args = new ArrayList<>(List.of("from-cityjson", "-o", outputDir.toString(),
                "--log-file", tempDir.resolve("log.txt").toString()));
        args.addAll(List.of(options));
        args.add(write("city.json", cityObjects, properties).toString());

        assertEquals(CommandLine.ExitCode.OK, execute(args.toArray(new String[0])));
        return Files.readString(outputDir.resolve("city.gml"));
    }

    private Path write(String name, String cityObjects, String properties) throws Exception {
        return Files.writeString(inputDir.resolve(name), """
                {"type":"CityJSON","version":"2.0","transform":{"scale":[1,1,1],"translate":[0,0,0]},
                 "CityObjects":{%s},"vertices":[[0,0,0],[1,0,0]]%s}""".formatted(cityObjects, properties));
    }
}
