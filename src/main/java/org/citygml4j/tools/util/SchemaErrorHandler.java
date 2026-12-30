/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.util;

import org.citygml4j.tools.logging.Logger;
import org.xml.sax.ErrorHandler;
import org.xml.sax.SAXParseException;

public class SchemaErrorHandler implements ErrorHandler {
    private final Logger log = Logger.getInstance();

    @Override
    public void warning(SAXParseException exception) throws SAXParseException {
        if (exception.getSystemId() == null) {
            throw exception;
        }

        log.warn("Failed to read XML schema referenced by " + exception.getSystemId() + ": " + exception.getMessage());
    }

    @Override
    public void error(SAXParseException exception) throws SAXParseException {
        throw exception;
    }

    @Override
    public void fatalError(SAXParseException exception) throws SAXParseException {
        throw exception;
    }
}
