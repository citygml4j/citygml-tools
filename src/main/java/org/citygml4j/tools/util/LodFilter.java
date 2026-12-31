/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.util;

import org.citygml4j.core.model.appearance.Appearance;
import org.citygml4j.core.model.cityobjectgroup.CityObjectGroup;
import org.citygml4j.core.model.common.GeometryInfo;
import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.core.model.core.ImplicitGeometry;
import org.citygml4j.core.model.relief.RasterRelief;
import org.citygml4j.core.visitor.ObjectWalker;
import org.xmlobjects.gml.model.GMLObject;
import org.xmlobjects.gml.model.base.AbstractProperty;
import org.xmlobjects.gml.model.feature.FeatureProperty;
import org.xmlobjects.gml.model.geometry.AbstractGeometry;
import org.xmlobjects.gml.model.geometry.Envelope;
import org.xmlobjects.gml.model.geometry.GeometryArrayProperty;
import org.xmlobjects.gml.model.geometry.GeometryProperty;
import org.xmlobjects.model.Child;

import java.util.*;

public class LodFilter {
    private final boolean[] lods = {false, false, false, false, false};
    private final ExtentUpdater extentUpdater = new ExtentUpdater();

    private Mode mode = Mode.KEEP;
    private FeatureMode featureMode = FeatureMode.DELETE_EMPTY_FEATURES;
    private boolean updateExtents;
    private boolean filterRasterReliefs;
    private AppearanceRemover globalAppearanceRemover;
    private CityObjectGroupRemover groupRemover;
    private Set<CityObjectGroup> emptyGroups = Collections.emptySet();
    private TemplateAssigner templateAssigner;
    private boolean assignTemplates = true;

    public enum Mode {
        KEEP,
        REMOVE,
        MINIMUM,
        MAXIMUM;

        @Override
        public String toString() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public enum FeatureMode {
        DELETE_EMPTY_FEATURES,
        KEEP_EMPTY_FEATURES,
        KEEP_TOP_LEVEL_FEATURE
    }

    private LodFilter() {
    }

    private LodFilter(int[] lods) {
        withLods(lods);
    }

    public static LodFilter newInstance() {
        return new LodFilter();
    }

    public static LodFilter of(int... lods) {
        return new LodFilter(lods);
    }

    public LodFilter withLods(int... lods) {
        Arrays.fill(this.lods, false);
        for (int lod : lods) {
            if (lod >= 0 && lod < this.lods.length) {
                this.lods[lod] = true;
            }
        }

        return this;
    }

    public LodFilter withMode(Mode mode) {
        this.mode = mode != null ? mode : Mode.KEEP;
        return this;
    }

    public LodFilter withFeatureMode(FeatureMode featureMode) {
        this.featureMode = featureMode;
        return this;
    }

    public LodFilter updateExtents(boolean updateExtents) {
        this.updateExtents = updateExtents;
        return this;
    }

    public LodFilter filterRasterReliefs(boolean filterRasterReliefs) {
        this.filterRasterReliefs = filterRasterReliefs;
        return this;
    }

    public List<Appearance> getGlobalAppearances() {
        return globalAppearanceRemover != null ?
                globalAppearanceRemover.getAppearances() :
                Collections.emptyList();
    }

    public LodFilter withGlobalAppearances(List<Appearance> globalAppearances) {
        globalAppearanceRemover = AppearanceRemover.of(globalAppearances);
        return this;
    }

    public LodFilter withGlobalAppearanceHelper(AppearanceHelper globalAppearanceHelper) {
        globalAppearanceRemover = AppearanceRemover.of(globalAppearanceHelper);
        return this;
    }

    public List<CityObjectGroup> getCityObjectGroups() {
        return groupRemover != null ?
                groupRemover.getCityObjectGroups() :
                Collections.emptyList();
    }

    public LodFilter withCityObjectGroups(List<CityObjectGroup> groups) {
        groupRemover = CityObjectGroupRemover.of(groups);
        emptyGroups = Collections.newSetFromMap(new IdentityHashMap<>());
        groups.stream()
                .filter(group -> !group.isSetGroupMembers())
                .forEach(emptyGroups::add);
        return this;
    }

    public LodFilter withTemplateAssigner(TemplateAssigner templateAssigner) {
        this.templateAssigner = templateAssigner;
        return this;
    }

    public LodFilter assignTemplates(boolean assignTemplates) {
        this.assignTemplates = assignTemplates;
        return this;
    }

    public void removeGeometries(AbstractFeature feature, List<AbstractProperty<?>> geometries) {
        if (!geometries.isEmpty()) {
            removeGeometries(geometries, new FeatureInfo(), FeatureMode.KEEP_EMPTY_FEATURES);
            new ReferencedGeometryKeeper().process(feature);
            removeAppearances(geometries, false, feature);
        }
    }

    public boolean filter(AbstractFeature feature) {
        return filter(feature, featureMode);
    }

    private boolean filter(AbstractFeature feature, FeatureMode featureMode) {
        GeometryInfo geometryInfo = feature.getGeometryInfo(true);
        Map<Integer, List<AbstractProperty<?>>> rasterGrids = getRasterGrids(feature);
        boolean[] filter = createLodFilter(geometryInfo, rasterGrids.keySet());

        List<AbstractProperty<?>> geometries = new ArrayList<>();
        for (int lod = 0; lod < filter.length; lod++) {
            if (filter[lod] ^ mode != Mode.REMOVE) {
                geometries.addAll(geometryInfo.getGeometries(lod));
                geometries.addAll(geometryInfo.getImplicitGeometries(lod));
                geometries.addAll(rasterGrids.getOrDefault(lod, Collections.emptyList()));
            }
        }

        boolean remove = false;
        if (!geometries.isEmpty()) {
            FeatureInfo featureInfo = new FeatureInfo();
            Set<String> removedFeatureIds = new HashSet<>();

            removeGeometries(geometries, featureInfo, featureMode);
            new ReferencedGeometryKeeper().process(feature);
            remove = removeEmptyFeatures(feature, featureInfo, removedFeatureIds, geometries, featureMode);
            removeAppearances(geometries, remove, feature);
            removeFeatureProperties(removedFeatureIds, remove, feature);

            if (!remove && updateExtents) {
                extentUpdater.updateExtent(feature);
            }
        }

        if (!remove && assignTemplates && templateAssigner != null) {
            templateAssigner.assign(feature);
        }

        return !remove;
    }

    public void postprocess() {
        postprocessGroups();
        if (globalAppearanceRemover != null) {
            if (templateAssigner != null) {
                templateAssigner.getUnassignedTemplates().forEach(globalAppearanceRemover::removeTarget);
            }

            globalAppearanceRemover.postprocess();
        }
    }

    private void removeGeometries(List<AbstractProperty<?>> geometries, FeatureInfo featureInfo, FeatureMode featureMode) {
        for (AbstractProperty<?> geometry : geometries) {
            Child child = geometry.getParent();
            if (child instanceof GMLObject) {
                ((GMLObject) child).unsetProperty(geometry, true);
            }

            if (featureMode != FeatureMode.KEEP_EMPTY_FEATURES) {
                featureInfo.add(child instanceof AbstractFeature ?
                        (AbstractFeature) child :
                        geometry.getParent(AbstractFeature.class));
            }
        }
    }

    private boolean removeEmptyFeatures(AbstractFeature feature, FeatureInfo featureInfo, Set<String> removedFeatureIds, List<AbstractProperty<?>> geometries, FeatureMode featureMode) {
        boolean empty = true;
        for (AbstractFeature child : featureInfo.getChildren(feature)) {
            if (!removeEmptyFeatures(child, featureInfo, removedFeatureIds, geometries,
                    featureMode == FeatureMode.KEEP_TOP_LEVEL_FEATURE ?
                            FeatureMode.DELETE_EMPTY_FEATURES :
                            featureMode)) {
                empty = false;
            }
        }

        if (empty && featureMode == FeatureMode.DELETE_EMPTY_FEATURES) {
            GeometryInfo geometryInfo = feature.getGeometryInfo(true);
            if (!geometryInfo.hasLodGeometries()
                    && !geometryInfo.hasLodImplicitGeometries()
                    && getRasterGrids(feature).isEmpty()) {
                if (feature.getParent() != null && feature.getParent().getParent() instanceof GMLObject parent) {
                    parent.unsetProperty(feature.getParent(), true);
                }

                if (groupRemover != null) {
                    groupRemover.removeMembers(feature);
                }

                if (feature.getId() != null) {
                    removedFeatureIds.add(feature.getId());
                }

                collectGeometries(feature, geometries);
                return true;
            }
        }

        return false;
    }

    private void collectGeometries(AbstractFeature feature, List<AbstractProperty<?>> geometries) {
        feature.accept(new ObjectWalker() {
            @Override
            public void visit(GeometryProperty<?> property) {
                geometries.add(property);
            }

            @Override
            public void visit(ImplicitGeometry implicitGeometry) {
            }
        });
    }

    private void removeAppearances(List<AbstractProperty<?>> geometries, boolean remove, AbstractFeature root) {
        if (!remove || globalAppearanceRemover != null) {
            AppearanceRemover localAppearanceRemover = AppearanceRemover.of(root);
            geometries.forEach(localAppearanceRemover::removeTarget);
            localAppearanceRemover.postprocess();

            if (globalAppearanceRemover != null) {
                geometries.stream()
                        .filter(property -> !isTemplate(property))
                        .forEach(globalAppearanceRemover::removeTarget);
            }
        }
    }

    private boolean isTemplate(AbstractProperty<?> property) {
        return templateAssigner != null
                && property.getObject() instanceof ImplicitGeometry implicitGeometry
                && implicitGeometry.getRelativeGeometry() != null
                && templateAssigner.isTemplate(implicitGeometry.getRelativeGeometry().getObject());
    }

    private void removeFeatureProperties(Set<String> removedIds, boolean remove, AbstractFeature root) {
        if (!remove && !removedIds.isEmpty()) {
            root.accept(new ObjectWalker() {
                @Override
                public void visit(FeatureProperty<?> property) {
                    if (property.getHref() != null
                            && removedIds.contains(FeatureHelper.getIdFromReference(property.getHref()))) {
                        Child child = property.getParent();
                        if (child instanceof GMLObject) {
                            ((GMLObject) child).unsetProperty(property, true);
                        }
                    }

                    super.visit(property);
                }
            });
        }
    }

    private Map<Integer, List<AbstractProperty<?>>> getRasterGrids(AbstractFeature feature) {
        if (!filterRasterReliefs) {
            return Collections.emptyMap();
        }

        Map<Integer, List<AbstractProperty<?>>> grids = new HashMap<>();
        feature.accept(new ObjectWalker() {
            @Override
            public void visit(RasterRelief rasterRelief) {
                if (rasterRelief.getGrid() != null) {
                    grids.computeIfAbsent(rasterRelief.getLod(), k -> new ArrayList<>()).add(rasterRelief.getGrid());
                }

                super.visit(rasterRelief);
            }

            @Override
            public void visit(AbstractGeometry geometry) {
            }
        });

        return grids;
    }

    private boolean[] createLodFilter(GeometryInfo geometryInfo, Set<Integer> rasterLods) {
        if (mode == Mode.KEEP || mode == Mode.REMOVE) {
            return lods;
        } else {
            Set<Integer> availableLods = new HashSet<>(geometryInfo.getLods());
            availableLods.addAll(rasterLods);
            availableLods.removeIf(lod -> lod < 0 || lod >= this.lods.length || !this.lods[lod]);
            List<Integer> candidates = availableLods.stream()
                    .filter(lod -> rasterLods.contains(lod) || !hasOnlyTerrainIntersectionCurves(geometryInfo, lod))
                    .toList();

            boolean[] lods = new boolean[this.lods.length];
            (candidates.isEmpty() ? availableLods : candidates).stream()
                    .min(mode == Mode.MINIMUM ? Comparator.naturalOrder() : Comparator.reverseOrder())
                    .ifPresent(lod -> lods[lod] = true);

            return lods;
        }
    }

    private boolean hasOnlyTerrainIntersectionCurves(GeometryInfo geometryInfo, int lod) {
        return !geometryInfo.hasImplicitGeometries(lod)
                && geometryInfo.getGeometries(lod).stream().allMatch(FeatureHelper::isTerrainIntersectionCurve);
    }

    private void postprocessGroups() {
        if (groupRemover != null && groupRemover.hasCityObjectGroups()) {
            for (CityObjectGroup group : groupRemover.getCityObjectGroups()) {
                filter(group, FeatureMode.KEEP_TOP_LEVEL_FEATURE);
            }

            groupRemover.getCityObjectGroups().removeIf(group -> !group.isSetGroupMembers()
                    && !emptyGroups.contains(group));
        }
    }

    private class ExtentUpdater extends ObjectWalker {
        public void updateExtent(AbstractFeature feature) {
            if (templateAssigner != null) {
                templateAssigner.resolveReferences(feature);
            }

            feature.accept(this);
        }

        @Override
        public void visit(AbstractFeature feature) {
            if (feature.getBoundedBy() != null && feature.getBoundedBy().isSetEnvelope()) {
                Envelope envelope = feature.computeEnvelope();
                if (!envelope.isEmpty()) {
                    feature.getBoundedBy().getEnvelope().setLowerCorner(envelope.getLowerCorner());
                    feature.getBoundedBy().getEnvelope().setUpperCorner(envelope.getUpperCorner());
                } else {
                    feature.setBoundedBy(null);
                }
            }

            super.visit(feature);
        }

        @Override
        public void visit(ImplicitGeometry implicitGeometry) {
        }
    }

    private static class ReferencedGeometryKeeper extends ObjectWalker {
        private final Set<AbstractGeometry> remaining = Collections.newSetFromMap(new IdentityHashMap<>());
        private final Deque<GeometryProperty<?>> references = new ArrayDeque<>();

        void process(AbstractFeature feature) {
            feature.accept(this);
            while (!references.isEmpty()) {
                GeometryProperty<?> property = references.remove();
                AbstractGeometry geometry = property.getObject();
                if (!remaining.contains(geometry)) {
                    Child owner = geometry.getParent();
                    if (owner instanceof GeometryProperty<?> source) {
                        source.setReferencedObjectIfValid(geometry);
                    } else if (owner instanceof GeometryArrayProperty<?> source) {
                        source.getObjects().remove(geometry);
                    }

                    property.setInlineObjectIfValid(geometry);
                    property.setHref(null);
                    geometry.accept(this);
                }
            }
        }

        @Override
        public void visit(AbstractGeometry geometry) {
            remaining.add(geometry);
            super.visit(geometry);
        }

        @Override
        public void visit(GeometryProperty<?> property) {
            if (property.isSetReferencedObject()) {
                references.add(property);
            } else {
                super.visit(property);
            }
        }

        @Override
        public void visit(FeatureProperty<?> property) {
            if (property.isSetInlineObject()) {
                super.visit(property);
            }
        }
    }

    private static class FeatureInfo {
        private final Map<AbstractFeature, Set<AbstractFeature>> tree = new IdentityHashMap<>();

        void add(AbstractFeature feature) {
            AbstractFeature parent = feature;
            while ((parent = parent.getParent(AbstractFeature.class)) != null) {
                if (tree.computeIfAbsent(parent, k -> Collections.newSetFromMap(new IdentityHashMap<>()))
                        .add(feature)) {
                    feature = parent;
                } else {
                    return;
                }
            }
        }

        Set<AbstractFeature> getChildren(AbstractFeature feature) {
            return tree.getOrDefault(feature, Collections.emptySet());
        }
    }
}
