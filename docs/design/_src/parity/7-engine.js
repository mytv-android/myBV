<script>
'use strict';
(function () {
  const $ = (s, r = document) => r.querySelector(s), $$ = (s, r = document) => [...r.querySelectorAll(s)];
  const reduced = matchMedia('(prefers-reduced-motion: reduce)').matches;
  const applySeed = (el, key) => PALETTES[key].forEach((hex, k) => ROLES.forEach((r, i) => el.style.setProperty(`--${k ? 'd' : 'l'}-${r}`, '#' + hex.substr(i * 6, 6))));

  /* 领域段落；原型按 手机 → 折叠屏 → 双面屏 → 平板 → 电视 排 */
  const DEVN = { phone: '手机', phoneL: '手机横屏', fold: '折叠屏', dual: '双面屏', tablet: '平板', tv: '电视' }, ORDER = Object.keys(DEVN);
  const shotsHtml = d => d.shots.map((x, i) => [x, i]).sort((a, b) => ORDER.indexOf(a[0][0]) - ORDER.indexOf(b[0][0]) || a[1] - b[1]).map(([[dev, , cap], i]) => `<figure class="shot ${dev}" data-dev="${dev === 'phoneL' ? 'phone' : dev}"><div class="fit" data-m="${d.id}:${i}"></div><figcaption><span class="dv">${DEVN[dev]}</span>${cap}</figcaption></figure>`).join('');
  $('#domains').innerHTML = DOMAINS.map(d => `<section id="${d.id}"><div class="sh"><h2>${d.name}</h2><p>${d.lead}</p><div class="entry">${d.entry}</div></div>
    <div class="shots">${shotsHtml(d)}</div>
    <div class="notes">${d.notes.map(([h, l]) => `<div><h3>${h}</h3><ul class="c">${l.map(x => `<li>${x}</li>`).join('')}</ul></div>`).join('')}</div></section>`).join('');
  $('#tocDomains').outerHTML = DOMAINS.map(d => `<a href="#${d.id}">${d.name}</a>`).join('');
  EXTRA_SHOTS.forEach(d => { const el = $(`[data-shots="${d.id}"]`); if (el) el.innerHTML = shotsHtml(d); });
  const by = Object.fromEntries([...DOMAINS, ...EXTRA_SHOTS].map(d => [d.id, d]));

  /* 设备外框：按 dp 画，整体缩放 */
  const PAD = { phone: 10, phoneL: 10, fold: 14, dual: 12, tablet: 16, tv: 8 };
  const fitFrame = fit => { const [fw, fh] = fit._d, w = fit.clientWidth; if (!w || w === fit._w) return; fit._w = w; const s = Math.min(1, w / fw); fit.firstElementChild.style.transform = `scale(${s})`; fit.style.height = fh * s + 'px'; };
  const ro = new ResizeObserver(es => es.forEach(e => fitFrame(e.target)));
  $$('.fit[data-m]').forEach(fit => {
    const [id, i] = fit.dataset.m.split(':'), [dev, fn, cap] = by[id].shots[+i], [w, h] = DEV[dev];
    const label = DEVN[dev] + '，' + cap.replace(/<[^>]+>/g, '');
    fit.innerHTML = `<div class="frame ${dev}"><div class="viewport"><div class="scr ${dev}${dev === 'tv' || dev === 'phoneL' ? ' cinema' : ''}" style="width:${w}px;height:${h}px" ${dev === 'tv' ? `tabindex="0" role="application" aria-label="电视原型，可用方向键移动焦点：${label}"` : `role="img" aria-label="${label}"`}>${fn()}</div></div></div>`;
    fit._d = [w + PAD[dev] * 2, h + PAD[dev] * 2]; fitFrame(fit); ro.observe(fit);
    $$('[data-seed]', fit).forEach(el => applySeed(el, el.dataset.seed));
    if (dev === 'tv') initTv($('.scr', fit));
  });

  /* 电视焦点：二维就近搜索，与 Compose 的方向键行为接近 */
  function initTv(scr) {
    const list = () => $$('[data-f]', scr);
    let cur = $('[data-start]', scr) || list()[0]; if (!cur) return; cur.classList.add('fx');
    const rl = $('.m-tvrail', scr);
    const move = n => { if (!n || n === cur) return; cur.classList.remove('fx'); cur = n; n.classList.add('fx'); if (rl) rl.classList.toggle('open', rl.contains(n)); const r = n.closest('.tvrow'); if (r) r.scrollTo({ left: Math.max(0, n.offsetLeft - r.clientWidth * .15), behavior: reduced ? 'auto' : 'smooth' }); };
    scr.addEventListener('keydown', e => { const d = { ArrowLeft: 'l', ArrowRight: 'r', ArrowUp: 'u', ArrowDown: 'd' }[e.key]; if (!d) return; e.preventDefault(); move(nearest(cur, d, list())); });
    scr.addEventListener('click', e => { scr.focus({ preventScroll: true }); move(e.target.closest('[data-f]')); });
  }
  function nearest(cur, dir, list) {
    const a = cur.getBoundingClientRect(), hz = dir === 'l' || dir === 'r', sg = dir === 'r' || dir === 'd' ? 1 : -1; let best = null, bs = Infinity;
    for (const el of list) {
      if (el === cur || el.contains(cur) || cur.contains(el)) continue;
      const b = el.getBoundingClientRect();
      const main = hz ? (sg > 0 ? b.left - a.right : a.left - b.right) : (sg > 0 ? b.top - a.bottom : a.top - b.bottom);
      const cen = hz ? sg * ((b.left + b.right) - (a.left + a.right)) / 2 : sg * ((b.top + b.bottom) - (a.top + a.bottom)) / 2;
      if (cen <= 2) continue;
      const ov = hz ? Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top) : Math.min(a.right, b.right) - Math.max(a.left, b.left);
      const cr = hz ? Math.abs((b.top + b.bottom) - (a.top + a.bottom)) / 2 : Math.abs((b.left + b.right) - (a.left + a.right)) / 2;
      const sc = (ov > 0 ? 0 : 1e5) + Math.max(main, 0) * 13 + cr * cr / 40;
      if (sc < bs) { bs = sc; best = el; }
    }
    return best;
  }

  /* 按设备筛选：切换后停在原来那一段 */
  const devSw = $('#dev'), mainEl = $('main');
  devSw.addEventListener('click', e => {
    const b = e.target.closest('button'); if (!b) return;
    const here = $$('#domains > section').filter(s => s.getBoundingClientRect().top < 160).pop();
    $$('button', devSw).forEach(x => x.setAttribute('aria-pressed', String(x === b)));
    if (b.dataset.v) mainEl.dataset.dev = b.dataset.v; else delete mainEl.dataset.dev;
    if (here) here.scrollIntoView({ behavior: 'instant', block: 'start' });
  });

  /* 明暗切换与索引高亮 */
  const mode = $('#mode');
  mode.addEventListener('click', e => { const b = e.target.closest('button'); if (!b) return; $$('button', mode).forEach(x => x.setAttribute('aria-pressed', String(x === b))); if (b.dataset.v) document.documentElement.dataset.theme = b.dataset.v; else delete document.documentElement.dataset.theme; });
  const links = new Map($$('.toc a').map(a => [a.hash.slice(1), a]));
  const io = new IntersectionObserver(es => es.forEach(e => { if (!e.isIntersecting) return; links.forEach(a => a.classList.remove('on')); const a = links.get(e.target.id); if (a) { a.classList.add('on'); const t = a.closest('.toc'); if (t.scrollWidth > t.clientWidth) t.scrollLeft = a.offsetLeft - 40; } }), { rootMargin: '-15% 0px -75% 0px' });
  $$('main > section, #domains > section').forEach(s => io.observe(s));
})();
</script>
