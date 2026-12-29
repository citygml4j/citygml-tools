/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.cityjson;

import org.citygml4j.core.model.core.AbstractFeature;
import org.citygml4j.core.visitor.ObjectWalker;
import org.citygml4j.tools.logging.Logger;
import org.xmlobjects.gml.model.base.AbstractGML;
import org.xmlobjects.gml.model.base.AbstractReference;
import org.xmlobjects.util.xml.XMLPatterns;

import java.util.regex.Pattern;

class IdConverter {
    private static final Pattern INVALID_CHARACTERS = Pattern.compile("[^-_.\\p{L}0-9]");
    private final Logger log = Logger.getInstance();
    private final boolean fixIds;
    private int invalidIds;

    IdConverter(boolean fixIds) {
        this.fixIds = fixIds;
    }

    void process(AbstractFeature feature) {
        feature.accept(new ObjectWalker() {
            @Override
            public void visit(AbstractGML object) {
                if (object.getId() != null && !isValid(object.getId())) {
                    if (fixIds) {
                        String id = convert(object.getId());
                        log.debug("Replaced ID '" + object.getId() + "' with '" + id + "'.");
                        object.setId(id);
                    } else {
                        log.debug("The ID '" + object.getId() + "' is not valid in CityGML.");
                    }

                    invalidIds++;
                }

                super.visit(object);
            }

            @Override
            public void visit(AbstractReference<?> reference) {
                if (fixIds && reference.getHref() != null && reference.getHref().startsWith("#")) {
                    reference.setHref("#" + convert(reference.getHref().substring(1)));
                }

                super.visit(reference);
            }
        });
    }

    String convert(String id) {
        if (isValid(id)) {
            return id;
        }

        String result = INVALID_CHARACTERS.matcher(id).replaceAll("_");
        return isValid(result) ? result : "ID_" + result;
    }

    void report() {
        if (invalidIds > 0) {
            log.warn(fixIds ?
                    "Fixed " + invalidIds + " ID(s) that are not valid in CityGML." :
                    "Found " + invalidIds + " ID(s) that are not valid in CityGML. Use the --fix-ids option to replace them.");
        }
    }

    private boolean isValid(String id) {
        return XMLPatterns.NCNAME.matcher(id).matches();
    }
}
