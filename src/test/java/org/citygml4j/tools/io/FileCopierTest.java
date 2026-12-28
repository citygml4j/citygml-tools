/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.io;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

public class FileCopierTest {
    @TempDir
    Path tempDir;

    @Test
    void filesAreCopiedInParallelToNewDirectory() throws Exception {
        Path source = Files.writeString(tempDir.resolve("source"), "content");

        for (int i = 0; i < 50; i++) {
            Path targetDir = tempDir.resolve("target" + i).resolve("nested");
            try (FileCopier copier = new FileCopier(4)) {
                for (int j = 0; j < 4; j++) {
                    copier.copy(source, targetDir.resolve("file" + j));
                }
            }

            for (int j = 0; j < 4; j++) {
                assertTrue(Files.exists(targetDir.resolve("file" + j)));
            }
        }
    }
}
