/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.appearance;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.nio.file.Path;
import java.util.List;

import static org.citygml4j.tools.CityGMLTestDataset.*;
import static org.junit.jupiter.api.Assertions.*;

public class RemoveAppsCommandTest {
    @TempDir
    Path tempDir;

    @Test
    void allAppearancesAreRemoved() throws Exception {
        Document document = remove(themed("a", material("M")) + themed(null, texture("T")));

        assertEquals(0, elements(document, "*", "Appearance").size());
        assertEquals(0, elements(document, "*", "appearance").size());
        assertEquals(0, elements(document, "*", "appearanceMember").size());
        assertEquals(List.of("B"), ids(document, "Building"));
        assertEquals(1, elements(document, "*", "Polygon").size());
    }

    @Test
    void appearancesAreRemovedByTheme() throws Exception {
        String appearances = themed("a", material("MA")) + themed("b", material("MB")) + themed(null, material("MN"));

        assertEquals(List.of("MB", "MN", "G_MB", "G_MN"), ids(remove(appearances, "-t", "a"), "X3DMaterial"));
        assertEquals(List.of("MA", "MB", "G_MA", "G_MB"), ids(remove(appearances, "-t", "none"), "X3DMaterial"));
        assertEquals(List.of("MB", "G_MB"), ids(remove(appearances, "-t", "a,none"), "X3DMaterial"));
        assertEquals(6, elements(remove(appearances, "-t", "unknown"), "*", "X3DMaterial").size());
    }

    @Test
    void onlySelectedSurfaceDataIsRemoved() throws Exception {
        String appearances = themed("a", material("MA") + texture("TA")) + themed("b", texture("TB"));

        Document document = remove(appearances, "--only-textures");
        assertEquals(List.of("MA", "G_MA"), ids(document, "X3DMaterial"));
        assertEquals(0, elements(document, "*", "ParameterizedTexture").size());
        assertEquals(2, elements(document, "*", "Appearance").size());

        document = remove(appearances, "--only-materials");
        assertEquals(0, elements(document, "*", "X3DMaterial").size());
        assertEquals(List.of("TA", "TB", "G_TA", "G_TB"), ids(document, "ParameterizedTexture"));

        document = remove(appearances, "--only-textures", "-t", "a");
        assertEquals(List.of("TB", "G_TB"), ids(document, "ParameterizedTexture"));
    }

    @Test
    void sharedSurfaceDataIsMovedToRemainingTheme() throws Exception {
        String shared = themed("a", material("M") + texture("T"));
        String references = link("M") + link("T");

        for (String appearances : List.of(
                shared + themed("b", references) + themed("c", references),
                themed("b", references) + shared + themed("c", references))) {
            Document document = remove(appearances, "-t", "a");
            assertEquals(4, elements(document, "*", "Appearance").size());
            assertEquals(List.of("M", "G_M"), ids(document, "X3DMaterial"));
            assertEquals(List.of("T", "G_T"), ids(document, "ParameterizedTexture"));
            assertLinksResolved(document, 4);
        }
    }

    @Test
    void sharedTexturesAreKeptForRemainingTheme() throws Exception {
        Document document = remove(themed("a", material("M") + texture("T")) + themed("b", link("T")),
                "-t", "a", "--only-textures");

        assertEquals(4, elements(document, "*", "Appearance").size());
        assertEquals(List.of("T", "G_T"), ids(document, "ParameterizedTexture"));
        assertLinksResolved(document, 0);
    }

    @Test
    void referencesToRemovedSurfaceDataAreRemoved() throws Exception {
        String appearances = themed("a", material("M") + texture("T"))
                + themed("b", link("M") + link("T"))
                + themed("c", link("T"));

        Document document = remove(appearances, "--only-textures");
        assertEquals(4, elements(document, "*", "Appearance").size());
        assertLinksResolved(document, 2);

        document = remove(appearances, "--only-textures", "-t", "b,c");
        assertEquals(4, elements(document, "*", "Appearance").size());
        assertEquals(List.of("T", "G_T"), ids(document, "ParameterizedTexture"));
        assertLinksResolved(document, 2);
    }

    private Document remove(String appearances, String... options) throws Exception {
        String global = appearances
                .replace("app:appearance>", "app:appearanceMember>")
                .replace("gml:id=\"", "gml:id=\"G_")
                .replace("href=\"#", "href=\"#G_");
        return run("remove-apps", tempDir, appearances, multiSurface(2, member(polygon("P"))), global, options);
    }

    private static String themed(String theme, String surfaceData) {
        return "<app:appearance><app:Appearance>"
                + (theme != null ? "<app:theme>" + theme + "</app:theme>" : "")
                + surfaceData + "</app:Appearance></app:appearance>";
    }

    private static String material(String id) {
        return "<app:surfaceDataMember>"
                + MATERIAL.replace("<app:X3DMaterial>", "<app:X3DMaterial gml:id=\"" + id + "\">")
                + "</app:surfaceDataMember>";
    }

    private static String texture(String id) {
        return """
                <app:surfaceDataMember>
                  <app:ParameterizedTexture gml:id="%s">
                    <app:imageURI>texture.png</app:imageURI>
                    <app:target uri="#P">
                      <app:TexCoordList>
                        <app:textureCoordinates ring="#P_ring">0 0 1 0 1 1 0 1 0 0</app:textureCoordinates>
                      </app:TexCoordList>
                    </app:target>
                  </app:ParameterizedTexture>
                </app:surfaceDataMember>
                """.formatted(id);
    }

    private static String link(String id) {
        return "<app:surfaceDataMember xlink:href=\"#" + id + "\"/>";
    }

    private static List<String> ids(Document document, String name) {
        return elements(document, "*", name).stream()
                .map(RemoveAppsCommandTest::id)
                .toList();
    }

    private static String id(Element element) {
        return element.getAttributeNS("http://www.opengis.net/gml", "id");
    }

    private static void assertLinksResolved(Document document, int expected) {
        List<String> ids = elements(document, "*", "*").stream()
                .map(element -> "#" + id(element))
                .toList();
        List<String> links = elements(document, "*", "surfaceDataMember").stream()
                .filter(element -> element.hasAttributeNS(XLINK, "href"))
                .map(element -> element.getAttributeNS(XLINK, "href"))
                .toList();

        assertEquals(expected, links.size());
        assertTrue(ids.containsAll(links), () -> "Unresolved references in " + links);
    }
}
