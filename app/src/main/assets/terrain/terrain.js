(() => {
    'use strict';

    const bridge = window.GridFieldBridge;
    const element = document.getElementById('map');
    const empty = { type: 'FeatureCollection', features: [] };
    const sampleBounds = [-122.05, 46.62, -121.47, 47.08];
    const styleColors = {
        PARCEL: '#f0bf74', LANDMARK: '#6be4d3', ROAD: '#f2d78c',
        BUILDING: '#c0b5f5', IMPORT: '#f696c5'
    };
    const colors = ['match', ['get', 'layer'],
        ...Object.entries(styleColors).flat(), '#e2f3da'];
    let map, config, fixMarker, anchorMarker, summitMarker, loaded = false;
    let lastReport = 0;
    let scene = { features: empty, waypoints: [], fix: null, anchor: null, missions: null };
    const markers = new Map();
    let missionMarkers = [];
    let missionZoom = null;
    let missionFrame = 0;



    const directory = new URL('.', window.location.href).href;
    const local = path => directory + path;
    const coordinate = point => [point.longitude, point.latitude];

    const missionColor = ['get', 'color'];
    const missionRole = (role, ...more) => ['all', ['==', ['get', 'role'], role], ...more];
    const missionText = (id, role, layout) => ({ id, type: 'symbol', source: 'missions', filter: missionRole(role),
        layout: { 'text-field': ['get', 'text'], 'text-font': ['sans-serif'], 'text-size': ['get', 'size'],
            'text-allow-overlap': true, 'text-ignore-placement': true, ...layout },
        paint: { 'text-color': missionColor, 'text-halo-color': '#fffffff2', 'text-halo-width': 1.8 } });
    // Everything except the captions is draped on the terrain, next to the other draped layers.
    const missionShapes = [
        { id: 'mission-fill', type: 'fill', source: 'missions', filter: missionRole('fill'),
            paint: { 'fill-color': missionColor, 'fill-opacity': 0.15 } },
        { id: 'mission-casing', type: 'line', source: 'missions', filter: missionRole('line', ['get', 'casing']),
            layout: { 'line-cap': 'round', 'line-join': 'round' },
            paint: { 'line-color': '#fffffff2', 'line-width': ['+', ['get', 'width'], 2.5] } },
        { id: 'mission-line', type: 'line', source: 'missions', filter: missionRole('line', ['!', ['get', 'dashed']]),
            layout: { 'line-cap': 'round', 'line-join': 'round' },
            paint: { 'line-color': missionColor, 'line-width': ['get', 'width'] } },
        { id: 'mission-dash', type: 'line', source: 'missions',
            filter: missionRole('line', ['get', 'dashed'], ['<', ['get', 'width'], 10]),
            layout: { 'line-join': 'round' },
            paint: { 'line-color': missionColor, 'line-width': ['get', 'width'], 'line-dasharray': [3, 2] } },
        { id: 'mission-dash-wide', type: 'line', source: 'missions',
            filter: missionRole('line', ['get', 'dashed'], ['>=', ['get', 'width'], 10]),
            layout: { 'line-join': 'round' },
            paint: { 'line-color': missionColor, 'line-width': ['get', 'width'], 'line-dasharray': [0.55, 0.35] } },
        { id: 'mission-inner', type: 'line', source: 'missions', filter: missionRole('inner'),
            layout: { 'line-cap': 'round', 'line-join': 'round' },
            paint: { 'line-color': '#fffffff2', 'line-width': ['get', 'width'] } },
        { id: 'mission-head', type: 'fill', source: 'missions', filter: missionRole('head'),
            paint: { 'fill-color': missionColor } },
        { id: 'mission-outline', type: 'line', source: 'missions', filter: missionRole('outline'),
            layout: { 'line-join': 'round' }, paint: { 'line-color': missionColor, 'line-width': 3 } }
    ];
    const missionCaptions = [
        missionText('mission-caption', 'caption', {}),
        missionText('mission-caption-raised', 'raised', { 'text-anchor': 'bottom', 'text-offset': [0, -0.45] }),
        // A boundary's size mark lies across the line and turns with the map.
        missionText('mission-mark', 'mark', { 'text-rotate': ['get', 'rotate'], 'text-rotation-alignment': 'map' })
    ];

    /**
     * Mission graphics keep a fixed size on screen: line widths, arrowheads and the
     * marks along a front line. Their outlines are worked out in screen pixels at the
     * given zoom and turned back into map coordinates, so they can be draped.
     */
    function missionFeatures(graphics, zoom, visible) {
        const world = 512 * Math.pow(2, zoom);
        const toPixels = point => {
            const spot = maplibregl.MercatorCoordinate.fromLngLat(point);
            return [spot.x * world, spot.y * world];
        };
        const toLngLat = point => {
            const spot = new maplibregl.MercatorCoordinate(point[0] / world, point[1] / world, 0).toLngLat();
            return [spot.lng, spot.lat];
        };
        const features = [];
        const add = (type, coordinates, properties) =>
            features.push({ type: 'Feature', properties, geometry: { type, coordinates } });
        const path = (role, pixels, properties) => add('LineString', pixels.map(toLngLat), { role, ...properties });
        const line = (pixels, color, width, dashed, casing) => path('line', pixels, { color, width, dashed, casing });
        const caption = (role, at, item, size = 13.5) =>
            add('Point', toLngLat(at), { role, color: item.color, text: item.caption, size });
        const distance = (a, b) => Math.hypot(a[0] - b[0], a[1] - b[1]);
        // These follow GraphicLayout in the app, so both views lay a diagram out alike.
        const boundaryMarks = (pixels, item) => {
            if (!item.echelon && !item.caption && !item.other) return;
            const total = pixels.reduce((sum, p, i) => i ? sum + distance(pixels[i - 1], p) : 0, 0);
            for (const station of total > 700 ? [0.2, 0.5, 0.8] : [0.5]) {
                let left = total * station;
                for (let i = 1; i < pixels.length; i++) {
                    const length = distance(pixels[i - 1], pixels[i]);
                    if (length === 0 || (left > length && i < pixels.length - 1)) { left -= length; continue; }
                    const cos = (pixels[i][0] - pixels[i - 1][0]) / length;
                    const sin = (pixels[i][1] - pixels[i - 1][1]) / length;
                    const at = [pixels[i - 1][0] + cos * left, pixels[i - 1][1] + sin * left];
                    if (item.echelon) {
                        let rotate = Math.atan2(sin, cos) * 180 / Math.PI;
                        if (rotate > 90) rotate -= 180; else if (rotate < -90) rotate += 180;
                        add('Point', toLngLat(at), { role: 'mark', color: item.color, text: item.echelon, size: 15, rotate });
                    }
                    // The name's middle sits far enough out that the whole name clears the line.
                    const side = (text, sign) => {
                        if (!text) return;
                        const reach = 10 + (Math.abs(sin) * text.length * 13.5 * 0.6 + Math.abs(cos) * 13.5) / 2;
                        add('Point', toLngLat([at[0] + sign * sin * reach, at[1] - sign * cos * reach]),
                            { role: 'caption', color: item.color, text, size: 13.5 });
                    };
                    side(item.caption, 1);
                    side(item.other, -1);
                    break;
                }
            }
        };

        for (const item of graphics) {
            const pixels = item.points.map(toPixels);
            const first = pixels[0];
            const last = pixels[pixels.length - 1];
            if (item.kind === 'text') {
                caption('caption', first, item, 15.5);
            } else if (item.kind === 'area') {
                const ring = pixels.concat([first]);
                add('Polygon', [ring.map(toLngLat)], { role: 'fill', color: item.color });
                line(ring, item.color, 3, item.dashed, true);
                if (item.caption) {
                    caption('caption', [0, 1].map(axis => pixels.reduce((sum, p) => sum + p[axis], 0) / pixels.length), item);
                }
            } else if (item.kind === 'line') {
                line(pixels, item.color, 3, item.dashed, true);
                if (item.style === 'front') frontMarks(pixels, visible(world), marks => line(marks, item.color, 2.5, false, false));
                if (item.style === 'boundary') {
                    boundaryMarks(pixels, item);
                } else if (item.caption) {
                    caption('raised', first, item);
                    if (distance(first, last) > 140) caption('raised', last, item);
                }
            } else if (item.kind === 'arrow') {
                let before;
                for (let i = pixels.length - 2; i >= 0 && !before; i--) if (distance(pixels[i], last) > 1) before = pixels[i];
                if (!before) continue;
                const angle = Math.atan2(last[1] - before[1], last[0] - before[0]);
                const cos = Math.cos(angle);
                const sin = Math.sin(angle);
                const wide = item.style === 'wide';
                // An axis of advance with a ground width keeps that width as the map zooms.
                const perPixel = 40075016.686 * Math.cos(item.points[item.points.length - 1][1] * Math.PI / 180) / world;
                const width = wide && item.widthMeters ? Math.min(400, Math.max(17, item.widthMeters / perPixel)) : 17;
                const length = wide ? 30 * width / 17 : 17;
                const half = wide ? 19 * width / 17 : 8.5;
                const head = at => {
                    const back = [at[0] - cos * length, at[1] - sin * length];
                    return [at, [back[0] - sin * half, back[1] + cos * half], [back[0] + sin * half, back[1] - cos * half], at];
                };
                const fillHead = (at, color) => add('Polygon', [head(at).map(toLngLat)], { role: 'head', color });
                // The shaft stops at the base of the head so the tip stays sharp.
                const end = distance(last, before) > length ? [last[0] - cos * length * 0.85, last[1] - sin * length * 0.85] : last;
                const shaft = pixels.slice(0, -1).concat([end]);
                if (wide) {
                    line(shaft, item.color, width, item.dashed, false);
                    path('inner', shaft, { width: width - 6 });
                    fillHead(last, '#ffffff');
                    path('outline', head(last), { color: item.color });
                    if (item.mainAttack) {
                        // The two sides of the shaft meet at a point inside the head.
                        const base = [last[0] - cos * length, last[1] - sin * length];
                        const neck = width / 2 - 1.5;
                        const reach = length * 0.45;
                        path('outline', [[base[0] - sin * neck, base[1] + cos * neck],
                            [base[0] + cos * reach, base[1] + sin * reach],
                            [base[0] + sin * neck, base[1] - cos * neck]], { color: item.color });
                    }
                } else {
                    line(shaft, item.color, 3, item.dashed, true);
                    fillHead(last, item.color);
                    if (item.style === 'main') fillHead([last[0] - cos * 10, last[1] - sin * 10], item.color);
                }
                if (item.caption) caption('raised', pixels[Math.floor((pixels.length - 1) / 2)], item);
            }
        }
        return { type: 'FeatureCollection', features };
    }

    /** The half circles along a front line, limited to the part of the line that is in view. */
    function frontMarks(pixels, box, draw) {
        const radius = 7;
        let next = radius;
        let walked = 0;
        let budget = 300000;
        for (let i = 1; i < pixels.length; i++) {
            const a = pixels[i - 1];
            const b = pixels[i];
            const length = Math.hypot(b[0] - a[0], b[1] - a[1]);
            if (length === 0) continue;
            const cos = (b[0] - a[0]) / length;
            const sin = (b[1] - a[1]) / length;
            for (; next < walked + length && budget > 0; next += radius * 2, budget--) {
                const x = a[0] + cos * (next - walked);
                const y = a[1] + sin * (next - walked);
                if (x < box[0] || x > box[2] || y < box[1] || y > box[3]) continue;
                const arc = [];
                for (let step = 0; step <= 8; step++) {
                    const turn = Math.PI + Math.PI * step / 8;
                    const dx = radius * Math.cos(turn);
                    const dy = radius * Math.sin(turn);
                    arc.push([x + dx * cos - dy * sin, y + dx * sin + dy * cos]);
                }
                draw(arc);
            }
            walked += length;
        }
    }

    function drawMissions() {
        missionFrame = 0;
        if (!loaded) return;
        const source = map.getSource('missions');
        if (!source) return;
        const zoom = map.getZoom();
        missionZoom = zoom;
        // Front line marks are only built for the area in view, with a margin for panning.
        const visible = world => {
            const bounds = map.getBounds();
            const a = maplibregl.MercatorCoordinate.fromLngLat(bounds.getNorthWest());
            const b = maplibregl.MercatorCoordinate.fromLngLat(bounds.getSouthEast());
            const padX = Math.abs(b.x - a.x) * world;
            const padY = Math.abs(b.y - a.y) * world;
            return [Math.min(a.x, b.x) * world - padX, Math.min(a.y, b.y) * world - padY,
                Math.max(a.x, b.x) * world + padX, Math.max(a.y, b.y) * world + padY];
        };
        source.setData(missionFeatures((scene.missions || {}).graphics || [], zoom, visible));
        // Symbols shrink as the map zooms out, the same way they do on the flat map.
        const scale = Math.min(1, Math.max(0.5, 1 - 0.16 * (14 - (zoom + 1))));
        for (const entry of missionMarkers) {
            const style = entry.picture.style;
            style.width = entry.image.width * scale + 'px';
            style.height = entry.image.height * scale + 'px';
            style.left = -entry.image.anchorX * scale + 'px';
            style.top = -entry.image.anchorY * scale + 'px';
        }
    }

    function scheduleMissions() {
        if (!missionFrame) missionFrame = requestAnimationFrame(drawMissions);
    }

    function refreshMissions() {
        for (const entry of missionMarkers) entry.marker.remove();
        missionMarkers = [];
        const data = scene.missions || {};
        const urls = {};
        for (const symbol of data.symbols || []) {
            const image = data.images[symbol.image];
            if (!image) continue;
            const node = document.createElement('div');
            const picture = document.createElement('img');
            node.className = 'terrain-symbol';
            picture.alt = '';
            picture.src = urls[symbol.image] ||
                (urls[symbol.image] = 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(image.svg));
            node.append(picture);
            missionMarkers.push({ image, picture, marker: new maplibregl.Marker({
                element: node, pitchAlignment: 'viewport', rotationAlignment: 'viewport'
            }).setLngLat(symbol.at).addTo(map) });

        }
        drawMissions();
    }

    function style(settings) {
        const imagery = settings.sample ? local('sample/imagery/{z}/{x}/{y}.jpg')
            : local('tiles/' + settings.base + '/{z}/{x}/{y}.tile');
        const heights = settings.sample ? local('sample/dem/{z}/{x}/{y}.png')
            : local('tiles/dem/{z}/{x}/{y}.tile');
        // Satellite imagery continues past level 19 in some places. Where it stops, the
        // tile request fails and the map keeps drawing the deepest level it has.
        const mapZoom = settings.sample ? 12 : ({ topo: 17, satellite: 22 }[settings.base] || 19);
        const photo = settings.sample || settings.base === 'satellite';
        // MapLibre picks the tile level for a 256 px tile in layout pixels, which on a dense
        // screen leaves photographs at about half the resolution the screen can show.
        // Declaring the tiles smaller by the pixel ratio makes it pick the level that
        // matches the screen. Map pictures keep their size so their lettering stays readable.
        const imagerySize = settings.base === 'satellite' && !settings.sample
            ? Math.round(256 / (window.devicePixelRatio || 1)) : 256;
        const detail = settings.sample ? { fills: [], labels: [] } : window.streetDetailLayers(settings.base === 'street');

        return {
            version: 8,
            sky: {
                'sky-color': '#263f59',
                'horizon-color': '#c5bbac',
                'fog-color': '#b7c4c1',
                'sky-horizon-blend': 0.73,
                'horizon-fog-blend': 0.35,
                'fog-ground-blend': 0.63
            },
            light: { anchor: 'map', color: '#f4e5c7', intensity: 0.36, position: [1.1, 315, 42] },
            sources: {
                base: { type: 'raster', tiles: [imagery], tileSize: imagerySize, minzoom
: settings.sample ? 5 : 0, maxzoom: mapZoom,
                    ...(settings.sample ? { bounds: sampleBounds } : {}) },
                elevation: {
                    type: 'raster-dem', encoding: 'terrarium', tiles: [heights], tileSize: 256,
                    minzoom: settings.sample ? 5 : 0, maxzoom: settings.sample ? 12 : 14,
                    ...(settings.sample ? { bounds: sampleBounds } : {})
                },
                grid: {
                    type: 'raster', tiles: [local('tiles/grid/{z}/{x}/{y}.tile')],
                    tileSize: 256, minzoom: 1, maxzoom: 22
                },
                overlays: { type: 'geojson', data: scene.features || empty },
                missions: { type: 'geojson', data: empty },
                ...(settings.sample ? {} : { 'street-detail': {
                    type: 'vector', tiles: [local('tiles/street-vector/{z}/{x}/{y}.tile')], maxzoom: 14
                } })
            },
            terrain: { source: 'elevation', exaggeration: 1.12 },
            layers: [
                { id: 'ground', type: 'background', paint: { 'background-color': '#243d34' } },
                { id: 'base', type: 'raster', source: 'base', paint: {
                    'raster-fade-duration': 160,
                    'raster-saturation': photo ? 0.10 : -0.32,
                    'raster-contrast': photo ? 0.12 : -0.04,
                    'raster-brightness-max': photo ? 0.99 : 0.94
                }},
                { id: 'relief', type: 'hillshade', source: 'elevation', paint: {
                    'hillshade-illumination-anchor': 'map',
                    'hillshade-illumination-direction': 315,
                    'hillshade-shadow-color': '#283445',
                    'hillshade-highlight-color': '#f6dfb8',
                    'hillshade-accent-color': '#131e2b',
                    'hillshade-exaggeration': photo ? 0.19 : 0.27
                }},
                ...detail.fills,
                { id: 'feature-fill', type: 'fill', source: 'overlays',
                    filter: ['==', ['geometry-type'], 'Polygon'],
                    paint: { 'fill-color': colors, 'fill-opacity': 0.20, 'fill-outline-color': colors } },
                { id: 'feature-line', type: 'line', source: 'overlays',
                    filter: ['==', ['geometry-type'], 'LineString'],
                    layout: { 'line-cap': 'round', 'line-join': 'round' },
                    paint: { 'line-color': colors, 'line-width': 2.3, 'line-opacity': 0.86 } },
                { id: 'mgrs', type: 'raster', source: 'grid',
                    layout: { visibility: settings.grid ? 'visible' : 'none' },
                    paint: { 'raster-opacity': settings.sample ? 0.50 :
                        ['interpolate', ['linear'], ['zoom'], 13, 0.72, 15, 0.38, 20, 0.20],
                        'raster-fade-duration': 0 } },
                ...missionShapes,
                // Labels stay above every layer that is draped on the terrain. A label layer
                // between draped layers splits them into two texture passes per terrain tile,
                // which made the map redraw several times more textures while moving.
                ...detail.labels,
                { id: 'feature-point', type: 'circle', source: 'overlays',
                    filter: ['==', ['geometry-type'], 'Point'],
                    paint: { 'circle-radius': 5, 'circle-color': colors, 'circle-stroke-width': 1.5,
                        'circle-stroke-color': '#15271c' } },
                ...missionCaptions
            ]
        };
    }

    function report(settled) {
        if (!loaded) return;
        const now = performance.now();
        if (!settled && now - lastReport < 85) return;
        lastReport = now;
        const center = map.getCenter();
        const bounds = map.getBounds();
        element.classList.toggle('is-wide', map.getZoom() < 12.5);
        bridge.camera(JSON.stringify({
            center: [center.lng, center.lat], zoom: map.getZoom(),
            bearing: map.getBearing(), pitch: map.getPitch(), settled,
            west: bounds.getWest(), east: bounds.getEast(), south: bounds.getSouth(), north: bounds.getNorth()
        }));
    }

    function installGestures() {
        let pointer, hold, held = false;
        const canvas = map.getCanvas();
        const release = () => { clearTimeout(hold); pointer = undefined; };
        canvas.addEventListener('contextmenu', event => event.preventDefault());
        canvas.addEventListener('pointerdown', event => {
            if (!event.isPrimary || event.button !== 0) { release(); return; }
            const rect = canvas.getBoundingClientRect();
            pointer = [event.clientX, event.clientY];
            held = false;
            bridge.userTouch();
            hold = setTimeout(() => {
                if (!pointer || map.isMoving()) return;
                const point = map.unproject([pointer[0] - rect.left, pointer[1] - rect.top]);
                held = true;
                bridge.longPress(point.lat, point.lng);
            }, 520);
        });
        canvas.addEventListener('pointermove', event => {
            if (pointer && Math.hypot(event.clientX - pointer[0], event.clientY - pointer[1]) > 10) release();
        });
        for (const type of ['pointerup', 'pointercancel', 'pointerleave']) canvas.addEventListener(type, release);
        map.on('click', event => {
            if (held) { held = false; return; }
            const layers = ['feature-point', 'feature-line', 'feature-fill'].filter(id => map.getLayer(id));
            if (!layers.length) return;
            const { x, y } = event.point;
            const hit = map.queryRenderedFeatures([[x - 5, y - 5], [x + 5, y + 5]], { layers })[0];
            if (hit && hit.properties.key) bridge.tapFeature(String(hit.properties.key));
        });
    }

    function drawMarker(previous, point, className) {
        if (!point) { if (previous) previous.remove(); return null; }
        if (previous) return previous.setLngLat(coordinate(point));
        const node = document.createElement('div');
        node.className = className;
        return new maplibregl.Marker({ element: node, pitchAlignment: 'viewport', rotationAlignment: 'viewport' })
            .setLngLat(coordinate(point)).addTo(map);
    }

    function refreshScene(geometry = true) {
        if (!loaded) return;
        const source = map.getSource('overlays');
        if (geometry && source) source.setData(scene.features || empty);
        const retained = new Set();
        for (const point of scene.waypoints || []) {
            retained.add(point.key);
            let entry = markers.get(point.key);
            if (!entry) {
                const button = document.createElement('button');
                const icon = document.createElement('img');
                const label = document.createElement('span');
                button.type = 'button';
                button.className = 'terrain-waypoint';
                icon.alt = '';
                button.append(icon, label);
                button.addEventListener('click', event => {
                    event.preventDefault();
                    event.stopPropagation();
                    bridge.tapWaypoint(point.key);
                });
                entry = { button, icon, label, marker: new maplibregl.Marker({
                    element: button, anchor: 'bottom', pitchAlignment: 'viewport', rotationAlignment: 'viewport'
                }).setLngLat(coordinate(point)).addTo(map) };
                markers.set(point.key, entry);
            }
            const url = local('icons/' + point.symbol + '.png');
            if (entry.icon.src !== url) entry.icon.src = url;
            entry.button.setAttribute('aria-label', point.label);
            entry.label.textContent = point.label;
            entry.marker.setLngLat(coordinate(point));
        }
        for (const [key, entry] of markers) {
            if (!retained.has(key)) { entry.marker.remove(); markers.delete(key); }
        }
        fixMarker = drawMarker(fixMarker, scene.fix, 'terrain-fix');
        anchorMarker = drawMarker(anchorMarker, scene.anchor, 'terrain-anchor');
    }

    window.GridMap = {
        start(data) {
            config = data.config;
            // The map draws at a capped pixel ratio to keep the frame rate up. MapLibre sizes
            // and reads its terrain depth buffer with the window's ratio instead of the map's,
            // so on a denser screen every lookup landed in the wrong place and markers on open
            // ground were taken as hidden behind terrain. Reporting the capped ratio to the
            // page keeps the two in step.
            const ratio = Math.min(window.devicePixelRatio || 1, 1.7);
            Object.defineProperty(window, 'devicePixelRatio', { get: () => ratio, configurable: true });
            try {
                map = new maplibregl.Map({
                    container: element,
                    style: { version: 8, sources: {}, layers: [
                        { id: 'background', type: 'background', paint: { 'background-color': '#1e342d' } }
                    ]},
                    center: data.camera.center, zoom: data.camera.zoom, bearing: data.camera.bearing,
                    pitch: data.camera.pitch, maxPitch: 72, minZoom: 1, maxZoom: 21,
                    attributionControl: false, renderWorldCopies: true,
                    fadeDuration: 100, pixelRatio: ratio
                });
            } catch (_) {
                bridge.failed();
                return;
            }
            map.getCanvas().addEventListener('webglcontextlost', () => bridge.failed());

            map.once('load', () => {
                loaded = true;
                map.on('move', () => report(false));
                map.on('moveend', () => { report(true); scheduleMissions(); });
                map.on('zoom', () => { if (Math.abs(map.getZoom() - missionZoom) > 0.08) scheduleMissions(); });
                map.on('style.load', () => { refreshScene(); drawMissions(); });
                installGestures();
                map.setStyle(style(config), { diff: false });
                bridge.ready();
                report(true);
            });
        },
        configure(settings) {
            const restyle = settings.base !== config.base || settings.sample !== config.sample ||
                (!settings.sample && settings.offline !== config.offline);
            config = settings;
            if (restyle) {
                map.setStyle(style(config), { diff: false });
            } else if (map.getLayer('mgrs')) {
                map.setLayoutProperty('mgrs', 'visibility', config.grid ? 'visible' : 'none');
            }
        },
        show(camera) { map.resize(); map.jumpTo(camera); report(true); },
        move(camera) { map.easeTo({ ...camera, duration: 460, essential: false }); },
        zoomBy(delta) { map.zoomTo(map.getZoom() + delta, { duration: 230 }); },
        north() { map.resetNorth({ duration: 240 }); },
        tilt(pitch) { map.setPitch(pitch); report(true); },
        sample(enabled) {
            if (enabled) {
                const options = { center: [-121.800, 46.827], zoom: 11.05, pitch: 69, bearing: 23 };
                map.jumpTo(options);
                map.setMaxBounds(sampleBounds);
                if (!summitMarker) {
                    const summit = document.createElement('div');
                    summit.className = 'terrain-summit';
                    summit.textContent = '4,392 m';
                    summit.setAttribute('aria-label', 'Mount Rainier summit elevation 4,392 metres');
                    summitMarker = new maplibregl.Marker({
                        element: summit, anchor: 'bottom', offset: [0, -8],
                        pitchAlignment: 'viewport', rotationAlignment: 'viewport'
                    }).setLngLat([-121.76037, 46.85289]).addTo(map);
                }
            } else {
                map.setMaxBounds(null);
                if (summitMarker) summitMarker.remove();
                summitMarker = null;
            }
            report(true);
        },
        update(newScene) {
            Object.assign(scene, newScene);
            if ('missions' in newScene) { if (loaded) refreshMissions(); } else refreshScene('features' in newScene);
        }

    };
})();
