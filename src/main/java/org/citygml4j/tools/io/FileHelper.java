/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.io;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

public class FileHelper {
    private static final Pattern URL_PATTERN = Pattern.compile("\\s*[a-zA-Z][a-zA-Z0-9+.-]+:");

    public static String appendFileNameSuffix(Path file, String suffix) {
        return appendFileNameSuffix(file.getFileName().toString(), suffix);
    }

    public static String appendFileNameSuffix(String fileName, String suffix) {
        String[] parts = splitFileName(fileName);
        return parts[0] + suffix + "." + parts[1];
    }

    public static String replaceFileExtension(Path file, String extension) {
        return replaceFileExtension(file.getFileName().toString(), extension);
    }

    public static String replaceFileExtension(String fileName, String extension) {
        return splitFileName(fileName)[0] + (extension.startsWith(".") ? extension : "." + extension);
    }

    public static String stripFileExtension(Path file) {
        return stripFileExtension(file.getFileName().toString());
    }

    public static String stripFileExtension(String fileName) {
        return splitFileName(fileName)[0];
    }

    public static String getFileExtension(Path file) {
        return getFileExtension(file.getFileName().toString());
    }

    public static String getFileExtension(String fileName) {
        return splitFileName(fileName)[1];
    }

    public static String[] splitFileName(Path file) {
        return splitFileName(file.getFileName().toString());
    }

    public static String[] splitFileName(String fileName) {
        int index = fileName.lastIndexOf('.');
        return index > 0 ?
                new String[]{fileName.substring(0, index), fileName.substring(index + 1)} :
                new String[]{fileName, ""};
    }

    public static void copy(Path source, Path target) throws IOException {
        try (FileInputStream in = new FileInputStream(source.toFile());
             FileOutputStream out = new FileOutputStream(target.toFile());
             FileChannel sourceChannel = in.getChannel();
             FileChannel targetChannel = out.getChannel()) {
            long size = sourceChannel.size();
            long position = 0;
            while (position < size) {
                long transferred = sourceChannel.transferTo(position, size - position, targetChannel);
                if (transferred <= 0) {
                    throw new IOException("Failed to copy " + source + " completely.");
                }

                position += transferred;
            }
        }
    }

    public static Path resolve(Path dir, String location) {
        try {
            return dir.resolve(location.replace("\\", "/")).toAbsolutePath().normalize();
        } catch (InvalidPathException e) {
            return null;
        }
    }

    public static String relativize(Path dir, Path file) {
        return dir.relativize(file).toString().replace("\\", "/");
    }

    public static boolean isURL(String location) {
        return URL_PATTERN.matcher(location).lookingAt();
    }

    public static Path findWorldFile(Path image) {
        return getWorldFiles(image.getFileName().toString()).stream()
                .map(image::resolveSibling)
                .filter(Files::isRegularFile)
                .findFirst()
                .orElse(null);
    }

    public static List<String> getWorldFiles(String fileName) {
        List<String> worldFiles = new ArrayList<>();
        if (fileName != null && !fileName.isEmpty()) {
            worldFiles.add(fileName + "w");

            String[] parts = FileHelper.splitFileName(fileName);
            if (parts[1].length() == 3) {
                worldFiles.add(parts[0] + "." + parts[1].charAt(0) + parts[1].charAt(2) + "w");
            }
        }

        return worldFiles;
    }
}
