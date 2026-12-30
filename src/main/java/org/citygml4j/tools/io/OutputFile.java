/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.io;

import java.nio.file.Path;
import java.util.Objects;
import java.util.UUID;

public class OutputFile {
    private final Path file;
    private final boolean isTemporary;

    private OutputFile(Path file, boolean isTemporary) {
        this.file = Objects.requireNonNull(file, "The output file must not be null.").toAbsolutePath().normalize();
        this.isTemporary = isTemporary;
    }

    public static OutputFile of(Path file) {
        return new OutputFile(file, false);
    }

    public static OutputFile temp(Path directory) {
        Path file = directory.resolve("citygml-tools-" + UUID.randomUUID() + ".tmp");
        file.toFile().deleteOnExit();
        return new OutputFile(file, true);
    }

    public Path getFile() {
        return file;
    }

    public boolean isTemporary() {
        return isTemporary;
    }

    @Override
    public String toString() {
        return file.toString();
    }
}
