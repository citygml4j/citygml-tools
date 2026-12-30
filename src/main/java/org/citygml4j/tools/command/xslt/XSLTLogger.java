/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.xslt;

import net.sf.saxon.lib.Logger;
import org.citygml4j.tools.logging.LogLevel;

import javax.xml.transform.ErrorListener;
import javax.xml.transform.TransformerException;
import javax.xml.transform.stream.StreamResult;
import java.io.StringWriter;

class XSLTLogger extends Logger implements ErrorListener {
    private final org.citygml4j.tools.logging.Logger log = org.citygml4j.tools.logging.Logger.getInstance();

    @Override
    public void println(String message, int severity) {
        log.log(switch (severity) {
            case Logger.INFO -> LogLevel.INFO;
            case Logger.WARNING -> LogLevel.WARN;
            default -> LogLevel.DEBUG;
        }, message);
    }

    @Override
    public StreamResult asStreamResult() {
        return new StreamResult(new StringWriter() {
            @Override
            public void close() {
                println(toString(), Logger.INFO);
            }
        });
    }

    @Override
    public void warning(TransformerException e) {
        log.warn(e.getMessageAndLocation());
    }

    @Override
    public void error(TransformerException e) {
        log.error(e.getMessageAndLocation());
    }

    @Override
    public void fatalError(TransformerException e) {
        log.error(e.getMessageAndLocation());
    }
}
