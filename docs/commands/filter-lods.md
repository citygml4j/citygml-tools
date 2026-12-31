# filter-lods

The `filter-lods` command removes levels of detail (LoD) from city objects. You can keep or remove certain LoDs, or only
keep the lowest or highest LoD of each city object.

## Synopsis

```bash
citygml-tools filter-lods [OPTIONS] <file>...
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

### LoD options

| Option                       | Description                                                                                                             | Default value |
|------------------------------|-------------------------------------------------------------------------------------------------------------------------|---------------|
| `-l`, `--lod=<0..4>[,...]`   | LoDs to filter. Required for the modes `keep` and `remove`.                                                             | All LoDs      |
| `-m`, `--mode=<mode>`        | Filter mode: [`keep`, `remove`](#keeping-or-removing-lods), [`minimum`, `maximum`](#keeping-the-lowest-or-highest-lod). | `keep`        |
| `-k`, `--keep-empty-objects` | Keep [city objects without geometry](#city-objects-without-geometry).                                                   |               |
| `--[no-]update-extents`      | Update the [extents](#extents) of the changed city objects.                                                             | `true`        |

## Usage

### Keeping or removing LoDs

By default, the given LoDs are kept, and all others are removed. The following command keeps LoD1 and LoD2:

```bash
citygml-tools filter-lods city.gml --lod=1,2
```

With `--mode=remove`, the given LoDs are removed instead:

```bash
citygml-tools filter-lods city.gml --lod=3,4 --mode=remove
```

The result is written to `city__filtered_lods.gml`.

### Keeping the lowest or highest LoD

The modes `minimum` and `maximum` keep a single LoD, which is determined for each top-level city object. In the following
example, a building with LoD1 and LoD2 is reduced to LoD2, and a building with only LoD1 keeps it:

```bash
citygml-tools filter-lods city.gml --mode=maximum
```

Add `--lod` to choose only from certain LoDs. This keeps the highest LoD up to LoD2 and removes all others:

```bash
citygml-tools filter-lods city.gml --mode=maximum --lod=0,1,2
```

### City objects without geometry

City objects that lose all their geometries are removed, for example the roof surfaces of a removed LoD, or a building that
does not have the requested LoD. They are also removed from city object groups. Use `--keep-empty-objects` to keep them with
their attributes:

```bash
citygml-tools filter-lods city.gml --lod=2 --keep-empty-objects
```

### Appearances

Textures and materials of removed geometries are removed as well.

### Extents

The extents of the changed city objects are adapted to the remaining geometries. The extent of the city model is not
changed. Use `--no-update-extents` to keep all extents.

### Shared geometries

A removed geometry can still be used by another top-level city object. This reference can then not be resolved in the output
file. The command logs a warning with the number of these references.

### CityGML version

The output file uses the CityGML version of the input file unless you specify another version with `--citygml-version`.
CityGML 3.0 does not support LoD4, so LoD4 geometries are skipped with a warning when converting to 3.0. Use the
[`upgrade`](upgrade.md) command to keep them as LoD3.
