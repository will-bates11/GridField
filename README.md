# GridField

GridField is an Android map for finding, reading, and plotting Military Grid Reference System (MGRS) coordinates. It draws the MGRS grid over street, satellite, and topographic maps, shows the same ground in 3D, keeps waypoints, and builds mission diagrams with military symbols.

<p>
  <img src="docs/screenshots/mission-2d.jpg" width="200" alt="A brigade sector of a division attack drawn on satellite imagery with the MGRS grid">
  <img src="docs/screenshots/mission-3d.jpg" width="200" alt="The same sector draped on 3D terrain">
  <img src="docs/screenshots/mission-objective-2d.jpg" width="200" alt="Close-up of an objective, the main attack arrow, a target, and enemy units">
  <img src="docs/screenshots/mission-fires-3d.jpg" width="200" alt="A supporting attack, a restrictive fire area, and phase lines in 3D">
</p>
<p>
  <img src="docs/screenshots/mission-units.jpg" width="200" alt="Companies at their attack position behind the line of departure">
  <img src="docs/screenshots/mission-overview.jpg" width="200" alt="The whole 10 km division overlay">
  <img src="docs/screenshots/street-map.jpg" width="200" alt="Close-up street map with building outlines">
  <img src="docs/screenshots/terrain-preview.jpg" width="200" alt="Mount Rainier in the 3D terrain view">
</p>

The mission in these pictures is a made-up division attack over a 10 km square. It is in [docs/examples/iron-strike.geojson](docs/examples/iron-strike.geojson) and can be imported from the missions list.

## Features

- **MGRS grid and search.** The grid is drawn on the device from grid zones down to 1 m cells. Go to any grid zone, 100 km square, or numeric reference, and read the map center and your GPS position at 4, 6, 8, or 10 digits.
- **Three basemaps.** Street map with vector detail that stays crisp to the closest zoom, satellite imagery at the deepest level each place offers, and a topographic map.
- **3D terrain.** The basemap, grid, waypoints, and missions draped over real elevation, with tilt and rotation.
- **Waypoints.** Plot by long-press, at the map center, or at your GPS position, with a name, notes, and a symbol. Export as GeoJSON.
- **Mission diagrams.** MIL-STD-2525C unit symbols, phase lines, boundaries, objectives, axes of advance, and text, organized into missions that can be shown, hidden, exported, and imported.
- **Overlays.** Public parcels in three areas, OpenStreetMap landmarks, roads, and buildings, and your own KML, KMZ, and GeoJSON files.
- **Offline.** The grid, search, GPS, waypoints, missions, and imported files need no connection. Maps you have viewed are cached.

The [user guide](docs/USER_GUIDE.md) explains every feature, with screenshots.

## Install

Download the APK from the [latest release](https://github.com/will-bates11/GridField/releases/latest) and open it on a device running Android 8.0 or later. Android asks you to allow installing from the browser or file manager you used.

Releases from 1.4.1 on are signed with the same key, so a newer one installs over an older one and keeps your data. Each release lists the checksum of its APK and what changed. The full history is in [CHANGELOG.md](CHANGELOG.md).

## Build from source

1. Clone the repository and open it in an Android Studio release that supports Android Gradle Plugin 9.5.
2. Use JDK 21 as the Gradle JDK. The tests need Java 21 to simulate current Android versions. Install **Android SDK Platform 37**, **Android SDK Build-Tools 36.0.0**, and **Android SDK Platform-Tools** in SDK Manager.
3. Let Gradle sync, then run the `app` configuration on an Android 8.0 or later device or emulator. The first build needs access to Google Maven, Maven Central, and the Gradle distribution.

The Gradle wrapper is included. From a terminal with the Android SDK configured, run:

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

On Windows, use `gradlew.bat :app:assembleDebug`. Android Gradle Plugin signs debug builds using the local Android debug key. Debug builds are debuggable and are not meant for distribution.

The app compiles against and targets SDK 37, with a minimum SDK of 26. Changes between versions are listed in [CHANGELOG.md](CHANGELOG.md).

## Release builds

Published APKs are release builds signed with the project's release key. Android only installs an update over an existing app when both are signed with the same key, so the keystore must be kept and backed up for as long as the app is maintained.

To sign a release build, create `keystore.properties` in the project root. The file is ignored by Git and must never be committed, and the keystore itself should live outside the repository:

```properties
storeFile=C:/path/to/release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

Then build and check the signature:

```sh
./gradlew :app:assembleRelease
apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
```

Without `keystore.properties`, `:app:assembleRelease` produces `app-release-unsigned.apk`, which cannot be installed until it is signed. Code shrinking is disabled for release builds.

To cut a release: update `versionCode` and `versionName` in `app/build.gradle.kts`, move the Unreleased entries in `CHANGELOG.md` under the new version with its date, commit, and push a tag named for the version, such as `v1.11`. The [release workflow](.github/workflows/release.yml) then runs the tests and lint, builds and signs the APK, checks its certificate, and publishes the GitHub release with notes taken from that version's changelog section. A tag that does not match `versionName` is refused.

The workflow signs with four repository secrets: `KEYSTORE_BASE64` (the keystore file, base64 encoded), `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD`. Running it by hand from the Actions tab does everything except publish, which is a way to check the secrets.

## Tests

Local unit tests run on the JVM and need no device or emulator:

```sh
./gradlew :app:testDebugUnitTest
```

They cover MGRS search and formatting, GeoJSON parsing, vector tile decoding, grid snapping, military symbol codes and drawing, the mission file format, the 3D mission scene, and the record of where deep satellite imagery exists. KML, KMZ, and GeoJSON import, waypoint and mission storage and export, the parcel query cache, and settings persistence run against the Android framework through [Robolectric](https://robolectric.org/), which downloads its Android runtime from Maven Central on first use. Parcel tests use canned provider responses, so no test contacts a map service. The map views, the 3D terrain view, and live tile downloads are not covered by automated tests.

Run the same checks as CI before pushing:

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

## Grid, coverage, and data

The app uses Kotlin, Android Views, an AndroidX ViewModel, osmdroid for the 2D map, MapLibre GL JS in a WebView for the 3D view, and the official NGA MGRS Android library.

The NGA Android tile renderer draws transparent grid tiles locally. Its standard zoom bands transition from grid zones to 100 km squares, then 10 km, 1 km, 100 m, 10 m, and 1 m spacing. Labels appear where the tile scale leaves room. The NGA library supplies MGRS parsing, UTM conversion, zone bounds, and line and label geometry. Search centers on a point in the referenced cell, including cells clipped by zone boundaries. This NGA version supports the UTM portion of MGRS from 80°S to 84°N. Polar UPS references are outside this app's coverage.

Public parcels are available in the configured areas from **MassGIS** (Massachusetts), **NC OneMap** (North Carolina), and **King County GIS** (Washington). Enable parcels at zoom 15 or higher. The endpoint URLs, coverage envelopes, and attribute mappings live in `app/src/main/assets/parcel_sources.json`. Add another compatible ArcGIS FeatureServer polygon layer by supplying an HTTPS URL ending in its layer number, a WGS 84 bounding box in west/south/east/north order, its object ID field, and public field mappings. The app sends bounded, paginated spatial queries only for visible coverage. Parcel limits and provider errors appear in the map status line.

The OSM overlays read the public [OpenStreetMap Shortbread vector tiles](https://vector.openstreetmap.org/shortbread_v1/tilejson.json), with [VersaTiles](https://tiles.versatiles.org/tiles/osm/tiles.json) as a fallback. Landmarks and roads appear from zoom 13, and buildings from zoom 15. The service controls which features and attributes are included. Basemaps are [OpenStreetMap](https://www.openstreetmap.org/copyright), [Esri World Imagery](https://www.arcgis.com/home/item.html?id=10df2279f9684e4a9f6a7f08febac2a9), and [OpenTopoMap](https://opentopomap.org/about). Basemap overzoom uses available parent tiles, with a maximum app zoom of 22.

The 3D view takes elevation from [Mapzen Terrain Tiles and source contributors](https://registry.opendata.aws/terrain-tiles/). Its bundled Mount Rainier preview uses imagery from [USDA and USGS The National Map](https://basemap.nationalmap.gov/arcgis/rest/services/USGSImageryOnly/MapServer). The license of the bundled MapLibre GL JS 5.24.0 is in `app/src/main/assets/terrain/MAPLIBRE-LICENSE.txt`.

Mission diagrams are stored on the device as one GeoJSON file per mission. The symbol list holds the point symbol tables of MIL-STD-2525C, about 1,240 symbols.

### Symbol data

The symbol icons and names are generated from [milsymbol](https://github.com/spatialillusions/milsymbol) and [mil-std-2525](https://github.com/spatialillusions/mil-std-2525) by Måns Beckman, both MIT licensed. The generated file is checked in at `app/src/main/resources/org/gridfield/app/symbology/symbols.tsv`, so building the app needs neither Node.js nor those packages. To regenerate it after changing the pinned versions in `tools/symbols/package.json`:

```sh
cd tools/symbols
npm ci
npm run generate
```

## Offline

Visit the needed area and zoom levels while connected with the desired layers enabled. The app caches ordinary basemap tile requests, OSM vector tiles, and recent parcel responses. **Use cached map data only** disables new network requests from the map and its layer repository. Cached content is subject to provider coverage, cache limits, and eviction. A fresh installation ships without a basemap bundle. Grid drawing, MGRS conversion and search, device GPS, saved waypoints, and imported overlays work independently of the basemap.

The app queries map services with the map viewport while the relevant layers are enabled. GPS is read in the foreground only. Imports stay in app storage.

## License

GridField is released under the [MIT License](LICENSE). Map data and imagery belong to their providers and are credited on the map. Notices for bundled third party work are in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
