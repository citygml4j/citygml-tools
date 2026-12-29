/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.reproject;

import org.citygml4j.tools.ExecutionException;
import org.geotools.api.referencing.FactoryException;
import org.geotools.api.referencing.crs.CoordinateReferenceSystem;
import org.geotools.api.referencing.crs.SingleCRS;
import org.geotools.api.referencing.crs.VerticalCRS;
import org.geotools.api.referencing.cs.CartesianCS;
import org.geotools.api.referencing.cs.CoordinateSystemAxis;
import org.geotools.api.referencing.datum.VerticalDatumType;
import org.geotools.referencing.CRS;
import org.geotools.referencing.crs.DefaultCompoundCRS;
import si.uom.SI;

import javax.measure.IncommensurableException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class ReferenceSystem {
    public static final Pattern CRS_URL = Pattern.compile("^https?://www.opengis.net/def/crs/(.+?)/(.*?)/(\\d+)$");
    public static final Pattern CRS_URN = Pattern.compile("^urn:ogc:def:crs(?:,crs)?:(.+?):(.*?):(\\d+).*");
    public static final Pattern CRS_SHORT = Pattern.compile("^(?:([^:]+):)?(\\d+)$");
    public static final Pattern CRS_WKT = Pattern.compile("^.+?((CRS)|(CS))\\s*\\[.+", Pattern.DOTALL);
    private static final Pattern COMPOUND_SHORT = Pattern.compile("^(?:([^:]+):)?(\\d+)\\+(\\d+)$");
    private static final Pattern COMPOUND_URL = Pattern.compile("^https?://www.opengis.net/def/crs-compound\\?(.+)$");
    private static final String COMPOUND_URN = "urn:ogc:def:crs,";

    private final List<ReferenceSystem> components = new ArrayList<>();
    private String name;
    private CoordinateReferenceSystem crs;
    private String authority = "EPSG";
    private String version = "0";
    private int code;

    public enum HeightType {
        NONE,
        PHYSICAL,
        ELLIPSOIDAL
    }

    private ReferenceSystem() {
    }

    public static ReferenceSystem of(String name) throws ExecutionException {
        return of(name, false);
    }

    public static ReferenceSystem of(String name, boolean forceLongitudeFirst) throws ExecutionException {
        try {
            if (CRS_WKT.matcher(name).matches()) {
                ReferenceSystem referenceSystem = new ReferenceSystem();
                referenceSystem.setCRS(CRS.parseWKT(name));
                return referenceSystem;
            }

            List<String> names = getComponentNames(name);
            return names.size() > 1 ?
                    ofComponents(names, forceLongitudeFirst) :
                    ofName(names.getFirst(), forceLongitudeFirst);
        } catch (FactoryException | IllegalArgumentException e) {
            throw new ExecutionException("Failed to create CRS from '" + name + "'.", e);
        }
    }

    private static ReferenceSystem ofComponents(List<String> names, boolean forceLongitudeFirst) throws ExecutionException, FactoryException {
        ReferenceSystem referenceSystem = new ReferenceSystem();
        for (String name : names) {
            referenceSystem.components.add(ofName(name, forceLongitudeFirst));
        }

        CoordinateReferenceSystem[] components = referenceSystem.components.stream()
                .map(ReferenceSystem::getCRS)
                .toArray(CoordinateReferenceSystem[]::new);
        String name = referenceSystem.components.stream()
                .map(component -> component.getCRS().getName().getCode())
                .collect(Collectors.joining(" + "));

        referenceSystem.setCRS(new DefaultCompoundCRS(Map.of("name", name), components));
        return referenceSystem;
    }

    private static ReferenceSystem ofName(String name, boolean forceLongitudeFirst) throws ExecutionException, FactoryException {
        ReferenceSystem referenceSystem = new ReferenceSystem();
        referenceSystem.name = name;

        Matcher matcher = CRS_SHORT.matcher(name);
        if (matcher.matches()) {
            referenceSystem.setAuthority(matcher.group(1));
            referenceSystem.setCode(Integer.parseInt(matcher.group(2)));
        } else if (matcher.usePattern(CRS_URL).matches() || matcher.usePattern(CRS_URN).matches()) {
            referenceSystem.setAuthority(matcher.group(1));
            referenceSystem.setVersion(matcher.group(2));
            referenceSystem.setCode(Integer.parseInt(matcher.group(3)));
        }

        if (!forceLongitudeFirst || referenceSystem.getCode() == 0) {
            try {
                referenceSystem.setCRS(CRS.decode(name, forceLongitudeFirst));
            } catch (FactoryException e) {
                //
            }
        }

        if (referenceSystem.getCRS() == null) {
            if (referenceSystem.getCode() > 0) {
                referenceSystem.setCRS(CRS.decode(referenceSystem.toShortNotation(), forceLongitudeFirst));
            } else {
                throw new ExecutionException("Failed to interpret CRS string '" + name + "'.");
            }
        }

        return referenceSystem;
    }

    private static List<String> getComponentNames(String name) {
        List<String> names = new ArrayList<>();
        Matcher matcher = COMPOUND_SHORT.matcher(name);
        if (matcher.matches()) {
            String authority = matcher.group(1) != null ? matcher.group(1) : "EPSG";
            names.add(authority + ":" + matcher.group(2));
            names.add(authority + ":" + matcher.group(3));
        } else if (name.startsWith(COMPOUND_URN)) {
            for (String component : name.substring(COMPOUND_URN.length()).split(",")) {
                names.add("urn:ogc:def:" + component.trim());
            }
        } else if (matcher.usePattern(COMPOUND_URL).matches()) {
            Map<String, String> components = new TreeMap<>();
            for (String parameter : matcher.group(1).split("&")) {
                String[] keyValue = parameter.split("=", 2);
                if (keyValue.length == 2) {
                    components.put(keyValue[0], URLDecoder.decode(keyValue[1], StandardCharsets.UTF_8));
                }
            }

            names.addAll(components.values());
        }

        return !names.isEmpty() ? names : List.of(name);
    }

    public static String normalizeName(String name) {
        String horizontalName = getComponentNames(name).getFirst();
        Matcher matcher = CRS_SHORT.matcher(horizontalName);
        if (matcher.matches()) {
            String authority = matcher.group(1) != null ? matcher.group(1) : "EPSG";
            return authority.toUpperCase(Locale.ROOT) + ":" + matcher.group(2);
        } else if (matcher.usePattern(CRS_URL).matches() || matcher.usePattern(CRS_URN).matches()) {
            return matcher.group(1).toUpperCase(Locale.ROOT) + ":" + matcher.group(3);
        } else {
            return name;
        }
    }

    public CoordinateReferenceSystem getCRS() {
        return crs;
    }

    void setCRS(CoordinateReferenceSystem crs) {
        this.crs = crs;
    }

    public SingleCRS getHorizontalCRS() {
        return CRS.getHorizontalCRS(crs);
    }

    public VerticalCRS getVerticalCRS() {
        return CRS.getVerticalCRS(crs);
    }

    public HeightType getHeightType() {
        VerticalCRS verticalCRS = getVerticalCRS();
        if (verticalCRS != null) {
            return verticalCRS.getDatum().getVerticalDatumType() == VerticalDatumType.ELLIPSOIDAL ?
                    HeightType.ELLIPSOIDAL :
                    HeightType.PHYSICAL;
        } else {
            return crs.getCoordinateSystem().getDimension() > 2 ?
                    HeightType.ELLIPSOIDAL :
                    HeightType.NONE;
        }
    }

    public double getHeightUnit() throws FactoryException {
        VerticalCRS verticalCRS = getVerticalCRS();
        CoordinateSystemAxis axis = verticalCRS != null ?
                verticalCRS.getCoordinateSystem().getAxis(0) :
                crs.getCoordinateSystem().getAxis(2);
        try {
            return axis.getUnit().getConverterToAny(SI.METRE).convert(1.0);
        } catch (IncommensurableException e) {
            throw new FactoryException("The unit of the height axis is not supported.", e);
        }
    }

    public boolean isProjected() {
        SingleCRS horizontalCRS = getHorizontalCRS();
        return horizontalCRS != null && horizontalCRS.getCoordinateSystem() instanceof CartesianCS;
    }

    public String getAuthority() {
        return authority;
    }

    void setAuthority(String authority) {
        this.authority = authority != null && !authority.isEmpty() ? authority : "EPSG";
    }

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version != null && !version.isEmpty() ? version : "0";
    }

    public int getCode() {
        return code;
    }

    public void setCode(int code) {
        this.code = Math.max(code, 0);
    }

    public String getName() {
        if (!components.isEmpty()) {
            return toURN();
        } else {
            return code > 0 ? toURL() : name;
        }
    }

    public String toShortNotation() {
        return authority + ":" + code;
    }

    public String toURL() {
        return "http://www.opengis.net/def/crs/" + (authority.equalsIgnoreCase("CRS") ?
                "OGC/1.3/CRS" + code :
                authority + "/" + version + "/" + code);
    }

    public String toURN() {
        return components.isEmpty() ?
                "urn:ogc:def:crs:" + authority + ":" + (!version.equals("0") ? version : "") + ":" + code :
                "urn:ogc:def:crs," + components.stream()
                        .map(component -> component.toURN().substring("urn:ogc:def:".length()))
                        .collect(Collectors.joining(","));
    }
}
