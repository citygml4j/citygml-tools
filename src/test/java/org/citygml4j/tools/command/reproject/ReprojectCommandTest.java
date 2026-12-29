/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.reproject;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import picocli.CommandLine;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.citygml4j.tools.CityGMLTestDataset.*;
import static org.junit.jupiter.api.Assertions.*;

public class ReprojectCommandTest {
    private static final String GML2 = "http://www.opengis.net/gml";
    private static final String CORE2 = "http://www.opengis.net/citygml/2.0";
    private static final String SOURCE = "EPSG:25833";
    private static final String TARGET = "EPSG:25832";
    private static final String TARGET_URL = "http://www.opengis.net/def/crs/EPSG/0/25832";
    private static final String COMPOUND_URL = "http://www.opengis.net/def/crs-compound?" +
            "1=http://www.opengis.net/def/crs/EPSG/0/25833&amp;2=http://www.opengis.net/def/crs/EPSG/0/7837";
    private static final String RING = "400000 5800000 10 401000 5800000 10 401000 5801000 20 400000 5801000 20 " +
            "400000 5800000 10";
    private static final String IDENTITY = "1 0 0 0 0 1 0 0 0 0 1 0 0 0 0 1";
    private static final String WKT = """
            PROJCS["Local",GEOGCS["ETRS89",DATUM["European_Terrestrial_Reference_System_1989",
            SPHEROID["GRS 1980",6378137,298.257222101]],PRIMEM["Greenwich",0],UNIT["degree",0.0174532925199433]],
            PROJECTION["Transverse_Mercator"],PARAMETER["latitude_of_origin",0],PARAMETER["central_meridian",13],
            PARAMETER["scale_factor",1],PARAMETER["false_easting",100000],PARAMETER["false_northing",0],
            UNIT["metre",1],AXIS["Easting",EAST],AXIS["Northing",NORTH]]""";
    private static final String UNKNOWN_DATUM_WKT = """
            GEOGCS["X",DATUM["Unknown local datum",SPHEROID["Bessel 1841",6377397.155,299.1528128]],
            PRIMEM["Greenwich",0],UNIT["degree",0.0174532925199433],AXIS["Lon",EAST],AXIS["Lat",NORTH]]""";

    @TempDir
    Path tempDir;

    @Test
    void rootEnvelopeContainsGeometry() throws Exception {
        Document document = reproject(envelope(SOURCE) + building(surface("")), "-t", TARGET);
        assertPosition(positions(document), 808680.1686, 5808659.5641, 10);
        assertEquals(List.of(TARGET_URL), srsNames(document));

        List<Double> lower = values(document, "lowerCorner").getFirst();
        List<Double> upper = values(document, "upperCorner").getFirst();
        List<Double> positions = positions(document);
        for (int i = 0; i < positions.size(); i++) {
            assertTrue(positions.get(i) >= lower.get(i % 3) - 1e-6);
            assertTrue(positions.get(i) <= upper.get(i % 3) + 1e-6);
        }
    }

    @Test
    void crsOfPreviousFileIsNotUsed() throws Exception {
        write("a.gml", envelope(SOURCE) + building(surface("")));
        write("b.gml", building(surface("")));
        assertEquals(CommandLine.ExitCode.SOFTWARE, execute("reproject", "-t", TARGET, "-o",
                tempDir.resolve("out").toString(), tempDir.toString()));
    }

    @Test
    void nestedEnvelopeWithoutCrsIsTransformed() throws Exception {
        Document document = reproject(building(envelope(SOURCE) + surface("") +
                "<bldg:consistsOfBuildingPart><bldg:BuildingPart>" + envelope(null) +
                "</bldg:BuildingPart></bldg:consistsOfBuildingPart>"), "-t", TARGET);
        List<List<Double>> corners = values(document, "lowerCorner");
        assertEquals(2, corners.size());
        assertPosition(corners.get(1), 808597.2184, 5808659.5641, 10);
        assertEquals(corners.get(0), corners.get(1));
    }

    @Test
    void envelopeWithoutAnyCrsIsReplaced() throws Exception {
        for (String members : List.of(envelope(null) + building(surface(SOURCE)),
                building(envelope(null) + surface(SOURCE)))) {
            Document document = reproject(members, "-t", TARGET);
            assertEquals(List.of(TARGET_URL), srsNames(document));
            assertEquals("Building", elements(document, GML2, "Envelope").getFirst()
                    .getParentNode().getParentNode().getLocalName());
            assertPosition(values(document, "lowerCorner").getFirst(), 808597.2184, 5808659.5641, 10);
        }
    }

    @Test
    void rootEnvelopeWithoutCornersIsAccepted() throws Exception {
        Document document = reproject("<gml:boundedBy><gml:Envelope srsName=\"" + SOURCE + "\"/></gml:boundedBy>" +
                building(surface("")), "-t", TARGET);
        assertPosition(positions(document), 808680.1686, 5808659.5641, 10);
    }

    @ParameterizedTest
    @ValueSource(strings = {"EPSG:4326", "http://www.opengis.net/def/crs/EPSG/0/4326", "urn:ogc:def:crs:EPSG::4326"})
    void longitudeFirstIsForced(String target) throws Exception {
        assertPosition(positions(reproject(envelope(SOURCE) + building(surface("")), "-t", target, "-f")),
                13.5321, 52.3412, 10);

        String surface = surface("").replace(RING, "52 13 10 52 14 10 53 14 20 52 13 10");
        assertPosition(positions(reproject(building(envelope(target) + surface), "-t", target, "-f")), 13, 52, 10);
        assertPosition(positions(reproject(building(envelope(target) + surface), "-t", target)), 52, 13, 10);
    }

    @Test
    void axisOrderIsSwappedForSameCrs() throws Exception {
        assertPosition(positions(reproject(envelope(SOURCE) + building(surface("")), "-t", SOURCE,
                "--swap-axis-order")), 5800000, 400000, 10);
    }

    @ParameterizedTest
    @CsvSource({
            "EPSG:25833, EPSG:4979, 10",
            "EPSG:25833+7837, EPSG:25832, 10",
            "EPSG:25833+7837, EPSG:25832+7837, 10",
            "EPSG:25833+5703, EPSG:25832+6360, 32.8083",
            "EPSG:4937, EPSG:4979, 9.9999"
    })
    void heightsFollowReferenceSystems(String source, String target, double expected) throws Exception {
        String surface = surface("");
        if (source.equals("EPSG:4937")) {
            surface = surface.replace(RING, "52 13 10 52 14 10 53 14 20 52 13 10");
        }

        assertEquals(expected, positions(reproject(building(surface), "-s", source, "-t", target)).get(2), 1e-3);
    }

    @ParameterizedTest
    @CsvSource({"EPSG:25833+7837, EPSG:4979", "EPSG:4979, EPSG:25832+7837", "EPSG:25833+5783, EPSG:25832+7837"})
    void differentHeightSystemsRequireUserChoice(String source, String target) throws Exception {
        String members = building(surface("").replace(RING, "52 13 10 52 14 10 53 14 20 52 13 10"));
        assertEquals(CommandLine.ExitCode.SOFTWARE, execute("reproject", "-s", source, "-t", target,
                write("a.gml", members).toString()));
        assertEquals(10, positions(reproject(members, "-s", source, "-t", target, "--keep-height-values")).get(2));
        assertEquals(47.5, positions(reproject(members, "-s", source, "-t", target, "--height-offset", "37.5")).get(2));
    }

    @ParameterizedTest
    @CsvSource({"EPSG:25832+7837, EPSG:4937, 1", "EPSG:4937, EPSG:25832+7837, -1", "EPSG:25832+7837, EPSG:4979, 1"})
    void includedGeoidGridConvertsHeights(String source, String target, int sign) throws Exception {
        String members = building(surface("").replace(RING, source.equals("EPSG:4937") ?
                "51.5687 8.1040 100 51.5688 8.1040 100 51.5688 8.1041 100 51.5687 8.1040 100" :
                "437898 5713570 100 437908 5713570 100 437908 5713580 100 437898 5713570 100"));
        double height = positions(reproject(members, "-s", source, "-t", target,
                "--height-grid", "de_bkg_gcg2016.tif")).get(2);
        assertEquals(46, sign * (height - 100), 1);
    }

    @ParameterizedTest
    @CsvSource({"EPSG:25832+5783, EPSG:4937", "EPSG:25832+5783, EPSG:25832+7837", "EPSG:2154+7837, EPSG:4937"})
    void unsuitableGridIsRejected(String source, String target) throws Exception {
        assertEquals(CommandLine.ExitCode.SOFTWARE, execute("reproject", "-s", source, "-t", target,
                "--height-grid", "de_bkg_gcg2016.tif", write("a.gml", building(surface(""))).toString()));
    }

    @Test
    void verticalGridIsUsedInBothDirections() throws Exception {
        Path grid = writeGrid("VERTICAL_OFFSET_VERTICAL_TO_VERTICAL", 5783, 7837);
        String members = building(surface(""));
        for (Map.Entry<String, Double> entry : Map.of("EPSG:25833+5783 EPSG:25832+7837", 12.0,
                "EPSG:25833+7837 EPSG:25832+5783", 8.0).entrySet()) {
            String[] names = entry.getKey().split(" ");
            assertEquals(entry.getValue(), positions(reproject(members, "-s", names[0], "-t", names[1],
                    "--height-grid", grid.toString())).get(2), 1e-6);
        }

        assertEquals(CommandLine.ExitCode.SOFTWARE, execute("reproject", "-s", "EPSG:25833+7837", "-t", "EPSG:4937",
                "--height-grid", grid.toString(), write("a.gml", members).toString()));
    }

    @Test
    void elevationsWithGridAreReported() throws Exception {
        Path logFile = tempDir.resolve("grid.log");
        String document = """
                <CityModel xmlns="http://www.opengis.net/citygml/3.0"
                           xmlns:bldg="http://www.opengis.net/citygml/building/3.0"
                           xmlns:con="http://www.opengis.net/citygml/construction/3.0">
                  <cityObjectMember>
                    <bldg:Building>
                      <con:elevation><con:Elevation>
                        <con:elevationReference>b</con:elevationReference>
                        <con:elevationValue srsDimension="1">10</con:elevationValue>
                      </con:Elevation></con:elevation>
                    </bldg:Building>
                  </cityObjectMember>
                </CityModel>
                """;
        runWithDocument("reproject", tempDir, document, "-s", "EPSG:25832+7837", "-t", "EPSG:4937",
                "--height-grid", "de_bkg_gcg2016.tif", "--log-file", logFile.toString());
        assertTrue(Files.readString(logFile).contains("1 elevation value(s)"));
    }

    @Test
    void invalidGridIsRejected() throws Exception {
        Path input = write("a.gml", building(surface("")));
        for (String grid : List.of(input.toString(), "missing.tif",
                writeGrid("HORIZONTAL_OFFSET", 5783, 7837).toString())) {
            assertEquals(CommandLine.ExitCode.SOFTWARE, execute("reproject", "-s", "EPSG:25833+7837",
                    "-t", "EPSG:4937", "--height-grid", grid, input.toString()));
        }
    }

    private Path writeGrid(String type, int source, int target) throws Exception {
        byte[] metadata = """
                <GDALMetadata>
                  <Item name="TYPE">%s</Item>
                  <Item name="source_crs_epsg_code">%d</Item>
                  <Item name="target_crs_epsg_code">%d</Item>
                </GDALMetadata>
                """.formatted(type, source, target).getBytes(StandardCharsets.US_ASCII);
        int entries = 14;
        int data = 8 + 2 + entries * 12 + 4;
        ByteBuffer buffer = ByteBuffer.allocate(data + 112 + metadata.length + 1)
                .order(ByteOrder.LITTLE_ENDIAN);
        buffer.putShort((short) 0x4949).putShort((short) 42).putInt(8).putShort((short) entries);
        int[][] fields = {{256, 3, 1, 2}, {257, 3, 1, 2}, {258, 3, 1, 32}, {259, 3, 1, 1}, {262, 3, 1, 1},
                {273, 4, 1, data}, {277, 3, 1, 1}, {278, 3, 1, 2}, {279, 4, 1, 16}, {339, 3, 1, 3},
                {33550, 12, 3, data + 16}, {33922, 12, 6, data + 40}, {34735, 3, 12, data + 88},
                {42112, 2, metadata.length + 1, data + 112}};
        for (int[] field : fields) {
            buffer.putShort((short) field[0]).putShort((short) field[1]).putInt(field[2]).putInt(field[3]);
        }

        buffer.putInt(0);
        for (int i = 0; i < 4; i++) {
            buffer.putFloat(2);
        }

        for (double value : new double[]{20, 20, 0, 0, 0, 0, 0, 70, 0}) {
            buffer.putDouble(value);
        }

        for (int value : new int[]{1, 1, 1, 2, 1024, 0, 1, 2, 1025, 0, 1, 2}) {
            buffer.putShort((short) value);
        }

        return Files.write(Files.createTempFile(tempDir, "grid", ".tif"), buffer.put(metadata).array());
    }

    @Test
    void heightOptionsAreMutuallyExclusive() throws Exception {
        assertEquals(CommandLine.ExitCode.USAGE, execute("reproject", "-t", TARGET, "--keep-height-values",
                "--height-offset", "1", write("a.gml", building(surface(SOURCE))).toString()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"urn:ogc:def:crs,crs:EPSG::25833,crs:EPSG::7837", "EPSG:25833+7837", COMPOUND_URL,
            "https://www.opengis.net/def/crs/EPSG/0/25833", "urn:ogc:def:crs:EPSG::25833", "25833"})
    void notationsOfSourceCrsAreSupported(String name) throws Exception {
        assertPosition(positions(reproject(envelope(name) + building(surface("")), "-t", TARGET)),
                808680.1686, 5808659.5641, 10);
    }

    @ParameterizedTest
    @CsvSource({
            "EPSG:25832+7837, 'urn:ogc:def:crs,crs:EPSG::25832,crs:EPSG::7837'",
            "'urn:ogc:def:crs,crs:EPSG::25832,crs:EPSG::7837', 'urn:ogc:def:crs,crs:EPSG::25832,crs:EPSG::7837'",
            "25832, http://www.opengis.net/def/crs/EPSG/0/25832",
            "CRS:84, http://www.opengis.net/def/crs/OGC/1.3/CRS84",
            "urn:ogc:def:crs:OGC:1.3:CRS84, urn:ogc:def:crs:OGC:1.3:CRS84"
    })
    void targetNameIdentifiesTargetCrs(String target, String expected) throws Exception {
        assertEquals(List.of(expected), srsNames(reproject(envelope(SOURCE) + building(surface("")), "-t", target)));
    }

    @Test
    void unknownSourceCrsCanBeOverridden() throws Exception {
        String members = envelope("urn:adv:crs:ETRS89_UTM33*DE_DHHN2016_NH") + building(surface(""));
        assertEquals(CommandLine.ExitCode.SOFTWARE, execute("reproject", "-t", TARGET,
                write("a.gml", members).toString()));
        assertPosition(positions(reproject(members, "-t", TARGET, "-s", SOURCE)), 808680.1686, 5808659.5641, 10);
    }

    @Test
    void wktWithoutEpsgCodeRequiresName() throws Exception {
        String members = envelope(SOURCE) + building(surface(""));
        assertEquals(CommandLine.ExitCode.SOFTWARE, execute("reproject", "-t", WKT,
                write("a.gml", members).toString()));

        Document document = reproject(members, "-t", WKT, "-c", "local");
        assertEquals(List.of("local"), srsNames(document));
        assertEquals(136285, positions(document).getFirst(), 100);
    }

    @Test
    void lenientTransformIsUsedForSourceCrs() throws Exception {
        String members = building(surface("").replace(RING, "13 52 10 14 52 10 14 53 20 13 52 10"));
        assertEquals(CommandLine.ExitCode.SOFTWARE, execute("reproject", "-t", TARGET, "-s", UNKNOWN_DATUM_WKT,
                write("a.gml", members).toString()));
        assertEquals(774000, positions(reproject(members, "-t", TARGET, "-s", UNKNOWN_DATUM_WKT,
                "--lenient-transform")).getFirst(), 1000);
    }

    @Test
    void implicitGeometryMatchesTransformedGeometry() throws Exception {
        Document document = reproject(envelope(SOURCE) + furniture(IDENTITY, point("", ""), template()), "-t", TARGET);
        List<Double> matrix = matrix(document);
        List<Double> point = values(document, "pos").getFirst();
        assertEquals(List.of(0.0, 0.0, 0.0), positions(document).subList(0, 3));
        assertEquals(809677.7786, point.get(0) + 1000 * matrix.get(0), 0.05);
        assertEquals(5808742.5101, point.get(1) + 1000 * matrix.get(4), 0.05);
        assertEquals(808597.2184, point.get(0) + 1000 * matrix.get(1), 0.05);
        assertEquals(5809657.1685, point.get(1) + 1000 * matrix.get(5), 0.05);
        assertEquals(1, matrix.get(10), 1e-9);
    }

    @Test
    void implicitGeometryIsNotChangedForSameCrs() throws Exception {
        Document document = reproject(envelope(SOURCE) + furniture(IDENTITY, point("", ""), template()),
                "-t", SOURCE);
        assertEquals(Arrays.stream(IDENTITY.split(" ")).map(Double::valueOf).toList(), matrix(document));
    }

    @ParameterizedTest
    @ValueSource(strings = {"EPSG:4326", "CRS:84"})
    void implicitGeometryMatchesTransformedGeometryForGeographicTarget(String target) throws Exception {
        String matrix = "0 -2 0 5 2 0 0 7 0 0 3 1 0 0 0 1";
        Document document = reproject(envelope(SOURCE) + building(surface("").replace(RING,
                        "400005 5800007 11 400005 5800027 11 399985 5800027 14 400005 5800007 11")) +
                        furniture(matrix, point("", ""), template()), "-t", target);

        List<Double> expected = positions(document);
        List<Double> transformed = matrix(document);
        List<Double> point = values(document, "pos").getFirst();
        double[][] vertices = {{0, 0, 0}, {10, 0, 0}, {10, 10, 1}};
        for (int i = 0; i < vertices.length; i++) {
            for (int row = 0; row < 3; row++) {
                double value = point.get(row) + transformed.get(row * 4 + 3);
                for (int column = 0; column < 3; column++) {
                    value += transformed.get(row * 4 + column) * vertices[i][column];
                }

                assertEquals(expected.get(i * 3 + row), value, row < 2 ? 1e-8 : 1e-3);
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            IDENTITY,
            "1 0 0 5 0 1 0 7 0 0 1 1 0 0 0 1",
            "0.001 0 0 0 0 0.001 0 0 0 0 0.001 0 0 0 0 1"})
    void matrixInMetersIsNotChangedForGeographicSource(String matrix) throws Exception {
        String members = furniture(matrix, pointAt("52 13 10"), template());
        Document document = reproject(members, "-s", "EPSG:4326", "-t", TARGET);
        Document expected = reproject(furniture(IDENTITY, pointAt("52 13 10"), template()),
                "-s", "EPSG:4326", "-t", TARGET);
        assertEquals(Arrays.stream(matrix.split(" ")).map(Double::valueOf).toList(), matrix(document));
        assertEquals(values(expected, "pos"), values(document, "pos"));
        assertTrue(log(members, TARGET, "-s", "EPSG:4326").contains("1 implicit geometries"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            IDENTITY,
            "0 -2 0 0 2 0 0 0 0 0 3 0 0 0 0 1",
            "200 0 0 0 0 200 0 0 0 0 200 0 0 0 0 1",
            "0.001 0 0 0 0 0.001 0 0 0 0 0.001 0 0 0 0 1"})
    void implicitGeometryIsRestoredFromGeographicCrs(String matrix) throws Exception {
        Document degrees = reproject(envelope(SOURCE) + furniture(matrix, point("", ""), template()),
                "-t", "EPSG:4326");
        String members = furniture(text(matrix(degrees)), pointAt(text(values(degrees, "pos").getFirst())), template());
        Document document = reproject(members, "-s", "EPSG:4326", "-t", SOURCE);

        List<Double> position = values(document, "pos").getFirst();
        assertEquals(400000, position.get(0), 0.02);
        assertEquals(5800000, position.get(1), 0.02);
        assertEquals(10, position.get(2), 1e-3);

        List<Double> restored = matrix(document);
        String[] expected = matrix.split(" ");
        for (int i = 0; i < expected.length; i++) {
            assertEquals(Double.parseDouble(expected[i]), restored.get(i), 1e-6);
        }

        assertFalse(log(members, SOURCE, "-s", "EPSG:4326").contains("implicit geometries"));
    }

    @Test
    void matrixInDegreesIsTransformedToOtherAxisOrder() throws Exception {
        String members = envelope(SOURCE) + furniture("0 -2 0 5 2 0 0 7 0 0 3 1 0 0 0 1", point("", ""), template());
        Document degrees = reproject(members, "-t", "EPSG:4326");
        Document expected = reproject(members, "-t", "CRS:84");
        Document document = reproject(furniture(text(matrix(degrees)),
                pointAt(text(values(degrees, "pos").getFirst())), template()), "-s", "EPSG:4326", "-t", "CRS:84");

        for (int i = 0; i < 16; i++) {
            assertEquals(matrix(expected).get(i), matrix(document).get(i), 1e-10);
        }

        List<Double> source = values(degrees, "pos").getFirst();
        List<Double> position = values(document, "pos").getFirst();
        assertEquals(source.get(1), position.get(0), 1e-9);
        assertEquals(source.get(0), position.get(1), 1e-9);
        assertEquals(source.get(2), position.get(2), 1e-9);
    }

    @Test
    void translationIsUsedAsPositionForMissingOrZeroReferencePoint() throws Exception {
        Document expected = reproject(furniture(IDENTITY, pointAt("52 13 10"), template()),
                "-s", "EPSG:4326", "-t", TARGET);
        for (String point : List.of("", pointAt("0 0 0"))) {
            Document document = reproject(furniture("1 0 0 52 0 1 0 13 0 0 1 10 0 0 0 1", point, template()),
                    "-s", "EPSG:4326", "-t", TARGET);
            assertEquals(values(expected, "pos"), values(document, "pos"));
            assertEquals(matrix(expected), matrix(document));
        }
    }

    @Test
    void translationIsMovedToReferencePoint() throws Exception {
        String translation = "1 0 0 400000 0 1 0 5800000 0 0 1 10 0 0 0 1";
        Document document = reproject(envelope(SOURCE) + furniture(translation, "", template()), "-t", TARGET);
        assertPosition(values(document, "pos").getFirst(), 808680.1686, 5808659.5641, 10);
        assertEquals(0, matrix(document).get(3));
    }

    @ParameterizedTest
    @ValueSource(strings = {"<core:mimeType>x</core:mimeType><core:libraryObject>a.dae</core:libraryObject>",
            "<core:relativeGMLGeometry xlink:href=\"#T\"/>"})
    void crsIsKeptForGeometriesWithoutExtent(String geometry) throws Exception {
        for (String point : List.of(point(SOURCE, ""), point("", SOURCE))) {
            Document document = reproject(furniture(IDENTITY, point, geometry), "-t", TARGET);
            assertEquals(List.of(TARGET_URL), srsNames(document));
            assertPosition(values(document, "pos").getFirst(), 808680.1686, 5808659.5641, 10);
        }
    }

    @Test
    void crsIsKeptForGlobalTextures() throws Exception {
        Document document = reproject(building(surface(SOURCE)) + globalAppearance(texture(SOURCE)), "-t", TARGET);
        assertEquals(List.of(TARGET_URL, TARGET_URL), srsNames(document));
        assertEquals(TARGET_URL, elements(document, GML2, "Point").getFirst().getAttribute("srsName"));
    }

    @Test
    void reliefIsTransformedCompletely() throws Exception {
        String ring = "<gml:exterior><gml:LinearRing><gml:posList srsDimension=\"3\">" + RING +
                "</gml:posList></gml:LinearRing></gml:exterior>";
        String line = "<gml:LineStringSegment><gml:posList srsDimension=\"3\">" + RING +
                "</gml:posList></gml:LineStringSegment>";
        Document document = reproject(envelope(SOURCE) + """
                <core:cityObjectMember>
                  <dem:ReliefFeature xmlns:dem="http://www.opengis.net/citygml/relief/2.0">
                    <dem:lod>2</dem:lod>
                    <dem:reliefComponent>
                      <dem:TINRelief>
                        %s
                        <dem:lod>2</dem:lod>
                        <dem:extent><gml:Polygon>%s</gml:Polygon></dem:extent>
                        <dem:tin>
                          <gml:Tin>
                            <gml:trianglePatches><gml:Triangle>%s</gml:Triangle></gml:trianglePatches>
                            <gml:stopLines>%s</gml:stopLines>
                            <gml:breakLines>%s</gml:breakLines>
                            <gml:maxLength uom="m">1</gml:maxLength>
                            <gml:controlPoint><gml:posList srsDimension="3">%s</gml:posList></gml:controlPoint>
                          </gml:Tin>
                        </dem:tin>
                      </dem:TINRelief>
                    </dem:reliefComponent>
                  </dem:ReliefFeature>
                </core:cityObjectMember>
                """.formatted(localAppearance(texture("")), ring, ring, line, line, RING), "-t", TARGET);

        List<List<Double>> coordinates = new ArrayList<>(values(document, "posList"));
        coordinates.addAll(values(document, "pos"));
        assertEquals(6, coordinates.size());
        for (List<Double> values : coordinates) {
            assertEquals(808680.1686, values.get(0), 1e-3);
            assertEquals(5808659.5641, values.get(1), 1e-3);
        }
    }

    @Test
    void elevationsAreTransformed() throws Exception {
        Document document = runWithDocument("reproject", tempDir, """
                <CityModel xmlns="http://www.opengis.net/citygml/3.0"
                           xmlns:bldg="http://www.opengis.net/citygml/building/3.0"
                           xmlns:con="http://www.opengis.net/citygml/construction/3.0"
                           xmlns:gml="http://www.opengis.net/gml/3.2">
                  %s
                  <cityObjectMember>
                    <bldg:Building gml:id="B">
                      <con:elevation><con:Elevation>
                        <con:elevationReference>a</con:elevationReference>
                        <con:elevationValue srsDimension="3">400000 5800000 10</con:elevationValue>
                      </con:Elevation></con:elevation>
                      <con:elevation><con:Elevation>
                        <con:elevationReference>b</con:elevationReference>
                        <con:elevationValue srsDimension="1">10</con:elevationValue>
                      </con:Elevation></con:elevation>
                    </bldg:Building>
                  </cityObjectMember>
                </CityModel>
                """.formatted(envelope(SOURCE)), "-t", TARGET, "--height-offset", "5");

        List<Element> elevations = elements(document, "*", "elevationValue");
        assertPosition(values(elevations.get(0)), 808680.1686, 5808659.5641, 15);
        assertEquals(List.of(15.0), values(elevations.get(1)));
    }

    @Test
    void untransformedContentIsReported() throws Exception {
        String matrix = """
                <app:ParameterizedTexture>
                  <app:imageURI>a.png</app:imageURI>
                  <app:target uri="#P">
                    <app:TexCoordGen>
                      <app:worldToTexture>1 0 0 0 0 1 0 0 0 0 0 1</app:worldToTexture>
                    </app:TexCoordGen>
                  </app:target>
                </app:ParameterizedTexture>
                """;
        String members = envelope(SOURCE) + building(localAppearance(matrix) + localAppearance(texture("")) +
                surface("")) + furniture(IDENTITY, point("", ""), template());

        String log = log(members, "EPSG:4326");
        assertFalse(log.contains("implicit geometries"), log);
        assertTrue(log.contains("1 georeferenced texture(s)"), log);
        assertTrue(log.contains("1 world-to-texture transformation(s)"), log);
        assertFalse(log(members, SOURCE).contains("Did not transform"));
    }

    @ParameterizedTest
    @CsvSource({"EPSG:4937, false", "EPSG:4979, false", "EPSG:4955, true"})
    void differentReferenceFrameOfGridIsReported(String target, boolean expected) throws Exception {
        String members = building(surface("").replace(RING, "437898 5713570 100 437908 5713570 100 " +
                "437908 5713580 100 437898 5713570 100"));
        assertEquals(expected, log(members, target, "-s", "EPSG:25832+7837", "--lenient-transform",
                "--height-grid", "de_bkg_gcg2016.tif").contains("Height values may be shifted"));
    }

    @Test
    void lowAccuracyIsReported() throws Exception {
        String members = building(surface("").replace(RING, "5800000 4500000 10 5800000 4501000 10 " +
                "5801000 4501000 10 5800000 4500000 10"));
        assertTrue(log(members, TARGET, "-s", "EPSG:31468").contains("only accurate to about"));
        assertFalse(log(envelope(SOURCE) + building(surface("")), "EPSG:4326").contains("only accurate to about"));
    }

    private String pointAt(String position) {
        return point("", "").replace("400000 5800000 10", position);
    }

    private String text(List<Double> values) {
        return values.stream().map(String::valueOf).collect(Collectors.joining(" "));
    }

    private String log(String members, String target, String... options) throws Exception {
        Path logFile = Files.createTempFile(tempDir, "log", ".log");
        List<String> args = new ArrayList<>(List.of("-t", target, "--log-file", logFile.toString()));
        args.addAll(List.of(options));
        reproject(members, args.toArray(new String[0]));
        return Files.readString(logFile);
    }

    private Document reproject(String members, String... options) throws Exception {
        return runWithMembers("reproject", tempDir, members, options);
    }

    private Path write(String name, String members) throws Exception {
        return Files.writeString(tempDir.resolve(name), """
                <core:CityModel xmlns:core="http://www.opengis.net/citygml/2.0"
                                xmlns:bldg="http://www.opengis.net/citygml/building/2.0"
                                xmlns:gml="http://www.opengis.net/gml">%s</core:CityModel>
                """.formatted(members));
    }

    private static String srsName(String srsName) {
        return srsName != null && !srsName.isEmpty() ? " srsName=\"" + srsName + "\"" : "";
    }

    private static String envelope(String srsName) {
        return """
                <gml:boundedBy>
                  <gml:Envelope%s srsDimension="3">
                    <gml:lowerCorner>400000 5800000 10</gml:lowerCorner>
                    <gml:upperCorner>401000 5801000 20</gml:upperCorner>
                  </gml:Envelope>
                </gml:boundedBy>
                """.formatted(srsName(srsName));
    }

    private static String building(String content) {
        return "<core:cityObjectMember><bldg:Building>" + content + "</bldg:Building></core:cityObjectMember>";
    }

    private static String surface(String srsName) {
        return """
                <bldg:lod2MultiSurface>
                  <gml:MultiSurface%s>
                    <gml:surfaceMember>
                      <gml:Polygon>
                        <gml:exterior>
                          <gml:LinearRing><gml:posList srsDimension="3">%s</gml:posList></gml:LinearRing>
                        </gml:exterior>
                      </gml:Polygon>
                    </gml:surfaceMember>
                  </gml:MultiSurface>
                </bldg:lod2MultiSurface>
                """.formatted(srsName(srsName), RING);
    }

    private static String furniture(String matrix, String point, String geometry) {
        return """
                <core:cityObjectMember>
                  <frn:CityFurniture xmlns:frn="http://www.opengis.net/citygml/cityfurniture/2.0">
                    <frn:lod2ImplicitRepresentation>
                      <core:ImplicitGeometry>
                        <core:transformationMatrix>%s</core:transformationMatrix>
                        %s
                        %s
                      </core:ImplicitGeometry>
                    </frn:lod2ImplicitRepresentation>
                  </frn:CityFurniture>
                </core:cityObjectMember>
                """.formatted(matrix, geometry, point);
    }

    private static String template() {
        return "<core:relativeGMLGeometry><gml:MultiSurface>" + member(polygon("P")) +
                "</gml:MultiSurface></core:relativeGMLGeometry>";
    }

    private static String point(String pointSrsName, String positionSrsName) {
        return "<core:referencePoint><gml:Point" + srsName(pointSrsName) + "><gml:pos" + srsName(positionSrsName) +
                ">400000 5800000 10</gml:pos></gml:Point></core:referencePoint>";
    }

    private static String texture(String srsName) {
        return """
                <app:GeoreferencedTexture>
                  <app:imageURI>a.png</app:imageURI>
                  <app:referencePoint>
                    <gml:Point%s><gml:pos srsDimension="2">400000 5800000</gml:pos></gml:Point>
                  </app:referencePoint>
                  <app:orientation>0.5 0 0 -0.5</app:orientation>
                </app:GeoreferencedTexture>
                """.formatted(srsName(srsName));
    }

    private static List<String> srsNames(Document document) {
        return elements(document, "*", "*").stream()
                .filter(element -> element.hasAttribute("srsName"))
                .map(element -> element.getAttribute("srsName"))
                .toList();
    }

    private static List<Double> positions(Document document) {
        return values(document, "posList").getFirst();
    }

    private static List<Double> matrix(Document document) {
        return values(elements(document, CORE2, "transformationMatrix").getFirst());
    }

    private static List<List<Double>> values(Document document, String name) {
        return elements(document, GML2, name).stream()
                .map(ReprojectCommandTest::values)
                .toList();
    }

    private static List<Double> values(Element element) {
        return Arrays.stream(element.getTextContent().trim().split("\\s+"))
                .map(Double::valueOf)
                .toList();
    }

    private static void assertPosition(List<Double> position, double x, double y, double z) {
        assertEquals(x, position.get(0), 1e-3);
        assertEquals(y, position.get(1), 1e-3);
        assertEquals(z, position.get(2), 1e-3);
    }
}
