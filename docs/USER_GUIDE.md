# GridField user guide

This guide covers every feature of the app. For installing and building, see the [README](../README.md).

## Contents

- [The screen](#the-screen)
- [Moving around](#moving-around)
- [Finding a grid reference](#finding-a-grid-reference)
- [Your location](#your-location)
- [Layers and settings](#layers-and-settings)
- [The MGRS grid](#the-mgrs-grid)
- [Basemaps](#basemaps)
- [Overlays](#overlays)
- [Importing map files](#importing-map-files)
- [Waypoints](#waypoints)
- [3D terrain](#3d-terrain)
- [Mission diagrams](#mission-diagrams)
- [Working offline](#working-offline)
- [Limits and coverage](#limits-and-coverage)
- [Privacy](#privacy)

## The screen

<img src="screenshots/mission-2d.jpg" width="270" alt="The 2D map with a brigade sector of a mission diagram on satellite imagery">

From top to bottom:

- **Points** opens the saved waypoints. **Layers** opens the basemap, grid, overlay, import, and offline settings.
- **Go to MGRS** takes a grid reference. **Go** moves the map there.
- **2D** and **3D** switch between the flat map and the terrain view.
- The **grid pill** under the switch shows the current grid spacing, such as *1 km grid*. Tap it to hide or show the grid.
- **N** turns the map back to north up.
- The **pencil** at the lower left opens the mission drawing tools.
- **+** and **−** zoom. The **location button** below them finds and follows your position.
- The line across the bottom of the map credits the map data in view.
- **CENTER** is the grid reference under the crosshair in the middle of the map. **GPS** is your own position with its estimated accuracy. Tap either reference to copy it.
- The badge reads **ONLINE**, **LIMITED** when the connection is not confirmed, or **OFFLINE** when the app is set to use cached data only.


## Moving around

- Drag with one finger to pan.
- Pinch, or use **+** and **−**, to zoom. The map zooms in as far as level 22.
- Twist with two fingers to rotate. Tap **N** to return to north up.
- Long-press the map to start something at that spot: a waypoint, a military symbol, a line, an arrow, an area, or a text label.
- Tap a parcel, road, building, landmark, or imported shape to read its attributes.

## Finding a grid reference

Type a reference in **Go to MGRS** and tap **Go**. Any of these work:

| What you type | Where the map goes |
| --- | --- |
| `31U` | The grid zone |
| `31U DQ` | The 100 km square |
| `31U DQ 48 11` | A 1 km cell |
| `31U DQ 48251 11932` | A 1 m cell (this one is the Eiffel Tower) |

Spaces and lowercase letters are accepted. The map centers on a point inside the cell you named, including cells cut short by a zone boundary.

## Your location

Tap the location button and allow approximate or precise location access. The map moves to your position and follows it. Panning the map by hand stops the following, and tapping the button again resumes it.

The **GPS** line shows your reference and the accuracy the device estimates, such as *±5 m*. Location is read only while the app is on screen.

## Layers and settings

<img src="screenshots/layers.jpg" width="270" alt="The Layers and settings dialog">

**Layers** holds, in order:

- **Base map**: Street map, Satellite, or Topographic.
- **MGRS**: the grid switch and the coordinate precision.
- **Overlays**: public parcels, OSM landmarks, roads, and buildings, imported overlays, saved waypoints, and parcel labels.
- **Owner and acreage on labels**: adds those fields to parcel labels where the source publishes them.
- **Import KML, KMZ or GeoJSON**, and the list of files already imported.
- **Use cached map data only**: stops all new downloads.

## The MGRS grid

The grid is drawn on the device and needs no connection. As you zoom in it steps from grid zones to 100 km squares, then 10 km, 1 km, 100 m, 10 m, and 1 m lines. Labels appear where there is room for them.

**Coordinate precision** sets how many digits the readouts show:

| Digits | Cell size |
| --- | --- |
| 4 | 1 km |
| 6 | 100 m |
| 8 | 10 m |
| 10 | 1 m |

Precision describes the size of the cell that is named. It says nothing about how accurate the GPS fix is, which is shown separately.

## Basemaps

| Street map | Topographic |
| --- | --- |
| <img src="screenshots/street-map.jpg" width="270" alt="Street map close up with building outlines and street names"> | <img src="screenshots/topographic.jpg" width="270" alt="Topographic map of a town"> |

- **Street map.** From zoom 15, roads and building outlines are redrawn from OpenStreetMap vector data at the scale of the screen, so they stay crisp as you zoom. Named streets, paths, parks, water, and house numbers are shown where the data has them. The grid is softened at close zoom so it does not overpower the streets.
- **Satellite.** Uses the most detailed imagery the service offers at each place. Many towns have imagery one to three levels deeper than the standard map, which stays sharp at the closest zoom. Elsewhere the closest zoom levels enlarge the last level available and look soft. Street names are drawn over the imagery at close zoom where vector data is available.
- **Topographic.** Contours, relief shading, and trail detail from OpenTopoMap, with street names added at close zoom.

## Overlays

- **Public parcels** are available in Massachusetts (MassGIS), North Carolina (NC OneMap), and King County, Washington. Turn them on at zoom 15 or closer. Limits and provider errors are reported in the status line on the map.
- **OSM landmarks** and **OSM roads** appear from zoom 13, and **OSM buildings** from zoom 15.
- **Imported overlays** shows or hides everything you have imported.
- **Saved waypoints** shows or hides your waypoints.

Tap any drawn feature to see the attributes its source publishes.

## Importing map files

Choose **Layers**, then **Import KML, KMZ or GeoJSON**, and pick a file. The file is copied into the app, so it keeps working offline and after the original is deleted.

- Points, lines, polygons, and multipart features are supported, including polygons with holes.
- KML network links, image overlays, custom styles, and 3D models are not drawn.
- A file can be up to 12 MiB unpacked, with up to 3,500 features and 100,000 vertices.
- A mission package made by GridField is recognized and imported as missions. See [Mission diagrams](#mission-diagrams).

## Waypoints

| Waypoint list | One waypoint |
| --- | --- |
| <img src="screenshots/waypoints.jpg" width="270" alt="The waypoint list"> | <img src="screenshots/waypoint-detail.jpg" width="270" alt="A waypoint's details"> |

**Adding one**

- Long-press the map and choose **Waypoint**.
- To mark an exact reference, go to it with **Go to MGRS**, then choose **Points**, then **Mark map center**.
- **Points**, then **Mark GPS position**, marks where you are. It needs a recent location fix.

Give the waypoint an optional name and notes, and pick a symbol: pin, trailhead, camp, shelter, water, hazard, first aid, parking, or viewpoint. Symbols stay upright as the map rotates, and names appear when you zoom in.

**Using one**

Tap a marker on the map, or pick it from **Points**, to copy its coordinates, go to it, edit it, or delete it.

**Exporting**

**Points**, then **Export GeoJSON**, saves all waypoints as a standard GeoJSON file with WGS 84 coordinates, names, notes, and symbol names. Waypoints are stored on the device and work without a connection.

## 3D terrain

| Terrain preview | A mission in 3D |
| --- | --- |
| <img src="screenshots/terrain-preview.jpg" width="270" alt="Mount Rainier in the 3D view"> | <img src="screenshots/mission-3d.jpg" width="270" alt="A brigade sector of a mission diagram draped on terrain"> |

Tap **3D** to see the same place in perspective, with the basemap and the grid draped over real elevation. Tap **2D** to go back to the flat map at the same view.

- **Tilt** with the slider or by dragging two fingers up and down. The steepest tilt is 72 degrees.
- **Rotate** by twisting two fingers. The compass turns with the view, and tapping it returns to north up.
- Search, the center readout, GPS, waypoints, overlays, and missions all work in 3D. Long-press places a waypoint.
- Markers and symbols that are behind a ridge are faded, so you can tell what is out of sight.
- **Explore Mount Rainier** opens a bundled set of real elevation and aerial imagery that works with no connection. **Return to map** goes back to where you were.

The 3D view needs Android System WebView with WebGL. If that cannot start, the app returns to 2D.

## Mission diagrams

<img src="screenshots/mission-tools.jpg" width="270" alt="The mission drawing tools on the left edge of the map">

The pictures in this section come from one example, a made-up division attack over a 10 km square with boundaries from division down to battalion, phase lines, fire support measures, objectives, and the units of both sides. The file is [examples/iron-strike.geojson](examples/iron-strike.geojson). To look at it on your own device, copy it over and use **Import a mission package** in the missions list.

| The whole 10 km area | One brigade sector | Close to an objective |
| --- | --- | --- |
| <img src="screenshots/mission-overview.jpg" width="250" alt="The whole division overlay at once"> | <img src="screenshots/mission-2d.jpg" width="250" alt="The eastern brigade sector"> | <img src="screenshots/mission-objective-2d.jpg" width="250" alt="An objective with the head of the main attack arrow, a target, and enemy units"> |

Symbols and labels keep the same size on screen at every zoom, so a whole division area is crowded on a phone and reads best a sector at a time.

| Units at the line of departure | Fire support measures |
| --- | --- |
| <img src="screenshots/mission-units.jpg" width="270" alt="Companies in an attack position with a start point, a passage point, and the line of departure"> | <img src="screenshots/mission-fires-2d.jpg" width="270" alt="A supporting attack beside a restrictive fire area and a coordinated fire line with their effective times"> |

The pencil at the lower left opens the drawing tools. Each mission or course of action is a separate diagram that can be shown or hidden. From the top, the tools are: symbol, line, arrow, area, text, delete, missions, and hide tools.

### Symbols

<img src="screenshots/symbol-picker.jpg" width="270" alt="Choosing a military symbol">

Choose the symbol tool and tap the map. Then pick:

- **Affiliation**: friend, hostile, neutral, or unknown.
- **Category and symbol**: ground units, ground equipment, installations, air, space, sea surface, subsurface, special operations, stability operations, emergency management, and signals intelligence. Control points such as checkpoints and contact points are in the last category. Some categories hold hundreds of symbols, so type a word or two in **Search this category** to narrow the list, such as "mortar" or "engineer bridge".

- **For units**: echelon, headquarters, task force, and feint or dummy.
- **For ground equipment**: a mobility indicator under the frame, such as wheeled, tracked, towed, or rail.
- **Status**: present, anticipated (dashed frame), damaged (slash), or destroyed (cross). Fully capable adds a green bar under the frame and full to capacity adds a blue one.
- **Text around the frame**: designation, higher formation, quantity, and additional information.
- **More fields**: tick this for the rest of the standard's text fields, which stack in rows on each side of the frame. They are date-time group, altitude or depth, location, type, and speed on the left, and reinforced or reduced, staff comments, evaluation rating, combat effectiveness, signature equipment, hostile equipment, and IFF or SIF on the right. A special headquarters name is drawn inside the frame in place of the icon. A two letter country code is shown at the upper right, and the order of battle is stored in the symbol code.

Any 15 character MIL-STD-2525C symbol code can be typed directly with **Enter a symbol code**.

Most control points are a pointed box holding their abbreviation, with the designation beside it. A contact point is a box on a stem with its number inside, a decision point is a star holding its number, and a coordination point is a crossed circle with no text.

Violent and operational activities, such as arson or patrolling, carry a filled mark at each corner of the frame.

### Lines, arrows, and areas

Choose a tool and tap the map to add points. Drag the last point to adjust it. Double-tap or press the check button to finish. The freehand button lets one finger draw the shape instead.

After finishing, choose what the shape is, such as a phase line, boundary, FLOT, line of departure, objective, assembly area, engagement area, axis of advance, or direction of attack. Then set its affiliation, whether it is planned (dashed), and a label such as RED or IRON.

Two kinds of shape have more to set:

- **Boundary**: name the unit on each side and pick the size of the units it divides. The size mark, such as II for battalions or X for brigades, is drawn across the line with a unit name on each side, and repeats along a long boundary. The first name goes on the left of the line as you drew it.
- **Axis of advance**: enter a width on the ground in meters and the arrow keeps that width as you zoom. Leave it blank for an arrow of fixed size on screen. The main attack is the arrow whose shaft closes to a point inside the head, and a supporting attack leaves the shaft open.
- **Fire support lines and areas**: a fire support coordination line, coordinated fire line, no-fire line, restrictive fire line, and the no-fire, restrictive fire, and free fire areas take an effective date-time group, such as 191400ZDEC26, and an end time if the period has one. The period is shown under the label.

<img src="screenshots/graphic-editor.jpg" width="270" alt="Editing a coordinated fire line, with its label and effective time">

A shape left as a plain line, arrow, or area is saved under the general code for its family in the standard, so it keeps its affiliation color and planned status.

### Text

The text tool places a label where you tap.

### Editing

<img src="screenshots/shape-editing.jpg" width="270" alt="A selected phase line with its points shown">

With no tool active, tap a symbol or shape to select it.

- Drag a symbol or label to move it.
- Drag a shape's points to move them. Drag a midpoint to add a point. Tap a point and use the remove button to delete it.
- The pencil in the bar reopens the item's details. The trash button deletes it. The X clears the selection.

### Snap

While a tool is active, the snap button cycles between off, the 100 m grid, and the 10 m grid. New and moved points land on the nearest grid corner.

### Gestures while drawing

One finger still pans and two fingers still zoom. Taps add points only while a drawing tool is selected.

### Missions

<img src="screenshots/missions-list.jpg" width="270" alt="The list of missions">

The layers button in the toolbar lists the missions. Each has a switch for its visibility. The selected mission receives new symbols and drawings. The menu beside each mission renames it, zooms to it, exports it, or deletes it.

### Missions in 3D

Visible missions are shown in the 3D view. Lines, arrows, and areas follow the ground, and symbols and labels stand upright. Diagrams are drawn and edited on the 2D map only.

| An objective in 3D | A supporting attack in 3D | The line of departure in 3D |
| --- | --- | --- |
| <img src="screenshots/mission-objective-3d.jpg" width="250" alt="The objective and the main attack arrow draped on the ground"> | <img src="screenshots/mission-fires-3d.jpg" width="250" alt="A supporting attack, a restrictive fire area, and phase lines on terrain"> | <img src="screenshots/mission-units-3d.jpg" width="250" alt="Companies at their attack position with the hills behind them"> |

### Export and import

A mission package holds the chosen missions and all saved waypoints.

- **GeoJSON** writes one file in which every feature carries its mission, its kind, its symbol code, and the MGRS reference of its location.
- **KMZ** writes a file other map tools can display, and includes the same GeoJSON so GridField can restore everything.

Import a package from the missions list with **Import a mission package**, or from **Layers** with **Import KML, KMZ or GeoJSON**. Imported missions are added as new copies. Waypoints already on the device are not duplicated.

## Working offline

The app keeps what it has shown. Before going out of coverage:

1. Turn on the basemap and overlays you will want.
2. Visit the area at the zoom levels you will use, in 2D and in 3D if you want both. The 3D view keeps its own cache of imagery and elevation.
3. Optionally turn on **Use cached map data only** in **Layers** to stop all downloads.

These work with no connection and no cache at all: the grid, MGRS conversion and search, GPS, saved waypoints, imported files, mission diagrams, and the Mount Rainier preview.

Cached map data can be evicted when the cache fills, and a fresh installation has no basemap stored.

## Limits and coverage

- MGRS is supported from 80°S to 84°N. Polar references are outside the app's coverage.
- Street detail, addresses, and landmarks depend on what OpenStreetMap has mapped at that place.
- Satellite detail depends on the imagery available at that place. In the 3D view at the closest zoom, the ground nearest the camera is softer than the middle of the view.
- Parcels are available only in the three areas listed under [Overlays](#overlays).
- The symbol list holds the point symbol tables of MIL-STD-2525C, about 1,240 symbols. A typed code that is not in the tables draws as its nearest listed parent and is marked as not recognized. Lines and areas are limited to the shapes listed under [Lines, arrows, and areas](#lines-arrows-and-areas).

## Privacy

- The app has no accounts, ads, or analytics.
- Map services receive the area you are viewing, because that is how map tiles and parcel data are requested.
- Location is read only while the app is on screen and is not sent anywhere by the app.
- Waypoints, missions, and imported files stay in the app's storage until you export them.
