# General usage

This page covers what the commands of citygml-tools have in common. The options of a single command are described on the
page of that command.

## Synopsis

```bash
citygml-tools [OPTIONS] COMMAND
```

Run the `citygml-tools` script from the [program folder](getting-started.md#installation). On Windows, the script is called
`citygml-tools.bat`, and the extension can be omitted.

## Global options

These options are available for every command.

| Option                      | Description                                              | Default value                      |
|-----------------------------|----------------------------------------------------------|------------------------------------|
| `@<filename>`               | Read arguments from an [argument file](#argument-files). |                                    |
| `-L`, `--log-level=<level>` | Log level: `error`, `warn`, `info`, `debug`.             | `info`                             |
| `--log-file=<file>`         | Write [log messages](#logging) to this file.             |                                    |
| `--pid-file=<file>`         | Create a file containing the process ID.                 |                                    |
| `--extensions=<dir>`        | Load [extensions](#extensions) from this directory.      | `extensions` in the program folder |
| `-h`, `--help`              | Show the help message and exit.                          |                                    |
| `-V`, `--version`           | Print version information and exit.                      |                                    |

## Getting help

List all commands, or show the options of a single command such as `subset`:

```bash
citygml-tools --help
citygml-tools help subset
```

## Input files

The commands take one or more input files, folders or glob patterns.

| Input           | Files that are processed                                             |
|-----------------|----------------------------------------------------------------------|
| `city.gml`      | This file.                                                           |
| `data`          | All `.gml` and `.xml` files in the folder `data` and its subfolders. |
| `"data/*.gml"`  | All `.gml` files in the folder `data`, but not in its subfolders.    |
| `"data/**.gml"` | All `.gml` files in the folder `data` and its subfolders.            |

Glob patterns also support `?` for a single character, `[abc]` for one of several characters, and `{gml,xml}` for
alternatives. On Windows, use `\` instead of `/` in glob patterns.

Files that are not CityGML files, such as code lists, are skipped unless the file is the only input.
The same applies to results of a previous run that are stored next to the input files. A file that is found more than once
is only processed once. The files of a folder or glob pattern are processed in alphabetical order.

For [`from-cityjson`](commands/from-cityjson.md), a folder stands for all `.json`, `.jsonl` and `.cityjson` files in it.

### Quoting glob patterns

Put glob patterns in quotes. Otherwise, the pattern can be replaced with the names of the matching files before
citygml-tools sees it. This makes no difference for `*.gml`, but `**.gml` then no longer finds files in subfolders.
On Windows, this can also happen in spite of the quotes. PowerShell needs two pairs of quotes. If files in subfolders are
still missing, use the folder as input.

=== "Linux"

    ```bash
    citygml-tools subset "data/**.gml" --type-name=Building
    ```

=== "Windows CMD"

    ```bat
    citygml-tools subset "data\**.gml" --type-name=Building
    ```

=== "PowerShell"

    ```powershell
    citygml-tools subset '"data\**.gml"' --type-name=Building
    ```

## Output files

Commands that change CityGML files offer three ways to write the result.

| Option                 | Output                                                                                  |
|------------------------|-----------------------------------------------------------------------------------------|
| None                   | A new file next to the input file with a suffix, for example `city__subset.gml`.        |
| `-o`, `--output=<dir>` | A file with the same name in this directory. The directory is created if it is missing. |
| `-O`, `--overwrite`    | The input file is replaced.                                                             |

`--output` and `--overwrite` cannot be used together. The CityJSON commands have no `--overwrite` option, and
[`merge`](commands/merge.md) always requires the name of an output file.

If the input is a folder or a glob pattern, its subfolders are kept in the output directory. For example, with the input
`data` and `--output=out`, the result of `data/north/city.gml` is written to `out/north/city.gml`.

!!! warning
    Output files that already exist are overwritten without asking.

### Repeated runs

Results of a previous run, such as `city__subset.gml`, are skipped if the same command processes the folder again.

It is best to use an output directory outside the input folder. If it is inside, the files in it are input files, too.
Those that have the same name as an output file are skipped with a warning and overwritten.

### Overwriting input files

With `--overwrite`, the result is first written to a temporary file next to the input file. The input file is only
replaced once the result is complete, so it stays intact if the command fails. If the process is killed, a file named
`citygml-tools-*.tmp` can remain in the folder and can be deleted.

### Textures and other external files

With `--output`, texture images and other local files used by the city objects are copied to the output directory if they
are in the input folder or its subfolders. References to files outside the input folder are changed to absolute paths
instead. Missing files are reported, and their references are kept.

## Encoding

The encoding of an input file is taken from its XML declaration. Use `--input-encoding` if the declaration is missing or
wrong. Output files are written in UTF-8 unless you specify another encoding with `--output-encoding`.

```bash
citygml-tools subset city.gml --input-encoding=ISO-8859-1 --type-name=Building
```

## Logging

Log messages are printed to the console. Use `--log-file` to also write them to a file. Missing folders are
created, and an existing log file is overwritten. If you specify an existing folder, the log file is called
`citygml-tools.log`.

Many warnings only give the number of affected objects. Run the command again with `--log-level=debug` to get their IDs.

=== "Linux"

    ```bash
    citygml-tools subset city.gml \
        --type-name=Building --log-level=debug --log-file=subset.log
    ```

=== "Windows CMD"

    ```bat
    citygml-tools subset city.gml ^
        --type-name=Building --log-level=debug --log-file=subset.log
    ```

## Argument files

Long commands can be stored in an argument file, which is passed with a leading `@`. The file can contain all or only some
of the arguments, separated by spaces or line breaks. Lines starting with `#` are comments.

``` title="buildings.txt"
# all buildings in the city center
--type-name=Building
--bbox=3500,5800,3600,5900
--output=center
```

```bash
citygml-tools subset city.gml @buildings.txt
```

Put values with spaces in quotes. Within quotes, a backslash must be doubled: `"C:\\my data\\city.gml"`. Relative paths
refer to the folder in which you run the command, not to the folder of the argument file.

In PowerShell, the argument must be quoted: `'@buildings.txt'`.

## Abbreviated names

Options and commands can be shortened as long as they are unambiguous, for example `--type` instead of `--type-name`.
Use the full names in scripts because an abbreviation can become ambiguous in a later version.

## Extensions

CityGML ADEs and CityJSON extensions are supported if a matching extension for citygml4j is available. Copy its `.jar`
files to the `extensions` folder of citygml-tools, or specify another folder with `--extensions`. Content of an ADE
without a loaded extension is skipped with a warning.

## Memory

Most commands process one city object after the other and need little memory, even for large files. If a command fails with
an `OutOfMemoryError`, use the `JAVA_OPTS` environment variable to give Java more memory, for example 8 GB:

=== "Linux"

    ```bash
    export JAVA_OPTS=-Xmx8g
    citygml-tools to-local-apps city.gml
    ```

=== "Windows CMD"

    ```bat
    set JAVA_OPTS=-Xmx8g
    citygml-tools to-local-apps city.gml
    ```

=== "PowerShell"

    ```powershell
    $env:JAVA_OPTS = '-Xmx8g'
    citygml-tools to-local-apps city.gml
    ```

## Exit codes

| Exit code | Meaning                                                                                                                                        |
|-----------|------------------------------------------------------------------------------------------------------------------------------------------------|
| `0`       | The command was executed. There may be warnings or errors in the log.                                                                          |
| `1`       | The command failed.                                                                                                                            |
| `2`       | The command line is invalid, for example because of an unknown option.                                                                         |
| `3`       | At least one file is invalid ([`validate`](commands/validate.md)), or an XML schema is missing ([`stats`](commands/stats.md#missing-schemas)). |

If no file matches a folder or glob pattern, a warning is logged and the exit code is `0`. An input file that does not
exist is an error.
