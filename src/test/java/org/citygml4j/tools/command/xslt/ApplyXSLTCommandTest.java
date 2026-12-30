/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.xslt;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.citygml4j.tools.CityGMLTestDataset.*;
import static org.junit.jupiter.api.Assertions.*;

public class ApplyXSLTCommandTest {
    private static final String BLDG = "http://www.opengis.net/citygml/building/2.0";
    private static final String GML_31 = "http://www.opengis.net/gml";
    private static final String IDENTITY = """
            <xsl:template match="@*|node()">
              <xsl:copy><xsl:apply-templates select="@*|node()"/></xsl:copy>
            </xsl:template>
            """;
    private static final String MEMBERS = """
            <core:cityObjectMember>
              <bldg:Building gml:id="B"><bldg:function>1000</bldg:function></bldg:Building>
            </core:cityObjectMember>
            """;

    @TempDir
    Path tempDir;

    @Test
    void stylesheetsAreAppliedInOrder() throws Exception {
        Path first = function("first.xsl", "<xsl:value-of select=\"concat(., '-1')\"/>");
        Path second = function("second.xsl", "<xsl:value-of select=\"concat(., '-2')\"/>");

        assertEquals(List.of("1000-1-2"), functions(transform(first + "," + second)));
    }

    @Test
    void localStylesheetsAndDocumentsAreLoaded() throws Exception {
        stylesheet("identity.xsl", IDENTITY);
        Files.writeString(tempDir.resolve("codes.xml"), "<codes><code key='1000'>residential</code></codes>");

        for (String element : List.of("include", "import")) {
            Path main = stylesheet("main.xsl", """
                    <xsl:%s href="identity.xsl"/>
                    <xsl:template match="bldg:function">
                      <xsl:copy><xsl:value-of select="document('codes.xml')//code[@key = current()]"/></xsl:copy>
                    </xsl:template>
                    """.formatted(element));

            assertEquals(List.of("residential"), functions(transform(main.toString())));
        }
    }

    @Test
    void remoteDocumentsAreNotLoaded() throws Exception {
        String log = fail(function("remote.xsl", "<xsl:value-of select=\"document('http://localhost:1/a.xml')\"/>"));
        assertTrue(log.contains("prohibited"), log);
    }

    @Test
    void contentAddedToCityModelIsWrittenOnce() throws Exception {
        Path stylesheet = stylesheet("add.xsl", IDENTITY + """
                <xsl:template match="core:CityModel">
                  <xsl:copy>
                    <gml:description>added</gml:description>
                    <xsl:apply-templates select="@*|node()"/>
                  </xsl:copy>
                </xsl:template>
                """);

        assertEquals(1, elements(transform(stylesheet.toString()), GML_31, "description").size());
    }

    @Test
    void messagesAreLogged() throws Exception {
        Path stylesheet = function("message.xsl", "<xsl:message>hello</xsl:message>");
        Path log = tempDir.resolve("log.txt");
        transform(stylesheet.toString(), "--log-file", log.toString());

        assertTrue(Files.readString(log).contains("INFO] hello"));
    }

    @Test
    void errorsAreLoggedWithLocation() throws Exception {
        String log = fail(function("terminate.xsl", "<xsl:message terminate=\"yes\">stop</xsl:message>"));
        assertTrue(log.contains("INFO] stop"), log);
        assertTrue(log.contains("Failed to transform city objects"), log);
        assertTrue(log.contains("terminate.xsl; Line#"), log);

        log = fail(stylesheet("invalid.xsl", "<xsl:template match=\"bldg:function[\"/>"));
        assertTrue(log.contains("Failed to read XSLT stylesheet"), log);
        assertTrue(log.contains("invalid.xsl; Line#"), log);
    }

    private Document transform(String stylesheets, String... options) throws Exception {
        List<String> args = new ArrayList<>(List.of("-x", stylesheets));
        args.addAll(List.of(options));
        return runWithMembers("apply-xslt", tempDir, MEMBERS, args.toArray(new String[0]));
    }

    private String fail(Path stylesheet) throws Exception {
        transform(stylesheet("identity.xsl", IDENTITY).toString());
        Path input = tempDir.resolve("input.gml");
        String content = Files.readString(input);
        Path log = tempDir.resolve("log.txt");

        assertEquals(1, execute("apply-xslt", "-x", stylesheet.toString(), "--overwrite",
                "--log-file", log.toString(), input.toString()));
        assertEquals(content, Files.readString(input));
        return Files.readString(log);
    }

    private Path function(String name, String content) throws Exception {
        return stylesheet(name, IDENTITY + "<xsl:template match=\"bldg:function\"><xsl:copy>" + content
                + "</xsl:copy></xsl:template>");
    }

    private Path stylesheet(String name, String content) throws Exception {
        return Files.writeString(tempDir.resolve(name), """
                <xsl:stylesheet version="2.0" xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
                                xmlns:core="http://www.opengis.net/citygml/2.0"
                                xmlns:bldg="http://www.opengis.net/citygml/building/2.0"
                                xmlns:gml="http://www.opengis.net/gml">%s</xsl:stylesheet>
                """.formatted(content));
    }

    private List<String> functions(Document document) {
        return elements(document, BLDG, "function").stream().map(Element::getTextContent).toList();
    }
}
