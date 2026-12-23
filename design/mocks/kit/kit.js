/* Scrivener mock kit. Two globals:
   Kit  = functions that return HTML text for one component. All text goes through Kit.esc();
          only options with "Html" in the name, and "body", take HTML.
   Mock = router, states, dialogs, toasts, panels, mock bar.
   Mock only: no network, no storage of vault data. Load order: kit.js, data.js, shell.js, pages-*.js. */
(function () {
  'use strict';
  var Kit = window.Kit = {}, D = function () { return window.D; }, seq = 0;

  /* ================= basics ================= */
  var ESC = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' };
  var esc = Kit.esc = function (s) { return s === null || s === undefined ? '' : String(s).replace(/[&<>"']/g, function (c) { return ESC[c]; }); };
  var uid = Kit.uid = function (p) { return (p || 'k') + '-' + (++seq); };
  // h`text ${value}`: template that escapes each value. Use Kit.raw(html) for HTML parts.
  Kit.raw = function (html) { return { __html: String(html === null || html === undefined ? '' : html) }; };
  Kit.h = function (parts) {
    var out = parts[0];
    for (var i = 1; i < arguments.length; i++) { var v = arguments[i]; out += (v && v.__html !== undefined ? v.__html : Array.isArray(v) ? v.map(function (x) { return x && x.__html !== undefined ? x.__html : esc(x); }).join('') : esc(v)) + parts[i]; }
    return out;
  };
  // attributes from options: id, cls, act, dialog, panel, toast, arg, data{}, attrs{}
  function at(o, cls) {
    o = o || {}; var a = {};
    if (cls || o.cls) a['class'] = [cls, o.cls].filter(Boolean).join(' ');
    if (o.id) a.id = o.id;
    ['act', 'dialog', 'panel', 'toast', 'arg'].forEach(function (k) { if (o[k] !== undefined && o[k] !== null) a['data-' + k] = o[k]; });
    Object.keys(o.data || {}).forEach(function (k) { a['data-' + k] = o.data[k]; });
    Object.assign(a, o.attrs || {});
    return Object.keys(a).map(function (k) { return a[k] === false || a[k] === null || a[k] === undefined ? '' : ' ' + k + (a[k] === true ? '' : '="' + esc(a[k]) + '"'); }).join('');
  }
  Kit.attrs = at;
  function plural(n, one, many) { return n + ' ' + (n === 1 ? one : (many || one + 's')); }
  Kit.plural = plural;

  /* ================= icons and logo ================= */
  var ICONS = {
    document: '<path d="M12 3H4v18h16V11"/><path class="d" d="M15 2h6v6h-6z"/>',
    add: '<path d="M4 15v6h16v-6M12 9V3M8 6l4-4 4 4"/><path class="d" d="M10 12h4v4h-4z"/>',
    photo: '<path d="M3 7h4l2-3h6l2 3h4v13H3z"/><path class="d" d="M10 11h4v4h-4z"/>',
    search: '<path d="M3 3h13v13H3zM16 16l5 5"/><path class="d" d="M7 7h5v5H7z"/>',
    key: '<path d="M2 7h10v10H2zM12 12h10M18 12v4M22 12v3"/><path class="d" d="M5 10h4v4H5z"/>',
    paperkey: '<path d="M5 3h14v18H5zM9 7h6M9 11h6"/><path class="d" d="M10 14h4v4h-4z"/>',
    lock: '<path d="M4 11h16v10H4zM8 11V3h8v8"/><path class="d" d="M10 14h4v4h-4z"/>',
    open: '<path d="M4 11h16v10H4zM8 11V3h8v3"/><path class="d" d="M10 14h4v4h-4z"/>',
    machine: '<path d="M3 7V3h4M17 3h4v4M21 17v4h-4M7 21H3v-4"/><path class="d" d="M7 7h3v3H7zM14 7h3v3h-3zM7 14h3v3H7zM14 14h3v3h-3z"/>',
    calculated: '<path d="M3 3h18v18H3zM7 8h4M9 6v4M14 8h3M7 16h3"/><path class="d" d="M13 13h5v5h-5z"/>',
    checked: '<path class="d" d="M2 2h20v20H2z"/><path style="stroke:var(--ground)" d="M7 12.5l3.5 3.5L17 8.5"/>',
    unclear: '<path stroke-dasharray="3.2 4" stroke-linecap="butt" d="M3 3h18v18H3z"/><path d="M9 9V7h6v5h-3v1"/><path class="d" d="M11 16h2.4v2.4H11z"/>',
    source: '<path d="M3 7h9M3 13h18M3 19h18"/><path class="d" d="M15 2h6v6h-6z"/>',
    year: '<path d="M3 5h18v16H3zM3 10h18M8 2v3M16 2v3"/><path class="d" d="M13 13h4v4h-4z"/>',
    household: '<path d="M3 10l9-7 9 7v11H3z"/><path class="d" d="M10 13h4v4h-4z"/>',
    analyst: '<path d="M3 4h18v13h-9l-5 4v-4H3z"/><path class="d" d="M10 8h5v5h-5z"/>',
    'export': '<path d="M10 4H3v16h7M12 12h9M17 8l4 4-4 4"/><path class="d" d="M6 10h4v4H6z"/>',
    split: '<path d="M3 3h6v18H3zM15 3h6v18h-6z"/><path stroke-dasharray="2 3.5" stroke-linecap="butt" d="M12 2v20"/>',
    duplicate: '<path d="M8 8h13v13H8zM17 8V3H3v14h5"/><path class="d" d="M12 12h5v5h-5z"/>',
    'delete': '<path d="M3 7h18M9 7V3h6v4M5 7v14h14V7"/><path class="d" d="M10 12h4v4h-4z"/>',
    // drawn for the mock-ups in the same grid: 24 px, 2 px line, one solid square
    home: '<path d="M3 3h8v8H3zM13 13h8v8h-8zM3 13h8v8H3z"/><path class="d" d="M14 3h7v7h-7z"/>',
    question: '<path d="M3 3h18v18H3zM9 9V7h6v5h-3v1"/><path class="d" d="M10.8 15.5h2.4v2.4h-2.4z"/>',
    activity: '<path d="M3 5h12M3 12h12M3 19h12"/><path class="d" d="M18 3h4v4h-4zM18 10h4v4h-4zM18 17h4v4h-4z"/>',
    settings: '<path d="M3 7h18M3 17h18"/><path class="d" d="M7 4h6v6H7zM12 14h6v6h-6z"/>',
    admin: '<path d="M3 4h18v7H3zM3 13h18v7H3z"/><path class="d" d="M6 6h3v3H6zM6 15h3v3H6z"/>',
    checklist: '<path d="M10 6h11M10 13h11M10 20h11"/><path class="d" d="M3 4h4v4H3zM3 11h4v4H3zM3 18h4v4H3z"/>',
    guide: '<path d="M3 3h18v18H3zM3 9h18M9 9v12"/><path class="d" d="M13 13h5v4h-5z"/>',
    attachment: '<path d="M16 7v11H8V3h11v18H4V8"/><path class="d" d="M10 12h4v4h-4z"/>',
    compare: '<path d="M3 3h7v18H3zM14 9h7v12h-7z"/><path class="d" d="M15 3h5v4h-5z"/>',
    frozen: '<path d="M3 3h18v18H3zM7 7h10v10H7z"/><path class="d" d="M10 10h4v4h-4z"/>',
    device: '<path d="M3 4h18v12H3zM8 21h8M12 16v5"/><path class="d" d="M10 8h4v4h-4z"/>',
    history: '<path d="M3 3v6h6M4 9a9 9 0 1 1-1 5"/><path class="d" d="M10 11h4v4h-4z"/>',
    download: '<path d="M4 15v6h16v-6M8 8l4 4 4-4M12 2v9"/><path class="d" d="M10 15h4v3h-4z"/>',
    copy: '<path d="M8 8h13v13H8zM17 8V3H3v14h5"/>',
    print: '<path d="M7 8V3h10v5M7 17H3V8h18v9h-4"/><path class="d" d="M7 14h10v7H7z"/>',
    edit: '<path d="M4 20l1-5L16 4l4 4L9 19z"/><path class="d" d="M3 18h4v4H3z"/>',
    user: '<path d="M3 21v-6h18v6"/><path class="d" d="M8 3h8v8H8z"/>',
    filter: '<path d="M3 5h18M6 12h12M10 19h4"/>',
    clock: '<path d="M3 3h18v18H3zM12 7v6h5"/>',
    info: '<path d="M3 3h18v18H3zM12 11v6"/><path class="d" d="M10.8 6.5h2.4v2.4h-2.4z"/>',
    alert: '<path d="M12 3l10 18H2zM12 10v4"/><path class="d" d="M10.8 16h2.4v2.4h-2.4z"/>',
    external: '<path d="M10 5H4v15h15v-6M13 4h7v7M20 4l-9 9"/>',
    more: '<path class="d" d="M3 10h4v4H3zM10 10h4v4h-4zM17 10h4v4h-4z"/>',
    menu: '<path d="M3 6h18M3 12h18M3 18h18"/>',
    tick: '<path d="M5 12.5l5 5L19.5 7"/>', cross: '<path d="M6 6l12 12M18 6L6 18"/>',
    plus: '<path d="M12 4v16M4 12h16"/>', minus: '<path d="M4 12h16"/>',
    down: '<path d="M6 9.5l6 6 6-6"/>', up: '<path d="M6 15l6-6 6 6"/>', right: '<path d="M9.5 6l6 6-6 6"/>', left: '<path d="M15 6l-6 6 6 6"/>',
    arrow: '<path d="M3 12h17M14 6l6 6-6 6"/>', back: '<path d="M21 12H4M10 6l-6 6 6 6"/>',
    rotate: '<path d="M20 4v6h-6M19 10a8 8 0 1 0 1 5"/>', fit: '<path d="M3 3v18M21 3v18M7 12h10M10 9l-3 3 3 3M14 9l3 3-3 3"/>',
    reload: '<path d="M20 4v6h-6M4 20v-6h6M19 10A8 8 0 0 0 5 8M5 14a8 8 0 0 0 14 2"/>', stop: '<path d="M5 5h14v14H5z"/>',
    sun: '<path d="M8 8h8v8H8zM12 2v2M12 20v2M2 12h2M20 12h2"/>', privacy: '<path d="M4 3h16v18H4zM8 8h8M8 12h8"/><path class="d" d="M8 15h4v3H8z"/>'
  };
  Kit.iconNames = Object.keys(ICONS);
  Kit.sprite = function () { return '<svg width="0" height="0" style="position:absolute" aria-hidden="true" focusable="false">' + Kit.iconNames.map(function (n) { return '<symbol id="i-' + n + '" viewBox="0 0 24 24">' + ICONS[n].replace(/class="d"/g, 'class="k-d"') + '</symbol>'; }).join('') + '</svg>'; };
  // icon('lock') is decoration; icon('lock', {label:'Locked'}) has a name. size: s | l
  Kit.icon = function (name, o) {
    o = o || {}; if (!ICONS[name]) name = 'question';
    return '<svg' + at(o, 'k-ic' + (o.size ? ' k-ic-' + o.size : '')) + ' viewBox="0 0 24 24"' + (o.label ? ' role="img" aria-label="' + esc(o.label) + '"' : ' aria-hidden="true"') + '><use href="#i-' + name + '"/></svg>';
  };
  var ic = Kit.icon;
  var WORD = 'M152 96.98Q147.1 96.98 142.69 96Q138.29 95.02 134.9 92.86Q131.51 90.69 129.59 87.39Q127.67 84.08 127.67 79.35Q127.67 78.94 127.67 78.49Q127.67 78.04 127.76 77.8L139.84 77.8Q139.76 78.04 139.76 78.45Q139.76 78.86 139.76 79.18Q139.76 81.8 141.18 83.59Q142.61 85.39 145.39 86.29Q148.16 87.18 151.84 87.18Q154.2 87.18 156.04 86.9Q157.88 86.61 159.31 86.08Q160.73 85.55 161.67 84.82Q162.61 84.08 163.06 83.1Q163.51 82.12 163.51 80.9Q163.51 78.69 162.08 77.31Q160.65 75.92 158.16 74.94Q155.67 73.96 152.57 73.14Q149.47 72.33 146.2 71.47Q142.94 70.61 139.84 69.35Q136.73 68.08 134.29 66.29Q131.84 64.49 130.37 61.71Q128.9 58.94 128.9 55.02Q128.9 50.86 130.65 47.84Q132.41 44.82 135.59 42.86Q138.78 40.9 142.94 39.96Q147.1 39.02 152 39.02Q156.57 39.02 160.65 39.96Q164.73 40.9 167.84 42.94Q170.94 44.98 172.69 48.08Q174.45 51.18 174.45 55.43L174.45 56.41L162.61 56.41L162.61 55.76Q162.61 53.55 161.31 52Q160 50.45 157.63 49.55Q155.27 48.65 152.08 48.65Q148.65 48.65 146.24 49.31Q143.84 49.96 142.57 51.22Q141.31 52.49 141.31 54.2Q141.31 56.16 142.73 57.43Q144.16 58.69 146.65 59.63Q149.14 60.57 152.24 61.31Q155.35 62.04 158.61 62.94Q161.88 63.84 164.98 65.06Q168.08 66.29 170.53 68.12Q172.98 69.96 174.45 72.65Q175.92 75.35 175.92 79.1Q175.92 85.55 172.82 89.47Q169.71 93.39 164.33 95.18Q158.94 96.98 152 96.98ZM201.71 96.98Q194.86 96.98 190.2 94.57Q185.55 92.16 183.14 87.14Q180.73 82.12 180.73 74.53Q180.73 66.78 183.14 61.84Q185.55 56.9 190.24 54.45Q194.94 52 201.71 52Q206.12 52 209.67 53.06Q213.22 54.12 215.84 56.33Q218.45 58.53 219.8 61.76Q221.14 64.98 221.14 69.39L209.8 69.39Q209.8 66.45 208.9 64.57Q208 62.69 206.16 61.71Q204.33 60.73 201.55 60.73Q198.29 60.73 196.24 62.2Q194.2 63.67 193.22 66.53Q192.24 69.39 192.24 73.63L192.24 75.51Q192.24 79.67 193.27 82.53Q194.29 85.39 196.41 86.82Q198.53 88.24 201.96 88.24Q204.73 88.24 206.57 87.27Q208.41 86.29 209.39 84.33Q210.37 82.37 210.37 79.59L221.14 79.59Q221.14 83.76 219.8 87.02Q218.45 90.29 215.88 92.49Q213.31 94.69 209.71 95.84Q206.12 96.98 201.71 96.98ZM227.84 96L227.84 53.06L237.22 53.06L238.12 59.76L238.69 59.76Q239.51 57.63 240.82 55.88Q242.12 54.12 244.08 53.06Q246.04 52 248.65 52Q250.04 52 251.18 52.29Q252.33 52.57 252.9 52.82L252.9 63.1L249.39 63.1Q246.86 63.1 244.94 63.8Q243.02 64.49 241.71 65.96Q240.41 67.43 239.8 69.55Q239.18 71.67 239.18 74.53L239.18 96ZM257.06 46.78L257.06 36.98L268.41 36.98L268.41 46.78ZM257.06 96L257.06 53.06L268.41 53.06L268.41 96ZM288.16 96L272.16 53.06L284.16 53.06L290.45 71.18Q290.94 72.57 291.63 74.86Q292.33 77.14 293.06 79.67Q293.8 82.2 294.29 84.24L294.69 84.24Q295.27 82.37 295.92 79.88Q296.57 77.39 297.27 75.06Q297.96 72.73 298.45 71.18L304.73 53.06L316.16 53.06L300.08 96ZM339.43 96.98Q332.33 96.98 327.51 94.57Q322.69 92.16 320.24 87.18Q317.8 82.2 317.8 74.53Q317.8 66.78 320.24 61.84Q322.69 56.9 327.47 54.49Q332.24 52.08 339.18 52.08Q345.71 52.08 350.2 54.41Q354.69 56.73 356.98 61.59Q359.27 66.45 359.27 74.12L359.27 77.06L329.31 77.06Q329.47 80.82 330.49 83.43Q331.51 86.04 333.67 87.31Q335.84 88.57 339.43 88.57Q341.39 88.57 342.98 88.08Q344.57 87.59 345.71 86.61Q346.86 85.63 347.51 84.16Q348.16 82.69 348.16 80.82L359.27 80.82Q359.27 84.9 357.8 87.92Q356.33 90.94 353.71 92.94Q351.1 94.94 347.47 95.96Q343.84 96.98 339.43 96.98ZM329.47 69.88L347.59 69.88Q347.59 67.43 346.98 65.63Q346.37 63.84 345.31 62.69Q344.24 61.55 342.73 61.02Q341.22 60.49 339.35 60.49Q336.24 60.49 334.16 61.51Q332.08 62.53 330.98 64.61Q329.88 66.69 329.47 69.88ZM365.8 96L365.8 53.06L375.18 53.06L376.08 58.94L376.65 58.94Q378.12 56.82 380.2 55.27Q382.29 53.71 384.9 52.9Q387.51 52.08 390.61 52.08Q394.86 52.08 398.04 53.63Q401.22 55.18 402.98 58.53Q404.73 61.88 404.73 67.27L404.73 96L393.39 96L393.39 69.06Q393.39 67.02 392.9 65.59Q392.41 64.16 391.47 63.22Q390.53 62.29 389.14 61.88Q387.76 61.47 386.04 61.47Q383.51 61.47 381.47 62.69Q379.43 63.92 378.29 66.04Q377.14 68.16 377.14 70.94L377.14 96ZM432.65 96.98Q425.55 96.98 420.73 94.57Q415.92 92.16 413.47 87.18Q411.02 82.2 411.02 74.53Q411.02 66.78 413.47 61.84Q415.92 56.9 420.69 54.49Q425.47 52.08 432.41 52.08Q438.94 52.08 443.43 54.41Q447.92 56.73 450.2 61.59Q452.49 66.45 452.49 74.12L452.49 77.06L422.53 77.06Q422.69 80.82 423.71 83.43Q424.73 86.04 426.9 87.31Q429.06 88.57 432.65 88.57Q434.61 88.57 436.2 88.08Q437.8 87.59 438.94 86.61Q440.08 85.63 440.73 84.16Q441.39 82.69 441.39 80.82L452.49 80.82Q452.49 84.9 451.02 87.92Q449.55 90.94 446.94 92.94Q444.33 94.94 440.69 95.96Q437.06 96.98 432.65 96.98ZM422.69 69.88L440.82 69.88Q440.82 67.43 440.2 65.63Q439.59 63.84 438.53 62.69Q437.47 61.55 435.96 61.02Q434.45 60.49 432.57 60.49Q429.47 60.49 427.39 61.51Q425.31 62.53 424.2 64.61Q423.1 66.69 422.69 69.88ZM459.02 96L459.02 53.06L468.41 53.06L469.31 59.76L469.88 59.76Q470.69 57.63 472 55.88Q473.31 54.12 475.27 53.06Q477.22 52 479.84 52Q481.22 52 482.37 52.29Q483.51 52.57 484.08 52.82L484.08 63.1L480.57 63.1Q478.04 63.1 476.12 63.8Q474.2 64.49 472.9 65.96Q471.59 67.43 470.98 69.55Q470.37 71.67 470.37 74.53L470.37 96Z';
  // logo('lockup' | 'symbol', {mono:true})
  Kit.logo = function (kind, o) {
    o = o || {}; var sym = kind === 'symbol', c = 'k-logo' + (o.mono ? ' k-logo-mono' : '');
    return '<svg' + at(o, c) + ' viewBox="' + (sym ? '0 0 96 96' : '0 0 484 98') + '" role="img" aria-label="Scrivener"><path class="k-logo-f" d="M0 0H56V40H96V96H0Z"/><path class="k-logo-s" d="M64 0H96V32H64Z"/>' + (sym ? '' : '<path class="k-logo-w" d="' + WORD + '"/>') + '</svg>';
  };
  Kit.work = function () { return '<span class="k-work" aria-hidden="true"><i></i><i></i><i></i></span>'; };

  /* ================= buttons and links ================= */
  // button(label, {kind: primary|secondary|quiet|danger, size:'s', icon, iconAfter, href, busy, off:'reason', block, ...hooks})
  Kit.button = function (label, o) {
    o = o || {}; var a = Object.assign({}, o, { attrs: Object.assign({}, o.attrs) }), id;
    var cls = 'k-btn k-btn-' + (o.kind || 'secondary') + (o.size ? ' k-btn-' + o.size : '') + (o.block ? ' k-btn-block' : '');
    if (o.off) { id = uid('why'); a.attrs['aria-disabled'] = 'true'; a.attrs['aria-describedby'] = id; }
    if (o.busy) a.attrs['aria-busy'] = 'true';
    var inner = (o.busy ? Kit.work() : o.icon ? ic(o.icon) : '') + esc(label) + (o.iconAfter ? ic(o.iconAfter) : '');
    var html = o.href && !o.off ? '<a' + at(a, cls) + ' href="' + esc(o.href) + '">' + inner + '</a>' : '<button type="' + (o.submit ? 'submit' : 'button') + '"' + at(a, cls) + '>' + inner + '</button>';
    return o.off ? '<span class="k-off">' + html + '<span id="' + id + '">' + esc(o.off) + '</span></span>' : html;
  };
  Kit.iconButton = function (icon, label, o) {
    o = o || {}; var a = at(Object.assign({}, o, { attrs: Object.assign({ 'aria-label': label, title: label }, o.attrs) }), 'k-ib');
    return o.href ? '<a' + a + ' href="' + esc(o.href) + '">' + ic(icon) + '</a>' : '<button type="button"' + a + '>' + ic(icon) + '</button>';
  };
  Kit.link = function (label, href, o) { return '<a' + at(o, 'k-link') + ' href="' + esc(href) + '">' + ((o || {}).icon ? ic(o.icon, { size: 's' }) + ' ' : '') + esc(label) + '</a>'; };
  // Mock: an external link opens nothing, it says where it would go.
  Kit.externalLink = function (label, url, owner) { return '<a class="k-link k-ext" data-ext href="' + esc(url) + '" rel="noopener noreferrer">' + esc(label) + ic('external', { size: 's' }) + '<span class="k-sr"> opens the site of ' + esc(owner || 'the publisher') + '</span></a>'; };

  /* ================= form parts ================= */
  function lab(o, id) { var de = o.lang ? ' lang="' + esc(o.lang) + '"' : ''; return '<label class="k-lb" for="' + id + '"' + de + '>' + esc(o.label) + '</label>'; }
  function help(o, id) {
    return (o.error ? '<p class="k-er" id="' + id + '-e">' + ic('cross', { size: 's' }) + '<span>' + esc(o.error) + '</span></p>' : '') +
      (o.hint || o.counter ? '<p class="k-hp" id="' + id + '-h"><span>' + esc(o.hint) + '</span>' + (o.counter ? '<span class="k-nb">' + esc(o.counter) + '</span>' : '') + '</p>' : '');
  }
  function desc(o, id) { var d = [o.error && id + '-e', (o.hint || o.counter) && id + '-h'].filter(Boolean).join(' '); return (d ? ' aria-describedby="' + d + '"' : '') + (o.error ? ' aria-invalid="true"' : ''); }
  // input(label, {value, hint, error, counter, type, placeholder, readonly, num, icon, prefix, lang, ...hooks})
  Kit.input = function (label, o) {
    o = Object.assign({}, o, { label: label }); var id = o.id || uid('f');
    var el = '<input' + at(Object.assign({}, o, { id: id }), 'k-in' + (o.num ? ' k-in-num' : '')) + ' type="' + esc(o.type || 'text') + '" value="' + esc(o.value) + '" autocomplete="off"' + (o.placeholder ? ' placeholder="' + esc(o.placeholder) + '"' : '') + (o.readonly ? ' readonly' : '') + (o.num ? ' inputmode="decimal"' : '') + (o.name ? ' name="' + esc(o.name) + '"' : '') + desc(o, id) + '>';
    if (o.icon) el = '<span class="k-wrap k-wrap-lead">' + ic(o.icon) + el + '</span>';
    if (o.prefix) el = '<span class="k-pre"><span>' + esc(o.prefix) + '</span>' + el + '</span>';
    return '<div class="k-f">' + lab(o, id) + el + help(o, id) + '</div>';
  };
  // money('Amount', {value: 1}) takes Rappen or text
  Kit.moneyInput = function (label, o) { o = o || {}; return Kit.input(label, Object.assign({ prefix: o.currency || 'CHF', num: true, hint: "Write the amount like 1'234.50" }, o, { value: typeof o.value === 'number' ? D().fmt(o.value) : o.value })); };
  Kit.dateInput = function (label, o) { return Kit.input(label, Object.assign({ hint: 'Day, month, year, for example 01.01.1970' }, o)); };
  Kit.yearInput = function (label, o) { return Kit.input(label, Object.assign({ attrs: { inputmode: 'numeric', maxlength: 4 } }, o)); };
  Kit.searchInput = function (label, o) { return Kit.input(label, Object.assign({ icon: 'search', type: 'search', attrs: { maxlength: 200 } }, o)); };
  Kit.textarea = function (label, o) {
    o = Object.assign({}, o, { label: label }); var id = o.id || uid('f');
    return '<div class="k-f">' + lab(o, id) + '<textarea' + at(Object.assign({}, o, { id: id }), 'k-in') + (o.placeholder ? ' placeholder="' + esc(o.placeholder) + '"' : '') + desc(o, id) + '>' + esc(o.value) + '</textarea>' + help(o, id) + '</div>';
  };
  function opt(x) { return typeof x === 'object' ? x : { value: x, label: x }; }
  // select(label, options, {value, hint, error, hideLabel})
  Kit.select = function (label, options, o) {
    o = Object.assign({}, o, { label: label }); var id = o.id || uid('f');
    return '<div class="k-f">' + (o.hideLabel ? '<label class="k-sr" for="' + id + '">' + esc(label) + '</label>' : lab(o, id)) + '<span class="k-wrap"><select' + at(Object.assign({}, o, { id: id }), 'k-in') + desc(o, id) + '>' +
      options.map(function (x) { x = opt(x); return '<option value="' + esc(x.value) + '"' + (String(x.value) === String(o.value) ? ' selected' : '') + '>' + esc(x.label) + '</option>'; }).join('') + '</select>' + ic('down') + '</span>' + help(o, id) + '</div>';
  };
  // combo box: free text with suggestions
  Kit.combo = function (label, options, o) { var l = uid('l'); o = Object.assign({}, o); o.attrs = Object.assign({ list: l }, o.attrs); return Kit.input(label, o) + '<datalist id="' + l + '">' + options.map(function (x) { return '<option value="' + esc(opt(x).value) + '">'; }).join('') + '</datalist>'; };
  // checkbox: a tick is a yes from a person, so it is orange. {pick:true} = only selects a row: ink
  Kit.checkbox = function (label, o) {
    o = o || {}; var inp = { id: o.id, act: o.act, arg: o.arg, data: o.data, attrs: Object.assign({}, o.attrs) };
    if (o.hideLabel) inp.attrs['aria-label'] = label;
    return '<label class="k-ck' + (o.pick ? ' k-ck-pick' : '') + (o.cls ? ' ' + esc(o.cls) : '') + '"><input type="checkbox"' + at(inp) + (o.name ? ' name="' + esc(o.name) + '"' : '') + (o.checked ? ' checked' : '') + (o.disabled ? ' disabled' : '') + '>' + (o.hideLabel ? '' : '<span>' + (o.html || esc(label)) + (o.hint ? '<small>' + esc(o.hint) + '</small>' : '') + '</span>') + '</label>';
  };
  // radios(legend, options, {value, row:true}); option: text or {value,label,hint,disabled}
  Kit.radios = function (legend, options, o) {
    o = o || {}; var n = o.name || uid('r');
    return '<fieldset' + at(o, o.row ? 'k-rds-row' : '') + '><legend class="k-lb">' + esc(legend) + '</legend><div class="k-rdl">' + options.map(function (x) { x = opt(x); return '<label class="k-rd"><input type="radio" name="' + esc(n) + '" value="' + esc(x.value) + '"' + (String(x.value) === String(o.value) ? ' checked' : '') + (x.disabled ? ' disabled' : '') + '><span>' + esc(x.label) + (x.hint ? '<small>' + esc(x.hint) + '</small>' : '') + '</span></label>'; }).join('') + '</div>' + (o.hint ? '<p class="k-hp">' + esc(o.hint) + '</p>' : '') + '</fieldset>';
  };
  Kit.toggle = function (label, o) { o = o || {}; return '<label class="k-sw"><input type="checkbox" role="switch"' + at(o) + (o.checked ? ' checked' : '') + '><span>' + esc(label) + '</span></label>'; };
  // segmented(label, options, {value, act}): the pressed button gets aria-pressed, then "act" runs with data-arg
  Kit.segmented = function (label, options, o) {
    o = o || {}; return '<div class="k-seg" role="group" aria-label="' + esc(label) + '" data-seg>' + options.map(function (x) { x = opt(x); return '<button type="button" aria-pressed="' + (String(x.value) === String(o.value)) + '"' + at({ act: o.act, arg: x.value, data: x.data }) + '>' + esc(x.label) + '</button>'; }).join('') + '</div>';
  };
  // filterMenu('Year', [{label, count, checked}]): multi select with counts
  Kit.filterMenu = function (label, options, o) {
    var on = options.filter(function (x) { return x.checked; }).length; o = o || {};
    return '<details' + at(o, 'k-pick') + (on ? ' data-on' : '') + ' data-pop><summary>' + esc(label) + (on ? ' (' + on + ')' : '') + ic('down', { size: 's' }) + '</summary><div role="group" aria-label="' + esc(label) + '">' + (o.html || options.map(function (x) { x = opt(x); return Kit.checkbox(x.label, { pick: true, checked: x.checked, act: o.filterAct, arg: x.value, html: '<span>' + esc(x.label) + '</span><span class="k-muted">' + esc(x.count) + '</span>' }); }).join('')) + '</div></details>';
  };

  /* ================= tabs, table, pager, disclosure, menu ================= */
  // tabs(label, [{id, label, count, body}], activeId)
  Kit.tabs = function (label, items, active) {
    var u = uid('t'); active = active || items[0].id;
    return '<div data-tabs><div class="k-tabs" role="tablist" aria-label="' + esc(label) + '">' + items.map(function (t) { var on = t.id === active; return '<button type="button" role="tab" id="' + u + '-' + t.id + '" aria-controls="' + u + '-p-' + t.id + '" aria-selected="' + on + '"' + (on ? '' : ' tabindex="-1"') + ' data-tab="' + esc(t.id) + '">' + esc(t.label) + (t.count !== undefined ? ' <span>' + esc(t.count) + '</span>' : '') + '</button>'; }).join('') + '</div>' +
      items.map(function (t) { return '<div role="tabpanel" id="' + u + '-p-' + t.id + '" aria-labelledby="' + u + '-' + t.id + '"' + (t.id === active ? '' : ' hidden') + '>' + t.body + '</div>'; }).join('') + '</div>';
  };
  Kit.linkTabs = function (label, items) { return '<nav class="k-tabs" aria-label="' + esc(label) + '">' + items.map(function (t) { return '<a href="' + esc(t.href) + '"' + (t.current ? ' aria-current="page"' : '') + '>' + esc(t.label) + (t.count !== undefined ? ' <span>' + esc(t.count) + '</span>' : '') + '</a>'; }).join('') + '</nav>'; };
  /* table({caption, hideCaption, cols:[{label, r:true, sort:'asc'|'desc'|true, end:true, hide:true, narrow:true}], rows:[{cells:[html], select:true|false, selected, id}], foot:[html], phone:'cards'|'scroll'})
     Cells are HTML: use Kit.esc() for text. The first column is the title of the card on a phone. end = row menu, hide = not on a phone. */
  Kit.table = function (o) {
    var sel = o.rows.some(function (r) { return r.select; }), cards = o.phone !== 'scroll';
    return '<div class="k-tw' + (cards ? '' : ' k-tw-scroll') + '"' + (cards ? '' : ' tabindex="0" role="region" aria-label="' + esc(o.caption) + '"') + '><table class="k-t' + (cards ? ' k-t-cards' : '') + '" role="table"><caption' + (o.hideCaption === false ? '' : ' class="k-sr"') + '>' + esc(o.caption) + '</caption><thead role="rowgroup"><tr role="row">' +
      (sel ? '<th role="columnheader" class="k-tx">' + Kit.checkbox('Select all', { pick: true, hideLabel: true, act: 'select-all' }) + '</th>' : '') +
      o.cols.map(function (c) { return '<th role="columnheader" scope="col"' + (c.sort && c.sort !== true ? ' aria-sort="' + c.sort + 'ending"' : '') + ' class="' + (c.r ? 'k-r ' : '') + (c.narrow || c.end ? 'k-tx' : '') + '">' + (c.end ? '<span class="k-sr">' + esc(c.label) + '</span>' : c.sort ? '<button type="button" data-act="sort">' + esc(c.label) + (c.sort === true ? '' : ic(c.sort === 'asc' ? 'up' : 'down', { size: 's' })) + '</button>' : esc(c.label)) + '</th>'; }).join('') + '</tr></thead><tbody role="rowgroup">' +
      o.rows.map(function (r) {
        if (r.group) return '<tr role="row" class="k-grp"><th role="rowheader" colspan="' + (o.cols.length + (sel ? 1 : 0)) + '">' + esc(r.group) + '</th></tr>';
        return '<tr role="row"' + (r.selected ? ' aria-selected="true"' : '') + at({ id: r.id, data: r.data }) + '>' + (sel ? '<td role="cell" class="k-t-sel k-tx">' + Kit.checkbox('Select ' + (r.name || 'row'), { pick: true, hideLabel: true, checked: r.selected, act: 'select-row', arg: r.key }) + '</td>' : '') +
          r.cells.map(function (h, i) { var c = o.cols[i]; return '<td role="cell" class="' + (i === 0 ? 'k-t1 ' : '') + (c.r ? 'k-r ' : '') + (c.end ? 'k-t-end k-tx ' : '') + (c.hide ? 'k-hide ' : '') + (c.narrow ? 'k-tx' : '') + '"' + (i && !c.end ? ' data-label="' + esc(c.label) + '"' : '') + '>' + h + '</td>'; }).join('') + '</tr>';
      }).join('') + '</tbody>' + (o.foot ? '<tfoot><tr role="row">' + o.foot.map(function (h, i) { return '<td role="cell" class="' + (i === 0 ? 'k-t1 ' : '') + ((o.cols[i] || {}).r ? 'k-r' : '') + '"' + (i ? ' data-label="' + esc((o.cols[i] || {}).label) + '"' : '') + '>' + h + '</td>'; }).join('') + '</tr></tfoot>' : '') + '</table></div>';
  };
  Kit.pager = function (page, pages, total, unit) {
    return '<nav class="k-pager" aria-label="Pages">' + Kit.button('Previous', { size: 's', icon: 'left', off: false, attrs: page > 1 ? {} : { 'aria-disabled': 'true' }, act: 'page' }) + '<span>Page ' + page + ' of ' + pages + '</span>' + Kit.button('Next', { size: 's', iconAfter: 'right', attrs: page < pages ? {} : { 'aria-disabled': 'true' }, act: 'page' }) + (total !== undefined ? '<span class="k-muted">' + esc(total) + ' ' + esc(unit || 'documents') + '</span>' : '') + '</nav>';
  };
  Kit.disclosure = function (summary, body, o) { o = o || {}; return '<details' + at(o, 'k-dis') + (o.open ? ' open' : '') + '><summary>' + ic('right') + '<span>' + esc(summary) + '</span>' + (o.side ? '<span>' + o.side + '</span>' : '') + '</summary><div>' + body + '</div></details>'; };
  // menu(label, items, {icon, buttonHtml, left}); item: {label, icon, href, act|dialog|panel|toast, danger, line} or {title}
  Kit.menu = function (label, items, o) {
    o = o || {}; var id = uid('m');
    var hook = ' aria-haspopup="true" aria-expanded="false" aria-controls="' + id + '" data-menu';
    return '<div class="k-menu' + (o.left ? ' k-menu-left' : '') + '">' + (o.buttonHtml ? '<button type="button" class="' + esc(o.buttonCls || 'k-ib') + '" aria-label="' + esc(label) + '"' + hook + '>' + o.buttonHtml + '</button>' : o.text ? '<button type="button" class="k-btn k-btn-secondary k-btn-s"' + hook + '>' + esc(label) + ic('down', { size: 's' }) + '</button>' : '<button type="button" class="k-ib" aria-label="' + esc(label) + '" title="' + esc(label) + '"' + hook + '>' + ic(o.icon || 'more') + '</button>') +
      '<ul id="' + id + '" hidden>' + Kit.menuItems(items) + '</ul></div>';
  };
  Kit.menuItems = function (items) {
    return items.filter(Boolean).map(function (x) {
      if (x.title) return '<li class="k-menu-t' + (x.line ? ' k-menu-l' : '') + '">' + esc(x.title) + '</li>';
      var inner = (x.icon ? ic(x.icon) : '') + '<span>' + esc(x.label) + '</span>', c = x.danger ? 'k-menu-d' : '';
      return '<li' + (x.line ? ' class="k-menu-l"' : '') + '>' + (x.href ? '<a href="' + esc(x.href) + '"' + at(x, c) + '>' + inner + '</a>' : '<button type="button"' + at(x, c) + '>' + inner + '</button>') + '</li>';
    }).join('');
  };
  Kit.tooltip = function (html, text) { var id = uid('tip'); return '<span class="k-tip"><span aria-describedby="' + id + '" tabindex="0">' + html + '</span><span role="tooltip" id="' + id + '">' + esc(text) + '</span></span>'; };
  Kit.splitPane = function (leftHtml, rightHtml, percent) { return '<div class="k-split" style="--k-split:' + (percent || 50) + '%"><div>' + leftHtml + '</div><div role="separator" tabindex="0" aria-orientation="vertical" aria-label="Size of the two parts" aria-valuemin="25" aria-valuemax="75" aria-valuenow="' + (percent || 50) + '"></div><div>' + rightHtml + '</div></div>'; };

  /* ================= messages and states ================= */
  var TONE = { info: 'info', warning: 'unclear', danger: 'cross', checked: 'checked' };
  // notice(tone, title, text, {actions: html, bar: true}); tone "checked" only for something that a person checked
  Kit.notice = function (tone, title, text, o) { o = o || {}; return '<div' + at(o, 'k-note k-note-' + tone + (o.bar ? ' k-note-bar' : '')) + (tone === 'danger' ? ' role="alert"' : '') + '>' + ic(o.icon || TONE[tone]) + '<p><b>' + esc(title) + '</b> ' + (o.html || esc(text)) + '</p>' + (o.actions ? '<div class="k-row"' + (o.bar ? '' : ' style="grid-column:2"') + '>' + o.actions + '</div>' : '') + '</div>'; };
  var EMPTY = '<svg class="k-mini" viewBox="0 0 96 96" aria-hidden="true"><path d="M2 2H48V48H94V94H2Z"/><path d="M63 2H94V33H63Z"/></svg>';
  Kit.emptyArt = function () { return EMPTY; };
  Kit.emptyState = function (title, text, actions, o) { o = o || {}; return '<section' + at(o, 'k-stt') + '>' + EMPTY + '<h' + (o.level || 2) + '>' + esc(title) + '</h' + (o.level || 2) + '>' + (text ? '<p>' + esc(text) + '</p>' : '') + (actions ? '<div class="k-row">' + actions + '</div>' : '') + '</section>'; };
  // errorPanel(title, text, {actions, requestId})
  Kit.errorPanel = function (title, text, o) { o = o || {}; return '<section' + at(o, 'k-stt k-stt-bad') + ' role="alert"><span class="k-minib">' + ic('cross') + '</span><h2>' + esc(title || 'This part cannot be shown.') + '</h2><p>' + esc(text || 'Something went wrong. Try again. If it happens again, give the operator the number under “Details”.') + '</p><div class="k-row">' + (o.actions || Kit.button('Try again', { kind: 'primary', act: 'reload' })) + '</div>' + Kit.disclosure('Details', '<dl class="k-meta"><dt>Request</dt><dd class="k-mono">' + esc(o.requestId || 'TEST-0000-0000') + '</dd></dl>') + '</section>'; };
  // skeleton([{w,h}]) or skeleton(4)
  Kit.skeleton = function (rows, o) { if (typeof rows === 'number') { var n = rows; rows = []; while (n--) rows.push({ w: [100, 82, 94, 60][n % 4] }); } return '<div' + at(o, 'k-skel') + ' aria-hidden="true">' + rows.map(function (r) { return '<i style="--w:' + (r.w || 100) + '%;--h:' + (r.h || 2.25) + 'rem"></i>'; }).join('') + '</div>'; };
  Kit.loading = function (title, text, rows) { return '<section class="k-stt" aria-busy="true">' + Kit.skeleton(rows || 3) + '<h2>' + esc(title || 'Loading') + '</h2>' + (text ? '<p>' + esc(text) + '</p>' : '') + '<p class="k-st k-sm" role="status">' + Kit.work() + 'Loading</p></section>'; };
  Kit.meter = function (o) { // {label, text, parts:[{w: percent, kind: ''|'2'|'yes'}]}
    return '<div class="k-meter"><p><b>' + esc(o.label) + '</b><span>' + esc(o.text) + '</span></p><div class="k-bar" role="img" aria-label="' + esc(o.label + ': ' + o.text) + '">' + o.parts.map(function (p) { return '<i class="' + (p.kind ? 'k-bar-' + p.kind : '') + '" style="--w:' + p.w + '%"></i>'; }).join('') + '</div></div>';
  };
  Kit.progress = function (label, value, max, text, o) { return Kit.meter({ label: label, text: text || value + ' of ' + max, parts: [{ w: max ? 100 * value / max : 0, kind: (o || {}).yes ? 'yes' : '' }] }); };
  Kit.stepper = function (steps, now, o) { return '<ol class="k-steps' + ((o || {}).vertical ? ' k-steps-v' : '') + '" aria-label="Steps">' + steps.map(function (s, i) { var st = i + 1 < now ? 'done' : i + 1 === now ? 'now' : 'open'; return '<li data-s="' + st + '"' + (st === 'now' ? ' aria-current="step"' : '') + '><i aria-hidden="true">' + (st === 'done' ? ic('tick', { size: 's' }) : i + 1) + '</i><span>' + esc(s) + '<span class="k-sr">' + (st === 'done' ? ', done' : st === 'now' ? ', now' : '') + '</span></span></li>'; }).join('') + '</ol>'; };

  /* ================= data texts ================= */
  var STATE = { machine: 'Read by machine', calculated: 'Calculated', unclear: 'Unclear', checked: 'Checked by you' };
  Kit.stateWords = STATE;
  var MISSING = '<span aria-hidden="true">—</span><span class="k-sr">no value</span>';
  // money(5) -> CHF 0.05; money(null) -> a dash, read as "no value"
  Kit.money = function (a, o) { return a === null || a === undefined ? '<span class="k-money">' + MISSING + '</span>' : '<span class="k-money">' + ((o || {}).plain ? '' : '<small>CHF</small>') + D().fmt(a) + '</span>'; };
  Kit.text = function (t) { return t === null || t === undefined || t === '' ? MISSING : esc(t); };
  Kit.date = Kit.text; Kit.year = Kit.text;
  Kit.person = function (id) { return id ? esc(D().persons[id].name) : MISSING; };
  Kit.dot = function (state) { return '<i class="k-dot k-dot-' + esc(state) + '" aria-hidden="true">' + (state === 'unclear' ? '?' : state === 'bad' ? ic('cross', { size: 's' }) : '') + '</i>'; };
  Kit.valueState = function (state, word) { return '<span class="k-st">' + Kit.dot(state) + esc(word || STATE[state]) + '</span>'; };
  // state of a document in a list
  Kit.docState = function (doc) {
    var n = D().unchecked(doc.id).length;
    return { DUPLICATE: '<span class="k-st">' + ic('duplicate', { size: 's' }) + 'Possible duplicate</span>', NO_VALUES: '<span class="k-st">' + Kit.dot('none') + 'No values</span>', TO_CHECK: '<span class="k-st">' + Kit.dot(D().unchecked(doc.id).some(function (v) { return v.state === 'unclear'; }) ? 'unclear' : 'machine') + n + ' to check</span>', CHECKED: Kit.valueState('checked', 'Checked') }[D().docState(doc)];
  };
  var FIELD = { EMPTY: ['none', 'Nothing to fill'], NEEDS_CHECK: ['machine', 'Check first'], READY: ['ink', 'Ready'], IMPORT_IN_FORM: ['ink', 'Import the PDF in ZHprivateTax'], NOT_SUPPORTED: ['none', 'Not supported'] };
  Kit.fieldStates = FIELD;
  Kit.fieldState = function (r) { var m = D().mapState(r.field.id), dot = r.state === 'EMPTY' || r.state === 'NOT_SUPPORTED' ? 'none' : m; return '<span class="k-st">' + Kit.dot(dot) + FIELD[r.state][1] + '</span>'; };
  Kit.docTitle = function (doc, o) { o = o || {}; var t = D().types[doc.type]; return '<span class="k-st">' + ic('document') + '<span>' + (o.link === false ? '<b>' + esc(doc.name) + '</b>' : '<a class="k-link" href="#p06/' + doc.id + '">' + esc(doc.name) + '</a>') + (o.sub === false ? '' : '<br><span class="k-sm k-muted">' + esc(t.en) + (doc.year ? ', ' + doc.year : ', year not known') + '</span>') + '</span></span>'; };
  Kit.typeName = function (type) { var t = D().types[type]; return '<span lang="de">' + esc(t.de) + '</span>'; };
  Kit.machineMark = function (kind) { return '<span class="k-tag">' + ic('machine', { size: 's' }) + ({ ai: 'Made by AI', proposed: 'Proposed by AI', app: 'Found by the app' }[kind] || 'Read by machine') + '</span>'; };
  Kit.tag = function (text, o) { o = o || {}; return '<span class="k-tag' + (o.tone ? ' k-tag-' + o.tone : '') + '">' + (o.icon ? ic(o.icon, { size: 's' }) : '') + esc(text) + '</span>'; };
  Kit.mark = function (text, q) { var w = D().fold(q || '').replace(/"/g, '').split(/\s+/).filter(function (x) { return x.length > 1; }), out = '', i = 0; text = String(text); // marks the found words
    while (i < text.length) { var hit = 0; for (var n = 1; n <= text.length - i && !hit; n++) if (w.indexOf(D().fold(text.substr(i, n))) >= 0) hit = n; if (hit) { out += '<mark>' + esc(text.substr(i, hit)) + '</mark>'; i += hit; } else out += esc(text.charAt(i++)); }
    return out; };
  Kit.legend = function (counts, o) { o = o || {}; var w = { checked: 'Checked', calculated: 'Calculated', machine: 'Read by machine', unclear: 'Unclear', none: 'No paper or answer yet' }; return '<ul class="k-leg' + (o.row ? ' k-leg-row' : '') + '">' + Object.keys(w).map(function (k) { return '<li>' + Kit.dot(k) + '<span>' + w[k] + '</span>' + (counts ? '<b>' + counts[k] + '</b>' : '') + '</li>'; }).join('') + '</ul>'; };
  // one square per field of the return. cells: D.map()
  Kit.yearMap = function (cells, o) { o = o || {}; return '<ul class="k-map" style="--cols:' + (o.cols || 6) + '" aria-label="' + esc(o.label || 'Fields of the return') + '">' + cells.map(function (c) { var n = c.label + ': ' + (c.state === 'none' ? 'no paper or answer yet' : STATE[c.state].toLowerCase()); return '<li><a class="k-cell k-cell-' + c.state + '" href="' + esc(c.href) + '" aria-label="' + esc(n) + '" title="' + esc(n) + '">' + (c.state === 'unclear' ? '?' : '') + '</a></li>'; }).join('') + '</ul>'; };

  /* ================= value field ================= */
  function vsource(v) {
    if (v.inputs) return '<span class="k-notch"><button type="button" class="k-src" data-act="show-calc" data-arg="' + v.id + '" aria-label="' + v.n + ', show the calculation">' + v.n + '</button></span>';
    return v.page ? '<span class="k-notch"><button type="button" class="k-src" data-act="activate" data-arg="' + v.id + '" aria-label="Place ' + v.n + ' on page ' + v.page + '">' + v.n + '</button></span>' : '';
  }
  function vcontent(v) { return v.kind === 'money' ? Kit.money(v.amount) : Kit.text(v.text); }
  // fieldBox({label, sub, state, contentHtml, n, srcHref, srcLabel, active, dense, word}): the brand field without data
  Kit.fieldBox = function (o) {
    var src = o.srcHtml !== undefined ? o.srcHtml : o.n ? '<span class="k-notch">' + (o.srcHref ? '<a class="k-src" href="' + esc(o.srcHref) + '" aria-label="' + esc(o.srcLabel || 'Source ' + o.n) + '">' + esc(o.n) + '</a>' : '<span class="k-src">' + esc(o.n) + '</span>') + '</span>' : '';
    return '<div class="k-vfw"><div' + at(Object.assign({}, o, { data: Object.assign({ state: o.state, active: !!o.active }, o.data) }), 'k-vf' + (src ? '' : ' k-vf-nosrc') + (o.dense ? ' k-vf-dense' : '')) + '><span class="k-mk" aria-hidden="true">' + ic('tick') + '<b>?</b></span><span class="k-vl"' + (o.lang ? ' lang="' + o.lang + '"' : '') + '>' + esc(o.label) + (o.sub ? '<small lang="' + (o.subLang || 'en') + '">' + esc(o.sub) + '</small>' : '') + '<span class="k-vs" lang="en">' + esc(o.word || STATE[o.state]) + '</span></span><span class="k-va' + (o.textual ? ' k-va-t' : '') + '">' + o.contentHtml + '</span>' + src + '</div></div>';
  };
  // valueField('d01.gross', {active, dense}): one value of D.values
  Kit.valueField = function (id, o) {
    var v = typeof id === 'object' ? id : D().values[id]; o = o || {};
    return Kit.fieldBox({ label: v.en, sub: o.sub === false ? '' : (v.code ? v.code + ' ' : '') + v.de, subLang: 'de', state: v.state, contentHtml: vcontent(v), srcHtml: vsource(v), active: o.active, dense: o.dense, textual: v.kind !== 'money', data: { vf: v.id } });
  };
  // buttons and hints under a value
  Kit.valueActions = function (id) {
    var v = D().values[id], b = Kit.button, h = [], s = { size: 's' }, out;
    function B(label, act, kind) { return b(label, Object.assign({ kind: kind || 'quiet', act: act, arg: id }, s)); }
    if (v.dismissed) return '<p class="k-vhint">Not a value. It counts nowhere.</p>' + B('Take it back', 'undismiss', 'secondary');
    if (!v.page && !v.inputs) h.push('No place found on the page'); else if (v.why) h.push(esc(v.why)); else if (v.page) h.push('Page ' + v.page);
    if (v.corrected) h.push('Corrected by you');
    if (v.differs !== undefined) h.push('A new reading differs: ' + 'CHF ' + D().fmt(v.differs));
    if (v.before) h.push('Year before: CHF ' + D().fmt(D().values[v.before].amount) + ', checked');
    if (v.state === 'checked') out = B('Take it back', 'uncheck') + (v.inputs ? B('Show calculation', 'show-calc') : B('Correct', 'correct')) + B('History', 'history');
    else if (v.inputs) out = b('Confirm', Object.assign({ kind: 'primary', act: 'check', arg: id, off: D().canConfirm(v) ? '' : 'Check its inputs first.' }, s)) + B('Show calculation', 'show-calc');
    else if (v.state === 'unclear') out = B('Enter the amount', 'correct', 'primary') + B('Not a value', 'dismiss') + B('History', 'history');
    else out = B('Check', 'check', 'primary') + B('Correct', 'correct', 'secondary') + B('Not a value', 'dismiss') + B('History', 'history');
    return (h.length ? '<p class="k-vhint">' + h.map(function (x) { return x.replace(/\.$/, ''); }).join('. ') + '.</p>' : '') + out;
  };
  // valueItem = field + actions. compact: actions only on the active item. Put the items in <div data-vlist>
  Kit.valueItem = function (id, o) { o = o || {}; return '<div class="k-vi" data-vi="' + esc(id) + '"' + (o.compact ? ' data-compact' : '') + ' tabindex="' + (o.active ? 0 : -1) + '">' + Kit.valueField(id, o) + '<div class="k-vact"' + (o.compact && !o.active ? ' hidden' : '') + '>' + Kit.valueActions(id) + '</div></div>'; };
  // valueList(docId, {filter:'open'|'all', compact, active}): in the order of the specification
  Kit.valueList = function (docId, o) {
    o = o || {}; var rank = function (v) { return v.state === 'unclear' ? 0 : v.differs !== undefined ? 1 : v.state === 'machine' ? (v.main ? 2 : 3) : v.state === 'calculated' ? 4 : 5; };
    var l = D().doc[docId].values.filter(function (v) { return o.filter !== 'open' || v.state !== 'checked'; });
    if (o.order !== 'paper') l = l.slice().sort(function (a, b) { return rank(a) - rank(b) || a.n - b.n; });
    var act = o.active || (l[0] || {}).id;
    return '<div class="k-fields" data-vlist="' + docId + '" role="group" aria-label="Values of ' + esc(D().doc[docId].name) + '">' + l.map(function (v) { return Kit.valueItem(v.id, { compact: o.compact, active: v.id === act, dense: o.dense }); }).join('') + '</div>';
  };
  Kit.keysHint = function () { return '<p class="k-sm k-muted">Keys in the list: arrows move, Enter checks, E corrects, D not a value, H history.</p>'; };
  Kit.valueHistory = function (id) { var v = D().values[id]; return Kit.runSteps(v.history.slice().reverse().map(function (h) { var you = h.what.indexOf('checked') === 0 || h.what.indexOf('corrected') === 0; return { state: you ? 'you' : 'done', html: esc(h.who + ' ' + h.what) + ': ' + (h.amount !== undefined ? Kit.money(h.amount) : Kit.text(h.text)), sub: h.at }; })); };
  // steps: D.guideField(id).steps.s, or Kit.valueSteps(id)
  Kit.valueSteps = function (id) { return D().values[id].inputs.map(function (i) { var v = D().values[i[1]]; return { sign: i[0], de: v.de, en: v.en, amount: v.amount, state: v.state, value: v.id, doc: v.doc }; }); };
  Kit.calculation = function (steps, result, o) {
    return '<table class="k-calc"><caption class="k-sr">Calculation</caption><tbody>' + steps.map(function (s, i) {
      var href = s.value ? '#p06/' + s.doc : s.field ? '#p12/' + s.field : s.source ? '#p20/' + s.source + '.' + s.page : '', name = '<span lang="' + (s.own ? 'en' : 'de') + '">' + esc(s.de) + '</span>';
      var sub = s.value ? D().doc[s.doc].name + ', ' + STATE[s.state].toLowerCase() : s.constant ? D().source[s.source].title + ', page ' + s.page : s.own ? (s.state === 'question' ? 'No answer yet' : 'Your entry') : s.en;
      return '<tr><td>' + (s.sign === 'min' ? (i ? 'or' : '') : i || s.sign === '-' ? esc(s.sign === '-' ? '−' : '+') : '') + '</td><td>' + (href ? '<a href="' + href + '">' + name + '</a>' : name) + '<br><span class="k-muted">' + esc(sub) + '</span></td><td>' + Kit.money(s.amount) + '</td></tr>';
    }).join('') + '<tr><td>=</td><td>' + esc((o || {}).label || (steps.some(function (s) { return s.sign === 'min'; }) ? 'The smaller amount' : 'Result')) + '</td><td>' + Kit.money(result) + '</td></tr></tbody></table>';
  };

  /* ================= work and uploads ================= */
  // jobState(state, {reason, progress, mins, locked, code, size})
  Kit.jobState = function (s, o) {
    o = o || {}; var why = (D().failures[o.code] || [o.reason || 'A technical error. The original is safe.'])[0], w = Kit.work(), wait = ic('clock', { size: 's' });
    var m = {
      RECEIVING: [w, 'Sending, ' + (o.progress || 0) + '%'], WAITING: [wait, 'Waits. 3 files are sent at the same time'], STORED: [wait, 'Stored. Not read yet'], READING: [w, 'Reading' + (o.step ? ', ' + o.step.toLowerCase() : '')],
      SPLIT_REVIEW: [ic('split', { size: 's' }), 'Your decision is needed: split this scan', 'dec'], READ: [ic('tick', { size: 's' }), 'Read'], FAILED: [ic('cross', { size: 's' }), (o.job ? 'Failed: ' : 'Reading failed: ') + why, 'bad'],
      BLOCKED: [ic('alert', { size: 's' }), 'Virus found. The file can only be deleted', 'bad'], REFUSED: [ic('cross', { size: 's' }), 'Not sent. ' + (o.reason || ''), 'bad'],
      WAITING_UNLOCK: [ic('lock', { size: 's' }), 'Waits for unlock'], QUEUED: [wait, 'In the queue'], STARTING: [w, 'Work starts'], RUNNING: [w, 'Work runs since ' + (o.mins || 0) + ' min'],
      RESULT_STORED: [w, o.locked ? 'Done. The result waits for unlock' : 'Done. The result is taken over'], DONE: [ic('tick', { size: 's' }), 'Done'], CANCELLED: [ic('stop', { size: 's' }), 'Stopped']
    }[s] || [ic('unclear', { size: 's' }), 'Unknown state'];
    return '<span class="k-job' + (m[2] ? ' k-job-' + m[2] : '') + '">' + m[0] + '<span>' + esc(m[1]) + '</span></span>';
  };
  Kit.uploadState = Kit.jobState;
  Kit.uploadRow = function (u) {
    var b = function (l, x) { return Kit.button(l, Object.assign({ kind: 'quiet', size: 's' }, x)); }, del = b('Delete', { dialog: 'delete-upload', arg: u.id });
    var a = { SPLIT_REVIEW: b('Check the split', { href: '#p07/' + u.id }), READING: b('Cancel', { toast: 'Reading is stopped. The file stays stored.' }), STORED: b('Read now', { toast: 'Reading starts.' }) + del, FAILED: b('Read again', { toast: 'The app reads the file again.' }) + b('Download original', { act: 'download', arg: u.name }) + del, BLOCKED: del, RECEIVING: b('Cancel', { act: 'upload-remove', arg: u.id }), WAITING: b('Remove', { act: 'upload-remove', arg: u.id }), REFUSED: b('Remove', { act: 'upload-remove', arg: u.id }), READ: '' }[u.state] || '';
    return '<li class="k-urow" data-upload="' + esc(u.id) + '" data-state="' + u.state + '">' + ic('document') + '<div><b>' + esc(u.name) + '</b><div class="k-sm">' + Kit.jobState(u.state, u) + '</div>' + (u.state === 'RECEIVING' ? '<div class="k-bar" aria-hidden="true"><i style="--w:' + u.progress + '%"></i></div>' : '') + '</div><span class="k-sm k-muted k-nb">' + esc(u.size) + '</span>' + (a ? '<div class="k-uact">' + a + '</div>' : '') + '</li>';
  };
  Kit.uploadRows = function (list) { return '<ul data-uploads>' + list.map(Kit.uploadRow).join('') + '</ul>'; };
  // fileDrop({state:'idle'|'over'|'off', title, off:'reason'})
  Kit.fileDrop = function (o) {
    o = o || {}; var off = o.state === 'off';
    return '<div class="k-up' + (o.state === 'over' ? ' k-up-over' : off ? ' k-up-off' : '') + '" data-drop><svg class="k-upart" viewBox="0 0 200 200" aria-hidden="true"><path d="M2 2H116.3V83.7H198V198H2Z"/><path d="M132.7 2H198V67.3H132.7Z"/></svg><h3>' + esc(o.title || (o.state === 'over' ? 'Let go to add the files' : 'Put your papers here')) + '</h3><p class="k-sm">' + esc(off ? o.off : D().uploadLimits) + '</p><div class="k-row">' + Kit.button('Choose files', { kind: 'primary', icon: 'add', act: 'fake-upload', attrs: off ? { 'aria-disabled': 'true' } : {} }) + (off ? '' : Kit.button('Take a photo', { icon: 'photo', act: 'fake-upload', arg: 'photo' })) + '</div>' + (off ? '' : '<p class="k-sm">One photo is one page. Scan a letter with several pages to one PDF.</p>') + '</div>';
  };
  // content of the upload panel. {full:true} = vault is full, {consent:false} = no AI consent
  Kit.uploadPanel = function (o) {
    o = o || {}; var p = D().providers[0], l = D().uploadList, no = l.filter(function (u) { return u.state === 'REFUSED'; }).length, sent = l.filter(function (u) { return u.state === 'STORED'; }).length;
    return (o.full ? Kit.notice('danger', 'Your vault is full.', 'Delete documents, or export and delete old years.', { actions: Kit.button('Open the export', { size: 's', href: '#p26' }) }) : '') + Kit.fileDrop(o.full ? { state: 'off', title: 'No space left', off: 'New files are possible after you delete documents.' } : {}) +
      '<p class="k-sm">' + (o.consent === false ? 'Without AI consent the app reads only the text. ' + Kit.button('Add consent', { kind: 'quiet', size: 's', dialog: 'ai-consent-read' }) : 'Values are read by ' + esc(p.name) + ' in ' + esc(p.country) + '. ' + Kit.link('AI settings', '#p25')) + '</p>' +
      (o.full ? '' : '<div>' + Kit.uploadRows(l) + '<p class="k-sm" style="margin-top:var(--space-3)" data-upload-sum><b>' + sent + ' of ' + (l.length - no) + ' sent. ' + no + ' refused.</b> ' + esc(D().uploadEstimate) + '.</p></div>');
  };

  /* ================= paper and page viewer ================= */
  // paper(docId, {page, active: valueId, marks:false, hit: valueId, label}): a drawn page. Set the width on the container.
  Kit.paper = function (docId, o) {
    o = o || {}; var d = D().doc[docId], t = D().types[d.type], p = o.page || 1, vals = d.values.filter(function (v) { return v.page === p; }), lay = { form: 'k-pform', list: 'k-plist' }[t.layout] || '';
    var gr = function (w) { return '<div class="k-gr" style="--w:' + w + '%"></div>'; };
    var rows = vals.map(function (v) {
      var am = v.kind === 'money' ? (v.amount === null || v.state === 'unclear' ? '<i class="k-smudge"></i>' : D().fmt((v.history.filter(function (h) { return h.who === 'Machine' || h.who === 'App'; })[0] || v).amount)) : esc(D().paperText(v.text));
      return '<div class="k-ln' + (o.hit === v.id ? ' k-hit' : '') + '">' + (lay === 'k-pform' ? '<span><b>' + esc(v.code || v.n) + '</b></span>' : '') + '<span>' + esc(v.de) + '</span><span>' + am + '</span>' + (o.marks === false ? '' : '<button type="button" class="k-mark" data-mark="' + v.id + '" aria-pressed="' + (o.active === v.id) + '" aria-label="' + esc('Place ' + v.n + ': ' + v.en) + '"><span>' + v.n + '</span></button>') + '</div>';
    }).join('');
    return '<figure class="k-paper ' + lay + '" data-theme="light" data-paper="' + docId + '" lang="de" aria-label="' + esc(o.label || 'Page ' + p + ', image') + '"><div class="k-pp"><header><div><b>' + esc(d.issuer) + '</b>TEST-Strasse 0<br>0000 TEST</div><div>TEST-Dokument<br>' + esc(d.uploaded) + '</div></header>' + (p === 1 ? '<div class="k-grs">' + gr(26) + gr(32) + gr(22) + '</div>' : '') +
      '<div class="k-pt">' + esc(d.type === 'other' ? 'TEST-Schreiben' : t.de + (d.year ? ' ' + d.year : '')) + '</div>' + (t.layout === 'form' ? '' : '<div class="k-grs">' + gr(92) + gr(78) + '</div>') + (rows ? '<div class="k-lns">' + rows + '</div>' : '<div class="k-grs">' + [96, 88, 93, 70, 0, 90, 95, 60].map(gr).join('') + '</div>') + '<div class="k-grs">' + gr(84) + gr(90) + gr(45) + '</div>' + (vals.length < 6 ? '<div class="k-grs" style="margin-top:3cqi">' + gr(30) + gr(94) + gr(88) + gr(91) + gr(38) + '</div>' : '') + (vals.length < 4 ? '<div class="k-grs" style="margin-top:3cqi">' + gr(96) + gr(82) + gr(64) + '</div>' : '') + '<div class="k-grs" style="margin-top:5cqi">' + gr(20) + '<div style="width:26cqi;border-bottom:1px solid var(--color-line-strong);height:6cqi"></div>' + gr(16) + '</div><footer><span>' + esc(d.name) + '</span><span>Seite ' + p + ' von ' + d.pages + '</span></footer></div></figure>';
  };
  // small picture of any page: thumb({title, issuer, empty, n}) for scans, or thumbOf(docId)
  Kit.thumb = function (o) { return '<figure class="k-paper" data-theme="light" lang="de" aria-label="' + esc(o.label || 'Page ' + o.n + ', image') + '"><div class="k-pp" style="font-size:4.4cqi">' + (o.empty ? '<div class="k-empty-page"></div>' : '<header><div><b style="font-size:5.5cqi">' + esc(o.issuer) + '</b></div></header><div class="k-pt" style="font-size:7cqi">' + esc(o.title) + '</div><div class="k-grs">' + [90, 76, 84, 0, 92, 60, 88, 80, 40].map(function (w) { return '<div class="k-gr" style="--w:' + w + '%"></div>'; }).join('') + '</div>') + '</div></figure>'; };
  Kit.pageText = function (docId, page, o) { return '<div class="k-ptext" lang="de" data-ptext>' + D().pageText(docId, page).map(function (l) { return l.a ? '<p data-t><span>' + Kit.mark(l.t, (o || {}).q) + '</span><span>' + esc(l.a) + '</span></p>' : '<p>' + Kit.mark(l.t, (o || {}).q) + '</p>'; }).join('') + '</div>'; };
  // pageViewer(docId, {page, active, tools:false}): image and text form, zoom, turn, pages
  Kit.pageViewer = function (docId, o) {
    o = o || {}; var d = D().doc[docId], p = o.page || 1;
    return '<section class="k-view" data-view="' + docId + '" data-page="' + p + '" data-zoom="100" data-turn="0" aria-label="Page viewer"><div class="k-vbar">' + Kit.segmented('Form of the page', [{ value: 'image', label: 'Image' }, { value: 'text', label: 'Text' }], { value: 'image', act: 'view-mode' }) +
      '<span class="k-vgrp">' + Kit.iconButton('minus', 'Smaller', { act: 'zoom', arg: -25 }) + '<output>100%</output>' + Kit.iconButton('plus', 'Larger', { act: 'zoom', arg: 25 }) + Kit.iconButton('fit', 'Fit the width', { act: 'zoom', arg: 0 }) + Kit.iconButton('rotate', 'Turn the page', { act: 'turn' }) + '</span>' +
      '<span class="k-vgrp">' + (d.pages > 1 ? Kit.iconButton('left', 'Previous page', { act: 'view-page', arg: -1 }) : '') + '<span data-pageno>Page ' + p + ' of ' + d.pages + (d.scan ? ' (page ' + d.scan.from + ' of the scan)' : '') + '</span>' + (d.pages > 1 ? Kit.iconButton('right', 'Next page', { act: 'view-page', arg: 1 }) : '') + '</span></div>' +
      '<div class="k-vscroll" tabindex="0" role="region" aria-label="Page"><div class="k-vpage">' + Kit.paper(docId, { page: p, active: o.active, marks: o.marks, hit: o.hit }) + '</div></div></section>';
  };

  /* ================= sources, answers, proposals ================= */
  // cite(1, {controls: id of the card}): the source square in a text
  Kit.cite = function (n, o) { o = o || {}; return '<button type="button" class="k-cite" data-act="cite" data-arg="' + esc(n) + '"' + (o.controls ? ' aria-controls="' + esc(o.controls) + '"' : '') + ' aria-label="Show source ' + esc(n) + '"' + (o.expanded !== undefined ? ' aria-expanded="' + !!o.expanded + '"' : '') + '>' + esc(n) + '</button>'; };
  // citationCard({n, source, page, quote, explain}) or ({n, value}); ids: cite-<n>
  Kit.citationCard = function (c, o) {
    o = o || {}; var head = '<span class="k-notch"><span class="k-src">' + esc(c.n) + '</span></span>', id = o.id || 'cite-' + c.n;
    if (c.value) { var v = D().values[c.value], d = D().doc[v.doc]; return '<article class="k-scard" id="' + id + '" tabindex="-1">' + head + '<h3>' + esc(v.en) + '</h3><p style="margin:var(--space-3) 0"><b class="k-lg">' + vcontent(v) + '</b><br><span data-bind="value-state" data-arg="' + v.id + '">' + Kit.valueState(v.state) + '</span></p><p class="k-sm">' + esc(d.name) + (v.page ? ', page ' + v.page : '') + '</p><p style="margin-top:var(--space-3)">' + Kit.link('Open the document', '#p06/' + d.id) + '</p></article>'; }
    var s = D().source[c.source], bad = o.withdrawn || s.state === 'WITHDRAWN';
    return '<article class="k-scard' + (bad ? ' k-scard-bad' : '') + '" id="' + id + '" tabindex="-1">' + head + '<h3 lang="de">' + esc(s.title) + '</h3>' + (bad ? '<p class="k-er">' + ic('cross', { size: 's' }) + 'This source was withdrawn on ' + esc(s.withdrawnOn || '15.03.1970') + '.</p>' : '') + (c.quote ? '<blockquote lang="de">' + esc(c.quote) + '</blockquote>' : '') + (c.explain ? '<p class="k-sm" style="margin-bottom:var(--space-3)">' + esc(c.explain) + '</p>' : '') +
      '<dl class="k-meta"><dt>Publisher</dt><dd>' + esc(s.publisher) + '</dd><dt>Page</dt><dd>' + esc(c.page) + '</dd><dt>Tax year</dt><dd>' + s.year + '</dd><dt>Downloaded</dt><dd>' + s.downloaded + '</dd></dl>' + (c.quote && !bad ? '<p class="k-ok">' + ic('source') + 'The app found this text in the source</p>' : '') + '<p style="margin-top:var(--space-4)">' + Kit.link('Open the source', '#p20/' + s.id + '.' + c.page) + '</p></article>';
  };
  var STM = { rule: 'Rule', amount: 'Amount', explain: 'Explanation', unknown: 'Unknown' };
  Kit.statement = function (s) {
    var v = s.value && D().values[s.value];
    return '<li class="k-stm k-stm-' + s.type + '"><b>' + STM[s.type] + '</b><div>' + (v ? '<p>' + esc(s.text) + '</p><p>' + vcontent(v) + (s.cite || []).map(function (n) { return Kit.cite(n); }).join('') + '</p><span data-bind="value-state-long" data-arg="' + v.id + '">' + Kit.binds['value-state-long'](v.id) + '</span>' : '<p>' + esc(s.text) + (s.cite || []).map(function (n) { return Kit.cite(n); }).join('') + '</p>') + '</div></li>';
  };
  Kit.statements = function (list) { return '<ul>' + list.map(Kit.statement).join('') + '</ul>'; };
  Kit.finding = function (f) { return '<li class="k-stm"><b>' + esc(f.kind) + '</b><div><p>' + esc(f.text) + '</p><p>' + Kit.link(f.link, f.href) + '</p></div></li>'; };
  // proposal card. state: open | accepted | rejected | outdated
  Kit.proposal = function (p) {
    var done = { accepted: 'You accepted this proposal.', rejected: 'You rejected this proposal. Nothing was changed.', outdated: 'The value changed since this proposal.' }[p.state];
    var now = p.kind === 'value' ? Kit.money(p.now) : esc(p.nowText), to = p.kind === 'value' ? Kit.money(p.to) : esc(p.toText);
    var doc = p.value && D().values[p.value].doc;
    return '<article class="k-prop" data-prop="' + p.id + '" data-s="' + p.state + '"><div>' + Kit.machineMark('proposed') + '<h3 style="margin-top:var(--space-2)">' + esc(p.target) + '</h3></div><div class="k-now"><div><small>Now</small>' + now + '</div>' + ic('arrow') + '<div><small>New</small>' + (p.kind === 'value' ? to : '<span class="k-lg">' + to + '</span>') + '</div></div><p>' + esc(p.why) + '</p>' +
      (p.state === 'open' ? (doc ? '<div data-seen hidden style="max-width:18rem">' + Kit.paper(doc, { marks: false }) + '</div>' : '') + '<div class="k-row">' + (doc && !p.seen ? Kit.button('Accept', { kind: 'primary', off: 'Look at the page first.' }) + Kit.button('Show the page', { act: 'prop-show', arg: p.id }) : Kit.button('Accept', { kind: 'primary', act: 'prop-accept', arg: p.id })) + Kit.button('Reject', { act: 'prop-reject', arg: p.id }) + '</div>' : '<p class="k-st"><span class="k-dot ' + (p.state === 'accepted' ? 'k-dot-checked' : 'k-dot-none') + '" aria-hidden="true"></span>' + done + '</p>') + '</article>';
  };
  Kit.providerFacts = function (id) { var p = D().providers.filter(function (x) { return x.id === id; })[0] || D().providers[0]; return '<dl class="k-meta"><dt>Provider</dt><dd><b>' + esc(p.name) + '</b></dd><dt>Model</dt><dd>' + esc(p.model) + '</dd><dt>Processed in</dt><dd>' + esc(p.country) + '</dd><dt>Stored in</dt><dd>' + esc(p.storage) + '</dd><dt>Storage time</dt><dd>' + esc(p.retention) + '</dd></dl>'; };
  Kit.costMeter = function (b) { b = b || D().budget; var f = D().fmt, pc = Math.round(100 * b.used / b.limit); return Kit.meter({ label: pc + '% of CHF ' + f(b.limit) + ' used this month', text: 'used CHF ' + f(b.used) + ', reserved CHF ' + f(b.reserved), parts: [{ w: 100 * b.used / b.limit }, { w: 100 * b.reserved / b.limit, kind: '2' }] }); };
  // consentCard: what leaves, where it goes, how long the yes is valid. docs: ids
  Kit.consentCard = function (docs, o) {
    o = o || {}; var p = D().providers[0], n = plural(docs.length, 'paper');
    return '<section class="k-cons"><div><h2>Send ' + n + ' to ' + esc(p.name) + '?</h2><p style="margin-top:var(--space-3)">The provider can read them while it works on your question.</p></div><div class="k-route"><div><div><b>From your vault</b><ul>' + docs.map(function (d) { return '<li>' + ic('document') + esc(D().doc[d].name) + '</li>'; }).join('') + '</ul></div><span>' + ic('arrow') + '</span><div><b>' + esc(p.name) + '</b><p class="k-sm">Country: ' + esc(p.country) + '<br>Storage: ' + esc(p.retention) + '</p></div></div></div><p class="k-sm k-muted">This yes is for this one question. The next question asks again.</p><div class="k-even">' + Kit.button('Send ' + n, Object.assign({ kind: 'primary', href: '#p17-running/r6' }, o.yes)) + Kit.button('Do not send', Object.assign({ act: 'close', toast: 'Nothing was sent.' }, o.no)) + '</div></section>';
  };
  // runSteps([{state: you|done|now|wait|failed, text | html, sub}])
  Kit.runSteps = function (steps) { return '<ol class="k-run">' + steps.map(function (s, i) { return '<li data-s="' + s.state + '"' + (s.state === 'now' ? ' aria-current="step"' : '') + '><i aria-hidden="true">' + (s.state === 'you' || s.state === 'done' ? ic('tick') : s.state === 'now' ? Kit.work() : s.state === 'failed' ? ic('cross') : i + 1) + '</i><div>' + (s.html || esc(s.text)) + (s.sub ? '<small>' + esc(s.sub) + '</small>' : '') + '</div></li>'; }).join('') + '</ol>'; };
  // steps of a run by its job state: queued | starting | running | checking | done
  Kit.runProgress = function (now, mins, docs) {
    var order = ['queued', 'starting', 'running', 'checking', 'done'], at0 = order.indexOf(now), t = ['Waits for a free place', 'A separate closed environment starts', 'The analyst works, ' + (mins || 0) + ' min (max 30 min)', 'The app checks citations and amounts', 'Answer'];
    return Kit.runSteps([{ state: 'you', text: 'You approved ' + plural(docs || 3, 'paper'), sub: '01.04.1970, 14:01' }].concat(t.map(function (x, i) { return { state: i < at0 ? 'done' : i === at0 ? 'now' : 'wait', text: x, sub: i === 3 ? 'Done by normal code, not by the AI' : '' }; })));
  };

  /* ================= checklist, documents to choose, keys ================= */
  var CHECK = { MISSING: ['none', 'Missing'], TO_CHECK: ['machine', 'To check'], PRESENT: ['checked', 'Here'], NOT_NEEDED: ['ink', 'Not needed'] };
  Kit.checkWords = CHECK;
  Kit.checklistRow = function (it) {
    var s = D().checkState(it), b = function (l, o) { return Kit.button(l, Object.assign({ size: 's' }, o)); };
    var who = it.person ? D().persons[it.person].name : it.issuer || '';
    return '<div class="k-clw" data-check="' + it.id + '"><div class="k-cl">' + Kit.dot(CHECK[s][0]) + '<div><h4>' + esc(it.en) + (who ? ', ' + esc(who) : '') + '</h4><p class="k-muted"><span lang="de">' + esc(it.de) + '</span>. ' + CHECK[s][1] + '.' + (it.before ? ' Was here last year.' : '') + (s === 'NOT_NEEDED' ? ' Set by you.' : '') + '</p>' + (it.docs.length ? '<p>' + it.docs.map(function (d) { return Kit.link(D().doc[d].name, '#p06/' + d); }).join(', ') + '</p>' : '') + '</div><div class="k-row">' + (s === 'MISSING' ? b('Upload', { panel: 'upload', icon: 'add' }) + b('Not needed', { kind: 'quiet', act: 'not-needed', arg: it.id }) : s === 'TO_CHECK' ? b('Check', { href: '#p06/' + it.docs[0] }) : s === 'NOT_NEEDED' ? b('Needed again', { kind: 'quiet', act: 'needed', arg: it.id }) : '') + '</div></div></div>';
  };
  // documentPicker([{doc, why, on}])
  Kit.documentPicker = function (list, o) {
    o = o || {}; return '<ul class="k-docs" data-picker>' + list.map(function (x) { var d = D().doc[x.doc]; return '<li>' + Kit.checkbox(d.name, { checked: x.on, pick: true, act: 'pick-doc', arg: x.doc, html: '<b>' + esc(d.name) + '</b><small>' + esc(D().types[d.type].en + ', ' + (d.year || 'year not known') + ', ' + plural(d.pages, 'page')) + (x.why ? '. ' + esc(x.why.charAt(0).toUpperCase() + x.why.slice(1)) : '') + '</small>' }) + Kit.button('Show', { kind: 'quiet', size: 's', act: 'peek', arg: d.id }) + '</li>'; }).join('') + '</ul>';
  };
  Kit.qr = function () { // drawn, not readable: the word TEST is in the middle
    var r = 0, s = ''; for (var y = 0; y < 21; y++) for (var x = 0; x < 21; x++) { r = (r * 73 + 41 + x * y) % 97; var eye = (x < 7 && y < 7) || (x > 13 && y < 7) || (x < 7 && y > 13), mid = y > 7 && y < 13 && x > 2 && x < 18; if (!eye && !mid && r % 2) s += 'M' + x + ' ' + y + 'h1v1h-1z'; }
    [[0, 0], [14, 0], [0, 14]].forEach(function (e) { s += 'M' + e[0] + ' ' + e[1] + 'h7v7h-7zm1 1v5h5v-5zm1 1h3v3h-3z'; });
    return '<svg class="k-qr" viewBox="-2 -2 25 25" role="img" aria-label="Drawn TEST code, not a real key"><path fill="currentColor" fill-rule="evenodd" d="' + s + '"/><text x="10.5" y="12.2" text-anchor="middle" font-size="4.6" font-weight="700" fill="currentColor">TEST</text></svg>';
  };
  Kit.recoverySheet = function (o) { var k = D().recoveryKey; o = o || {}; return '<section class="k-sheet" data-theme="light" aria-label="Recovery key"><header><b>Scrivener recovery key</b><span class="k-sm">Key no. ' + (o.number || k.number) + ', ' + k.date + '</span></header><div class="k-keyrow"><div><p class="k-key">' + k.groups.map(function (g) { return '<span>' + g + '</span>'; }).join('') + '</p><p class="k-sm" style="margin-top:var(--space-4)">Check group: <span class="k-mono">' + k.check + '</span></p></div>' + Kit.qr() + '</div><p>This key opens your vault. Keep it where you keep your passport.<br><b>' + esc(D().promises.lost) + '</b></p></section>'; };
  // recoveryInput({error: 3}): nine fields of four characters
  Kit.recoveryInput = function (o) { o = o || {}; var s = ''; for (var i = 1; i <= 9; i++) s += '<div class="k-f"><label class="k-lb" for="rk' + i + '">' + (i === 9 ? 'Check group' : 'Group ' + i) + '</label><input class="k-in" id="rk' + i + '" maxlength="4" autocomplete="off" spellcheck="false" data-rk="' + i + '" aria-label="Group ' + i + ' of 9"' + (o.text ? ' aria-invalid="true" aria-describedby="rk-e" value="TEST"' : o.error === i ? ' aria-invalid="true" aria-describedby="rk-e" value="TE?T"' : o.filled ? ' value="TEST"' : '') + '></div>'; return '<div><div class="k-keyin">' + s + '</div>' + (o.text ? '<p class="k-er" id="rk-e">' + ic('cross', { size: 's' }) + '<span>' + esc(o.text) + '</span></p>' : o.error ? '<p class="k-er" id="rk-e">' + ic('cross', { size: 's' }) + 'Group ' + o.error + ' has a wrong character.</p>' : '<p class="k-hp">Small and large letters are equal. You can paste the full key.</p>') + '</div>'; };
  // codeInput({mode: 'new', error: 'text', filled: true, off: true}): the form fields that a password app can save and fill. One per page or dialog
  Kit.codeInput = function (o) {
    o = o || {}; var isNew = o.mode === 'new', c = D().vaultCode, val = isNew ? c.groups.concat(c.check).join('-') : o.filled || o.error ? 'TEST-TEST-TEST-TEST-TEST-TEST-TEST-TEST-TEST' : '', dis = o.off ? ' disabled' : '';
    return '<div class="k-code"><div class="k-f"><label class="k-lb" for="vu">User name</label><input class="k-in" id="vu" name="username" type="text" autocomplete="username" value="' + esc(c.user) + '" readonly></div>' +
      '<div class="k-f"><label class="k-lb" for="vc">' + (isNew ? 'New vault code' : 'Vault code') + '</label><span class="k-code-in"><input class="k-in" id="vc" name="password" type="password" autocomplete="' + (isNew ? 'new-password' : 'current-password') + '" spellcheck="false" autocapitalize="characters" data-code value="' + val + '"' + (isNew ? ' readonly' : '') + dis + (o.error ? ' aria-invalid="true"' : '') + ' aria-describedby="' + (o.error ? 'vc-e ' : '') + 'vc-h">' +
      '<button type="button" class="k-btn k-btn-secondary" data-act="code-show" aria-pressed="false" aria-label="Show the vault code"' + dis + '>Show</button></span>' +
      (o.error ? '<p class="k-er" id="vc-e">' + ic('cross', { size: 's' }) + '<span>' + esc(o.error) + '</span></p>' : '') +
      '<p class="k-hp" id="vc-h">' + (isNew ? 'Your password app can offer to save it when you go on. If it does not, copy the code there yourself.' : 'Let your password app fill in the code. If it does not offer the code, check the address of this page first.') + '</p></div></div>';
  };
  // the code in groups, to read, to mark and to write down
  Kit.codeSheet = function () { var c = D().vaultCode; return '<section class="k-sheet k-code-sheet" data-theme="light" aria-label="Vault code"><header><b>Scrivener vault code</b><span class="k-tag k-tag-w">TEST code, opens nothing</span></header><p class="k-key">' + c.groups.concat(c.check).map(function (g) { return '<span>' + g + '</span>'; }).join(' ') + '</p><div class="k-row">' + Kit.button('Copy the code', { size: 's', icon: 'copy', toast: 'The code would be in the clipboard now. Other programs can read it there.' }) + '<p class="k-sm">Other programs can read the clipboard. The app cannot empty it for sure.</p></div></section>'; };
  // what the browser finds before a request. Returns '' or [reason, text]
  Kit.readCode = function (text) {
    var c = D().vaultCode, t = String(text).toUpperCase().replace(/[\s-]/g, '').replace(/O/g, '0').replace(/[IL]/g, '1'), bad = t.search(/[^0-9A-HJKMNP-TV-Z]/), own = c.groups.join('');
    if (!t) return ['empty', 'Enter the vault code.']; if (t === 'TEST') return '';
    if (bad >= 0) return ['mistake', 'Group ' + (Math.floor(bad / 4) + 1) + ' has a wrong character.'];
    if (t.length === 32) return ['mistake', 'The check group is missing: the last 4 characters.'];
    if (t.length !== 36) return ['mistake', Kit.plural(Math.abs(36 - t.length), 'character') + (t.length < 36 ? (t.length === 35 ? ' is' : ' are') + ' missing.' : ' too many.') + ' The code has 36 characters.'];
    return t === own + c.check ? '' : t === own + c.recoveryCheck ? ['wrong-kind', Kit.codeText.kind] : ['mistake', Kit.codeText.mistake];
  };
  Kit.codeText = { mistake: 'There is a mistake in the code. Compare it with the one that you saved.', kind: 'This is your recovery key, not your vault code.', kindBack: 'This is your vault code, not your recovery key.' };
  Kit.diff = function (rows) { var w = { add: '+ Added', del: '− Removed', same: 'Same' }; return '<ul class="k-diff" lang="de">' + rows.map(function (r) { return '<li data-d="' + r.d + '"><b lang="en">' + w[r.d] + '</b><span>' + esc(r.a) + '</span></li>'; }).join('') + '</ul>'; };

  /* ================= vault indicator ================= */
  function vm() { return window.Mock ? window.Mock.vault : { state: 'open', idle: 12, total: 41 }; }
  // vault({look:'slab'|'stack'|'chip'}): state and minutes come from Mock.vault; it follows changes by itself
  Kit.vault = function (o) { o = o || {}; return '<div data-vault="' + (o.look || 'slab') + '"' + (o.look === 'chip' ? ' style="display:inline-flex"' : '') + '>' + Kit.vaultInner(o.look || 'slab') + '</div>'; };
  Kit.vaultInner = function (look) {
    var v = vm(), m = v.idle, b = function (l, a) { return Kit.button(l, { size: 's', act: a }); };
    if (look === 'chip') {
      if (v.state === 'locked') return '<button type="button" class="k-vchip k-vchip-locked" data-act="go" data-arg="p03">' + ic('lock') + 'Locked</button>';
      return Kit.menu((v.state === 'soon' ? 'Vault locks soon, ' : 'Vault open, ') + m + ' minutes left', vaultMenu(), { buttonCls: 'k-vchip' + (v.state === 'soon' ? ' k-vchip-soon' : ''), buttonHtml: ic('open') + '<span>' + (v.state === 'soon' ? 'Locks in ' : 'Open, ') + m + ' min</span>' });
    }
    var c = 'k-vault' + (look === 'stack' ? ' k-vault-stack' : '');
    if (v.state === 'locked') return '<div class="' + c + ' k-vault-locked">' + ic('lock') + '<div><b>Vault locked</b><span>Your login is not enough. The vault code opens it.</span></div>' + b('Unlock', 'unlock') + '</div>';
    var mins = '<div class="k-mins" aria-hidden="true">' + Array(16).join('x').split('').map(function (x, i) { return '<i' + (i < m ? ' class="on"' : '') + '></i>'; }).join('') + '</div>';
    if (v.state === 'soon') return '<div class="' + c + ' k-vault-soon" role="group" aria-label="The vault locks soon">' + ic('open') + '<div><b>Locks in ' + m + ' minutes</b><span>At ' + esc(v.idleEnd) + ', because nothing was done.</span></div><div class="k-row">' + b('Stay open', 'stay') + b('Lock now', 'lock') + '</div>' + mins + '</div>';
    return '<div class="' + c + '">' + ic('open') + '<div><b>Vault open</b><span>Locks in ' + m + ' minutes if you do nothing</span></div>' + b('Lock now', 'lock') + mins + '</div>';
  };
  function vaultMenu() { var v = vm(); return [{ title: 'Locks at ' + v.idleEnd + ' without activity. Ends at ' + v.totalEnd + ' in any case.' }, { label: 'Stay open', icon: 'open', act: 'stay' }, { label: 'Lock now', icon: 'lock', act: 'lock' }, { label: 'Lock everywhere', icon: 'lock', dialog: 'lock-everywhere' }, { label: 'Log out', icon: 'export', act: 'logout', line: true }]; }
  Kit.vaultMenuItems = vaultMenu;

  // side panel as a part of the page: panel(title, bodyHtml, footHtml)
  Kit.sidePanel = function (title, body, foot) { return '<aside class="k-panel" aria-label="' + esc(title) + '"><header><h2 tabindex="-1">' + esc(title) + '</h2>' + Kit.iconButton('cross', 'Close', { act: 'close-panel' }) + '</header><div>' + body + '</div>' + (foot ? '<footer>' + foot + '</footer>' : '') + '</aside>'; };

  /* ================= live texts: <span data-bind="to-check" data-arg="1970"> ================= */
  Kit.binds = {
    'to-check': function (y) { return String(D().toCheck(y ? +y : undefined)); },
    'to-check-text': function (y) { var n = D().toCheck(y ? +y : undefined); return n ? plural(n, 'value') + ' to check' : 'All values are checked'; },
    'doc-progress': function (d) { var a = D().live(d).length; return (a - D().unchecked(d).length) + ' of ' + a + ' values checked'; },
    'doc-state': function (d) { return Kit.docState(D().doc[d]); },
    'papers-here': function (y) { var p = D().papersHere(+y); return p.here + ' of ' + p.of + ' papers are here'; },
    'guide-ready': function (s) { var c = D().guideCount(s || undefined); return c.ready + ' of ' + c.of + ' ready'; },
    'section-total': function (a) { a = a.split(':'); return Kit.money(D().section(+a[0], a[1]).total); },
    'section-open': function (a) { a = a.split(':'); var n = D().section(+a[0], a[1]).open; return n ? (n === 1 ? '1 value is' : n + ' values are') + ' not checked and not included' : 'All values are checked'; },
    'value-state': function (v) { return Kit.valueState(D().values[v].state); },
    'value-state-long': function (v) { v = D().values[v]; return Kit.valueState(v.state) + (v.state === 'checked' ? '' : ' <span class="k-sm k-muted">No person has checked this value.</span>'); },
    'calc': function (v) { return Kit.calculation(Kit.valueSteps(v), D().values[v].amount, { label: D().values[v].en }); },
    'value': function (v) { return vcontent(D().values[v]); },
    'questions-open': function () { return String(D().questions.filter(function (q) { return q.state === 'open'; }).length); },
    'map': function (cols) { return Kit.yearMap(D().map(), { cols: +cols || 6 }); },
    'legend': function (row) { return Kit.legend(D().mapCount(), { row: !!row }); }
  };
  // bind('to-check', 1970): text that follows the data by itself
  Kit.bind = function (name, arg, tag) { tag = tag || 'span'; return '<' + tag + ' data-bind="' + name + '" data-arg="' + esc(arg) + '">' + Kit.binds[name](arg === undefined ? '' : String(arg)) + '</' + tag + '>'; };

  /* ================================================================ Mock: runtime ================================================================ */
  var Q = new URLSearchParams(location.search), root = document.documentElement, plain = root.getAttribute('data-mock') === 'plain';
  var Mock = window.Mock = { pages: {}, layouts: {}, actions: {}, dialogs: {}, panels: {}, vault: null, ctx: null };
  var OPEN = { state: 'open', idle: 12, total: 41, idleEnd: '14:17', totalEnd: '14:46' };
  Mock.vault = Object.assign({}, OPEN);
  var isBar = !plain && !Q.has('app') && Q.get('bar') !== '0' && window.top === window.self;

  function setTheme(t) { if (t === 'light' || t === 'dark') root.setAttribute('data-theme', t); else root.removeAttribute('data-theme'); Mock.theme = t || 'system'; }
  Mock.setTheme = function (t) { setTheme(t); tell({ ev: 'theme', theme: Mock.theme }); };
  setTheme(Q.get('theme') || 'system');

  /* ---------- registration ---------- */
  // page('p05', {title, route, nav, needs, states, layout, render(ctx), mount(el, ctx), onChange(el, ctx)})
  Mock.page = function (id, def) { Mock.pages[id] = Object.assign({ id: id, layout: 'app', states: ['ready'] }, (D() && D().pages[id]) || {}, def); };
  /* shell({app: fn, public: fn, bare: fn, update: fn}): each layout returns HTML with one element that has data-slot.
     The content of the page goes into the slot. update(root, ctx) runs after each page change. */
  Mock.shell = function (def) { Object.assign(Mock.layouts, def); };
  Mock.action = function (name, fn) { Mock.actions[name] = fn; };
  // dialog content: fn(arg) returns {title, body, actions, size:'l', even:true, role:'alertdialog', mount}
  Mock.dialogDef = function (name, fn) { Mock.dialogs[name] = fn; };
  Mock.panelDef = function (name, fn) { Mock.panels[name] = fn; };

  /* ---------- router ---------- */
  function parse(h) { var m = /^#([px]\d{1,2})(?:-([a-z0-9-]+))?(?:\/(.*))?$/.exec(h || ''); return m ? { id: m[1], state: m[2] || 'ready', arg: m[3] ? decodeURIComponent(m[3]) : null } : null; }
  Mock.go = function (h) { h = String(h).replace(/^#?/, '#'); if (location.hash === h) route(); else location.hash = h; };
  var host, slot, layoutNow, leave, first = true, back = null;

  function common(ctx) {
    var s = ctx.state;
    if (s === 'loading') return '<h1 tabindex="-1">' + esc(ctx.page.title) + '</h1>' + Kit.loading('Loading');
    if (s === 'error') return '<h1 tabindex="-1">' + esc(ctx.page.title) + '</h1>' + Kit.errorPanel();
    if (s === 'not-found') return '<h1 tabindex="-1">' + esc(ctx.page.title) + '</h1>' + Kit.emptyState('This does not exist, or it was deleted.', '', Kit.button('Documents', { kind: 'primary', href: '#p05' }));
    return '<h1 tabindex="-1">' + esc(ctx.page.title) + '</h1>' + Kit.emptyState('The state “' + s + '” is not drawn yet.', 'This text belongs to the mock-up, not to the app.', Kit.button('Show the normal state', { kind: 'primary', href: '#' + ctx.id }));
  }
  Mock.common = common;
  function missing(ctx) { return '<h1 tabindex="-1">' + esc((D().pages[ctx.id] || {}).title || 'Page') + '</h1>' + Kit.emptyState('This page is not drawn yet.', 'This text belongs to the mock-up, not to the app.', Kit.button('Home', { kind: 'primary', href: '#p04' })); }

  function route(keep) {
    var r = parse(location.hash) || (location.hash.length > 1 ? { id: 'p32', state: 'ready', arg: null } : { id: Mock.start || 'p04', state: 'ready', arg: null });
    var page = Mock.pages[r.id], lockedHere = false, v = Mock.vault;
    if (!page) page = Mock.pages[r.id] = { id: r.id, title: (D().pages[r.id] || {}).title || 'Page', layout: 'app', states: ['ready'], render: missing };
    // a lock that only came from looking at a state or at P03 ends when another vault page is opened
    if (v.soft && r.id !== 'p03' && r.state !== 'locked' && (page.needs === 'V' || page.needs === 'S')) v = Mock.vault = Object.assign({}, OPEN);
    if (r.state === 'locked' || (page.needs === 'V' && v.state === 'locked')) { lockedHere = true; if (v.state !== 'locked') { v.state = 'locked'; v.soft = true; } back = '#' + r.id + (r.arg ? '/' + encodeURIComponent(r.arg) : ''); }
    else if (r.id === 'p03' && v.state !== 'locked' && r.state !== 'after-recovery') { v.state = 'locked'; v.soft = true; }
    var show = lockedHere && Mock.pages.p03 ? Mock.pages.p03 : page;
    var ctx = Mock.ctx = { id: r.id, state: lockedHere ? 'ready' : r.state, arg: r.arg, page: show, wanted: page, vault: v, locked: v.state === 'locked', data: D(), kit: Kit, go: Mock.go };
    if (leave) { try { leave(); } catch (e) { console.error(e); } leave = null; }
    if (!keep) { closeDialog(true); closePanel(true); closeMenus(); }
    var html;
    try { html = lockedHere && !Mock.pages.p03 ? '<h1 tabindex="-1">Unlock your vault</h1>' + Kit.vault() : show.render(ctx); if (html === null || html === undefined) html = common(ctx); }
    catch (e) { console.error(e); html = '<h1 tabindex="-1">' + esc(show.title) + '</h1>' + Kit.errorPanel('This page cannot be shown.', String(e && e.message)); }
    var lay = Mock.layouts[show.layout] ? show.layout : 'bare', key = lay + v.state;
    var top0 = window.scrollY;
    if (key !== layoutNow || !slot || !document.contains(slot)) { host.innerHTML = (Mock.layouts[lay] || bare)(ctx); slot = host.querySelector('[data-slot]') || host; layoutNow = key; }
    slot.innerHTML = html;
    host.querySelectorAll('[data-nav]').forEach(function (a) { if (show.nav && a.getAttribute('data-nav') === show.nav) a.setAttribute('aria-current', 'page'); else a.removeAttribute('aria-current'); });
    if (Mock.layouts.update) Mock.layouts.update(host, ctx);
    refreshVault(); refreshBinds();
    document.title = show.title + ' - Scrivener';
    if (show.mount) { try { leave = show.mount(slot, ctx) || null; } catch (e) { console.error(e); } if (typeof leave !== 'function') leave = null; }
    if (keep) window.scrollTo(0, top0);
    else { window.scrollTo(0, 0); var h = slot.querySelector('h1'); if (!first && h) { h.setAttribute('tabindex', '-1'); h.focus({ preventScroll: true }); } }
    first = false;
    tell({ ev: 'route', hash: location.hash || '#' + r.id, id: r.id, state: r.state, vault: v.state });
  }
  function bare() { return '<main id="main" tabindex="-1" data-slot></main>'; }
  Mock.layouts.bare = bare;
  // draw the page again, scroll place and focus stay
  Mock.refresh = function () { var f = document.activeElement, id = f && f.id, k = f && f.getAttribute && f.getAttribute('data-key'); route(true); var n = id ? document.getElementById(id) : k ? slot.querySelector('[data-key="' + k + '"]') : null; if (n) n.focus({ preventScroll: true }); };

  /* ---------- data changed: update what is on the page ---------- */
  function refreshBinds() { document.querySelectorAll('[data-bind]').forEach(function (e) { var f = Kit.binds[e.getAttribute('data-bind')]; if (f) { var h = f(e.getAttribute('data-arg') || ''); if (e.__h !== h) { e.innerHTML = h; e.__h = h; } } }); }
  function refreshVault() { document.querySelectorAll('[data-vault]').forEach(function (e) { e.innerHTML = Kit.vaultInner(e.getAttribute('data-vault')); }); }
  Mock.bind = function (name, fn) { Kit.binds[name] = fn; };
  Mock.changed = function (what) {
    document.querySelectorAll('[data-vf]').forEach(function (e) {
      var v = D().values[e.getAttribute('data-vf')]; if (!v) return;
      e.setAttribute('data-state', v.state); e.querySelector('.k-vs').textContent = STATE[v.state]; e.querySelector('.k-va').innerHTML = vcontent(v);
    });
    document.querySelectorAll('[data-vi]').forEach(function (e) { var a = e.querySelector('.k-vact'); if (!a.querySelector('form') || !what || what.value === e.getAttribute('data-vi')) a.innerHTML = Kit.valueActions(e.getAttribute('data-vi')); });
    refreshBinds();
    if (Mock.ctx && Mock.ctx.page.onChange) Mock.ctx.page.onChange(slot, Mock.ctx, what || {});
    document.dispatchEvent(new CustomEvent('mock:change', { detail: what || {} }));
  };

  /* ---------- toast, dialog, panel, menu ---------- */
  var toasts, say;
  Mock.toast = function (text, o) {
    o = o || {}; var t = document.createElement('div'); t.className = 'k-toast' + (o.bad ? ' k-toast-bad' : ''); t.setAttribute('role', o.bad ? 'alert' : 'status');
    t.innerHTML = '<span>' + ic(o.icon || (o.bad ? 'cross' : 'document')) + '</span><p>' + esc(text) + '</p>' + (o.bad ? Kit.iconButton('cross', 'Close', { act: 'toast-close' }) : '');
    toasts.appendChild(t); while (toasts.children.length > 3) toasts.removeChild(toasts.firstChild);
    if (!o.bad) { var left = 6000, id = setInterval(function () { if (t.matches(':hover') || t.contains(document.activeElement)) return; left -= 250; if (left <= 0) { clearInterval(id); t.remove(); } }, 250); }
    return t;
  };
  Mock.announce = function (text) { say.textContent = ''; setTimeout(function () { say.textContent = text; }, 30); };

  var dlg, opener, dlgName;
  // dialog('fresh-check', 'export') or dialog({title, body, actions, ...}). Only one dialog: a second call changes its content.
  Mock.dialog = function (name, arg) {
    var o = typeof name === 'object' ? name : (Mock.dialogs[name] || function () { return { title: name, body: '<p>This dialog is not drawn yet.</p>' }; })(arg), fresh = !dlg.open;
    if (fresh) opener = document.activeElement;
    closeMenus(); dlgName = typeof name === 'string' ? name : '';
    dlg.className = 'k-dlg' + (o.size ? ' k-dlg-' + o.size : '') + (o.even ? ' k-dlg-even' : '');
    dlg.setAttribute('role', o.role || 'dialog');
    dlg.innerHTML = '<div><h2 id="k-dlg-t" tabindex="-1">' + esc(o.title) + '</h2>' + o.body + '</div><footer>' + (o.actions || Kit.button('Close', { act: 'close' })) + '</footer>';
    if (fresh) dlg.showModal();
    dlg.querySelector('#k-dlg-t').focus();
    if (o.mount) o.mount(dlg);
    return dlg;
  };
  function closeDialog(quiet) { if (dlg && dlg.open) { dlg.close(); dlg.innerHTML = ''; if (!quiet && opener && document.contains(opener)) opener.focus(); } opener = null; }
  Mock.closeDialog = function () { closeDialog(); };
  var pan, panBack;
  // panel('upload') or panel({title, body, foot}). It goes into [data-panel-slot] if the page has one, else to the right edge.
  Mock.panel = function (name, arg) {
    var o = typeof name === 'object' ? name : Mock.panels[name](arg), place = document.querySelector('[data-panel-slot]');
    closePanel(true); closeMenus(); panBack = document.activeElement;
    pan = document.createElement('div'); pan.setAttribute('data-panel-open', ''); if (!place) pan.className = 'k-panel-host';
    pan.innerHTML = Kit.sidePanel(o.title, o.body, o.foot); (place || document.body).appendChild(pan); if (place) place.hidden = false;
    pan.querySelector('h2').focus(); if (o.mount) o.mount(pan); refreshBinds(); return pan;
  };
  function closePanel(quiet) { if (!pan) return; var p = pan.parentNode; pan.remove(); pan = null; if (p && p.hasAttribute && p.hasAttribute('data-panel-slot') && p.hasAttribute('data-hide')) p.hidden = true; if (!quiet && panBack && document.contains(panBack)) panBack.focus(); }
  Mock.closePanel = function () { closePanel(); };
  function closeMenus(except) { document.querySelectorAll('[data-menu][aria-expanded=true]').forEach(function (b) { if (b !== except) { b.setAttribute('aria-expanded', 'false'); document.getElementById(b.getAttribute('aria-controls')).hidden = true; } }); document.querySelectorAll('details[data-pop][open]').forEach(function (d) { if (d !== except) d.open = false; }); }
  function fit(l) { l.style.translate = ''; var r = l.getBoundingClientRect(), w = root.clientWidth, x = r.right > w - 8 ? w - 8 - r.right : 0; if (r.left + x < 8) x = 8 - r.left; if (x) l.style.translate = x + 'px'; }
  function toggleMenu(b, focusFirst) { var l = document.getElementById(b.getAttribute('aria-controls')), on = l.hidden; closeMenus(b); l.hidden = !on; b.setAttribute('aria-expanded', String(on)); if (on) fit(l); if (on && focusFirst) { var f = l.querySelector('a,button'); if (f) f.focus(); } }

  /* ---------- vault ---------- */
  Mock.setVault = function (s) { Mock.vault = s === 'soon' ? { state: 'soon', idle: 2, total: 31, idleEnd: '14:07', totalEnd: '14:46' } : Object.assign({}, OPEN, { state: s }); var c = Mock.ctx; if (s !== 'locked' && c && c.id === 'p03') return Mock.go(back || '#p04'); route(true); if (s === 'soon') Mock.dialog('lock-warning'); };
  Mock.lock = function () { closeDialog(true); closePanel(true); Mock.vault.state = 'locked'; Mock.vault.soft = false; back = Mock.ctx && Mock.ctx.id !== 'p03' ? location.hash : back; if (Mock.ctx.wanted.needs === 'V') route(); else { route(true); Mock.toast('The vault is locked.', { icon: 'lock' }); } };
  Mock.unlock = function (to) { Mock.vault = Object.assign({}, OPEN, { idle: 15, idleEnd: '14:20' }); var h = to || back || '#p04'; back = null; if (/-locked/.test(h)) h = h.replace(/-locked/, ''); Mock.go(h); };

  /* ---------- values: active, check, correct ---------- */
  Mock.activate = function (id, o) {
    o = o || {}; var v = D().values[id]; if (!v) return;
    document.querySelectorAll('[data-vi]').forEach(function (e) { var on = e.getAttribute('data-vi') === id; e.tabIndex = on ? 0 : -1; e.querySelector('.k-vf').setAttribute('data-active', String(on)); if (e.hasAttribute('data-compact')) e.querySelector('.k-vact').hidden = !on; if (on && o.focus) e.focus({ preventScroll: true }); if (on && o.focus) e.scrollIntoView({ block: 'nearest' }); });
    var view = document.querySelector('[data-view="' + v.doc + '"]');
    if (view && v.page && +view.getAttribute('data-page') !== v.page) drawView(view, { page: v.page });
    document.querySelectorAll('[data-mark]').forEach(function (m) { var on = m.getAttribute('data-mark') === id; m.setAttribute('aria-pressed', String(on)); if (on && !o.noScroll) { var s = m.closest('.k-vscroll'); if (s) { var a = m.getBoundingClientRect(), b = s.getBoundingClientRect(); if (a.top < b.top || a.bottom > b.bottom) s.scrollTop += a.top - b.top - b.height / 2; } } });
    Mock.active = id; if (Mock.ctx && Mock.ctx.page.onActivate) Mock.ctx.page.onActivate(slot, Mock.ctx, id);
  };
  function nextOpen(id) { var item = document.querySelector('[data-vi="' + id + '"]'), list = item && item.closest('[data-vlist]'); if (!list) return null; var all = [].slice.call(list.querySelectorAll('[data-vi]')), i = all.indexOf(item), order = all.slice(i + 1).concat(all.slice(0, i)); return order.filter(function (e) { var v = D().values[e.getAttribute('data-vi')]; return v.state !== 'checked' && !v.dismissed; })[0] || null; }
  function checkValue(id) {
    var v = D().values[id]; if (v.state === 'checked') return; if (v.kind === 'money' && v.amount === null) return correct(id);
    if (!D().check(id)) return Mock.toast('Check its inputs first.', { bad: true });
    var n = nextOpen(id); Mock.changed({ value: id }); Mock.announce(v.en + ': checked by you'); if (n) Mock.activate(n.getAttribute('data-vi'), { focus: true });
  }
  Mock.check = checkValue;
  function correct(id) {
    Mock.activate(id); var e = document.querySelector('[data-vi="' + id + '"] .k-vact'), v = D().values[id]; if (!e) return; e.hidden = false;
    e.innerHTML = '<form data-form="correct" data-arg="' + id + '">' + (v.kind === 'money' ? Kit.moneyInput(v.en, { value: v.amount === null ? '' : v.amount, name: 'v' }) : Kit.input(v.en, { value: v.text, name: 'v' })) + '<div class="k-row">' + Kit.button('Save', { kind: 'primary', size: 's', submit: true }) + Kit.button('Cancel', { size: 's', act: 'correct-cancel', arg: id }) + '</div></form>';
    var i = e.querySelector('input'); i.focus(); i.select();
  }
  function parseMoney(t) { t = t.trim().replace(/['’]/g, '').replace(',', '.'); return /^\d+(\.\d{1,2})?$/.test(t) ? Math.round(parseFloat(t) * 100) : null; }
  Mock.parseMoney = parseMoney;

  /* ---------- page viewer ---------- */
  function drawView(view, ch) {
    var id = view.getAttribute('data-view'), p = ch.page || +view.getAttribute('data-page'), text = view.querySelector('[data-arg=text]').getAttribute('aria-pressed') === 'true', box = view.querySelector('.k-vscroll');
    if (ch.zoom !== undefined) view.setAttribute('data-zoom', ch.zoom); if (ch.turn !== undefined) view.setAttribute('data-turn', ch.turn); view.setAttribute('data-page', p);
    var z = +view.getAttribute('data-zoom'), d = D().doc[id];
    view.querySelector('output').textContent = z + '%'; view.querySelector('[data-pageno]').textContent = 'Page ' + p + ' of ' + d.pages;
    box.innerHTML = text ? Kit.pageText(id, p) : '<div class="k-vpage" style="--zoom:' + z + '%;--zoomn:' + z / 100 + ';rotate:' + view.getAttribute('data-turn') + 'deg">' + Kit.paper(id, { page: p, active: Mock.active }) + '</div>';
  }

  /* ---------- built-in actions: data-act="name" data-arg="..." ---------- */
  var A = Mock.actions;
  A.go = function (e, a) { Mock.go(a); };
  A.reload = function () { var c = Mock.ctx; Mock.go('#' + c.id + (c.arg ? '/' + c.arg : '')); };
  A.close = function () { closeDialog(); }; A['close-panel'] = function () { closePanel(); }; A['toast-close'] = function (e) { e.closest('.k-toast').remove(); };
  A.lock = function () { Mock.lock(); }; // the field is on this page, or the unlock page opens and leads back
  A.unlock = function (e, to) { var i = document.querySelector('.c-lk [data-code]'); if (i) return i.focus(); if (Mock.ctx.id !== 'p03') back = to || location.hash; Mock.go('#p03'); };
  A['code-show'] = function (e) { var i = e.parentNode.querySelector('input'), on = i.type === 'password'; i.type = on ? 'text' : 'password'; e.textContent = on ? 'Hide' : 'Show'; e.setAttribute('aria-pressed', String(on)); e.setAttribute('aria-label', (on ? 'Hide' : 'Show') + ' the vault code'); };
  // checkCode(form, either): true, or the sentence stands below the field. either: an unlock or a fresh check goes on with the other kind too
  Mock.checkCode = function (f, either) {
    var i = f.querySelector('[data-code]'), w = i.closest('.k-f'), old = w.querySelector('.k-er'), r = Kit.readCode(i.value); if (either && r[0] === 'wrong-kind') r = ''; if (old) old.remove(); i.removeAttribute('aria-invalid'); i.setAttribute('aria-describedby', 'vc-h'); if (!r) return true;
    i.setAttribute('aria-invalid', 'true'); i.setAttribute('aria-describedby', 'vc-e vc-h'); i.closest('.k-code-in').insertAdjacentHTML('afterend', '<p class="k-er" id="vc-e" role="alert">' + ic('cross', { size: 's' }) + '<span>' + esc(r[1]) + '</span></p>'); i.focus();
    if (r[0] === 'empty') Mock.toast('Mock-up: type TEST as the vault code.', { icon: 'key' }); return false;
  };
  A.stay = function () { Mock.vault = Object.assign({}, OPEN, { idle: 15, idleEnd: '14:20' }); closeDialog(); refreshVault(); Mock.toast('Your vault stays open until 14:20.', { icon: 'open' }); tell({ ev: 'vault', vault: 'open' }); };
  A.logout = function () { closeDialog(true); Mock.vault.state = 'locked'; back = null; Mock.go('#p01-logged-out'); };
  A.theme = function (e, a) { Mock.setTheme(a); };
  A.activate = function (e, a) { if (e.closest('[data-vi]') || document.querySelector('[data-vi="' + a + '"]') || document.querySelector('[data-mark="' + a + '"]')) Mock.activate(a, { focus: false }); else Mock.go('#p06/' + D().values[a].doc); };
  A.check = function (e, a) { checkValue(a); }; A.correct = function (e, a) { correct(a); };
  A['correct-cancel'] = function (e, a) { var i = e.closest('[data-vi]'); i.querySelector('.k-vact').innerHTML = Kit.valueActions(a); i.focus(); };
  A.uncheck = function (e, a) { D().uncheck(a); Mock.changed({ value: a }); Mock.activate(a, { focus: true }); };
  A.dismiss = function (e, a) { D().dismiss(a, true); Mock.changed({ value: a }); Mock.toast('Marked as “not a value”.'); }; A.undismiss = function (e, a) { D().dismiss(a, false); Mock.changed({ value: a }); };
  A.history = function (e, a) { Mock.panel('history', a); }; A['show-calc'] = function (e, a) { Mock.panel('calculation', a); };
  A['view-mode'] = function (e) { drawView(e.closest('[data-view]'), {}); };
  A.zoom = function (e, a) { var v = e.closest('[data-view]'), z = +v.getAttribute('data-zoom'); drawView(v, { zoom: +a ? Math.max(50, Math.min(400, z + +a)) : 100 }); };
  A.turn = function (e) { var v = e.closest('[data-view]'); drawView(v, { turn: (+v.getAttribute('data-turn') + 90) % 360 }); };
  A['view-page'] = function (e, a) { var v = e.closest('[data-view]'), n = D().doc[v.getAttribute('data-view')].pages; drawView(v, { page: Math.max(1, Math.min(n, +v.getAttribute('data-page') + +a)) }); };
  A.cite = function (e, a) { var c = document.getElementById('cite-' + a); if (!c) return; Mock.citeBack = e; c.focus({ preventScroll: true }); c.scrollIntoView({ block: 'nearest' }); };
  A.copy = function (e, a) { Mock.toast('Copied: ' + a + '. Other programs can read the clipboard.', { icon: 'copy' }); }; // mock: nothing goes to the clipboard
  A.download = function (e, a) { Mock.toast('The app would download ' + (a || 'the file') + ' here.', { icon: 'download' }); };
  A.print = function () { Mock.toast('The print window would open here.', { icon: 'print' }); };
  A.sort = function (e) { var th = e.closest('th'), down = th.getAttribute('aria-sort') === 'ascending'; th.parentNode.querySelectorAll('th').forEach(function (x) { x.removeAttribute('aria-sort'); var s = x.querySelector('button .k-ic'); if (s) s.remove(); }); th.setAttribute('aria-sort', down ? 'descending' : 'ascending'); e.insertAdjacentHTML('beforeend', ic(down ? 'down' : 'up', { size: 's' }));
    var i = [].indexOf.call(th.parentNode.children, th), b = th.closest('table').tBodies[0], r = [].slice.call(b.rows); if (r.some(function (x) { return x.className === 'k-grp'; })) return;
    r.sort(function (x, y) { return x.cells[i].textContent.localeCompare(y.cells[i].textContent, 'en', { numeric: true }) * (down ? -1 : 1); }).forEach(function (x) { b.appendChild(x); }); };
  A['select-all'] = function (e) { e.closest('table').querySelectorAll('tbody .k-t-sel input').forEach(function (i) { i.checked = e.checked; }); selected(e); }; A['select-row'] = function (e) { selected(e); };
  function selected(e) { var t = e.closest('table'), l = [].slice.call(t.querySelectorAll('tbody .k-t-sel input')), on = l.filter(function (i) { return i.checked; }); l.forEach(function (i) { i.closest('tr').setAttribute('aria-selected', String(i.checked)); }); var h = t.querySelector('thead input'); h.checked = on.length === l.length && l.length > 0; h.indeterminate = on.length > 0 && on.length < l.length; t.dispatchEvent(new CustomEvent('mock:select', { bubbles: true, detail: on.map(function (i) { return i.getAttribute('data-arg'); }) })); }
  A['not-needed'] = function (e, a) { setNeed(a, true); }; A.needed = function (e, a) { setNeed(a, false); };
  function setNeed(id, on) { [].concat(D().checklistItems[1970], D().checklistItems[1969]).forEach(function (i) { if (i.id === id) i.notNeeded = on; }); Mock.changed({ check: id }); if (!Mock.ctx.page.onChange) Mock.refresh(); Mock.toast(on ? 'Marked as “not needed”.' : 'The paper is needed again.'); }
  A['pick-doc'] = function (e) { var n = e.closest('[data-picker]').querySelectorAll('input:checked').length; document.querySelectorAll('[data-pick-count]').forEach(function (x) { x.textContent = n; }); };
  A.peek = function (e, a) { var li = e.closest('li'), p = li.querySelector('[data-peek]'); if (p) { p.remove(); return; } li.insertAdjacentHTML('beforeend', '<div data-peek style="grid-column:1/-1;max-width:16rem;padding-bottom:var(--space-3)">' + Kit.paper(a, { marks: false }) + '</div>'); };
  function prop(id, fn) { Object.keys(D().answers).forEach(function (r) { (D().answers[r].proposals || []).forEach(function (p) { if (p.id === id) { fn(p); document.querySelectorAll('[data-prop="' + id + '"]').forEach(function (n) { n.outerHTML = Kit.proposal(p); }); } }); }); }
  A['prop-show'] = function (e, a) { prop(a, function (p) { p.seen = true; }); var n = document.querySelector('[data-prop="' + a + '"] [data-seen]'); if (n) n.hidden = false; };
  A['prop-accept'] = function (e, a) { prop(a, function (p) { p.state = 'accepted'; if (p.kind === 'value') D().correct(p.value, p.to); }); Mock.changed({ proposal: a }); Mock.toast('The proposal is accepted.'); };
  A['prop-reject'] = function (e, a) { prop(a, function (p) { p.state = 'rejected'; }); Mock.toast('The proposal is rejected. Nothing was changed.'); };
  A['fake-upload'] = function (e, a) {
    var n = ++seq, u = { id: 'x' + n, name: a === 'photo' ? 'TEST-Foto-' + n + '.jpg' : 'TEST-Datei-' + n + '.pdf', size: '0.1 MB', state: 'RECEIVING', progress: 0 }, l = document.querySelector('[data-uploads]');
    if (!l) { Mock.panel('upload'); l = document.querySelector('[data-uploads]'); } if (!l) return; l.insertAdjacentHTML('afterbegin', Kit.uploadRow(u));
    (function tick() { var row = l.querySelector('[data-upload="' + u.id + '"]'); if (!row) return; u.progress += 20; if (u.progress >= 100) u.state = 'STORED'; row.outerHTML = Kit.uploadRow(u); if (u.state !== 'STORED') setTimeout(tick, 220); else Mock.announce(u.name + ' is stored'); })();
  };
  A['upload-remove'] = function (e) { e.closest('li').remove(); };
  A['consent-yes'] = function (e, a) { Mock.dialog('fresh-check', a || 'consent'); };
  A['fresh-code'] = function (f, a) { if (Mock.checkCode(f, true)) A['key-ok'](f, a); };
  A['key-ok'] = function (e, a) { var t = FRESH[a] || FRESH.other; closeDialog(true); if (a === 'unlock') return Mock.unlock(); if (t.go) Mock.go(t.go); Mock.toast(t.done, { icon: 'key' }); document.dispatchEvent(new CustomEvent('mock:fresh', { detail: a })); };
  A['close-toast'] = function (e, a) { closeDialog(); Mock.toast(a); };

  /* ---------- panels ---------- */
  Mock.panelDef('upload', function () { return { title: 'Upload documents', body: Kit.uploadPanel(), foot: Kit.button('Done', { kind: 'primary', act: 'close-panel' }) }; });
  Mock.panelDef('details', function (id) {
    var d = D().doc[id || 'd01'], T = D().types, P = D().persons;
    return { title: 'Change details', body: Kit.input('Name', { value: d.name }) + Kit.select('Type', Object.keys(T).map(function (k) { return { value: k, label: T[k].de + ' (' + T[k].en + ')' }; }), { value: d.type }) + Kit.yearInput('Year', { value: d.year, hint: 'The year that the paper is for, not the date of the scan.' }) + Kit.checkbox('This paper belongs to no year', { pick: true }) + Kit.select('Person', [{ value: '', label: 'Not known' }].concat(Object.keys(P).map(function (k) { return { value: k, label: P[k].name }; })), { value: d.person }) + Kit.combo('Issuer', D().docs.map(function (x) { return x.issuer; }).filter(function (x, i, a) { return a.indexOf(x) === i; }), { value: d.issuer, hint: 'The name on the paper.' }), foot: Kit.button('Save', { kind: 'primary', act: 'close-panel', toast: 'Saved' }) + Kit.button('Cancel', { act: 'close-panel' }) };
  });
  Mock.panelDef('history', function (id) { var v = D().values[id]; return { title: 'History', body: '<p><b>' + esc(v.en) + '</b><br><span class="k-sm k-muted" lang="de">' + esc(v.de) + '</span></p>' + Kit.valueHistory(id) + '<p class="k-sm k-muted">What the machine read stays here, also after a correction.</p>' }; });
  Mock.panelDef('calculation', function (id) { var v = D().values[id]; return { title: 'Calculation', body: '<p><b>' + esc(v.en) + '</b><br><span class="k-sm k-muted" lang="de">' + esc(v.de) + '</span></p>' + Kit.bind('calc', id, 'div') + '<p class="k-sm k-muted">A calculated value changes through its inputs.</p>' }; });

  /* ---------- dialogs of the specification, section 14 ---------- */
  var b = Kit.button, para = function (t) { return '<p>' + esc(t) + '</p>'; }, doc0 = function (id) { return D().doc[id] || D().doc.d06; };
  var FRESH = {
    unlock: { t: 'You want to open your vault.', done: 'Your vault is open.' }, 'export': { t: 'You want to export all your documents.', done: 'The list of parts is ready.', go: '#p26-parts' }, consent: { t: 'You agree that an AI provider gets your text.', done: 'Consent given.' },
    'vault-code': { t: 'You want to replace your vault code.', done: 'The new vault code is ready to save.' }, 'lost-key': { t: 'You want to encrypt all data again with new keys.', done: 'The new encryption has started.', go: '#p23-changing' }, 'recovery-key': { t: 'You want to replace your recovery key.', done: 'The new recovery key is ready to print.' },
    'delete-account': { t: 'You want to delete your account and all documents.', done: 'Your account is deleted.', go: '#p01-deleted' }, other: { t: 'This action needs your key.', done: 'Confirmed.' }
  };
  Mock.fresh = FRESH;
  Mock.dialogDef('lock-warning', function (a) {
    var total = a === 'total'; return { role: 'alertdialog', title: total ? 'Your session ends soon' : 'Your vault locks soon', body: para(total ? 'It ends at 14:46, after 60 minutes. For more time, unlock again.' : 'It locks at 14:07, in 2 minutes, because nothing was done.') + para('Unsaved input on this page will be lost.'), actions: total ? b('Unlock again now', { kind: 'primary', dialog: 'fresh-check', arg: 'unlock' }) + b('Lock now', { act: 'lock' }) : b('Stay open', { kind: 'primary', act: 'stay' }) + b('Lock now', { act: 'lock' }) };
  });
  Mock.dialogDef('session-ends', function () { return Mock.dialogs['lock-warning']('total'); });
  // D-FRESH-CHECK. o: {title, notice, error}
  Mock.freshDialog = function (a, o) {
    a = a || 'export'; o = o || {}; var un = a === 'unlock';
    return { title: o.title || (un ? 'Unlock again' : 'Confirm with your key'), body: para((FRESH[a] || FRESH.other).t) + (o.notice || '') + '<form id="fc" method="post" class="k-fresh" data-act="fresh-code" data-arg="' + esc(a) + '">' + Kit.codeInput({ error: o.error }) + '</form>' + (un ? '' : '<p class="k-sm k-muted k-fresh-n">The confirmation is valid for 2 minutes and for this action only.</p>'), actions: b(un ? 'Unlock' : 'Confirm', { kind: 'primary', icon: 'key', submit: true, attrs: { form: 'fc' } }) + b('Use the recovery key', { dialog: 'recovery-check', arg: a }) + b('Cancel', { kind: 'quiet', act: 'close' }) };
  };
  Mock.dialogDef('fresh-check', function (a) { return Mock.freshDialog(a); });
  Mock.dialogDef('recovery-check', function (a) { return { title: 'Type the recovery key', body: para((FRESH[a] || FRESH.other).t) + '<div style="margin-top:var(--space-5)">' + Kit.recoveryInput() + '</div>', actions: b('Confirm', { kind: 'primary', act: 'key-ok', arg: a || 'other' }) + b('Cancel', { act: 'close' }) }; });
  function consent(kind) {
    return function () {
      var p = D().providers[0], read = kind === 'read', li = function (t) { return '<li style="padding-top:var(--space-2)">' + esc(t) + '</li>'; };
      return { even: true, title: read ? 'Let an AI read your uploads?' : 'Let an AI answer your questions?', body: '<div class="k-stack">' + para(read ? 'The text of each new upload, and page images where needed, goes to ' + p.name + '. The AI finds document type, year, person, issuer and amounts.' : 'Your question and the documents that you approve for it go to ' + p.name + '. You approve the documents again for each question.') + Kit.providerFacts(p.id) + '<ul>' + li('Tax papers can show health costs, religion and family data.') + li('The provider can read this text while it works.') + li('You can take this back at any time in Settings. Text that was already sent cannot be called back.') + li('The app also works without AI. You then type the values yourself.') + '</ul><p class="k-sm k-muted">Text version 1</p></div>', actions: b('Agree', { act: 'consent-yes', arg: 'consent' }) + b('No, thank you', { act: 'close', toast: 'The app goes on without AI.' }) };
    };
  }
  Mock.dialogDef('ai-consent-read', consent('read')); Mock.dialogDef('ai-consent-analyst', consent('analyst'));
  function approval(year) {
    return function () {
      var x = D().approval, p = D().providers[0], B = D().budget, list = year ? D().run.r2.docs.map(function (d) { return { doc: d, why: d === 'd01' || d === 'd07' ? 'has unclear values' : 'named in a finding', on: true }; }) : x.docs, n = list.filter(function (i) { return i.on; }).length;
      return { size: 'l', title: 'Send these documents to ' + p.name + ' in ' + p.country + '?', body: '<div class="k-stack"><p><b><span data-pick-count>' + n + '</span> of max ' + x.max + '</b> documents are chosen.</p>' + Kit.documentPicker(list) + Kit.searchInput('Add documents', { placeholder: 'Name, issuer or year' }) +
        (year ? Kit.disclosure('Values of all documents of both years are sent', '<ul class="k-sm">' + D().docsOf(1970).concat(D().docsOf(1969)).filter(D().counts).map(function (d) { return '<li>' + esc(d.name) + ', ' + Kit.plural(d.values.length, 'value') + '</li>'; }).join('') + '</ul>') + Kit.disclosure('Findings that the app made (' + D().findings.length + ')', '<ul>' + D().findings.map(Kit.finding).join('') + '</ul>') : '') +
        '<div class="k-surface" style="padding:var(--space-4);box-shadow:var(--shadow-1)"><h3>Also sent</h3><p style="margin-top:var(--space-2)">' + (year ? 'Your note, the year 1970 and the canton.' : '“' + esc(x.q) + '”, the year 1970 and the canton.') + ' Persons go as a role, for example “person 1”.</p><h3 style="margin-top:var(--space-4)">Never sent</h3><p style="margin-top:var(--space-2)">File names, your name, your email.</p></div>' +
        Kit.notice('warning', 'Some values are not checked.', 'The answer can use them, and it marks them.') + '<p>Max cost of this run: <b>' + Kit.money(B.maxRun) + '</b>. Left this month: <b>' + Kit.money(B.limit - B.used - B.reserved) + '</b>.</p></div>', actions: b('Send and start', { kind: 'primary', href: '#p17-running/r6' }) + b('Cancel', { act: 'close', toast: 'Nothing was sent.' }) };
    };
  }
  Mock.dialogDef('run-approval', approval(false)); Mock.dialogDef('run-approval-year', approval(true));
  Mock.dialogDef('conflict', function () { return { even: true, title: 'This was changed in another window or on another device.', body: '<p>Childcare costs, TEST-Kinderbetreuung.pdf</p><div class="k-now" style="margin-top:var(--space-4)"><div><small>There now</small>' + Kit.money(1) + '</div><span></span><div><small>Yours</small>' + Kit.money(2) + '</div></div>', actions: b('Keep what is there', { act: 'close-toast', arg: 'Your change was not saved.' }) + b('Use mine', { act: 'close-toast', arg: 'Saved' }) }; });
  function del(title, texts, button, o) { o = o || {}; return { title: title, body: (o.top || '') + texts.map(para).join('') + (o.extra || ''), actions: b(button, { kind: 'danger', act: 'close', toast: o.done || 'Deleted' }) + b('Cancel', { act: 'close' }) }; }
  Mock.dialogDef('delete-document', function (id) { var d = doc0(id); return del('Delete ' + d.name + '?', ['The file, its text and its values are deleted. Backups keep locked copies for max 35 days.', 'Text was sent to ' + D().providers[0].name + '. Storage time there: ' + D().providers[0].retention + '.'].concat(d.scan ? ['The original scan stays until its last document is deleted.'] : []), 'Delete document', { done: d.name + ' is deleted.' }); });
  Mock.dialogDef('delete-documents', function (n) { return del('Delete ' + (n || 2) + ' documents?', ['The files, their text and their values are deleted, one after the other. Backups keep locked copies for max 35 days.'], 'Delete documents', { done: 'The documents are deleted.' }); });
  Mock.dialogDef('delete-frozen-used', function (id) { var d = doc0(id || 'd14'); return del('Delete ' + d.name + '?', ['A frozen return uses this document. The frozen copy stays, but the original is gone.'], 'Delete document anyway', { done: d.name + ' is deleted.' }); });
  Mock.dialogDef('delete-upload', function (id) { var u = D().uploads.concat([D().uploadBlocked]).filter(function (x) { return x.id === id; })[0] || D().uploads[3]; return del('Delete ' + u.name + '?', ['The file is deleted. It never became a document.'], 'Delete file', { done: u.name + ' is deleted.' }); });
  Mock.dialogDef('delete-year', function (y) { y = +y || 1969; var i = D().yearInfo(y); return del('Delete the year ' + y + '?', [Kit.plural(i.docs, 'document') + ' of this year are deleted, with text and values.'].concat(i.frozen ? ['1 frozen copy of this year is deleted too, filed on ' + i.filedOn + '.'] : []), 'Delete year', { extra: '<div style="margin-top:var(--space-5)">' + Kit.yearInput('Type the year to confirm', {}) + '</div>', done: 'The year ' + y + ' is deleted.' }); });
  Mock.dialogDef('delete-run', function () { return del('Delete this answer?', ['The question, the answer and its proposals are deleted. Open questions that you saved from it stay.'], 'Delete answer'); });
  Mock.dialogDef('delete-frozen', function () { return del('Delete this frozen copy?', ['The copy of the return of 1969, filed on 20.01.1970, is deleted as a whole. The documents stay.'], 'Delete frozen copy'); });
  Mock.dialogDef('lock-everywhere', function () { return { title: 'Lock everywhere?', body: para('All open vaults of your account are locked, also on other devices. Work that did not start waits for the next unlock.'), actions: b('Lock everywhere', { kind: 'primary', act: 'lock' }) + b('Cancel', { act: 'close' }) }; });
  Mock.dialogDef('stop-all', function () { return { title: 'Stop all work?', body: para('Work that runs is stopped, and work that waits is cancelled. Your documents stay.'), actions: b('Stop all work', { kind: 'primary', act: 'close-toast', arg: 'All work is stopped.' }) + b('Cancel', { act: 'close' }) }; });
  Mock.dialogDef('withdraw-consent', function (id) { return { title: 'Take back the consent?', body: para('Work that waits is cancelled, work that runs is stopped. Text that was already sent cannot be called back.'), actions: b('Take back', { kind: 'primary', act: 'close-toast', arg: 'The consent is taken back.' }) + b('Cancel', { act: 'close' }) }; });
  Mock.dialogDef('leave-unsaved', function () { return { title: 'Leave without saving?', body: para('Your input on this page will be lost.'), actions: b('Leave', { kind: 'primary', href: '#p04' }) + b('Stay here', { act: 'close' }) }; });

  /* ---------- error screens X1 to X6 ---------- */
  var X = {
    x1: ['The app cannot reach the server.', 'Check your connection. The app tries again by itself.', 'Try again'], x2: ['The service is not ready.', 'Your data is not lost. The app tries again in 30 seconds.', 'Try again'],
    x3: ['The login service does not answer.', 'Your documents are not affected.', 'Try again'], x4: ['Something went wrong in this page.', 'Your documents are not affected. Load the page again.', 'Load again'],
    x5: ['A new version is available.', 'Load the page again. Unsaved input on this page is lost.', 'Load again'], x6: ['This browser cannot open your vault.', 'These functions are missing: encryption in the browser, messages between tabs. Use a newer browser.', '']
  };
  Kit.errorScreen = function (id) {
    var x = X[id]; return '<div style="min-height:100dvh;display:grid;align-content:center;gap:var(--space-6);padding:var(--space-6) var(--space-4);max-width:44rem;margin-inline:auto">' + Kit.logo('lockup') + '<div><h1 tabindex="-1">' + esc(x[0]) + '</h1><p class="k-lg" style="margin-top:var(--space-4)">' + esc(x[1]) + '</p></div><div class="k-row">' + (x[2] ? Kit.button(x[2], { kind: 'primary', href: '#p04' }) : Kit.button('Read the privacy page', { kind: 'primary', href: '#p31' })) + (id === 'x4' ? Kit.button('Lock now', { act: 'lock' }) : '') + '</div>' + (id === 'x4' ? Kit.disclosure('Details for support', '<dl class="k-meta"><dt>Page</dt><dd>P06</dd><dt>Request</dt><dd class="k-mono">TEST-0000-0000</dd><dt>Version</dt><dd>' + esc(D().version) + '</dd></dl>') : '') + '</div>';
  };
  var XT = { x1: 'X1 No connection', x2: 'X2 Service not ready', x3: 'X3 Login service', x4: 'X4 Error in the program', x5: 'X5 New version', x6: 'X6 Old browser' };

  /* ---------- events ---------- */
  function run(name, el, ev) { var f = A[name]; if (f) f(el, el.getAttribute('data-arg'), ev, Mock.ctx); else console.warn('No action: ' + name); }
  function events() {
    document.addEventListener('click', function (ev) {
      var t = ev.target.closest('a,button,label,summary,input,[data-act],[data-vi],[data-menu]');
      if (!ev.target.closest('.k-menu,[data-pop]')) closeMenus();
      if (!t) return;
      if (t.getAttribute('aria-disabled') === 'true') { ev.preventDefault(); return; }
      var m = ev.target.closest('[data-menu]'); if (m) { toggleMenu(m, ev.detail === 0); return; }
      var vi = ev.target.closest('[data-vi]'); if (vi && !ev.target.closest('.k-vact') && !ev.target.closest('[data-act]')) { Mock.activate(vi.getAttribute('data-vi')); return; }
      var mk = ev.target.closest('[data-mark]'); if (mk) { Mock.activate(mk.getAttribute('data-mark'), { focus: true, noScroll: true }); return; }
      var tab = ev.target.closest('[role=tab]'); if (tab) { pickTab(tab); return; }
      var seg = ev.target.closest('[data-seg] button'); if (seg) seg.parentNode.querySelectorAll('button').forEach(function (x) { x.setAttribute('aria-pressed', String(x === seg)); });
      var e = ev.target.closest('[data-act],[data-dialog],[data-panel],[data-toast]');
      if (e && e.tagName !== 'INPUT' && e.tagName !== 'SELECT') {
        var act = e.getAttribute('data-act'), d = e.getAttribute('data-dialog'), p = e.getAttribute('data-panel'), s = e.getAttribute('data-toast'), arg = e.getAttribute('data-arg');
        if (e.closest('.k-menu ul')) closeMenus();
        if (act) run(act, e, ev); if (d) Mock.dialog(d, arg); if (p) Mock.panel(p, arg); if (s) Mock.toast(s);
        if (e.tagName !== 'A') return;
      }
      var a = ev.target.closest('a[href]'); if (!a) return; var h = a.getAttribute('href');
      if (a.hasAttribute('data-ext') || /^https?:/.test(h)) { ev.preventDefault(); Mock.toast('A new page of the publisher would open here.', { icon: 'external' }); return; }
      if (h.charAt(0) === '#') { if (a.closest('.k-menu')) closeMenus(); if (!parse(h)) { var g = document.getElementById(h.slice(1)); if (g) { ev.preventDefault(); if (!g.hasAttribute('tabindex')) g.tabIndex = -1; g.focus(); g.scrollIntoView(); } } else if (h === location.hash) { ev.preventDefault(); route(); } }
    });
    document.addEventListener('change', function (ev) { var e = ev.target.closest('[data-act]'); if (e && (e.tagName === 'INPUT' || e.tagName === 'SELECT')) run(e.getAttribute('data-act'), e, ev); });
    document.addEventListener('submit', function (ev) {
      ev.preventDefault(); var f = ev.target; if (f.getAttribute('data-form') !== 'correct') { if (f.getAttribute('data-act')) run(f.getAttribute('data-act'), f, ev); return; }
      var id = f.getAttribute('data-arg'), v = D().values[id], i = f.elements.v, x = v.kind === 'money' ? parseMoney(i.value) : i.value.trim();
      if (x === null || x === '') { var w = i.closest('.k-f'), er = w.querySelector('.k-er'); i.setAttribute('aria-invalid', 'true'); if (!er) w.insertAdjacentHTML('beforeend', '<p class="k-er" role="alert">' + ic('cross', { size: 's' }) + "Write the amount like 1'234.50</p>"); i.focus(); return; }
      var n = nextOpen(id); D().correct(id, x); f.remove(); Mock.changed({ value: id }); Mock.announce(v.en + ': corrected and checked by you'); if (n) Mock.activate(n.getAttribute('data-vi'), { focus: true });
    });
    document.addEventListener('focusin', function (ev) { var vi = ev.target.closest('[data-vi]'); if (vi && Mock.active !== vi.getAttribute('data-vi')) Mock.activate(vi.getAttribute('data-vi')); });
    document.addEventListener('input', function (ev) { var e = ev.target; if (e.hasAttribute('data-rk')) { var all = e.value.replace(/[\s-]/g, ''); if (all.length > 4) { for (var i = +e.getAttribute('data-rk'); i <= 9; i++) document.getElementById('rk' + i).value = all.substr((i - +e.getAttribute('data-rk')) * 4, 4); } else if (all.length === 4) { var n = document.getElementById('rk' + (+e.getAttribute('data-rk') + 1)); if (n) n.focus(); } } });
    document.addEventListener('paste', function (ev) { var e = ev.target; if (!e.hasAttribute || !e.hasAttribute('data-rk')) return; ev.preventDefault(); var t = ev.clipboardData.getData('text').replace(/[\s-]/g, ''), s = +e.getAttribute('data-rk'); for (var i = s; i <= 9; i++) document.getElementById('rk' + i).value = t.substr((i - s) * 4, 4); });
    document.addEventListener('keydown', keys);
    document.addEventListener('pointerdown', function (ev) {
      var s = ev.target.closest('.k-split>[role=separator]'); if (!s) return; ev.preventDefault(); s.focus(); s.setPointerCapture(ev.pointerId);
      function move(e) { var r = s.parentNode.getBoundingClientRect(); setSplit(s, 100 * (e.clientX - r.left) / r.width); } function up() { s.removeEventListener('pointermove', move); s.removeEventListener('pointerup', up); } s.addEventListener('pointermove', move); s.addEventListener('pointerup', up);
    });
    ['dragover', 'dragleave', 'drop'].forEach(function (n) { document.addEventListener(n, function (ev) { ev.preventDefault(); var z = ev.target.closest && ev.target.closest('[data-drop]'); if (!z) return; z.classList.toggle('k-up-over', n === 'dragover'); if (n === 'drop') A['fake-upload'](z); }); });
    document.addEventListener('toggle', function (ev) { var e = ev.target; if (e.matches && e.matches('details[data-pop][open]')) { closeMenus(e); fit(e.lastElementChild); } }, true);
    dlg.addEventListener('cancel', function (ev) { ev.preventDefault(); closeDialog(); });
  }
  function setSplit(s, p) { p = Math.round(Math.max(25, Math.min(75, p))); s.setAttribute('aria-valuenow', p); s.parentNode.style.setProperty('--k-split', p + '%'); }
  function pickTab(t) { var box = t.closest('[data-tabs]') || t.parentNode; t.parentNode.querySelectorAll('[role=tab]').forEach(function (o) { var on = o === t; o.setAttribute('aria-selected', String(on)); o.tabIndex = on ? 0 : -1; var p = document.getElementById(o.getAttribute('aria-controls')); if (p) p.hidden = !on; }); box.dispatchEvent(new CustomEvent('mock:tab', { bubbles: true, detail: t.getAttribute('data-tab') })); }
  function keys(ev) {
    var t = ev.target, k = ev.key, typing = /^(INPUT|TEXTAREA|SELECT)$/.test(t.tagName);
    if (ev.ctrlKey && !ev.shiftKey && k.toLowerCase() === 'k') { ev.preventDefault(); Mock.go('#p08'); return; }
    if (ev.ctrlKey && ev.shiftKey && k.toLowerCase() === 'l') { ev.preventDefault(); if (Mock.vault.state !== 'locked') Mock.lock(); return; }
    if (dlg.open) { if (k === 'Tab') { var f = [].slice.call(dlg.querySelectorAll('a[href],button,input,select,textarea,summary,[tabindex="0"]')).filter(function (x) { return x.offsetParent !== null && !x.disabled; }), i = f.indexOf(document.activeElement); if (!f.length) return; if (ev.shiftKey && i <= 0) { ev.preventDefault(); f[f.length - 1].focus(); } else if (!ev.shiftKey && i === f.length - 1) { ev.preventDefault(); f[0].focus(); } } return; }
    if (k === 'Escape') {
      var m = document.querySelector('[data-menu][aria-expanded=true]'), pop = t.closest('details[data-pop][open]'), form = t.closest('form[data-form=correct]');
      if (m) { closeMenus(); m.focus(); } else if (pop) { pop.open = false; pop.querySelector('summary').focus(); } else if (form) A['correct-cancel'](form, form.getAttribute('data-arg')); else if (t.closest('.k-scard') && Mock.citeBack && document.contains(Mock.citeBack)) Mock.citeBack.focus(); else if (pan) closePanel(); return;
    }
    if (t.getAttribute('role') === 'tab' && /Arrow(Left|Right)|Home|End/.test(k)) { var l = [].slice.call(t.parentNode.children), n = k === 'Home' ? l[0] : k === 'End' ? l[l.length - 1] : l[(l.indexOf(t) + (k === 'ArrowRight' ? 1 : -1) + l.length) % l.length]; ev.preventDefault(); n.focus(); pickTab(n); return; }
    if (t.getAttribute('role') === 'separator' && /ArrowLeft|ArrowRight/.test(k)) { ev.preventDefault(); setSplit(t, +t.getAttribute('aria-valuenow') + (k === 'ArrowRight' ? 5 : -5)); return; }
    if (t.hasAttribute('data-rk') && k === 'Backspace' && !t.value) { var pr = document.getElementById('rk' + (+t.getAttribute('data-rk') - 1)); if (pr) { ev.preventDefault(); pr.focus(); } return; }
    var mb = t.closest('.k-menu'); if (mb && /ArrowDown|ArrowUp/.test(k)) { ev.preventDefault(); var btn = mb.querySelector('[data-menu]'); if (btn.getAttribute('aria-expanded') !== 'true') return toggleMenu(btn, true); var its = [].slice.call(mb.querySelectorAll('ul a,ul button')), j = its.indexOf(t); its[(j + (k === 'ArrowDown' ? 1 : -1) + its.length) % its.length].focus(); return; }
    var view = t.closest('.k-vscroll'); if (view && !typing) { var z = view.closest('[data-view]'); if (k === '+' || k === '-' || k === '0') { ev.preventDefault(); drawView(z, { zoom: k === '0' ? 100 : Math.max(50, Math.min(400, +z.getAttribute('data-zoom') + (k === '+' ? 25 : -25))) }); return; } }
    var vi = t.closest('[data-vi]'); if (vi && !typing && !ev.ctrlKey && !ev.metaKey && !ev.altKey) {
      var id = vi.getAttribute('data-vi'), all = [].slice.call(vi.closest('[data-vlist]') ? vi.closest('[data-vlist]').querySelectorAll('[data-vi]') : [vi]), q = all.indexOf(vi);
      if (k === 'ArrowDown' || k === 'ArrowUp') { var x = all[q + (k === 'ArrowDown' ? 1 : -1)]; if (x) { ev.preventDefault(); Mock.activate(x.getAttribute('data-vi'), { focus: true }); } }
      else if (k === 'Enter' && t === vi) { ev.preventDefault(); checkValue(id); } else if (k.toLowerCase() === 'e') { ev.preventDefault(); if (!D().values[id].inputs) correct(id); } else if (k.toLowerCase() === 'd' && !D().values[id].inputs) A.dismiss(vi, id); else if (k.toLowerCase() === 'h') A.history(vi, id);
    }
  }

  /* ---------- mock bar (outside of the app) and messages between bar and app ---------- */
  function tell(m) { if (mini) mini(m); if (!isBar && !plain && window.parent !== window) { m.mock = 1; window.parent.postMessage(m, '*'); } }
  function pageList() { return Object.keys(Mock.pages).sort().map(function (id) { var p = Mock.pages[id], s = p.states.slice(); return { id: id, title: p.title, states: s }; }); }
  // the page is shown inside another page (for example a viewer) and has no outer bar: a small bar in the page itself
  var mini = null, embedded = !plain && !isBar && !Q.has('app') && Q.get('bar') !== '0';
  function miniStart() {
    var pages = pageList(), cur = { id: '', state: 'ready' }, box = document.createElement('div');
    function opt(v, t) { return '<option value="' + esc(v) + '">' + esc(t) + '</option>'; }
    box.className = 'k-mini'; box.setAttribute('role', 'region'); box.setAttribute('aria-label', 'Mock bar, not a part of the app');
    box.innerHTML = '<button type="button" class="k-mini-b" data-n="open" aria-expanded="false">Mock-up: all pages</button><div class="k-mini-p" hidden><span class="k-mini-s"><button type="button" data-n="step" data-v="-1">Previous page</button><button type="button" data-n="step" data-v="1">Next page</button></span>' +
      '<label>Page <select data-n="page">' + pages.map(function (p) { return opt(p.id, p.id.toUpperCase() + ' ' + p.title.replace(/^X\d /, '')); }).join('') + '</select></label><label>State <select data-n="state"></select></label>' +
      '<label>Dialog <select data-n="dialog">' + opt('', 'open one') + Object.keys(Mock.dialogs).map(function (d) { return opt(d, d); }).join('') + '</select></label>' +
      '<label>Vault <select data-n="vault">' + opt('open', 'open') + opt('soon', '2 minutes left') + opt('locked', 'locked') + '</select></label><label>Theme <select data-n="theme">' + opt('system', 'System') + opt('light', 'Light') + opt('dark', 'Dark') + '</select></label></div>';
    document.body.appendChild(box);
    function $(n) { return box.querySelector('[data-n="' + n + '"]'); }
    function show(on) { box.querySelector('.k-mini-p').hidden = !on; $('open').setAttribute('aria-expanded', String(on)); }
    box.addEventListener('click', function (e) { e.stopPropagation(); var b = e.target.closest('button'); if (!b) return; if (b === $('open')) return show(b.getAttribute('aria-expanded') !== 'true'); var i = pages.map(function (p) { return p.id; }).indexOf(cur.id) + +b.getAttribute('data-v'); Mock.go('#' + pages[(i + pages.length) % pages.length].id); });
    box.addEventListener('keydown', function (e) { e.stopPropagation(); if (e.key === 'Escape') { show(false); $('open').focus(); } });
    box.addEventListener('change', function (e) { e.stopPropagation(); var n = e.target.getAttribute('data-n'), v = e.target.value; if (n === 'page') Mock.go('#' + v); if (n === 'state') Mock.go('#' + cur.id + (v === 'ready' ? '' : '-' + v)); if (n === 'vault') Mock.setVault(v); if (n === 'theme') setTheme(v); if (n === 'dialog' && v) { e.target.value = ''; show(false); Mock.dialog(v); } });
    mini = function (m) {
      if (m.ev === 'route') { cur = { id: m.id, state: m.state }; $('page').value = m.id; var p = pages.filter(function (x) { return x.id === m.id; })[0], l = p ? p.states.slice() : ['ready']; if (l.indexOf(m.state) < 0) l.push(m.state); $('state').innerHTML = l.map(function (x) { return opt(x, x); }).join(''); $('state').value = m.state; }
      if (m.vault) $('vault').value = m.vault; if (m.ev === 'theme') $('theme').value = m.theme;
    };
  }
  function appStart() {
    document.body.insertAdjacentHTML('afterbegin', Kit.sprite());
    host = document.getElementById('app'); if (!host) { host = document.createElement('div'); host.id = 'app'; if (!plain) document.body.appendChild(host); }
    toasts = document.createElement('div'); toasts.className = 'k-toasts'; document.body.appendChild(toasts);
    say = document.createElement('div'); say.className = 'k-sr'; say.setAttribute('role', 'status'); document.body.appendChild(say);
    dlg = document.createElement('dialog'); dlg.setAttribute('aria-labelledby', 'k-dlg-t'); dlg.className = 'k-dlg'; document.body.appendChild(dlg);
    events(); if (plain) { Mock.ctx = { page: {}, wanted: {}, data: D() }; refreshVault(); return; }
    Object.keys(X).forEach(function (id) { if (!Mock.pages[id]) Mock.page(id, { title: XT[id], layout: 'bare', states: ['ready'], render: function () { return '<main id="main" data-slot-x>' + Kit.errorScreen(id) + '</main>'; } }); });
    window.addEventListener('hashchange', function () { route(); });
    window.addEventListener('message', function (e) { var m = e.data; if (!m || !m.mock || e.source !== window.parent) return; if (m.cmd === 'go') Mock.go(m.hash); if (m.cmd === 'theme') setTheme(m.theme); if (m.cmd === 'vault') Mock.setVault(m.vault); if (m.cmd === 'dialog') Mock.dialog(m.name); if (m.cmd === 'panel') Mock.panel(m.name); });
    if (embedded) miniStart();
    tell({ ev: 'ready', pages: pageList(), dialogs: Object.keys(Mock.dialogs) });
    if (Q.get('vault') === 'locked' || Q.get('vault') === 'soon') Mock.vault = Q.get('vault') === 'soon' ? { state: 'soon', idle: 2, total: 31, idleEnd: '14:07', totalEnd: '14:46' } : Object.assign({}, OPEN, { state: 'locked' });
    route(); if (Q.get('dialog')) Mock.dialog(Q.get('dialog')); if (Q.get('panel')) Mock.panel(Q.get('panel'));
  }
  function barStart() {
    var mem = {}; try { mem = JSON.parse(sessionStorage.getItem('mockbar') || '{}'); } catch (e) { mem = {}; }
    function save() { try { sessionStorage.setItem('mockbar', JSON.stringify(mem)); } catch (e) { /* no storage: fine */ } }
    var theme = Q.get('theme') || mem.theme || 'system', w = Q.get('w') || mem.w || 'full', cur = { id: '', state: 'ready' }, pages = [], url = new URL(location.href);
    setTheme(theme); url.hash = ''; url.searchParams.set('app', '1'); url.searchParams.set('theme', theme);
    function seg(name, list, val) { return '<span class="k-mb-g" role="group" aria-label="' + name + '">' + list.map(function (x) { return '<button type="button" data-m="' + name + '" data-v="' + x[0] + '" aria-pressed="' + (x[0] === val) + '">' + x[1] + '</button>'; }).join('') + '</span>'; }
    document.body.innerHTML = '<div class="k-mroot"' + (mem.hidden ? ' data-hidden' : '') + '><div class="k-mb" role="region" aria-label="Mock bar, not a part of the app"><b>Mock-up, not the app</b><button type="button" data-m="step" data-v="-1" aria-label="Previous page">&lsaquo;</button><label>Page <select data-m="page"></select></label><button type="button" data-m="step" data-v="1" aria-label="Next page">&rsaquo;</button><label>State <select data-m="state"></select></label><label>Dialog <select data-m="dialog"></select></label><label>Vault <select data-m="vault"><option value="open">open</option><option value="soon">2 minutes left</option><option value="locked">locked</option></select></label>' +
      seg('theme', [['light', 'Light'], ['dark', 'Dark'], ['system', 'System']], theme) + seg('w', [['390', '390'], ['768', '768'], ['full', 'Full']], w) + '<button type="button" class="k-mb-x" data-m="hide">Hide bar</button></div><div class="k-stage" data-w="' + esc(w) + '"><iframe title="The app"></iframe></div></div><button type="button" class="k-mshow"' + (mem.hidden ? '' : ' hidden') + '>Mock bar</button>';
    var frame = document.querySelector('iframe'), $ = function (s) { return document.querySelector('[data-m="' + s + '"]'); }, stage = document.querySelector('.k-stage'), rootEl = document.querySelector('.k-mroot'), showBtn = document.querySelector('.k-mshow'), alive = false;
    frame.src = url.href + location.hash;
    function send(m) { m.mock = 1; frame.contentWindow.postMessage(m, '*'); }
    function states() { var p = pages.filter(function (x) { return x.id === cur.id; })[0], l = p ? p.states.slice() : ['ready']; if (l.indexOf(cur.state) < 0) l.push(cur.state); $('state').innerHTML = l.map(function (s) { return '<option' + (s === cur.state ? ' selected' : '') + '>' + esc(s) + '</option>'; }).join(''); }
    window.addEventListener('message', function (e) {
      var m = e.data; if (!m || !m.mock || e.source !== frame.contentWindow) return;
      if (m.ev === 'ready') { alive = true; pages = m.pages; $('page').innerHTML = pages.map(function (p) { return '<option value="' + esc(p.id) + '">' + esc(p.id.toUpperCase() + ' ' + p.title.replace(/^X\d /, '')) + '</option>'; }).join(''); $('dialog').innerHTML = '<option value="">open one</option>' + m.dialogs.map(function (d) { return '<option>' + esc(d) + '</option>'; }).join(''); }
      if (m.ev === 'route') { cur = { id: m.id, state: m.state }; $('page').value = m.id; states(); $('vault').value = m.vault; if (location.hash !== m.hash) { try { history.replaceState(null, '', m.hash); } catch (x) { /* file: some browsers refuse */ } } }
      if (m.ev === 'theme') theme0(m.theme); if (m.ev === 'vault') $('vault').value = m.vault;
    });
    function theme0(t) { mem.theme = t; save(); setTheme(t); document.querySelectorAll('[data-m=theme]').forEach(function (x) { x.setAttribute('aria-pressed', String(x.getAttribute('data-v') === t)); }); }
    function hide(on) { mem.hidden = on; save(); rootEl.toggleAttribute('data-hidden', on); showBtn.hidden = !on; }
    document.addEventListener('click', function (e) {
      if (e.target.closest('.k-mshow')) return hide(false); var x = e.target.closest('button[data-m]'); if (!x) return; var k = x.getAttribute('data-m'), v = x.getAttribute('data-v');
      if (k === 'hide') hide(true); if (k === 'theme') { theme0(v); send({ cmd: 'theme', theme: v }); }
      if (k === 'w') { mem.w = v; save(); stage.setAttribute('data-w', v); document.querySelectorAll('[data-m=w]').forEach(function (y) { y.setAttribute('aria-pressed', String(y === x)); }); }
      if (k === 'step') { var i = pages.map(function (p) { return p.id; }).indexOf(cur.id) + +v; if (pages.length) send({ cmd: 'go', hash: '#' + pages[(i + pages.length) % pages.length].id }); }
    });
    document.addEventListener('change', function (e) { var k = e.target.getAttribute('data-m'), v = e.target.value; if (k === 'page') send({ cmd: 'go', hash: '#' + v }); if (k === 'state') send({ cmd: 'go', hash: '#' + cur.id + (v === 'ready' ? '' : '-' + v) }); if (k === 'vault') send({ cmd: 'vault', vault: v }); if (k === 'dialog' && v) { send({ cmd: 'dialog', name: v }); e.target.value = ''; frame.focus(); } });
    window.addEventListener('hashchange', function () { send({ cmd: 'go', hash: location.hash }); });
    // where frames are not permitted, open the app without the bar
    setTimeout(function () { if (!alive) { var u = new URL(url.href); u.hash = location.hash; location.replace(u.href); } }, 6000);
  }
  document.addEventListener('DOMContentLoaded', function () { if (isBar) barStart(); else appStart(); });
})();
