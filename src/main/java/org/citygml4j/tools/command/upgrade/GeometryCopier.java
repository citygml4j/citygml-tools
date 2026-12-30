/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.upgrade;

import org.citygml4j.core.model.appearance.*;
import org.citygml4j.core.model.core.AbstractAppearanceProperty;
import org.citygml4j.core.model.core.AbstractCityObject;
import org.citygml4j.core.visitor.ObjectWalker;
import org.citygml4j.tools.util.AppearanceHelper;
import org.citygml4j.tools.util.FeatureHelper;
import org.xmlobjects.copy.*;
import org.xmlobjects.gml.model.GMLObject;
import org.xmlobjects.gml.model.base.AbstractAssociation;
import org.xmlobjects.gml.model.geometry.AbstractGeometry;
import org.xmlobjects.gml.model.geometry.GeometryProperty;
import org.xmlobjects.gml.model.geometry.aggregates.MultiSurface;
import org.xmlobjects.gml.model.geometry.primitives.AbstractSurface;
import org.xmlobjects.gml.model.geometry.primitives.LinearRing;
import org.xmlobjects.gml.util.id.DefaultIdCreator;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class GeometryCopier {
    private static final String ID = "id";
    private final Copier copier = CopierBuilder.newInstance()
            .withCloner(GeometryProperty.class, new GeometryPropertyCloner())
            .withCloner(AbstractGeometry.class, new AbstractGeometryCloner())
            .withCloner(GeometryReference.class, new GeometryReferenceCloner())
            .withCloner(RingReference.class, new RingReferenceCloner())
            .build();

    private AppearanceHelper globalAppearanceHelper;
    private AppearanceHelper localAppearanceHelper;
    private boolean copyAppearance;

    private GeometryCopier() {
    }

    public static GeometryCopier newInstance() {
        return new GeometryCopier();
    }

    public GeometryCopier withGlobalAppearanceHelper(AppearanceHelper globalAppearanceHelper) {
        this.globalAppearanceHelper = globalAppearanceHelper;
        return this;
    }

    public GeometryCopier withLocalAppearanceHelper(AppearanceHelper localAppearanceHelper) {
        this.localAppearanceHelper = localAppearanceHelper;
        return this;
    }

    public GeometryCopier copyAppearance(boolean copyAppearance) {
        this.copyAppearance = copyAppearance;
        return this;
    }

    public CopySession createSession() {
        return copier.createSession();
    }

    public AbstractGeometry copy(AbstractGeometry geometry, GMLObject target, CopySession session) {
        return copy(geometry, getTopLevelObject(target), session);
    }

    public AbstractGeometry copy(AbstractGeometry geometry, CopySession session) {
        return copy(geometry, null, session);
    }

    private AbstractGeometry copy(AbstractGeometry geometry, AbstractCityObject topLevelObject, CopySession session) {
        AbstractGeometry clone = copier.deepCopy(geometry, session);
        if (copyAppearance && topLevelObject != null) {
            clone.accept(new AppearanceCopier(topLevelObject, session));
        }

        return clone;
    }

    private AbstractCityObject getTopLevelObject(GMLObject object) {
        GMLObject parent = object;
        while ((parent = parent.getParent(AbstractCityObject.class)) != null) {
            object = parent;
        }

        return object instanceof AbstractCityObject cityObject ? cityObject : null;
    }

    private class AppearanceCopier extends ObjectWalker {
        private final AbstractCityObject topLevelObject;
        private final CopySession session;

        AppearanceCopier(AbstractCityObject topLevelObject, CopySession session) {
            this.topLevelObject = topLevelObject;
            this.session = session;
        }

        @Override
        public void visit(AbstractSurface surface) {
            process(surface);
            super.visit(surface);
        }

        @Override
        public void visit(MultiSurface multiSurface) {
            process(multiSurface);
            super.visit(multiSurface);
        }

        private void process(AbstractGeometry geometry) {
            if (localAppearanceHelper != null && localAppearanceHelper.hasAppearances()) {
                process(geometry, localAppearanceHelper);
            }

            if (globalAppearanceHelper != null && globalAppearanceHelper.hasAppearances()) {
                process(geometry, globalAppearanceHelper);
            }
        }

        private void process(AbstractGeometry geometry, AppearanceHelper helper) {
            String geometryId = geometry.getLocalProperties().get(ID, String.class);

            List<TextureAssociationProperty> properties = helper.getParameterizedTextures(geometryId);
            if (properties != null) {
                for (TextureAssociationProperty property : properties) {
                    if (!session.hasClone(property)) {
                        ParameterizedTexture texture = getOrCreateSurfaceData(property, ParameterizedTexture.class);
                        TextureAssociationProperty clone = copier.deepCopy(property, session);
                        updateReferences(clone, property, geometry);
                        texture.getTextureParameterizations().add(clone);
                    }
                }
            }

            List<GeometryReference> references = helper.getGeoreferencedTextures(geometryId);
            if (references != null) {
                for (GeometryReference reference : references) {
                    if (!session.hasClone(reference)) {
                        GeoreferencedTexture texture = getOrCreateSurfaceData(reference, GeoreferencedTexture.class);
                        GeometryReference clone = copier.deepCopy(reference, session);
                        updateReference(clone, geometry);
                        texture.getTargets().add(clone);
                    }
                }
            }

            references = helper.getMaterials(geometryId);
            if (references != null) {
                for (GeometryReference reference : references) {
                    if (!session.hasClone(reference)) {
                        X3DMaterial material = getOrCreateSurfaceData(reference, X3DMaterial.class);
                        GeometryReference clone = copier.deepCopy(reference, session);
                        updateReference(clone, geometry);
                        material.getTargets().add(clone);
                    }
                }
            }
        }

        private void updateReference(GeometryReference reference, AbstractGeometry geometry) {
            if (reference != null && !reference.isSetReferencedObject()) {
                reference.setReferencedObjectIfValid(geometry);
                reference.setHref("#" + geometry.getId());
            }
        }

        private void updateReferences(TextureAssociationProperty clone, TextureAssociationProperty source, AbstractGeometry geometry) {
            if (clone.getObject() == null) {
                return;
            }

            updateReference(clone.getObject().getTarget(), geometry);
            if (clone.getObject().getTextureParameterization() != null
                    && clone.getObject().getTextureParameterization().getObject() instanceof TexCoordList target
                    && source.getObject().getTextureParameterization().getObject() instanceof TexCoordList texCoordList) {
                Map<String, LinearRing> rings = null;
                for (int i = 0; i < target.getTextureCoordinates().size(); i++) {
                    RingReference reference = target.getTextureCoordinates().get(i).getRing();
                    RingReference sourceReference = texCoordList.getTextureCoordinates().get(i).getRing();
                    if (reference != null
                            && !reference.isSetReferencedObject()
                            && sourceReference.getHref() != null) {
                        if (rings == null) {
                            rings = getRingsBySourceId(geometry);
                        }

                        LinearRing ring = rings.get(FeatureHelper.getIdFromReference(sourceReference.getHref()));
                        if (ring != null) {
                            reference.setReferencedObjectIfValid(ring);
                            reference.setHref("#" + ring.getId());
                        }
                    }
                }
            }
        }

        private Map<String, LinearRing> getRingsBySourceId(AbstractGeometry geometry) {
            Map<String, LinearRing> rings = new HashMap<>();
            geometry.accept(new ObjectWalker() {
                @Override
                public void visit(LinearRing ring) {
                    String id = ring.getLocalProperties().get(ID, String.class);
                    if (id != null) {
                        rings.put(id, ring);
                    }
                }
            });

            return rings;
        }

        private <T extends AbstractSurfaceData> T getOrCreateSurfaceData(AbstractAssociation<?> association, Class<T> type) {
            T source = association.getParent(type);
            T surfaceData = session.lookupClone(source, type);
            if (surfaceData != null) {
                return surfaceData;
            }

            surfaceData = copier.shallowCopy(source, session);
            surfaceData.setId(null);

            if (surfaceData instanceof ParameterizedTexture texture) {
                texture.setTextureParameterizations(null);
            } else if (surfaceData instanceof X3DMaterial material) {
                material.setTargets(null);
            } else if (surfaceData instanceof GeoreferencedTexture texture) {
                texture.setTargets(null);
            }

            Appearance appearance = getOrCreateAppearance(source.getParent(Appearance.class));
            appearance.getSurfaceData().add(new AbstractSurfaceDataProperty(surfaceData));

            return surfaceData;
        }

        private Appearance getOrCreateAppearance(Appearance source) {
            Appearance appearance = session.lookupClone(source, Appearance.class);
            if (appearance != null) {
                return appearance;
            }

            appearance = copier.shallowCopy(source, session);
            appearance.setId(null);
            appearance.setSurfaceData(null);
            topLevelObject.getAppearances().add(new AbstractAppearanceProperty(appearance));

            return appearance;
        }
    }

    @SuppressWarnings("rawtypes")
    private static class GeometryPropertyCloner extends TypeCloner<GeometryProperty> {
        @Override
        protected void deepCopy(GeometryProperty src, GeometryProperty dest, CopyContext context) {
            if (src.getObject() == null) {
                dest.setHref(src.getHref());
                return;
            }

            AbstractGeometry clone = context.lookupClone(src.getObject(), AbstractGeometry.class);
            if (clone != null) {
                dest.setReferencedObjectIfValid(clone);
                dest.setHref("#" + clone.getId());
            } else {
                clone = context.deepCopy(src.getObject());
                dest.setInlineObjectIfValid(clone);
                dest.setHref(null);
            }
        }
    }

    private static class AbstractGeometryCloner extends TypeCloner<AbstractGeometry> {
        @Override
        protected void deepCopy(AbstractGeometry src, AbstractGeometry dest, CopyContext context) {
            context.deepCopyFields(src, dest);
            dest.getLocalProperties().set(ID, dest.getId());
            dest.setId(DefaultIdCreator.getInstance().createId());
        }
    }

    private static class GeometryReferenceCloner extends TypeCloner<GeometryReference> {
        @Override
        protected void deepCopy(GeometryReference src, GeometryReference dest, CopyContext context) {
            context.deepCopyFields(src, dest);
            dest.setHref(dest.isSetReferencedObject() ?
                    "#" + dest.getReferencedObject().getId() :
                    null);
        }
    }

    private static class RingReferenceCloner extends TypeCloner<RingReference> {
        @Override
        protected void deepCopy(RingReference src, RingReference dest, CopyContext context) {
            context.deepCopyFields(src, dest);
            dest.setHref(dest.isSetReferencedObject() ?
                    "#" + dest.getReferencedObject().getId() :
                    null);
        }
    }
}
