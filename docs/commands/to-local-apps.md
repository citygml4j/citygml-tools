# to-local-apps

The `to-local-apps` command converts global appearances into local ones. A global appearance is stored in the city model
and can refer to the surfaces of all city objects. A local appearance is stored in the city object whose surfaces it
describes. Local appearances are easier to process because each city object contains all of its data.

## Synopsis

```bash
citygml-tools to-local-apps [OPTIONS] <file>...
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

### Appearance options

| Option                          | Description                                                                             | Default value |
|---------------------------------|-----------------------------------------------------------------------------------------|---------------|
| `-t`, `--target-object=<level>` | [City object](#choosing-the-city-object) that gets the appearance: `toplevel`, `child`. | `toplevel`    |

## Usage

### Converting appearances

A global appearance used by several city objects is split. Each city object gets the textures and materials of its own
surfaces.

```bash
citygml-tools to-local-apps city.gml
```

The result is written to `city__local_apps.gml`. Files without global appearances are written without this change.

### Choosing the city object

By default, the appearances are stored in the top-level city object, for example the building. With `child`, they are
stored in the nested city object that contains the surface, for example the wall surface:

```bash
citygml-tools to-local-apps city.gml --target-object=child
```

### Remaining global appearances

Some global appearances cannot be converted:

- Textures and materials that do not refer to any surface remain global.
- Appearances of implicit geometries, such as tree models used many times, remain global in CityGML 2.0 and 1.0. In CityGML
  3.0, they are stored in the implicit geometry.
- References to surfaces that do not exist in the file are removed with a warning.

### Large files

The global appearances of a file are kept in memory. If the command fails with an `OutOfMemoryError`,
[give Java more memory](../general-usage.md#memory).

### CityGML version

The output file uses the CityGML version of the input file unless you specify another version with `--citygml-version`.
CityGML 3.0 does not support LoD4, so LoD4 geometries are skipped with a warning when converting to 3.0. Use the
[`upgrade`](upgrade.md) command to keep them as LoD3.
