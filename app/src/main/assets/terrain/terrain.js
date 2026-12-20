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
    let scene = { features: empty, waypoints: [], fix: null, anchor: null };
    const markers = new Map();

    const directory = new URL('.', window.location.href).href;
    const local = path => directory + path;
    const coordinate = point => [point.longitude, point.latitude];

    function style(settings) {
        const imagery = settings.sample ? local('sample/imagery/{z}/{x}/{y}.jpg')
            : local('tiles/' + settings.base + '/{z}/{x}/{y}.tile');
        const heights = settings.sample ? local('sample/dem/{z}/{x}/{y}.png')
            : local('tiles/dem/{z}/{x}/{y}.tile');
        // Satellite imagery continues past level 19 in some places. Where it stops, the
        // tile request fails and the map keeps drawing the deepest level it has.
        const mapZoom = settings.sample ? 12 : ({ topo: 17, satellite: 22 }[settings.base] || 19);
        const photo = settings.sample || settings.base === 'satellite';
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
                base: { type: 'raster', tiles: [imagery], tileSize: 256, minzoom: settings.sample ? 5 : 0, maxzoom: mapZoom,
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
                // Labels stay above every layer that is draped on the terrain. A label layer
                // between draped layers splits them into two texture passes per terrain tile,
                // which made the map redraw several times more textures while moving.
                ...detail.labels,
                { id: 'feature-point', type: 'circle', source: 'overlays',

                    filter: ['==', ['geometry-type'], 'Point'],
                    paint: { 'circle-radius': 5, 'circle-color': colors, 'circle-stroke-width': 1.5,
                        'circle-stroke-color': '#15271c' } }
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
            try {
                map = new maplibregl.Map({
                    container: element,
                    style: { version: 8, sources: {}, layers: [
                        { id: 'background', type: 'background', paint: { 'background-color': '#1e342d' } }
                    ]},
                    center: data.camera.center, zoom: data.camera.zoom, bearing: data.camera.bearing,
                    pitch: data.camera.pitch, maxPitch: 72, minZoom: 1, maxZoom: 21,
                    attributionControl: false, renderWorldCopies: true,
                    fadeDuration: 100, pixelRatio: Math.min(window.devicePixelRatio || 1, 1.7)
                });
            } catch (_) {
                bridge.failed();
                return;
            }
            map.getCanvas().addEventListener('webglcontextlost', () => bridge.failed());

            map.once('load', () => {
                loaded = true;
                map.on('move', () => report(false));
                map.on('moveend', () => report(true));
                map.on('style.load', () => refreshScene());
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
        update(newScene) { Object.assign(scene, newScene); refreshScene("features" in newScene); }
    };
})();
