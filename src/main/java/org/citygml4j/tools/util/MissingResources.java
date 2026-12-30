/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.util;

import org.citygml4j.tools.io.InputFile;
import org.citygml4j.tools.logging.Logger;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Collectors;

public class MissingResources {
    private static final int MAX_LISTED_RESOURCES = 5;
    private final Logger log = Logger.getInstance();
    private final Set<String> locations = new LinkedHashSet<>();

    public void add(String location) {
        locations.add(location);
    }

    public void report(InputFile inputFile) {
        if (!locations.isEmpty()) {
            log.warn("Failed to find " + locations.size() + " external resource(s) of " + inputFile +
                    ". Keeping the original location: " + locations.stream()
                    .limit(MAX_LISTED_RESOURCES)
                    .collect(Collectors.joining(", ")) +
                    (locations.size() > MAX_LISTED_RESOURCES ? ", ..." : "."));
            locations.clear();
        }
    }
}
