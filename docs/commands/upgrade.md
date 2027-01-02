# upgrade

The `upgrade` command converts CityGML 2.0 and 1.0 files to CityGML 3.0. Other commands can do this with
`--citygml-version=3.0` as well, but only `upgrade` can keep geometries that CityGML 3.0 no longer supports, such as LoD4.

## Synopsis

```bash
citygml-tools upgrade [OPTIONS] <file>...
```

## Options

The [global options](../general-usage.md#global-options) are also available.

### Input and output options

| Option                         | Description                                                               | Default value        |
|--------------------------------|---------------------------------------------------------------------------|----------------------|
| `<file>...`                    | [Input files](../general-usage.md#input-files), folders or glob patterns. |                      |
| `--input-encoding=<encoding>`  | [Encoding](../general-usage.md#encoding) of input files.                  | From the file        |
| `-o`, `--output=<dir>`         | Store [output files](../general-usage.md#output-files) in this directory. | Folder of input file |
| `--output-encoding=<encoding>` | Encoding to use for output files.                                         | `UTF-8`              |
| `--[no-]pretty-print`          | Format and indent output files.                                           | `true`               |
| `-O`, `--overwrite`            | [Overwrite input files](../general-usage.md#overwriting-input-files).     |                      |

### Upgrade options

| Option                       | Description                                                                    | Default value |
|------------------------------|--------------------------------------------------------------------------------|---------------|
| `-l`, `--use-lod4-as-lod3`   | Convert [LoD4](#lod4-geometries) to LoD3.                                      |               |
| `-r`, `--map-lod0-roof-edge` | Convert [LoD0 roof edges](#lod0-and-lod1-surfaces) to roof surfaces.           |               |
| `-s`, `--map-lod1-surface`   | Convert [LoD1 surfaces](#lod0-and-lod1-surfaces) to generic thematic surfaces. |               |

### Reference options

| Option                                | Description                                                                               | Default value |
|---------------------------------------|-------------------------------------------------------------------------------------------|---------------|
| `--[no-]resolve-cross-lod-references` | Resolve [references](#shared-geometries) between the LoDs of a top-level city object.     | `true`        |
| `--[no-]resolve-geometry-references`  | Resolve [references](#shared-geometries) between top-level city objects.                  | `true`        |
| `-a`, `--add-object-relations`        | Add [relations](#shared-geometries) between top-level city objects that share geometries. |               |

## Usage

### Keeping all geometries

By default, geometries that are not supported in CityGML 3.0 are skipped. A warning tells you how many there are, and which
option keeps them. The following command keeps as much as possible:

=== "Linux"

    ```bash
    citygml-tools upgrade city.gml \
        --use-lod4-as-lod3 --map-lod0-roof-edge --map-lod1-surface
    ```

=== "Windows CMD"

    ```bat
    citygml-tools upgrade city.gml ^
        --use-lod4-as-lod3 --map-lod0-roof-edge --map-lod1-surface
    ```

The result is written to `city__v3.gml`.

### LoD4 geometries

With `--use-lod4-as-lod3`, LoD4 geometries are written as LoD3. If a top-level city object has both, its LoD3 geometries
are removed. City objects without LoD4 keep their LoD3.

```bash
citygml-tools upgrade city.gml --use-lod4-as-lod3
```

### LoD0 and LoD1 surfaces

CityGML 3.0 no longer supports the following geometries of buildings and other city objects:

- LoD0 roof edges: `--map-lod0-roof-edge` stores them as LoD0 geometry of a new `RoofSurface`.
- LoD1 geometries that consist of surfaces instead of a solid: `--map-lod1-surface` stores them as LoD1 geometry of a new
  `GenericThematicSurface`.

### City objects without geometry

Nested city objects that lose all their geometries are removed. Top-level city objects are always kept.

### Shared geometries

City objects can refer to geometries that are stored in another top-level city object or belong to another LoD. By
default, the command replaces these references with a copy of the geometry, so that each LoD of a city object is
complete on its own.

With `--add-object-relations`, top-level city objects that shared a geometry are also linked with a `CityObjectRelation`:

```bash
citygml-tools upgrade city.gml --add-object-relations
```

Use `--no-resolve-geometry-references` and `--no-resolve-cross-lod-references` to keep the references.

## Examples

**Upgrading and validating a folder**

Upgrade all files in the folder `data`, keep as many geometries as possible, and then validate the results:

=== "Linux"

    ```bash
    citygml-tools upgrade data \
        --use-lod4-as-lod3 --map-lod0-roof-edge --map-lod1-surface \
        --output=upgraded
    citygml-tools validate upgraded
    ```

=== "Windows CMD"

    ```bat
    citygml-tools upgrade data ^
        --use-lod4-as-lod3 --map-lod0-roof-edge --map-lod1-surface ^
        --output=upgraded
    citygml-tools validate upgraded
    ```

**Keeping references to shared geometries**

Upgrade a file with LoD4 geometries without copying shared geometries:

=== "Linux"

    ```bash
    citygml-tools upgrade city.gml \
        --use-lod4-as-lod3 --no-resolve-geometry-references \
        --no-resolve-cross-lod-references
    ```

=== "Windows CMD"

    ```bat
    citygml-tools upgrade city.gml ^
        --use-lod4-as-lod3 --no-resolve-geometry-references ^
        --no-resolve-cross-lod-references
    ```
