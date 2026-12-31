/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.subset;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import picocli.CommandLine;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.citygml4j.tools.CityGMLTestDataset.*;
import static org.junit.jupiter.api.Assertions.*;

public class SubsetCommandTest {
    private static final String BUILDINGS = building("A", 0) + building("B", 10) + building("C", 20);
    private static final String BOX_A_B = "--bbox=-1,-1,11,2";

    @TempDir
    Path tempDir;
    private Path input;
    private Path output;

    @BeforeEach
    void setUp() {
        input = tempDir.resolve("city.gml");
        output = tempDir.resolve("output");
    }

    @ParameterizedTest
    @CsvSource({"subset help group, citygml-tools subset group", "subset group -h, citygml-tools subset group",
            "subset group --name=x --help, citygml-tools subset group",
            "subset help, citygml-tools subset [OPTIONS]",
            "help subset, citygml-tools subset [OPTIONS]"})
    void helpShowsUsageOfRequestedCommand(String command, String usage) throws Exception {
        PrintStream out = System.out;
        ByteArrayOutputStream help = new ByteArrayOutputStream();
        System.setOut(new PrintStream(help, true, StandardCharsets.UTF_8));
        try {
            assertEquals(CommandLine.ExitCode.OK, execute(command.split(" ")));
        } finally {
            System.setOut(out);
        }

        assertTrue(help.toString(StandardCharsets.UTF_8).startsWith("Usage: " + usage));
    }

    @Test
    void missingInputFileIsReportedForGroups() throws Exception {
        assertEquals(CommandLine.ExitCode.USAGE, execute("subset", "group"));
    }

    @Test
    void overwriteWithSingleGroupReplacesInput() throws Exception {
        write(BUILDINGS);

        assertEquals(CommandLine.ExitCode.OK, execute("subset", "--overwrite", input.toString(), "group", "--id", "A"));
        assertEquals(List.of("A"), ids(parse(input)));
    }

    @Test
    void clashingGroupNamesAreRejected() throws Exception {
        write(BUILDINGS);

        assertUsageError("group", "--id", "A", "--name", "2", "group", "--id", "B");
        assertUsageError("group", "--id", "A", "--name", "x", "group", "--id", "B", "--name", "X");
    }

    @ParameterizedTest
    @ValueSource(strings = {"a/b", "a\\b", " "})
    void invalidGroupNamesAreRejected(String name) throws Exception {
        write(BUILDINGS);

        assertUsageError("group", "--id", "A", "--name", name);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Bulding", "bldg:Bulding", "foo:Building", "building", "Building,Raod"})
    void unknownTypeNamesAreRejected(String typeName) throws Exception {
        write(BUILDINGS);

        assertUsageError("--type-name", typeName);
        assertUsageError("group", "--type-name", typeName);
    }

    @ParameterizedTest
    @ValueSource(strings = {"Building", "bldg:Building", "x:Building"})
    void knownTypeNamesAreAccepted(String typeName) throws Exception {
        write(BUILDINGS + group("G", "A"));

        assertEquals(List.of("A", "B", "C"), ids(subset("--type-name", typeName,
                "--namespace", "x=http://www.opengis.net/citygml/building/2.0")));
    }

    @Test
    void boundingBoxSupportsImplicitGeometryWithoutTemplate() throws Exception {
        write(furniture("F1", "<core:libraryObject>x.dae</core:libraryObject>", "")
                + furniture("F2", "<core:relativeGMLGeometry xlink:href=\"#UNKNOWN\"/>", "")
                + building("A", 0));

        assertTrue(ids(subset(BOX_A_B)).contains("A"));
    }

    @Test
    void referencePointWithOtherReferenceSystemIsRejected() throws Exception {
        String template = "<core:relativeGMLGeometry>" + polygon("T") + "</core:relativeGMLGeometry>";
        write(envelope("EPSG:25832")
                + furniture("F1", template, "urn:ogc:def:crs:EPSG::25832")
                + furniture("F2", template.replace("\"T", "\"U"), "EPSG:4326"));

        assertEquals(List.of("F1"), ids(subset(BOX_A_B)));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "EPSG:25832 | urn:ogc:def:crs:EPSG::25832 | true",
            "EPSG:25832 | http://www.opengis.net/def/crs/EPSG/0/25832 | true",
            "urn:ogc:def:crs,crs:EPSG::25832,crs:EPSG::7837 | epsg:25832 | true",
            "EPSG:25832 | EPSG:4326 | false",
            "local | local | true",
            "local | other | false"
    })
    void referenceSystemsAreComparedByCode(String root, String geometry, boolean expected) throws Exception {
        write(envelope(root) + building("A", 0).replace("<gml:MultiSurface", "<gml:MultiSurface srsName=\"" + geometry + "\""));

        assertEquals(expected ? List.of("A") : List.of(), ids(subset(BOX_A_B)));
    }

    @Test
    void inputEncodingIsUsedForGlobalObjects() throws Exception {
        String theme = "gr\u00fcn";
        Files.write(input, document(building("A", 0)
                + globalAppearance(material("A")).replace(">theme<", ">" + theme + "<"))
                .getBytes(StandardCharsets.ISO_8859_1));

        Document document = subset("--input-encoding", "ISO-8859-1");
        assertTrue(elements(document, "*", "theme").stream()
                .anyMatch(element -> theme.equals(element.getTextContent())));
    }

    @Test
    void appearancesOfObjectsBeyondLimitAreRemoved() throws Exception {
        write(BUILDINGS + globalAppearance(material("A")) + globalAppearance(material("B"))
                + globalAppearance(material("C")));

        assertSubset(subset("--limit", "1"), List.of("A"), List.of("PA"));
        assertSubset(subset("--limit", "1", "--start-index", "1"), List.of("B"), List.of("PB"));
        assertSubset(subset("--limit", "0"), List.of(), List.of());
    }

    @Test
    void appearancesOfSolidsAreRemoved() throws Exception {
        String solid = "<bldg:lod1Solid><gml:Solid gml:id=\"S\"/></bldg:lod1Solid>";
        write("<core:cityObjectMember><bldg:Building gml:id=\"A\">" + solid + "</bldg:Building></core:cityObjectMember>"
                + "<core:cityObjectMember><bldg:Building gml:id=\"B\"/></core:cityObjectMember>"
                + globalAppearance(MATERIAL.replace("#P", "#S")));

        assertSubset(subset("--id", "B"), List.of("B"), List.of());
        assertSubset(subset("--id", "A"), List.of("A"), List.of("S"));
    }

    @Test
    void duplicatesDoNotUseUpLimit() throws Exception {
        write(BUILDINGS);

        run("-d", "first", "group", "--id", "A", "group", "--type-name", "Building", "--limit", "1");
        assertEquals(List.of("A"), ids(result("city_1.gml")));
        assertEquals(List.of("B"), ids(result("city_2.gml")));
    }

    @Test
    void cityObjectGroupsAreWrittenOnceInFirstMode() throws Exception {
        write(BUILDINGS + group("G", "A", "B"));

        run("-d", "first", "group", "--id", "A", "group", "group");
        assertEquals(List.of("A"), ids(result("city_1.gml")));
        assertEquals(List.of("B", "C", "G"), ids(result("city_2.gml")));
        assertEquals(List.of("B"), members(result("city_2.gml"), "G"));
        assertEquals(List.of(), ids(result("city_3.gml")));

        run("group", "group");
        assertEquals(List.of("A", "B", "C", "G"), ids(result("city_1.gml")));
        assertEquals(List.of("A", "B", "C", "G"), ids(result("city_2.gml")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"intersects", "within"})
    void boundingBoxKeepsGroupsWithMatchingMembers(String mode) throws Exception {
        write(BUILDINGS + group("G", "B", "C") + group("H", "C"));

        Document document = subset(BOX_A_B, "--bbox-mode", mode);
        assertEquals(List.of("A", "B", "G"), ids(document));
        assertEquals(List.of("B"), members(document, "G"));

        document = subset(BOX_A_B, "--bbox-mode", mode, "--no-remove-group-members");
        assertEquals(List.of("A", "B", "G"), ids(document));
        assertEquals(List.of("B", "C"), members(document, "G"));
    }

    @Test
    void boundingBoxKeepsNestedGroupsInAnyOrder() throws Exception {
        for (String groups : List.of(
                group("G", "H") + group("H", "I") + group("I", "A") + group("J", "K") + group("K", "J", "C"),
                group("I", "A") + group("H", "I") + group("G", "H") + group("K", "J", "C") + group("J", "K"))) {
            write(BUILDINGS + groups);
            assertEquals(List.of("A", "B", "G", "H", "I"), ids(subset(BOX_A_B)).stream().sorted().toList());
        }
    }

    @Test
    void boundingBoxKeepsGroupsWithNestedMembers() throws Exception {
        write(building("A", 0).replace("</bldg:Building>", """
                <bldg:consistsOfBuildingPart>
                  <bldg:BuildingPart gml:id="PART"/>
                </bldg:consistsOfBuildingPart>
                </bldg:Building>
                """) + group("G", "PART"));

        assertEquals(List.of("PART"), members(subset(BOX_A_B), "G"));
    }

    @Test
    void groupsWithoutResolvableMembersAreRemovedByBoundingBox() throws Exception {
        write(BUILDINGS + group("G", "UNKNOWN") + group("H", "A", "UNKNOWN"));

        for (String[] options : List.of(new String[]{BOX_A_B}, new String[]{"--bbox=9,-1,30,2", "--invert"})) {
            Document document = subset(options);
            assertFalse(ids(document).contains("G"));
            assertEquals(List.of("A", "UNKNOWN"), members(document, "H"));
        }
    }

    @Test
    void typeAndIdFiltersStillApplyToGroups() throws Exception {
        write(BUILDINGS + group("G", "A"));

        assertEquals(List.of("A", "B"), ids(subset(BOX_A_B, "--type-name", "Building")));
        assertEquals(List.of("A"), ids(subset(BOX_A_B, "--id", "A")));
        assertEquals(List.of("A", "G"), ids(subset(BOX_A_B, "--id", "A,G")));
    }

    @Test
    void removedReferencesAreReported() throws Exception {
        write(building("A", 0) + building("B", 10).replace("</gml:MultiSurface>",
                reference("PA") + reference("UNKNOWN") + "</gml:MultiSurface>"));

        assertRemovedReferences(1, "--id", "B");
        assertRemovedReferences(0, "--id", "A");
        assertRemovedReferences(0);
        assertRemovedReferences(1, "--type-name", "Building", "--start-index", "1");
    }

    @Test
    void removedReferencesBeyondLimitAreReported() throws Exception {
        write(building("B", 10).replace("</gml:MultiSurface>", reference("PA") + "</gml:MultiSurface>")
                + building("A", 0));

        assertRemovedReferences(1, "--limit", "1");
    }

    private void assertRemovedReferences(int expected, String... options) throws Exception {
        Path logFile = Files.createTempFile(tempDir, "log", ".log");
        List<String> args = new ArrayList<>(List.of("--log-level", "debug", "--log-file", logFile.toString()));
        args.addAll(List.of(options));
        subset(args.toArray(String[]::new));

        String log = Files.readString(logFile);
        assertEquals(expected, log.lines().filter(line -> line.contains("still referenced geometry: 'PA'")).count());
        assertEquals(expected != 0, log.contains("unresolvable references to 1 removed geometry"));
    }

    private void assertSubset(Document document, List<String> ids, List<String> targets) {
        assertEquals(ids, ids(document));
        assertEquals(targets, elements(document, "*", "target").stream()
                .map(element -> element.getTextContent().trim().substring(1))
                .toList());
    }

    private void assertUsageError(String... options) throws Exception {
        assertEquals(CommandLine.ExitCode.USAGE, execute(arguments(options)));
        assertFalse(Files.exists(output));
    }

    private Document subset(String... options) throws Exception {
        run(options);
        return result("city.gml");
    }

    private void run(String... options) throws Exception {
        assertEquals(CommandLine.ExitCode.OK, execute(arguments(options)));
    }

    private String[] arguments(String... options) {
        return Stream.concat(Stream.of("subset", "-o", output.toString(), input.toString()), Stream.of(options))
                .toArray(String[]::new);
    }

    private Document result(String fileName) throws Exception {
        return parse(output.resolve(fileName));
    }

    private void write(String members) throws Exception {
        Files.writeString(input, document(members));
    }

    private static List<String> ids(Document document) {
        return elements(document, "*", "cityObjectMember").stream()
                .map(member -> (Element) member.getElementsByTagNameNS("*", "*").item(0))
                .map(SubsetCommandTest::id)
                .toList();
    }

    private static List<String> members(Document document, String groupId) {
        return elements(document, "*", "groupMember").stream()
                .filter(member -> groupId.equals(id((Element) member.getParentNode())))
                .map(member -> member.getAttributeNS(XLINK, "href").substring(1))
                .toList();
    }

    private static String id(Element element) {
        return element.getAttributeNS("http://www.opengis.net/gml", "id");
    }

    private static String document(String members) {
        return """
                <core:CityModel xmlns:core="http://www.opengis.net/citygml/2.0"
                                xmlns:bldg="http://www.opengis.net/citygml/building/2.0"
                                xmlns:frn="http://www.opengis.net/citygml/cityfurniture/2.0"
                                xmlns:grp="http://www.opengis.net/citygml/cityobjectgroup/2.0"
                                xmlns:app="http://www.opengis.net/citygml/appearance/2.0"
                                xmlns:gml="http://www.opengis.net/gml"
                                xmlns:xlink="http://www.w3.org/1999/xlink">%s</core:CityModel>
                """.formatted(members);
    }

    private static String envelope(String srsName) {
        return """
                <gml:boundedBy>
                  <gml:Envelope srsName="%s" srsDimension="3">
                    <gml:lowerCorner>0 0 0</gml:lowerCorner>
                    <gml:upperCorner>30 1 0</gml:upperCorner>
                  </gml:Envelope>
                </gml:boundedBy>
                """.formatted(srsName);
    }

    private static String building(String id, int x) {
        return """
                <core:cityObjectMember>
                  <bldg:Building gml:id="%1$s">
                    <bldg:lod2MultiSurface>
                      <gml:MultiSurface>
                        <gml:surfaceMember>
                          <gml:Polygon gml:id="P%1$s">
                            <gml:exterior>
                              <gml:LinearRing>
                                <gml:posList srsDimension="3">%2$d 0 0 %3$d 0 0 %3$d 1 0 %2$d 1 0 %2$d 0 0</gml:posList>
                              </gml:LinearRing>
                            </gml:exterior>
                          </gml:Polygon>
                        </gml:surfaceMember>
                      </gml:MultiSurface>
                    </bldg:lod2MultiSurface>
                  </bldg:Building>
                </core:cityObjectMember>
                """.formatted(id, x, x + 1);
    }

    private static String furniture(String id, String geometry, String srsName) {
        return """
                <core:cityObjectMember>
                  <frn:CityFurniture gml:id="%s">
                    <frn:lod2ImplicitRepresentation>
                      <core:ImplicitGeometry>
                        <core:transformationMatrix>1 0 0 0 0 1 0 0 0 0 1 0 0 0 0 1</core:transformationMatrix>
                        %s
                        <core:referencePoint>
                          <gml:Point%s><gml:pos srsDimension="3">5 0 0</gml:pos></gml:Point>
                        </core:referencePoint>
                      </core:ImplicitGeometry>
                    </frn:lod2ImplicitRepresentation>
                  </frn:CityFurniture>
                </core:cityObjectMember>
                """.formatted(id, geometry, srsName.isEmpty() ? "" : " srsName=\"" + srsName + "\"");
    }

    private static String group(String id, String... members) {
        StringBuilder builder = new StringBuilder();
        for (String member : members) {
            builder.append("<grp:groupMember xlink:href=\"#").append(member).append("\"/>");
        }

        return """
                <core:cityObjectMember>
                  <grp:CityObjectGroup gml:id="%s">%s</grp:CityObjectGroup>
                </core:cityObjectMember>
                """.formatted(id, builder);
    }

    private static String material(String buildingId) {
        return MATERIAL.replace("#P", "#P" + buildingId);
    }
}
