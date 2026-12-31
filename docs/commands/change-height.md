# change-height

The `change-height` command moves city objects up or down. The heights can be changed by a fixed offset, or each city
object can be placed at a given height.

## Synopsis

```bash
citygml-tools change-height [OPTIONS] --offset=<double> <file>...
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

### Height options

| Option                    | Description                                                                              | Default value |
|---------------------------|------------------------------------------------------------------------------------------|---------------|
| `-z`, `--offset=<double>` | Offset or new height, depending on the mode. Required.                                   |               |
| `-m`, `--mode=<mode>`     | Height mode: [`relative`](#adding-an-offset), [`absolute`](#setting-an-absolute-height). | `relative`    |

## Usage

### Adding an offset

By default, the offset is added to all heights. Use a negative offset to move the city objects down:

```bash
citygml-tools change-height city.gml --offset=-5.5
```

The result is written to `city__changed_height.gml`. The offset has the same unit as the heights in the input file.

### Setting an absolute height

With `--mode=absolute`, each top-level city object is moved so that its lowest point is at the given height. The following
command places all city objects at height 0:

```bash
citygml-tools change-height city.gml --offset=0 --mode=absolute
```

The lowest point is taken from all geometries of the city object, including its parts and all LoDs.

### What is changed

The command changes the 3D geometries, the extents and the elevation values of the city objects. 2D geometries are kept.

A warning is logged if the file contains heights that cannot be changed. This affects, for example, terrain stored as
raster and external point cloud files. The reference system is not changed either. To convert heights to another height
system, use [`reproject`](reproject.md#heights).

### Shared geometries

In absolute mode, geometries that are shared by several top-level city objects cannot be moved to fit all of them. A
warning is logged in this case.

### CityGML version

The output file uses the CityGML version of the input file unless you specify another version with `--citygml-version`.
CityGML 3.0 does not support LoD4, so LoD4 geometries are skipped with a warning when converting to 3.0. Use the
[`upgrade`](upgrade.md) command to keep them as LoD3.
