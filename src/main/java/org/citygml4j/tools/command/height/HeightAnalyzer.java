/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.height;

import org.citygml4j.core.model.appearance.Appearance;
import org.citygml4j.core.model.cityobjectgroup.CityObjectGroup;
import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.core.model.core.ImplicitGeometry;
import org.citygml4j.core.visitor.ObjectWalker;
import org.citygml4j.tools.ExecutionException;
import org.citygml4j.tools.io.InputFile;
import org.citygml4j.tools.util.FeatureHelper;
import org.citygml4j.tools.util.GlobalObjectReader;
import org.citygml4j.tools.util.GlobalObjectType;
import org.citygml4j.tools.util.GlobalObjects;
import org.citygml4j.tools.util.TemplateAssigner;
import org.citygml4j.xml.CityGMLContext;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

class HeightAnalyzer {
    private final double offset;
    private final boolean hasRootEnvelope;
    private final Map<String, CityObjectGroup> groups = new HashMap<>();
    private final Set<String> memberIds = new HashSet<>();
    private final Map<String, HeightExtent> memberExtents = new HashMap<>();
    private final Set<String> sharedGeometries = new HashSet<>();

    private TemplateAssigner templateAssigner;
    private HeightExtent rootExtent;
    private boolean hasTemplateReferences;

    private HeightAnalyzer(double offset, boolean hasRootEnvelope) {
        this.offset = offset;
        this.hasRootEnvelope = hasRootEnvelope;
    }

    static HeightAnalyzer analyze(double offset, boolean hasRootEnvelope, InputFile file, String encoding, CityGMLContext context) throws ExecutionException {
        HeightAnalyzer analyzer = new HeightAnalyzer(offset, hasRootEnvelope);
        analyzer.read(file, encoding, context);
        return analyzer;
    }

    private void read(InputFile file, String encoding, CityGMLContext context) throws ExecutionException {
        GlobalObjects globalObjects = GlobalObjectReader.of(
                        GlobalObjectType.IMPLICIT_GEOMETRY,
                        GlobalObjectType.CITY_OBJECT_GROUP)
                .withGlobalGeometryReferences(true)
                .withFeatureProcessor(this::process)
                .read(file, encoding, context);

        templateAssigner = TemplateAssigner.of(globalObjects);
        sharedGeometries.addAll(globalObjects.getGlobalGeometryReferences());
        sharedGeometries.removeAll(globalObjects.getTemplateGeometries().keySet());

        List<CityObjectGroup> cityObjectGroups = globalObjects.getCityObjectGroups();
        if (cityObjectGroups.stream().anyMatch(group -> HeightExtent.ofEnvelope(group) != null)) {
            for (CityObjectGroup group : cityObjectGroups) {
                memberIds.addAll(FeatureHelper.getGroupMemberIds(group));
                if (group.getId() != null) {
                    groups.put(group.getId(), group);
                }
            }
        }

        if (!memberIds.isEmpty() || (hasRootEnvelope && hasTemplateReferences)) {
            rootExtent = null;
            GlobalObjectReader.onlyImplicitGeometries()
                    .withFeatureProcessor(this::process)
                    .read(file, encoding, context);
        }
    }

    void resolveTemplates(AbstractFeature feature) {
        templateAssigner.resolveReferences(feature);
    }

    HeightExtent getRootExtent() {
        return rootExtent;
    }

    Set<String> getSharedGeometries() {
        return sharedGeometries;
    }

    HeightExtent getMembersExtent(CityObjectGroup group) {
        return getMembersExtent(group, new HashSet<>());
    }

    private HeightExtent getMembersExtent(CityObjectGroup group, Set<String> visited) {
        HeightExtent extent = null;
        for (String id : FeatureHelper.getGroupMemberIds(group)) {
            if (visited.add(id)) {
                extent = HeightExtent.union(extent, memberExtents.get(id));
                if (groups.containsKey(id)) {
                    extent = HeightExtent.union(extent, getMembersExtent(groups.get(id), visited));
                }
            }
        }

        return extent;
    }

    private void process(AbstractFeature feature) {
        if (feature instanceof Appearance) {
            return;
        }

        if (templateAssigner != null) {
            resolveTemplates(feature);
        } else {
            findTemplateReferences(feature);
        }

        HeightExtent geometryExtent = HeightExtent.ofGeometries(feature);
        double correction = geometryExtent != null ? offset - geometryExtent.minimum() : 0;
        rootExtent = HeightExtent.union(rootExtent, getExtent(feature, geometryExtent, correction));

        if (!memberIds.isEmpty()) {
            feature.accept(new ObjectWalker() {
                @Override
                public void visit(AbstractFeature member) {
                    if (member.getId() != null && memberIds.contains(member.getId())) {
                        HeightExtent extent = getExtent(member, HeightExtent.ofGeometries(member), correction);
                        if (extent != null) {
                            memberExtents.put(member.getId(), extent);
                        }
                    }

                    super.visit(member);
                }
            });
        }
    }

    private HeightExtent getExtent(AbstractFeature feature, HeightExtent geometryExtent, double correction) {
        HeightExtent extent = geometryExtent != null || feature instanceof CityObjectGroup ?
                geometryExtent :
                HeightExtent.ofEnvelope(feature);
        return extent != null ? extent.shift(correction) : null;
    }

    private void findTemplateReferences(AbstractFeature feature) {
        if (!hasTemplateReferences) {
            feature.accept(new ObjectWalker() {
                @Override
                public void visit(ImplicitGeometry implicitGeometry) {
                    if (implicitGeometry.getRelativeGeometry() != null
                            && implicitGeometry.getRelativeGeometry().getObject() == null
                            && implicitGeometry.getRelativeGeometry().getHref() != null) {
                        hasTemplateReferences = true;
                    }
                }
            });
        }
    }
}
