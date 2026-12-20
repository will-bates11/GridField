# GridField

GridField is an Android map for finding, reading, and displaying Military Grid Reference System coordinates. It uses Kotlin, Android Views, an AndroidX ViewModel, osmdroid, MapLibre GL JS for the 3D view, and the official NGA MGRS Android library.

## Build and install

1. Open the extracted `GridField` directory in an Android Studio release that supports Android Gradle Plugin 9.5.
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

To cut a release: update `versionCode` and `versionName` in `app/build.gradle.kts`, move the Unreleased entries in `CHANGELOG.md` under the new version, run the tests, lint, and release build, then tag the commit and attach the signed APK to the GitHub release.

## Tests

Local unit tests run on the JVM and need no device or emulator:

```sh
./gradlew :app:testDebugUnitTest
```

They cover MGRS search and formatting, GeoJSON parsing, vector tile decoding, and the coordinate and area models. KML, KMZ, and GeoJSON import, waypoint storage and export, the parcel query cache, and settings persistence run against the Android framework through [Robolectric](https://robolectric.org/), which downloads its Android runtime from Maven Central on first use. Parcel tests use canned provider responses, so no test contacts a map service. The map views, the 3D terrain view, and live tile downloads are not covered by automated tests.

Run the same checks as CI before pushing:

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

## Use the map

- Drag to pan, pinch or use the zoom controls, and twist with two fingers to rotate. Tap **N** to return to north up.
- Search by MGRS grid-zone designator, square ID, or numeric reference. For example, enter `31U DQ 48251 11932` to find the Eiffel Tower. Spaces and lowercase letters are accepted.
- Tap the location control and grant approximate or precise Android location access. The GPS display shows available estimated accuracy. Moving the map manually stops camera follow. Tap the center or GPS coordinate to copy it.
- Use **Layers** to choose a basemap and toggle the grid, parcels, OSM landmarks, roads, buildings, or imported overlays. Coordinate precision is selectable at 4, 6, 8, or 10 digits, corresponding to 1 km, 100 m, 10 m, or 1 m cells. Coordinate precision describes grid size. The GPS accuracy estimate is shown separately.
- Tap a rendered parcel, road, building, landmark, or imported shape for its available attributes. Enable **Owner and acreage on labels** to include these fields on parcel labels when available and when zoomed in.
- Choose **Import KML, KMZ or GeoJSON** from **Layers**. Files are copied into app storage and work offline. Imports support point, line, polygon, and multipart features, including polygon holes. KML NetworkLinks, imagery, custom styles, and 3D models are outside the supported geometry types. Imports are limited to 12 MiB unpacked, 3,500 features, and 100,000 vertices per file.

## Close-up street detail

- Select **Street map** in **Layers** and zoom in. From zoom 15 through zoom 22, roads and building outlines are redrawn from OpenStreetMap vectors at the scale of the screen. Named streets, paths, parks, water, and house numbers are shown where the source contains them.
- Tap the grid spacing pill to hide or restore the MGRS grid. Street mode softens the grid at close zoom so it does not overpower the streets and buildings. Satellite and topographic views keep their imagery and gain readable street labels at close zoom where vector data is available.
- The map caches street vectors during normal use. A cached street tile can be zoomed in again offline without downloading a larger image. The ordinary raster map remains available as a fallback where street vectors are unavailable.

OpenStreetMap coverage, address mapping, and satellite image resolution vary by location. Higher zoom redraws the available vectors more clearly while aerial imagery retains its provider's original resolution.

## 3D terrain

- Tap **3D** on the map to switch to a perspective view at the current center and zoom. Use the **Tilt** slider or a two-finger tilt gesture. The compass resets the heading. Tap **2D** to return to the planar map at the current view.
- The 3D view uses actual elevation tiles, with the selected basemap and NGA grid draped over the terrain. Close-up Street map views use the same street vector data and draw labels at the visible scale. MGRS search, the map-center readout, foreground GPS, waypoint editing, and configured overlays are available in both modes.
- The Satellite basemap uses the most detailed imagery the service offers at each location, in both 2D and 3D. Many towns have imagery one to three levels deeper than the standard map, which stays sharp at the closest zoom. Where no deeper imagery exists, the closest zoom levels enlarge the last available level and look soft.

- Tap **Explore Mount Rainier** for a bundled set
 of real elevation and aerial imagery tiles. The preview works without internet access. **Return to map** restores the previous 3D camera.
- Away from the preview, the 3D renderer uses a separate cache for visited imagery and elevation tiles. Grid rendering, MGRS coordinates, and saved waypoints work independently of those tile downloads. The app returns to 2D if Android System WebView cannot start its WebGL renderer.

The preview imagery is from [USDA and USGS The National Map](https://basemap.nationalmap.gov/arcgis/rest/services/USGSImageryOnly/MapServer). Elevation tiles are from [Mapzen Terrain Tiles and source contributors](https://registry.opendata.aws/terrain-tiles/). The bundled MapLibre GL JS 5.24.0 license is in `app/src/main/assets/terrain/MAPLIBRE-LICENSE.txt`.

## Saved waypoints

- Long-press the map and choose **Waypoint** to plot one. To plot at a searched MGRS reference, go to the reference and choose **Points → Mark map center**. **Mark GPS position** is available when the app has a recent location fix.
- Add an optional name and notes, then choose a symbol. The palette includes a pin, trailhead, camp, shelter, water, hazard, first aid, parking, and viewpoint. Symbols remain upright as the map rotates, and names appear when zoomed in.
- Tap a marker or open it from **Points** to view or copy its coordinates, go to it, edit it, or delete it. **Layers → Saved waypoints** controls visibility.
- Choose **Points → Export GeoJSON** to save a standard GeoJSON FeatureCollection with WGS 84 coordinates, names, notes, and symbol identifiers. Waypoints are stored on the device and work without internet access.

## Mission diagrams and military symbols

The pencil button at the lower left of the map opens a toolbar for building mission diagrams on the 2D map. Each mission or course of action is its own diagram that can be shown or hidden.

- **Symbols.** Choose the symbol tool and tap the map. Pick the affiliation (friend, hostile, neutral, unknown), a category and symbol, and for units the echelon, headquarters, task force, and feint or dummy modifiers. Status can be present, anticipated (dashed frame), damaged, or destroyed. Designation, higher formation, quantity, and additional information are drawn around the frame. Any 15 character MIL-STD-2525C symbol code can also be typed directly. Control points such as checkpoints and contact points are in the last category.
- **Lines, arrows, and areas.** Choose a tool and tap the map to add points. Drag the last point to adjust it, and double-tap or press the check button to finish. The freehand button lets one finger draw the shape instead. After finishing, pick what the shape is (phase line, boundary, FLOT, line of departure, objective, assembly area, engagement area, axis of advance, direction of attack, and others), its affiliation, whether it is planned (dashed), and a label.
- **Text.** The text tool places a label at the tapped location.
- **Editing.** With no tool active, tap a symbol or shape to select it. Drag a symbol or label to move it. Drag a shape's points to move them, drag a midpoint to add a point, or tap a point and use the remove button to delete it. The pencil in the bar reopens the item's details and the trash button deletes it.
- **Snap.** While a tool is active, the snap button cycles between off, the 100 m MGRS grid, and the 10 m grid for new and moved points.
- **Gestures.** One finger pans and two fingers zoom as usual. Taps only add points while a drawing tool is selected, and a long-press on the map offers to start a waypoint, symbol, line, arrow, area, or label at that spot.
- **Missions.** The layers button in the toolbar lists the missions, with a switch for each one's visibility. The selected mission receives new symbols and drawings. Missions can be added, renamed, zoomed to, exported, and deleted there.
- **3D.** Visible missions are also shown in the 3D view. Lines, arrows, and areas follow the terrain, and symbols and captions stand upright. Symbols stay visible when terrain is in front of them. Diagrams are drawn and edited on the 2D map.
- **Export and import.** A mission package holds the chosen missions and all saved waypoints. **GeoJSON** writes one FeatureCollection in which every feature carries its mission, its kind, its symbol code, and the MGRS reference of its location. **KMZ** writes a `doc.kml` that other map tools can display, plus the same GeoJSON so GridField can restore everything. Import a package from the missions list or with **Import KML, KMZ or GeoJSON** in **Layers**. Imported missions are added as new copies, and waypoints already on the device are not duplicated.

Mission files are stored on the device, one GeoJSON file per mission. The symbol set is a core subset of MIL-STD-2525C.


## Grid, coverage, and data


The NGA Android tile renderer draws transparent grid tiles locally. Its standard zoom bands transition from grid zones to 100 km squares, then 10 km, 1 km, 100 m, 10 m, and 1 m spacing. Labels appear where the tile scale leaves room. The NGA library supplies MGRS parsing, UTM conversion, zone bounds, and line and label geometry. Search centers on a point in the referenced cell, including cells clipped by zone boundaries. This NGA version supports the UTM portion of MGRS from 80°S to 84°N. Polar UPS references are outside this app's coverage.

Public parcels are available in the configured areas from **MassGIS** (Massachusetts), **NC OneMap** (North Carolina), and **King County GIS** (Washington). Enable parcels at zoom 15 or higher. The endpoint URLs, coverage envelopes, and attribute mappings live in `app/src/main/assets/parcel_sources.json`. Add another compatible ArcGIS FeatureServer polygon layer by supplying an HTTPS URL ending in its layer number, a WGS 84 bounding box in west/south/east/north order, its object ID field, and public field mappings. The app sends bounded, paginated spatial queries only for visible coverage. Parcel limits and provider errors appear in the map status line.

The OSM overlays read the public [OpenStreetMap Shortbread vector tiles](https://vector.openstreetmap.org/shortbread_v1/tilejson.json), with [VersaTiles](https://tiles.versatiles.org/tiles/osm/tiles.json) as a fallback. Landmarks and roads appear from zoom 13, and buildings from zoom 15. The service controls which features and attributes are included. Basemaps are [OpenStreetMap](https://www.openstreetmap.org/copyright), [Esri World Imagery](https://www.arcgis.com/home/item.html?id=10df2279f9684e4a9f6a7f08febac2a9), and [OpenTopoMap](https://opentopomap.org/about). Basemap overzoom uses available parent tiles, with a maximum app zoom of 22.

## Offline

Visit the needed area and zoom levels while connected with the desired layers enabled. The app caches ordinary basemap tile requests, OSM vector tiles, and recent parcel responses. **Use cached map data only** disables new network requests from the map and its layer repository. Cached content is subject to provider coverage, cache limits, and eviction. A fresh installation ships without a basemap bundle. Grid drawing, MGRS conversion and search, device GPS, saved waypoints, and imported overlays work independently of the basemap.

The app queries map services with the map viewport while the relevant layers are enabled. GPS is read in the foreground only. Imports stay in app storage.
