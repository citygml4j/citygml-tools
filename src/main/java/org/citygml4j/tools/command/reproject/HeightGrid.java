/*
 * SPDX-License-Identifier: Apache-2.0
 * Copyright Claus Nagel <claus.nagel@gmail.com>
 */

package org.citygml4j.tools.command.reproject;

import org.apache.commons.imaging.FormatCompliance;
import org.apache.commons.imaging.bytesource.ByteSource;
import org.apache.commons.imaging.formats.tiff.TiffDirectory;
import org.apache.commons.imaging.formats.tiff.TiffField;
import org.apache.commons.imaging.formats.tiff.AbstractTiffRasterData;
import org.apache.commons.imaging.formats.tiff.TiffReader;
import org.citygml4j.tools.ExecutionException;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

class HeightGrid {
    private static final int MODEL_PIXEL_SCALE = 33550;
    private static final int MODEL_TIEPOINT = 33922;
    private static final int GEO_KEY_DIRECTORY = 34735;
    private static final int GDAL_METADATA = 42112;
    private static final int GDAL_NODATA = 42113;
    private static final int KEY_MODEL_TYPE = 1024;
    private static final int KEY_RASTER_TYPE = 1025;
    private static final int KEY_GEOGRAPHIC_TYPE = 2048;
    private static final int MODEL_TYPE_GEOGRAPHIC = 2;
    private static final int RASTER_PIXEL_IS_POINT = 2;
    private static final Pattern METADATA_ITEM = Pattern.compile("<Item\\s+name=\"([^\"]*)\"([^>]*)>([^<]*)</Item>");

    private final Path file;
    private final Type type;
    private final int sourceCode;
    private final int targetCode;
    private final int geographicCode;
    private final List<Tile> tiles;

    enum Type {
        GEOID,
        VERTICAL
    }

    private HeightGrid(Path file, Type type, int sourceCode, int targetCode, int geographicCode, List<Tile> tiles) {
        this.file = file;
        this.type = type;
        this.sourceCode = sourceCode;
        this.targetCode = targetCode;
        this.geographicCode = geographicCode;
        this.tiles = tiles;
    }

    static HeightGrid read(Path file) throws ExecutionException {
        try {
            List<TiffDirectory> directories = new TiffReader(false)
                    .readDirectories(ByteSource.file(file.toFile()), true, FormatCompliance.getDefault())
                    .directories;
            if (directories.isEmpty()) {
                throw new IOException("The file does not contain a grid.");
            }

            List<Tile> tiles = new ArrayList<>();
            for (TiffDirectory directory : directories) {
                tiles.add(Tile.of(directory));
            }

            tiles.sort(Comparator.comparingDouble(tile -> tile.dx * tile.dy));
            Map<String, String> metadata = getMetadata(directories.getFirst());
            return new HeightGrid(file, getType(metadata.get("TYPE")),
                    getCode(metadata.get("source_crs_epsg_code")),
                    getCode(metadata.get("target_crs_epsg_code")),
                    getGeoKeys(directories.getFirst()).getOrDefault(KEY_GEOGRAPHIC_TYPE, 0),
                    tiles);
        } catch (IOException | IllegalArgumentException e) {
            throw new ExecutionException("Failed to read height grid " + file + ".", e);
        }
    }

    Path getFile() {
        return file;
    }

    Type getType() {
        return type;
    }

    int getSourceCode() {
        return sourceCode;
    }

    int getTargetCode() {
        return targetCode;
    }

    int getGeographicCode() {
        return geographicCode;
    }

    double getValue(double longitude, double latitude) {
        for (Tile tile : tiles) {
            for (int offset : new int[]{0, 360, -360}) {
                double value = tile.getValue(longitude + offset, latitude);
                if (!Double.isNaN(value)) {
                    return value;
                }
            }
        }

        return Double.NaN;
    }

    private static Type getType(String type) throws IOException {
        return switch (type) {
            case null -> Type.GEOID;
            case "GEOID", "VERTICAL_OFFSET_GEOGRAPHIC_TO_VERTICAL" -> Type.GEOID;
            case "VERTICAL_OFFSET_VERTICAL_TO_VERTICAL" -> Type.VERTICAL;
            default -> throw new IOException("The grid type " + type + " is not supported.");
        };
    }

    private static int getCode(String code) {
        return code != null && code.matches("\\d{1,9}") ? Integer.parseInt(code) : 0;
    }

    private static TiffField getField(TiffDirectory directory, int tag) {
        return directory.getDirectoryEntries().stream()
                .filter(field -> field.getTag() == tag)
                .findFirst().orElse(null);
    }

    private static double[] getDoubles(TiffDirectory directory, int tag, int length) throws IOException {
        TiffField field = getField(directory, tag);
        double[] values = field != null ? field.getDoubleArrayValue() : new double[0];
        if (values.length < length) {
            throw new IOException("The file is not a GeoTIFF grid.");
        }

        return values;
    }

    private static String getString(TiffDirectory directory, int tag) throws IOException {
        TiffField field = getField(directory, tag);
        return field != null ? field.getStringValue() : "";
    }

    private static Map<Integer, Integer> getGeoKeys(TiffDirectory directory) throws IOException {
        Map<Integer, Integer> geoKeys = new HashMap<>();
        TiffField field = getField(directory, GEO_KEY_DIRECTORY);
        if (field != null) {
            int[] values = field.getIntArrayValue();
            for (int i = 4; i + 3 < values.length; i += 4) {
                if (values[i + 1] == 0) {
                    geoKeys.put(values[i], values[i + 3]);
                }
            }
        }

        return geoKeys;
    }

    private static Map<String, String> getMetadata(TiffDirectory directory) throws IOException {
        Map<String, String> metadata = new HashMap<>();
        Matcher matcher = METADATA_ITEM.matcher(getString(directory, GDAL_METADATA));
        while (matcher.find()) {
            String attributes = matcher.group(2);
            if (!attributes.contains("sample=") || attributes.contains("sample=\"0\"")) {
                metadata.put(matcher.group(1), matcher.group(3).trim());
                if (attributes.contains("role=\"scale\"")) {
                    metadata.put("scale", matcher.group(3).trim());
                } else if (attributes.contains("role=\"offset\"")) {
                    metadata.put("offset", matcher.group(3).trim());
                }
            }
        }

        return metadata;
    }

    private record Tile(AbstractTiffRasterData data, double west, double north, double dx, double dy, double scale,
                        double offset, double noData) {

        static Tile of(TiffDirectory directory) throws IOException {
            double[] pixelScale = getDoubles(directory, MODEL_PIXEL_SCALE, 2);
            double[] tiePoint = getDoubles(directory, MODEL_TIEPOINT, 6);
            Map<Integer, Integer> geoKeys = getGeoKeys(directory);
            if (geoKeys.getOrDefault(KEY_MODEL_TYPE, 0) != MODEL_TYPE_GEOGRAPHIC) {
                throw new IOException("The grid does not use a geographic CRS.");
            }

            double shift = geoKeys.getOrDefault(KEY_RASTER_TYPE, 1) == RASTER_PIXEL_IS_POINT ? 0 : 0.5;
            Map<String, String> metadata = getMetadata(directory);
            double unit = getUnit(metadata.get("UNITTYPE"));
            String noData = getString(directory, GDAL_NODATA).trim();
            AbstractTiffRasterData data = directory.getRasterData(null);
            if (data.getWidth() < 2 || data.getHeight() < 2) {
                throw new IOException("The grid is too small.");
            }

            return new Tile(data,
                    tiePoint[3] + (shift - tiePoint[0]) * pixelScale[0],
                    tiePoint[4] - (shift - tiePoint[1]) * pixelScale[1],
                    pixelScale[0],
                    pixelScale[1],
                    Double.parseDouble(metadata.getOrDefault("scale", "1")) * unit,
                    Double.parseDouble(metadata.getOrDefault("offset", "0")) * unit,
                    noData.isEmpty() ? Double.NaN : Double.parseDouble(noData));
        }

        private static double getUnit(String unit) throws IOException {
            return switch (unit) {
                case null -> 1;
                case "metre", "meter", "m" -> 1;
                case "US survey foot" -> 1200.0 / 3937.0;
                default -> throw new IOException("The unit " + unit + " of the grid is not supported.");
            };
        }

        double getValue(double longitude, double latitude) {
            int width = data.getWidth();
            int height = data.getHeight();
            boolean wraps = Math.abs(width * dx - 360) < dx / 2;

            double x = (longitude - west) / dx;
            double y = (north - latitude) / dy;
            if (!(x >= 0 && y >= 0 && x <= (wraps ? width : width - 1) && y <= height - 1)) {
                return Double.NaN;
            }

            int column = Math.min((int) x, wraps ? width - 1 : width - 2);
            int row = Math.min((int) y, height - 2);
            int nextColumn = (column + 1) % width;
            double tx = x - column;
            double ty = y - row;

            return ((getValue(column, row) * (1 - tx) + getValue(nextColumn, row) * tx) * (1 - ty)
                    + (getValue(column, row + 1) * (1 - tx) + getValue(nextColumn, row + 1) * tx) * ty)
                    * scale + offset;
        }

        private double getValue(int column, int row) {
            double value = data.getValue(column, row);
            return value == noData ? Double.NaN : value;
        }
    }
}
