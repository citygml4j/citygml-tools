/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.lod;

import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.tools.util.GeometryReferenceCollector;

import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;

class RemovedReferenceTracker {
    private final Set<String> globalReferences;
    private final Set<String> inputIds = new HashSet<>();
    private final Set<String> outputIds = new HashSet<>();
    private final Set<String> outputReferences = new HashSet<>();

    RemovedReferenceTracker(Set<String> globalReferences) {
        this.globalReferences = globalReferences;
    }

    void addInput(AbstractFeature feature) {
        if (!globalReferences.isEmpty()) {
            addGlobalReferences(GeometryReferenceCollector.of(feature).getGeometryIds(), inputIds);
        }
    }

    void addOutput(AbstractFeature feature) {
        if (!globalReferences.isEmpty()) {
            GeometryReferenceCollector collector = GeometryReferenceCollector.of(feature);
            addGlobalReferences(collector.getGeometryIds(), outputIds);
            addGlobalReferences(collector.getReferences(), outputReferences);
        }
    }

    Set<String> getRemovedReferences() {
        Set<String> references = new TreeSet<>(outputReferences);
        references.retainAll(inputIds);
        references.removeAll(outputIds);
        return references;
    }

    private void addGlobalReferences(Set<String> source, Set<String> target) {
        for (String id : source) {
            if (globalReferences.contains(id)) {
                target.add(id);
            }
        }
    }
}
