/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.cityjson;

import org.citygml4j.core.model.cityobjectgroup.CityObjectGroup;
import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.core.model.core.ImplicitGeometry;
import org.citygml4j.core.visitor.ObjectWalker;
import org.citygml4j.tools.util.FeatureHelper;
import org.xmlobjects.gml.model.geometry.AbstractGeometry;

import java.util.ArrayDeque;
import java.util.Queue;
import java.util.function.Consumer;

// ensures that templates without an ID get the same ID each time the input file is read
class TemplateIdAssigner {
    private final Queue<String> ids = new ArrayDeque<>();

    void createIds(AbstractFeature feature) {
        process(feature, template -> {
            String id = FeatureHelper.createId();
            ids.add(id);
            template.setId(id);
        });
    }

    void assignIds(AbstractFeature feature) {
        if (!ids.isEmpty()) {
            process(feature, template -> template.setId(ids.poll()));
        }
    }

    private void process(AbstractFeature feature, Consumer<AbstractGeometry> consumer) {
        if (!(feature instanceof CityObjectGroup)) {
            feature.accept(new ObjectWalker() {
                @Override
                public void visit(ImplicitGeometry implicitGeometry) {
                    if (implicitGeometry.getRelativeGeometry() != null
                            && implicitGeometry.getRelativeGeometry().isSetInlineObject()
                            && implicitGeometry.getRelativeGeometry().getObject().getId() == null) {
                        consumer.accept(implicitGeometry.getRelativeGeometry().getObject());
                    }

                    super.visit(implicitGeometry);
                }
            });
        }
    }
}
