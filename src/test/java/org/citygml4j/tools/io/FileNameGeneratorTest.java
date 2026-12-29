/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.io;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class FileNameGeneratorTest {
    @TempDir
    Path dir;

    @Test
    void filesAreDistributedOverBuckets() {
        FileNameGenerator generator = FileNameGenerator.of(dir, "tex_", 2);

        assertEquals(dir.resolve("1/tex_1.jpg"), generator.next("jpg"));
        assertEquals(dir.resolve("2/tex_2"), generator.next(""));
        assertEquals(dir.resolve("1/tex_3.png"), generator.next("png"));
    }

    @Test
    void missingDirectoryStartsWithFirstFile() throws Exception {
        assertEquals(dir.resolve("missing/tex_1.jpg"),
                FileNameGenerator.of(dir.resolve("missing"), "tex_", 0).skipExisting().next("jpg"));
    }

    @ParameterizedTest
    @CsvSource({"0, tex_8.jpg", "10, 4/tex_14.jpg", "11, 9/tex_31.jpg"})
    void existingFilesAreSkipped(int buckets, String expected) throws Exception {
        for (String file : List.of("tex_7.jpg", "1/tex_2.jpg", "10/TEX_12.png", "10/lib_40.dae", "2/tex_a.jpg",
                "2/tex_13", "11/tex_30.jpg", "other/tex_50.jpg")) {
            Files.createDirectories(dir.resolve(file).getParent());
            Files.createFile(dir.resolve(file));
        }

        assertEquals(dir.resolve(expected), FileNameGenerator.of(dir, "tex_", buckets).skipExisting().next("jpg"));
    }
}
