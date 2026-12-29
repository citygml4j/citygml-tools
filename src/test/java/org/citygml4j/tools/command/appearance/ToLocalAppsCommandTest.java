/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.appearance;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.citygml4j.tools.CityGMLTestDataset.*;
import static org.junit.jupiter.api.Assertions.*;

public class ToLocalAppsCommandTest {
    @TempDir
    Path tempDir;

    @Test
    void multipleTargetsForSamePolygonAreConvertedOnce() throws Exception {
        String texture = """
                <app:ParameterizedTexture>
                  <app:imageURI>texture.png</app:imageURI>
                  %s%s
                </app:ParameterizedTexture>
                """.formatted(target("0 0 1 0 1 1 0 1 0 0"), target("0 0 2 0 2 2 0 2 0 0"));

        Document document = run("to-local-apps", tempDir, "", multiSurface(2, member(polygon("P"))),
                globalAppearance(texture));

        assertEquals(0, elements(document, "*", "appearanceMember").size());
        assertEquals(1, elements(document, "*", "ParameterizedTexture").size());
        assertEquals(2, elements(document, "*", "target").size());
        assertEquals(List.of("0 0 1 0 1 1 0 1 0 0", "0 0 2 0 2 2 0 2 0 0"),
                elements(document, "*", "textureCoordinates").stream()
                        .map(element -> element.getTextContent().trim().replace(".0", ""))
                        .toList());
    }

    @Test
    void surfaceDataIsSplitByChildObject() throws Exception {
        Document document = run("to-local-apps", tempDir, "", part("BP1", "P1") + part("BP2", "P2"),
                globalAppearance(material("", "P1", "P2")), "-t", "child");

        assertEquals(List.of("#P1"), targetsOf(byId(document, "BP1")));
        assertEquals(List.of("#P2"), targetsOf(byId(document, "BP2")));
    }

    @Test
    void surfaceDataIsSplitByTemplate() throws Exception {
        Document document = runWithMembers("to-local-apps", tempDir,
                furniture("F1", geometry(1, "P") + template(2, "T1", "TP1") + template(3, "T2", "TP2"))
                        + furniture("F2", templateReference("T1"))
                        + furniture("F3", templateReference("T2"))
                        + globalAppearance(material("", "P", "TP1", "TP2")), "-v", "3.0");

        assertEquals(List.of("P", "TP1", "TP2"), targets(document));
        assertEquals(3, elements(document, APP, "Appearance").size());
        assertReferencesResolved(document);
        for (Element implicitGeometry : elements(document, "*", "ImplicitGeometry")) {
            assertEquals(1, children(implicitGeometry, "appearance").size());
        }

        assertNotEquals(appearanceReference(document, "F2"), appearanceReference(document, "F3"));
    }

    @Test
    void appearanceOfTemplatesStaysOneGlobalAppearance() throws Exception {
        Document document = runWithMembers("to-local-apps", tempDir,
                furniture("F1", geometry(1, "P") + template(2, "T1", "TP1"))
                        + furniture("F2", template(2, "T2", "TP2"))
                        + globalAppearance(material("", "P", "TP1", "TP2")));

        assertEquals(List.of("#P"), targetsOf(byId(document, "F1")));
        assertEquals(1, elements(document, "*", "appearanceMember").size());
        assertEquals(List.of("#TP1", "#TP2"), targetsOf(elements(document, "*", "appearanceMember").get(0)));
    }

    @Test
    void templateWithoutIdKeepsAppearance() throws Exception {
        String members = furniture("F", template(1, "T", "TP").replace(" gml:id=\"T\"", ""))
                + globalAppearance(material("", "TP"));

        for (String version : List.of("2.0", "3.0")) {
            Document document = runWithMembers("to-local-apps", tempDir, members, "-v", version);
            assertEquals(List.of("#TP"), targetsOf(document.getDocumentElement()));
        }
    }

    @Test
    void emptyTemplatePropertyIsIgnored() throws Exception {
        Document document = runWithMembers("to-local-apps", tempDir,
                furniture("F", implicitGeometry(1, "<core:relativeGMLGeometry/>")) + globalAppearance(MATERIAL));

        assertEquals(1, elements(document, "*", "ImplicitGeometry").size());
    }

    @Test
    void existingTemplateAppearancesAreNotDuplicated() throws Exception {
        Document document = runWithDocument("to-local-apps", tempDir, """
                <CityModel xmlns="http://www.opengis.net/citygml/3.0"
                           xmlns:frn="http://www.opengis.net/citygml/cityfurniture/3.0"
                           xmlns:app="http://www.opengis.net/citygml/appearance/3.0"
                           xmlns:gml="http://www.opengis.net/gml/3.2"
                           xmlns:xlink="http://www.w3.org/1999/xlink">
                  <cityObjectMember><frn:CityFurniture gml:id="A"><lod1ImplicitRepresentation><ImplicitGeometry>
                    <relativeGeometry>%s</relativeGeometry>
                    <appearance><app:Appearance gml:id="LOCAL"><app:surfaceData>%s</app:surfaceData></app:Appearance></appearance>
                  </ImplicitGeometry></lod1ImplicitRepresentation></frn:CityFurniture></cityObjectMember>
                  <cityObjectMember><frn:CityFurniture gml:id="B"><lod1ImplicitRepresentation><ImplicitGeometry>
                    <relativeGeometry xlink:href="#P"/>
                    <appearance xlink:href="#LOCAL"/>
                  </ImplicitGeometry></lod1ImplicitRepresentation></frn:CityFurniture></cityObjectMember>
                  <appearanceMember><app:Appearance><app:surfaceData>%s</app:surfaceData></app:Appearance></appearanceMember>
                </CityModel>
                """.formatted(polygon("P"), MATERIAL, MATERIAL));

        assertEquals(2, elements(document, APP, "Appearance").size());
        for (Element implicitGeometry : elements(document, "*", "ImplicitGeometry")) {
            assertEquals(2, children(implicitGeometry, "appearance").size());
        }

        assertReferencesResolved(document);
    }

    @Test
    void sharedTextureCoordinatesKeepTheirTarget() throws Exception {
        String texture = """
                <app:ParameterizedTexture>
                  <app:imageURI>texture.png</app:imageURI>
                  <app:target uri="#P1">
                    <app:TexCoordGen gml:id="TC">
                      <app:worldToTexture>1 0 0 0 0 1 0 0 0 0 0 1</app:worldToTexture>
                    </app:TexCoordGen>
                  </app:target>
                  <app:target uri="#P2" xlink:href="#TC"/>
                </app:ParameterizedTexture>
                """;

        Document document = run("to-local-apps", tempDir, "", part("BP1", "P1") + part("BP2", "P2"),
                globalAppearance(texture), "-t", "child");

        for (String id : List.of("1", "2")) {
            Element part = byId(document, "BP" + id);
            assertEquals(1, children(part, "target").size());
            assertEquals("#P" + id, children(part, "target").get(0).getAttribute("uri"));
            assertEquals(1, children(part, "TexCoordGen").size());
            assertEquals("", getId(children(part, "TexCoordGen").get(0)));
        }
    }

    @Test
    void surfaceDataWithoutTargetsStaysGlobal() throws Exception {
        String texture = """
                <app:GeoreferencedTexture>
                  <app:imageURI>texture.tif</app:imageURI>
                </app:GeoreferencedTexture>
                """;

        Document document = run("to-local-apps", tempDir, "", multiSurface(2, member(polygon("P"))),
                globalAppearance(material("", "P", "MISSING")) + globalAppearance(material("", "MISSING"))
                        + globalAppearance(texture));

        assertEquals(List.of("#P"), targetsOf(document.getDocumentElement()));
        assertEquals(1, elements(document, "*", "appearanceMember").size());
        assertEquals(1, elements(document, "*", "GeoreferencedTexture").size());
    }

    @Test
    void localReferenceToGlobalSurfaceDataIsReplacedByCopy() throws Exception {
        String local = "<app:appearance><app:Appearance><app:theme>local</app:theme>" +
                "<app:surfaceDataMember xlink:href=\"#M\"/></app:Appearance></app:appearance>";

        Document document = run("to-local-apps", tempDir, local, multiSurface(2, member(polygon("P"))),
                globalAppearance(material(" gml:id=\"M\"", "P", "OTHER")));

        assertEquals(2, elements(document, "*", "Appearance").size());
        assertEquals(List.of("#P", "#P"), targetsOf(document.getDocumentElement()));
        assertReferencesResolved(document);
    }

    @Test
    void fileWithoutGlobalAppearancesIsWritten() throws Exception {
        String geometries = multiSurface(2, member(polygon("P")));

        assertEquals(1, elements(run("to-local-apps", tempDir, "", geometries, ""), "*", "Polygon").size());
        assertEquals(1, elements(run("to-local-apps", tempDir, "", geometries, "", "-v", "3.0"),
                "http://www.opengis.net/citygml/building/3.0", "Building").size());

        Path input = tempDir.resolve("input.gml");
        String content = Files.readString(input);
        assertEquals(0, execute("to-local-apps", "-O", input.toString()));
        assertEquals(content, Files.readString(input));
    }

    private String part(String id, String polygonId) {
        return """
                <bldg:consistsOfBuildingPart>
                  <bldg:BuildingPart gml:id="%s">
                    <bldg:lod2MultiSurface><gml:MultiSurface>%s</gml:MultiSurface></bldg:lod2MultiSurface>
                  </bldg:BuildingPart>
                </bldg:consistsOfBuildingPart>
                """.formatted(id, member(polygon(polygonId)));
    }

    private String material(String attributes, String... targets) {
        StringBuilder builder = new StringBuilder("<app:X3DMaterial" + attributes + ">");
        for (String target : targets) {
            builder.append("<app:target>#").append(target).append("</app:target>");
        }

        return builder.append("</app:X3DMaterial>").toString();
    }

    private String furniture(String id, String content) {
        return """
                <core:cityObjectMember>
                  <frn:CityFurniture xmlns:frn="http://www.opengis.net/citygml/cityfurniture/2.0" gml:id="%s">%s</frn:CityFurniture>
                </core:cityObjectMember>
                """.formatted(id, content);
    }

    private String geometry(int lod, String polygonId) {
        return "<frn:lod%1$dGeometry><gml:MultiSurface>%2$s</gml:MultiSurface></frn:lod%1$dGeometry>"
                .formatted(lod, member(polygon(polygonId)));
    }

    private String template(int lod, String id, String polygonId) {
        return implicitGeometry(lod, """
                <core:relativeGMLGeometry>
                  <gml:MultiSurface gml:id="%s">%s</gml:MultiSurface>
                </core:relativeGMLGeometry>
                """.formatted(id, member(polygon(polygonId))));
    }

    private String templateReference(String id) {
        return implicitGeometry(1, "<core:relativeGMLGeometry xlink:href=\"#" + id + "\"/>");
    }

    private String implicitGeometry(int lod, String relativeGeometry) {
        return """
                <frn:lod%1$dImplicitRepresentation>
                  <core:ImplicitGeometry>%2$s</core:ImplicitGeometry>
                </frn:lod%1$dImplicitRepresentation>
                """.formatted(lod, relativeGeometry);
    }

    private String getId(Element element) {
        String id = element.getAttributeNS(GML, "id");
        return !id.isEmpty() ? id : element.getAttributeNS("http://www.opengis.net/gml", "id");
    }

    private Element byId(Document document, String id) {
        return elements(document, "*", "*").stream()
                .filter(element -> id.equals(getId(element)))
                .findFirst().orElseThrow();
    }

    private String appearanceReference(Document document, String id) {
        return children(byId(document, id), "appearance").get(0).getAttributeNS(XLINK, "href");
    }

    private List<Element> children(Element parent, String name) {
        return elements(parent.getOwnerDocument(), "*", name).stream()
                .filter(element -> (parent.compareDocumentPosition(element)
                        & Node.DOCUMENT_POSITION_CONTAINED_BY) != 0)
                .toList();
    }

    private List<String> targetsOf(Element parent) {
        return children(parent, "target").stream()
                .map(element -> element.getTextContent().trim())
                .sorted()
                .toList();
    }

    private String target(String textureCoordinates) {
        return """
                <app:target uri="#P">
                  <app:TexCoordList>
                    <app:textureCoordinates ring="#P_ring">%s</app:textureCoordinates>
                  </app:TexCoordList>
                </app:target>
                """.formatted(textureCoordinates);
    }
}
