# Changelog

All notable changes to this project are documented here. The format is based on
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

The section matching `mod_version` is what the `publish_with_changelog` option feeds into the
CurseForge / Modrinth changelog — only when publishing is enabled (no shipped workflow does this by
default). The GitHub release notes are auto-generated from commits/PRs by the release workflow
(`generateReleaseNotes`) and are not sourced from this file.

## [1.2.0-dev]

- Run the upstream generation workload with `/lightbench`, `/lightbench upstream` or the startup flag `-Dlightbench.gentest=true`. Explicit `gen` retains its historical audited workload.
- Detect Hesperus, drain its queued updates and validate cached light without flushing it during verification.
- Publish pending world-thread samples before declaring modern Pulsar lighting idle.

## [1.1.0-bench8]

### Changed

- Bind Pulsar's completion getter once with a MethodHandle instead of using
  Method.invoke on every poll. Keep the same pending-work barrier and light
  validation while avoiding per-poll argument-array allocation.
- Record the new benchmark version so latency measurements can be separated
  from earlier adapters with different observer overhead.

## [1.0.0]

### Changed

- Reworked the default generation benchmark to warm up on a 101x101 region, then measure 36 separate
  17x17 regions in batches of at most five chunks with a full lighting-completion barrier after every
  batch.
- Moved the previous contiguous-square benchmark behind the explicit `bulk` subcommand and clarified
  that it measures queue throughput rather than per-batch convergence latency.
- Replaced misleading per-`provideChunk` latency percentiles with batch and region wall-time
  distributions, and corrected percentile indexing to use the nearest-rank definition.
- Enabled JVM thread CPU accounting before reporting Pulsar worker time instead of silently reporting
  zero when the supported counter started disabled.
- Added dedicated/integrated server metadata to result files and documented generation as an
  end-to-end world-generation workload rather than a lighting-only microbenchmark.
- Moved the update-benchmark warmup position so its light-radius-14 footprint is disjoint from the
  measured position while both retain an opaque margin inside the controlled platform.
- Excluded Cleanroom's per-launch timing cache from config fingerprints and canonicalized Forge's
  timestamped `splash.properties` comments. Actual property values and all other config files remain
  fingerprinted, and both normalization rules are recorded in every result.

### Added

- Added regression tests for the warmup size, measured-region count, chunk uniqueness, batch count and
  percentile selection.
- Added a non-generating fresh-world preflight for `gen` and `bulk`. The command now checks every
  target plus a one-chunk border and aborts before requesting chunks if any part of that footprint
  already exists.
- Added versioned JSON result files for completed `gen` and `bulk` runs, including lossless run
  metadata, every raw batch and region observation, environment details, mod JAR hashes and a combined
  config-file fingerprint.
- Raw observations are captured in preallocated primitive arrays, while JSON construction, hashing and
  disk output happen after measured phases so reporting work does not inflate benchmark timings.
- Added an offline comparison task that validates schema-1 files and their raw batch/region
  consistency, rejects different benchmark conditions, and writes per-run CSV plus engine-grouped
  Markdown summaries only for comparable results.
- Added checks that repeated measurements use the same engine JAR and that raw chunk traversal is
  identical across runs, while allowing the selected light-engine mod to differ between groups.
- Added the controlled `/lightbench updates` benchmark: 20 warmup pairs followed by 200 measured
  samples for Sky removal/addition and Glowstone addition/removal on a verified 64x64 platform.
- Added per-edit correctness probes, raw submission/barrier/completion samples, measurement-window GC
  deltas, and engine-specific completion adapters for Vanilla, Alfheim and Pulsar update runs.
- Extended strict offline comparison with update-protocol, preflight, adapter, raw-sample and
  distribution validation, plus phase-oriented CSV and Markdown reports suitable for graphs.

### Fixed

- Normalized both skylight sample columns with an untimed open/close transition after the complete
  roof is built, removing construction-order-dependent vanilla skylight from the benchmark baseline.
- Corrected strict update-plan validation to require the actual 16-block minimum edge margin and to
  reject overlapping warmup and measured light footprints.
- Preserve explicit JSON `null` values for unavailable worker CPU measurements and disabled bulk
  warmup instead of silently omitting those schema fields.
- Run the offline comparison task with the configured Azul Java toolchain instead of inheriting the
  Gradle daemon runtime.
- Resolve packaged mod artifacts from Forge's top-level and version-specific `mods` directories so
  coremods and Cleanroom-provided mods receive reproducible file hashes; strict comparison now rejects
  missing artifact metadata for every non-platform mod.
- Accept platform-separated lists of absolute benchmark-result paths on Windows without treating drive
  letters as invalid separators.

## [0.1.0]

### Added

- first release.
