/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.height;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

import static org.citygml4j.tools.CityGMLTestDataset.*;
import static org.junit.jupiter.api.Assertions.*;

public class ChangeHeightCommandTest {
    private static final String IDENTITY = "1 0 0 0 0 1 0 0 0 0 1 0 0 0 0 1";
    private static final String TEMPLATE = "<core:relativeGMLGeometry><gml:MultiSurface gml:id=\"T\">" +
            member(polygon("0 0 -2 1 0 -2 1 1 3 0 0 -2", 3)) + "</gml:MultiSurface></core:relativeGMLGeometry>";
    private static final String TEMPLATE_REFERENCE = "<core:relativeGMLGeometry xlink:href=\"#T\"/>";
    private static final String TEX_COORD_GEN = """
            <app:ParameterizedTexture>
              <app:imageURI>a.png</app:imageURI>
              <app:target uri="#P">
                <app:TexCoordGen><app:worldToTexture>1 0 0 0 0 0 2 1 0 0 0 1</app:worldToTexture></app:TexCoordGen>
              </app:target>
            </app:ParameterizedTexture>
            """;

    @TempDir
    Path tempDir;

    @Test
    void changesRelativeHeights() throws Exception {
        Document document = relative(5, envelope("0 0 10", "1 1 60") +
                building("A", envelope("0 0 10", "1 1 20") + surface(10, 20)) +
                building("B", surface(50, 60)) + group("G", envelope("0 0 10", "1 1 60"), "A", "B"));
        assertEquals(List.of(15.0, 15.0, 15.0), heights(document, "lowerCorner"));
        assertEquals(List.of(65.0, 25.0, 65.0), heights(document, "upperCorner"));
        assertEquals(List.of(15.0, 15.0, 25.0, 15.0, 55.0, 55.0, 65.0, 55.0), heights(document, "posList"));
    }

    @Test
    void changesAbsoluteHeightsAndExtents() throws Exception {
        Document document = absolute(5, envelope("0 0 10", "1 1 90") +
                group("H", envelope("0 0 10", "1 1 90"), "G") +
                group("G", envelope("0 0 10", "1 1 90"), "A", "BP") +
                building("A", surface(10, 20)) +
                building("B", surface(50, 60) + "<bldg:consistsOfBuildingPart><bldg:BuildingPart gml:id=\"BP\">" +
                        surface(70, 90) + "</bldg:BuildingPart></bldg:consistsOfBuildingPart>"));
        assertEquals(List.of(5.0, 5.0, 5.0), heights(document, "lowerCorner"));
        assertEquals(List.of(45.0, 45.0, 45.0), heights(document, "upperCorner"));
        assertEquals(List.of(5.0, 5.0, 15.0, 5.0, 25.0, 25.0, 45.0, 25.0, 5.0, 5.0, 15.0, 5.0).stream().sorted().toList(),
                heights(document, "posList").stream().sorted().toList());
    }

    @Test
    void groupExtentOnlyContainsMembers() throws Exception {
        Document document = absolute(0, envelope("0 0 10", "1 1 90") +
                building("A", surface(10, 20)) + building("B", surface(50, 90)) +
                group("G", envelope("0 0 10", "1 1 20"), "A"));
        assertEquals(List.of(0.0, 0.0), heights(document, "lowerCorner"));
        assertEquals(List.of(40.0, 10.0), heights(document, "upperCorner"));
    }

    @Test
    void cyclicGroupsAreSupported() throws Exception {
        Document document = absolute(0, building("A", surface(10, 20)) +
                group("G", envelope("0 0 10", "1 1 20"), "H") + group("H", "", "G", "A"));
        assertEquals(List.of(0.0), heights(document, "lowerCorner"));
        assertEquals(List.of(10.0), heights(document, "upperCorner"));
    }

    @Test
    void keepsObjectsWithoutGeometry() throws Exception {
        Document document = absolute(0, building("A", envelope("0 0 10", "1 1 20")) +
                building("B", surface(10, 20)) + building("C", multiSurface(2, reference("P"))) +
                group("G", "", "A"));
        assertEquals(List.of(10.0), heights(document, "lowerCorner"));
        assertEquals(List.of(0.0, 0.0, 10.0, 0.0), heights(document, "posList"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"relative", "absolute"})
    void emptyEnvelopeIsIgnored(String mode) throws Exception {
        Document document = change(mode, 5, building("A", "<gml:boundedBy><gml:Envelope/></gml:boundedBy>" +
                surface(0, 10)));
        assertEquals(List.of(5.0, 5.0, 15.0, 5.0), heights(document, "posList"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"relative", "absolute"})
    void keepsTwoDimensionalGeometries(String mode) throws Exception {
        Document document = change(mode, 5, building("A", envelope("0 0", "1 1") + """
                <bldg:lod0FootPrint><gml:MultiSurface>%s</gml:MultiSurface></bldg:lod0FootPrint>
                <bldg:address><core:Address><core:multiPoint><gml:MultiPoint><gml:pointMember><gml:Point>
                <gml:pos srsDimension="2">5 5</gml:pos></gml:Point></gml:pointMember></gml:MultiPoint>
                </core:multiPoint></core:Address></bldg:address>
                """.formatted(member(polygon("0 0 1 0 1 1 0 0", 2))) + surface(0, 10)));
        assertEquals(List.of(0.0, 0.0), values(document, "lowerCorner").getFirst());
        assertEquals(List.of(5.0, 5.0), values(document, "pos").getFirst());
        List<List<Double>> positions = values(document, "posList");
        assertEquals(2, positions.size());
        assertTrue(positions.contains(List.of(0.0, 0.0, 1.0, 0.0, 1.0, 1.0, 0.0, 0.0)));
        assertTrue(positions.contains(List.of(0.0, 0.0, 5.0, 1.0, 0.0, 5.0, 1.0, 1.0, 15.0, 0.0, 0.0, 5.0)));
    }

    @Test
    void twoDimensionalGeometriesDoNotDefineTheMinimum() throws Exception {
        Document document = absolute(5, building("A", "<bldg:lod0FootPrint><gml:MultiSurface>" +
                member(polygon("0 0 1 0 1 1 0 0", 2)) + "</gml:MultiSurface></bldg:lod0FootPrint>" + surface(100, 110)));
        assertTrue(values(document, "posList").contains(
                List.of(0.0, 0.0, 5.0, 1.0, 0.0, 5.0, 1.0, 1.0, 15.0, 0.0, 0.0, 5.0)));
    }

    @Test
    void keepsReferenceSystemOfPositions() throws Exception {
        Document document = relative(5, building("A", surface(10, 20)
                .replace("<gml:posList", "<gml:posList srsName=\"EPSG:25832\"")) +
                building("B", multiSurface(2, member("""
                        <gml:Polygon><gml:exterior><gml:LinearRing>
                        <gml:pos srsName="EPSG:25832">0 0 10</gml:pos><gml:pos srsName="EPSG:25832">1 0 10</gml:pos>
                        <gml:pos srsName="EPSG:25832">1 1 10</gml:pos><gml:pos srsName="EPSG:25832">0 0 10</gml:pos>
                        </gml:LinearRing></gml:exterior></gml:Polygon>
                        """))));
        assertEquals(5, elements(document, "*", "*").stream()
                .filter(element -> element.getAttribute("srsName").equals("EPSG:25832"))
                .count());
        assertEquals(List.of(15.0, 15.0, 15.0, 15.0), heights(document, "pos"));
    }

    @Test
    void changesAllHeightsOfTin() throws Exception {
        String segment = "<gml:LineStringSegment><gml:posList srsDimension=\"3\">0 0 10 1 1 20</gml:posList>" +
                "</gml:LineStringSegment>";
        Document document = relative(5, relief("""
                <dem:TINRelief>
                  <dem:lod>1</dem:lod>
                  <dem:tin>
                    <gml:Tin>
                      <gml:trianglePatches>
                        <gml:Triangle>%1$s</gml:Triangle>
                      </gml:trianglePatches>
                      <gml:stopLines>%2$s</gml:stopLines>
                      <gml:breakLines>%2$s</gml:breakLines>
                      <gml:maxLength uom="m">1</gml:maxLength>
                      <gml:controlPoint><gml:posList srsDimension="3">0 0 10 1 0 10 1 1 20</gml:posList></gml:controlPoint>
                    </gml:Tin>
                  </dem:tin>
                </dem:TINRelief>
                """.formatted(exterior(ring(10, 20), 3), segment)));
        assertEquals(List.of(15.0, 15.0, 25.0, 15.0, 15.0, 25.0, 15.0, 25.0, 15.0, 15.0, 25.0),
                heights(document, "posList"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"relative", "absolute"})
    void keepsRasterRelief(String mode) throws Exception {
        Document document = change(mode, 5, relief("""
                <dem:RasterRelief>
                  <dem:lod>1</dem:lod>
                  <dem:grid>
                    <gml:RectifiedGridCoverage>
                      <gml:rectifiedGridDomain>
                        <gml:RectifiedGrid dimension="2">
                          <gml:limits><gml:GridEnvelope><gml:low>0 0</gml:low><gml:high>1 1</gml:high></gml:GridEnvelope></gml:limits>
                          <gml:axisName>x</gml:axisName><gml:axisName>y</gml:axisName>
                          <gml:origin><gml:Point><gml:pos srsDimension="2">0 0</gml:pos></gml:Point></gml:origin>
                          <gml:offsetVector>1 0</gml:offsetVector><gml:offsetVector>0 1</gml:offsetVector>
                        </gml:RectifiedGrid>
                      </gml:rectifiedGridDomain>
                      <gml:rangeSet><gml:DataBlock><gml:rangeParameters/><gml:tupleList>1 2 3 4</gml:tupleList></gml:DataBlock></gml:rangeSet>
                    </gml:RectifiedGridCoverage>
                  </dem:grid>
                </dem:RasterRelief>
                """));
        assertEquals(List.of(0.0, 0.0), values(document, "pos").getFirst());
        assertEquals(1, elements(document, "*", "GridEnvelope").size());
    }

    @Test
    void changesReferencePointOfTemplates() throws Exception {
        Document document = absolute(0, envelope("0 0 98", "9 9 203") +
                furniture("F1", IDENTITY, TEMPLATE_REFERENCE, point(200)) +
                furniture("F2", IDENTITY, TEMPLATE, point(100)));
        assertEquals(List.of(2.0, 2.0), heights(document, "pos"));
        assertEquals(List.of(-2.0, -2.0, 3.0, -2.0), heights(document, "posList"));
        assertEquals(List.of(0.0), heights(document, "lowerCorner"));
        assertEquals(List.of(5.0), heights(document, "upperCorner"));
    }

    @Test
    void changesMatrixWithoutReferencePoint() throws Exception {
        String members = furniture("F", "1 0 0 5 0 1 0 5 0 0 1 100 0 0 0 1", TEMPLATE, "");
        for (boolean isRelative : new boolean[]{true, false}) {
            Document document = isRelative ? relative(5, members) : absolute(5, members);
            assertEquals(isRelative ? 105.0 : 7.0, values(document, "transformationMatrix").getFirst().get(11));
            assertTrue(elements(document, "*", "referencePoint").isEmpty());
        }
    }

    @Test
    void adaptsTextureMatrices() throws Exception {
        String local = building("A", localAppearance(TEX_COORD_GEN) + surface(10, 20));
        String global = building("A", surface(10, 20)) + globalAppearance(TEX_COORD_GEN);
        List<Double> original = List.of(1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 2.0, 1.0, 0.0, 0.0, 0.0, 1.0);
        List<Double> relative = List.of(1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 2.0, -9.0, 0.0, 0.0, 0.0, 1.0);
        List<Double> absolute = List.of(1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 2.0, 21.0, 0.0, 0.0, 0.0, 1.0);
        assertMatrix(relative, relative(5, local));
        assertMatrix(relative, relative(5, global));
        assertMatrix(absolute, absolute(0, local));
        assertMatrix(original, absolute(0, global));
    }

    @ParameterizedTest
    @ValueSource(strings = {"relative", "absolute"})
    void changesElevations(String mode) throws Exception {
        Document document = runWithDocument("change-height", tempDir, """
                <core:CityModel xmlns:core="http://www.opengis.net/citygml/3.0"
                                xmlns:bldg="http://www.opengis.net/citygml/building/3.0"
                                xmlns:con="http://www.opengis.net/citygml/construction/3.0"
                                xmlns:gml="http://www.opengis.net/gml/3.2">
                  <core:cityObjectMember>
                    <bldg:Building gml:id="B">
                      <core:lod2MultiSurface>
                        <gml:MultiSurface gml:id="M">%s</gml:MultiSurface>
                      </core:lod2MultiSurface>
                      <con:elevation><con:Elevation>
                        <con:elevationReference>a</con:elevationReference><con:elevationValue>10</con:elevationValue>
                      </con:Elevation></con:elevation>
                      <con:elevation><con:Elevation>
                        <con:elevationReference>b</con:elevationReference><con:elevationValue>0 0 20</con:elevationValue>
                      </con:Elevation></con:elevation>
                    </bldg:Building>
                  </core:cityObjectMember>
                </core:CityModel>
                """.formatted(member(polygon(ring(10, 20), 3))), "-m", mode, "-z", mode.equals("relative") ? "5" : "15");
        assertEquals(List.of(List.of(15.0), List.of(0.0, 0.0, 25.0)), values(document, "elevationValue"));
    }

    private Document relative(double offset, String members) throws Exception {
        return change("relative", offset, members);
    }

    private Document absolute(double offset, String members) throws Exception {
        return change("absolute", offset, members);
    }

    private Document change(String mode, double offset, String members) throws Exception {
        return runWithMembers("change-height", tempDir, members, "-m", mode, "-z", String.valueOf(offset));
    }

    private static String envelope(String lower, String upper) {
        return """
                <gml:boundedBy><gml:Envelope srsName="EPSG:25832">
                  <gml:lowerCorner>%s</gml:lowerCorner><gml:upperCorner>%s</gml:upperCorner>
                </gml:Envelope></gml:boundedBy>
                """.formatted(lower, upper);
    }

    private static String building(String id, String content) {
        return "<core:cityObjectMember><bldg:Building gml:id=\"" + id + "\">" + content +
                "</bldg:Building></core:cityObjectMember>";
    }

    private static String group(String id, String envelope, String... members) {
        StringBuilder builder = new StringBuilder();
        for (String member : members) {
            builder.append("<grp:groupMember xlink:href=\"#").append(member).append("\"/>");
        }

        return """
                <core:cityObjectMember>
                  <grp:CityObjectGroup xmlns:grp="http://www.opengis.net/citygml/cityobjectgroup/2.0" gml:id="%s">%s%s</grp:CityObjectGroup>
                </core:cityObjectMember>
                """.formatted(id, envelope, builder);
    }

    private static String relief(String component) {
        return """
                <core:cityObjectMember>
                  <dem:ReliefFeature xmlns:dem="http://www.opengis.net/citygml/relief/2.0">
                    <dem:lod>1</dem:lod>
                    <dem:reliefComponent>%s</dem:reliefComponent>
                  </dem:ReliefFeature>
                </core:cityObjectMember>
                """.formatted(component);
    }

    private static String furniture(String id, String matrix, String geometry, String point) {
        return """
                <core:cityObjectMember>
                  <frn:CityFurniture xmlns:frn="http://www.opengis.net/citygml/cityfurniture/2.0" gml:id="%s">
                    <frn:lod2ImplicitRepresentation>
                      <core:ImplicitGeometry>
                        <core:transformationMatrix>%s</core:transformationMatrix>%s%s
                      </core:ImplicitGeometry>
                    </frn:lod2ImplicitRepresentation>
                  </frn:CityFurniture>
                </core:cityObjectMember>
                """.formatted(id, matrix, geometry, point);
    }

    private static String point(double height) {
        return "<core:referencePoint><gml:Point><gml:pos>5 5 " + height + "</gml:pos></gml:Point></core:referencePoint>";
    }

    private static String surface(double lower, double upper) {
        return multiSurface(2, member(polygon(ring(lower, upper), 3)));
    }

    private static String ring(double lower, double upper) {
        return "0 0 %1$s 1 0 %1$s 1 1 %2$s 0 0 %1$s".formatted(lower, upper);
    }

    private static String polygon(String positions, int dimension) {
        return "<gml:Polygon gml:id=\"P\">" + exterior(positions, dimension) + "</gml:Polygon>";
    }

    private static String exterior(String positions, int dimension) {
        return "<gml:exterior><gml:LinearRing><gml:posList srsDimension=\"" + dimension + "\">" + positions +
                "</gml:posList></gml:LinearRing></gml:exterior>";
    }

    private static void assertMatrix(List<Double> expected, Document document) {
        assertEquals(expected, values(document, "worldToTexture").getFirst());
    }

    private static List<Double> heights(Document document, String name) {
        return values(document, name).stream()
                .flatMap(values -> IntStream.range(0, values.size())
                        .filter(i -> i % 3 == 2)
                        .mapToObj(values::get))
                .toList();
    }

    private static List<List<Double>> values(Document document, String name) {
        return elements(document, "*", name).stream()
                .map(Element::getTextContent)
                .map(text -> Arrays.stream(text.trim().split("\\s+")).map(Double::valueOf).toList())
                .toList();
    }
}
