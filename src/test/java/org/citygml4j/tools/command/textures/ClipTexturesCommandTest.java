/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.textures;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import picocli.CommandLine;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

import static org.citygml4j.tools.CityGMLTestDataset.*;
import static org.junit.jupiter.api.Assertions.*;

public class ClipTexturesCommandTest {
    private static final String APP2 = "http://www.opengis.net/citygml/appearance/2.0";
    private static final String GML2 = "http://www.opengis.net/gml";
    private static final String LOWER_LEFT = "0 0 0.5 0 0.5 0.5 0 0.5 0 0";
    private static final String UPPER_RIGHT = "0.5 0.5 1 0.5 1 1 0.5 1 0.5 0.5";
    private static final String FULL = "0 0 1 0 1 1 0 1 0 0";

    @TempDir
    Path tempDir;
    private Path input;

    @BeforeEach
    void setUp() {
        input = tempDir.resolve("city.gml");
    }

    @Test
    void imageIsClippedToTarget() throws Exception {
        writeImage("a.png", Color.RED, Color.BLUE);
        write(input, texture("a.png", target("P", LOWER_LEFT) + target("Q", UPPER_RIGHT)));

        Document document = clip();
        List<String> images = imageURIs(document);
        assertEquals(List.of("clipped_textures/1/tex_1.png", "clipped_textures/2/tex_2.png"), images);
        assertColor(Color.RED, images.get(0));
        assertColor(Color.BLUE, images.get(1));
        assertEquals(10, readImage(images.get(0)).getWidth());
        assertEquals("0.0 0.0 1.0 0.0 1.0 1.0 0.0 1.0 0.0 0.0", coordinates(document).getFirst());
    }

    @Test
    void overwriteKeepsImagesNextToInput() throws Exception {
        writeImage("a.png", Color.RED, Color.BLUE);
        write(input, texture("a.png", target("P", LOWER_LEFT)));

        for (int i = 1; i <= 2; i++) {
            execute(CommandLine.ExitCode.OK, "--overwrite", input);
            String image = imageURIs(parse(input)).getFirst();
            assertEquals("clipped_textures/" + i + "/tex_" + i + ".png", image);
            assertColor(Color.RED, image);
        }

        assertColor(Color.RED, "clipped_textures/1/tex_1.png");
        assertTrue(Files.exists(tempDir.resolve("a.png")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "10"})
    void inputFilesDoNotShareImages(String buckets) throws Exception {
        writeImage("a.png", Color.RED, Color.BLUE);
        writeImage("b.png", Color.GREEN, Color.BLUE);
        write(tempDir.resolve("a.gml"), texture("a.png", target("P", LOWER_LEFT)));
        write(tempDir.resolve("b.gml"), texture("b.png", target("P", LOWER_LEFT)));

        execute(CommandLine.ExitCode.OK, "-b", buckets, tempDir);
        assertColor(Color.RED, imageURIs(parse(tempDir.resolve("a__clipped_textures.gml"))).getFirst());
        assertColor(Color.GREEN, imageURIs(parse(tempDir.resolve("b__clipped_textures.gml"))).getFirst());
    }

    @ParameterizedTest
    @CsvSource({"png, false, png", "gif, false, png", "bmp, false, png", "jpg, false, jpg", "tif, false, tif",
            "png, true, jpg", "gif, true, jpg", "bmp, true, jpg", "tif, true, jpg"})
    void losslessFormatsStayLossless(String format, boolean forceJpeg, String expected) throws Exception {
        writeImage("a." + format, Color.RED, Color.BLUE);
        write(input, texture("a." + format, "<app:mimeType>image/x</app:mimeType>" + target("P", LOWER_LEFT)));

        Document document = forceJpeg ? clip("-j") : clip();
        String image = imageURIs(document).getFirst();
        assertEquals("clipped_textures/1/tex_1." + expected, image);
        assertColor(new Color(readImage("a." + format).getRGB(4, 14)), image);
        assertEquals(switch (expected) {
            case "jpg" -> "image/jpeg";
            case "tif" -> "image/tiff";
            default -> "image/png";
        }, elements(document, APP2, "mimeType").getFirst().getTextContent());
    }

    @Test
    void transparencyIsKeptUnlessJpegIsForced() throws Exception {
        writeImage("a.png", new Color(0, true), Color.BLUE);
        write(input, texture("a.png", target("P", LOWER_LEFT)));

        assertEquals(0, readImage(imageURIs(clip()).getFirst()).getRGB(5, 5) >>> 24);
        assertColor(Color.WHITE, imageURIs(clip("-j")).getFirst());
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.5 0 0.5 1 0.5 0.5 0.5 0", "", "0 0 0.5", "0 0 2 0 2 2 0 0", "NaN 0 1 1"})
    void targetsThatCannotBeClippedAreKept(String coordinates) throws Exception {
        writeImage("a.png", Color.RED, Color.BLUE);
        write(input, texture("a.png", target("P", coordinates) + target("Q", LOWER_LEFT)
                + "<app:target>" + texCoordList("", coordinates) + "</app:target>"));

        Document document = clip();
        assertEquals(3, elements(document, APP2, "target").size());
        assertEquals(20, readImage(imageURIs(document).getFirst()).getWidth());
    }

    @Test
    void targetsThatCannotBeClippedAreCounted() throws Exception {
        writeImage("a.png", Color.RED, Color.BLUE);
        write(input, texture("a.png", target("P", "0 0 2 0 2 2 0 0") + target("Q", "0 0 3 0 3 3 0 0")
                + target("R", "0 0 0.5")));
        Path logFile = tempDir.resolve("log.txt");

        clip("--log-file", logFile.toString());

        List<String> warnings = Files.readAllLines(logFile).stream().filter(line -> line.contains("WARN")).toList();
        assertEquals(2, warnings.size());
        assertTrue(warnings.stream().anyMatch(line -> line.contains("2 surface(s) because their texture coordinates are outside")));
    }

    @Test
    void textureCoordinatesStayInRange() throws Exception {
        writeImage("a.png", Color.RED, Color.BLUE);
        write(input, texture("a.png", target("P", "0 0 0.50000004 0 0.50000004 0.50000004 0 0")));

        assertTrue(Arrays.stream(coordinates(clip()).getFirst().split(" "))
                .mapToDouble(Double::parseDouble)
                .allMatch(v -> v >= 0 && v <= 1));
    }

    @Test
    void referencesToSurfaceDataAreExpanded() throws Exception {
        String texture = texture("a.png", target("P", LOWER_LEFT) + target("Q", UPPER_RIGHT) + target("R", LOWER_LEFT));
        String reference = "<app:surfaceDataMember xlink:href=\"#T\"/>";
        writeImage("a.png", Color.RED, Color.BLUE);

        write(input, appearances(texture, reference));
        assertExpandedReferences(clip(), 3);
        write(input, appearances(reference, texture));
        assertExpandedReferences(clip(), 3);
        write(input, "", globalAppearances(texture, reference));
        assertExpandedReferences(clip(), 3);
        write(input, "", globalAppearances(reference, texture));
        assertExpandedReferences(clip(), 1);
    }

    @Test
    void referencedTextureCoordinatesAreNotChanged() throws Exception {
        writeImage("a.png", Color.RED, Color.BLUE);
        String target = "<app:target uri=\"#P\">" + texCoordList(" gml:id=\"L\"", "0.0 0.0 0.5 0.0 0.5 0.5 0.0 0.0") + "</app:target>";
        String reference = "<app:target uri=\"#Q\" xlink:href=\"#L\"/>";

        write(input, texture("a.png", target + reference));
        assertUnclipped(clip(), 1);
        write(input, appearances(texture("a.png", target), texture("a.png", reference).replace("\"T\"", "\"U\"")));
        assertUnclipped(clip(), 2);
    }

    @Test
    void missingImagesKeepTheirLocation() throws Exception {
        writeImage("a.png", Color.RED, Color.BLUE);
        write(input, texture("missing.png", target("P", LOWER_LEFT))
                + texture("a?b.png", target("P", LOWER_LEFT))
                + texture("a.png", target("P", LOWER_LEFT)));

        assertEquals(List.of("missing.png", "a?b.png", "clipped_textures/1/tex_1.png"), imageURIs(clip()));
    }

    @Test
    void unreadableImageIsCopied() throws Exception {
        Files.writeString(tempDir.resolve("a.png"), "A");
        write(input, texture("a.png", target("P", LOWER_LEFT)));

        String image = imageURIs(clip()).getFirst();
        assertEquals("A", Files.readString(tempDir.resolve(image)));
    }

    @Test
    void worldFileIsCopied() throws Exception {
        writeImage("a.tif", Color.RED, Color.BLUE);
        Files.writeString(tempDir.resolve("a.tfw"), "W");
        write(input, """
                <app:surfaceDataMember>
                  <app:GeoreferencedTexture><app:imageURI>a.tif</app:imageURI></app:GeoreferencedTexture>
                </app:surfaceDataMember>
                """);

        assertEquals("clipped_textures/1/tex_1.tif", imageURIs(clip()).getFirst());
        assertEquals("W", Files.readString(tempDir.resolve("clipped_textures/1/tex_1.tifw")));
    }

    @Test
    void fullImageIsCopiedOnce() throws Exception {
        writeImage("a.png", Color.RED, Color.BLUE);
        write(input, texture("a.png", target("P", FULL)) + texture("a.png", target("Q", FULL)));

        assertEquals(1, new HashSet<>(imageURIs(clip())).size());
    }

    @ParameterizedTest
    @ValueSource(strings = {"png", "gif", "bmp", "tif"})
    void forceJpegConvertsUnclippedImagesOnce(String format) throws Exception {
        writeImage("a." + format, Color.RED, Color.BLUE);
        String mimeType = "<app:mimeType>image/x</app:mimeType>";
        write(input, texture("a." + format, mimeType + target("P", FULL))
                + texture("a." + format, mimeType + target("Q", FULL)));

        Document document = clip("-j");
        assertEquals(List.of("clipped_textures/1/tex_1.jpg", "clipped_textures/1/tex_1.jpg"), imageURIs(document));
        assertEquals(List.of("image/jpeg", "image/jpeg"), elements(document, APP2, "mimeType").stream()
                .map(Element::getTextContent)
                .toList());
        assertEquals(20, readImage("clipped_textures/1/tex_1.jpg").getWidth());
    }

    @Test
    void forceJpegReplacesTransparencyOfUnclippedImages() throws Exception {
        writeImage("a.png", new Color(0, true), Color.WHITE);
        write(input, texture("a.png", target("P", FULL)));

        Color color = new Color(readImage(imageURIs(clip("-j")).getFirst()).getRGB(4, 14));
        assertTrue(color.getRed() > 250 && color.getGreen() > 250 && color.getBlue() > 250);
    }

    @Test
    void forceJpegCopiesJpegAndUnreadableImages() throws Exception {
        writeImage("a.jpg", Color.RED, Color.BLUE);
        Files.writeString(tempDir.resolve("b.png"), "B");
        write(input, texture("a.jpg", target("P", FULL)) + texture("b.png", target("P", FULL)));

        List<String> images = imageURIs(clip("-j"));
        assertEquals(List.of("clipped_textures/1/tex_1.jpg", "clipped_textures/2/tex_2.png"), images);
        assertEquals(-1, Files.mismatch(tempDir.resolve("a.jpg"), tempDir.resolve(images.get(0))));
        assertEquals("B", Files.readString(tempDir.resolve(images.get(1))));
    }

    @Test
    void forceJpegCopiesGeoreferencedImages() throws Exception {
        writeImage("a.tif", Color.RED, Color.BLUE);
        write(input, """
                <app:surfaceDataMember>
                  <app:GeoreferencedTexture><app:imageURI>a.tif</app:imageURI></app:GeoreferencedTexture>
                </app:surfaceDataMember>
                """ + texture("a.tif", target("P", FULL)));

        List<String> images = imageURIs(clip("-j"));
        assertEquals(List.of("clipped_textures/1/tex_1.tif", "clipped_textures/2/tex_2.jpg"), images);
        assertEquals(-1, Files.mismatch(tempDir.resolve("a.tif"), tempDir.resolve(images.get(0))));
    }

    @Test
    void negativePrecisionIsRejected() throws Exception {
        write(input, "");
        execute(CommandLine.ExitCode.USAGE, "--texture-vertex-precision=-1", input);
    }

    private void assertExpandedReferences(Document document, int expected) {
        List<String> ids = elements(document, APP2, "ParameterizedTexture").stream()
                .map(element -> element.getAttributeNS(GML2, "id"))
                .toList();
        List<String> references = elements(document, APP2, "surfaceDataMember").stream()
                .map(element -> element.getAttributeNS(XLINK, "href"))
                .filter(href -> !href.isEmpty())
                .map(href -> href.substring(1))
                .toList();
        assertEquals(expected, ids.size());
        assertEquals(new HashSet<>(ids), new HashSet<>(references));
        assertEquals(ids.size(), references.size());
    }

    private void assertUnclipped(Document document, int textures) throws Exception {
        assertEquals(textures, elements(document, APP2, "ParameterizedTexture").size());
        assertEquals(2, elements(document, APP2, "target").size());
        assertEquals(List.of("0.0 0.0 0.5 0.0 0.5 0.5 0.0 0.0"), coordinates(document));
        assertEquals(20, readImage(imageURIs(document).getFirst()).getWidth());
    }

    private void assertColor(Color expected, String imageURI) throws Exception {
        Color color = new Color(readImage(imageURI).getRGB(4, 4));
        assertEquals(expected.getRed(), color.getRed(), 3);
        assertEquals(expected.getGreen(), color.getGreen(), 3);
        assertEquals(expected.getBlue(), color.getBlue(), 3);
    }

    private BufferedImage readImage(String imageURI) throws Exception {
        BufferedImage image = ImageIO.read(tempDir.resolve(imageURI).toFile());
        assertNotNull(image);
        return image;
    }

    private void writeImage(String fileName, Color lowerLeft, Color other) throws Exception {
        BufferedImage image = new BufferedImage(20, 20, lowerLeft.getAlpha() == 255 ?
                BufferedImage.TYPE_INT_RGB :
                BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < 20; x++) {
            for (int y = 0; y < 20; y++) {
                image.setRGB(x, y, (x < 10 && y >= 10 ? lowerLeft : other).getRGB());
            }
        }

        String format = fileName.substring(fileName.lastIndexOf('.') + 1);
        assertTrue(ImageIO.write(image, format, tempDir.resolve(fileName).toFile()));
    }

    private Document clip(String... options) throws Exception {
        Path textures = tempDir.resolve("clipped_textures");
        if (Files.exists(textures)) {
            try (var files = Files.walk(textures)) {
                for (Path file : files.filter(Files::isRegularFile).toList()) {
                    Files.delete(file);
                }
            }
        }

        List<Object> args = new ArrayList<>(List.of((Object[]) options));
        args.add(input);
        execute(CommandLine.ExitCode.OK, args.toArray());
        return parse(tempDir.resolve("city__clipped_textures.gml"));
    }

    private void execute(int expected, Object... args) throws Exception {
        List<String> command = new ArrayList<>(List.of("clip-textures"));
        Arrays.stream(args).map(Object::toString).forEach(command::add);
        assertEquals(expected, org.citygml4j.tools.CityGMLTestDataset.execute(command.toArray(new String[0])));
    }

    private List<String> imageURIs(Document document) {
        return elements(document, APP2, "imageURI").stream().map(Element::getTextContent).toList();
    }

    private List<String> coordinates(Document document) {
        return elements(document, APP2, "textureCoordinates").stream().map(Element::getTextContent).toList();
    }

    private String target(String id, String coordinates) {
        return "<app:target uri=\"#" + id + "\">" + texCoordList("", coordinates) + "</app:target>";
    }

    private String texCoordList(String attributes, String coordinates) {
        return "<app:TexCoordList" + attributes + "><app:textureCoordinates ring=\"#r\">" + coordinates +
                "</app:textureCoordinates></app:TexCoordList>";
    }

    private String texture(String imageURI, String content) {
        return "<app:surfaceDataMember><app:ParameterizedTexture gml:id=\"T\"><app:imageURI>" + imageURI +
                "</app:imageURI>" + content + "</app:ParameterizedTexture></app:surfaceDataMember>";
    }

    private String appearances(String first, String second) {
        return first + "</app:Appearance></app:appearance><app:appearance><app:Appearance>" + second;
    }

    private String globalAppearances(String first, String second) {
        return "<app:appearanceMember><app:Appearance>" + first + "</app:Appearance></app:appearanceMember>"
                + "<app:appearanceMember><app:Appearance>" + second + "</app:Appearance></app:appearanceMember>";
    }

    private void write(Path file, String surfaceData) throws Exception {
        write(file, "<app:appearance><app:Appearance>" + surfaceData + "</app:Appearance></app:appearance>", "");
    }

    private void write(Path file, String localAppearances, String globalAppearances) throws Exception {
        Files.writeString(file, """
                <core:CityModel xmlns:core="http://www.opengis.net/citygml/2.0"
                                xmlns:bldg="http://www.opengis.net/citygml/building/2.0"
                                xmlns:app="http://www.opengis.net/citygml/appearance/2.0"
                                xmlns:gml="http://www.opengis.net/gml"
                                xmlns:xlink="http://www.w3.org/1999/xlink">
                  <core:cityObjectMember><bldg:Building gml:id="B">%s</bldg:Building></core:cityObjectMember>%s
                </core:CityModel>
                """.formatted(localAppearances, globalAppearances));
    }
}
