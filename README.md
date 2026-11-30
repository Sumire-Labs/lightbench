# Lightbench for Minecraft 1.12.2

Lightbench is a benchmark harness for comparing light engines under repeatable chunk-generation and block-update workloads. It is not a performance mod and does not change lighting by itself.

This project ports the methodology of [Spottedleaf's original lightbench](https://github.com/Spottedleaf/lightbench) to Forge 1.12.2. Because 1.12.2 light engines use different execution models, the primary result is end-to-end wall time: a batch is not complete until its chunks have been generated and all associated lighting work has finished.

## Upstream generation workload (default)

Run `/lightbench` or `/lightbench upstream` in a fresh Overworld. To run once at server startup, set `-Dlightbench.gentest=true`. The default is a heavy synchronous benchmark. For a smoke test use `/lightbench upstream 1 2 1` in a separate fresh world.

The port follows [the upstream generation loop](https://github.com/Spottedleaf/lightbench/blob/35693014f3181473c7b5d16bb74e39bd47b1dc78/src/main/java/ca/spottedleaf/starlight/common/world/ChunkMapMixin.java). Warmup requests 101×101 chunks row by row around (−10000, −10000). Measurement requests 36 regions of 17×17 chunks, starting at (10000, 10000) and advancing both axes by 40 chunks. Each region uses the original insertion order, in batches of five. The default requests 10,201 warmup and 10,404 measured chunks. The optional arguments are region radius, region count and warmup radius (0 skips warmup).

Minecraft 1.12.2 supplies chunks synchronously and has no equivalent of the modern FULL-status future or common lighting executor. Warmup drains pending lighting once at the end; measurement drains the detected engine after each batch. On vanilla this relies on inline work; population and sky-gap updates at region boundaries may still need neighbors. Pulsar runs should use the same worker setting across repetitions (set one worker when studying single-worker performance). The primary measurement is elapsed generation time. The JSON also records wall time spent inside the completion barriers; inline lighting during chunk provision is already part of total elapsed time and cannot be isolated by this metric. Hesperus (mod ID `phosphor-lighting`) and Alfheim use their explicit queue drains. When available, Pulsar worker CPU time is a separate supplemental field. The upstream-mode report is a compact phase summary for direct comparison across identical setups; the strict offline comparator consumes the historical audited reports. The upstream-mode report has its own protocol ID and lives under the world's `lightbench-results` directory.

## Audited generation benchmark

Run `/lightbench gen` to use the previous 1.12.2 protocol. Its extra support halo, finalization pass and light hashes remain available for historical comparisons.

The `gen` scored-core plan is:

- Warm up with a radius-50 region: 101×101, or 10,201 chunks.
- Measure 36 separate radius-8 regions: 36×17×17, or 10,404 chunks.
- Submit a two-chunk support halo around each core (105×105 warmup and 21×21 per measured region). Timed chunk counts include support; only the core is scored by the terrain/light audit.
- Request at most five chunks at a time.
- Wait for the installed light engine to finish after every batch.
- Use chunk coordinates around −10,000 for warmup and +10,000 onward for measurement. These are chunk coordinates, not block coordinates.

Before any chunk is requested, Lightbench checks every target region plus a one-chunk border using the provider's non-generating existence query. If even one of those chunks is loaded, saved, or waiting to be saved, the command stops without starting the benchmark. This prevents an accidentally reused world from producing artificially low disk-load results and keeps pre-existing neighboring chunks from changing 1.12.2 population behavior.

The existence check includes the submitted support halo. Vanilla population needs east/south/southeast neighbors, so a requested square alone can leave its outer chunks unpopulated. The `halo2-score-core-v3` protocol submits a two-chunk support halo, then times a shared completion checkpoint over already-populated chunks with full retained neighborhoods. It checks engine-specific readiness and writes an untimed per-core terrain/light SHA-256 audit through retained chunk references. Do not mix it with historical generation results. The offline comparator pairs and validates each audit sidecar, checks finalization counts against raw phase/region samples, and rejects cross-run terrain or light hash differences.

For a shorter controlled run, `/lightbench gen 8 4 8` scores four radius-8 cores after a radius-8 warmup. The syntax is `gen [coreRadius] [regions] [warmupRadius]`.

The most useful result is `gen test ... total-until-lit`. Batch and region percentiles show variance and stalls. For Pulsar, worker-thread CPU time is also reported as supplemental data; it can exceed wall time because multiple workers may run in parallel.

This is intentionally a very heavy synchronous run. The game can appear frozen while it generates more than 20,000 chunks in total, and a dedicated server's watchdog limit must be long enough for the command to finish.

`gen` is an end-to-end chunk-generation workload, not an isolated light-executor microbenchmark. Terrain generation, population and chunk-provider work are intentionally inside its wall time. This makes it useful for measuring the complete 1.12.2 generation path, but small differences between light engines can be hidden by unrelated world-generation cost. Do not present `gen` results as lighting-only timings.

## Light-update benchmark

```text
/lightbench updates
```

Run `updates` in a disposable, server-side Superflat world with a low, uniform, fully opaque and non-emitting floor. The command loads a fixed footprint around block x/z 20,008, verifies at least 240 clear air blocks above every floor column, and normalizes a 64×64 stone platform at y=254. It stops before measurement if the floor, air volume, initial light or engine adapter cannot be verified. The platform is a real world edit, so do not use a world you need to preserve.

The fixed update plan is:

- Warm up with 20 pairs of each workload at a separate position.
- Measure 200 samples for each of `sky_remove`, `sky_place`, `block_place` and `block_remove`.
- Use one fixed measured position per workload so terrain and chunk locality do not vary between samples.
- Wait for the installed engine's server-side lighting work after every individual edit.
- Check the resulting Sky or Block light after every sample, including light level 1 at distance 14 and level 0 at distance 15. Verification happens after the timed interval. A failed check aborts the run without writing a result.

The primary metric is `completion_nanos`: wall time from immediately before `setBlockState` until the engine-specific completion barrier has returned. This includes the block-state submission path because engines divide synchronous and deferred work differently; timing only one internal executor would omit Vanilla's inline work and would not be an equivalent comparison. `submission_nanos` and `barrier_nanos` are retained as diagnostics, but neither should be used alone to rank engines. Vanilla performs lighting inline and therefore has a zero-duration barrier.

The 200 samples in one phase share a JVM, world, chunk and measured position. They describe the distribution of this deliberately hot, local workload; they are not 200 independent benchmark runs and must not be treated as such for confidence claims. Use separate Minecraft restarts as the independent repetitions summarized by the comparator.

`updates` measures logical-server block edits and lighting completion. It does not measure client rendering, frame rate, network latency, particles, neighbor notifications or arbitrary gameplay events. Its values are also specific to Minecraft 1.12.2 and this fixed plan; they must not be numerically compared with Starlight results from another Minecraft version, machine or benchmark implementation.

Starlight-1.12 is supported through its synchronous propagation and direct stored-light APIs; verification rejects unready chunks. Only one supported lighting engine may be installed. The comparator rejects differing binaries under the same engine ID, so compare latest/release Pulsar separately or use an explicitly variant-keyed external report.

### Longer warmup and an open-sky block-only profile

`/lightbench updates [warmupPairs] [measuredPairs]` retains the original defaults
of 20 warmup and 200 measured pairs, but accepts explicit bounded counts for
JIT-stability studies. The raw plan records the actual counts. Compare only
runs with the same counts; inspect drift within the measured sequence rather
than assuming a short warmup is sufficient.

`/lightbench blockupdates 5000 10000` measures only glowstone placement/removal
on the same uniform low floor with no roof. The plan explicitly selects
`block_only_open_sky` and disables the unused Sky workload description. This
profile must not be combined with block timings taken underneath the roof.
Both profiles perform additional independent full-volume light checks after
measurement. A failed check produces no valid timing report.

Vanilla's position-aware update barrier invokes normal public chunk maintenance
(`Chunk.onTick(false)`, two passes through the loaded 5x5 neighborhood). It does
not synthesize per-cell relighting to repair incorrect results. Generation uses
its existing explicit scored-neighborhood finalization instead of a global
loaded-chunk scan after every batch. The new update adapter is recorded as
`vanilla_inline_then_chunk_ticks`; old `vanilla_inline` data remains readable.

## Tick workloads and raw validation

`/lightbench tps sweep 5` runs 64, 128, 256, 512, 1024 and 2048 edits per tick. Each level rebuilds the same roof and waits 40 idle settling ticks before measurement, so earlier saturation cannot change a later level's initial state. `/lightbench spikes 2 10` runs two edits per 20 ticks for 200 measured ticks. Use a disposable low-floor Superflat world; preparation verifies empty air below the roof and direct sky at its exterior.

Both modes now write raw integer-nanosecond tick JSON, wall-cap status, operation counts, the post-run completion drain, runtime/MOD provenance and independent roof replay/skylight checks. Incorrect light is retained with `roof_and_light_verified=false` and mismatch examples; it must be excluded from performance rankings. Tick work excludes server sleep and post-run validation. Optional observers can use `activeRate()` to measure workload-active client frames after settling; frame results remain separate from server MSPT.

Slow TPS/spike runs may use up to 20 times the requested nominal duration to
complete the same requested tick count. The raw report records this multiplier
and whether the cap was reached. Exclude capped runs from equal-work rankings.

## Bulk throughput benchmark

```text
/lightbench bulk [radius] [warmupRadius]
```

`bulk` preserves the older port's behavior: it submits one contiguous square and waits for lighting once at the end. This is useful as a queue-throughput stress test, but it is a different workload and should not be compared directly with `gen` latency. The old numeric form (`/lightbench 50 10`) remains available as an alias for bulk mode.

Other workloads are available through `/lightbench edits`, `/lightbench tps`, and `/lightbench spikes`.

## Result files

Every completed `gen`, `bulk` or `updates` run writes a versioned JSON file under the tested world's `lightbench-results` directory. The filename includes the UTC completion time, mode, detected engine and dimension. Existing files are never overwritten.

The JSON contains:

- The exact seed as a lossless string, dimension ID and provider, Lightbench version and benchmark plan.
- For `gen` and `bulk`, integer-nanosecond totals and every raw chunk batch, including its region, size, first and last chunk, `provideChunk` time, completion-barrier time and wall time.
- For `updates`, all measured raw submission, barrier and completion timings for every phase, plus the per-sample correctness marker and the exact light probes used by the run.
- Raw-derived nearest-rank p50, p95 and p99 summaries. The offline comparator recalculates them instead of trusting the recorded summaries.
- Minecraft, Forge and MCP versions; Java VM, heap limit, GC and performance-related JVM arguments; OS, logical processor count and the platform-provided CPU identifier when available.
- Integrated/dedicated server mode and server implementation class. Update results also record measurement-window GC deltas and Pulsar worker CPU time when available.
- Terrain type, generator options, structures setting and difficulty.
- The active mod list, versions, source filenames and SHA-256 hashes for file-backed mods.
- A combined SHA-256 fingerprint of the instance's benchmark-relevant config contents, without copying those values into the report.

Raw observations are stored in preallocated primitive arrays while the benchmark is running. JSON construction, mod/config hashing, console summaries and disk writing begin only after all measured phases have finished, so result-file work is not included in `total-until-lit` or update completion samples.

## Comparing saved runs

Copy the main JSON results you want to compare and their paired generation audit sidecars into one directory, then run the offline comparator from the Lightbench source directory:

```powershell
.\gradlew.bat compareBenchmarks "-PbenchmarkResults=C:\Benchmarks\lightbench-results"
```

The directory is searched recursively for main result JSON files; paired `*-gen-audit-*` sidecars are validated automatically and are not treated as standalone inputs. Individual files or multiple paths can also be supplied; quote the property when using Windows' semicolon path separator:

```powershell
.\gradlew.bat compareBenchmarks "-PbenchmarkResults=C:\Benchmarks\vanilla;C:\Benchmarks\pulsar"
```

Successful comparisons create a new timestamped directory under `build/lightbench-comparisons`. It contains:

- `comparison.csv`, with one row per run for `gen`/`bulk`, or one row per run and update phase for `updates`. Timing columns are recalculated from the raw samples and retain nanosecond units.
- `comparison.md`, with individual runs and a mode-specific engine summary. Multiple runs of the same engine are grouped using nearest-rank medians and a vanilla-relative speed ratio when Vanilla results are present.

The comparator is built from a separate offline-tool source set and is not included in the distributable Lightbench Mod JAR.

`BenchmarkCompare` handles `gen`, `bulk` and `updates`; it does not aggregate TPS or spike reports and it groups runs by engine ID. Keep Pulsar latest and release builds as separate variants in a stage-keyed external aggregator. The `bulk` workload remains a separate legacy square-generation test: it has no v3 support-halo/core-parity audit, and no bulk measurements are part of the current comparison.

Before writing either file, the comparator validates every result independently. For `gen` and `bulk`, it recalculates totals and percentiles from the raw batch and region samples. Audited generation runs must have one timestamp/engine/dimension-matched v3 sidecar; the comparator verifies engine readiness, scored coordinates, terrain/light hashes, and finalization counts/times against the main report. It compares all scored hashes across runs and refuses mixed legacy and audited protocols. For `updates`, it additionally verifies the fixed protocol, controlled-platform counts, engine-specific completion and light-reading adapters, phase order and positions, all declared sample ordinals and correctness markers, each timing interval, and all three raw-derived timing distributions. It then requires exact agreement on the schema, benchmark mode and plan, seed, dimension, applicable preflight data, Lightbench and game versions, JVM and machine details, world and server settings, config fingerprint, phase layout, and every non-engine mod. A mismatch exits without creating a report and lists each condition that differed.

Measurement-window GC deltas and Pulsar worker CPU time are reported but are not compatibility conditions: they are observations that can legitimately vary between otherwise equivalent repetitions. If a run suffered GC or is an obvious outlier, retain and disclose it; collect more repetitions instead of silently deleting inconvenient samples.

The comparator also refuses a run if its config fingerprint was unavailable, a file-backed mod could not be hashed, or a mod was loaded from an unpacked development directory. Use packaged JARs for publishable measurements; otherwise exact code equality cannot be established from the report.

Pulsar, Alfheim and Starlight are treated as the engine choices, so their mod entries may differ between engine groups. Repeated runs of one engine must still use exactly the same version and JAR hash. Other known-safe differences can be excluded explicitly with `-PbenchmarkIgnoreMods=id1,id2`, but doing so weakens the comparability check and should be disclosed with published results.

The config fingerprint covers the benchmark-relevant contents of the complete `config` directory. It excludes Cleanroom's `cleanroom_load_timings.dat`, which is a measured startup-time cache, and canonicalizes `splash.properties` so Forge's rewritten timestamp comment does not change the fingerprint; both rules are recorded in the result. All actual property values remain fingerprinted. When switching engines in one instance, retain every engine's config file and keep every other config file byte-for-byte identical for all runs; otherwise the comparator deliberately refuses the comparison.

## Fair-run checklist

For each engine under comparison:

1. Clone the same instance and world template. Keep Minecraft, Forge, Java, Lightbench, the world generator, configuration and non-engine mod JARs byte-for-byte identical; change only the light engine.
2. Use packaged JARs, not development directories. Retain every engine's config file in every cloned instance so the complete `config` directory has the same fingerprint.
3. Give every run the same JVM arguments, heap allocation and server mode. A dedicated server is preferable for publishable server-light results; if using an integrated server, use it for every engine and keep client activity identical. Keep the machine idle and use the same power/performance settings.
4. Restart Minecraft before each recorded repetition, let the built-in warmup finish, and do not interact with the game during measurement.
5. Collect at least three runs per engine; five or more is preferable for published graphs. Alternate the engine order between repetitions so heating, background activity and run order do not consistently favor one engine.
6. For `gen`, use a fresh world with the same fixed seed and compare only the measured `gen test`, not its warmup. Lightbench rejects an already-generated benchmark footprint, but a fresh clone also controls unrelated world state.
7. For `updates`, use equivalent disposable Superflat worlds and compare each named phase separately. Do not combine Sky increase/decrease or Block increase/decrease into one unexplained number.
8. Save the complete log and every JSON result, including outliers. Publish the raw files, hardware/JVM details, Lightbench commit or JAR hash, sample count and aggregation rule alongside graphs.

Keep the generated JSON files as the authoritative raw results. Use the comparator above before calculating additional tables or graphs. Do not mix modes in one comparison: `gen`, `bulk` and `updates` answer different questions.

Pulsar runs require a build whose global pending-light status remains true for both queued and already-dequeued worker tasks. Otherwise a completion barrier can return early and produce an invalid low time.

## License

Lightbench is licensed under LGPL-3.0. The original benchmark is credited to Spottedleaf.
