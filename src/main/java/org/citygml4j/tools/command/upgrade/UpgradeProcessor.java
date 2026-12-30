/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.upgrade;

import org.citygml4j.core.model.appearance.Appearance;
import org.citygml4j.core.model.cityobjectgroup.CityObjectGroup;
import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.core.util.reference.DefaultReferenceResolver;
import org.citygml4j.tools.ExecutionException;
import org.citygml4j.tools.io.InputFile;
import org.citygml4j.tools.util.AppearanceHelper;
import org.citygml4j.tools.util.GlobalObjectReader;
import org.citygml4j.tools.util.GlobalObjects;
import org.citygml4j.tools.util.IdCreator;
import org.citygml4j.tools.util.TemplateAssigner;
import org.citygml4j.xml.CityGMLContext;
import org.citygml4j.xml.module.citygml.CityGMLModules;
import org.citygml4j.xml.reader.ChunkOptions;
import org.citygml4j.xml.reader.CityGMLInputFactory;
import org.citygml4j.xml.reader.CityGMLReadException;
import org.citygml4j.xml.reader.CityGMLReader;
import org.xmlobjects.gml.util.reference.ReferenceResolver;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public class UpgradeProcessor {
    private final ReferenceResolver referenceResolver = DefaultReferenceResolver.newInstance();
    private final DeprecatedPropertiesProcessor propertiesProcessor = DeprecatedPropertiesProcessor.newInstance();
    private final GeometryReferenceResolver crossTopLevelResolver = GeometryReferenceResolver.newInstance();
    private final CrossLodReferenceResolver crossLodResolver = CrossLodReferenceResolver.newInstance()
            .withMode(CrossLodReferenceResolver.Mode.REMOVE_LOD4_REFERENCES);

    private boolean resolveGeometryReferences;
    private boolean resolveCrossLodReferences;

    private UpgradeProcessor() {
    }

    public static UpgradeProcessor newInstance() {
        return new UpgradeProcessor();
    }

    public UpgradeProcessor useLod4AsLod3(boolean useLod4AsLod3) {
        propertiesProcessor.useLod4AsLod3(useLod4AsLod3);
        return this;
    }

    public UpgradeProcessor mapLod0RoofEdge(boolean mapLod0RoofEdge) {
        propertiesProcessor.mapLod0RoofEdge(mapLod0RoofEdge);
        return this;
    }

    public UpgradeProcessor mapLod1MultiSurfaces(boolean mapLod1MultiSurfaces) {
        propertiesProcessor.mapLod1MultiSurfaces(mapLod1MultiSurfaces);
        return this;
    }

    public UpgradeProcessor resolveGeometryReferences(boolean resolveGeometryReferences) {
        this.resolveGeometryReferences = resolveGeometryReferences;
        return this;
    }

    public UpgradeProcessor createCityObjectRelations(boolean createCityObjectRelations) {
        crossTopLevelResolver.createCityObjectRelations(createCityObjectRelations);
        return this;
    }

    public UpgradeProcessor resolveCrossLodReferences(boolean resolveCrossLodReferences) {
        this.resolveCrossLodReferences = resolveCrossLodReferences;
        crossLodResolver.withMode(resolveCrossLodReferences ?
                CrossLodReferenceResolver.Mode.RESOLVE :
                CrossLodReferenceResolver.Mode.REMOVE_LOD4_REFERENCES);
        return this;
    }

    public List<Appearance> getGlobalAppearances() {
        return propertiesProcessor.getGlobalAppearances();
    }

    public List<CityObjectGroup> getCityObjectGroups() {
        return propertiesProcessor.getCityObjectGroups();
    }

    public void readGlobalObjects(InputFile file, String encoding, CityGMLContext context) throws ExecutionException {
        AtomicInteger featureId = new AtomicInteger();
        GlobalObjects globalObjects = GlobalObjectReader.defaults()
                .withFeatureProcessor(feature -> {
                    int id = featureId.incrementAndGet();
                    if (resolveGeometryReferences
                            && !(feature instanceof Appearance)
                            && !(feature instanceof CityObjectGroup)) {
                        crossTopLevelResolver.processGeometryReferences(feature, id);
                    }
                })
                .read(file, encoding, context);

        propertiesProcessor.withTemplateAssigner(TemplateAssigner.of(globalObjects));

        if (!globalObjects.getAppearances().isEmpty()) {
            AppearanceHelper appearanceHelper = AppearanceHelper.of(globalObjects.getAppearances());
            propertiesProcessor.withGlobalAppearanceHelper(appearanceHelper);
            crossLodResolver.withGlobalAppearanceHelper(appearanceHelper);
            crossTopLevelResolver.withGlobalAppearanceHelper(appearanceHelper);
        }

        if (!globalObjects.getCityObjectGroups().isEmpty()) {
            propertiesProcessor.withCityObjectGroups(globalObjects.getCityObjectGroups());
        }

        if (resolveGeometryReferences && crossTopLevelResolver.hasReferences()) {
            try (CityGMLReader reader = createCityGMLReader(file, encoding, context)) {
                while (reader.hasNext()) {
                    crossTopLevelResolver.processReferencedGeometries(reader.next());
                }
            } catch (CityGMLReadException e) {
                throw new ExecutionException("Failed to read global objects.", e);
            }
        }
    }

    public boolean upgrade(AbstractFeature feature, int featureId) {
        if (feature instanceof Appearance
                || feature instanceof CityObjectGroup) {
            return false;
        }

        referenceResolver.resolveReferences(feature);

        if (resolveGeometryReferences && crossTopLevelResolver.hasReferences()) {
            crossTopLevelResolver.resolveGeometryReferences(feature, featureId);
        }

        if (resolveCrossLodReferences || !propertiesProcessor.isUseLod4AsLod3()) {
            crossLodResolver.resolveCrossLodReferences(feature);
        }

        return propertiesProcessor.process(feature);
    }

    public void postprocess() {
        propertiesProcessor.postprocess();
    }

    public SkippedGeometryTracker getSkippedGeometryTracker() {
        return propertiesProcessor.getSkippedGeometryTracker();
    }

    public ResultStatistics getResultStatistics() {
        return new ResultStatistics();
    }

    private CityGMLReader createCityGMLReader(InputFile file, String encoding, CityGMLContext context) throws CityGMLReadException {
        CityGMLInputFactory in = context.createCityGMLInputFactory()
                .withChunking(ChunkOptions.defaults())
                .withIdCreator(new IdCreator());

        return in.createFilteredCityGMLReader(in.createCityGMLReader(file.getFile(), encoding),
                name -> !"Appearance".equals(name.getLocalPart())
                        || !CityGMLModules.isCityGMLNamespace(name.getNamespaceURI()));
    }

    public class ResultStatistics {

        public int getResolvedCrossTopLevelReferences() {
            return crossTopLevelResolver.getResolvedReferencesCounter();
        }

        public int getCreatedCityObjectRelations() {
            return crossTopLevelResolver.getCityObjectRelationsCounter();
        }

        public int getResolvedCrossLodReferences() {
            return crossLodResolver.getCounter().getOrDefault(CrossLodReferenceResolver.Mode.RESOLVE, 0);
        }

        public int getRemovedCrossLodReferences() {
            return crossLodResolver.getCounter().getOrDefault(CrossLodReferenceResolver.Mode.REMOVE_LOD4_REFERENCES, 0);
        }
    }
}
