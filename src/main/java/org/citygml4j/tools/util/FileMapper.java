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
import java.util.function.Function;

public class FileMapper {
    private final Logger log = Logger.getInstance();
    private final CommandHelper helper;
    private Function<OutputFile, List<OutputFile>> splitter = List::of;

    public FileMapper(CommandHelper helper) {
        this.helper = helper;
    }

    public FileMapper withSplitter(Function<OutputFile, List<OutputFile>> splitter) {
        if (splitter != null) {
            this.splitter = splitter;
        }

        return this;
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
            if (!outputFile.isTemporary()) {
                splitter.apply(outputFile).forEach(file -> outputPaths.add(getRealPath(file.getFile())));
            }
        }

        for (InputFile inputFile : inputFiles) {
            if (!outputPaths.isEmpty() && outputPaths.contains(getRealPath(inputFile.getFile()))) {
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
        for (OutputFile outputFile : files.values()) {
            helper.getOrCreateOutputDirectory(outputFile.getFile().getParent());
        }

        return files;
    }

    public void checkOutputFiles(Map<InputFile, OutputFile> files) throws ExecutionException {
        Map<Path, InputFile> sources = new HashMap<>();
        for (Map.Entry<InputFile, OutputFile> entry : files.entrySet()) {
            if (entry.getValue().isTemporary()) {
                continue;
            }

            for (OutputFile outputFile : splitter.apply(entry.getValue())) {
                InputFile other = sources.putIfAbsent(getRealPath(outputFile.getFile()), entry.getKey());
                if (other != null) {
                    throw new ExecutionException("The input files " + other + " and " + entry.getKey() +
                            " must not use the same output file " + outputFile + ".");
                }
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
