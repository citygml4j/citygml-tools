/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.util;

import org.citygml4j.core.model.core.AbstractAppearance;
import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.core.model.core.ImplicitGeometry;
import org.citygml4j.core.visitor.ObjectWalker;
import org.xmlobjects.gml.model.base.AbstractGML;
import org.xmlobjects.gml.model.base.AbstractInlineOrByReferenceProperty;
import org.xmlobjects.gml.model.geometry.AbstractGeometry;

import java.util.*;

public class TemplateAssigner {
    private final Map<String, AbstractGeometry> templates;
    private final Map<String, AbstractAppearance> appearances;
    private final Set<String> assignedTemplates = new HashSet<>();
    private final Set<String> assignedAppearances = new HashSet<>();

    private TemplateAssigner(GlobalObjects globalObjects) {
        templates = globalObjects.getTemplateGeometries();
        appearances = globalObjects.getTemplateAppearances();
    }

    public static TemplateAssigner of(GlobalObjects globalObjects) {
        return new TemplateAssigner(globalObjects);
    }

    public boolean isTemplate(AbstractGeometry geometry) {
        return geometry != null && geometry.getId() != null && templates.containsKey(geometry.getId());
    }

    public List<AbstractGeometry> getUnassignedTemplates() {
        return templates.entrySet().stream()
                .filter(entry -> !assignedTemplates.contains(entry.getKey()))
                .map(Map.Entry::getValue)
                .toList();
    }

    public void resolveReferences(AbstractFeature feature) {
        if (!templates.isEmpty()) {
            feature.accept(new ObjectWalker() {
                @Override
                public void visit(ImplicitGeometry implicitGeometry) {
                    String reference = FeatureHelper.getTemplateReference(implicitGeometry);
                    AbstractGeometry template = reference != null ? templates.get(reference) : null;
                    if (template != null) {
                        implicitGeometry.getRelativeGeometry().setReferencedObjectIfValid(template);
                    }
                }
            });
        }
    }

    public void assign(AbstractFeature feature) {
        Set<ImplicitGeometry> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        feature.accept(new ObjectWalker() {
            @Override
            public void visit(ImplicitGeometry implicitGeometry) {
                if (visited.add(implicitGeometry)) {
                    if (implicitGeometry.getRelativeGeometry() != null) {
                        assign(implicitGeometry.getRelativeGeometry(), templates, assignedTemplates);
                    }

                    if (implicitGeometry.isSetAppearances()) {
                        implicitGeometry.getAppearances().forEach(property ->
                                assign(property, appearances, assignedAppearances));
                    }
                }
            }
        });
    }

    private <T extends AbstractGML> void assign(AbstractInlineOrByReferenceProperty<?> property, Map<String, T> objects, Set<String> assigned) {
        if (property.isSetInlineObject()) {
            String id = ((AbstractGML) property.getObject()).getId();
            if (id != null && !assigned.add(id)) {
                property.setInlineObject(null);
                property.setHref("#" + id);
            }
        } else if (property.getHref() != null) {
            String id = FeatureHelper.getIdFromReference(property.getHref());
            T object = objects.get(id);
            if (object != null && assigned.add(id)) {
                property.setInlineObjectIfValid(object);
                property.setHref(null);
            }
        }
    }
}
