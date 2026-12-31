/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.cityjson;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import picocli.CommandLine;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static org.citygml4j.tools.CityGMLTestDataset.*;
import static org.junit.jupiter.api.Assertions.*;

public class ToCityJSONCommandTest {
    private static final String INSTANCE = "\"type\":\"GeometryInstance\"";
    private static final String EPSG_25832 = "\"referenceSystem\":\"http://www.opengis.net/def/crs/EPSG/0/25832\"";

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
    void templatesWithoutIdAreKeptInJsonLines() throws Exception {
        String result = convert(globalAppearance(MATERIAL) + group("F1")
                + furniture("F1", 1, template(""), 100) + furniture("F2", 1, template(""), 200), "-l");

        assertEquals(2, count(result, INSTANCE));
        assertTrue(result.contains("\"template\":0"));
        assertTrue(result.contains("\"template\":1"));
    }

    @Test
    void lod4TemplatesAreWrittenAsLod3() throws Exception {
        String members = furniture("F", 4, template("T"), 100);

        for (String result : List.of(convert(members), convert(members, "-l"))) {
            assertTrue(result.contains("\"lod\":\"3\""));
            assertFalse(result.contains("\"lod\":\"4\""));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "EPSG:4326", "urn:adv:crs:ETRS89_UTM32*DE_DHHN2016_NH"})
    void epsgOptionTakesPrecedence(String srsName) throws Exception {
        String envelope = srsName.isEmpty() ? "" : envelope(srsName);

        assertTrue(convert(envelope + building("A", ""), "--epsg", "25832").contains(EPSG_25832));
        assertTrue(convert(building("A", envelope), "--epsg", "25832").contains(EPSG_25832));
    }

    @Test
    void referenceSystemIsTakenFromInputFile() throws Exception {
        assertTrue(convert(envelope("EPSG:25832") + building("A", "")).contains(EPSG_25832));
        assertTrue(convert(building("A", envelope("EPSG:25832"))).contains(EPSG_25832));
        assertTrue(convert(building("A", "") + building("B", multiSurface(2, member(polygon("P"))))
                .replace("<gml:MultiSurface", "<gml:MultiSurface srsName=\"EPSG:25832\"")).contains(EPSG_25832));
    }

    @Test
    void metadataIsWrittenForCityObjectGroupsOnly() throws Exception {
        assertTrue(convert(envelope("EPSG:25832") + group("A")).contains(EPSG_25832));
    }

    @Test
    void computedExtentIncludesTemplates() throws Exception {
        String members = envelope("EPSG:25832")
                + furniture("F1", 1, "<core:relativeGMLGeometry xlink:href=\"#T\"/>", 100)
                + furniture("F2", 1, template("T"), 50);
        String extent = "\"geographicalExtent\":[50.0,0.0,0.0,101.0,1.0,0.0]";

        assertTrue(convert(members, "-c").contains(extent));
        assertTrue(convert(members, "-c", "-l").contains(extent));
        assertFalse(convert(members).contains(extent));
    }

    @Test
    void inputFilesWithSameOutputFileAreRejected() throws Exception {
        write("a.gml", building("A", ""));
        write("a.xml", building("B", ""));

        assertNotEquals(CommandLine.ExitCode.OK, execute("to-cityjson", inputDir.toString()));
        assertFalse(Files.exists(inputDir.resolve("a.json")));
    }

    @Test
    void inputFileIsNotOverwritten() throws Exception {
        Path input = write("a.json", building("A", ""));
        String content = Files.readString(input);

        assertNotEquals(CommandLine.ExitCode.OK, execute("to-cityjson", input.toString()));
        assertNotEquals(CommandLine.ExitCode.OK, execute("to-cityjson", glob("*.json")));
        assertEquals(content, Files.readString(input));

        assertEquals(CommandLine.ExitCode.OK, execute("to-cityjson", "-o", outputDir.toString(), input.toString()));
        assertTrue(Files.exists(outputDir.resolve("a.json")));
    }

    @Test
    void existingOutputFilesAreSkippedAsInput() throws Exception {
        write("a.gml", building("A", ""));

        assertEquals(CommandLine.ExitCode.OK, execute("to-cityjson", glob("*")));
        assertEquals(CommandLine.ExitCode.OK, execute("to-cityjson", glob("*")));
        assertTrue(Files.readString(inputDir.resolve("a.json")).contains("\"A\""));
    }

    @ParameterizedTest
    @ValueSource(strings = {"--vertex-precision=-1", "--vertex-precision=12", "--template-precision=12",
            "--height-precision=-1", "--height-precision=12",
            "--texture-vertex-precision=-1"})
    void invalidPrecisionIsRejected(String option) throws Exception {
        Path input = write("a.gml", building("A", ""));

        assertEquals(CommandLine.ExitCode.USAGE, execute("to-cityjson", option, input.toString()));
    }

    @Test
    void heightsUseTheirOwnPrecision() throws Exception {
        String members = building("A", multiSurface(2, member(polygon("P")
                .replace("0 0 0 1 0 0 1 1 0 0 1 0 0 0 0", "0 0 5.1234 1.1234 0 5.1234 1.1234 1 5.1234 0 0 5.1234"))));

        for (String option : List.of("-c", "-cl")) {
            String result = convert(members, option, "--height-precision", "1");
            assertTrue(result.contains("\"scale\":[0.001,0.001,0.1]"));
            assertTrue(result.contains("\"geographicalExtent\":[0.0,0.0,5.1,1.123,1.0,5.1]"));

            result = convert(members, option, "--vertex-precision", "2");
            assertTrue(result.contains("\"scale\":[0.01,0.01,0.01]"));
            assertTrue(result.contains("\"geographicalExtent\":[0.0,0.0,5.12,1.12,1.0,5.12]"));
        }
    }

    @Test
    void droppedGeometriesAreReported() throws Exception {
        String lods = building("A", multiSurface(3, member(polygon("P"))) + multiSurface(4, member(polygon("Q"))));
        String reference = building("B", multiSurface(2, reference("P")));
        String libraryObject = furniture("F", 1, "<core:libraryObject>x.dae</core:libraryObject>", 0);

        String log = log(lods + reference + libraryObject);
        assertTrue(log.contains("LoD4 geometries of 1 city object(s)"));
        assertTrue(log.contains("references to 1 geometry object(s)"));
        assertTrue(log.contains("1 library object(s)"));

        log = log(building("A", multiSurface(4, member(polygon("P"))) + multiSurface(2, reference("P")))
                + furniture("F1", 1, "<core:relativeGMLGeometry xlink:href=\"#T\"/>", 0)
                + furniture("F2", 1, template("T"), 0));
        assertFalse(log.contains("Skipped"), log);
    }

    @Test
    void lod4IsOnlyReportedIfSkipped() throws Exception {
        String geometry = "<bldg:lod%1$dGeometry><gml:MultiSurface>" + member(polygon("P%1$d"))
                + "</gml:MultiSurface></bldg:lod%1$dGeometry>";
        String implicitGeometry = """
                <bldg:lod%1$dImplicitRepresentation>
                  <core:ImplicitGeometry>
                    <core:transformationMatrix>1 0 0 0 0 1 0 0 0 0 1 0 0 0 0 1</core:transformationMatrix>
                    <core:relativeGMLGeometry><gml:MultiSurface gml:id="T%1$d">""" + member(polygon("Q%1$d")) + """
                    </gml:MultiSurface></core:relativeGMLGeometry>
                    <core:referencePoint><gml:Point><gml:pos srsDimension="3">0 0 0</gml:pos></gml:Point></core:referencePoint>
                  </core:ImplicitGeometry>
                </bldg:lod%1$dImplicitRepresentation>""";
        String installation = "<bldg:outerBuildingInstallation><bldg:BuildingInstallation gml:id=\"I\">%s"
                + "</bldg:BuildingInstallation></bldg:outerBuildingInstallation>";

        for (String content : List.of(implicitGeometry.formatted(3) + geometry.formatted(4),
                geometry.formatted(3) + implicitGeometry.formatted(4))) {
            String log = log(building("A", installation.formatted(content)));
            assertFalse(log.contains("Skipped"), log);
        }

        for (String content : List.of(geometry.formatted(3) + geometry.formatted(4),
                implicitGeometry.formatted(3) + implicitGeometry.formatted(4))) {
            assertTrue(log(building("A", installation.formatted(content))).contains("LoD4 geometries of 1 city object(s)"));
        }
    }

    @Test
    void duplicateIdsAreReported() throws Exception {
        String installation = "<bldg:outerBuildingInstallation><bldg:BuildingInstallation gml:id=\"A\"/></bldg:outerBuildingInstallation>";

        assertTrue(log(building("A", "") + building("A", installation)).contains("Found 2 city object(s) with an ID"));
        assertFalse(log(building("A", "") + building("A", ""), "-l").contains("with an ID"));
        assertTrue(log(building("A", installation), "-l").contains("Found 1 city object(s) with an ID"));
    }

    @Test
    void duplicateIdsOfSemanticSurfacesAreNotReported() throws Exception {
        String wall = "<bldg:boundedBy><bldg:WallSurface gml:id=\"W\"/></bldg:boundedBy>";

        assertFalse(log(building("A", wall) + building("B", wall)).contains("with an ID"));
    }

    private String log(String members, String... options) throws Exception {
        Path logFile = tempDir.resolve("log.txt");
        Files.deleteIfExists(logFile);
        List<String> args = new ArrayList<>(List.of(options));
        args.addAll(List.of("--log-file", logFile.toString()));
        convert(members, args.toArray(new String[0]));
        return Files.readString(logFile);
    }

    private String convert(String members, String... options) throws Exception {
        Path input = write("city.gml", members);
        List<String> args = new ArrayList<>(List.of("to-cityjson", "-o", outputDir.toString()));
        args.addAll(List.of(options));
        args.add(input.toString());

        assertEquals(CommandLine.ExitCode.OK, execute(args.toArray(new String[0])));
        return Files.readString(outputDir.resolve(args.contains("-l") || args.contains("-cl") ? "city.jsonl" : "city.json"));
    }

    private Path write(String name, String members) throws Exception {
        return Files.writeString(inputDir.resolve(name), """
                <core:CityModel xmlns:core="http://www.opengis.net/citygml/2.0"
                                xmlns:bldg="http://www.opengis.net/citygml/building/2.0"
                                xmlns:frn="http://www.opengis.net/citygml/cityfurniture/2.0"
                                xmlns:grp="http://www.opengis.net/citygml/cityobjectgroup/2.0"
                                xmlns:app="http://www.opengis.net/citygml/appearance/2.0"
                                xmlns:gml="http://www.opengis.net/gml"
                                xmlns:xlink="http://www.w3.org/1999/xlink">%s</core:CityModel>
                """.formatted(members));
    }

    private String glob(String pattern) {
        return inputDir + inputDir.getFileSystem().getSeparator() + pattern;
    }

    private static int count(String text, String part) {
        return text.split(Pattern.quote(part), -1).length - 1;
    }

    private static String building(String id, String content) {
        return """
                <core:cityObjectMember>
                  <bldg:Building gml:id="%s">%s</bldg:Building>
                </core:cityObjectMember>
                """.formatted(id, content);
    }

    private static String group(String member) {
        return """
                <core:cityObjectMember>
                  <grp:CityObjectGroup gml:id="G">
                    <grp:groupMember xlink:href="#%s"/>
                  </grp:CityObjectGroup>
                </core:cityObjectMember>
                """.formatted(member);
    }

    private static String envelope(String srsName) {
        return """
                <gml:boundedBy>
                  <gml:Envelope srsName="%s" srsDimension="3">
                    <gml:lowerCorner>0 0 0</gml:lowerCorner>
                    <gml:upperCorner>9 9 9</gml:upperCorner>
                  </gml:Envelope>
                </gml:boundedBy>
                """.formatted(srsName);
    }

    private static String furniture(String id, int lod, String geometry, int x) {
        return """
                <core:cityObjectMember>
                  <frn:CityFurniture gml:id="%1$s">
                    <frn:lod%2$dImplicitRepresentation>
                      <core:ImplicitGeometry>
                        <core:transformationMatrix>1 0 0 0 0 1 0 0 0 0 1 0 0 0 0 1</core:transformationMatrix>
                        %3$s
                        <core:referencePoint>
                          <gml:Point><gml:pos srsDimension="3">%4$d 0 0</gml:pos></gml:Point>
                        </core:referencePoint>
                      </core:ImplicitGeometry>
                    </frn:lod%2$dImplicitRepresentation>
                  </frn:CityFurniture>
                </core:cityObjectMember>
                """.formatted(id, lod, geometry, x);
    }

    private static String template(String id) {
        return "<core:relativeGMLGeometry><gml:MultiSurface" + (id.isEmpty() ? "" : " gml:id=\"" + id + "\"") + ">"
                + member(polygon("T" + id)) + "</gml:MultiSurface></core:relativeGMLGeometry>";
    }
}
