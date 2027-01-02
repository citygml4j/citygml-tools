# to-cityjson

The `to-cityjson` command converts CityGML files into CityJSON 2.0, 1.1 or 1.0. The output can also be written as CityJSON
text sequence (JSON lines).

## Synopsis

```bash
citygml-tools to-cityjson [OPTIONS] <file>...
```

## Options

The [global options](../general-usage.md#global-options) are also available.

### Input and output options

| Option                               | Description                                                               | Default value        |
|--------------------------------------|---------------------------------------------------------------------------|----------------------|
| `<file>...`                          | [Input files](../general-usage.md#input-files), folders or glob patterns. |                      |
| `--input-encoding=<encoding>`        | [Encoding](../general-usage.md#encoding) of input files.                  | From the file        |
| `-o`, `--output=<dir>`               | Store [output files](#output-files) in this directory.                    | Folder of input file |
| `--output-encoding=<encoding>`       | Encoding to use for output files: `UTF-8`, `UTF-16`, `UTF-32`.            | `UTF-8`              |
| `-v`, `--cityjson-version=<version>` | CityJSON version for output: `2.0`, `1.1`, `1.0`.                         | `2.0`                |
| `-l`, `--json-lines`                 | Write a [CityJSON text sequence](#json-lines).                            |                      |
| `--pretty-print`                     | Format and indent output files.                                           |                      |
| `--html-safe`                        | Write JSON that can be embedded into HTML.                                |                      |

### Metadata options

| Option                   | Description                                             | Default value |
|--------------------------|---------------------------------------------------------|---------------|
| `-e`, `--epsg=<code>`    | EPSG code of the [reference system](#reference-system). | From the file |
| `-c`, `--compute-extent` | Compute the extent of the city model.                   |               |

### Precision options

See [precision of coordinates](#precision-of-coordinates).

| Option                                | Description                                    | Default value                |
|---------------------------------------|------------------------------------------------|------------------------------|
| `--vertex-precision=<digits>`         | Decimal places of coordinates.                 | `3`                          |
| `--height-precision=<digits>`         | Decimal places of heights.                     | Same as `--vertex-precision` |
| `--template-precision=<digits>`       | Decimal places of template geometries.         | `3`                          |
| `--texture-vertex-precision=<digits>` | Decimal places of texture coordinates.         | `7`                          |
| `-t`, `--transform-coordinates`       | Store coordinates as integers in CityJSON 1.0. |                              |

### Conversion options

| Option                          | Description                                                                | Default value |
|---------------------------------|----------------------------------------------------------------------------|---------------|
| `-r`, `--replace-templates`     | Replace [implicit geometries](#implicit-geometries) with real coordinates. |               |
| `--[no-]material-defaults`      | Write the CityGML default values of [materials](#appearances).             | `true`        |
| `--fallback-theme=<theme>`      | Theme for [appearances](#appearances) without a theme.                     | `unnamed`     |
| `--add-generic-attribute-types` | Store the data types of [generic attributes](#generic-attributes).         |               |

## Usage

### Output files

The output files have the same name as the input files with the extension `.json`:

```bash
citygml-tools to-cityjson city.gml
citygml-tools to-cityjson data --output=cityjson --cityjson-version=1.1
```

!!! warning
    Output files that already exist are overwritten without asking.

### JSON lines

With `--json-lines`, each top-level city object is written to a separate line. Other programs can then read the file
object by object, which is useful for large files. The extension is `.jsonl`.

```bash
citygml-tools to-cityjson city.gml --json-lines
```

This requires CityJSON 1.1 or later and cannot be combined with `--pretty-print`.

### Reference system

CityJSON identifies the reference system by its EPSG code, which is taken from the CityGML file. A warning is logged if
that is not possible. Use `--epsg` to specify the code. The coordinates are not transformed.

```bash
citygml-tools to-cityjson city.gml --epsg=25832
```

### Precision of coordinates

Coordinates are rounded to 3 decimal places. This is one millimeter if the unit is meters, but much too coarse if it is
degrees. Use a higher precision for geographic reference systems, and set the precision of the heights separately:

```bash
citygml-tools to-cityjson city.gml --vertex-precision=9 --height-precision=3
```

The maximum is `11`. CityJSON 1.1 and later always store coordinates as integers. For CityJSON 1.0, this is optional and
makes the files smaller. Use `--transform-coordinates` to enable it.

### LoD4 geometries

CityJSON does not support LoD4, so LoD4 geometries are written as LoD3. If a city object already has LoD3 geometries, these
are kept and the LoD4 geometries are skipped with a warning. To choose the LoD yourself, use
[`filter-lods`](filter-lods.md) first.

### Duplicate IDs

The IDs of city objects must be unique in a CityJSON file. If the CityGML file uses an ID more than once, a warning is
logged. The IDs are not changed, so programs that read the CityJSON file may lose city objects with the same ID. Correct
the IDs in the CityGML file first. With `--json-lines`, IDs only have to be unique within the same top-level city object.

### Implicit geometries

Implicit geometries are used for shapes that occur many times, such as trees. They are written as template geometries of
CityJSON. Use `--replace-templates` if a program does not support them:

```bash
citygml-tools to-cityjson city.gml --replace-templates
```

Shapes that are stored in external files are skipped with a warning.

### Shared geometries

References to geometries of other top-level city objects are not possible in CityJSON. These geometries are skipped with a
warning.

### Appearances

CityJSON requires a theme for each appearance. Appearances without a theme get the name `unnamed`, which can be changed
with `--fallback-theme`.

If a material does not define a property such as its transparency, the default value of CityGML is written. Use
`--no-material-defaults` to omit it.

```bash
citygml-tools to-cityjson city.gml --fallback-theme=visual --no-material-defaults
```

### Generic attributes

CityJSON does not distinguish all data types of generic attributes. With `--add-generic-attribute-types`, the original types
are stored as additional property in the file. This is not possible with `--json-lines`.

## Examples

**Many files without template geometries**

Convert all files in the folder `data` to CityJSON text sequences with an extent, for a program that does not support
template geometries:

=== "Linux"

    ```bash
    citygml-tools to-cityjson data \
        --json-lines --compute-extent --replace-templates --output=cityjson
    ```

=== "Windows CMD"

    ```bat
    citygml-tools to-cityjson data ^
        --json-lines --compute-extent --replace-templates --output=cityjson
    ```

**Longitude and latitude**

Transform a file to longitude, latitude and ellipsoidal heights with [`reproject`](reproject.md), and then convert it with
a suitable precision:

=== "Linux"

    ```bash
    citygml-tools reproject city.gml \
        --source-crs=25832+7837 --target-crs=4979 \
        --height-grid=de_bkg_gcg2016.tif --force-lon-lat --output=lonlat
    citygml-tools to-cityjson lonlat --vertex-precision=9 --height-precision=3
    ```

=== "Windows CMD"

    ```bat
    citygml-tools reproject city.gml ^
        --source-crs=25832+7837 --target-crs=4979 ^
        --height-grid=de_bkg_gcg2016.tif --force-lon-lat --output=lonlat
    citygml-tools to-cityjson lonlat --vertex-precision=9 --height-precision=3
    ```

**Small CityJSON 1.0 files**

Write a compact file for a program that only supports CityJSON 1.0:

=== "Linux"

    ```bash
    citygml-tools to-cityjson city.gml \
        --cityjson-version=1.0 --transform-coordinates --no-material-defaults
    ```

=== "Windows CMD"

    ```bat
    citygml-tools to-cityjson city.gml ^
        --cityjson-version=1.0 --transform-coordinates --no-material-defaults
    ```
