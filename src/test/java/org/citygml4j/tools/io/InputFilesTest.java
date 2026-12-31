/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.io;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class InputFilesTest {
    @TempDir
    Path dir;

    @BeforeEach
    void setUp() throws Exception {
        for (String file : List.of("c.gml", "b/x.gml", "b.gml", "a.gml")) {
            Files.createDirectories(dir.resolve(file).getParent());
            Files.createFile(dir.resolve(file));
        }
    }

    @Test
    void filesOfEachArgumentAreSorted() throws Exception {
        assertEquals(List.of("a.gml", "b.gml", "b/x.gml", "c.gml"), find(""));
        assertEquals(List.of("a.gml", "b.gml", "c.gml"), find("*.gml"));
        assertEquals(List.of("c.gml", "a.gml", "b/x.gml"), find("c.gml", "a.gml", "b"));
    }

    @Test
    void repeatedFilesAreFoundOnce() throws Exception {
        assertEquals(List.of("b.gml", "a.gml", "c.gml", "b/x.gml"), find("b.gml", "*.gml", "b/../a.gml", "", ""));
    }

    @Test
    void filesSkippedByGlobPatternAreFoundIfGivenExplicitly() throws Exception {
        assertEquals(List.of("b.gml", "c.gml", "a.gml"),
                names(inputFiles("*.gml", "a.gml").withFilter(path -> !path.endsWith("a.gml"))));
    }

    private List<String> find(String... files) throws Exception {
        return names(inputFiles(files));
    }

    private InputFiles inputFiles(String... files) {
        return InputFiles.of(Arrays.stream(files)
                .map(file -> dir + File.separator + file.replace("/", File.separator))
                .toList());
    }

    private List<String> names(InputFiles inputFiles) throws Exception {
        return inputFiles.find().stream()
                .map(file -> dir.relativize(file.getFile()).toString().replace("\\", "/"))
                .toList();
    }
}
