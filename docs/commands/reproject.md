# reproject

The `reproject` command transforms the coordinates of city objects to another coordinate reference system (CRS). It can
also convert heights between different height systems.

## Synopsis

```bash
citygml-tools reproject [OPTIONS] --target-crs=<crs> <file>...
```

## Options

The [global options](../general-usage.md#global-options) are also available.

### Input and output options

| Option                              | Description                                                               | Default value         |
|-------------------------------------|---------------------------------------------------------------------------|-----------------------|
| `<file>...`                         | [Input files](../general-usage.md#input-files), folders or glob patterns. |                       |
| `--input-encoding=<encoding>`       | [Encoding](../general-usage.md#encoding) of input files.                  | From the file         |
| `-o`, `--output=<dir>`              | Store [output files](../general-usage.md#output-files) in this directory. | Folder of input file  |
| `--output-encoding=<encoding>`      | Encoding to use for output files.                                         | `UTF-8`               |
| `--[no-]pretty-print`               | Format and indent output files.                                           | `true`                |
| `-O`, `--overwrite`                 | [Overwrite input files](../general-usage.md#overwriting-input-files).     |                       |
| `-v`, `--citygml-version=<version>` | [CityGML version](#citygml-version) for output: `3.0`, `2.0`, `1.0`.      | Version of input file |

### CRS options

| Option                     | Description                                                                         | Default value               |
|----------------------------|-------------------------------------------------------------------------------------|-----------------------------|
| `-t`, `--target-crs=<crs>` | [CRS](#specifying-a-crs) of the output file. Required.                              |                             |
| `-c`, `--crs-name=<name>`  | [Name](#crs-name-in-the-output-file) of the target CRS to write to the output file. | Derived from the target CRS |
| `-f`, `--force-lon-lat`    | Write longitude before latitude. See [axis order](#axis-order).                     |                             |
| `-s`, `--source-crs=<crs>` | [CRS](#source-crs) of the input file.                                               | From the file               |
| `--swap-axis-order`        | Swap X and Y of the input file. See [axis order](#axis-order).                      |                             |
| `--lenient-transform`      | Allow transformations [without datum shift](#accuracy).                             |                             |

### Height options

Only one of these options can be used. See [heights](#heights).

| Option                     | Description                                                                 | Default value |
|----------------------------|-----------------------------------------------------------------------------|---------------|
| `--keep-height-values`     | Do not transform the heights.                                               |               |
| `--height-offset=<double>` | Add this offset to the heights instead of transforming them.                |               |
| `--height-grid=<file>`     | Convert the heights with this [grid file](#converting-heights-with-a-grid). |               |

## Usage

### Specifying a CRS

The simplest way is the EPSG code. The following command transforms a file to ETRS89 / UTM zone 32N:

```bash
citygml-tools reproject city.gml --target-crs=25832
```

The result is written to `city__reprojected.gml`. These formats are supported:

| Format                                  | Example                                          |
|-----------------------------------------|--------------------------------------------------|
| EPSG code                               | `25832` or `EPSG:25832`                          |
| EPSG codes of a CRS and a height system | `25832+7837`                                     |
| OGC URL                                 | `http://www.opengis.net/def/crs/EPSG/0/25832`    |
| OGC URN                                 | `urn:ogc:def:crs:EPSG::25832`                    |
| OGC URN with a height system            | `urn:ogc:def:crs,crs:EPSG::25832,crs:EPSG::7837` |
| Well-Known Text (WKT)                   | `PROJCS["ETRS89 / UTM zone 32N", ...]`           |

### Source CRS

The CRS is read from the input file. If it is missing, wrong or not understood, specify it with `--source-crs`. This CRS is
then used for all geometries and replaces any CRS in the file.

```bash
citygml-tools reproject city.gml --source-crs=25833 --target-crs=25832
```

### CRS name in the output file

The target CRS is written as OGC URL, or as OGC URN if it has a separate height system. Use `--crs-name` to write another
name, for example if a different program does not understand it:

```bash
citygml-tools reproject city.gml --target-crs=25832 --crs-name=EPSG:25832
```

A name is required if the target CRS is given as WKT without an EPSG code.

### Axis order

The coordinates are written in the axis order defined by the target CRS. For many geographic CRSs such as EPSG:4326, this
is latitude, longitude. Use `--force-lon-lat` if you need longitude first:

```bash
citygml-tools reproject city.gml --target-crs=4326 --force-lon-lat
```

If the coordinates in the input file do not have the axis order of their CRS, use `--swap-axis-order` to correct them
before the transformation.

### Heights

What happens to the heights depends on the source and target CRS:

| Source and target CRS                         | Heights                                                     |
|-----------------------------------------------|-------------------------------------------------------------|
| Both have the same height system.             | Transformed together with the coordinates.                  |
| Only one or none of them has a height system. | Kept, with a warning if it is missing in the source CRS.    |
| They have different height systems.           | The command fails unless you use one of the height options. |

For example, EPSG:25832 has no height system, EPSG:4979 has ellipsoidal heights, and the compound CRS `25832+7837` has
heights above sea level (DHHN2016).

If the difference between two height systems is nearly the same in the area of your data, an offset can be sufficient. The
following command converts from DHHN92 to DHHN2016 with an example offset of 2 cm:

=== "Linux"

    ```bash
    citygml-tools reproject city.gml \
        --source-crs=25832+5783 --target-crs=25832+7837 --height-offset=0.02
    ```

=== "Windows CMD"

    ```bat
    citygml-tools reproject city.gml ^
        --source-crs=25832+5783 --target-crs=25832+7837 --height-offset=0.02
    ```

### Converting heights with a grid

A height grid contains the difference between two height systems for each location. For Germany, the grid
`de_bkg_gcg2016.tif` is included. It converts between DHHN2016 heights (EPSG:7837) and ellipsoidal ETRS89 heights:

=== "Linux"

    ```bash
    citygml-tools reproject city.gml \
        --source-crs=25833+7837 --target-crs=4979 \
        --height-grid=de_bkg_gcg2016.tif
    ```

=== "Windows CMD"

    ```bat
    citygml-tools reproject city.gml ^
        --source-crs=25833+7837 --target-crs=4979 ^
        --height-grid=de_bkg_gcg2016.tif
    ```

`--source-crs` is only required if the CRS in the input file does not contain the height system.

Grids for many other countries are available from [PROJ](https://cdn.proj.org/). Download the GeoTIFF file and specify its
path. The command fails if the grid does not support the two height systems, or if a coordinate is outside the grid.

The included grid GCG2016 is © [BKG](https://www.bkg.bund.de) and licensed under
[CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).

### Accuracy

A warning is logged if the transformation is only accurate to about 1 m or worse. This can happen if the two CRSs are based
on different datums, because grid files for the horizontal position (NTv2) are not supported.

If no information about the datum shift is available at all, the command fails. Use `--lenient-transform` to transform the
coordinates anyway. The result can be shifted by 100 m or more.

### Content that is not transformed

Some content cannot be transformed, for example the orientation of georeferenced textures and point cloud files without a
CRS. A warning is logged for each case.

### CityGML version

The output file uses the CityGML version of the input file unless you specify another version with `--citygml-version`.
CityGML 3.0 does not support LoD4, so LoD4 geometries are skipped with a warning when converting to 3.0. Use the
[`upgrade`](upgrade.md) command to keep them as LoD3.

## Examples

**Longitude, latitude and ellipsoidal heights**

Transform all files in the folder `data` from UTM coordinates and DHHN2016 heights to longitude, latitude and ellipsoidal
heights:

=== "Linux"

    ```bash
    citygml-tools reproject data \
        --source-crs=25832+7837 --target-crs=4979 \
        --height-grid=de_bkg_gcg2016.tif --force-lon-lat --output=lonlat
    ```

=== "Windows CMD"

    ```bat
    citygml-tools reproject data ^
        --source-crs=25832+7837 --target-crs=4979 ^
        --height-grid=de_bkg_gcg2016.tif --force-lon-lat --output=lonlat
    ```

**Files with swapped coordinates**

Transform a file whose CRS is missing and whose coordinates are stored as northing, easting. The target CRS is written
with a short name:

=== "Linux"

    ```bash
    citygml-tools reproject city.gml \
        --source-crs=25832 --swap-axis-order --target-crs=25833 \
        --crs-name=EPSG:25833
    ```

=== "Windows CMD"

    ```bat
    citygml-tools reproject city.gml ^
        --source-crs=25832 --swap-axis-order --target-crs=25833 ^
        --crs-name=EPSG:25833
    ```
