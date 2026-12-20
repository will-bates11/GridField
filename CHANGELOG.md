# Changelog

Notable changes to GridField are recorded here. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/). Version numbers match the app's `versionName`.

## [Unreleased]

## [1.11.1] - 2026-12-19

### Fixed

- The unit names beside a boundary no longer run over the line and its size mark when the boundary runs north to south.

## [1.11] - 2026-12-19

### Added

- Fire support lines and areas (FSCL, CFL, NFL, RFL, NFA, RFA, FFA) can carry an effective date-time group, with an end time if the period has one. It is shown under the label and saved in the mission file.

### Changed

- An axis of advance for the main attack now closes its shaft with a point inside the arrowhead, which tells it apart from a supporting attack.

## [1.10] - 2026-12-19

### Added

- The point symbol tables of MIL-STD-2525C in full: about 1,240 symbols, up from about 130. They cover warfighting (ground units, ground equipment, installations, air, space, sea surface, subsurface, and special operations), stability operations, emergency management, and signals intelligence.
- A search box in the symbol dialog narrows the list of the chosen category as you type.
- Mobility indicators for ground equipment symbols, chosen in the symbol dialog: wheeled, cross country, tracked, wheeled and tracked, towed, rail, over snow, sled, pack animals, barge, and amphibious. Towed sonar array codes typed by hand are drawn too.
- The fully capable and full to capacity statuses now show a green or blue bar under the frame.
- The rest of the standard's symbol text fields, under **More fields** in the symbol dialog: date-time group, altitude or depth, location, type, speed, reinforced or reduced, staff comments, evaluation rating, combat effectiveness, signature equipment, hostile equipment, IFF or SIF, and special headquarters. A country code is shown beside the frame and an order of battle can be set.
- Boundaries name the unit on each side and show a size mark across the line, repeated along a long boundary.
- An axis of advance can be given a width on the ground in meters, which it keeps as the map zooms.
- Violent and operational activity symbols carry the corner marks of the standard.

### Changed

- Joker and faker symbols use the friendly frame filled red, as the standard draws them, in place of the hostile frame.
- A contact point is a box on a stem with its number inside, a decision point is a star holding its number, and a coordination point is a crossed circle. Existing diagrams pick up the new shapes.
- Symbol icons and names now come from the tables of the open source [milsymbol](https://github.com/spatialillusions/milsymbol) project in place of hand drawing. Names in the symbol list changed to the standard's own, so "Infantry, mechanized" is now "Infantry Mechanized". Existing diagrams keep their symbols.
- Sea mines sit in an unfilled frame outlined in the color of their affiliation, and natural events are drawn with no frame, as the standard shows them.
- Symbol text now sits in the standard's five rows on each side of the frame, so designation and higher formation moved up slightly.
- Mission files gain optional entries for the new fields. Files from earlier versions open unchanged, and earlier versions ignore the new entries.

### Fixed

- The symbol code `S*G*IMF---` was listed as a medical facility. It is a nuclear energy facility in the standard and is now named and drawn as one. A hospital is `S*G*IXH---`, which is now in the list.
- The cruiser symbol showed CG, the guided missile cruiser, in place of CC.

## [1.9] - 2026-12-19

### Added

- A user guide in `docs/USER_GUIDE.md` that covers every feature, with screenshots.

### Changed

- The README now opens with screenshots, a feature list, and install steps. The detailed usage sections moved to the user guide.
- Satellite imagery in the 3D view is sharper on dense screens. The view now picks the imagery level that matches the screen's pixels, where deeper imagery exists. It downloads more imagery tiles than before. At the closest zoom the ground nearest the camera stays soft, because no deeper imagery exists to draw there.

## [1.8.1] - 2026-12-19

### Fixed

- Waypoints and other markers in the 3D view no longer fade as if hidden behind terrain when they stand on open ground and the view is tilted. Mission symbols now fade behind terrain the same way waypoints do.

## [1.8] - 2026-12-19

### Added

- Mission diagrams are shown in the 3D view. Lines, arrows, areas, and front line marks are draped on the terrain, and symbols and captions stand upright. Editing stays on the 2D map.

## [1.7] - 2026-12-19

### Changed

- The Satellite basemap loads imagery past level 19 where the imagery service has it, in both 2D and 3D, so the closest zoom levels are sharper in those places. Elsewhere the map keeps showing the deepest imagery available, as before. Both views share a record of where the deeper levels are missing, so those areas cost only a few extra requests.
- The 3D view redraws far less of the terrain while the map moves. Street names are now drawn above the grid and overlays instead of beneath them.

## [1.6] - 2026-12-19

### Added

- MIL-STD-2525C military symbols. Symbols are drawn from their 15 character symbol codes with standard frames and colors for friend, hostile, neutral, and unknown, echelon marks, headquarters, task force, and feint or dummy modifiers, anticipated, damaged, and destroyed status, and designation, higher formation, quantity, and additional information text. About 110 units, equipment, installations, air, sea, subsurface, special operations, and activity symbols are listed.
- Mission diagrams on the 2D map: lines, arrows, areas, freehand strokes, and text labels, which can be marked as control measures such as phase lines, boundaries, the FLOT, objectives, assembly areas, and axes of advance.
- A collapsible drawing toolbar with touch editing: tap to add points, drag to adjust, double-tap to finish, drag points and midpoints of a selected shape, and optional snapping to the 100 m or 10 m MGRS grid.
- Missions and courses of action that can be shown, hidden, renamed, and deleted independently.
- Mission packages: export and import of missions and waypoints as a single GeoJSON file or as KMZ.

### Changed

- A long-press on the map now offers a choice of what to add at that spot, with the waypoint first.


## [1.5] - 2026-12-19

### Changed

- The app now targets and compiles against Android 17 (SDK 37).
- The build moved to Android Gradle Plugin 9.5.3 and Gradle 9.9.4, using the plugin's built-in Kotlin support.
- Updated OkHttp to 5.5.1 and protobuf to 4.37.1.
- Building and testing now require JDK 21, so the tests can simulate current Android versions.
## [1.4.1] - 2026-12-19

### Changed

- Published APKs are now release builds signed with a permanent release key, and are no longer debuggable. Versions 1.3 and 1.4 were signed with debug keys, so they must be uninstalled before 1.4.1 can be installed. Later versions will install as normal updates.
## [1.4] - 2026-12-19

### Fixed

- Searching by a bare 100 km square, such as `31U DQ`, was rejected as an invalid reference. It now centers on the named square.
- Parcel requests identified the app as version 1.0. Every map request now sends the same identifier, built from the app version.

### Security

- Saved waypoints, imported overlays, settings, and map caches are excluded from cloud backup and from device-to-device transfer. On Android 12 and later, `allowBackup="false"` alone no longer prevented device transfer.

### Changed

- The app now builds with Android Gradle Plugin 8.13.2, Gradle 8.14.9, and Kotlin 2.3.21, and compiles against SDK 36. The target SDK stays at 35.
- Updated AndroidX Activity to 1.13.1 and Lifecycle to 2.11.1.

### Added

- Automated tests for MGRS search and formatting, GeoJSON, KML, and KMZ import, vector tile decoding, waypoint storage and export, the parcel query cache, settings persistence, and app startup.
- A CI workflow that runs the tests, lint, and a debug build on every push to `main`.

## [1.3] - 2026-12-19

First public release.

- MGRS grid overlay from grid zones down to 1 m spacing, with search by reference and a map-center and GPS readout at 4, 6, 8, or 10 digit precision.
- Street, satellite, and topographic basemaps, with close-up street detail drawn from OpenStreetMap vector tiles.
- 3D terrain view with elevation, and a bundled Mount Rainier preview that works offline.
- Saved waypoints with symbols, notes, and GeoJSON export.
- Public parcel overlays for Massachusetts, North Carolina, and King County, Washington, and OpenStreetMap landmark, road, and building overlays.
- KML, KMZ, and GeoJSON import.
- Cached basemap tiles, vector tiles, and parcel responses for offline use.

[Unreleased]: https://github.com/will-bates11/GridField/compare/v1.11.1...HEAD
[1.11.1]: https://github.com/will-bates11/GridField/compare/v1.11...v1.11.1
[1.11]: https://github.com/will-bates11/GridField/compare/v1.10...v1.11
[1.10]: https://github.com/will-bates11/GridField/compare/v1.9...v1.10
[1.9]: https://github.com/will-bates11/GridField/compare/v1.8.1...v1.9

[1.8.1]: https://github.com/will-bates11/GridField/compare/v1.8...v1.8.1

[1.8]: https://github.com/will-bates11/GridField/compare/v1.7...v1.8

[1.7]: https://github.com/will-bates11/GridField/compare/v1.6...v1.7

[1.6]: https://github.com/will-bates11/GridField/compare/v1.5...v1.6
[1.5]: https://github.com/will-bates11/GridField/compare/v1.4.1...v1.5
[1.4.1]: https://github.com/will-bates11/GridField/compare/v1.4...v1.4.1
[1.4]: https://github.com/will-bates11/GridField/compare/v1.3...v1.4
[1.3]: https://github.com/will-bates11/GridField/releases/tag/v1.3