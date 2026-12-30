/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.subset;

import org.citygml4j.core.model.appearance.Appearance;
import org.citygml4j.core.model.cityobjectgroup.CityObjectGroup;
import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.tools.ExecutionException;
import org.citygml4j.tools.io.OutputFile;
import org.citygml4j.tools.logging.Logger;
import org.citygml4j.tools.util.ExternalResourceCopier;
import org.citygml4j.tools.util.RemovedReferenceTracker;
import org.citygml4j.tools.util.SkippedLod4Tracker;
import org.citygml4j.xml.reader.CityGMLReader;
import org.citygml4j.xml.writer.CityGMLChunkWriter;
import org.citygml4j.xml.writer.CityGMLWriteException;

import java.util.Map;
import java.util.Objects;
import java.util.Set;

public class SubsetContext {
    private final Logger log = Logger.getInstance();
    private final Filter filter;
    private final OutputFile outputFile;
    private final CityGMLChunkWriter writer;
    private final RemovedReferenceTracker referenceTracker;
    private final SkippedLod4Tracker lod4Tracker;
    private final String logPrefix;
    private boolean closed;

    private SubsetContext(GroupCommand group, int index, Filter filter, OutputFile outputFile, CityGMLChunkWriter writer, RemovedReferenceTracker referenceTracker, SkippedLod4Tracker lod4Tracker) {
        this.filter = Objects.requireNonNull(filter, "The filter must not be null.");
        this.outputFile = Objects.requireNonNull(outputFile, "The output file must not be null.");
        this.writer = Objects.requireNonNull(writer, "The CityGML writer must not be null.");
        this.referenceTracker = Objects.requireNonNull(referenceTracker, "The reference tracker must not be null.");
        this.lod4Tracker = Objects.requireNonNull(lod4Tracker, "The LoD4 tracker must not be null.");

        if (SubsetCommand.DEFAULT_GROUP_NAME.equals(group.getName())) {
            logPrefix = null;
        } else {
            String name = group.getName() == null ? String.valueOf(index) : "'" + group.getName() + "'";
            logPrefix = "[group " + name + "] ";
        }
    }

    public static SubsetContext of(GroupCommand group, int index, Filter filter, OutputFile outputFile, CityGMLChunkWriter writer, RemovedReferenceTracker referenceTracker, SkippedLod4Tracker lod4Tracker) {
        return new SubsetContext(group, index, filter, outputFile, writer, referenceTracker, lod4Tracker);
    }

    public OutputFile getOutputFile() {
        return outputFile;
    }

    public boolean isCountWithinLimit() {
        return filter.isCountWithinLimit();
    }

    public Map<String, Integer> getCounter() {
        return filter.getCounter();
    }

    public Set<String> getRemovedReferences() {
        return referenceTracker.getRemovedReferences();
    }

    public void reportSkippedLod4Geometries() {
        lod4Tracker.report(this::format);
    }

    public void addInput(AbstractFeature feature) {
        referenceTracker.addInput(feature);
    }

    public String format(String message) {
        return logPrefix != null ? logPrefix + message : message;
    }

    public boolean filter(AbstractFeature feature, CityGMLReader reader, boolean isFirst) {
        return filter.filter(feature, reader.getName(), reader.getPrefix(), isFirst);
    }

    public void write(AbstractFeature feature, ExternalResourceCopier resourceCopier) throws ExecutionException {
        try {
            referenceTracker.addOutput(feature);
            lod4Tracker.add(feature);
            resourceCopier.process(feature);
            writer.writeMember(feature);
        } catch (CityGMLWriteException e) {
            throw new ExecutionException("Failed to write file " + outputFile + ".", e);
        }
    }

    public void postprocess(ExternalResourceCopier resourceCopier, Set<Integer> usedGroups) throws ExecutionException {
        try {
            filter.getCityObjectGroups().forEach(referenceTracker::addInput);
            filter.postprocess(usedGroups);

            for (CityObjectGroup group : filter.getCityObjectGroups()) {
                referenceTracker.addOutput(group);
                resourceCopier.process(group);
                writer.writeMember(group);
            }

            for (Appearance appearance : filter.getAppearances()) {
                resourceCopier.process(appearance);
                writer.writeMember(appearance);
            }
        } catch (CityGMLWriteException e) {
            throw new ExecutionException("Failed to write file " + outputFile + ".", e);
        }
    }

    public void close() throws ExecutionException {
        if (!closed) {
            closed = true;
            try {
                writer.close();
            } catch (CityGMLWriteException e) {
                throw new ExecutionException("Failed to close file " + outputFile + ".", e);
            }
        }
    }

    public void closeQuietly() {
        try {
            close();
        } catch (ExecutionException e) {
            log.debug(format(e.getMessage()));
        }
    }
}
