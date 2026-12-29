/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.subset;

import org.citygml4j.tools.option.Option;
import org.citygml4j.xml.CityGMLContext;
import org.citygml4j.xml.module.Module;
import org.citygml4j.xml.module.citygml.CityGMLModules;
import picocli.CommandLine;

import javax.xml.namespace.QName;
import java.util.*;
import java.util.stream.Collectors;

public class TypeNameOptions implements Option {
    @CommandLine.Option(names = {"-t", "--type-name"}, split = ",", paramLabel = "<[prefix:]name>", required = true,
            description = "Names of the top-level city objects to process.")
    private String[] typeNames;

    @CommandLine.Option(names = "--namespace", split = ",", paramLabel = "<prefix=name>",
            description = "Prefix-to-namespace mappings.")
    private Map<String, String> namespaces;

    public Set<QName> getTypeNames(CityGMLContext context) {
        Set<QName> names = new HashSet<>();
        if (typeNames != null) {
            Map<String, List<String>> defaultNamespaces = getDefaultNamespaces();
            for (String typeName : typeNames) {
                names.addAll(getTypeNames(typeName, defaultNamespaces, context));
            }
        }

        return names;
    }

    public List<String> getUnknownTypeNames(CityGMLContext context) {
        if (typeNames == null) {
            return List.of();
        }

        Map<String, List<String>> defaultNamespaces = getDefaultNamespaces();
        return Arrays.stream(typeNames)
                .filter(typeName -> getTypeNames(typeName, defaultNamespaces, context).isEmpty())
                .toList();
    }

    private Set<QName> getTypeNames(String typeName, Map<String, List<String>> defaultNamespaces, CityGMLContext context) {
        String[] parts = typeName.split(":");
        String localName = parts[parts.length - 1];
        Collection<String> candidates;
        if (parts.length == 2) {
            String namespace = namespaces != null ? namespaces.get(parts[0]) : null;
            candidates = namespace != null ?
                    List.of(namespace) :
                    defaultNamespaces.getOrDefault(parts[0], List.of());
        } else {
            candidates = defaultNamespaces.values().stream()
                    .flatMap(Collection::stream)
                    .toList();
        }

        return candidates.stream()
                .filter(namespace -> context.getXMLObjects().getBuilder(namespace, localName) != null)
                .map(namespace -> new QName(namespace, localName))
                .collect(Collectors.toSet());
    }

    private Map<String, List<String>> getDefaultNamespaces() {
        Map<String, List<String>> namespaces = new HashMap<>();
        for (CityGMLModules context : CityGMLModules.all()) {
            for (Module module : context.getModules()) {
                namespaces.computeIfAbsent(module.getNamespacePrefix(), v -> new ArrayList<>())
                        .add(module.getNamespaceURI());
            }
        }

        return namespaces;
    }

    @Override
    public void preprocess(CommandLine commandLine) throws Exception {
        if (typeNames != null) {
            for (String typeName : typeNames) {
                String[] parts = typeName.split(":");
                if (parts.length == 0 || parts.length > 2) {
                    throw new CommandLine.ParameterException(commandLine,
                            "A type name must be in [PREFIX:]NAME format but was '" + typeName + "'");
                }
            }
        }
    }
}
