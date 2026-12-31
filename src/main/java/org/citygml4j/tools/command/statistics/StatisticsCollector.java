/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.statistics;

import org.citygml4j.core.model.appearance.*;
import org.citygml4j.core.model.core.AbstractGenericAttribute;
import org.citygml4j.core.model.core.ImplicitGeometry;
import org.citygml4j.core.util.CityGMLPatterns;
import org.citygml4j.core.visitor.ObjectWalker;
import org.citygml4j.tools.ExecutionException;
import org.citygml4j.tools.logging.Logger;
import org.citygml4j.tools.util.FeatureHelper;
import org.citygml4j.tools.util.GlobalObjectReader;
import org.citygml4j.tools.util.GlobalObjects;
import org.citygml4j.xml.CityGMLContext;
import org.citygml4j.xml.module.Module;
import org.citygml4j.xml.module.citygml.AppearanceModule;
import org.citygml4j.xml.module.citygml.CityGMLModules;
import org.citygml4j.xml.module.citygml.CoreModule;
import org.xmlobjects.gml.model.base.AbstractReference;
import org.xmlobjects.gml.model.feature.BoundingShape;
import org.xmlobjects.gml.model.geometry.AbstractGeometry;
import org.xmlobjects.gml.model.geometry.Envelope;
import org.xmlobjects.gml.model.geometry.SRSReference;

import javax.xml.XMLConstants;
import javax.xml.namespace.QName;
import java.util.*;
import java.util.function.Consumer;
import java.util.regex.Matcher;

public class StatisticsCollector {
    private final Statistics statistics;
    private final String encoding;
    private final CityGMLContext context;
    private final StatisticsWalker statisticsWalker = new StatisticsWalker();
    private final Deque<FeatureInfo> featureInfos = new ArrayDeque<>();
    private final Deque<SrsInfo> srsInfos = new ArrayDeque<>();
    private final Set<String> geometryIds = new HashSet<>();
    private final Map<String, Envelope> templateEnvelopes = new HashMap<>();
    private final Matcher lodMatcher = CityGMLPatterns.LOD_FROM_PROPERTY_NAME.matcher("");
    private final String DEFAULT_SRS_NAME = "unknown";
    private final String APPEARANCE_PREFIX = "app";

    private boolean computeEnvelope;
    private boolean onlyTopLevelFeatures;
    private boolean generateObjectHierarchy;
    private List<Appearance> globalAppearances;
    private Map<String, AbstractGeometry> templates;

    private StatisticsCollector(Statistics statistics, String encoding, CityGMLContext context) {
        this.statistics = statistics;
        this.encoding = encoding;
        this.context = context;
    }

    public static StatisticsCollector of(Statistics statistics, String encoding, CityGMLContext context) {
        return new StatisticsCollector(statistics, encoding, context);
    }

    public StatisticsCollector computeEnvelope(boolean computeEnvelope) {
        this.computeEnvelope = computeEnvelope;
        return this;
    }

    public StatisticsCollector onlyTopLevelFeatures(boolean onlyTopLevelFeatures) {
        this.onlyTopLevelFeatures = onlyTopLevelFeatures;
        return this;
    }

    public StatisticsCollector generateObjectHierarchy(boolean generateObjectHierarchy) {
        this.generateObjectHierarchy = generateObjectHierarchy;
        return this;
    }

    public StatisticsCollector withGlobalAppearances(List<Appearance> globalAppearances) {
        this.globalAppearances = globalAppearances;
        return this;
    }

    public void collect(QName element, String prefix, boolean isTopLevel, int depth, Statistics statistics) {
        statistics.addVersion(CityGMLModules.getCityGMLVersion(element.getNamespaceURI()));

        Module module = CityGMLModules.getModuleFor(element.getNamespaceURI());
        if (module instanceof CoreModule
                && !statistics.hasObjects(Statistics.ObjectType.FEATURE)
                && "CityModel".equals(element.getLocalPart())) {
            return;
        }

        if (!statistics.hasValidExtent()) {
            computeEnvelope = true;
        }

        if (module != null) {
            prefix = module.getNamespacePrefix();
        } else {
            prefix = XMLConstants.DEFAULT_NS_PREFIX.equals(prefix) ? "ade" : prefix;
        }

        statistics.addModule(prefix, element.getNamespaceURI());
        featureInfos.push(new FeatureInfo(prefix + ":" + element.getLocalPart(), depth));
        if (isTopLevel || !onlyTopLevelFeatures) {
            addObject(element, prefix, statistics::addFeature);

            if (generateObjectHierarchy) {
                List<String> hierarchy = new ArrayList<>();
                featureInfos.descendingIterator()
                        .forEachRemaining(featureInfo -> hierarchy.add(featureInfo.name()));
                statistics.addFeatureHierarchy(hierarchy);
            }
        }
    }

    public void collect(QName element, Appearance appearance, boolean isTopLevel) {
        if (appearance != null) {
            if (isTopLevel) {
                statistics.setHasGlobalAppearances(true);
            }

            statistics.addModule(APPEARANCE_PREFIX, element.getNamespaceURI());
            appearance.accept(statisticsWalker);
        }
    }

    public void collectGlobalAppearances() {
        if (globalAppearances != null) {
            GlobalAppearanceResolver resolver = new GlobalAppearanceResolver();
            for (Appearance globalAppearance : globalAppearances) {
                Appearance appearance = resolver.resolve(globalAppearance);
                if (appearance != null) {
                    QName name = globalAppearance.getLocalProperties().get(GlobalObjects.NAME, QName.class);
                    collect(name, appearance, true);
                }
            }
        }
    }

    public void collect(QName element, AbstractGeometry geometry, QName parent) {
        if (geometry != null) {
            addObjectAndModule(element, getPrefix(element.getNamespaceURI(), "gml"), statistics::addGeometry);
            getLodFromPropertyName(parent);

            if (computeEnvelope) {
                statistics.getExtent(getSrsName(geometry)).include(geometry.computeEnvelope());
            }

            geometry.accept(statisticsWalker);
        }
    }

    public void collect(QName element, ImplicitGeometry implicitGeometry, QName parent) throws ExecutionException {
        if (implicitGeometry != null) {
            addObjectAndModule(element, getPrefix(element.getNamespaceURI(), "core"), statistics::addGeometry);
            getLodFromPropertyName(parent);

            if (computeEnvelope) {
                Envelope templateEnvelope = null;
                String reference = FeatureHelper.getTemplateReference(implicitGeometry);
                if (reference != null) {
                    if (templates == null) {
                        lazyLoadTemplates();
                    }

                    AbstractGeometry template = templates.get(reference);
                    if (template != null) {
                        implicitGeometry.getRelativeGeometry().setReferencedObjectIfValid(template);
                        templateEnvelope = templateEnvelopes.computeIfAbsent(reference, v -> template.computeEnvelope());
                    }
                }

                String srsName = implicitGeometry.getReferencePoint() != null
                        && implicitGeometry.getReferencePoint().getObject() != null ?
                        getSrsName(implicitGeometry.getReferencePoint().getObject()) :
                        getCurrentSrsName();

                statistics.getExtent(srsName).include(computeEnvelope(implicitGeometry, templateEnvelope));
            }

            if (implicitGeometry.isSetAppearances()) {
                statistics.addModule(APPEARANCE_PREFIX, AppearanceModule.v3_0.getNamespaceURI());
            }

            statistics.setHasImplicitGeometries(true);
            implicitGeometry.accept(statisticsWalker);
        }
    }

    private Envelope computeEnvelope(ImplicitGeometry implicitGeometry, Envelope templateEnvelope) {
        return templateEnvelope != null
                && templateEnvelope.isValid()
                && implicitGeometry.getTransformationMatrix() != null
                && implicitGeometry.getReferencePoint() != null
                && implicitGeometry.getReferencePoint().getObject() != null ?
                FeatureHelper.computeEnvelope(templateEnvelope,
                        implicitGeometry.getTransformationMatrix().getValue(),
                        implicitGeometry.getReferencePoint().getObject().toCoordinateList3D()) :
                implicitGeometry.computeEnvelope();
    }

    public void collect(AbstractGenericAttribute<?> genericAttribute) {
        if (genericAttribute != null && !featureInfos.isEmpty()) {
            statistics.addGenericAttribute(featureInfos.peek().name(), genericAttribute);
        }
    }

    public void collect(BoundingShape boundingShape, int depth, boolean isCityModel, Statistics statistics) {
        if (boundingShape != null && boundingShape.isSetEnvelope()) {
            Envelope envelope = boundingShape.getEnvelope();

            if (envelope.getSrsName() != null) {
                srsInfos.push(new SrsInfo(envelope.getSrsName(), depth));
                statistics.addReferenceSystem(envelope.getSrsName());
            }

            if (isCityModel && !computeEnvelope) {
                statistics.getExtent(getSrsName(envelope)).include(envelope);
            }
        }
    }

    public void updateDepth(int depth) {
        if (!featureInfos.isEmpty()
                && featureInfos.peek().depth() == depth + 1) {
            featureInfos.pop();
        }

        if (!srsInfos.isEmpty()
                && srsInfos.peek().depth() == depth + 1) {
            srsInfos.pop();
        }
    }

    private void addObjectAndModule(QName element, String prefix, Consumer<String> consumer) {
        statistics.addModule(prefix, element.getNamespaceURI());
        addObject(element, prefix, consumer);
    }

    private void addObject(QName element, String prefix, Consumer<String> consumer) {
        consumer.accept(prefix + ":" + element.getLocalPart());
    }

    private void getLodFromPropertyName(QName property) {
        if (property != null) {
            lodMatcher.reset(property.getLocalPart());
            if (lodMatcher.matches()) {
                statistics.addLod(Integer.parseInt(lodMatcher.group(1)));
            }
        }
    }

    private String getPrefix(String namespaceURI, String defaultPrefix) {
        Module module = CityGMLModules.getModuleFor(namespaceURI);
        return module != null ? module.getNamespacePrefix() : defaultPrefix;
    }

    private String getCurrentSrsName() {
        if (!srsInfos.isEmpty()) {
            return srsInfos.peek().srsName();
        } else {
            statistics.addReferenceSystem(DEFAULT_SRS_NAME);
            return DEFAULT_SRS_NAME;
        }
    }

    private String getSrsName(SRSReference srsReference) {
        return srsReference != null && srsReference.getSrsName() != null ?
                srsReference.getSrsName() :
                getCurrentSrsName();
    }

    private void lazyLoadTemplates() throws ExecutionException {
        Logger.getInstance().debug("Reading implicit geometries from input file.");
        templates = GlobalObjectReader.onlyImplicitGeometries()
                .read(statistics.getFile(), encoding, context)
                .getTemplateGeometries();
    }

    private record FeatureInfo(String name, int depth) {
    }

    private record SrsInfo(String srsName, int depth) {
    }

    private class StatisticsWalker extends ObjectWalker {
        @Override
        public void visit(AbstractGeometry geometry) {
            statistics.addReferenceSystem(geometry.getSrsName());
            if (globalAppearances != null && geometry.getId() != null) {
                geometryIds.add(geometry.getId());
            }

            super.visit(geometry);
        }

        @Override
        public void visit(Appearance appearance) {
            statistics.addAppearance(APPEARANCE_PREFIX + ":" + appearance.getClass().getSimpleName());
            statistics.addTheme(appearance.getTheme());
            super.visit(appearance);
        }

        @Override
        public void visit(AbstractSurfaceData surfaceData) {
            statistics.addAppearance(APPEARANCE_PREFIX + ":" + surfaceData.getClass().getSimpleName());
        }

        @Override
        public void visit(AbstractTexture texture) {
            statistics.setHasTextures(true);
            super.visit(texture);
        }

        @Override
        public void visit(X3DMaterial x3dMaterial) {
            statistics.setHasMaterials(true);
            super.visit(x3dMaterial);
        }
    }

    private class GlobalAppearanceResolver extends ObjectWalker {
        private final Set<AbstractSurfaceData> surfaceData = Collections.newSetFromMap(new IdentityHashMap<>());

        public Appearance resolve(Appearance globalAppearance) {
            surfaceData.clear();
            globalAppearance.accept(this);
            if (surfaceData.isEmpty()) {
                return null;
            }

            Appearance appearance = new Appearance();
            appearance.setTheme(globalAppearance.getTheme());
            surfaceData.stream()
                    .map(AbstractSurfaceDataProperty::new)
                    .forEach(appearance.getSurfaceData()::add);

            return appearance;
        }

        @Override
        public void visit(AbstractReference<?> reference) {
            if (reference.getHref() != null
                    && geometryIds.contains(FeatureHelper.getIdFromReference(reference.getHref()))) {
                AbstractSurfaceData surfaceData = reference.getParent(AbstractSurfaceData.class);
                if (surfaceData != null) {
                    this.surfaceData.add(surfaceData);
                }
            }
        }
    }
}
