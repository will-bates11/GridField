// Generates the MIL-STD-2525C icon data that the app bundles.
//
// The pictographs come from milsymbol and the names from mil-std-2525, both by
// Måns Beckman and both MIT licensed. Each symbol in the standard's letter code
// tables is drawn once per affiliation, the frame is dropped, and what is left
// is flattened to absolute move, line, and cubic commands so the app needs no
// SVG parser. Run with `npm run generate` after `npm ci`.

import { mkdirSync, writeFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import ms from 'milsymbol';
import { ms2525c } from 'mil-std-2525';

const here = dirname(fileURLToPath(import.meta.url));
const target = resolve(here, '../../app/src/main/resources/org/gridfield/app/symbology/symbols.tsv');
const AFFILIATIONS = ['F', 'H', 'N', 'U'];
const KAPPA = 0.5523;

// Table, group shown in the app, and for the warfighting ground table the
// first function letter that picks the group.
const TABLES = [
  [ms2525c.WAR.GRDTRK_UNT, 'GROUND_UNIT'],
  [ms2525c.WAR.GRDTRK_EQT, 'GROUND_EQUIPMENT'],
  [ms2525c.WAR.GRDTRK_INS, 'INSTALLATION'],
  [ms2525c.WAR.AIRTRK, 'AIR'],
  [ms2525c.WAR.SPC, 'SPACE'],
  [ms2525c.WAR.SSUF, 'SEA'],
  [ms2525c.WAR.SBSUF, 'SUBSURFACE'],
  [ms2525c.WAR.SOFUNT, 'SOF'],
  [ms2525c.STBOPS, 'ACTIVITY'],
  [ms2525c.EMS, 'EMERGENCY'],
  [ms2525c.SIGINT, 'SIGNALS']
];

const round = (value) => {
  const text = (Math.round(value * 10) / 10).toFixed(1);
  return text.endsWith('.0') ? text.slice(0, -2) : text;
};

const IDENTITY = [1, 0, 0, 1, 0, 0];
const multiply = (m, n) => [
  m[0] * n[0] + m[2] * n[1], m[1] * n[0] + m[3] * n[1],
  m[0] * n[2] + m[2] * n[3], m[1] * n[2] + m[3] * n[3],
  m[0] * n[4] + m[2] * n[5] + m[4], m[1] * n[4] + m[3] * n[5] + m[5]
];
const apply = (m, x, y) => [m[0] * x + m[2] * y + m[4], m[1] * x + m[3] * y + m[5]];
const scaleOf = (m) => Math.sqrt(Math.abs(m[0] * m[3] - m[1] * m[2]));

/** Turns an SVG path into absolute M, L, C, and Z commands. */
function absolutePath(d) {
  const tokens = d.match(/[a-zA-Z]|-?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?/g) || [];
  const out = [];
  let i = 0, command = '', x = 0, y = 0, startX = 0, startY = 0, lastControl = null;
  const number = () => {
    if (i >= tokens.length || /^[a-zA-Z]$/.test(tokens[i])) throw new Error('Bad path: ' + d);
    return parseFloat(tokens[i++]);
  };
  while (i < tokens.length) {
    if (/^[a-zA-Z]$/.test(tokens[i])) command = tokens[i++];
    else if (command === 'M') command = 'L';
    else if (command === 'm') command = 'l';
    else if (command === 'Z' || command === 'z' || command === '') throw new Error('Bad path: ' + d);
    const relative = command === command.toLowerCase();
    const ox = relative ? x : 0, oy = relative ? y : 0;
    let control = null;
    switch (command.toUpperCase()) {
      case 'M': x = ox + number(); y = oy + number(); startX = x; startY = y; out.push(['M', x, y]); break;
      case 'L': x = ox + number(); y = oy + number(); out.push(['L', x, y]); break;
      case 'H': x = ox + number(); out.push(['L', x, y]); break;
      case 'V': y = oy + number(); out.push(['L', x, y]); break;
      case 'C': {
        const x1 = ox + number(), y1 = oy + number(), x2 = ox + number(), y2 = oy + number();
        x = ox + number(); y = oy + number();
        out.push(['C', x1, y1, x2, y2, x, y]); control = [x2, y2];
        break;
      }
      case 'S': {
        const x1 = lastControl ? 2 * x - lastControl[0] : x, y1 = lastControl ? 2 * y - lastControl[1] : y;
        const x2 = ox + number(), y2 = oy + number();
        x = ox + number(); y = oy + number();
        out.push(['C', x1, y1, x2, y2, x, y]); control = [x2, y2];
        break;
      }
      case 'Q': {
        const qx = ox + number(), qy = oy + number(), fromX = x, fromY = y;
        x = ox + number(); y = oy + number();
        out.push(['C', fromX + (qx - fromX) * 2 / 3, fromY + (qy - fromY) * 2 / 3,
          x + (qx - x) * 2 / 3, y + (qy - y) * 2 / 3, x, y]);
        break;
      }
      case 'A': {
        const rx = number(), ry = number(), rotation = number(), large = number(), sweep = number();
        const toX = ox + number(), toY = oy + number();
        arc(x, y, rx, ry, rotation, large, sweep, toX, toY).forEach((c) => out.push(c));
        x = toX; y = toY;
        break;
      }
      case 'Z': x = startX; y = startY; out.push(['Z']); break;
      default: throw new Error('Unsupported path command ' + command + ' in ' + d);
    }
    lastControl = control;
  }
  return out;
}

/** An elliptical arc as cubic curves, following the SVG implementation notes. */
function arc(x1, y1, rx, ry, rotation, large, sweep, x2, y2) {
  if (rx === 0 || ry === 0) return [['L', x2, y2]];
  rx = Math.abs(rx); ry = Math.abs(ry);
  const phi = rotation * Math.PI / 180, cos = Math.cos(phi), sin = Math.sin(phi);
  const dx = (x1 - x2) / 2, dy = (y1 - y2) / 2;
  const px = cos * dx + sin * dy, py = -sin * dx + cos * dy;
  const lambda = (px * px) / (rx * rx) + (py * py) / (ry * ry);
  if (lambda > 1) { rx *= Math.sqrt(lambda); ry *= Math.sqrt(lambda); }
  const numerator = rx * rx * ry * ry - rx * rx * py * py - ry * ry * px * px;
  const denominator = rx * rx * py * py + ry * ry * px * px;
  const factor = (large === sweep ? -1 : 1) * Math.sqrt(Math.max(0, numerator / denominator));
  const cxp = factor * rx * py / ry, cyp = -factor * ry * px / rx;
  const cx = cos * cxp - sin * cyp + (x1 + x2) / 2, cy = sin * cxp + cos * cyp + (y1 + y2) / 2;
  const angle = (ux, uy, vx, vy) => {
    const value = Math.atan2(ux * vy - uy * vx, ux * vx + uy * vy);
    return value;
  };
  const start = angle(1, 0, (px - cxp) / rx, (py - cyp) / ry);
  let delta = angle((px - cxp) / rx, (py - cyp) / ry, (-px - cxp) / rx, (-py - cyp) / ry);
  if (!sweep && delta > 0) delta -= 2 * Math.PI;
  if (sweep && delta < 0) delta += 2 * Math.PI;
  const pieces = Math.max(1, Math.ceil(Math.abs(delta) / (Math.PI / 2) - 1e-9));
  const step = delta / pieces, t = 4 / 3 * Math.tan(step / 4);
  const point = (a) => [cx + rx * Math.cos(a) * cos - ry * Math.sin(a) * sin, cy + rx * Math.cos(a) * sin + ry * Math.sin(a) * cos];
  const tangent = (a) => [-rx * Math.sin(a) * cos - ry * Math.cos(a) * sin, -rx * Math.sin(a) * sin + ry * Math.cos(a) * cos];
  const out = [];
  for (let n = 0; n < pieces; n++) {
    const a = start + n * step, b = a + step;
    const [ax, ay] = point(a), [bx, by] = point(b), [tax, tay] = tangent(a), [tbx, tby] = tangent(b);
    out.push(['C', ax + t * tax, ay + t * tay, bx - t * tbx, by - t * tby, bx, by]);
  }
  return out;
}

function circlePath(cx, cy, r) {
  const k = r * KAPPA;
  return [
    ['M', cx + r, cy],
    ['C', cx + r, cy + k, cx + k, cy + r, cx, cy + r],
    ['C', cx - k, cy + r, cx - r, cy + k, cx - r, cy],
    ['C', cx - r, cy - k, cx - k, cy - r, cx, cy - r],
    ['C', cx + k, cy - r, cx + r, cy - k, cx + r, cy],
    ['Z']
  ];
}

function writePath(commands, matrix) {
  return commands.map((c) => {
    if (c[0] === 'Z') return 'Z';
    const points = [];
    for (let n = 1; n < c.length; n += 2) points.push(...apply(matrix, c[n], c[n + 1]).map(round));
    return c[0] + points.join(' ');
  }).join('');
}

function parseColor(value) {
  if (value === 'black') return [0, 0, 0];
  if (value === 'white') return [255, 255, 255];
  const rgb = /^rgb\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*\)$/.exec(value);
  if (rgb) return rgb.slice(1).map(Number);
  const hex = /^#([0-9a-f]{6})$/i.exec(value);
  if (hex) return [0, 2, 4].map((n) => parseInt(hex[1].slice(n, n + 2), 16));
  throw new Error('Unknown color ' + value);
}

/** "-" for none, "F" for the frame's own fill, "K" black, "W" white, else RRGGBB. */
function color(value, frameFill) {
  if (value === false || value === undefined || value === null || value === 'none') return '-';
  const rgb = parseColor(String(value));
  if (frameFill && rgb.every((v, n) => v === frameFill[n])) return 'F';
  if (rgb.every((v) => v === 0)) return 'K';
  if (rgb.every((v) => v === 255)) return 'W';
  return rgb.map((v) => v.toString(16).padStart(2, '0')).join('').toUpperCase();
}

function clean(text) {
  if (/[\t\n;]/.test(text)) throw new Error('Text needs escaping: ' + text);
  return text;
}

function elements(instructions, matrix, frameFill, out) {
  for (const item of instructions) {
    if (!item || typeof item !== 'object') continue;
    if (Array.isArray(item)) { elements(item, matrix, frameFill, out); continue; }
    switch (item.type) {
      case 'translate': elements(item.draw, multiply(matrix, [1, 0, 0, 1, item.x, item.y]), frameFill, out); break;
      case 'scale': elements(item.draw, multiply(matrix, [item.factor, 0, 0, item.factor, 0, 0]), frameFill, out); break;
      case 'rotate': {
        const a = item.degree * Math.PI / 180, cos = Math.cos(a), sin = Math.sin(a);
        const turn = multiply([1, 0, 0, 1, item.x, item.y], multiply([cos, sin, -sin, cos, 0, 0], [1, 0, 0, 1, -item.x, -item.y]));
        elements(item.draw, multiply(matrix, turn), frameFill, out);
        break;
      }
      case 'path':
      case 'circle': {
        const commands = item.type === 'circle' ? circlePath(item.cx, item.cy, item.r) : absolutePath(item.d);
        const fill = color(item.fill, frameFill), stroke = color(item.stroke, frameFill);
        if (fill === '-' && stroke === '-') break;
        const width = stroke === '-' ? '0' : round((item.strokewidth ?? 3) * scaleOf(matrix));
        out.push(['P', fill, stroke, width, writePath(commands, matrix)].join(','));
        break;
      }
      case 'text': {
        const size = item.fontsize * scaleOf(matrix);
        // A middle baseline is turned into the alphabetic one the app draws with.
        const lift = item.alignmentBaseline === 'middle' ? item.fontsize * 0.35 : 0;
        const [x, y] = apply(matrix, item.x, item.y + lift);
        const anchor = { start: 'S', middle: 'M', end: 'E' }[item.textanchor || 'start'];
        const fill = color(item.fill === undefined ? 'black' : item.fill, frameFill);
        out.push(['T', fill === '-' ? 'K' : fill, anchor, round(size), round(x), round(y), clean(String(item.text))].join(','));
        break;
      }
      default: throw new Error('Unsupported instruction ' + item.type);
    }
  }
}

/** The frame family, read from what milsymbol drew for a friend. */
function frameFamily(symbol) {
  if (!symbol.metadata.frame) return 'N';
  const box = symbol.metadata.baseGeometry.bbox;
  const key = [box.x1, box.y1, box.x2, box.y2].join(',');
  const family = { '25,50,175,150': 'R', '40,40,160,160': 'E', '45,30,155,150': 'A', '45,50,155,170': 'U' }[key];
  if (!family) throw new Error('Unknown frame ' + key + ' for ' + symbol.options.sidc);
  // Sea mines keep the subsurface outline but leave it unfilled and draw it in the identity's color.
  if (symbol.drawInstructions[0].fill === false) {
    if (family !== 'U') throw new Error('Unfilled frame outside the sea mines: ' + symbol.options.sidc);
    return 'M';
  }
  return family;
}

function titleCase(name) {
  const keep = new Set(['SOF', 'CBRN', 'NBC', 'ASW', 'IED', 'UAV', 'EMS', 'ATM', 'IFF', 'POL', 'TV', 'HQ', 'MP', 'II', 'III', 'IV',
    'V', 'VI', 'VII', 'VIII', 'IX', 'X', 'C2', 'CSS', 'ADA', 'MLRS', 'HIMARS', 'TOC', 'JSTARS', 'AWACS', 'EW', 'SIGINT', 'ELINT',
    'COMINT', 'PSYOP', 'SEAL', 'UXO', 'WMD', 'RPG', 'APC', 'AGL', 'NAI', 'TAI', 'CAS', 'SAR', 'CSAR', 'VIP', 'ESM', 'ECM', 'VSTOL',
    'A', 'B', 'C', 'D', 'H', 'K', 'M', 'N', 'O', 'P', 'Q', 'R', 'S', 'T', 'U', 'W', 'Y', 'Z', 'ROTC', 'FBI', 'DEA', 'ATF', 'TSA',
    'US', 'USSS', 'RPV', 'UA', 'STOL', 'TELAR', 'TEL', 'MEDEVAC', 'AD', 'C3I', 'EPW', 'JAG', 'CI', 'HUMINT', 'MASINT', 'TACAN', 'HF', 'VHF', 'UHF', 'SHF', 'EHF', 'LCAC', 'ROV', 'UUV', 'USV', 'MCM', 'ATGM', 'SSM', 'SAM', 'AAM', 'ASM', 'AEW', 'ICBM', 'IRBM', 'SRBM', 'MRBM']);
  return name.trim().replace(/\s+/g, ' ').split(' ').map((word) => word.split(/([/()\-,])/).map((part) => {
    if (!part || /^[/()\-,]$/.test(part)) return part;
    if (keep.has(part) || /\d/.test(part)) return part;
    return part.charAt(0) + part.slice(1).toLowerCase();
  }).join('')).join(' ');
}

/** The last [depth] levels of a symbol's place in the hierarchy, without repeating a parent the child already names. */
function label(names, depth) {
  const parts = [];
  for (const name of names.slice(-depth)) {
    const last = parts[parts.length - 1];
    if (last && name.toLowerCase().includes(last.toLowerCase())) parts[parts.length - 1] = name;
    else parts.push(name);
  }
  return parts.join(', ');
}

const rows = [];
const seen = new Set();
let skipped = 0;
for (const [table, group] of TABLES) {
  for (const row of table.mainIcon) {
    const scheme = row.codingscheme, dimension = row.battledimension, fn = row.functionid;
    // The emergency management table borrows a few tactical graphics, which the app draws itself.
    if (!'SOEI'.includes(scheme)) { skipped++; continue; }
    if (!/^[A-Z]$/.test(dimension) || !/^[A-Z0-9-]{6}$/.test(fn) || row.affiliation !== '*') { skipped++; continue; }
    const key = scheme + dimension + fn;
    if (seen.has(key)) continue;
    const variants = [];
    let family = null, valid = true;
    for (const affiliation of AFFILIATIONS) {
      const symbol = new ms.Symbol(scheme + affiliation + dimension + 'P' + fn, { standard: '2525' });
      if (!symbol.validIcon) { valid = false; break; }
      family ??= frameFamily(symbol);
      const fillColor = symbol.colors.fillColor[symbol.metadata.affiliation];
      const frameFill = symbol.metadata.frame && fillColor ? parseColor(fillColor) : null;
      // The frame is drawn first and the app draws its own, as it does the
      // corner marks of an activity, the cap of a space track, and a
      // headquarters staff. Those are plain shapes with no icon mark. Icon
      // parts carry the mark, or sit inside a group that moves or scales them.
      const isGroup = (item) => Array.isArray(item) || ['translate', 'scale', 'rotate'].includes(item.type);
      const out = [];
      elements(symbol.drawInstructions.slice(symbol.metadata.frame ? 1 : 0)
        .filter((item) => item && typeof item === 'object' && (item.icon || isGroup(item))), IDENTITY, frameFill, out);
      variants.push(out.join(';'));
    }
    if (!valid) { skipped++; continue; }
    seen.add(key);
    const path = row.names.filter(Boolean).slice(1).map(titleCase);
    const names = path.length ? path : [titleCase(row.name)];
    const columns = variants.map((v, n) => (n > 0 && v === variants[0] ? '=' : v));
    rows.push({ key, group, family, names, depth: 2, columns });
  }
}

// Two levels name most symbols. Where that leaves two alike in one group, more of the path is added.
for (let pass = 0; pass < 6; pass++) {
  const count = new Map();
  for (const row of rows) {
    const id = row.group + '\t' + label(row.names, row.depth);
    count.set(id, (count.get(id) || 0) + 1);
  }
  let changed = false;
  for (const row of rows) {
    if (count.get(row.group + '\t' + label(row.names, row.depth)) > 1 && row.depth < row.names.length) {
      row.depth++;
      changed = true;
    }
  }
  if (!changed) break;
}
const lines = rows.map((row) => [row.key, row.group, row.family, clean(label(row.names, row.depth)), ...row.columns].join('\t'));

const header = '# MIL-STD-2525C point symbol icons. Generated by tools/symbols/generate.mjs from milsymbol '
  + ms.getVersion() + ' and mil-std-2525 (MIT, Copyright (c) 2017 Måns Beckman). Do not edit by hand.';
mkdirSync(dirname(target), { recursive: true });
writeFileSync(target, [header, ...lines].join('\n') + '\n', 'utf8');
console.log(`${lines.length} symbols, ${skipped} table rows skipped, ${target}`);
