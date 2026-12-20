(() => {
    'use strict';

    const major = ['motorway', 'motorway_link', 'trunk', 'trunk_link', 'primary', 'primary_link',
        'secondary', 'secondary_link', 'tertiary', 'tertiary_link'];
    const paths = ['track', 'footway', 'path', 'bridleway', 'cycleway', 'steps', 'corridor'];
    const local = ['residential', 'unclassified', 'service', 'living_street', 'pedestrian', 'road'];
    const parks = ['park', 'nature_reserve', 'garden', 'playground', 'recreation_ground', 'national_park',
        'village_green', 'recreation', 'golf_course', 'forest', 'wood', 'grass', 'meadow',
        'cemetery', 'allotments', 'pitch'];

    const kindMatches = list => ['in', ['get', 'kind'], ['literal', list]];
    const layer = (id, kind, sourceLayer, properties) => ({
        id, type: kind, source: 'street-detail', 'source-layer': sourceLayer, minzoom: 14, ...properties
    });

    function fills() {
        return [
            layer('detail-sheet', 'fill', 'gridfield_coverage', { paint: { 'fill-color': '#ecefe7', 'fill-antialias': false } }),
            layer('detail-land', 'fill', 'land', {
                filter: kindMatches(parks), paint: { 'fill-color': '#c9dec7' }
            }),
            layer('detail-sites', 'fill', 'sites', {
                filter: kindMatches(parks), paint: { 'fill-color': '#bed7bb' }
            }),
            layer('detail-ocean', 'fill', 'ocean', { paint: { 'fill-color': '#a5d0e0' } }),
            layer('detail-water', 'fill', 'water_polygons', { paint: { 'fill-color': '#a5d0e0' } }),
            layer('detail-streams', 'line', 'water_lines', {
                paint: { 'line-color': '#85b9cc', 'line-width': ['interpolate', ['linear'], ['zoom'], 14, 0.8, 21, 5] }
            }),
            layer('detail-buildings', 'fill', 'buildings', {
                paint: { 'fill-color': '#bac8c2', 'fill-outline-color': '#899b94' }
            }),
            layer('detail-trails', 'line', 'streets', {
                filter: kindMatches(paths),
                paint: {
                    'line-color': '#668b77', 'line-dasharray': [2.8, 2],
                    'line-width': ['interpolate', ['linear'], ['zoom'], 14, 1, 21, 4]
                }
            }),
            layer('detail-street-casing', 'line', 'streets', {
                filter: ['any', kindMatches(major), kindMatches(local)],
                layout: { 'line-join': 'round', 'line-cap': 'round' },
                paint: {
                    'line-color': ['case', kindMatches(major), '#9b886d', '#8a9c94'],
                    'line-width': ['interpolate', ['exponential', 1.35], ['zoom'],
                        14, ['case', kindMatches(major), 5.6, 4], 21, ['case', kindMatches(major), 100, 62]]
                }
            }),
            layer('detail-street-fill', 'line', 'streets', {
                filter: ['any', kindMatches(major), kindMatches(local)],
                layout: { 'line-join': 'round', 'line-cap': 'round' },
                paint: {
                    'line-color': ['case', kindMatches(major), '#ffe1ad', '#fcfaf2'],
                    'line-width': ['interpolate', ['exponential', 1.35], ['zoom'],
                        14, ['case', kindMatches(major), 4, 2.5], 21, ['case', kindMatches(major), 98, 60]]
                }
            })
        ];
    }

    function labels(solid) {
        const name = ['coalesce', ['get', 'name'], ['get', 'name_en'], ['get', 'ref'], ''];
        const paint = {
            'text-color': solid ? '#1d3532' : '#f7f8ea',
            'text-halo-color': solid ? '#f8f9f0' : '#14251d',
            'text-halo-width': solid ? 1.3 : 1.65,
            'text-halo-blur': 0.25
        };
        // Without a server glyph URL, MapLibre builds sharp glyphs from local fonts.
        const font = ['sans-serif'];
        return [
            layer('detail-street-names', 'symbol', 'street_labels', {
                layout: {
                    'symbol-placement': 'line', 'symbol-spacing': 225,
                    'symbol-sort-key': ['case', kindMatches(major), 0, 1],
                    'text-field': name, 'text-font': font, 'text-keep-upright': true,
                    'text-size': ['interpolate', ['linear'], ['zoom'], 14, 12, 18, 14, 21, 15]
                },
                paint
            }),
            ...(solid ? [
                layer('detail-water-names', 'symbol', 'water_polygons_labels', {
                    layout: { 'text-field': name, 'text-font': font, 'text-size': 12, 'text-padding': 5 },
                    paint
                }),
                layer('detail-house-numbers', 'symbol', 'addresses', {
                    minzoom: 18,
                    filter: ['has', 'housenumber'],
                    layout: {
                        'text-field': ['to-string', ['get', 'housenumber']], 'text-font': font,
                        'text-size': 10.5, 'text-padding': 4
                    },
                    paint
                })
            ] : [])
        ];
    }

    window.streetDetailLayers = solid => ({ fills: solid ? fills() : [], labels: labels(solid) });

})();
