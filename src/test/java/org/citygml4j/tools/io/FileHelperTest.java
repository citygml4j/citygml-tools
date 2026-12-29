/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.io;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

public class FileHelperTest {
    @ParameterizedTest
    @ValueSource(strings = {"https://example.com/a.jpg", "file:///C:/a.jpg", "jar:file:/a.jar!/b.jpg",
            "data:image/png;base64,AAAA", "urn:example:a"})
    void urlIsDetected(String location) {
        assertTrue(FileHelper.isURL(location));
    }

    @ParameterizedTest
    @ValueSource(strings = {"a.jpg", "textures/a.jpg", "../a.jpg", "/a.jpg", "C:/a.jpg", "C:\\a.jpg", ""})
    void fileIsNotDetectedAsUrl(String location) {
        assertFalse(FileHelper.isURL(location));
    }

    @Test
    void locationIsResolvedAndRelativized(@TempDir Path dir) {
        Path file = FileHelper.resolve(dir, "a\\..\\b/c.jpg");

        assertEquals(dir.resolve("b").resolve("c.jpg"), file);
        assertEquals("b/c.jpg", FileHelper.relativize(dir, file));
        assertEquals("../b/c.jpg", FileHelper.relativize(dir.resolve("d"), file));
        assertNull(FileHelper.resolve(dir, "a\0b.jpg"));
    }

    @Test
    void worldFileIsFound(@TempDir Path dir) throws Exception {
        Path image = dir.resolve("a.tif");
        assertNull(FileHelper.findWorldFile(image));

        Files.createFile(dir.resolve("a.tfw"));
        assertEquals(dir.resolve("a.tfw"), FileHelper.findWorldFile(image));

        Files.createFile(dir.resolve("a.tifw"));
        assertEquals(dir.resolve("a.tifw"), FileHelper.findWorldFile(image));
    }
}
