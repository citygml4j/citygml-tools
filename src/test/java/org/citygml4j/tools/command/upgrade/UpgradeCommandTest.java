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

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.citygml4j.tools.CityGMLTestDataset.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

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
