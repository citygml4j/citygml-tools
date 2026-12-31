/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.statistics;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.citygml4j.tools.CityGMLTestDataset.*;
import static org.junit.jupiter.api.Assertions.*;

public class StatsCommandTest {
    private static final String ENVELOPE = """
            <gml:boundedBy>
              <gml:Envelope srsName="EPSG:25832" srsDimension="3">
                <gml:lowerCorner>-100 -100 -100</gml:lowerCorner>
                <gml:upperCorner>900 900 900</gml:upperCorner>
              </gml:Envelope>
            </gml:boundedBy>
            """;

    @TempDir
    Path tempDir;

    @Test
    void globalAppearancesAreCountedOnceForSelectedObjects() throws Exception {
        String members = building("B1", multiSurface(2, member(polygon("P1"))) + multiSurface(3, member(polygon("P2"))))
                + building("B2", multiSurface(2, member(polygon("P3"))))
                + globalAppearance(String.join("</app:surfaceDataMember><app:surfaceDataMember>",
                material("P1"), material("P2"), material("P3")))
                + globalAppearance(material("P3"));

        JsonNode report = stats(members, "-i", "B1");
        assertEquals(1, report.at("/objectCount/bldg:Building").asInt());
        assertEquals(1, report.at("/appearanceCount/app:Appearance").asInt());
        assertEquals(2, report.at("/appearanceCount/app:X3DMaterial").asInt());
        assertTrue(report.at("/appearance/hasGlobalAppearances").asBoolean());

        report = stats(members);
        assertEquals(2, report.at("/appearanceCount/app:Appearance").asInt());
        assertEquals(4, report.at("/appearanceCount/app:X3DMaterial").asInt());
    }

    @Test
    void globalAppearancesOfTemplatesAreFoundForSelectedObjects() throws Exception {
        String members = tree("V1", "<core:relativeGMLGeometry>%s</core:relativeGMLGeometry>".formatted(polygon("T")))
                + tree("V2", "<core:relativeGMLGeometry xlink:href=\"#T\"/>")
                + globalAppearance(material("T"));

        for (String id : List.of("V1", "V2", "V1,V2")) {
            JsonNode report = stats(members, "-i", id);
            assertTrue(report.at("/appearance/hasMaterials").asBoolean(), id);
            assertEquals(1, report.at("/appearanceCount/app:Appearance").asInt(), id);
            assertEquals(1, report.at("/appearanceCount/app:X3DMaterial").asInt(), id);
        }
    }

    @Test
    void extentIsComputedForSelectedObjects() throws Exception {
        String members = building("B", multiSurface(2, member(polygon("P"))));

        assertEquals(-100, stats(members).at("/extent/0").asDouble());
        JsonNode extent = stats(members, "-i", "B").path("extent");
        assertEquals(6, extent.size());
        assertTrue(extent.get(0).asDouble() >= 0);
        assertTrue(extent.get(3).asDouble() < 900);
    }

    @Test
    void extentIncludesSharedTemplates() throws Exception {
        String template = "<core:relativeGMLGeometry><gml:MultiSurface gml:id=\"M\">" + member(polygon("P"))
                + "</gml:MultiSurface></core:relativeGMLGeometry>";
        String reference = "<core:relativeGMLGeometry xlink:href=\"#M\"/>";
        String identity = "1 0 0 0 0 1 0 0 0 0 1 0 0 0 0 1";
        String rotated = "0 -5000 0 0 5000 0 0 0 0 0 1 0 0 0 0 1";

        JsonNode extent = stats(tree("T1", template) + tree("T2", reference).replace(identity, rotated), "-c").path("extent");
        assertEquals(6, extent.size());
        assertEquals(stats(tree("T1", template) + tree("T2", template).replace(identity, rotated), "-c").path("extent"), extent);
        assertNotEquals(stats(tree("T1", template), "-c").path("extent"), extent);
    }

    @Test
    void reliefLodsAreReported() throws Exception {
        JsonNode report = stats("""
                <core:cityObjectMember>
                  <dem:ReliefFeature gml:id="R">
                    <dem:lod>2</dem:lod>
                    <dem:reliefComponent>
                      <dem:MassPointRelief gml:id="M">
                        <dem:lod>2</dem:lod>
                        <dem:reliefPoints>
                          <gml:MultiPoint>
                            <gml:pointMember><gml:Point><gml:pos srsDimension="3">0 0 0</gml:pos></gml:Point></gml:pointMember>
                          </gml:MultiPoint>
                        </dem:reliefPoints>
                      </dem:MassPointRelief>
                    </dem:reliefComponent>
                  </dem:ReliefFeature>
                </core:cityObjectMember>
                """);

        assertEquals("[2]", report.at("/geometry/lods").toString());
        assertEquals(1, report.at("/objectCount/dem:MassPointRelief").asInt());
        assertEquals(1, report.at("/geometryCount/gml:MultiPoint").asInt());
    }

    @Test
    void genericAttributesAreListedByFeatureType() throws Exception {
        String set = """
                <gen:genericAttributeSet name="outer">
                  <gen:genericAttributeSet name="inner">%s</gen:genericAttributeSet>
                </gen:genericAttributeSet>
                """;
        String members = building("B1", attribute("string", "height", "a") + set.formatted(attribute("int", "count", "1"))
                + "<bldg:consistsOfBuildingPart><bldg:BuildingPart gml:id=\"BP\">" + attribute("int", "part", "1")
                + "</bldg:BuildingPart></bldg:consistsOfBuildingPart>")
                + building("B2", attribute("double", "height", "1.5") + attribute("string", "outer.inner", "a"));

        for (String option : List.of("-c", "-t", "-H")) {
            JsonNode attributes = stats(members, option).path("genericAttributes");
            assertEquals("""
                    {"bldg:Building":{\
                    "height":{"types":["DoubleAttribute","StringAttribute"]},\
                    "outer":{"types":["GenericAttributeSet"],"members":{\
                    "inner":{"types":["GenericAttributeSet"],"members":{\
                    "count":{"types":["IntAttribute"]}}}}},\
                    "outer.inner":{"types":["StringAttribute"]}},\
                    "bldg:BuildingPart":{"part":{"types":["IntAttribute"]}}}""", attributes.toString());
        }
    }

    @Test
    void genericAttributesAreMergedInSummary() throws Exception {
        String set = "<gen:genericAttributeSet name=\"set\">%s</gen:genericAttributeSet>";
        Path input = Files.createDirectory(tempDir.resolve("input"));
        write(input.resolve("a.gml"), building("B1", set.formatted(attribute("string", "a", "x"))));
        write(input.resolve("b.gml"), building("B2", set.formatted(attribute("int", "a", "1")
                + attribute("int", "b", "1"))));
        Path summary = tempDir.resolve("new").resolve("folder").resolve("summary.json");

        assertEquals(CommandLine.ExitCode.OK, execute("stats", "-r", summary.toString(), input.toString()));
        assertEquals("""
                {"types":["GenericAttributeSet"],"members":{\
                "a":{"types":["IntAttribute","StringAttribute"]},\
                "b":{"types":["IntAttribute"]}}}""",
                read(summary).at("/genericAttributes/bldg:Building/set").toString());
        assertEquals("""
                {"types":["GenericAttributeSet"],"members":{"a":{"types":["StringAttribute"]}}}""",
                read(input.resolve("a__statistics.json")).at("/genericAttributes/bldg:Building/set").toString());
    }

    @Test
    void appearancesOfImplicitGeometriesAreCounted() throws Exception {
        Path input = tempDir.resolve("input.gml");
        Files.writeString(input, """
                <core:CityModel xmlns:core="http://www.opengis.net/citygml/3.0"
                                xmlns:veg="http://www.opengis.net/citygml/vegetation/3.0"
                                xmlns:app="http://www.opengis.net/citygml/appearance/3.0"
                                xmlns:gml="http://www.opengis.net/gml/3.2">
                  <core:cityObjectMember>
                    <veg:SolitaryVegetationObject gml:id="V">
                      <core:lod2ImplicitRepresentation>
                        <core:ImplicitGeometry gml:id="I">
                          <core:relativeGeometry>%s</core:relativeGeometry>
                          <core:appearance>
                            <app:Appearance gml:id="A">
                              <app:theme>summer</app:theme>
                              <app:surfaceData>%s</app:surfaceData>
                            </app:Appearance>
                          </core:appearance>
                        </core:ImplicitGeometry>
                      </core:lod2ImplicitRepresentation>
                    </veg:SolitaryVegetationObject>
                  </core:cityObjectMember>
                </core:CityModel>
                """.formatted(polygon("P"), MATERIAL));

        assertEquals(CommandLine.ExitCode.OK, execute("stats", input.toString()));
        JsonNode report = read(tempDir.resolve("input__statistics.json"));
        assertEquals("{\"app:Appearance\":1,\"app:X3DMaterial\":1}", report.path("appearanceCount").toString());
        assertEquals("[\"summer\"]", report.at("/appearance/themes").toString());
        assertFalse(report.at("/appearance/hasGlobalAppearances").asBoolean());
        assertEquals(APP, report.at("/modules/app").asString());
    }

    @Test
    void allFeatureMembersAreTopLevel() throws Exception {
        String members = """
                <gml:featureMembers>
                  <bldg:Building gml:id="B1">
                    <bldg:consistsOfBuildingPart><bldg:BuildingPart gml:id="BP"/></bldg:consistsOfBuildingPart>
                  </bldg:Building>
                  <bldg:Building gml:id="B2"/>
                  %s
                </gml:featureMembers>
                """.formatted(appearance(MATERIAL));

        JsonNode report = stats(members, "-t");
        assertEquals("{\"bldg:Building\":2}", report.path("objectCount").toString());
        assertTrue(report.at("/appearance/hasGlobalAppearances").asBoolean());
    }

    @Test
    void reportsMustNotOverwriteEachOther() throws Exception {
        Path input = Files.createDirectory(tempDir.resolve("input"));
        write(input.resolve("a.gml"), building("B1", ""));
        write(input.resolve("a.xml"), building("B2", ""));

        assertEquals(CommandLine.ExitCode.SOFTWARE, execute("stats", input.toString()));
        assertFalse(Files.exists(input.resolve("a__statistics.json")));
        assertEquals(CommandLine.ExitCode.OK, execute("stats", "--no-json-report", input.toString()));
        assertFalse(Files.exists(input.resolve("a__statistics.json")));
    }

    private JsonNode stats(String members, String... options) throws Exception {
        Path input = tempDir.resolve("input.gml");
        write(input, members);

        List<String> args = new ArrayList<>(List.of("stats"));
        args.addAll(List.of(options));
        args.add(input.toString());
        assertEquals(CommandLine.ExitCode.OK, execute(args.toArray(new String[0])));

        return read(tempDir.resolve("input__statistics.json"));
    }

    private JsonNode read(Path file) {
        return new ObjectMapper().readTree(file.toFile());
    }

    private void write(Path file, String members) throws Exception {
        Files.writeString(file, """
                <core:CityModel xmlns:core="http://www.opengis.net/citygml/2.0"
                                xmlns:bldg="http://www.opengis.net/citygml/building/2.0"
                                xmlns:app="http://www.opengis.net/citygml/appearance/2.0"
                                xmlns:dem="http://www.opengis.net/citygml/relief/2.0"
                                xmlns:gen="http://www.opengis.net/citygml/generics/2.0"
                                xmlns:veg="http://www.opengis.net/citygml/vegetation/2.0"
                                xmlns:gml="http://www.opengis.net/gml"
                                xmlns:xlink="http://www.w3.org/1999/xlink">%s%s</core:CityModel>
                """.formatted(ENVELOPE, members));
    }

    private String building(String id, String content) {
        return """
                <core:cityObjectMember>
                  <bldg:Building gml:id="%s">%s</bldg:Building>
                </core:cityObjectMember>
                """.formatted(id, content);
    }

    private String tree(String id, String template) {
        return """
                <core:cityObjectMember>
                  <veg:SolitaryVegetationObject gml:id="%s">
                    <veg:lod2ImplicitRepresentation>
                      <core:ImplicitGeometry>
                        <core:transformationMatrix>1 0 0 0 0 1 0 0 0 0 1 0 0 0 0 1</core:transformationMatrix>
                        %s
                        <core:referencePoint>
                          <gml:Point><gml:pos srsDimension="3">0 0 0</gml:pos></gml:Point>
                        </core:referencePoint>
                      </core:ImplicitGeometry>
                    </veg:lod2ImplicitRepresentation>
                  </veg:SolitaryVegetationObject>
                </core:cityObjectMember>
                """.formatted(id, template);
    }

    private String material(String target) {
        return MATERIAL.replace("#P", "#" + target);
    }

    private String attribute(String type, String name, String value) {
        return "<gen:%1$sAttribute name=\"%2$s\"><gen:value>%3$s</gen:value></gen:%1$sAttribute>"
                .formatted(type, name, value);
    }
}
