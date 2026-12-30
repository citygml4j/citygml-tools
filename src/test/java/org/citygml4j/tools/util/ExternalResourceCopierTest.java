/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.util;

import org.citygml4j.core.model.dynamizer.TabulatedFileTimeseries;
import org.citygml4j.tools.ExecutionException;
import org.citygml4j.tools.io.InputFile;
import org.citygml4j.tools.io.OutputFile;
import org.citygml4j.tools.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

public class ExternalResourceCopierTest {
    @TempDir
    Path tempDir;

    @Test
    void tabulatedTimeseriesFileIsCopied() throws Exception {
        Files.writeString(tempDir.resolve("data.csv"), "1");
        TabulatedFileTimeseries timeseries = new TabulatedFileTimeseries();
        timeseries.setFileLocation("data.csv");

        try (ExternalResourceCopier copier = ExternalResourceCopier.of(
                InputFile.of(tempDir.resolve("input.gml")),
                OutputFile.of(tempDir.resolve("output/input.gml")))) {
            copier.process(timeseries);
        }

        assertEquals("1", Files.readString(tempDir.resolve("output/data.csv")));
    }

    @Test
    void invalidLocationIsKept() throws Exception {
        TabulatedFileTimeseries timeseries = new TabulatedFileTimeseries();
        timeseries.setFileLocation("a\0b.csv");

        try (ExternalResourceCopier copier = ExternalResourceCopier.of(
                InputFile.of(tempDir.resolve("input.gml")),
                OutputFile.of(tempDir.resolve("output/input.gml")))) {
            copier.process(timeseries);
        }

        assertEquals("a\0b.csv", timeseries.getFileLocation());
    }

    @Test
    void missingFilesAreReportedOnce() throws Exception {
        int warnings = Logger.getInstance().getNumberOfWarnings();

        try (ExternalResourceCopier copier = ExternalResourceCopier.of(
                InputFile.of(tempDir.resolve("input.gml")),
                OutputFile.of(tempDir.resolve("output/input.gml")))) {
            for (String location : new String[]{"a.csv", "b.csv", "a.csv"}) {
                TabulatedFileTimeseries timeseries = new TabulatedFileTimeseries();
                timeseries.setFileLocation(location);
                copier.process(timeseries);
                assertEquals(location, timeseries.getFileLocation());
            }
        }

        assertEquals(warnings + 1, Logger.getInstance().getNumberOfWarnings());
    }

    @Test
    void causeOfFailedCopyIsReported() throws Exception {
        Files.writeString(tempDir.resolve("data.csv"), "1");
        Files.writeString(tempDir.resolve("output"), "not a directory");
        TabulatedFileTimeseries timeseries = new TabulatedFileTimeseries();
        timeseries.setFileLocation("data.csv");

        ExternalResourceCopier copier = ExternalResourceCopier.of(
                InputFile.of(tempDir.resolve("input.gml")),
                OutputFile.of(tempDir.resolve("output/input.gml")));
        copier.process(timeseries);

        ExecutionException exception = assertThrows(ExecutionException.class, copier::close);
        assertInstanceOf(IOException.class, exception.getCause());
    }
}
