<script>
'use strict';
/* ---------- 原型零件（dp 单位）。示例数据、封面绘制、形状与弹簧参数来自 ../4-data.js ---------- */
Object.assign(ICONS, {
  send: 'M2.01 21L23 12 2.01 3 2 10l15 2-15 2z',
  dl: 'M19 9h-4V3H9v6H5l7 7 7-7zM5 18v2h14v-2H5z',
  del: 'M6 19c0 1.1.9 2 2 2h8c1.1 0 2-.9 2-2V7H6v12zM19 4h-3.5l-1-1h-5l-1 1H5v2h14V4z',
  edit: 'M3 17.25V21h3.75L17.81 9.94l-3.75-3.75L3 17.25zM20.71 7.04a1 1 0 0 0 0-1.41l-2.34-2.34a1 1 0 0 0-1.41 0l-1.83 1.83 3.75 3.75 1.83-1.83z',
  lock: 'M18 8h-1V6c0-2.76-2.24-5-5-5S7 3.24 7 6v2H6c-1.1 0-2 .9-2 2v10c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V10c0-1.1-.9-2-2-2zm-6 9c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2zm3.1-9H8.9V6c0-1.71 1.39-3.1 3.1-3.1 1.71 0 3.1 1.39 3.1 3.1v2z',
  cloud: 'M19.35 10.04A7.49 7.49 0 0 0 12 4C9.11 4 6.6 5.64 5.35 8.04A5.994 5.994 0 0 0 0 14c0 3.31 2.69 6 6 6h13c2.76 0 5-2.24 5-5 0-2.64-2.05-4.78-4.65-4.96zM14 13v4h-4v-4H7l5-5 5 5h-3z',
  filter: 'M10 18h4v-2h-4v2zM3 6v2h18V6H3zm3 7h12v-2H6v2z',
  right: 'M10 6L8.59 7.41 13.17 12l-4.58 4.59L10 18l6-6z',
  close: 'M19 6.41L17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z',
  image: 'M21 19V5c0-1.1-.9-2-2-2H5c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h14c1.1 0 2-.9 2-2zM8.5 13.5l2.5 3.01L14.5 12l4.5 6H5l3.5-4.5z',
  emoji: 'M11.99 2C6.47 2 2 6.48 2 12s4.47 10 9.99 10C17.52 22 22 17.52 22 12S17.52 2 11.99 2zM12 20c-4.42 0-8-3.58-8-8s3.58-8 8-8 8 3.58 8 8-3.58 8-8 8zm3.5-9c.83 0 1.5-.67 1.5-1.5S16.33 8 15.5 8 14 8.67 14 9.5s.67 1.5 1.5 1.5zm-7 0c.83 0 1.5-.67 1.5-1.5S9.33 8 8.5 8 7 8.67 7 9.5 7.67 11 8.5 11zm3.5 6.5c2.33 0 4.31-1.46 5.11-3.5H6.89c.8 2.04 2.78 3.5 5.11 3.5z',
  at: 'M12 1.95c-5.52 0-10 4.48-10 10s4.48 10 10 10h5v-2h-5c-4.34 0-8-3.66-8-8s3.66-8 8-8 8 3.66 8 8v1.43c0 .79-.71 1.57-1.5 1.57s-1.5-.78-1.5-1.57v-1.43c0-2.76-2.24-5-5-5s-5 2.24-5 5 2.24 5 5 5c1.38 0 2.64-.56 3.54-1.47.65.89 1.77 1.47 2.96 1.47 1.97 0 3.5-1.6 3.5-3.57v-1.43c0-5.52-4.48-10-10-10zm0 13c-1.66 0-3-1.34-3-3s1.34-3 3-3 3 1.34 3 3-1.34 3-3 3z',
  block: 'M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zM4 12c0-4.42 3.58-8 8-8 1.85 0 3.55.63 4.9 1.69L5.69 16.9A7.902 7.902 0 0 1 4 12zm8 8c-1.85 0-3.55-.63-4.9-1.69L18.31 7.1A7.902 7.902 0 0 1 20 12c0 4.42-3.58 8-8 8z',
  flag: 'M14.4 6L14 4H5v17h2v-7h5.6l.4 2h7V6z',
  undo: 'M12.5 8c-2.65 0-5.05.99-6.9 2.6L2 7v9h9l-3.62-3.62c1.39-1.16 3.16-1.88 5.12-1.88 3.54 0 6.55 2.31 7.6 5.5l2.37-.78C21.08 11.03 17.15 8 12.5 8z',
  folder: 'M10 4H4c-1.1 0-1.99.9-1.99 2L2 18c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V8c0-1.1-.9-2-2-2h-8l-2-2z',
  eye: 'M12 4.5C7 4.5 2.73 7.61 1 12c1.73 4.39 6 7.5 11 7.5s9.27-3.11 11-7.5c-1.73-4.39-6-7.5-11-7.5zM12 17c-2.76 0-5-2.24-5-5s2.24-5 5-5 5 2.24 5 5-2.24 5-5 5zm0-8c-1.66 0-3 1.34-3 3s1.34 3 3 3 3-1.34 3-3-1.34-3-3-3z',
  clock: 'M11.99 2C6.47 2 2 6.48 2 12s4.47 10 9.99 10C17.52 22 22 17.52 22 12S17.52 2 11.99 2zM12 20c-4.42 0-8-3.58-8-8s3.58-8 8-8 8 3.58 8 8-3.58 8-8 8zm.5-13H11v6l5.25 3.15.75-1.23-4.5-2.67z',
  drag: 'M20 9H4v2h16V9zM4 15h16v-2H4v2z',
  pin: 'M16 9V4h1c.55 0 1-.45 1-1s-.45-1-1-1H7c-.55 0-1 .45-1 1s.45 1 1 1h1v5c0 1.66-1.34 3-3 3v2h5.97v7l1 1 1-1v-7H19v-2c-1.66 0-3-1.34-3-3z',
  vol: 'M3 9v6h4l5 5V4L7 9H3zm13.5 3c0-1.77-1.02-3.29-2.5-4.03v8.05c1.48-.73 2.5-2.25 2.5-4.02zM14 3.23v2.06c2.89.86 5 3.54 5 6.71s-2.11 5.85-5 6.71v2.06c4.01-.91 7-4.49 7-8.77s-2.99-7.86-7-8.77z',
  live: 'M21 6h-7.59l3.29-3.29L16 2l-4 4-4-4-.71.71L10.59 6H3a2 2 0 0 0-2 2v12c0 1.1.9 2 2 2h18c1.1 0 2-.9 2-2V8a2 2 0 0 0-2-2zm0 14H3V8h18v12zM9 10v8l7-4z',
  bell: 'M12 22c1.1 0 2-.9 2-2h-4c0 1.1.9 2 2 2zm6-6v-5c0-3.07-1.63-5.64-4.5-6.32V4c0-.83-.67-1.5-1.5-1.5s-1.5.67-1.5 1.5v.68C7.64 5.36 6 7.92 6 11v5l-2 2v1h16v-1l-2-2z',
  doc: 'M14 2H6c-1.1 0-1.99.9-1.99 2L4 20c0 1.1.89 2 1.99 2H18c1.1 0 2-.9 2-2V8l-6-6zm2 16H8v-2h8v2zm0-4H8v-2h8v2zm-3-5V3.5L18.5 9H13z',
  code: 'M9.4 16.6L4.8 12l4.6-4.6L8 6l-6 6 6 6 1.4-1.4zm5.2 0l4.6-4.6-4.6-4.6L16 6l6 6-6 6-1.4-1.4z',
  open: 'M19 19H5V5h7V3H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14c1.1 0 2-.9 2-2v-7h-2v7zM14 3v2h3.59l-9.83 9.83 1.41 1.41L19 6.41V10h2V3h-7z',
  group: 'M16 11c1.66 0 2.99-1.34 2.99-3S17.66 5 16 5c-1.66 0-3 1.34-3 3s1.34 3 3 3zm-8 0c1.66 0 2.99-1.34 2.99-3S9.66 5 8 5C6.34 5 5 6.34 5 8s1.34 3 3 3zm0 2c-2.33 0-7 1.17-7 3.5V19h14v-2.5c0-2.33-4.67-3.5-7-3.5zm8 0c-.29 0-.62.02-.97.05 1.16.84 1.97 1.97 1.97 3.45V19h6v-2.5c0-2.33-4.67-3.5-7-3.5z',
  key: 'M12.65 10A5.99 5.99 0 0 0 7 6c-3.31 0-6 2.69-6 6s2.69 6 6 6a5.99 5.99 0 0 0 5.65-4H17v4h4v-4h2v-4H12.65zM7 14c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2z',
  dislike: 'M15 3H6c-.83 0-1.54.5-1.84 1.22l-3.02 7.05c-.09.23-.14.47-.14.73v2c0 1.1.9 2 2 2h6.31l-.95 4.57-.03.32c0 .41.17.79.44 1.06L9.83 23l6.59-6.59c.36-.36.58-.86.58-1.41V5c0-1.1-.9-2-2-2zm4 0v12h4V3h-4z',
  refresh: 'M17.65 6.35A7.958 7.958 0 0 0 12 4c-4.42 0-7.99 3.58-7.99 8s3.57 8 7.99 8c3.73 0 6.84-2.55 7.73-6h-2.08A5.99 5.99 0 0 1 12 18c-3.31 0-6-2.69-6-6s2.69-6 6-6c1.66 0 3.14.69 4.22 1.78L13 11h7V4l-2.35 2.35z',
  aspect: 'M19 12h-2v3h-3v2h5v-5zM7 9h3V7H5v5h2V9zm14-6H3c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h18c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2zm0 16.01H3V4.99h18v14.02z',
  poll: 'M19 3H5c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h14c1.1 0 2-.9 2-2V5c0-1.1-.9-2-2-2zM9 17H7v-7h2v7zm4 0h-2V7h2v10zm4 0h-2v-4h2v4z',
});
const DEV = { phone: [360, 780], phoneL: [780, 360], fold: [840, 700], dual: [1100, 720], tablet: [1200, 800], tv: [960, 540] };
const ANI = [['18:30', '星际邮差', 0, '第 6 话', 0], ['19:30', '山城怪谈', 2, '第 3 话', 0], ['20:00', '麦田里的机器人', 7, '第 4 话', 0], ['22:00', '葬送的芙莉莲 第二季', 8, '第 8 话', 1], ['22:30', '火山与猫', 6, '第 3 话', 0], ['23:30', '间谍过家家 第三季', 9, '第 5 话', 1], ['24:00', '樱花巷十一号', 11, '第 2 话', 1]];
const MSGS = [['树', '旅行的阿树', '原图发你了，记得查收', '09:40', 2], ['北', '北境日记', '[图片]', '昨天', 0], ['蓝', '蓝调潜水日志', '直播改到周六晚上八点', '周日', 0], ['小', '小号看番', '你撤回了一条私信', '12-18', 0], ['植', '植物观察所', '种子的来源写在专栏里了', '12-15', 0], ['山', '山城飞手', '航拍素材可以用，注明出处就行', '12-11', 0], ['种', '种地的小王', '谢谢支持', '12-02', 0]];
const NAV = [['home', '首页'], ['shorts', '刷刷'], ['dynamic', '动态'], ['person', '我的']];
const H = (...a) => a.flat(9).filter(x => x || x === 0).join('');
const sb = w => `<div class="m-sb"${w ? ' style="color:#fff"' : ''}><span class="num">9:41</span><span style="display:flex;gap:6px;align-items:center;font-size:11px">5G <i></i></span></div>`;
const F = (on, start) => on ? ` data-f${start ? ' data-start' : ''}` : '';
const btn = (kind, label, icon, o = {}) => `<span class="m-btn ${kind}${o.lg ? ' lg' : ''}${o.f ? ' f' : ''}"${F(o.f, o.start)} style="${o.sm ? 'height:34px;padding:0 14px;font-size:13px;' : ''}${o.s || ''}">${icon ? ic(icon) : ''}${label}</span>`;
const ib = (icon, o = {}) => `<span class="m-ib${o.k ? ' ' + o.k : ''}${o.f ? ' f' : ''}"${F(o.f, o.start)} style="${o.s || ''}">${ic(icon)}</span>`;
const chip = (t, on, o = {}) => `<span class="m-chip${on ? ' on' : ''}${o.sm ? ' s' : ''}${o.f ? ' f' : ''}"${F(o.f, o.start)}${o.s ? ` style="${o.s}"` : ''}>${o.icon ? ic(o.icon) + ' ' : ''}${t}</span>`;
const chips = (list, on, o = {}) => `<div class="m-chips${o.wrap ? ' w' : ''}" style="${o.s || ''}">${list.map((t, i) => chip(t, Array.isArray(on) ? on.includes(i) : i === on, { ...o, s: '', start: o.start === i })).join('')}</div>`;
const tabs = (list, on, s = '') => `<div class="m-tabs" style="${s}">${list.map((t, i) => `<div class="m-tab${i === on ? ' on' : ''}">${t}</div>`).join('')}</div>`;
const seg = (items, on, f) => `<div class="m-bg">${items.map((t, i) => `<div class="${i === on ? 'on' : ''}${f ? ' f' : ''}"${F(f)} style="font-size:12px;padding:10px 4px">${t}</div>`).join('')}</div>`;
const sw = on => `<span class="m-sw${on ? ' on' : ''}"></span>`;
const ck = (on, r) => `<span class="m-ck${on ? ' on' : ''}${r ? ' r' : ''}">${ic('check')}</span>`;
const slider = (name, val, pct) => `<div class="m-col" style="gap:8px"><div class="m-kv"><span>${name}</span><span class="num">${val}</span></div><div class="m-sl"><span class="a" style="width:${pct}%"></span><span class="h" style="height:28px"></span><span class="b"></span></div></div>`;
const swRow = (t, s, on) => `<div class="m-kv" style="align-items:center"><div class="m-col" style="gap:2px;color:var(--on-surface)"><b style="font-size:14px;font-weight:600">${t}</b>${s ? `<span class="m-sm">${s}</span>` : ''}</div>${sw(on)}</div>`;
const pg = (pct, er) => `<div class="m-pg${er ? ' er' : ''}"><i style="width:${pct}%"></i></div>`;
const av = (t, size = 40, k = 'p') => `<div class="m-av ${k}" style="width:${size}px;height:${size}px;font-size:${Math.round(size * .36)}px">${t}</div>`;
const li = (icon, t, s, o = {}) => `<div class="m-li${o.on ? ' on' : ''}${o.f ? ' f' : ''}"${F(o.f, o.start)} style="${o.s || ''}">${icon === null ? '' : `<span class="ic" style="${o.c ? `background:var(--${o.c}-container);color:var(--on-${o.c}-container);clip-path:var(--shape-cookie9);border-radius:50%` : o.on ? 'background:var(--primary);color:var(--on-primary)' : 'background:var(--surface-container-highest)'}">${ic(icon)}</span>`}<span class="tx"><b${o.er ? ' class="er"' : ''}>${t}</b>${s ? `<span>${s}</span>` : ''}</span>${o.r === undefined ? '' : o.r}</div>`;
const go = v => `<span style="display:flex;align-items:center;gap:4px;font-size:12px;opacity:.75;white-space:nowrap">${v || ''}<span style="display:block">${ic('right', 'i')}</span></span>`;
const cv = (c, o = {}) => `<div class="m-cv${o.poster ? ' poster' : ''}" style="${o.w ? `width:${o.w}px;flex:none;` : ''}${o.r ? `border-radius:${o.r}px;` : ''}${o.s || ''}">${img(c, o.poster ? 'S' : 'L')}${o.badge ? `<span class="badge">${o.badge}</span>` : ''}${o.dur ? `<span class="dur">${o.dur}</span>` : ''}${o.prog ? `<span class="prog" style="width:${o.prog}%"></span>` : ''}${o.ck === undefined ? '' : ck(o.ck, 1)}</div>`;
const vc = (v, o = {}) => `<div class="m-vc${o.f ? ' f' : ''}"${F(o.f, o.start)} style="${o.w ? `width:${o.w}px;flex:none;` : ''}">${cv(v.c, { dur: v.d, ...o, w: 0 })}<div class="tt m-t2">${v.t}</div>${o.noMeta ? '' : `<div class="m-meta"><span class="m-t1">${v.up}</span><span>${o.meta || v.v + '播放'}</span></div>`}</div>`;
const poster = (p, o = {}) => `<div class="m-vc${o.f ? ' f' : ''}"${F(o.f, o.start)} style="${o.w ? `width:${o.w}px;flex:none;` : ''}">${cv(p.c, { poster: 1, badge: o.badge ?? p.r, prog: o.prog })}<div class="tt m-t1">${p.t}</div><div class="m-meta">${o.meta || p.s}</div></div>`;
const row = (v, o = {}) => `<div class="${o.f ? 'm-li f' : ''}"${F(o.f, o.start)} style="display:flex;gap:12px;min-width:0;align-items:center;${o.f ? 'padding:8px 12px;' : ''}${o.s || ''}">${o.ck === undefined ? '' : ck(o.ck)}${cv(v.c, { w: o.cw || 120, r: 12, dur: v.d, prog: o.prog })}<div class="m-col m-fill" style="gap:5px"><div class="m-t2" style="font-size:13px;font-weight:500;line-height:1.4">${v.t}</div><div class="m-meta">${o.meta || `${v.up} · ${v.v}播放`}</div>${o.x || ''}</div>${o.r || ''}</div>`;
const appbar = (t, acts = '', o = {}) => `<div style="padding:2px 4px 0"><div style="display:flex;align-items:center;height:48px"><span class="m-ib">${ic(o.close ? 'close' : 'back')}</span>${o.inline ? `<b style="font:700 18px var(--font-display)" class="m-t1">${t}</b>` : ''}<span class="m-fill"></span>${acts}</div>${o.inline ? '' : `<div class="m-pt" style="padding:4px 16px 12px">${t}</div>`}</div>`;
const nbar = a => `<div class="m-nbar">${NAV.map(([i, l]) => `<div class="${l === a ? 'on' : ''}"><span class="pi">${ic(i)}</span>${l}</div>`).join('')}</div>`;
const rail = (a, wide) => `<div class="m-rail${wide ? ' wide' : ''}">${wide ? '' : `<div class="it"><span class="pi">${ic('menu')}</span></div>`}<div class="fab">${ic('search')}${wide ? '搜索' : ''}</div>${NAV.map(([i, l]) => `<div class="it${l === a ? ' on' : ''}"><span class="pi">${ic(i)}</span>${l}</div>`).join('')}<div class="sp"></div><div class="it"><span class="pi">${ic('settings')}</span>设置</div></div>`;
const tvrail = a => `<div class="m-tvrail">${av('阿', 36)}<div style="height:10px"></div>${[['search', '搜索'], ...NAV].map(([i, l]) => `<div class="it f${l === a ? ' on' : ''}" data-f>${ic(i)}<span class="lb">${l}</span></div>`).join('')}<div class="sp"></div><div class="it f" data-f>${ic('settings')}<span class="lb">设置</span></div></div>`;
const hint = t => `<div class="m-tvhint">${t}</div>`;
const snack = (t, a, s = '') => `<div class="m-snack" style="${s}">${t}${a ? `<b>${a}</b>` : ''}</div>`;
const sheet = (h, s = '') => `<div class="m-dim"></div><div class="m-sheet" style="${s}">${h}</div>`;
function wavy(frac, w, col = 'var(--primary)', rest = 'rgb(255 255 255 / .35)') {
  const x1 = frac * w; let d = 'M0 6';
  for (let x = 2; x <= x1; x += 2) d += `L${x} ${(6 + Math.sin(x / 18 * 2 * Math.PI) * 2.6).toFixed(2)}`;
  return `<svg class="m-wavy" viewBox="0 0 ${w} 12" style="width:${w}px"><path d="${d}" stroke="${col}" stroke-width="3.5"/><path d="M${(x1 + 8).toFixed(0)} 6H${w - 4}" stroke="${rest}" stroke-width="3.5"/><circle cx="${w - 2}" cy="6" r="2" fill="${col}"/></svg>`;
}
const DM = [['那一段极光直接炸开', 40, 60], ['前方高能', 90, 300], ['这是 Kp7 吗', 140, 120], ['UP 主的相机是什么', 60, 480], ['好想去冰岛', 180, 420]];
const dms = (k = 1, skip) => DM.map(([t, y, x], i) => [].concat(skip).includes(i) ? '' : `<span class="m-dm" style="top:${y * k}px;left:${x * k}px">${t}</span>`).join('');
const playerL = (c, body, o = {}) => `<div class="scope cinema" data-seed="${c}" style="position:absolute;inset:0;background:#000"><div class="m-abs" style="inset:0">${img(c, 'W')}</div>${o.scrim === 0 ? '' : '<div class="m-scrim-b"></div>'}${o.dm === 0 ? '' : dms(o.k || 1, o.skip)}${body}</div>`;
const cover0 = (c, h) => `<div class="scope" data-seed="${c}" style="height:100%;background:var(--surface);position:relative;overflow:hidden">${h}</div>`;
</script>
