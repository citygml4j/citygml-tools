/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.subset;

import org.citygml4j.core.model.appearance.Appearance;
import org.citygml4j.core.model.cityobjectgroup.CityObjectGroup;
import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.core.model.core.ImplicitGeometry;
import org.citygml4j.core.visitor.ObjectWalker;
import org.citygml4j.tools.util.AppearanceRemover;
import org.citygml4j.tools.util.CityObjectGroupRemover;
import org.citygml4j.tools.util.GlobalObjects;
import org.citygml4j.tools.util.TemplateAssigner;
import org.citygml4j.xml.CityGMLContext;
import org.citygml4j.xml.module.citygml.CityGMLModules;
import org.citygml4j.xml.module.citygml.CityObjectGroupModule;
import org.citygml4j.xml.reader.FeatureInfo;
import org.xmlobjects.gml.model.geometry.AbstractGeometry;

import javax.xml.namespace.QName;
import java.util.*;

public class Filter {
    private final SkippedFeatureProcessor skippedFeatureProcessor = new SkippedFeatureProcessor();
    private final Map<String, Integer> counter = new TreeMap<>();

    private AppearanceRemover appearanceRemover;
    private CityObjectGroupRemover groupRemover;
    private TemplateAssigner templateAssigner;
    private Set<QName> typeNames;
    private Set<String> ids;
    private BoundingBoxFilter boundingBoxFilter;
    private boolean invert;
    private CountOptions countOptions;
    private DuplicateMode duplicateMode = DuplicateMode.ALLOW;
    private boolean removeGroupMembers;

    private long count;
    private long index;

    public enum DuplicateMode {
        ALLOW,
        FIRST;

        @Override
        public String toString() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private Filter() {
    }

    public static Filter newInstance() {
        return new Filter();
    }

    public Filter withGlobalObjectHelper(GlobalObjects globalObjects) {
        if (globalObjects != null) {
            appearanceRemover = AppearanceRemover.of(globalObjects.getAppearances());
            groupRemover = CityObjectGroupRemover.of(globalObjects.getCityObjectGroups());
            templateAssigner = TemplateAssigner.of(globalObjects);
        }

        return this;
    }

    public Filter withTypeNamesFilter(TypeNameOptions typeNameOptions, CityGMLContext context) {
        this.typeNames = typeNameOptions != null ? typeNameOptions.getTypeNames(context) : null;
        return this;
    }

    public Filter withIdFilter(IdOptions idOptions) {
        this.ids = idOptions != null ? idOptions.getIds() : null;
        return this;
    }

    public BoundingBoxFilter getBoundingBoxFilter() {
        return boundingBoxFilter;
    }

    public Filter withBoundingBoxFilter(BoundingBoxOptions boundingBoxOptions, FeatureInfo cityModelInfo) {
        this.boundingBoxFilter = boundingBoxOptions != null ?
                boundingBoxOptions.toBoundingBoxFilter(cityModelInfo) :
                null;
        return this;
    }

    public Filter invertFilterCriteria(boolean invert) {
        this.invert = invert;
        return this;
    }

    public Filter withCounterOption(CountOptions countOptions) {
        this.countOptions = countOptions;
        return this;
    }

    public Filter withDuplicateMode(DuplicateMode duplicateMode) {
        this.duplicateMode = duplicateMode != null ? duplicateMode : DuplicateMode.ALLOW;
        return this;
    }

    public Filter removeGroupMembers(boolean removeGroupMembers) {
        this.removeGroupMembers = removeGroupMembers;
        return this;
    }

    public boolean isCountWithinLimit() {
        return countOptions == null || count < countOptions.getLimit();
    }

    public Map<String, Integer> getCounter() {
        return counter;
    }

    public boolean filter(AbstractFeature feature, QName name, String prefix, boolean isFirst) {
        boolean keep = true;
        if (typeNames != null) {
            keep = typeNames.contains(name);
        }

        if (keep && ids != null) {
            keep = feature.getId() != null && ids.contains(feature.getId());
        }

        if (keep && boundingBoxFilter != null) {
            if (templateAssigner != null) {
                templateAssigner.resolveReferences(feature);
            }

            keep = boundingBoxFilter.filter(feature);
        }

        if (invert) {
            keep = !keep;
        }

        if (keep && countOptions != null) {
            if (index < countOptions.getStartIndex()) {
                index++;
                keep = false;
            } else {
                count++;
            }

            keep = keep && count <= countOptions.getLimit();
        }

        if (keep && duplicateMode == DuplicateMode.FIRST && !isFirst) {
            keep = false;
        }

        if (keep) {
            if (templateAssigner != null) {
                templateAssigner.assign(feature);
            }

            counter.merge(prefix + ":" + name.getLocalPart(), 1, Integer::sum);
        } else {
            feature.accept(skippedFeatureProcessor);
        }

        return keep;
    }

    public void postprocess() {
        postprocessGroups();
        postprocessImplicitGeometries();
        if (appearanceRemover != null) {
            appearanceRemover.postprocess();
        }
    }

    public List<CityObjectGroup> getCityObjectGroups() {
        return groupRemover != null ? groupRemover.getCityObjectGroups() : List.of();
    }

    public List<Appearance> getAppearances() {
        return appearanceRemover != null ? appearanceRemover.getAppearances() : List.of();
    }

    private void postprocessGroups() {
        if (groupRemover != null && groupRemover.hasCityObjectGroups()) {
            QName name = getGroupName();
            for (CityObjectGroup group : groupRemover.getCityObjectGroups()) {
                if (group.isSetGroupMembers()) {
                    if (!filter(group, name, "grp", true)) {
                        group.setGroupMembers(null);
                    }
                }
            }

            groupRemover.postprocess();
        }
    }

    private void postprocessImplicitGeometries() {
        if (templateAssigner != null) {
            templateAssigner.getUnassignedTemplates().forEach(template -> template.accept(skippedFeatureProcessor));
        }
    }

    private QName getGroupName() {
        if (typeNames != null) {
            for (QName typeName : typeNames) {
                if ("CityObjectGroup".equals(typeName.getLocalPart())
                        && CityGMLModules.isCityGMLNamespace(typeName.getNamespaceURI())) {
                    return typeName;
                }
            }
        }

        return new QName(CityObjectGroupModule.v3_0.getNamespaceURI(), "CityObjectGroup");
    }

    private class SkippedFeatureProcessor extends ObjectWalker {
        @Override
        public void visit(AbstractFeature feature) {
            if (removeGroupMembers && groupRemover != null) {
                groupRemover.removeMembers(feature);
            }
        }

        @Override
        public void visit(AbstractGeometry geometry) {
            if (appearanceRemover != null) {
                appearanceRemover.removeTarget(geometry);
            }
        }

        @Override
        public void visit(ImplicitGeometry implicitGeometry) {
        }
    }
}
