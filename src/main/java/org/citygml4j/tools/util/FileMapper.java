/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.util;

import org.citygml4j.tools.ExecutionException;
import org.citygml4j.tools.io.InputFile;
import org.citygml4j.tools.io.InputFiles;
import org.citygml4j.tools.io.OutputFile;
import org.citygml4j.tools.logging.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public class FileMapper {
    private final Logger log = Logger.getInstance();
    private final CommandHelper helper;

    public FileMapper(CommandHelper helper) {
        this.helper = helper;
    }

    @FunctionalInterface
    public interface OutputFileProvider {
        OutputFile getOutputFile(InputFile inputFile) throws ExecutionException;
    }

    public Map<InputFile, OutputFile> getFiles(InputFiles builder, OutputFileProvider provider) throws ExecutionException {
        Set<Path> found = new HashSet<>();
        List<InputFile> inputFiles = helper.getInputFiles(builder
                .withFilter(path -> {
                    found.add(path);
                    return true;
                }));

        Map<InputFile, OutputFile> files = new LinkedHashMap<>();
        Set<Path> outputPaths = new HashSet<>();
        for (InputFile inputFile : inputFiles) {
            OutputFile outputFile = provider.getOutputFile(inputFile);
            files.put(inputFile, outputFile);
            outputPaths.add(getRealPath(outputFile.getFile()));
        }

        for (InputFile inputFile : inputFiles) {
            if (outputPaths.contains(getRealPath(inputFile.getFile()))) {
                if (found.isEmpty()) {
                    throw new ExecutionException("The input file " + inputFile + " must not be used as output file.");
                }

                log.warn("Skipping input file " + inputFile + " because it is also an output file.");
                files.remove(inputFile);
            }
        }

        if (files.isEmpty() && !inputFiles.isEmpty()) {
            throw new ExecutionException("All input files found are also output files.");
        }

        checkOutputFiles(files);
        return files;
    }

    public void checkOutputFiles(Map<InputFile, OutputFile> files) throws ExecutionException {
        Map<Path, InputFile> sources = new HashMap<>();
        for (Map.Entry<InputFile, OutputFile> entry : files.entrySet()) {
            InputFile other = sources.putIfAbsent(getRealPath(entry.getValue().getFile()), entry.getKey());
            if (other != null) {
                throw new ExecutionException("The input files " + other + " and " + entry.getKey() +
                        " must not use the same output file " + entry.getValue() + ".");
            }
        }
    }

    private Path getRealPath(Path file) {
        try {
            return Files.exists(file) ? file.toRealPath() : file;
        } catch (IOException e) {
            return file;
        }
    }
}
