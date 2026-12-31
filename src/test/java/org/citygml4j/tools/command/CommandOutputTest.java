/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command;

import org.citygml4j.tools.CityGMLTestDataset;
import org.citygml4j.tools.logging.Logger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import picocli.CommandLine;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

public class CommandOutputTest {
    private static final String STYLESHEET = """
            <xsl:stylesheet version="1.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform">
              <xsl:template match="@*|node()"><xsl:copy><xsl:apply-templates select="@*|node()"/></xsl:copy></xsl:template>
            </xsl:stylesheet>
            """;

    @TempDir
    Path tempDir;

    private Path dir;

    @BeforeEach
    void setUp() throws Exception {
        dir = Files.createDirectory(tempDir.resolve("in"));
        Files.writeString(tempDir.resolve("copy.xsl"), STYLESHEET);
    }

    @ParameterizedTest
    @ValueSource(strings = {"remove-apps", "to-local-apps", "change-height --offset=5", "filter-lods -l 2,4",
            "reproject --target-crs=25833", "clip-textures", "upgrade", "apply-xslt -x copy.xsl",
            "subset --type-name=Building"})
    void resultsOfPreviousRunAreNotProcessed(String command) throws Exception {
        write(dir.resolve("a.gml"), "A");
        Path output = dir.resolve("out");

        assertEquals(CommandLine.ExitCode.OK, execute(command, "-o", output.toString(), dir.toString()));
        int warnings = warnings();
        assertEquals(CommandLine.ExitCode.OK, execute(command, "-o", output.toString(), dir.toString()));

        assertTrue(warnings() > warnings);
        assertEquals(List.of("a.gml", "out", "out/a.gml"), files());
    }

    @ParameterizedTest
    @ValueSource(strings = {"remove-apps", "to-local-apps", "change-height --offset=5", "filter-lods -l 2,4",
            "reproject --target-crs=25833", "clip-textures", "upgrade", "apply-xslt -x copy.xsl",
            "subset --type-name=Building", "to-cityjson"})
    void otherXMLFilesInFoldersAreSkipped(String command) throws Exception {
        write(dir.resolve("a.gml"), "A");
        Files.createDirectory(dir.resolve("codelists"));
        String codeList = "<gml:Dictionary xmlns:gml=\"http://www.opengis.net/gml\" gml:id=\"D\"><gml:name>D</gml:name></gml:Dictionary>";
        Path file = Files.writeString(dir.resolve("codelists").resolve("roof.xml"), codeList);
        Path output = tempDir.resolve("out");

        assertEquals(CommandLine.ExitCode.OK, execute(command, "-o", output.toString(), dir.toString()));
        assertTrue(Files.isDirectory(output));
        assertFalse(Files.exists(output.resolve("codelists")));

        if (!command.equals("to-cityjson")) {
            assertEquals(CommandLine.ExitCode.OK, execute(command, "--overwrite", dir.toString()));
        }

        assertEquals(codeList, Files.readString(file));
        assertEquals(List.of("a.gml", "codelists", "codelists/roof.xml"), files());
    }

    @Test
    void severalInputFilesAreProcessed() throws Exception {
        write(dir.resolve("a.gml"), "A");
        write(dir.resolve("b.gml"), "B");
        Files.writeString(dir.resolve("c.xml"), "<codeList/>");
        String[] expected = {"a.gml", "a__subset.gml", "b.gml", "b__subset.gml", "c.xml"};

        for (int i = 0; i < 2; i++) {
            List<String> args = new ArrayList<>(List.of("--type-name=Building"));
            files().forEach(file -> args.add(dir.resolve(file).toString()));
            assertEquals(CommandLine.ExitCode.OK, execute("subset", args.toArray(String[]::new)));
            assertEquals(List.of(expected), files());
        }
    }

    @Test
    void severalInputFilesCanBeFollowedByGroups() throws Exception {
        write(dir.resolve("a.gml"), "A");
        write(dir.resolve("b.gml"), "B");
        Path output = tempDir.resolve("out");

        assertEquals(CommandLine.ExitCode.OK, execute("subset", "-o", output.toString(), dir.resolve("a.gml").toString(),
                dir.resolve("b.gml").toString(), "group", "--name=x", "--type-name=Building", "group", "--id=A"));

        try (Stream<Path> stream = Files.list(output)) {
            assertEquals(List.of("a_2.gml", "a_x.gml", "b_2.gml", "b_x.gml"),
                    stream.map(path -> path.getFileName().toString()).sorted().toList());
        }
    }

    @Test
    void repeatedInputFileIsProcessedOnce() throws Exception {
        Path file = dir.resolve("a.gml");
        write(file, "A");

        assertEquals(CommandLine.ExitCode.OK, execute("change-height --offset=5", "-O", file.toString(), dir.toString()));

        String content = Files.readString(file);
        assertTrue(content.contains("5700010.0 15.0"));
        assertFalse(content.contains("5700010.0 20.0"));
    }

    @Test
    void repeatedSkippedFileIsCountedOnce() throws Exception {
        write(dir.resolve("a.gml"), "A");
        Files.writeString(dir.resolve("c.xml"), "<codeList/>");
        Path logFile = tempDir.resolve("run.log");

        assertEquals(CommandLine.ExitCode.OK, execute("subset", "-o", tempDir.resolve("out").toString(),
                "--log-file", logFile.toString(), dir.toString(), dir.toString()));

        assertTrue(Files.readString(logFile).contains("Skipped 1 file(s) that are not CityGML files."));
    }

    @Test
    void missingLogFileDirectoryIsCreated() throws Exception {
        write(dir.resolve("a.gml"), "A");
        Path logFile = tempDir.resolve("logs").resolve("today").resolve("run.log");

        assertEquals(CommandLine.ExitCode.OK, execute("subset", "--log-file", logFile.toString(), dir.toString()));

        assertTrue(Files.readString(logFile).contains("Executing 'subset' command."));
    }

    @Test
    void resultsOfSubsetGroupsAreNotProcessed() throws Exception {
        write(dir.resolve("a.gml"), "A");
        String output = dir.resolve("out").toString();

        for (int i = 0; i < 2; i++) {
            assertEquals(CommandLine.ExitCode.OK, execute("subset", "-o", output, dir.toString(),
                    "group", "--id=A", "group", "--name=x", "--id=A"));
        }

        assertEquals(List.of("a.gml", "out", "out/a_1.gml", "out/a_x.gml"), files());
    }

    @ParameterizedTest
    @ValueSource(strings = {"remove-apps", "to-local-apps -v 2.0", "change-height --offset=5", "filter-lods -l 2",
            "reproject --target-crs=25833", "clip-textures", "upgrade", "apply-xslt -x copy.xsl",
            "subset --type-name=Building"})
    void overwriteReplacesInputWithoutLeftovers(String command) throws Exception {
        Path file = dir.resolve("a.gml");
        write(file, "A");
        String before = Files.readString(file);

        assertEquals(CommandLine.ExitCode.OK, execute(command, "--overwrite", file.toString()));

        assertNotEquals(before, Files.readString(file));
        assertTrue(Files.readString(file).contains("\"A\""));
        assertEquals(List.of("a.gml"), files());
    }

    @ParameterizedTest
    @ValueSource(strings = {"remove-apps", "to-local-apps", "change-height --offset=5", "filter-lods -l 2,4",
            "reproject --target-crs=25833", "clip-textures", "apply-xslt -x copy.xsl", "subset --type-name=Building",
            "merge"})
    void skippedLod4GeometryIsReported(String command) throws Exception {
        write(dir.resolve("a.gml"), "A");
        String output = tempDir.resolve(command.equals("merge") ? "out.gml" : "out").toString();

        int warnings = warnings();
        assertEquals(CommandLine.ExitCode.OK, execute(command, "-v", "2.0", "-o", output, dir.toString()));
        assertEquals(warnings, warnings());

        assertEquals(CommandLine.ExitCode.OK, execute(command, "-v", "3.0", "-o", output, dir.toString()));
        assertEquals(warnings + 1, warnings());
    }

    private int execute(String command, String... options) throws Exception {
        List<String> args = new ArrayList<>();
        for (String arg : command.split(" ")) {
            args.add(arg.equals("copy.xsl") ? tempDir.resolve(arg).toString() : arg);
        }

        args.addAll(Arrays.asList(options));
        return CityGMLTestDataset.execute(args.toArray(String[]::new));
    }

    private int warnings() {
        return Logger.getInstance().getNumberOfWarnings();
    }

    private List<String> files() throws Exception {
        try (Stream<Path> stream = Files.walk(dir)) {
            return stream.filter(path -> !path.equals(dir))
                    .map(path -> dir.relativize(path).toString().replace("\\", "/"))
                    .sorted()
                    .toList();
        }
    }

    private void write(Path file, String id) throws Exception {
        Files.writeString(file, """
                <CityModel xmlns="http://www.opengis.net/citygml/2.0" xmlns:bldg="http://www.opengis.net/citygml/building/2.0" xmlns:gml="http://www.opengis.net/gml">
                <gml:boundedBy><gml:Envelope srsName="EPSG:25832" srsDimension="3"><gml:lowerCorner>500000 5700000 0</gml:lowerCorner><gml:upperCorner>500010 5700010 10</gml:upperCorner></gml:Envelope></gml:boundedBy>
                <cityObjectMember><bldg:Building gml:id="%s">%s%s</bldg:Building></cityObjectMember>
                </CityModel>
                """.formatted(id, multiSurface(2), multiSurface(4)));
    }

    private String multiSurface(int lod) {
        return """
                <bldg:lod%1$dMultiSurface><gml:MultiSurface><gml:surfaceMember><gml:Polygon><gml:exterior><gml:LinearRing>
                <gml:posList srsDimension="3">500000 5700000 0 500010 5700000 0 500010 5700010 10 500000 5700000 0</gml:posList>
                </gml:LinearRing></gml:exterior></gml:Polygon></gml:surfaceMember></gml:MultiSurface></bldg:lod%1$dMultiSurface>
                """.formatted(lod);
    }
}
