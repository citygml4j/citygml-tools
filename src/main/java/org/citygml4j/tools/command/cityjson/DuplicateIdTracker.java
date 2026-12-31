/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.cityjson;

import org.citygml4j.core.model.core.AbstractCityObject;
import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.core.model.core.AbstractThematicSurface;
import org.citygml4j.core.visitor.ObjectWalker;
import org.citygml4j.tools.logging.Logger;

import java.util.HashSet;
import java.util.Set;

class DuplicateIdTracker extends ObjectWalker {
    private final Logger log = Logger.getInstance();
    private final Set<String> ids = new HashSet<>();
    private final boolean uniquePerFeature;
    private int duplicates;

    DuplicateIdTracker(boolean uniquePerFeature) {
        this.uniquePerFeature = uniquePerFeature;
    }

    void add(AbstractFeature feature) {
        if (uniquePerFeature) {
            ids.clear();
        }

        feature.accept(this);
    }

    void report() {
        if (duplicates > 0) {
            log.warn("Found " + duplicates + " city object(s) with an ID that is already used by another city object. " +
                    "Programs reading the CityJSON file may lose city objects with the same ID.");
        }
    }

    @Override
    public void visit(AbstractCityObject cityObject) {
        if (cityObject.getId() != null && !isSemanticSurface(cityObject) && !ids.add(cityObject.getId())) {
            log.debug("Found duplicate ID '" + cityObject.getId() + "'.");
            duplicates++;
        }

        super.visit(cityObject);
    }

    private boolean isSemanticSurface(AbstractCityObject cityObject) {
        return cityObject instanceof AbstractThematicSurface
                && cityObject.getParent(AbstractFeature.class) instanceof AbstractCityObject;
    }
}
