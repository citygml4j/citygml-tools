/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.appearance;

import org.citygml4j.core.model.CityGMLVersion;
import org.citygml4j.core.model.appearance.*;
import org.citygml4j.core.model.core.*;
import org.citygml4j.core.model.deprecated.DeprecatedProperties;
import org.citygml4j.core.model.deprecated.appearance.TextureAssociationReference;
import org.citygml4j.core.util.reference.DefaultReferenceResolver;
import org.citygml4j.core.visitor.ObjectWalker;
import org.citygml4j.tools.util.FeatureHelper;
import org.citygml4j.tools.util.GeometryReferenceCollector;
import org.xmlobjects.copy.Copier;
import org.xmlobjects.copy.CopierBuilder;
import org.xmlobjects.gml.model.base.AbstractGML;
import org.xmlobjects.gml.model.base.AbstractInlineOrByReferenceProperty;
import org.xmlobjects.gml.model.geometry.AbstractGeometry;
import org.xmlobjects.gml.model.geometry.GeometryProperty;
import org.xmlobjects.model.Child;

import java.util.*;
import java.util.stream.Collectors;

public class GlobalAppearanceConverter {
    private final CityGMLVersion version;
    private final Map<String, List<AbstractSurfaceData>> targets = new HashMap<>();
    private final Map<String, AbstractSurfaceData> surfaceDataById = new HashMap<>();
    private final Set<AbstractSurfaceData> targetedSurfaceData = Collections.newSetFromMap(new IdentityHashMap<>());
    private final List<AbstractSurfaceData> untargetedSurfaceData = new ArrayList<>();
    private final Set<String> unresolvedReferences = new TreeSet<>();
    private final Set<TextureAssociationProperty> usedAssociations = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Map<AbstractGML, Map<AbstractGML, AbstractGML>> copies = new IdentityHashMap<>();
    private final Map<ImplicitGeometry, List<Appearance>> templateAppearances = new IdentityHashMap<>();
    private final Set<String> processedTemplates = new HashSet<>();
    private final Copier copier = CopierBuilder.newCopier();
    private final CityModel cityModel = new CityModel();
    private final Map<String, Integer> counter = new TreeMap<>();

    private Mode mode = Mode.TOPLEVEL;
    private Map<String, AbstractGeometry> templates;

    public enum Mode {
        TOPLEVEL,
        CHILD;

        @Override
        public String toString() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    private GlobalAppearanceConverter(CityGMLVersion version) {
        this.version = version;
    }

    public static GlobalAppearanceConverter of(List<Appearance> appearances, CityGMLVersion version) {
        GlobalAppearanceConverter converter = new GlobalAppearanceConverter(version);
        converter.preprocess(appearances);
        return converter;
    }

    public GlobalAppearanceConverter withMode(Mode mode) {
        this.mode = mode;
        return this;
    }

    public GlobalAppearanceConverter withTemplateGeometries(Map<String, AbstractGeometry> templates) {
        this.templates = templates;
        return this;
    }

    public void convertGlobalAppearance(AbstractFeature feature) {
        feature.accept(new AppearanceProcessor(feature));
        copies.keySet().removeIf(target -> target != cityModel);
    }

    public void postprocess() {
        untargetedSurfaceData.forEach(surfaceData -> getOrCreateSurfaceData(cityModel, surfaceData));
    }

    public Set<String> getMissingTargets() {
        return new TreeSet<>(targets.keySet());
    }

    public Set<String> getUnresolvedReferences() {
        return unresolvedReferences;
    }

    public List<Appearance> getGlobalAppearances() {
        return cityModel.getAppearanceMembers().stream()
                .map(AbstractAppearanceProperty::getObject)
                .filter(Objects::nonNull)
                .filter(Appearance.class::isInstance)
                .map(Appearance.class::cast)
                .collect(Collectors.toList());
    }

    public Map<String, Integer> getCounter() {
        return counter;
    }

    private void preprocess(List<Appearance> appearances) {
        if (!appearances.isEmpty()) {
            ObjectWalker textureResolver = new ObjectWalker() {
                @Override
                public void visit(ParameterizedTexture texture) {
                    if (texture.hasDeprecatedProperties()) {
                        for (TextureAssociationReference reference : texture.getDeprecatedProperties().getTargets()) {
                            if (reference.isSetReferencedObject() && reference.getURI() != null) {
                                TextureAssociation copy = copyWithoutIds(
                                        reference.getReferencedObject(), reference.getURI());
                                texture.getTextureParameterizations().add(new TextureAssociationProperty(copy));
                            } else if (reference.getHref() != null) {
                                unresolvedReferences.add(reference.getHref());
                            }
                        }

                        texture.getDeprecatedProperties().setTargets(null);
                    }
                }
            };

            ObjectWalker preprocessor = new ObjectWalker() {
                @Override
                public void visit(AbstractSurfaceData surfaceData) {
                    if (surfaceData.getId() != null) {
                        surfaceDataById.put(surfaceData.getId(), surfaceData);
                    }

                    if (!targetedSurfaceData.contains(surfaceData)) {
                        untargetedSurfaceData.add(surfaceData);
                    }

                    super.visit(surfaceData);
                }

                @Override
                public void visit(AbstractInlineOrByReferenceProperty<?> property) {
                    if (property.isSetReferencedObject()) {
                        Child child = copier.shallowCopy((Child) property.getObject());
                        if (child instanceof AbstractGML object) {
                            object.setId(null);
                        }

                        property.setInlineObjectIfValid(child);
                        property.setHref(null);
                    } else if (property.getObject() == null && property.getHref() != null) {
                        unresolvedReferences.add(property.getHref());
                    }

                    super.visit(property);
                }

                @Override
                public void visit(ParameterizedTexture texture) {
                    for (TextureAssociationProperty property : texture.getTextureParameterizations()) {
                        GeometryReference reference = getGeometryReference(property);
                        if (reference != null && reference.getHref() != null) {
                            addTarget(reference.getHref(), texture);
                        }
                    }

                    super.visit(texture);
                }

                @Override
                public void visit(GeoreferencedTexture texture) {
                    for (GeometryReference reference : texture.getTargets()) {
                        if (reference.getHref() != null) {
                            addTarget(reference.getHref(), texture);
                        }
                    }

                    super.visit(texture);
                }

                @Override
                public void visit(X3DMaterial material) {
                    for (GeometryReference reference : material.getTargets()) {
                        if (reference.getHref() != null) {
                            addTarget(reference.getHref(), material);
                        }
                    }

                    super.visit(material);
                }
            };

            DefaultReferenceResolver.newInstance().resolveReferences(appearances);
            appearances.forEach(textureResolver::visit);
            appearances.forEach(preprocessor::visit);
        }
    }

    private void addTarget(String reference, AbstractSurfaceData surfaceData) {
        List<AbstractSurfaceData> sources = targets.computeIfAbsent(
                FeatureHelper.getIdFromReference(reference),
                v -> new ArrayList<>());
        if (!sources.contains(surfaceData)) {
            sources.add(surfaceData);
        }

        targetedSurfaceData.add(surfaceData);
    }

    private TextureAssociation copyWithoutIds(TextureAssociation association, String target) {
        AbstractTextureParameterization parameterization = association.getTextureParameterization() != null ?
                association.getTextureParameterization().getObject() :
                null;
        if (parameterization != null) {
            parameterization.getLocalProperties().remove(DeprecatedProperties.GML_ID);
        }

        association.setId(null);
        return new TextureAssociation(
                new GeometryReference(target),
                new AbstractTextureParameterizationProperty(parameterization));
    }

    private void addTargets(AbstractSurfaceData surfaceData, AbstractSurfaceData source, Set<String> geometryIds) {
        if (surfaceData instanceof ParameterizedTexture targetTexture) {
            for (TextureAssociationProperty property : ((ParameterizedTexture) source).getTextureParameterizations()) {
                GeometryReference reference = getGeometryReference(property);
                if (isTarget(reference, geometryIds)) {
                    targetTexture.getTextureParameterizations().add(usedAssociations.add(property) ?
                            property :
                            new TextureAssociationProperty(copyWithoutIds(
                                    property.getObject(), reference.getHref())));
                }
            }
        } else if (surfaceData instanceof X3DMaterial material) {
            addTargets(material.getTargets(), ((X3DMaterial) source).getTargets(), geometryIds);
        } else if (surfaceData instanceof GeoreferencedTexture texture) {
            addTargets(texture.getTargets(), ((GeoreferencedTexture) source).getTargets(), geometryIds);
        }
    }

    private void addTargets(List<GeometryReference> targets, List<GeometryReference> sources, Set<String> geometryIds) {
        sources.stream()
                .filter(reference -> isTarget(reference, geometryIds))
                .map(reference -> FeatureHelper.getIdFromReference(reference.getHref()))
                .distinct()
                .forEach(id -> targets.add(new GeometryReference("#" + id)));
    }

    private boolean isTarget(GeometryReference reference, Set<String> geometryIds) {
        return reference != null
                && reference.getHref() != null
                && geometryIds.contains(FeatureHelper.getIdFromReference(reference.getHref()));
    }

    private Appearance getOrCreateAppearance(AbstractGML target, Appearance globalAppearance) {
        Map<AbstractGML, AbstractGML> copies = this.copies.computeIfAbsent(target, v -> new IdentityHashMap<>());
        if (copies.get(globalAppearance) instanceof Appearance appearance) {
            return appearance;
        }

        Appearance appearance = copier.shallowCopy(globalAppearance);
        appearance.setId(target instanceof ImplicitGeometry ? FeatureHelper.createId() : null);
        appearance.setSurfaceData(null);
        appearance.setLocalProperties(null);
        copies.put(globalAppearance, appearance);

        List<AbstractAppearanceProperty> appearances;
        if (target instanceof AbstractCityObject cityObject) {
            appearances = cityObject.getAppearances();
        } else if (target instanceof ImplicitGeometry implicitGeometry) {
            appearances = implicitGeometry.getAppearances();
            templateAppearances.computeIfAbsent(implicitGeometry, v -> new ArrayList<>()).add(appearance);
        } else {
            appearances = cityModel.getAppearanceMembers();
        }

        appearances.add(new AbstractAppearanceProperty(appearance));
        if (target != cityModel) {
            count(appearance, counter);
        }

        return appearance;
    }

    private AbstractSurfaceData getOrCreateSurfaceData(AbstractGML target, AbstractSurfaceData globalSurfaceData) {
        Map<AbstractGML, AbstractGML> copies = this.copies.computeIfAbsent(target, v -> new IdentityHashMap<>());
        if (copies.get(globalSurfaceData) instanceof AbstractSurfaceData surfaceData) {
            return surfaceData;
        }

        AbstractSurfaceData surfaceData = copyWithoutTargets(globalSurfaceData);
        copies.put(globalSurfaceData, surfaceData);

        Appearance appearance = getOrCreateAppearance(target, globalSurfaceData.getParent(Appearance.class));
        appearance.getSurfaceData().add(new AbstractSurfaceDataProperty(surfaceData));
        if (target != cityModel) {
            count(surfaceData, counter);
        }

        return surfaceData;
    }

    private AbstractSurfaceData copyWithoutTargets(AbstractSurfaceData source) {
        AbstractSurfaceData surfaceData = copier.shallowCopy(source);
        surfaceData.setId(null);
        surfaceData.setLocalProperties(null);

        if (surfaceData instanceof ParameterizedTexture texture) {
            texture.setTextureParameterizations(null);
        } else if (surfaceData instanceof X3DMaterial material) {
            material.setTargets(null);
        } else if (surfaceData instanceof GeoreferencedTexture texture) {
            texture.setTargets(null);
        }

        return surfaceData;
    }

    private GeometryReference getGeometryReference(TextureAssociationProperty property) {
        return property.getObject() != null && property.getObject().getTarget() != null ?
                property.getObject().getTarget() :
                null;
    }

    private void count(Object object, Map<String, Integer> counter) {
        counter.merge(object.getClass().getSimpleName(), 1, Integer::sum);
    }

    private class AppearanceProcessor extends ObjectWalker {
        private final AbstractFeature feature;
        private final AbstractCityObject topLevelFeature;
        private Set<String> geometryIds;

        AppearanceProcessor(AbstractFeature feature) {
            this.feature = feature;
            topLevelFeature = feature instanceof AbstractCityObject ?
                    (AbstractCityObject) feature :
                    feature.getParent(AbstractCityObject.class);
        }

        @Override
        public void visit(Appearance appearance) {
            for (AbstractSurfaceDataProperty property : appearance.getSurfaceData()) {
                if (property.getObject() == null && property.getHref() != null) {
                    AbstractSurfaceData source = surfaceDataById.get(
                            FeatureHelper.getIdFromReference(property.getHref()));
                    if (source != null) {
                        AbstractSurfaceData surfaceData = copyWithoutTargets(source);
                        addTargets(surfaceData, source, getGeometryIds());
                        property.setInlineObjectIfValid(surfaceData);
                        property.setHref(null);
                        count(surfaceData, counter);
                    }
                }
            }
        }

        @Override
        public void visit(ImplicitGeometry implicitGeometry) {
            AbstractGeometry template = getTemplate(implicitGeometry);
            if (template == null) {
                super.visit(implicitGeometry);
                return;
            }

            if (implicitGeometry.isSetAppearances()) {
                new ArrayList<>(implicitGeometry.getAppearances()).forEach(this::visit);
            }

            if (processedTemplates.add(template.getId())) {
                template.accept(this);
            }

            boolean inline = implicitGeometry.getRelativeGeometry().isSetInlineObject();
            for (Appearance appearance : templateAppearances.getOrDefault(
                    template.getParent(ImplicitGeometry.class), Collections.emptyList())) {
                implicitGeometry.getAppearances().add(inline ?
                        new AbstractAppearanceProperty(appearance) :
                        new AbstractAppearanceProperty("#" + appearance.getId()));
            }
        }

        @Override
        public void visit(AbstractGeometry geometry) {
            if (geometry.getId() != null) {
                List<AbstractSurfaceData> sources = targets.remove(geometry.getId());
                if (sources != null) {
                    for (AbstractSurfaceData source : sources) {
                        AbstractGML target = getTargetObject(geometry);
                        if (target != null) {
                            addTargets(getOrCreateSurfaceData(target, source), source, Set.of(geometry.getId()));
                        }
                    }
                }
            }
        }

        @Override
        public void visit(GeometryProperty<?> property) {
            if (property.isSetInlineObject()) {
                super.visit(property);
            }
        }

        private AbstractGML getTargetObject(AbstractGeometry geometry) {
            ImplicitGeometry implicitGeometry = geometry.getParent(ImplicitGeometry.class);
            if (implicitGeometry != null) {
                return version == CityGMLVersion.v3_0 ? implicitGeometry : cityModel;
            } else if (mode == Mode.TOPLEVEL) {
                return topLevelFeature != null ? topLevelFeature : cityModel;
            } else {
                AbstractCityObject cityObject = geometry.getParent(AbstractCityObject.class);
                return cityObject != null ? cityObject : cityModel;
            }
        }

        private AbstractGeometry getTemplate(ImplicitGeometry implicitGeometry) {
            GeometryProperty<?> property = implicitGeometry.getRelativeGeometry();
            if (templates == null || property == null) {
                return null;
            } else if (property.isSetInlineObject()) {
                return templates.get(property.getObject().getId());
            } else {
                return property.getHref() != null ?
                        templates.get(FeatureHelper.getIdFromReference(property.getHref())) :
                        null;
            }
        }

        private Set<String> getGeometryIds() {
            if (geometryIds == null) {
                GeometryReferenceCollector collector = GeometryReferenceCollector.of(feature);
                geometryIds = new HashSet<>(collector.getGeometryIds());
                if (templates != null) {
                    collector.getReferences().stream()
                            .map(templates::get)
                            .filter(Objects::nonNull)
                            .map(GeometryReferenceCollector::of)
                            .forEach(template -> geometryIds.addAll(template.getGeometryIds()));
                }
            }

            return geometryIds;
        }
    }
}
