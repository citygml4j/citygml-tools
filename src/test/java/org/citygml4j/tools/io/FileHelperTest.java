/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.io;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
}
