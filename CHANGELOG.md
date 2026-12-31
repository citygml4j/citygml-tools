# Changelog

## [Unreleased]

### Added
- All commands now accept several input files, folders and glob patterns.
- Added `--height-precision` option to the `to-cityjson` command.
- Added `--fix-ids` option to the `from-cityjson` command for replacing IDs that are not valid in CityGML.
- The `--lod` option of the `filter-lods` command is now optional for the modes `minimum` and `maximum`.
- Added `--height-grid` and `--height-offset` options and support for compound CRSs to the `reproject` command.

### Changed
- **Breaking:** Java 21 is now the minimum required version for running citygml-tools.
- **Breaking:** The `merge` command now names the default resource directories after the output file, for example
  `city_textures` instead of `merged_textures`. It also writes the combined extent by default if all input files have an
  extent with the same CRS.
- **Breaking:** The JSON report of the `stats` command now lists generic attributes per feature type, with all their types
  and the members of attribute sets.
- The `subset` command now keeps city object groups with matching members when using `--bbox`, and rejects unknown type
  names.
- The `clip-textures` command now only creates JPEG images from JPEG sources unless `--force-jpeg` is used.
- The `reproject` command now stops if the source and target CRS use different height systems, unless
  `--height-grid`, `--height-offset` or `--keep-height-values` is used. It also adapts implicit geometries to the target CRS.
- Input files found in a folder or by a glob pattern are now processed in alphabetical order.
- The start scripts no longer set the `APP_HOME` and `WORKING_DIR` environment variables.
- CityGML output files now use `https` URLs for the default CityGML schema locations.

### Fixed
- Fixed the `upgrade`, `filter-lods` and `to-local-apps` commands losing geometries, templates or appearances.
- Fixed a `NullPointerException` in the `upgrade`, `subset` and `merge` commands.
- Fixed the `merge` command losing the CRS, overwriting input and resource files, breaking external references, and
  ignoring the `--library-objects` and `--point-files` options.
- Fixed several issues of the `subset` command with the `--overwrite`, `--bbox`, `--limit` and `--duplicate-mode` options,
  and the help of its `group` subcommand. Appearances of removed solids and ADE geometries are now also removed.
- Fixed the `to-cityjson` command losing templates and the CRS, ignoring the `--epsg` and `--compute-extent` options in
  some cases, and overwriting input and output files. It now also warns about geometries that cannot be converted
  and duplicate IDs.
- Fixed the `from-cityjson` command failing on large integers, losing geometries, appearances and child objects, and
  overwriting input and output files. It now also warns about a missing CRS and invalid IDs.
- Fixed the `clip-textures` command losing or overwriting texture images, breaking references to textures, and failing
  on images with transparency. It now logs a summary of the surfaces that cannot be clipped.
- Fixed the `reproject` command writing wrong coordinates, heights, extents or CRS names in some cases, and ignoring the
  `--force-lon-lat`, `--swap-axis-order` and `--lenient-transform` options. It now also warns about content that cannot be
  transformed.
- Fixed the `change-height` command failing on city objects without geometry, not changing all heights and extents, adding
  heights to 2D geometries, and losing the CRS. It now also warns about content that cannot be changed.
- Fixed the `to-local-apps` command assigning appearances to the wrong objects, losing or duplicating appearances, and
  not writing files without global appearances. It now also warns about appearances that cannot be converted.
- Fixed the `remove-apps` command losing surface data shared between appearances and leaving broken references.
- Fixed the `stats` command returning wrong appearances and extents with `--id`, missing the LoDs of relief features and
  the appearances of implicit geometries, and overwriting reports.
- Fixed the `upgrade` command losing appearances of geometries shared between city objects and leaving broken references.
  It now also warns about geometries that are skipped.
- Fixed the `filter-lods` command not filtering raster reliefs and LoD4 terrain intersection curves, losing city
  object groups without members, and leaving appearances of removed solids and ADE geometries. It now also warns about LoD4 geometries that CityGML 3.0 does not support.
- Fixed the `validate` command stopping at files that are not well-formed, failing on large files with Java 24 or higher,
  and ignoring the `--input-encoding` option.
- Fixed the `apply-xslt` command failing on stylesheets that load other local files, writing content added to the city
  model twice, and not writing stylesheet messages to the log file.
- Fixed the `--schema` option of the `validate` and `stats` commands failing for URLs on Windows and ignoring schemas that
  cannot be read.
- Fixed the `--input-encoding` option being ignored for global objects in several commands.
- Fixed random failures, missing timeseries files and incomplete copies of files larger than 2 GB on Linux when copying
  external resources. Missing files are now reported.
- Fixed results of a previous run being processed again if the `--output` folder is inside the input folder.
- Fixed code lists and other XML files being processed as CityGML if the input is a folder or glob pattern.
- Fixed the `--log-file` option failing if the folder of the log file does not exist.
- Fixed possible loss of the input file if replacing it with `--overwrite` fails.
- All commands now warn about LoD4 geometries that are lost when writing CityGML 3.0.

## [2.5.0] - 2026-04-19

### Added
- Added `group` subcommand and multi-subset mode for the `subset` command. [#65](https://github.com/citygml4j/citygml-tools/pull/65),
  [#64](https://github.com/citygml4j/citygml-tools/pull/64)
  - Each `group` subcommand defines an independent subset with its own filter criteria and produces a separate
    output file. This allows multiple subsets to be generated in a single run of the `subset` command, avoiding
    repeated runs and improving overall runtime efficiency.
  - The previous single-subset mode remains supported for backward compatibility.

### Changed
- The `to-cityjson` command now uses a fixed set of properties for address information, with property names
  consistently lowercase in both CityJSON 2.0 and 1.1 (CityJSON 2.0 and 1.1 names on the left, CityJSON 1.0 names
  on the right):
  - `locality` / `LocalityName`
  - `country` / `CountryName`
  - `thoroughfareName` / `ThoroughfareName`
  - `thoroughfareNumber` / `ThoroughfareNumber`
  - `premiseName` / `PremiseName`
  - `premiseNumber` / `PremiseNumber`
  - `postalCode` / `PostalCode`
  - `postalDeliveryPoint` / `PostalDeliveryPoint` (more specific variants like `poBox` / `POBox` are also supported)
  - `postOffice` / `PostOffice`
  - `ruralDeliveryPoint` / `RuralDeliveryPoint`
  - `administrativeArea` / `AdministrativeArea`
- Improved resolution of cross-feature and cross-LoD references in the `upgrade` command. References to composed
  geometries are now supported, and handling of XLink references between geometries of spaces and space boundaries
  has been substantially improved.
- `topOfConstruction` is now used as the default high reference for measured height values in the `upgrade` command.

### Fixed
- Fixed mapping of address objects to xAL elements in the `from-cityjson` command.
- Fixed `to-local-apps` command to preserve global appearances for implicit geometries in CityGML 2.0/1.0.
- Fixed incorrect vertex deduplication in the `to-cityjson` command.
- Prevented input files from being overwritten when the `--output` directory matches the input directory.

## [2.4.1] - 2026-02-01

### Fixed
- The `merge` command now assigns the `srsName` of the root envelope of an input file to all feature envelopes from the
  same file that are missing a `srsName`, if `--compute-extent` is not specified on the command line. [#62](https://github.com/citygml4j/citygml-tools/issues/62)

## [2.4.0] - 2025-04-22

### Changed
- **Breaking:** Renamed and harmonized CLI options across commands for greater consistency. Existing scripts or
  workflows using old option names may need to be updated.

### Added
- Introduced a new `merge` command to combine multiple CityGML files into a single output file. [#36](https://github.com/citygml4j/citygml-tools/issues/36)
- Added a new `--output` option to all relevant commands, allowing users to specify a target directory for processed
  files. This option is optional and complements the existing behavior of storing output alongside or overwriting
  the input files. When `--output` is used, the input directory structure is preserved in the output directory, and
  nested resource files (e.g., textures, library objects, point clouds, and timeseries files) are also copied to
  maintain local references. Note that copying a large number of files may increase processing time. [#51](https://github.com/citygml4j/citygml-tools/discussions/51)
- Added a `--crs-name` option to the `from-cityjson` command to optionally set the value of the `gml:srsName`
  attribute in the CityGML output. [#57](https://github.com/citygml4j/citygml-tools/issues/57)

## [2.3.2] - 2024-08-15

### Fixed
- Fixed start script for UNIX/Linux and Docker.

## [2.3.1] - 2024-07-15

### Changed
- CityGML `Section` and `Intersection` features are no longer considered by the `to-cityjson` command
  due to missing support in CityJSON.

### Fixed
- `LandUse` features were not converted to CityJSON using the `to-cityjson` command.
- Fixed mapping of closure surfaces to CityJSON. [#54](https://github.com/citygml4j/citygml-tools/issues/54)
- Fixed reading of CityJSON storeys and building units with the `from-cityjson` command.
- Fixed support for the `linux/arm64` architecture in the citygml-tools Docker image.
  [#52](https://github.com/citygml4j/citygml-tools/issues/52)

## [2.3.0] - 2024-01-29

### Added
- The `apply-xslt` command now supports XSLT/XPath 2.0 and 3.0.
- The citygml-tools Docker images are now available as GitHub packages in addition to Docker Hub.

### Changed
- **Breaking:** Java 17 is now the minimum required version for running citygml-tools.
- Improved performance when resolving global references in the `to-cityjson` command.

### Fixed
- Inline appearances of implicit geometries in CityGML 3 are now correctly converted to CityJSONSeq.
- Fixed UTF-16 and UTF-32 encoding for CityJSON.

## [2.2.0] - 2023-11-03

### Added
- Added support for [CityJSON 2.0](https://www.cityjson.org/specs/2.0.0/) to the `to-cityjson` and `from-cityjson`
  commands. [#50](https://github.com/citygml4j/citygml-tools/issues/50)
- Added the `--map-lod0-roof-edge` option to the `upgrade` command. Use this option to convert bldg:lod0RoofEdge
  properties of buildings in your CityGML 2.0/1.0 input files to individual RoofSurface objects having an LoD0 surface
  in CityGML 3.0.
- Added support for geometry templates to the `from-cityjson` command when reading CityJSON files in JSON Lines format.
  The "geometry-templates" property must be placed in the "CityJSON" object on the first line of the file.

### Changed
- **Breaking:** Renamed the `--write-cityjson-features` option to `--json-lines` for the `to-cityjson` command.
- The `--map-lod1-multi-surfaces` option of the `upgrade` command now creates a `GenericThematicSurface` object
  for the entire LoD1 multi-surface rather than each surface member.
- Child city objects that have no geometry after an upgrade to CityGML 3.0 with the `upgrade` command are now deleted.
  Only empty top-level city objects are kept.
- The `to-cityjson` command now creates geometry templates for the "CityJSON" object on the first line and references
  them from the corresponding "CityJSONFeature" objects when the output is written in JSON Lines format. Replacing
  geometry templates with real coordinates is still supported with the `--replace-implicit-geometries` option, but is
  no longer the default behavior.
- The `.jsonl` file extension is used by the `to-cityjson` command when writing CityJSON files in JSON Lines format. 

### Fixed
- In a few scenarios, non-random identifiers were created for city objects that had no identifier in the input file.
  This has been fixed for all commands so that automatically generated identifiers are now random UUIDs.
  [#47](https://github.com/citygml4j/citygml-tools/issues/47)
- Fixed `upgrade` command to correctly create `CityObjectRelation` links between top-level city objects sharing a
  common geometry.
- Both the `to-local-apps` and the `from-cityjson` commands now correctly set XLink references to appearances of
  implicit geometries when writing to CityGML 3.0.

## [2.1.0] - 2023-04-04

### Added
- Added a `--schema` parameter to the `stats` command to load external XML schema files that are not referenced by
  the input files themselves.
- Added a `--fail-on-missing-schema` parameter to the `stats` command to let the operation fail in case elements of
  the input files are associated with a namespace for which no XML schema has been loaded.

### Changed
- **Breaking:** The short option `-s` of the `stats` command for generating an overall statistics over all input files
  has been renamed to `-r`. The option `-s` is now used as shortcut for the newly introduced `--schema` parameter.
  This is also more consistent with other commands.
- The `stats` command does not fail by default anymore in case elements of the input files are associated with a
  namespace for which no XML schema has been loaded. A warning is logged instead and the command returns with `3` as
  exit code.

### Fixed
- Fixed `to-cityjson` command to write correct coordinate values when transforming coordinates to integers.
  [#31](https://github.com/citygml4j/citygml-tools/issues/31)
- The namespaces of the CityGML 2.0/1.0 base profiles were reported to be unsupported.
- Fixed loading of ADE extensions using the `--extensions` option.
- Avoid localization issues when internally converting strings to lower or upper case.
- Symbolic links in paths to input files are followed and `~` is automatically expanded to the user home directory.

## [2.0.0] - 2022-09-09

### Added
- Full support for parsing and writing CityGML 3.0 datasets encoded in GML/XML. Note that the GML/XML encoding of
  CityGML 3.0 is still a draft and has not yet been published as an OGC standard.
- New `upgrade` command that lets you upgrade your existing CityGML 2.0 and 1.0 datasets to CityGML 3.0.
- New `stats` command to generate statistics about the content of your CityGML files.
- New `subset` command to create a subset of top-level city objects based on user-defined filter criteria.
- New `apply-xslt` command to modify your CityGML files based on XSLT transformations.
- The `to-cityjson` and `from-cityjson` commands now support CityJSON 1.1 in addition to CityJSON 1.0. Moreover,
  support for the new `"CityJSONFeature"` object has been added to allow streaming of large CityJSON datasets.
- Added a `--pid-file` option to create a file containing the ID of the citygml-tools process.

### Changed
- The `move-global-apps` command has been renamed to `to-local-apps`.
- The command-line interface has been slightly changed for some commands, for instance, by renaming options. Make sure
  to print the `--help` of each command before using it.
- citygml-tools now requires Java 11 or higher.
- citygml-tools is now based on citygml4j 3.0.

### Removed
- The `xml` subcommand of the `validate` operation has been removed. Just use the `validate` command to perform
  an XML validation of CityGML files.
- The release of separate JAR libraries bundling some citygml-tools functionalities has been discontinued.


## [Before 2.0.0]

The changelog of previous citygml-tools releases before version 2.0 is available
[here](https://github.com/citygml4j/citygml-tools/blob/citygml-tools-v1/CHANGES.md).

[Unreleased]: https://github.com/citygml4j/citygml-tools/compare/v2.5.0..HEAD
[2.5.0]: https://github.com/citygml4j/citygml-tools/releases/tag/v2.5.0
[2.4.1]: https://github.com/citygml4j/citygml-tools/releases/tag/v2.4.1
[2.4.0]: https://github.com/citygml4j/citygml-tools/releases/tag/v2.4.0
[2.3.2]: https://github.com/citygml4j/citygml-tools/releases/tag/v2.3.2
[2.3.1]: https://github.com/citygml4j/citygml-tools/releases/tag/v2.3.1
[2.3.0]: https://github.com/citygml4j/citygml-tools/releases/tag/v2.3.0
[2.2.0]: https://github.com/citygml4j/citygml-tools/releases/tag/v2.2.0
[2.1.0]: https://github.com/citygml4j/citygml-tools/releases/tag/v2.1.0
[2.0.0]: https://github.com/citygml4j/citygml-tools/releases/tag/v2.0.0
[Before 2.0.0]: https://github.com/citygml4j/citygml-tools/blob/citygml-tools-v1/CHANGES.md