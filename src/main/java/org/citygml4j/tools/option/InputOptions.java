/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.option;

import picocli.CommandLine;

import java.util.List;

public class InputOptions implements Option {
    @CommandLine.Parameters(paramLabel = "<file>", arity = "1",
            description = "Input files or directories to process (glob patterns supported).")
    private List<String> files;

    @CommandLine.Option(names = "--input-encoding",
            description = "Encoding of input files.")
    private String encoding;

    public List<String> getFiles() {
        return files;
    }

    public boolean isSetEncoding() {
        return encoding != null;
    }

    public String getEncoding() {
        return encoding;
    }
}
