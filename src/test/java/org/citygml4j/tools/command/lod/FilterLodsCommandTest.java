/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.lod;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.citygml4j.tools.CityGMLTestDataset.*;
import static org.junit.jupiter.api.Assertions.*;

public class FilterLodsCommandTest {
    @TempDir
    Path tempDir;

    @Test
    void referencedPolygonOfRemovedLodIsKept() throws Exception {
        assertPolygonWithMaterial(filter(localAppearance(MATERIAL), sharedPolygon(2, 3), "", 3));
        assertPolygonWithMaterial(filter("", sharedPolygon(2, 3), globalAppearance(MATERIAL), 3));
    }

    @Test
    void appearanceIsKeptWhenReferencingLodIsRemoved() throws Exception {
        assertPolygonWithMaterial(filter(localAppearance(MATERIAL), sharedPolygon(2, 3), "", 2));
        assertPolygonWithMaterial(filter("", sharedPolygon(2, 3), globalAppearance(MATERIAL), 2));
    }

    @Test
    void appearanceIsKeptWhenReferencingPropertyIsRemoved() throws Exception {
        String geometries = multiSurface(2, member(polygon("P")))
                + "<bldg:lod3MultiSurface xlink:href=\"#MS2\"/>";

        assertPolygonWithMaterial(filter(localAppearance(MATERIAL), geometries, "", 2));
        assertPolygonWithMaterial(filter(localAppearance(MATERIAL), geometries, "", 3));
    }

    @Test
    void unreferencedGeometryAndAppearanceAreRemoved() throws Exception {
        Document document = filter(localAppearance(MATERIAL),
                multiSurface(2, member(polygon("P"))) + multiSurface(3, member(polygon("Q"))), "", 3);

        assertEquals(List.of("Q"), polygonIds(document));
        assertEquals(List.of(), targets(document));
    }

    @Test
    void nestedReferencedGeometriesAreKeptOnce() throws Exception {
        String composite = "<gml:CompositeSurface gml:id=\"CS\">" + member(polygon("P")) + reference("Q")
                + "</gml:CompositeSurface>";
        String removed = multiSurface(1, member(polygon("Q")) + member(polygon("R")))
                + multiSurface(2, member(composite));

        for (String references : List.of(reference("P") + reference("CS"), reference("CS") + reference("P"))) {
            Document document = filter(localAppearance(MATERIAL), removed + multiSurface(3, references), "", 3);

            assertEquals(List.of("P", "Q"), polygonIds(document));
            assertEquals(1, elements(document, GML, "CompositeSurface").size());
            assertEquals(2, elements(document, GML, "surfaceMember").stream()
                    .filter(element -> "MS3".equals(((Element) element.getParentNode())
                            .getAttributeNS(GML, "id")))
                    .count());
            assertEquals(List.of("P"), targets(document));
            assertReferencesResolved(document);
        }
    }

    @Test
    void lodIsOptionalForMinimumAndMaximum() throws Exception {
        String geometries = multiSurface(1, member(polygon("P1"))) + multiSurface(2, member(polygon("P2")))
                + multiSurface(3, member(polygon("P3")));

        assertEquals(List.of("P1"), ids(filterLods(building("B", geometries), "-m", "minimum"), "Polygon"));
        assertEquals(List.of("P3"), ids(filterLods(building("B", geometries), "-m", "maximum"), "Polygon"));
        assertEquals(List.of("P2"), ids(filterLods(building("B", geometries), "-m", "maximum", "-l", "0,1,2"), "Polygon"));
        assertEquals(List.of("P1", "P3"), ids(filterLods(building("B", geometries), "-m", "remove", "-l", "2"), "Polygon"));
        assertEquals(2, execute("filter-lods", tempDir.resolve("input.gml").toString()));
        assertEquals(2, execute("filter-lods", "-m", "remove", tempDir.resolve("input.gml").toString()));
    }

    @Test
    void terrainIntersectionCurvesAreFiltered() throws Exception {
        String members = building("B", multiSurface(2, member(polygon("P2"))) + multiSurface(4, member(polygon("P4")))
                + terrainIntersection(4));

        assertEquals(0, elements(filterLods(members, "-l", "2"), "*", "lod4TerrainIntersection").size());
        assertEquals(1, elements(filterLods(members, "-l", "4"), "*", "lod4TerrainIntersection").size());
    }

    @Test
    void terrainIntersectionCurvesDoNotDefineMinimumOrMaximumLod() throws Exception {
        String members = building("B", terrainIntersection(1) + multiSurface(2, member(polygon("P2")))
                + multiSurface(3, member(polygon("P3"))) + terrainIntersection(4));

        assertEquals(List.of("P2"), ids(filterLods(members, "-m", "minimum"), "Polygon"));
        assertEquals(List.of("P3"), ids(filterLods(members, "-m", "maximum"), "Polygon"));

        Document document = filterLods(building("B", terrainIntersection(1) + terrainIntersection(4)), "-m", "maximum");
        assertEquals(0, elements(document, "*", "lod1TerrainIntersection").size());
        assertEquals(1, elements(document, "*", "lod4TerrainIntersection").size());
    }

    @Test
    void rasterReliefsAreFiltered() throws Exception {
        String members = relief(tin(1) + raster(2));

        Document document = filterLods(members, "-l", "2");
        assertEquals(1, elements(document, "*", "RasterRelief").size());
        assertEquals(0, elements(document, "*", "TINRelief").size());

        document = filterLods(members, "-l", "1");
        assertEquals(0, elements(document, "*", "RasterRelief").size());
        assertEquals(1, elements(document, "*", "TINRelief").size());

        document = filterLods(relief(raster(1) + raster(2)), "-m", "maximum");
        assertEquals(1, elements(document, "*", "RasterRelief").size());
        assertEquals("2", elements(document, "*", "RasterRelief").get(0)
                .getElementsByTagNameNS("*", "lod").item(0).getTextContent().trim());

        assertEquals(0, elements(filterLods(members, "-l", "3"), "*", "ReliefFeature").size());
        assertEquals(1, elements(filterLods(members, "-l", "3", "-k"), "*", "ReliefFeature").size());
    }

    @Test
    void groupsAreOnlyRemovedIfTheirMembersAreRemoved() throws Exception {
        String members = building("B1", multiSurface(1, member(polygon("P1"))))
                + building("B2", multiSurface(2, member(polygon("P2"))))
                + group("G1", "B1", "B2") + group("G2", "B1") + group("G3") + group("G4", "G3");

        Document document = filterLods(members, "-l", "2");
        assertEquals(List.of("G1", "G3", "G4"), ids(document, "CityObjectGroup"));
        assertEquals(List.of("#B2", "#G3"), references(document));

        document = filterLods(members, "-l", "2", "-k");
        assertEquals(List.of("G1", "G2", "G3", "G4"), ids(document, "CityObjectGroup"));
        assertEquals(List.of("B1", "B2"), ids(document, "Building"));
        assertEquals(List.of("#B1", "#B1", "#B2", "#G3"), references(document));
    }

    @Test
    void extentsAreUpdated() throws Exception {
        String members = building("B", """
                <gml:boundedBy>
                  <gml:Envelope srsDimension="3">
                    <gml:lowerCorner>0 0 0</gml:lowerCorner>
                    <gml:upperCorner>9 9 9</gml:upperCorner>
                  </gml:Envelope>
                </gml:boundedBy>
                """ + multiSurface(1, member(polygon("P1"))) + multiSurface(2, member(polygon("P2"))));

        assertEquals("1.0 1.0 0.0", upperCorner(filterLods(members, "-l", "2")));
        assertEquals("9.0 9.0 9.0", upperCorner(filterLods(members, "-l", "2", "--no-update-extents")));
    }

    @Test
    void skippedLod4GeometriesAndEmptyResultsAreReported() throws Exception {
        Path log = tempDir.resolve("log.txt");
        String members = building("B", multiSurface(2, member(polygon("P2"))) + multiSurface(4, member(polygon("P4"))));

        filterLods(members, "-l", "4", "-v", "3.0", "--log-file", log.toString());
        assertTrue(Files.readString(log).contains("Skipped 1 LoD4 geometry object(s)"));

        for (String[] options : List.of(new String[]{"-l", "2", "-v", "3.0"}, new String[]{"-l", "4"})) {
            Files.delete(log);
            filterLods(members, options[0], options[1], "--log-file", log.toString());
            assertFalse(Files.readString(log).contains("WARN"));
            assertFalse(Files.readString(log).contains("No city objects remain"));
        }

        filterLods(members, "-l", "3", "--log-file", log.toString());
        assertTrue(Files.readString(log).contains("No city objects remain"));
    }

    private Document filterLods(String members, String... options) throws Exception {
        return runWithDocument("filter-lods", tempDir, """
                <core:CityModel xmlns:core="http://www.opengis.net/citygml/2.0"
                                xmlns:bldg="http://www.opengis.net/citygml/building/2.0"
                                xmlns:dem="http://www.opengis.net/citygml/relief/2.0"
                                xmlns:grp="http://www.opengis.net/citygml/cityobjectgroup/2.0"
                                xmlns:gml="http://www.opengis.net/gml"
                                xmlns:xlink="http://www.w3.org/1999/xlink">%s</core:CityModel>
                """.formatted(members), options);
    }

    private String building(String id, String content) {
        return "<core:cityObjectMember><bldg:Building gml:id=\"" + id + "\">" + content
                + "</bldg:Building></core:cityObjectMember>";
    }

    private String terrainIntersection(int lod) {
        return """
                <bldg:lod%1$dTerrainIntersection>
                  <gml:MultiCurve>
                    <gml:curveMember>
                      <gml:LineString><gml:posList srsDimension="3">0 0 0 1 1 0</gml:posList></gml:LineString>
                    </gml:curveMember>
                  </gml:MultiCurve>
                </bldg:lod%1$dTerrainIntersection>
                """.formatted(lod);
    }

    private String group(String id, String... members) {
        StringBuilder content = new StringBuilder();
        for (String member : members) {
            content.append("<grp:groupMember xlink:href=\"#").append(member).append("\"/>");
        }

        return "<core:cityObjectMember><grp:CityObjectGroup gml:id=\"" + id + "\">" + content
                + "</grp:CityObjectGroup></core:cityObjectMember>";
    }

    private String relief(String components) {
        return "<core:cityObjectMember><dem:ReliefFeature gml:id=\"R\"><dem:lod>1</dem:lod>" + components
                + "</dem:ReliefFeature></core:cityObjectMember>";
    }

    private String tin(int lod) {
        return """
                <dem:reliefComponent>
                  <dem:TINRelief>
                    <dem:lod>%d</dem:lod>
                    <dem:tin>
                      <gml:TriangulatedSurface>
                        <gml:trianglePatches>
                          <gml:Triangle>
                            <gml:exterior>
                              <gml:LinearRing>
                                <gml:posList srsDimension="3">0 0 0 1 0 0 1 1 0 0 0 0</gml:posList>
                              </gml:LinearRing>
                            </gml:exterior>
                          </gml:Triangle>
                        </gml:trianglePatches>
                      </gml:TriangulatedSurface>
                    </dem:tin>
                  </dem:TINRelief>
                </dem:reliefComponent>
                """.formatted(lod);
    }

    private String raster(int lod) {
        return """
                <dem:reliefComponent>
                  <dem:RasterRelief>
                    <dem:lod>%d</dem:lod>
                    <dem:grid>
                      <gml:RectifiedGridCoverage>
                        <gml:rangeSet>
                          <gml:File>
                            <gml:rangeParameters/>
                            <gml:fileName>dem.tif</gml:fileName>
                            <gml:fileStructure>Record Interleaved</gml:fileStructure>
                          </gml:File>
                        </gml:rangeSet>
                      </gml:RectifiedGridCoverage>
                    </dem:grid>
                  </dem:RasterRelief>
                </dem:reliefComponent>
                """.formatted(lod);
    }

    private List<String> ids(Document document, String name) {
        return elements(document, "*", name).stream()
                .map(element -> element.getAttributeNodeNS(GML, "id") != null ?
                        element.getAttributeNS(GML, "id") :
                        element.getAttributeNS("http://www.opengis.net/gml", "id"))
                .sorted()
                .toList();
    }

    private List<String> references(Document document) {
        return elements(document, "*", "groupMember").stream()
                .map(element -> element.getAttributeNS(XLINK, "href"))
                .sorted()
                .toList();
    }

    private String upperCorner(Document document) {
        return elements(document, "*", "upperCorner").get(0).getTextContent().trim();
    }

    private void assertPolygonWithMaterial(Document document) {
        assertEquals(List.of("P"), polygonIds(document));
        assertEquals(List.of("P"), targets(document));
        assertReferencesResolved(document);
    }

    private Document filter(String localAppearance, String geometries, String globalAppearance, int lod) throws Exception {
        return run("filter-lods", tempDir, localAppearance, geometries, globalAppearance,
                "--lod", String.valueOf(lod), "--citygml-version", "3.0");
    }
}
