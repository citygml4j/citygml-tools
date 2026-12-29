/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.merge;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.citygml4j.tools.CityGMLTestDataset.*;
import static org.junit.jupiter.api.Assertions.*;

public class MergeCommandTest {
    private static final String CRS = "EPSG:25832";
    private static final String OTHER_CRS = "EPSG:25833";

    @TempDir
    Path tempDir;
    private Path inputDir;
    private Path output;

    @BeforeEach
    void setUp() throws Exception {
        inputDir = Files.createDirectory(tempDir.resolve("input"));
        output = tempDir.resolve("city.gml");
    }

    @Test
    void resourcesOfDifferentOutputFilesAreKeptApart() throws Exception {
        Path a = write("a.gml", building("A", "") + texture("a.jpg"));
        Path b = write("b.gml", building("B", "") + texture("b.jpg"));
        writeFile("a.jpg", "A");
        writeFile("b.jpg", "B");
        Path other = tempDir.resolve("other.gml");

        assertEquals("city_textures/1/tex_1.jpg", imageURI(merge(output, a)));
        assertEquals("other_textures/1/tex_1.jpg", imageURI(merge(other, b)));
        assertEquals("A", Files.readString(tempDir.resolve("city_textures/1/tex_1.jpg")));
        assertEquals("B", Files.readString(tempDir.resolve("other_textures/1/tex_1.jpg")));

        merge(output, a);
        assertEquals(1, countFiles(tempDir.resolve("city_textures")));
    }

    @Test
    void existingFilesInCustomDirectoryAreNotOverwritten() throws Exception {
        Path a = write("a.gml", building("A", "") + texture("a.jpg"));
        Path b = write("b.gml", building("B", "") + texture("b.jpg"));
        writeFile("a.jpg", "A");
        writeFile("b.jpg", "B");

        assertEquals("tex/1/tex_1.jpg", imageURI(merge(output, a, "-t", "tex")));
        assertEquals("tex/2/tex_2.jpg", imageURI(merge(tempDir.resolve("other.gml"), b, "-t", "tex")));
        assertEquals("A", Files.readString(tempDir.resolve("tex/1/tex_1.jpg")));
        assertEquals("B", Files.readString(tempDir.resolve("tex/2/tex_2.jpg")));

        Files.move(tempDir.resolve("tex/2/tex_2.jpg"), tempDir.resolve("tex/2/tex_12.png"));
        assertEquals("tex/3/tex_13.jpg", imageURI(merge(output, a, "-t", "tex")));
    }

    @Test
    void resourcesOfInputFilesAreNotOverwritten() throws Exception {
        Files.createDirectories(tempDir.resolve("city_textures/1"));
        Files.writeString(tempDir.resolve("city_textures/1/tex_1.jpg"), "A");
        Path input = tempDir.resolve("derived.gml");
        Files.writeString(input, document("", building("A", "") + texture("city_textures/1/tex_1.jpg")));

        assertNotEquals(0, execute("merge", "-o", output.toString(), input.toString()));
        assertEquals("A", Files.readString(tempDir.resolve("city_textures/1/tex_1.jpg")));
    }

    @Test
    void libraryObjectsAndPointFilesUseTheirOwnDirectories() throws Exception {
        Path input = writeFile("a.gml", document3("""
                <core:cityObjectMember>
                  <bldg:Building gml:id="B">
                    <core:pointCloud>
                      <pcl:PointCloud>
                        <pcl:mimeType>application/vnd.las</pcl:mimeType>
                        <pcl:pointFile>points.las</pcl:pointFile>
                      </pcl:PointCloud>
                    </core:pointCloud>
                    <core:lod2ImplicitRepresentation>
                      <core:ImplicitGeometry>
                        <core:libraryObject>tree.obj</core:libraryObject>
                      </core:ImplicitGeometry>
                    </core:lod2ImplicitRepresentation>
                  </bldg:Building>
                </core:cityObjectMember>
                """));
        writeFile("points.las", "P");
        writeFile("tree.obj", "T");

        Document document = merge(output, input, "-l", "lib", "-p", "pnt");
        assertEquals("pnt/1/pnt_1.las", text(document, "pointFile"));
        assertEquals("lib/1/lib_1.obj", text(document, "libraryObject"));
        assertEquals("P", Files.readString(tempDir.resolve("pnt/1/pnt_1.las")));
        assertEquals("T", Files.readString(tempDir.resolve("lib/1/lib_1.obj")));
    }

    @Test
    void timeseriesFilesAreCopied() throws Exception {
        Path input = writeFile("a.gml", document3(tabulatedTimeseries("data.csv")));
        writeFile("data.csv", "1");

        assertEquals("city_timeseries/1/tms_1.csv", text(merge(output, input), "fileLocation"));
        assertEquals("1", Files.readString(tempDir.resolve("city_timeseries/1/tms_1.csv")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing.jpg", "data:image/png;base64,AAAA", "https://example.com/a.jpg", "mis?sing.jpg"})
    void locationOfUnavailableResourceIsKept(String location) throws Exception {
        Path input = write("a.gml", building("A", "") + texture(location));

        assertEquals(location, imageURI(merge(output, input)));
        assertFalse(Files.exists(tempDir.resolve("city_textures")));
    }

    @Test
    void resourceWithoutExtensionIsCopied() throws Exception {
        Path input = write("a.gml", building("A", "") + texture("image"));
        writeFile("image", "A");

        assertEquals("city_textures/1/tex_1", imageURI(merge(output, input)));
        assertEquals("A", Files.readString(tempDir.resolve("city_textures/1/tex_1")));
    }

    @Test
    void worldFileIsCopied() throws Exception {
        Path input = write("a.gml", building("A", "") + globalAppearance("""
                <app:GeoreferencedTexture>
                  <app:imageURI>image.tif</app:imageURI>
                </app:GeoreferencedTexture>
                """));
        writeFile("image.tif", "A");
        writeFile("image.tfw", "short");

        merge(output, input);
        assertEquals("short", Files.readString(tempDir.resolve("city_textures/1/tex_1.tifw")));

        writeFile("image.tifw", "long");
        merge(output, input);
        assertEquals("long", Files.readString(tempDir.resolve("city_textures/1/tex_1.tifw")));
    }

    @Test
    void outputFileMustNotBeNamedAsInputFile() throws Exception {
        Path a = write("a.gml", building("A", ""));
        Path b = write("b.gml", building("B", ""));
        String content = Files.readString(a);

        assertNotEquals(0, execute("merge", "-o", a.toString(), a.toString(), b.toString()));
        assertEquals(content, Files.readString(a));
    }

    @Test
    void outputFileInInputDirectoryIsSkipped() throws Exception {
        write("a.gml", building("A", ""));
        Path merged = inputDir.resolve("merged.gml");

        for (int i = 0; i < 2; i++) {
            assertEquals(List.of("A"), buildingIds(merge(merged, inputDir)));
        }

        Files.delete(inputDir.resolve("a.gml"));
        String content = Files.readString(merged);
        assertNotEquals(0, execute("merge", "-o", merged.toString(), inputDir.toString()));
        assertEquals(content, Files.readString(merged));
    }

    @Test
    void repeatedInputFileIsMergedOnce() throws Exception {
        Path a = write("a.gml", building("A", ""));
        write("b.gml", building("B", ""));

        assertEquals(List.of("A", "B"), buildingIds(merge(output, a, inputDir.toString())));
    }

    @Test
    void commonRootExtentIsWritten() throws Exception {
        writeFile("a.gml", document(envelope(CRS, 0), building("A", "")));
        writeFile("b.gml", document(envelope(CRS, 5), building("B", "")));

        Document document = merge(output, inputDir);
        List<Element> envelopes = elements(document, "*", "Envelope");
        assertEquals(1, envelopes.size());
        assertEquals("CityModel", envelopes.getFirst().getParentNode().getParentNode().getLocalName());
        assertEquals(CRS, envelopes.getFirst().getAttribute("srsName"));
        assertEquals("0.0 0.0 0.0", text(document, "lowerCorner"));
        assertEquals("6.0 1.0 1.0", text(document, "upperCorner"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void differentReferenceSystemsAreAssignedToFeatures(boolean computeExtent) throws Exception {
        writeFile("a.gml", document(envelope(CRS, 0), building("A", "")));
        writeFile("b.gml", document(envelope(OTHER_CRS, 5), building("B", envelope(null, 5))));

        Document document = computeExtent ? merge(output, inputDir, "-c") : merge(output, inputDir);
        assertEquals(CRS, featureSrsName(document, "A"));
        assertEquals(OTHER_CRS, featureSrsName(document, "B"));
        assertEquals(2, elements(document, "*", "Envelope").size());
    }

    @Test
    void referenceSystemIsAssignedToFeaturesIfRootExtentIsMissing() throws Exception {
        writeFile("a.gml", document(envelope(CRS, 0), building("A", "")));
        write("b.gml", building("B", ""));

        Document document = merge(output, inputDir);
        assertEquals(CRS, featureSrsName(document, "A"));
        assertNull(featureSrsName(document, "B"));
        assertEquals(1, elements(document, "*", "Envelope").size());
    }

    @Test
    void computedExtentIncludesFilesWithoutRootExtent() throws Exception {
        write("a.gml", building("A", ""));
        writeFile("b.gml", document(envelope(CRS, 5), building("B", "")));

        Document document = merge(output, inputDir, "-c");
        assertEquals("0.0 0.0 0.0", text(document, "lowerCorner"));
        assertEquals("6.0 1.0 1.0", text(document, "upperCorner"));
    }

    @Test
    void replacedIdsAreUniqueAndResolvable() throws Exception {
        String members = building("A", "") + texture("missing.jpg") + globalAppearance(MATERIAL);
        write("a.gml", members);
        write("b.gml", members);

        Document document = merge(output, inputDir, "-i", "replace_all", "-v", "3.0");
        List<String> polygonIds = polygonIds(document);
        assertEquals(2, polygonIds.stream().distinct().count());
        assertEquals(Stream.concat(polygonIds.stream(), polygonIds.stream()).sorted().toList(), targets(document));
    }

    @ParameterizedTest
    @ValueSource(strings = {"replace_all", "keep_toplevel"})
    void onlyLocalReferencesAreReplaced(String idMode) throws Exception {
        Path input = writeFile("a.gml", document3("""
                <core:cityObjectMember>
                  <bldg:Building gml:id="B">
                    <core:generalizesTo xlink:href="https://example.com/wfs?ID=77"/>
                    <core:generalizesTo xlink:href="other.gml#Z"/>
                    <core:generalizesTo xlink:href="#UNKNOWN"/>
                  </bldg:Building>
                </core:cityObjectMember>
                """));

        List<String> references = elements(merge(output, input, "-i", idMode), "*", "generalizesTo").stream()
                .map(element -> element.getAttributeNS(XLINK, "href"))
                .toList();
        assertEquals(List.of("https://example.com/wfs?ID=77", "other.gml#Z"), references.subList(0, 2));
        assertNotEquals("#UNKNOWN", references.get(2));
    }

    @Test
    void versionTransitionWithoutOldFeatureIsMerged() throws Exception {
        Path input = writeFile("a.gml", document3("""
                <core:cityObjectMember>
                  <bldg:Building gml:id="B"/>
                </core:cityObjectMember>
                <core:versionTransitionMember>
                  <vers:VersionTransition gml:id="V">
                    <vers:transaction>
                      <vers:Transaction>
                        <vers:type>insert</vers:type>
                        <vers:newFeature xlink:href="#B"/>
                      </vers:Transaction>
                    </vers:transaction>
                  </vers:VersionTransition>
                </core:versionTransitionMember>
                """));

        Document document = merge(output, input, "-i", "replace_all");
        assertEquals(1, elements(document, "*", "newFeature").size());
        assertReferencesResolved(document);
    }

    private Path write(String fileName, String members) throws Exception {
        return writeFile(fileName, document("", members));
    }

    private Path writeFile(String fileName, String content) throws Exception {
        return Files.writeString(inputDir.resolve(fileName), content);
    }

    private Document merge(Path output, Path input, String... options) throws Exception {
        List<String> args = new ArrayList<>(List.of("merge", "-o", output.toString()));
        args.addAll(List.of(options));
        args.add(input.toString());
        assertEquals(0, execute(args.toArray(new String[0])));
        return parse(output);
    }

    private static String document(String envelope, String members) {
        return """
                <core:CityModel xmlns:core="http://www.opengis.net/citygml/2.0"
                                xmlns:bldg="http://www.opengis.net/citygml/building/2.0"
                                xmlns:app="http://www.opengis.net/citygml/appearance/2.0"
                                xmlns:gml="http://www.opengis.net/gml">%s%s</core:CityModel>
                """.formatted(envelope, members);
    }

    private static String document3(String members) {
        return """
                <core:CityModel xmlns:core="http://www.opengis.net/citygml/3.0"
                                xmlns:bldg="http://www.opengis.net/citygml/building/3.0"
                                xmlns:dyn="http://www.opengis.net/citygml/dynamizer/3.0"
                                xmlns:pcl="http://www.opengis.net/citygml/pointcloud/3.0"
                                xmlns:vers="http://www.opengis.net/citygml/versioning/3.0"
                                xmlns:gml="http://www.opengis.net/gml/3.2"
                                xmlns:xlink="http://www.w3.org/1999/xlink">%s</core:CityModel>
                """.formatted(members);
    }

    private static String building(String id, String envelope) {
        return """
                <core:cityObjectMember>
                  <bldg:Building gml:id="%s">%s%s</bldg:Building>
                </core:cityObjectMember>
                """.formatted(id, envelope, multiSurface(2, member(polygon("P"))));
    }

    private static String texture(String imageURI) {
        return globalAppearance("""
                <app:ParameterizedTexture>
                  <app:imageURI>%s</app:imageURI>
                  <app:target uri="#P">
                    <app:TexCoordList>
                      <app:textureCoordinates ring="#P_ring">0 0 1 0 1 1 0 1 0 0</app:textureCoordinates>
                    </app:TexCoordList>
                  </app:target>
                </app:ParameterizedTexture>
                """.formatted(imageURI));
    }

    private static String envelope(String srsName, int offset) {
        return """
                <gml:boundedBy>
                  <gml:Envelope %s srsDimension="3">
                    <gml:lowerCorner>%d 0 0</gml:lowerCorner>
                    <gml:upperCorner>%d 1 1</gml:upperCorner>
                  </gml:Envelope>
                </gml:boundedBy>
                """.formatted(srsName != null ? "srsName=\"" + srsName + "\"" : "", offset, offset + 1);
    }

    private static String imageURI(Document document) {
        return text(document, "imageURI");
    }

    private static String text(Document document, String name) {
        return elements(document, "*", name).getFirst().getTextContent();
    }

    private static List<String> buildingIds(Document document) {
        return elements(document, "*", "Building").stream()
                .map(MergeCommandTest::id)
                .toList();
    }

    private static String featureSrsName(Document document, String id) {
        return elements(document, "*", "Envelope").stream()
                .filter(envelope -> id.equals(id((Element) envelope.getParentNode().getParentNode())))
                .map(envelope -> envelope.getAttribute("srsName"))
                .findFirst().orElse(null);
    }

    private static String id(Element element) {
        return element.getAttributeNS("http://www.opengis.net/gml", "id");
    }

    private static long countFiles(Path directory) throws Exception {
        try (Stream<Path> files = Files.walk(directory)) {
            return files.filter(Files::isRegularFile).count();
        }
    }
}
