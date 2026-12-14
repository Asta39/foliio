// Folio website: the one scrubbed moment (DECISIONS.md, motion budget).
// Scrolling through the reading chapter turns a real page, frame by frame, using
// 13 frames captured from the app. No autoplay: the reader's scroll drives it.
// Reduced motion or no JS: CSS shows still frames instead.
(() => {
  const root = document.querySelector('[data-curl]');
  if (!root) return;
  const reduce = window.matchMedia('(prefers-reduced-motion: reduce)');
  if (reduce.matches) return;

  const img = root.querySelector('.curl-img');
  const n = Number(root.dataset.frames);
  const src = (i) => `${root.dataset.path}${String(i).padStart(2, '0')}.webp`;
  const frames = [];
  let current = -1;
  let ticking = false;

  const preload = () => {
    for (let i = 0; i < n; i++) {
      const f = new Image();
      f.decoding = 'async';
      f.src = src(i);
      frames.push(f);
    }
  };

  const update = () => {
    ticking = false;
    const r = root.getBoundingClientRect();
    const travel = r.height - window.innerHeight;
    const p = travel > 0 ? Math.min(1, Math.max(0, -r.top / travel)) : 0;
    // Hold the flat page for the first 15% and the settled page for the last 10%.
    const t = Math.min(1, Math.max(0, (p - 0.15) / 0.75));
    const i = Math.round(t * (n - 1));
    if (i !== current) {
      current = i;
      img.src = frames[i].src;
    }
  };

  const onScroll = () => {
    if (!ticking) { ticking = true; requestAnimationFrame(update); }
  };

  // Start only when the chapter is near, so the frames never compete with the hero.
  const io = new IntersectionObserver((entries) => {
    if (!entries.some((e) => e.isIntersecting)) return;
    io.disconnect();
    preload();
    img.loading = 'eager';
    root.setAttribute('data-ready', '');
    window.addEventListener('scroll', onScroll, { passive: true });
    window.addEventListener('resize', onScroll);
    update();
  }, { rootMargin: '100% 0px' });
  io.observe(root);

  reduce.addEventListener('change', (e) => { if (e.matches) location.reload(); });
})();

// Images below the fold are lazy so the hero loads first. Once the page has loaded,
// fetch the rest while the browser is idle, so a jump from Contents never lands on an
// empty box; a click on an in-page link fetches its target's images straight away.
(() => {
  const eager = (scope) => scope.querySelectorAll('img[loading="lazy"]').forEach((img) => { img.loading = 'eager'; });
  const idle = window.requestIdleCallback || ((fn) => setTimeout(fn, 1200));
  window.addEventListener('load', () => idle(() => eager(document)), { once: true });
  document.addEventListener('click', (e) => {
    const a = e.target.closest('a[href^="#"]');
    if (!a || a.getAttribute('href').length < 2) return;
    const target = document.querySelector(a.getAttribute('href'));
    if (target) eager(target.closest('section') || target);
  });
})();
