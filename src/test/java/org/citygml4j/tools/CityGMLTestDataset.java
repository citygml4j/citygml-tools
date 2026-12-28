/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import picocli.CommandLine;

import javax.xml.parsers.DocumentBuilderFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class CityGMLTestDataset {
    public static final String GML = "http://www.opengis.net/gml/3.2";
    public static final String APP = "http://www.opengis.net/citygml/appearance/3.0";
    public static final String XLINK = "http://www.w3.org/1999/xlink";

    public static final String MATERIAL = """
            <app:X3DMaterial>
              <app:diffuseColor>1 0 0</app:diffuseColor>
              <app:target>#P</app:target>
            </app:X3DMaterial>
            """;

    private CityGMLTestDataset() {
    }

    public static Document run(String command, Path tempDir, String localAppearance, String geometries, String globalAppearance, String... options) throws Exception {
        return runWithMembers(command, tempDir, """
                <core:cityObjectMember>
                  <bldg:Building gml:id="B">%s%s</bldg:Building>
                </core:cityObjectMember>
                %s
                """.formatted(localAppearance, geometries, globalAppearance), options);
    }

    public static Document runWithMembers(String command, Path tempDir, String members, String... options) throws Exception {
        return runWithDocument(command, tempDir, """
                <core:CityModel xmlns:core="http://www.opengis.net/citygml/2.0"
                                xmlns:bldg="http://www.opengis.net/citygml/building/2.0"
                                xmlns:app="http://www.opengis.net/citygml/appearance/2.0"
                                xmlns:gml="http://www.opengis.net/gml"
                                xmlns:xlink="http://www.w3.org/1999/xlink">%s</core:CityModel>
                """.formatted(members), options);
    }

    public static Document runWithDocument(String command, Path tempDir, String document, String... options) throws Exception {
        Path input = tempDir.resolve("input.gml");
        Path output = Files.createTempDirectory(tempDir, "output");
        Files.writeString(input, document);

        List<String> args = new ArrayList<>(List.of(command));
        args.addAll(List.of(options));
        args.addAll(List.of("-o", output.toString(), input.toString()));
        assertEquals(CommandLine.ExitCode.OK, execute(args.toArray(new String[0])));

        return parse(output.resolve(input.getFileName()));
    }

    public static int execute(String... args) throws Exception {
        return new CityGMLTools().execute(args);
    }

    public static Document parse(Path file) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(file.toFile());
    }

    public static String tabulatedTimeseries(String fileLocation) {
        return """
                <core:cityObjectMember>
                  <bldg:Building gml:id="B">
                    <core:dynamizer>
                      <dyn:Dynamizer>
                        <dyn:attributeRef>B</dyn:attributeRef>
                        <dyn:dynamicData>
                          <dyn:TabulatedFileTimeseries>
                            <dyn:fileLocation>%s</dyn:fileLocation>
                          </dyn:TabulatedFileTimeseries>
                        </dyn:dynamicData>
                      </dyn:Dynamizer>
                    </core:dynamizer>
                  </bldg:Building>
                </core:cityObjectMember>
                """.formatted(fileLocation);
    }

    public static void assertReferencesResolved(Document document) {
        Set<String> ids = new HashSet<>();
        List<String> references = new ArrayList<>();
        for (Element element : elements(document, "*", "*")) {
            ids.add("#" + element.getAttributeNS(GML, "id"));
            if (element.hasAttributeNS(XLINK, "href")) {
                references.add(element.getAttributeNS(XLINK, "href"));
            }
        }

        assertTrue(ids.containsAll(references), () -> "Unresolved references in " + references);
    }

    public static List<Element> elements(Document document, String namespace, String name) {
        NodeList nodes = document.getElementsByTagNameNS(namespace, name);
        List<Element> elements = new ArrayList<>();
        for (int i = 0; i < nodes.getLength(); i++) {
            elements.add((Element) nodes.item(i));
        }

        return elements;
    }

    public static List<String> polygonIds(Document document) {
        return elements(document, GML, "Polygon").stream()
                .map(element -> element.getAttributeNS(GML, "id"))
                .sorted()
                .toList();
    }

    public static List<String> targets(Document document) {
        return elements(document, APP, "target").stream()
                .map(element -> element.getTextContent().trim().replaceFirst("^#", ""))
                .sorted()
                .toList();
    }

    public static String sharedPolygon(int lod, int referencingLod) {
        return multiSurface(lod, member(polygon("P"))) + multiSurface(referencingLod, reference("P"));
    }

    public static String multiSurface(int lod, String members) {
        return """
                <bldg:lod%1$dMultiSurface>
                  <gml:MultiSurface gml:id="MS%1$d">%2$s</gml:MultiSurface>
                </bldg:lod%1$dMultiSurface>
                """.formatted(lod, members);
    }

    public static String member(String surface) {
        return "<gml:surfaceMember>" + surface + "</gml:surfaceMember>";
    }

    public static String reference(String id) {
        return "<gml:surfaceMember xlink:href=\"#" + id + "\"/>";
    }

    public static String polygon(String id) {
        return """
                <gml:Polygon gml:id="%1$s">
                  <gml:exterior>
                    <gml:LinearRing gml:id="%1$s_ring">
                      <gml:posList srsDimension="3">0 0 0 1 0 0 1 1 0 0 1 0 0 0 0</gml:posList>
                    </gml:LinearRing>
                  </gml:exterior>
                </gml:Polygon>
                """.formatted(id);
    }

    public static String localAppearance(String surfaceData) {
        return "<app:appearance>" + appearance(surfaceData) + "</app:appearance>";
    }

    public static String globalAppearance(String surfaceData) {
        return "<app:appearanceMember>" + appearance(surfaceData) + "</app:appearanceMember>";
    }

    public static String appearance(String surfaceData) {
        return """
                <app:Appearance>
                  <app:theme>theme</app:theme>
                  <app:surfaceDataMember>%s</app:surfaceDataMember>
                </app:Appearance>
                """.formatted(surfaceData);
    }
}
