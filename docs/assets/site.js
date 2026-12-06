/* ProCam site — small, no dependencies. */
(function () {
  'use strict';
  document.documentElement.classList.add('js');

  /* Header adapts over the light closing section (deterministic, no IO quirks) */
  var head = document.querySelector('.masthead');
  var light = document.querySelector('.final');
  var headH = 64;
  function syncHeader() {
    if (!head || !light) return;
    var r = light.getBoundingClientRect();
    head.classList.toggle('is-light', r.top <= headH && r.bottom >= headH);
  }
  if (head && light) {
    syncHeader();
    window.addEventListener('scroll', syncHeader, { passive: true });
    window.addEventListener('resize', syncHeader, { passive: true });
  }

  /* Year in footer */
  var year = document.getElementById('year');
  if (year) year.textContent = String(new Date().getFullYear());

  /* Reveal sections on scroll, unobtrusively */
  var targets = document.querySelectorAll('.sec-head, .why, .feature, .shot, .log, .profiles, .gallery, .details, .support, .req, .final__in');
  if (!('IntersectionObserver' in window) ||
      window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
    return;
  }
  targets.forEach(function (el) { el.classList.add('reveal'); });

  var io = new IntersectionObserver(function (entries) {
    entries.forEach(function (entry) {
      if (!entry.isIntersecting) return;
      entry.target.classList.add('is-in');
      io.unobserve(entry.target);
    });
  }, { rootMargin: '0px 0px -8% 0px', threshold: 0.06 });

  targets.forEach(function (el) { io.observe(el); });
})();
