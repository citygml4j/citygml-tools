# Getting started

## Requirements

citygml-tools requires Java 21 or higher and runs on Linux, macOS and Windows. Check the installed version with:

```bash
java -version
```

Java is not needed if you use the [Docker image](#docker).

## Installation

1. Download the ZIP file of the [latest release](https://github.com/citygml4j/citygml-tools/releases/latest).
2. Unzip it into a folder of your choice.
3. Open a shell in this folder and show the help message:

=== "Linux"

    ```bash
    ./citygml-tools --help
    ```

=== "Windows CMD"

    ```bat
    citygml-tools --help
    ```

=== "PowerShell"

    ```powershell
    .\citygml-tools --help
    ```

Add the folder to the `PATH` environment variable to run `citygml-tools` from any folder. The examples in this
documentation assume that you have done this.

## First steps

Get an overview of a CityGML file with the [`stats`](commands/stats.md) command. It prints the CityGML version, the
reference system, the extent, the LoDs and the number of city objects:

```bash
citygml-tools stats city.gml
```

Then process the file, for example by extracting all buildings with the [`subset`](commands/subset.md) command:

```bash
citygml-tools subset city.gml --type-name=Building
```

The result is written to the new file `city__subset.gml` in the same folder. The input file is not changed.

Read [General usage](general-usage.md) to learn how to process several files at once and how to choose where the output
is written. The [home page](index.md#commands) lists all commands.

## Docker

The Docker images are available from [Docker Hub](https://hub.docker.com/r/citygml4j/citygml-tools) and as GitHub package
for the architectures `amd64` and `arm64`. The following tags are available:

| Tag        | Version                                                |
|------------|--------------------------------------------------------|
| `latest`   | Latest release.                                        |
| `3.0.0`    | This release.                                          |
| `3.0`, `3` | Latest release of version 3.0 or 3.                    |
| `edge`     | Current state of development.                          |

```bash
docker pull citygml4j/citygml-tools:latest
```

Mount the folder with your data at `/data`, which is the working directory in the container. Everything after the image
name is passed to citygml-tools:

=== "Linux"

    ```bash
    docker run --rm -u $(id -u) -v /path/to/data:/data \
        citygml4j/citygml-tools stats city.gml
    ```

=== "Windows CMD"

    ```bat
    docker run --rm -v C:\path\to\data:/data ^
        citygml4j/citygml-tools stats city.gml
    ```

On Linux, `-u` makes sure that the output files belong to your user.

The commands run on Linux inside the container. Use `/` in paths and glob patterns also on Windows, and
[quote glob patterns](general-usage.md#quoting-glob-patterns).

## Building from source

Clone the [repository](https://github.com/citygml4j/citygml-tools) and run the following command in its root folder. The
required libraries are downloaded automatically.

=== "Linux"

    ```bash
    ./gradlew installDist
    ```

=== "Windows CMD"

    ```bat
    gradlew installDist
    ```

The program is then available in the folder `build/install/citygml-tools`.

To build a Docker image instead, run:

```bash
docker build -t citygml-tools .
```
