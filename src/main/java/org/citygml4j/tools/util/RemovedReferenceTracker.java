/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.util;

import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.tools.logging.Logger;

import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.UnaryOperator;

public class RemovedReferenceTracker {
    private final Logger log = Logger.getInstance();
    private final Set<String> globalReferences;
    private final Set<String> inputIds = new HashSet<>();
    private final Set<String> outputIds = new HashSet<>();
    private final Set<String> outputReferences = new HashSet<>();

    public RemovedReferenceTracker(Set<String> globalReferences) {
        this.globalReferences = globalReferences;
    }

    public void addInput(AbstractFeature feature) {
        if (!globalReferences.isEmpty()) {
            addGlobalReferences(GeometryReferenceCollector.of(feature).getGeometryIds(), inputIds);
        }
    }

    public void addOutput(AbstractFeature feature) {
        if (!globalReferences.isEmpty()) {
            GeometryReferenceCollector collector = GeometryReferenceCollector.of(feature);
            addGlobalReferences(collector.getGeometryIds(), outputIds);
            addGlobalReferences(collector.getReferences(), outputReferences);
        }
    }

    public Set<String> getRemovedReferences() {
        Set<String> references = new TreeSet<>(outputReferences);
        references.retainAll(inputIds);
        references.removeAll(outputIds);
        return references;
    }

    public void report() {
        report(UnaryOperator.identity());
    }

    public void report(UnaryOperator<String> formatter) {
        Set<String> removedReferences = getRemovedReferences();
        if (!removedReferences.isEmpty()) {
            log.warn(formatter.apply("The output contains unresolvable references to " + removedReferences.size() +
                    " removed geometry object(s) of other top-level city objects."));
            removedReferences.forEach(id ->
                    log.debug(formatter.apply("Removed but still referenced geometry: '" + id + "'.")));
        }
    }

    private void addGlobalReferences(Set<String> source, Set<String> target) {
        for (String id : source) {
            if (globalReferences.contains(id)) {
                target.add(id);
            }
        }
    }
}
