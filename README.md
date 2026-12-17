[![Maven Central](https://img.shields.io/maven-central/v/dev.pon/fractional-indexing?label=Maven%20Central)](https://central.sonatype.com/artifact/dev.pon/fractional-indexing)

![JVM](https://img.shields.io/badge/-jvm-DB413D.svg?style=flat)
![Android](https://img.shields.io/badge/-android-6EDB8D.svg?style=flat)
![iOS](https://img.shields.io/badge/-ios-CDCDCD.svg?style=flat)
![macOS](https://img.shields.io/badge/-macos-111111.svg?style=flat)
![JS](https://img.shields.io/badge/-js-F8DB5D.svg?style=flat)
![wasmJS](https://img.shields.io/badge/-wasm--js-624FE8.svg?style=flat)

# Fractional Indexing for Kotlin

A Kotlin Multiplatform library that generates lexicographically sortable keys for application-defined ordering (e.g., drag-and-drop lists).
Each key is a canonical variable-length byte sequence ending in `0x80`. By generating new keys from neighboring items (`before` / `after` / `between`), most inserts can be handled without rewriting the entire list.

## Coordinates

- Group: `dev.pon`
- Artifact: `fractional-indexing`

## Installation

```kotlin
dependencies {
    implementation("dev.pon:fractional-indexing:<version>")
}
```

## Quick Start

```kotlin
import dev.pon.fractionalindexing.FractionalIndex
import dev.pon.fractionalindexing.FractionalIndexGenerator

val center = FractionalIndex.default()
val left = FractionalIndexGenerator.before(center)
val right = FractionalIndexGenerator.after(center)

val mid = FractionalIndexGenerator
    .between(left, right)
    .getOrThrow()

check(left < mid && mid < right)
```

## Example App

- A Kotlin Multiplatform example module is available at `example/`.
- Run the drag-and-drop list demo with `./gradlew :example:jvmRun`.

https://github.com/user-attachments/assets/a00a0391-5cf1-4a5f-a9e5-fe1e7ed80da6

## Extension API

```kotlin
import dev.pon.fractionalindexing.after
import dev.pon.fractionalindexing.before
import dev.pon.fractionalindexing.between

val center = FractionalIndex.default()
val left = center.before()
val right = center.after()
val mid = left.between(right).getOrThrow()
```

## Parse and Encode

```kotlin
val indexFromHex = FractionalIndex.fromHexString("7f80").getOrThrow()
val indexFromSortableBase64 = FractionalIndex.fromSortableBase64String("Us-").getOrThrow()
val indexFromBase64 = FractionalIndex.fromBase64String("f4A=").getOrThrow()

val rawBytes = indexFromHex.toByteArray()
val indexFromBytes = FractionalIndex.fromByteArray(rawBytes).getOrThrow()
val hex = indexFromHex.toHexString()                                  // "7f80"
val sortableBase64 = indexFromSortableBase64.toSortableBase64String() // "Us-"
val base64 = indexFromBase64.toBase64String()                         // "f4A="
```

`fromByteArray` / `fromHexString` / `fromSortableBase64String` / `fromBase64String` accept canonical library format only.
Ending with `0x80` is necessary but not sufficient: the first byte is also a format tag.
Malformed or non-canonical keys (for example `0080`, `ff80`, `0180`) return failure.
The existing `UByteArray` APIs (`bytes`, `fromBytes`, and `fromBytesOrThrow`) remain available but are deprecated.

## Notes

- `FractionalIndex` values are lexicographically comparable (`Comparable<FractionalIndex>`).
- `FractionalIndexGenerator.between(...)` accepts bounds in either order.
- `FractionalIndexGenerator.rebalance(...)` accepts either-side null endpoints for open-ended generation.
- `FractionalIndexGenerator.rebalance(count, null, null)` starts from `FractionalIndex.default()`.
- `FractionalIndexGenerator.rebalance(count, lowerEndpoint, upperEndpoint)` includes non-null endpoints in the returned list.
- When both endpoints are non-null, they must define a valid ascending sequence for `count`.
- Raw bytes preserve `FractionalIndex` order only under unsigned-lexicographic comparison. `ByteArray` is not `Comparable` in Kotlin, and signed `Byte` comparison does not preserve this order; compare `FractionalIndex` values instead.
- `toString()` is a debug representation. Use `toByteArray()`, `toHexString()`, `toSortableBase64String()`, or `toBase64String()` for serialization.
- `toSortableBase64String()` is a **library-specific encoding** that preserves sort order. Not a standard — see [`SortableBase64`](library/src/commonMain/kotlin/dev/pon/fractionalindexing/SortableBase64.kt) for the encoding specification.
- `toBase64String()` uses standard Base64 (RFC 4648) but does **not** preserve sort order.

## Public API Overview

- `FractionalIndex.default()`
- `FractionalIndex.fromByteArray(bytes)`
- `FractionalIndex.fromByteArrayOrThrow(bytes)`
- `FractionalIndex.fromHexString(hex)`
- `FractionalIndex.fromHexStringOrThrow(hex)`
- `FractionalIndex.fromSortableBase64String(str)`
- `FractionalIndex.fromSortableBase64StringOrThrow(str)`
- `FractionalIndex.fromBase64String(base64)`
- `FractionalIndex.fromBase64StringOrThrow(base64)`
- `FractionalIndex.toByteArray()`
- `FractionalIndex.toHexString()`
- `FractionalIndex.toSortableBase64String()`
- `FractionalIndex.toBase64String()`
- `FractionalIndexGenerator.before(index)`
- `FractionalIndexGenerator.after(index)`
- `FractionalIndexGenerator.between(left, right)`
- `FractionalIndexGenerator.betweenOrThrow(left, right)`
- `FractionalIndexGenerator.rebalance(count, lowerEndpoint, upperEndpoint)`
- `FractionalIndexGenerator.rebalanceOrThrow(count, lowerEndpoint, upperEndpoint)`
- `FractionalIndex.before()`
- `FractionalIndex.after()`
- `FractionalIndex.between(other)`
- `FractionalIndex.betweenOrThrow(other)`

## Versioning

This library follows [Semantic Versioning](https://semver.org/).

- Changes to the key format or generation algorithm that **break compatibility with previously generated keys** are treated as breaking changes (major version bump).
- Changes that only affect the exact canonical keys produced by future calls are not considered breaking as long as existing keys remain valid and continue to sort correctly.
- Algorithmic output changes may still be called out in release notes.

**Note:** Upgrading to a new major version may require migrating your existing database records to maintain the correct sort order.

## API Compatibility Check

- CI runs `./gradlew :library:checkKotlinAbi --no-configuration-cache` to detect binary-incompatible public API changes.
- When intentionally changing public API, regenerate the baseline with `./gradlew :library:updateKotlinAbi --no-configuration-cache` and commit the updated ABI dump files under `library/api/`.

## Gradle dependency locking

The library and example use strict dependency locking. To refresh both projects, keep the committed locks in place and run this command with Android SDK 36 installed.

```shell
./gradlew :library:dependencies :example:dependencies :library:testAndroidHostTest --write-locks --no-configuration-cache
```

The Android host test resolves `androidApis`, which the dependency reports alone can miss.
Use macOS to recreate the locks from scratch because Kotlin registers an additional SwiftPM configuration there.
CI checks fresh generation on macOS and an in-place update on Linux. Review and commit all changed `*.lockfile` files.

## Kotlin/JS and Wasm dependencies

Gradle generates the npm workspaces. After changing Kotlin, npm overrides or the project version, run
`./gradlew kotlinUpgradePackageLock kotlinWasmUpgradePackageLock --no-configuration-cache` and commit the changes under `kotlin-js-store/`.
The JS `package.json` files are generated copies for Renovate and Dependabot. Change dependencies in Gradle.

Renovate refreshes the JS lock weekly with the repository's seven-day minimum release age. The Wasm workspace has no external npm dependencies.
CI compares the JS manifests with Gradle's output and audits lock maintenance PRs for high and critical findings.

Run `./gradlew jsNodeTest wasmJsNodeTest jsBrowserTest --no-configuration-cache` to verify both locks. Playwright downloads Chromium on the first browser run.

## Performance Regression Check

- Deterministic key-size checks (`FractionalIndexGeneratorBenchmarkRegressionTest`) run in regular JVM tests.
- Wall-clock checks (`FractionalIndexGeneratorPerformanceRegressionTest`) are opt-in locally and remain merge-gating in CI.
- CI runs functional JVM tests separately, then runs the wall-clock check. An initial wall-clock failure is confirmed
  with one fresh measurement on a separate runner; the required job fails only when both measurements fail.
- The scheduled/manual performance observation workflow (`.github/workflows/perf-observation.yml`) runs the strict
  wall-clock budgets, confirms an initial failure on a separate runner, and archives each measurement's profile,
  memory observation, and test report. Setup failures or missing measurements fail the workflow.
- The workflow summary reads the measured values and budgets from the JVM test. The adjacent-major insertion
  and 260-key single-pivot rebalance have separate limits from the original five workloads.
- The mixed zero-count measurement rotates reversed endpoints at count zero among nine other requests
  with counts of 1, 2, 64 and 10,000. It reports the median over 31 rounds after 180 warm-up rounds.
  The test checks result sizes, but the zero-count timing is observation-only while CI samples accumulate.
- Run the JVM perf regression test locally with:
  - `./gradlew :library:jvmTest -PrunPerformanceTests=true --tests dev.pon.fractionalindexing.FractionalIndexGeneratorPerformanceRegressionTest --rerun-tasks --no-configuration-cache`
- Compare absolute timings on equivalent hardware; local results from different machines are observational.

## GitHub Actions dependencies

Use full release tags in workflow steps. GitHub resolves them to the commits in `.github/workflows/actions.lock`.
After adding or changing an action, run `gh actions-lock` from the repository root, review the workflow and lockfile changes together, then run `gh actions-lock --verify`.
Install the [GitHub CLI extension](https://github.com/github/gh-actions-lock) with `gh extension install github/gh-actions-lock`.

## License

Apache License 2.0. See [LICENSE](LICENSE).
