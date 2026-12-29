/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.util;

import org.citygml4j.core.model.appearance.Appearance;
import org.citygml4j.core.model.cityobjectgroup.CityObjectGroup;
import org.citygml4j.core.model.common.GeometryInfo;
import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.core.model.core.ImplicitGeometryProperty;
import org.citygml4j.tools.ExecutionException;
import org.citygml4j.tools.io.InputFile;
import org.citygml4j.xml.CityGMLContext;
import org.citygml4j.xml.module.citygml.CityGMLModules;
import org.citygml4j.xml.reader.ChunkOptions;
import org.citygml4j.xml.reader.CityGMLInputFactory;
import org.citygml4j.xml.reader.CityGMLReadException;
import org.citygml4j.xml.reader.CityGMLReader;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;

public class GlobalObjectReader {
    private final EnumSet<GlobalObjectType> types;
    private boolean withTemplateAppearances;
    private boolean withGlobalGeometryReferences;
    private Consumer<AbstractFeature> featureProcessor;

    private GlobalObjectReader(EnumSet<GlobalObjectType> types) {
        this.types = types;
    }

    public static GlobalObjectReader defaults() {
        return new GlobalObjectReader(EnumSet.allOf(GlobalObjectType.class));
    }

    public static GlobalObjectReader of(GlobalObjectType... types) {
        return new GlobalObjectReader(EnumSet.copyOf(Arrays.asList(types)));
    }

    public static GlobalObjectReader of(EnumSet<GlobalObjectType> types) {
        return new GlobalObjectReader(types);
    }

    public static GlobalObjectReader onlyAppearances() {
        return new GlobalObjectReader(EnumSet.of(GlobalObjectType.APPEARANCE));
    }

    public static GlobalObjectReader onlyCityObjectGroups() {
        return new GlobalObjectReader(EnumSet.of(GlobalObjectType.CITY_OBJECT_GROUP));
    }

    public static GlobalObjectReader onlyImplicitGeometries() {
        return new GlobalObjectReader(EnumSet.of(GlobalObjectType.IMPLICIT_GEOMETRY));
    }

    public GlobalObjectReader withTemplateAppearances(boolean withTemplateAppearances) {
        this.withTemplateAppearances = withTemplateAppearances;
        return this;
    }

    public GlobalObjectReader withGlobalGeometryReferences(boolean withGlobalGeometryReferences) {
        this.withGlobalGeometryReferences = withGlobalGeometryReferences;
        return this;
    }

    public GlobalObjectReader withFeatureProcessor(Consumer<AbstractFeature> featureProcessor) {
        this.featureProcessor = featureProcessor;
        return this;
    }

    public GlobalObjects read(InputFile file, String encoding, CityGMLContext context) throws ExecutionException {
        try {
            GlobalObjects globalObjects = new GlobalObjects();
            try (CityGMLReader reader = createReader(file, encoding, context)) {
                while (reader.hasNext()) {
                    AbstractFeature feature = reader.next();
                    if (featureProcessor != null) {
                        featureProcessor.accept(feature);
                    }

                    if (withGlobalGeometryReferences) {
                        globalObjects.addGlobalGeometryReferences(feature);
                    }

                    if (feature instanceof Appearance) {
                        if (types.contains(GlobalObjectType.APPEARANCE)) {
                            globalObjects.add((Appearance) feature, reader.getName());
                        }
                    } else if (feature instanceof CityObjectGroup) {
                        if (types.contains(GlobalObjectType.CITY_OBJECT_GROUP)) {
                            globalObjects.add((CityObjectGroup) feature, reader.getName());
                        }
                    } else if (types.contains(GlobalObjectType.IMPLICIT_GEOMETRY)) {
                        GeometryInfo geometryInfo = feature.getGeometryInfo(true);
                        for (int lod : geometryInfo.getLods()) {
                            geometryInfo.getImplicitGeometries(lod).stream()
                                    .filter(ImplicitGeometryProperty::isSetInlineObject)
                                    .map(ImplicitGeometryProperty::getObject)
                                    .forEach(implicitGeometry ->
                                            globalObjects.add(implicitGeometry, lod, withTemplateAppearances));
                        }

                        geometryInfo.getNonLodImplicitGeometries().stream()
                                .filter(ImplicitGeometryProperty::isSetInlineObject)
                                .map(ImplicitGeometryProperty::getObject)
                                .forEach(implicitGeometry ->
                                        globalObjects.add(implicitGeometry, withTemplateAppearances));
                    }
                }
            }

            return globalObjects;
        } catch (CityGMLReadException e) {
            throw new ExecutionException("Failed to read global objects.", e);
        }
    }

    private CityGMLReader createReader(InputFile file, String encoding, CityGMLContext context) throws ExecutionException {
        try {
            CityGMLInputFactory in = context.createCityGMLInputFactory()
                    .withChunking(ChunkOptions.defaults())
                    .withIdCreator(new IdCreator());

            CityGMLReader reader = in.createCityGMLReader(file.getFile(), encoding);
            if (!types.contains(GlobalObjectType.IMPLICIT_GEOMETRY)) {
                Set<String> localNames = new HashSet<>();
                if (types.contains(GlobalObjectType.APPEARANCE)) {
                    localNames.add("Appearance");
                }

                if (types.contains(GlobalObjectType.CITY_OBJECT_GROUP)) {
                    localNames.add("CityObjectGroup");
                }

                return in.createFilteredCityGMLReader(reader, name -> localNames.contains(name.getLocalPart())
                        && CityGMLModules.isCityGMLNamespace(name.getNamespaceURI()));
            } else if (types.size() == 1 && types.contains(GlobalObjectType.IMPLICIT_GEOMETRY)) {
                return in.createFilteredCityGMLReader(reader, name -> !"Appearance".equals(name.getLocalPart())
                        || !CityGMLModules.isCityGMLNamespace(name.getNamespaceURI()));
            }

            return reader;
        } catch (CityGMLReadException e) {
            throw new ExecutionException("Failed to read global objects.", e);
        }
    }
}
