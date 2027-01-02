# from-cityjson

The `from-cityjson` command converts CityJSON files into CityGML. It supports CityJSON 2.0, 1.1 and 1.0, including
CityJSON text sequences (JSON lines).

## Synopsis

```bash
citygml-tools from-cityjson [OPTIONS] <file>...
```

## Options

The [global options](../general-usage.md#global-options) are also available.

### Input and output options

| Option                              | Description                                                       | Default value        |
|-------------------------------------|-------------------------------------------------------------------|----------------------|
| `<file>...`                         | [Input files](#input-and-output-files), folders or glob patterns. |                      |
| `--input-encoding=<encoding>`       | Encoding of input files.                                          | From the file        |
| `-o`, `--output=<dir>`              | Store [output files](#input-and-output-files) in this directory.  | Folder of input file |
| `--output-encoding=<encoding>`      | Encoding to use for output files.                                 | `UTF-8`              |
| `--[no-]pretty-print`               | Format and indent output files.                                   | `true`               |
| `-v`, `--citygml-version=<version>` | CityGML version for output: `3.0`, `2.0`, `1.0`.                  | `3.0`                |

### Conversion options

| Option                     | Description                                                                    | Default value |
|----------------------------|--------------------------------------------------------------------------------|---------------|
| `--crs-name=<name>`        | Name of the [reference system](#reference-system) to write to the output file. | From the file |
| `--fix-ids`                | Replace [IDs](#invalid-ids) that are not valid in CityGML.                     |               |
| `--[no-]map-unknown-types` | Convert [unknown types](#unknown-types) to generic city objects.               | `true`        |

### LoD options

| Option                                | Description                                                     | Default value |
|---------------------------------------|-----------------------------------------------------------------|---------------|
| `-m`, `--lod-mode=<mode>`             | [LoD](#lods) to use if there are several: `maximum`, `minimum`. | `maximum`     |
| `-l`, `--lod-mapping=<lod=x.y>[,...]` | CityJSON LoD to use for a [CityGML LoD](#lods).                 |               |

### Template options

These options cannot be used together. See [template geometries](#template-geometries).

| Option                         | Description                                                      | Default value |
|--------------------------------|------------------------------------------------------------------|---------------|
| `-r`, `--replace-templates`    | Replace template geometries with real coordinates.               |               |
| `-i`, `--implicit-appearances` | Store appearances in the template geometries (CityGML 3.0 only). |               |

## Usage

### Input and output files

If the input is a folder, all `.json`, `.jsonl` and `.cityjson` files in it and its subfolders are converted. The output
files have the same name with the extension `.gml`:

```bash
citygml-tools from-cityjson city.json
citygml-tools from-cityjson data --output=citygml --citygml-version=2.0
```

The command fails if two input files would have the same output file, for example `city.json` and `city.jsonl` in the same
folder.

!!! warning
    Output files that already exist are overwritten without asking.

### Reference system

The reference system is taken from the metadata of the CityJSON file. A warning is logged if it is missing. Use
`--crs-name` to specify it. The coordinates are not transformed.

```bash
citygml-tools from-cityjson city.json --crs-name=EPSG:25832
```

### Invalid IDs

CityJSON allows IDs that are not valid in CityGML, for example IDs with spaces. By default, these IDs are kept and
a warning is logged. The output file is then not valid. Use `--fix-ids` to replace them:

```bash
citygml-tools from-cityjson city.json --fix-ids
```

Characters that are not allowed are replaced with `_`, and the prefix `ID_` is added if required. For example, `1 a`
becomes `ID_1_a`. References to these IDs are updated.

### LoDs

CityJSON supports LoDs such as `2.0` and `2.2`, whereas CityGML only has whole numbers. If a city object has several of
them, the highest one is used, for example `2.2` as LoD2. Use `--lod-mode=minimum` to choose the lowest one.

With `--lod-mapping`, you can choose the LoDs one by one. City objects without this LoD use the one given by `--lod-mode`.

```bash
citygml-tools from-cityjson city.json --lod-mapping=1=1.2,2=2.0
```

The number before the dot must be the same as the CityGML LoD, so `2=1.3` is not allowed.

### Unknown types

City objects of a CityJSON extension are converted to generic city objects unless a matching
[extension](../general-usage.md#extensions) is loaded. Use `--no-map-unknown-types` to skip them.

### Template geometries

Template geometries are used for shapes that occur many times, such as trees. They are converted to implicit geometries of
CityGML. Use `--replace-templates` to create normal geometries instead:

```bash
citygml-tools from-cityjson city.json --citygml-version=2.0 --replace-templates
```

This is recommended for CityGML 2.0 and 1.0 if buildings use template geometries. These versions do not support implicit
geometries for buildings, so they would be missing in the output file.

The appearances of template geometries are stored as global appearances. In CityGML 3.0, use `--implicit-appearances` to
store them in the implicit geometries.

## Examples

**CityGML 2.0 with valid IDs**

Convert all files in the folder `data` to CityGML 2.0. Invalid IDs are replaced, and template geometries are converted to
normal geometries so that buildings do not lose them:

=== "Linux"

    ```bash
    citygml-tools from-cityjson data \
        --citygml-version=2.0 --fix-ids --replace-templates --output=citygml
    ```

=== "Windows CMD"

    ```bat
    citygml-tools from-cityjson data ^
        --citygml-version=2.0 --fix-ids --replace-templates --output=citygml
    ```

**Simple geometries**

Use the lowest LoD if there are several, skip city objects of unknown types, and specify the missing reference system:

=== "Linux"

    ```bash
    citygml-tools from-cityjson city.json \
        --lod-mode=minimum --no-map-unknown-types --crs-name=EPSG:25832
    ```

=== "Windows CMD"

    ```bat
    citygml-tools from-cityjson city.json ^
        --lod-mode=minimum --no-map-unknown-types --crs-name=EPSG:25832
    ```
