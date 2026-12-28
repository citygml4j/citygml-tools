/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.appearance;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;

import java.nio.file.Path;
import java.util.List;

import static org.citygml4j.tools.CityGMLTestDataset.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

public class ToLocalAppsCommandTest {
    @TempDir
    Path tempDir;

    @Test
    void multipleTargetsForSamePolygonAreConvertedOnce() throws Exception {
        String texture = """
                <app:ParameterizedTexture>
                  <app:imageURI>texture.png</app:imageURI>
                  %s%s
                </app:ParameterizedTexture>
                """.formatted(target("0 0 1 0 1 1 0 1 0 0"), target("0 0 2 0 2 2 0 2 0 0"));

        Document document = run("to-local-apps", tempDir, "", multiSurface(2, member(polygon("P"))),
                globalAppearance(texture));

        assertEquals(0, elements(document, "*", "appearanceMember").size());
        assertEquals(1, elements(document, "*", "ParameterizedTexture").size());
        assertEquals(2, elements(document, "*", "target").size());
        assertEquals(List.of("0 0 1 0 1 1 0 1 0 0", "0 0 2 0 2 2 0 2 0 0"),
                elements(document, "*", "textureCoordinates").stream()
                        .map(element -> element.getTextContent().trim().replace(".0", ""))
                        .toList());
    }

    private String target(String textureCoordinates) {
        return """
                <app:target uri="#P">
                  <app:TexCoordList>
                    <app:textureCoordinates ring="#P_ring">%s</app:textureCoordinates>
                  </app:TexCoordList>
                </app:target>
                """.formatted(textureCoordinates);
    }
}
