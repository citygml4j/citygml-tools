/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.lod;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.nio.file.Path;
import java.util.List;

import static org.citygml4j.tools.CityGMLTestDataset.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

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
