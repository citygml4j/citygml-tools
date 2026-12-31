# remove-apps

The `remove-apps` command removes appearances from city objects. You can remove all appearances, or only certain themes,
textures or materials.

## Synopsis

```bash
citygml-tools remove-apps [OPTIONS] <file>...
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

| Option                       | Description                                                    | Default value |
|------------------------------|----------------------------------------------------------------|---------------|
| `-t`, `--theme=<name>[,...]` | Only remove appearances with these [themes](#removing-themes). |               |
| `--only-textures`            | Only remove [textures](#removing-textures-or-materials).       |               |
| `--only-materials`           | Only remove [materials](#removing-textures-or-materials).      |               |

## Usage

### Removing all appearances

Without further options, all appearances are removed:

```bash
citygml-tools remove-apps city.gml
```

The result is written to `city__removed_apps.gml`. The number of removed appearances, textures and materials is logged.

### Removing themes

Use `--theme` to only remove certain themes. The value `none` stands for appearances without a theme. The `stats` command
[lists the themes](stats.md#console-output) of a file.

```bash
citygml-tools remove-apps city.gml --theme=winter,none
```

A texture or material that is also used by a remaining theme is kept.

### Removing textures or materials

`--only-textures` keeps the materials, and `--only-materials` keeps the textures. Both can be combined with `--theme`, but
not with each other. Appearances that are empty afterwards are removed.

```bash
citygml-tools remove-apps city.gml --theme=summer --only-textures
```

### Image files

With `--output`, only the images that are still used are copied to the output directory. The command never deletes
images, so unused images remain in the folder of the input file with `--overwrite`.

### CityGML version

The output file uses the CityGML version of the input file unless you specify another version with `--citygml-version`.
CityGML 3.0 does not support LoD4, so LoD4 geometries are skipped with a warning when converting to 3.0. Use the
[`upgrade`](upgrade.md) command to keep them as LoD3.
