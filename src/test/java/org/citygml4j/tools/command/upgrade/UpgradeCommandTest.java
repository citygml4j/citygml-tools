/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.upgrade;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.citygml4j.tools.CityGMLTestDataset.*;
import static org.junit.jupiter.api.Assertions.*;

public class UpgradeCommandTest {
    private static final String TEXTURE = """
            <app:ParameterizedTexture>
              <app:imageURI>texture.png</app:imageURI>
              <app:target uri="#P">
                <app:TexCoordList>
                  <app:textureCoordinates ring="#P_ring">0 0 1 0 1 1 0 1 0 0</app:textureCoordinates>
                </app:TexCoordList>
              </app:target>
            </app:ParameterizedTexture>
            """;

    private static final String GEOREFERENCED_TEXTURE = """
            <app:GeoreferencedTexture>
              <app:imageURI>texture.png</app:imageURI>
              <app:target>#P</app:target>
            </app:GeoreferencedTexture>
            """;

    @TempDir
    Path tempDir;

    @Test
    void nestedCrossLodReferenceKeepsGeometry() throws Exception {
        String solid = """
                <bldg:lod2Solid>
                  <gml:Solid gml:id="S2">
                    <gml:exterior>
                      <gml:CompositeSurface gml:id="SH2">%s</gml:CompositeSurface>
                    </gml:exterior>
                  </gml:Solid>
                </bldg:lod2Solid>
                """.formatted(reference("CS2"));
        String composite = """
                <gml:CompositeSurface gml:id="CS2">%s%s</gml:CompositeSurface>
                """.formatted(member(polygon("P2")), reference("P3"));

        Document document = upgrade("", solid
                + multiSurface(2, member(composite))
                + multiSurface(3, member(polygon("P3"))), "");

        assertEquals(3, elements(document, GML, "Polygon").size());
        assertReferencesResolved(document);
    }

    @Test
    void localMaterialIsCopiedAcrossLods() throws Exception {
        assertMaterialPerPolygon(upgrade(localAppearance(MATERIAL), sharedPolygon(2, 3), ""));
    }

    @Test
    void globalMaterialIsCopiedAcrossLods() throws Exception {
        assertMaterialPerPolygon(upgrade("", sharedPolygon(2, 3), globalAppearance(MATERIAL)));
    }

    @Test
    void localTextureIsCopiedAcrossLods() throws Exception {
        assertTexturePerPolygon(upgrade(localAppearance(TEXTURE), sharedPolygon(2, 3), ""));
    }

    @Test
    void globalTextureIsCopiedAcrossLods() throws Exception {
        assertTexturePerPolygon(upgrade("", sharedPolygon(2, 3), globalAppearance(TEXTURE)));
    }

    @Test
    void globalGeoreferencedTextureIsCopiedAcrossLods() throws Exception {
        Document document = upgrade("", sharedPolygon(2, 3), globalAppearance(GEOREFERENCED_TEXTURE));

        assertEquals(2, elements(document, APP, "GeoreferencedTexture").size());
        assertEquals(polygonIds(document), targets(document));
    }

    @Test
    void referencedLod3GeometryIsKeptWhenUsingLod4() throws Exception {
        for (String option : List.of("--resolve-cross-lod-references", "--no-resolve-cross-lod-references")) {
            Document document = upgrade(localAppearance(MATERIAL), sharedPolygon(3, 4), "",
                    "--use-lod4-as-lod3", option);

            assertEquals(1, polygonIds(document).size(), option);
            assertEquals(polygonIds(document), targets(document), option);
            assertReferencesResolved(document);
        }
    }

    @Test
    void globalMaterialOfRemovedLod4CopyIsRemoved() throws Exception {
        Document document = upgrade("", sharedPolygon(3, 4), globalAppearance(MATERIAL));

        assertEquals(List.of("P"), polygonIds(document));
        assertEquals(1, elements(document, APP, "X3DMaterial").size());
        assertEquals(List.of("P"), targets(document));
    }

    @Test
    void lod0RoofEdgeAndLod1SurfacesAreMappedOnce() throws Exception {
        String roofEdge = """
                <bldg:lod0RoofEdge>
                  <gml:MultiSurface gml:id="MS0">%s</gml:MultiSurface>
                </bldg:lod0RoofEdge>
                """.formatted(member(polygon("P0")));

        Document document = upgrade("", roofEdge + multiSurface(1, member(polygon("P1"))), "",
                "--map-lod0-roof-edge", "--map-lod1-surface");

        assertEquals(1, elements(document, "*", "RoofSurface").size());
        assertEquals(1, elements(document, "*", "GenericThematicSurface").size());
        assertEquals(List.of("P0", "P1"), polygonIds(document));
    }

    @Test
    void appearanceOfGeometrySharedBetweenCityObjectsIsCopied() throws Exception {
        String reference = building("C", "", multiSurface(2, reference("P")));
        for (int lod : List.of(2, 4)) {
            String local = building("A", localAppearance(MATERIAL), multiSurface(lod, member(polygon("P"))));
            String global = building("A", "", multiSurface(lod, member(polygon("P"))));
            for (String members : List.of(local + reference, reference + local,
                    global + reference + globalAppearance(MATERIAL),
                    reference + global + globalAppearance(MATERIAL))) {
                Document document = runWithMembers("upgrade", tempDir, members);

                assertEquals(lod == 2 ? 2 : 1, polygonIds(document).size());
                assertEquals(polygonIds(document), targets(document));
                assertReferencesResolved(document);
            }
        }
    }

    @Test
    void textureOfGeometrySharedBetweenCityObjectsIsCopied() throws Exception {
        assertTexturePerPolygon(runWithMembers("upgrade", tempDir,
                building("A", localAppearance(TEXTURE), multiSurface(2, member(polygon("P"))))
                        + building("C", "", multiSurface(2, reference("P")))));
    }

    @Test
    void nestedReferenceOfSharedGeometryIsResolved() throws Exception {
        String composite = "<gml:CompositeSurface gml:id=\"CS\">" + member(polygon("P1")) + reference("P2")
                + "</gml:CompositeSurface>";
        Document document = runWithMembers("upgrade", tempDir,
                building("A", "", multiSurface(2, reference("CS")))
                        + building("B", "", multiSurface(2, member(composite)))
                        + building("C", "", multiSurface(2, member(polygon("P2")))));

        assertEquals(5, polygonIds(document).size());
        assertReferencesResolved(document);
    }

    @Test
    void circularReferenceOfSharedGeometryIsNotFollowed() throws Exception {
        String composite = "<gml:CompositeSurface gml:id=\"%s\">%s%s</gml:CompositeSurface>";
        Document document = runWithMembers("upgrade", tempDir,
                building("A", "", multiSurface(2, member(composite.formatted("CS1", member(polygon("P1")), reference("CS2")))))
                        + building("B", "", multiSurface(2, member(composite.formatted("CS2", member(polygon("P2")), reference("CS1"))))));

        assertEquals(2, elements(document, "*", "Building").size());
        assertTrue(polygonIds(document).containsAll(List.of("P1", "P2")));
        assertReferencesResolved(document);
    }

    @Test
    void geometryOfSkippedLod1SurfaceIsKeptIfReferenced() throws Exception {
        String solid = """
                <bldg:lod1Solid>
                  <gml:Solid>
                    <gml:exterior><gml:CompositeSurface>%s</gml:CompositeSurface></gml:exterior>
                  </gml:Solid>
                </bldg:lod1Solid>
                """.formatted(reference("P"));
        Document document = upgrade("", solid + multiSurface(1, member(polygon("P"))), globalAppearance(MATERIAL));

        assertEquals(List.of("P"), polygonIds(document));
        assertEquals(List.of("P"), targets(document));
        assertReferencesResolved(document);
    }

    @Test
    void appearanceOfSkippedLod1SurfaceIsRemoved() throws Exception {
        Document document = upgrade("", multiSurface(1, member(polygon("P"))), globalAppearance(MATERIAL));

        assertEquals(List.of(), polygonIds(document));
        assertEquals(List.of(), targets(document));
    }

    @Test
    void skippedGeometriesAreReported() throws Exception {
        Path log = tempDir.resolve("log.txt");
        String roofEdge = "<bldg:lod0RoofEdge><gml:MultiSurface>" + member(polygon("P0"))
                + "</gml:MultiSurface></bldg:lod0RoofEdge>";
        String geometries = roofEdge + multiSurface(1, member(polygon("P1"))) + multiSurface(4, member(polygon("P4")));

        upgrade("", geometries, "", "--log-file", log.toString());
        for (String option : List.of("--use-lod4-as-lod3", "--map-lod1-surface", "--map-lod0-roof-edge")) {
            assertTrue(Files.readString(log).contains(option), option);
        }

        Files.delete(log);
        upgrade("", geometries, "", "-l", "-s", "-r", "--log-file", log.toString());
        assertFalse(Files.readString(log).contains("WARN"));
    }

    @Test
    void inputEncodingIsUsed() throws Exception {
        Path input = tempDir.resolve("latin.gml");
        Files.writeString(input, """
                <core:CityModel xmlns:core="http://www.opengis.net/citygml/2.0"
                                xmlns:bldg="http://www.opengis.net/citygml/building/2.0"
                                xmlns:gml="http://www.opengis.net/gml">
                  <core:cityObjectMember>
                    <bldg:Building><gml:name>Stra\u00dfe</gml:name></bldg:Building>
                  </core:cityObjectMember>
                </core:CityModel>
                """, StandardCharsets.ISO_8859_1);

        assertEquals(0, execute("upgrade", "--input-encoding", "ISO-8859-1", input.toString()));
        assertEquals("Stra\u00dfe", elements(parse(tempDir.resolve("latin__v3.gml")), GML, "name")
                .get(0).getTextContent());
    }

    private String building(String id, String appearance, String geometries) {
        return """
                <core:cityObjectMember>
                  <bldg:Building gml:id="%s">%s%s</bldg:Building>
                </core:cityObjectMember>
                """.formatted(id, appearance, geometries.replace("gml:id=\"MS", "gml:id=\"MS" + id));
    }

    private void assertMaterialPerPolygon(Document document) {
        assertEquals(2, polygonIds(document).size());
        assertEquals(2, elements(document, APP, "X3DMaterial").size());
        assertEquals(polygonIds(document), targets(document));
    }

    private void assertTexturePerPolygon(Document document) {
        assertEquals(2, polygonIds(document).size());
        assertEquals(2, elements(document, APP, "ParameterizedTexture").size());
        assertEquals(polygonIds(document), targets(document));

        Map<String, String> rings = new HashMap<>();
        for (Element polygon : elements(document, GML, "Polygon")) {
            Element ring = (Element) polygon.getElementsByTagNameNS(GML, "LinearRing").item(0);
            rings.put("#" + polygon.getAttributeNS(GML, "id"), "#" + ring.getAttributeNS(GML, "id"));
        }

        List<Element> associations = elements(document, APP, "TextureAssociation");
        assertEquals(2, associations.size());
        for (Element association : associations) {
            NodeList targets = association.getElementsByTagNameNS(APP, "target");
            NodeList ringReferences = association.getElementsByTagNameNS(APP, "ring");
            assertEquals(1, ringReferences.getLength());
            assertEquals(rings.get(targets.item(0).getTextContent().trim()),
                    ringReferences.item(0).getTextContent().trim());
        }
    }

    private Document upgrade(String localAppearance, String geometries, String globalAppearance, String... options) throws Exception {
        return run("upgrade", tempDir, localAppearance, geometries, globalAppearance, options);
    }
}
