/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.io;

import java.io.IOException;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class FileNameGenerator {
    private final Path dir;
    private final String prefix;
    private final int buckets;
    private long counter;

    private FileNameGenerator(Path dir, String prefix, int buckets) {
        this.dir = dir;
        this.prefix = prefix;
        this.buckets = buckets;
    }

    public static FileNameGenerator of(Path dir, String prefix, int buckets) {
        return new FileNameGenerator(dir, prefix, buckets);
    }

    public FileNameGenerator skipExisting() throws IOException {
        counter = Math.max(counter, findLastNumber());
        return this;
    }

    public Path next(String extension) {
        counter++;
        Path bucketDir = buckets > 0 ?
                dir.resolve(String.valueOf((counter - 1) % buckets + 1)) :
                dir;
        return bucketDir.resolve(prefix + counter + (extension.isEmpty() ? "" : "." + extension));
    }

    private long findLastNumber() throws IOException {
        Pattern pattern = Pattern.compile(Pattern.quote(prefix) + "(\\d{1,18})(\\..*)?", Pattern.CASE_INSENSITIVE);
        List<String> fileNames = listFileNames(dir);
        if (buckets <= 0) {
            return findLastNumber(fileNames, pattern);
        }

        long number = 0;
        for (String bucket : fileNames) {
            if (bucket.matches("[1-9]\\d{0,9}") && Long.parseLong(bucket) <= buckets) {
                number = Math.max(number, findLastNumber(listFileNames(dir.resolve(bucket)), pattern));
            }
        }

        return number;
    }

    private long findLastNumber(List<String> fileNames, Pattern pattern) {
        long number = 0;
        for (String fileName : fileNames) {
            Matcher matcher = pattern.matcher(fileName);
            if (matcher.matches()) {
                number = Math.max(number, Long.parseLong(matcher.group(1)));
            }
        }

        return number;
    }

    private List<String> listFileNames(Path dir) throws IOException {
        List<String> fileNames = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            stream.forEach(file -> fileNames.add(file.getFileName().toString()));
        } catch (NoSuchFileException | NotDirectoryException e) {
            return List.of();
        } catch (DirectoryIteratorException e) {
            throw e.getCause();
        }

        return fileNames;
    }
}
