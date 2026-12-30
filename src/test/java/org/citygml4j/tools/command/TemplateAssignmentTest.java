/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;

import java.nio.file.Path;
import java.util.List;

import static org.citygml4j.tools.CityGMLTestDataset.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

public class TemplateAssignmentTest {
    private static final String TEMPLATE = "<core:relativeGMLGeometry>" + polygon("P") + "</core:relativeGMLGeometry>";
    private static final String TEMPLATE_REFERENCE = "<core:relativeGMLGeometry xlink:href=\"#P\"/>";

    @TempDir
    Path tempDir;

    @Test
    void templateOfRemovedLodIsMovedToFirstReference() throws Exception {
        String owner = building("A", 2, TEMPLATE);
        String references = building("B", 3, TEMPLATE_REFERENCE) + building("C", 3, TEMPLATE_REFERENCE);

        for (String members : List.of(owner + references, references + owner)) {
            Document document = filterLods(members + globalAppearance(MATERIAL), 3);

            assertEquals(2, elements(document, "*", "ImplicitGeometry").size());
            assertTemplateWithMaterial(document);
        }
    }

    @Test
    void upgradeKeepsTemplateOfSkippedLod() throws Exception {
        String owner = building("A", 4, TEMPLATE);
        String references = building("B", 2, TEMPLATE_REFERENCE) + building("C", 3, TEMPLATE_REFERENCE);

        for (String members : List.of(owner + references, references + owner)) {
            for (List<String> options : List.of(List.<String>of(), List.of("--use-lod4-as-lod3"))) {
                Document document = runWithMembers("upgrade", tempDir, members + globalAppearance(MATERIAL),
                        options.toArray(String[]::new));

                assertEquals(options.isEmpty() ? 2 : 3, elements(document, "*", "ImplicitGeometry").size());
                assertTemplateWithMaterial(document);
            }
        }
    }

    @Test
    void templateIsWrittenOnceIfOwnerIsKept() throws Exception {
        Document document = filterLods(building("B", 3, TEMPLATE_REFERENCE) + building("A", 3, TEMPLATE)
                + globalAppearance(MATERIAL), 3);

        assertEquals(2, elements(document, "*", "ImplicitGeometry").size());
        assertTemplateWithMaterial(document);
    }

    @Test
    void unusedTemplateAndAppearanceAreRemoved() throws Exception {
        Document document = filterLods(building("A", 2, TEMPLATE) + building("B", 2, TEMPLATE_REFERENCE)
                + globalAppearance(MATERIAL), 3);

        assertEquals(List.of(), polygonIds(document));
        assertEquals(List.of(), targets(document));
    }

    @Test
    void subsetKeepsTemplateOfNestedCityObject() throws Exception {
        Document document = subset(building("A", 2, TEMPLATE) + building("B", 3, TEMPLATE_REFERENCE)
                + globalAppearance(MATERIAL));

        assertEquals(1, elements(document, "*", "ImplicitGeometry").size());
        assertTemplateWithMaterial(document);
    }

    @Test
    void toLocalAppsKeepsAppearanceOfNestedTemplate() throws Exception {
        assertTemplateWithMaterial(runWithMembers("to-local-apps", tempDir,
                building("A", 2, TEMPLATE) + globalAppearance(MATERIAL), "--citygml-version", "3.0"));
    }

    @Test
    void unresolvableTemplateReferenceIsKept() throws Exception {
        String members = building("B", 3, TEMPLATE_REFERENCE);

        for (Document document : List.of(filterLods(members, 3), subset(members))) {
            assertEquals("#P", elements(document, "*", "relativeGeometry").get(0).getAttributeNS(XLINK, "href"));
        }
    }

    @Test
    void appearanceOfTemplateIsMovedToFirstReference() throws Exception {
        String appearance = """
                <appearance>
                  <app:Appearance gml:id="APP">
                    <app:surfaceData>
                      <app:X3DMaterial>
                        <app:diffuseColor>1 0 0</app:diffuseColor>
                        <app:target>#P</app:target>
                      </app:X3DMaterial>
                    </app:surfaceData>
                  </app:Appearance>
                </appearance>
                """;
        String input = """
                <CityModel xmlns="http://www.opengis.net/citygml/3.0"
                           xmlns:frn="http://www.opengis.net/citygml/cityfurniture/3.0"
                           xmlns:app="http://www.opengis.net/citygml/appearance/3.0"
                           xmlns:gml="http://www.opengis.net/gml/3.2"
                           xmlns:xlink="http://www.w3.org/1999/xlink">%s%s%s</CityModel>
                """.formatted(
                cityFurniture("A", 2, "<relativeGeometry>" + polygon("P") + "</relativeGeometry>" + appearance),
                cityFurniture("B", 3, "<relativeGeometry xlink:href=\"#P\"/><appearance xlink:href=\"#APP\"/>"),
                cityFurniture("C", 3, "<relativeGeometry xlink:href=\"#P\"/><appearance xlink:href=\"#APP\"/>"));

        for (Document document : List.of(
                runWithDocument("filter-lods", tempDir, input, "--lod", "3"),
                runWithDocument("subset", tempDir, input, "--id", "B,C"))) {
            assertEquals(2, elements(document, "*", "ImplicitGeometry").size());
            assertEquals(1, elements(document, APP, "Appearance").size());
            assertTemplateWithMaterial(document);
        }
    }

    private void assertTemplateWithMaterial(Document document) {
        assertEquals(List.of("P"), polygonIds(document));
        assertEquals(List.of("P"), targets(document));
        assertReferencesResolved(document);
    }

    private Document filterLods(String members, int lod) throws Exception {
        return runWithMembers("filter-lods", tempDir, members,
                "--lod", String.valueOf(lod), "--citygml-version", "3.0");
    }

    private Document subset(String members) throws Exception {
        return runWithMembers("subset", tempDir, members, "--id", "B", "--citygml-version", "3.0");
    }

    private String building(String id, int lod, String relativeGeometry) {
        return """
                <core:cityObjectMember>
                  <bldg:Building gml:id="%1$s">
                    <bldg:outerBuildingInstallation>
                      <bldg:BuildingInstallation>
                        <bldg:lod%2$dImplicitRepresentation>
                          <core:ImplicitGeometry>
                            <core:transformationMatrix>1 0 0 0 0 1 0 0 0 0 1 0 0 0 0 1</core:transformationMatrix>
                            %3$s
                            <core:referencePoint>
                              <gml:Point><gml:pos srsDimension="3">1 1 1</gml:pos></gml:Point>
                            </core:referencePoint>
                          </core:ImplicitGeometry>
                        </bldg:lod%2$dImplicitRepresentation>
                      </bldg:BuildingInstallation>
                    </bldg:outerBuildingInstallation>
                  </bldg:Building>
                </core:cityObjectMember>
                """.formatted(id, lod, relativeGeometry);
    }

    private String cityFurniture(String id, int lod, String content) {
        return """
                <cityObjectMember>
                  <frn:CityFurniture gml:id="%1$s">
                    <lod%2$dImplicitRepresentation>
                      <ImplicitGeometry>
                        <transformationMatrix>1 0 0 0 0 1 0 0 0 0 1 0 0 0 0 1</transformationMatrix>
                        <referencePoint>
                          <gml:Point><gml:pos srsDimension="3">1 1 1</gml:pos></gml:Point>
                        </referencePoint>
                        %3$s
                      </ImplicitGeometry>
                    </lod%2$dImplicitRepresentation>
                  </frn:CityFurniture>
                </cityObjectMember>
                """.formatted(id, lod, content);
    }
}
