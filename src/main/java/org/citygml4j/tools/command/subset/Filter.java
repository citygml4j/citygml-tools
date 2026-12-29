/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.subset;

import org.citygml4j.core.model.appearance.Appearance;
import org.citygml4j.core.model.cityobjectgroup.CityObjectGroup;
import org.citygml4j.core.model.cityobjectgroup.RoleProperty;
import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.core.model.core.ImplicitGeometry;
import org.citygml4j.core.visitor.ObjectWalker;
import org.citygml4j.tools.util.AppearanceRemover;
import org.citygml4j.tools.util.CityObjectGroupRemover;
import org.citygml4j.tools.util.FeatureHelper;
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
    private final KeptMemberCollector keptMemberCollector = new KeptMemberCollector();
    private final Map<String, Integer> counter = new TreeMap<>();
    private final Set<String> keptMembers = new HashSet<>();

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
        boolean keep = matchesTypeAndId(feature, name);
        if (keep && boundingBoxFilter != null) {
            if (templateAssigner != null) {
                templateAssigner.resolveReferences(feature);
            }

            keep = boundingBoxFilter.filter(feature);
        }

        if (invert) {
            keep = !keep;
        }

        if (keep && isSelected(isFirst)) {
            if (templateAssigner != null) {
                templateAssigner.assign(feature);
            }

            if (boundingBoxFilter != null && groupRemover != null && groupRemover.hasCityObjectGroups()) {
                feature.accept(keptMemberCollector);
            }

            counter.merge(prefix + ":" + name.getLocalPart(), 1, Integer::sum);
            return true;
        } else {
            feature.accept(skippedFeatureProcessor);
            return false;
        }
    }

    private boolean matchesTypeAndId(AbstractFeature feature, QName name) {
        return (typeNames == null || typeNames.contains(name))
                && (ids == null || (feature.getId() != null && ids.contains(feature.getId())));
    }

    private boolean isSelected(boolean isFirst) {
        if (duplicateMode == DuplicateMode.FIRST && !isFirst) {
            return false;
        } else if (countOptions == null) {
            return true;
        } else if (index < countOptions.getStartIndex()) {
            index++;
            return false;
        } else if (count < countOptions.getLimit()) {
            count++;
            return true;
        } else {
            return false;
        }
    }

    public void postprocess(Set<Integer> usedGroups) {
        postprocessGroups(usedGroups);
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

    private void postprocessGroups(Set<Integer> usedGroups) {
        if (groupRemover != null && groupRemover.hasCityObjectGroups()) {
            List<CityObjectGroup> groups = groupRemover.getCityObjectGroups();
            Set<CityObjectGroup> matches = getMatchingGroups(groups);
            groups.stream()
                    .filter(group -> !matches.contains(group))
                    .forEach(this::removeGroup);

            for (int i = 0; i < groups.size(); i++) {
                CityObjectGroup group = groups.get(i);
                if (!group.isSetGroupMembers() || !isSelected(!usedGroups.contains(i))) {
                    removeGroup(group);
                }
            }

            for (int i = 0; i < groups.size(); i++) {
                if (groups.get(i).isSetGroupMembers()) {
                    usedGroups.add(i);
                    counter.merge("grp:CityObjectGroup", 1, Integer::sum);
                }
            }

            groupRemover.postprocess();
        }
    }

    private Set<CityObjectGroup> getMatchingGroups(List<CityObjectGroup> groups) {
        QName name = getGroupName();
        Set<CityObjectGroup> matches = Collections.newSetFromMap(new IdentityHashMap<>());
        List<CityObjectGroup> candidates = new ArrayList<>();

        for (CityObjectGroup group : groups) {
            if (group.isSetGroupMembers()) {
                boolean matchesTypeAndId = matchesTypeAndId(group, name);
                if (boundingBoxFilter == null || !matchesTypeAndId) {
                    if (matchesTypeAndId != invert) {
                        addMatch(group, matches);
                    }
                } else if (!group.computeEnvelope().isEmpty() && boundingBoxFilter.filter(group) != invert) {
                    addMatch(group, matches);
                } else {
                    candidates.add(group);
                }
            }
        }

        boolean changed = true;
        while (changed) {
            changed = false;
            for (Iterator<CityObjectGroup> iterator = candidates.iterator(); iterator.hasNext(); ) {
                CityObjectGroup group = iterator.next();
                if (hasKeptMember(group)) {
                    addMatch(group, matches);
                    iterator.remove();
                    changed = true;
                }
            }
        }

        return matches;
    }

    private void addMatch(CityObjectGroup group, Set<CityObjectGroup> matches) {
        matches.add(group);
        if (group.getId() != null) {
            keptMembers.add(group.getId());
        }
    }

    private boolean hasKeptMember(CityObjectGroup group) {
        return group.getGroupMembers().stream()
                .map(RoleProperty::getObject)
                .filter(role -> role != null
                        && role.getGroupMember() != null
                        && role.getGroupMember().getHref() != null)
                .map(role -> FeatureHelper.getIdFromReference(role.getGroupMember().getHref()))
                .anyMatch(keptMembers::contains);
    }

    private void removeGroup(CityObjectGroup group) {
        group.accept(skippedFeatureProcessor);
        group.setGroupMembers(null);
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

    private class KeptMemberCollector extends ObjectWalker {
        @Override
        public void visit(AbstractFeature feature) {
            if (feature.getId() != null && groupRemover.isReferenced(feature.getId())) {
                keptMembers.add(feature.getId());
            }

            super.visit(feature);
        }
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
