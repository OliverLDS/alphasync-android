# AlphaSync Android

A read-only Kotlin and Jetpack Compose prototype for the Daily and 4H Strategy Libraries. Search by strategy or instrument, open a highlighted entry, and view the published equity SVG and selection metrics. The order of the highlighted entries comes from the published ranking. Percentages and other numbers are formatted for display using the phone's locale.

## Build and install on a phone

1. Open the [Android repository's Actions tab](https://github.com/OliverLDS/alphasync-android/actions) and choose **Android debug APK → Run workflow**. Check **Use bundled snapshots for both libraries** for a deterministic offline test. Leave it unchecked to try the published sources with a bundled fallback. The Ubuntu runner installs the SDK packages, runs the JVM tests, and builds the APK.
2. Open the successful run and download **AlphaSync-debug.apk** under **Artifacts**. Open the downloaded APK on a phone running Android 8.0 or newer. If Android prompts you, allow app installs for the file manager or browser you used to open the APK. Debug builds from different runners may have different signing keys. If an update is rejected, uninstall the previous debug build and install the downloaded APK.
3. Launch **AlphaSync**, choose **Daily**, and open **Buy-and-Hold · GLD** in the fixture. Check the equity curve, the completed seasons, and the selection metrics. Go back, switch to **4H**, and open **Adaptive Momentum · ETH/USDT-PERP**. Try searching for an instrument and returning from detail with Android's Back gesture. In an offline fixture build, both tabs should show **Bundled snapshot** even in airplane mode.

For an existing Linux build environment with JDK 17, Android SDK 35, Build Tools 35.0.0, and Gradle 8.11.1, the equivalent command is:

```sh
gradle --no-daemon -PfixtureOnly=true :app:testDebugUnitTest :app:assembleDebug
```

## Published data and Daily discovery

The 4H tab fetches [the stable 4H library JSON](https://alphasync.pages.dev/generated/strategy-library/crypto-perpetual-4h/strategy-library-4h.json) directly. It uses `entries[].aggregate`. The Daily tab uses `entries[].selection` from the release-specific library JSON. Both use the corresponding `equity_curve` reference and `ranking.highlighted_entry_ids`.

The web publisher currently supplies the Daily path through the Hugo data registry used by the Strategy Library template. The Android client needs the web repo to also publish a stable, public HTTPS JSON document at `/api/strategy-library/latest.json` on `alphasync.pages.dev`. The v1 contract is:

```json
{
  "schema_version": 1,
  "daily": "/generated/tradesimr/releases/<release-id>/strategy-library.json"
}
```

Publish it with HTTP 200 and `Content-Type: application/json` at the same deployment that exposes the selected Daily JSON and its SVGs. Generate the value from the active Arena registry's `release_assets.strategy_library`. Set the pointer to revalidate or use a short cache lifetime, and keep its target assets reachable for the lifetime of cached pointers. Serve the referenced library as `application/json` and charts as `image/svg+xml`. The release path can change on each publish. The prototype accepts the current Daily JSON schema versions 1.0–1.2 and 4H versions 1.0–1.1.

The bundled fixture contains a six-entry subset of each AlphaSync publishing snapshot, including three highlighted entries per tab and their original SVGs. The Daily and 4H data are through 2026-12-04 and 2026-12-05 respectively. The fixture prunes unused fields and rewrites Daily chart paths for offline lookup. It preserves published metric values and highlight ordering. The app labels the snapshot and keeps each library's JSON and charts on the same source.
