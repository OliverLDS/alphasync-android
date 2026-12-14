# AlphaSync Android

A read-only Kotlin and Jetpack Compose prototype for the Daily and 4H Strategy Libraries. Search by strategy or instrument, review published signals, and open any entry. Highlighted entries show their published equity curves. When point data is available, tap the fullscreen icon (**Expand chart**) for pinch-to-zoom and pan. The order of the highlighted entries comes from the published ranking. Percentages and other numbers are formatted for display using the phone's locale.

## Build and install on a phone

1. Open the [Android repository's Actions tab](https://github.com/OliverLDS/alphasync-android/actions) and choose **Android debug APK → Run workflow**. Check **Use bundled snapshots** for a deterministic offline test. Leave it unchecked to try the published sources with a bundled fallback. The Ubuntu runner installs the SDK packages, runs the JVM tests, and builds the APK.
2. Open the successful run and download **AlphaSync-debug.apk** under **Artifacts**. Open the downloaded APK on a phone running Android 8.0 or newer. If Android prompts you, allow app installs for the file manager or browser you used to open the APK. Debug builds from different runners may have different signing keys. If an update is rejected, uninstall the previous debug build and install the downloaded APK.
3. Open **Strategy** and search for **GLD**. Open **Buy-and-Hold · GLD** and check the curve, its coverage date, and the metrics and seasons. Go back, search for **ETH 4H**, and open **Adaptive Momentum · ETH/USDT-PERP**. Use the sort icon beside Search to order the current results by strategy name, instrument, or published Sharpe (missing values last). Sharpe is not recalculated onto a common window. In an offline fixture build, the Strategy list shows **Bundled snapshot**.

For an existing Linux build environment with JDK 17, Android SDK 35, Build Tools 35.0.0, and Gradle 8.11.1, the equivalent command is:

```sh
gradle --no-daemon -PfixtureOnly=true :app:testDebugUnitTest :app:assembleDebug
```

The data date on the list describes the library’s snapshot. Strategy detail reports the last date in the chart separately from the completed seasons used for selection metrics.

## Website beta install and update test

Run **Android local-signing test kit** in GitHub Actions with two consecutive version codes. CI tests the app and prepares two aligned, unsigned APKs. It exercises signing with a disposable key. Download the kit to your Mac and copy the SHA-256 of `SHA256SUMS` from the **Include portable Java for the signing Mac** step.

From a regular Terminal, run `./sign-release-test.command <manifest-sha256>`. The helper reads the release keystore password from your login Keychain and verifies both signed APKs against your release certificate. You can pass the downloaded ZIP or extracted folder as a second argument if it is outside Downloads. The signed files are in `release-test-apks/`. Pass `--output-name <version>` to keep a new test pair alongside the previous one.

Open **AlphaSync-install.apk** on the phone. If the debug prototype uses the same package, uninstall it first. Open AlphaSync and confirm the three destinations load. Then open **AlphaSync-update.apk** without uninstalling. Confirm Android offers an update, the version changes in **Settings → Apps → AlphaSync**, and all three destinations still open. Keep the signed APKs private until the install and update checks pass.

## Published beta smoke test

**Android published beta smoke** runs on Linux against the APKs already on the AlphaSync website. It verifies their hashes, package name, release signatures, SDK floor, and increasing version codes. It also checks the live Daily, 4H, Arena, and representative Research links using the app's parsers, plus offline reopening with a simulated network failure. The workflow does not build or upload an APK. To run the app tests alone, use `gradle --no-daemon -PliveSmoke=true :app:testDebugUnitTest`.

### Physical-phone checklist

Before publishing `0.6.0-beta.2`, Oliver reported that the in-place update, 4H offline reopening, bookmark persistence, and live Arena checks passed on his phone. Steps 1–3 are for future releases or other devices. First-draw timing for the current beta is still pending.

1. From [Download for Android](https://alphasync.pages.dev/android/), install the current beta over the previous signed beta. Confirm Android offers **Update** and **Settings → Apps → AlphaSync** shows `0.6.0-beta.2`. Install on a fresh device separately if available.
2. Online, open **Strategy** and choose a row with a chart icon for each timeframe (1D and 4H). Check that the native curve and published date appear. Open a 4H chart fullscreen to exercise full points. Check **AI Arena** for a published date and **Research** for the Inflation and Labor brief.
3. Reopen the same Daily and 4H charts immediately. Enable airplane mode, restart the app, and reopen those charts. The last published catalogs and visited curves should still appear with their original dates. If the curve changes to an SVG or fails to open, record that with the entry name.
4. On the website APK, use a screen recording to measure from tapping the row to the first visible curve for each open. Record the device and Android version, app version, Wi-Fi or cellular, tab, strategy and instrument, and the first-open, warm, and offline-after-restart times. A chart that falls back to the SVG should be marked **SVG**.
5. If a diagnostics-enabled build is already available, start `adb logcat -v threadtime -s AlphaSyncChart` before the same actions. Keep the `tap_to_chart_ms`, `source`, `read_ms`, `read_failed_ms`, `parse_ms`, and `path_prepare_ms` lines where present. The published APK uses screen-recorded timing because chart logging is disabled in that build.

## AI Arena

Tap **AI Arena** for the active-season paper simulation standings of the AI players. Deterministic backtests, including the multi-asset portfolios, are in **Strategy**. The Arena chart retains the published Passive Equal-Dollar Buy-and-Hold baseline. It uses native points when available and otherwise displays the published SVG.

AI Arena reads the release-scoped points, holdings and asset definitions linked by `/api/arena/latest.json`. Current positions are signed percentages of equity grouped by asset class, not pending targets. Older releases that omit positions are shown as unavailable, not flat. A first offline launch can use the bundled snapshot.

## Research Library pilot

Tap **Research** in the bottom navigation to browse plot thumbnails, titles, and coverage dates. **Inflation and Labor Dashboard** shows the latest and previous observations, their dates, and the published changes when its brief is available. Its shared data date reflects the slowest required series, and each row shows its own observation dates. **About this chart** opens the description. **View chart** loads the original SVG on demand, and **View brief** returns to the observations. Other plots open the published SVG with fullscreen zoom. The plot detail also links to its canonical page with **Open on web**.

The app reads the plot registry from `/api/research-library/latest.json`. The optional `brief_table` points to JSON schema 1.0. The app accepts release-scoped brief, thumbnail, and SVG paths from the same release as the registry and caches validated assets by URL. Missing or invalid briefs use the published SVG. The offline snapshot includes three plots and a clearly labeled example brief with synthetic observation values. A catalog can also link same-release `panel_charts`. The brief still opens first. Each panel downloads when expanded, preserves missing observations as gaps, and uses the published units and sources. The bundled pilot charts are labeled synthetic examples.

## Cache and bookmarks

Strategy, AI Arena, and Research show the last validated catalog while looking for a newer publication. A catalog's data date stays visible. An open detail keeps its catalog and chart references together until you go back. Equity charts share in-flight reads and use bounded memory and disk caches. Up to two saved 4H overviews warm in the background, and full points still load on demand when you expand a chart.

Use the bookmark icon in a detail and the **Saved** tab to find it again. Saved groups 1D and 4H Strategy entries, AI Arena players, and Research plots, reopening the same detail screens. The device remembers the published signal, season, or research observation date last seen for each saved item. A later publication can show a change when you return to the catalog. For a research chart with an older SVG-only catalog entry, the indicator uses its shared coverage date.

For device diagnostics, build with `-PchartDiagnostics=true` and capture `adb logcat -s AlphaSyncChart`. Compare `tap_to_chart_ms` on the first open, an immediate reopen, and the first open after a process restart. The trace also records memory, disk, network, or bundled reads, parse time, and plot-path preparation time.

## Published data and Daily discovery

The 4H tab fetches [the stable 4H library JSON](https://alphasync.pages.dev/generated/strategy-library/crypto-perpetual-4h/strategy-library-4h.json) directly. It uses `entries[].aggregate`. The Daily tab uses `entries[].selection` from the release-specific library JSON. Both use the corresponding `equity_curve` reference and `ranking.highlighted_entry_ids`.

The Daily tab discovers the active release through the stable `/api/strategy-library/latest.json` endpoint on `alphasync.pages.dev`. The v1 response shape is:

```json
{
  "schema_version": 1,
  "daily": "/generated/tradesimr/releases/<release-id>/strategy-library.json"
}
```

The publisher serves it with HTTP 200 and `Content-Type: application/json` at the same deployment that exposes the selected Daily JSON and its SVGs. The value comes from the active Arena registry’s `release_assets.strategy_library`. Referenced libraries and point assets use `application/json`, and SVG charts use `image/svg+xml`. The release path can change on each publish. The prototype accepts the current Daily JSON schema versions 1.0–1.2 and 4H versions 1.0–1.1.

The bundled fixture contains a six-entry subset of each AlphaSync publishing snapshot, including three highlighted entries per tab and their original SVGs. The Daily and 4H data are through 2026-12-04 and 2026-12-06 respectively. The fixture prunes unused fields and rewrites Daily chart paths for offline lookup. It preserves published metric values and highlight ordering. The app labels the snapshot and keeps each library's JSON and charts on the same source.

The app loads `equity_curve_points` schema 1.0 on demand for highlighted entries. Each series keeps its own UTC timestamps and gaps. The chart labels the published values as equity multiples and the selection table continues to use the library metrics. Missing or invalid point assets use the matching published SVG. The bundled snapshot includes full point files for all highlighted entries and overview files for all highlighted 4H entries. The 4H chart opens with its overview and loads full detail on expansion.

Parsed point files stay in memory for recently viewed charts. Published files are also kept in a 16 MiB disk cache keyed by their versioned URL. The renderer keeps the first, last, high, and low points in each screen column, and recalculates the visible columns when zoomed. Debug builds log read, parse, and plot path preparation times under the `AlphaSyncChart` tag.
