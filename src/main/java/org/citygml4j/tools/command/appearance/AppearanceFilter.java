/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.appearance;

import org.citygml4j.core.model.appearance.AbstractSurfaceData;
import org.citygml4j.core.model.appearance.AbstractSurfaceDataProperty;
import org.citygml4j.core.model.appearance.AbstractTexture;
import org.citygml4j.core.model.appearance.Appearance;
import org.citygml4j.core.model.appearance.X3DMaterial;
import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.core.visitor.ObjectWalker;
import org.citygml4j.tools.util.FeatureHelper;
import org.xmlobjects.gml.model.GMLObject;
import org.xmlobjects.model.Child;

import java.util.*;

public class AppearanceFilter {
    public static final String NULL_THEME = "none";
    private final List<Appearance> globalAppearances = new ArrayList<>();
    private final Map<String, Integer> counter = new TreeMap<>();

    private Set<String> themes;
    private boolean onlyTextures;
    private boolean onlyMaterials;

    private AppearanceFilter() {
    }

    public static AppearanceFilter newInstance() {
        return new AppearanceFilter();
    }

    public AppearanceFilter withThemes(Set<String> themes) {
        this.themes = themes;
        return this;
    }

    public AppearanceFilter onlyTextures(boolean onlyTextures) {
        this.onlyTextures = onlyTextures;
        return this;
    }

    public AppearanceFilter onlyMaterials(boolean onlyMaterials) {
        this.onlyMaterials = onlyMaterials;
        return this;
    }

    public void filter(AbstractFeature feature) {
        List<Appearance> appearances = new ArrayList<>();
        feature.accept(new ObjectWalker() {
            @Override
            public void visit(Appearance appearance) {
                appearances.add(appearance);
            }
        });

        filter(appearances);
    }

    public void addGlobalAppearance(Appearance appearance) {
        if (themes == null && !onlyTextures && !onlyMaterials) {
            count(appearance);
        } else {
            globalAppearances.add(appearance);
        }
    }

    public List<Appearance> filterGlobalAppearances() {
        List<Appearance> remaining = filter(globalAppearances);
        globalAppearances.clear();
        return remaining;
    }

    public Map<String, Integer> getCounter() {
        return counter;
    }

    public void reset() {
        counter.clear();
        globalAppearances.clear();
    }

    private List<Appearance> filter(List<Appearance> appearances) {
        Map<String, AbstractSurfaceData> surfaceDataById = new HashMap<>();
        for (Appearance appearance : appearances) {
            for (AbstractSurfaceDataProperty property : appearance.getSurfaceData()) {
                AbstractSurfaceData surfaceData = property.getObject();
                if (surfaceData != null && surfaceData.getId() != null) {
                    surfaceDataById.putIfAbsent(surfaceData.getId(), surfaceData);
                }
            }
        }

        List<Appearance> remaining = new ArrayList<>();
        List<AbstractSurfaceData> removed = new ArrayList<>();
        for (Appearance appearance : appearances) {
            if (shouldRemove(appearance, surfaceDataById, removed)) {
                count(appearance);
                detach(appearance);
            } else {
                remaining.add(appearance);
            }
        }

        Set<AbstractSurfaceData> moved = moveSharedSurfaceData(remaining, removed);
        if (onlyTextures || onlyMaterials) {
            removed.stream()
                    .filter(surfaceData -> !moved.contains(surfaceData))
                    .forEach(this::count);
        }

        return remaining;
    }

    private boolean shouldRemove(Appearance appearance, Map<String, AbstractSurfaceData> surfaceDataById, List<AbstractSurfaceData> removed) {
        if (themes != null && !themes.contains(appearance.getTheme() != null ? appearance.getTheme() : NULL_THEME)) {
            return false;
        }

        if (!onlyTextures && !onlyMaterials) {
            appearance.getSurfaceData().stream()
                    .map(AbstractSurfaceDataProperty::getObject)
                    .filter(Objects::nonNull)
                    .forEach(removed::add);
            return true;
        }

        Class<?> target = onlyMaterials ? X3DMaterial.class : AbstractTexture.class;
        List<AbstractSurfaceDataProperty> deleteList = new ArrayList<>();
        for (AbstractSurfaceDataProperty property : appearance.getSurfaceData()) {
            if (property.getObject() != null) {
                if (target.isInstance(property.getObject())) {
                    removed.add(property.getObject());
                    deleteList.add(property);
                }
            } else if (property.getHref() != null
                    && target.isInstance(surfaceDataById.get(FeatureHelper.getIdFromReference(property.getHref())))) {
                deleteList.add(property);
            }
        }

        appearance.getSurfaceData().removeAll(deleteList);
        return !appearance.isSetSurfaceData();
    }

    private Set<AbstractSurfaceData> moveSharedSurfaceData(List<Appearance> appearances, List<AbstractSurfaceData> removed) {
        Set<AbstractSurfaceData> moved = Collections.newSetFromMap(new IdentityHashMap<>());
        Map<String, AbstractSurfaceData> removedById = new HashMap<>();
        for (AbstractSurfaceData surfaceData : removed) {
            if (surfaceData.getId() != null) {
                removedById.putIfAbsent(surfaceData.getId(), surfaceData);
            }
        }

        if (!removedById.isEmpty()) {
            for (Appearance appearance : appearances) {
                for (AbstractSurfaceDataProperty property : appearance.getSurfaceData()) {
                    if (property.getObject() == null && property.getHref() != null) {
                        AbstractSurfaceData surfaceData = removedById.remove(
                                FeatureHelper.getIdFromReference(property.getHref()));
                        if (surfaceData != null) {
                            property.setInlineObjectIfValid(surfaceData);
                            property.setHref(null);
                            moved.add(surfaceData);
                        }
                    }
                }
            }
        }

        return moved;
    }

    private void detach(Appearance appearance) {
        Child property = appearance.getParent();
        if (property != null && property.getParent() instanceof GMLObject parent) {
            parent.unsetProperty(property, true);
        }
    }

    private void count(Object object) {
        counter.merge(object.getClass().getSimpleName(), 1, Integer::sum);
    }
}
