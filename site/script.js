// ProCam website interactive controls.
// Plain vanilla JS, zero dependencies, graceful without JS.
// Note: transfer curve formulas match app/src/main/java/dev/procam/proto/ColorSpaces.java
// and bitrate/size math matches Settings.java + DeviceSetup.java.

(function () {
  "use strict";

  var reduceMotion = Boolean(
    window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches
  );

  // ---------- 1. Scroll reveals & active navigation (IntersectionObserver only) ----------

  function initObservers() {
    if (!("IntersectionObserver" in window)) return;

    if (!reduceMotion) {
      document.documentElement.classList.add("js-reveal");
      var reveals = Array.prototype.slice.call(document.querySelectorAll(".reveal"));
      var viewH = window.innerHeight || 900;
      var revealObs = new IntersectionObserver(
        function (entries) {
          entries.forEach(function (entry) {
            if (entry.isIntersecting) {
              entry.target.classList.add("is-visible");
              revealObs.unobserve(entry.target);
            }
          });
        },
        { rootMargin: "120px 0px -24px 0px", threshold: 0.02 }
      );
      reveals.forEach(function (el) {
        var top = el.getBoundingClientRect().top;
        if (top <= viewH) {
          el.classList.add("is-visible");
        } else {
          revealObs.observe(el);
        }
      });
    }

    var navLinks = Array.prototype.slice.call(document.querySelectorAll(".site-nav a"));
    var sectionMap = {};
    navLinks.forEach(function (link) {
      var hash = link.getAttribute("href");
      if (hash && hash.charAt(0) === "#") {
        var sec = document.getElementById(hash.slice(1));
        if (sec) sectionMap[sec.id] = link;
      }
    });

    var sections = Object.keys(sectionMap).map(function (id) {
      return document.getElementById(id);
    });

    if (sections.length === 0) return;

    var navObs = new IntersectionObserver(
      function (entries) {
        entries.forEach(function (entry) {
          if (entry.isIntersecting) {
            navLinks.forEach(function (l) {
              l.removeAttribute("aria-current");
            });
            var active = sectionMap[entry.target.id];
            if (active) active.setAttribute("aria-current", "true");
          }
        });
      },
      { rootMargin: "-25% 0px -60% 0px", threshold: 0 }
    );
    sections.forEach(function (sec) {
      navObs.observe(sec);
    });
  }

  // ---------- 2. Mobile navigation drawer (<dialog>) ----------

  function initMobileNav() {
    var toggle = document.getElementById("nav-toggle");
    var dialog = document.getElementById("mobile-nav");
    var closeBtn = document.getElementById("nav-close");
    if (!toggle || !dialog || !dialog.showModal) return;

    function openNav() {
      dialog.showModal();
      toggle.setAttribute("aria-expanded", "true");
    }

    function closeNav() {
      dialog.close();
      toggle.setAttribute("aria-expanded", "false");
    }

    toggle.addEventListener("click", openNav);
    if (closeBtn) closeBtn.addEventListener("click", closeNav);

    dialog.addEventListener("cancel", function () {
      toggle.setAttribute("aria-expanded", "false");
    });

    dialog.addEventListener("click", function (event) {
      if (event.target === dialog) closeNav();
    });

    var links = dialog.querySelectorAll("a");
    Array.prototype.forEach.call(links, function (link) {
      link.addEventListener("click", closeNav);
    });
  }

  // ---------- 3. Log screenshot mini-toggle ----------

  function initLogToggle() {
    var img = document.getElementById("log-shot-img");
    var buttons = Array.prototype.slice.call(document.querySelectorAll("[data-log-src]"));
    if (!img || buttons.length === 0) return;

    buttons.forEach(function (btn) {
      var preload = new Image();
      preload.src = btn.getAttribute("data-log-src");

      btn.addEventListener("click", function () {
        buttons.forEach(function (b) {
          b.setAttribute("aria-pressed", b === btn ? "true" : "false");
        });
        img.src = btn.getAttribute("data-log-src");
        img.alt = btn.getAttribute("data-log-alt") || "";
      });
    });
  }

  // ---------- 4. Interactive Transfer Curve Explorer (exact ColorSpaces.java math) ----------

  function initCurveExplorer() {
    var canvas = document.getElementById("curve-canvas");
    var grid = document.getElementById("profile-grid");
    var nameEl = document.getElementById("curve-name");
    var gamutEl = document.getElementById("curve-gamut");
    var midEl = document.getElementById("curve-midgrey");
    var whiteEl = document.getElementById("curve-white");
    var tagEl = document.getElementById("curve-tag");
    if (!canvas || !grid || !canvas.getContext) return;

    var HLG_SCALE = 0.2647 / 0.9;
    var LOG2 = Math.log(2);
    var LOG10 = Math.log(10);

    function log2(v) { return Math.log(v) / LOG2; }
    function log10(v) { return Math.log(v) / LOG10; }
    function cbrt(v) { return Math.cbrt ? Math.cbrt(v) : Math.pow(v, 1 / 3); }

    function encodeCurve(id, x) {
      switch (id) {
        case 0: // ARRI LogC3
          return x > 0.010591
            ? 0.247190 * log10(5.555556 * x + 0.052272) + 0.385537
            : 5.367655 * x + 0.092809;
        case 1: { // ARRI LogC4
          var a = (Math.pow(2, 18) - 16) / 117.45;
          var b = (1023 - 95) / 1023.0;
          var c = 95 / 1023.0;
          var s = (7 * LOG2 * Math.pow(2, 7 - (14 * c) / b)) / (a * b);
          var t = (Math.pow(2, 14 * (-c / b) + 6) - 64) / a;
          return x >= t ? ((log2(a * x + 64) - 6) / 14) * b + c : (x - t) / s;
        }
        case 2: // Sony S-Log3
          return x >= 0.01125
            ? (log10((x + 0.01) / 0.19) * 261.5 + 420) / 1023
            : ((x * 76.2102946929) / 0.01125 + 95) / 1023;
        case 3: // Panasonic V-Log
          return x < 0.01
            ? 5.6 * x + 0.125
            : 0.241514 * log10(x + 0.00873) + 0.598206;
        case 4: // Fujifilm F-Log
          return x >= 0.00089
            ? 0.344676 * log10(0.555556 * x + 0.009468) + 0.790453
            : 8.735631 * x + 0.092864;
        case 5: // Fujifilm F-Log2
          return x >= 0.000889
            ? 0.245281 * log10(5.555556 * x + 0.064829) + 0.384316
            : 8.799461 * x + 0.092864;
        case 6: { // Canon Log 3
          var v6 = x / 0.9;
          if (v6 < -0.014) return -0.36726845 * log10(-v6 * 14.98325 + 1) + 0.12783901;
          if (v6 <= 0.014) return 1.9754798 * v6 + 0.12512219;
          return 0.36726845 * log10(v6 * 14.98325 + 1) + 0.12240537;
        }
        case 7: { // Apple Log
          var r0 = -0.05641088, rt = 0.01, c7 = 47.28711236, beta = 0.00964052, gamma = 0.08550479, delta = 0.69336945;
          if (x >= rt) return gamma * log2(x + beta) + delta;
          if (x >= r0) return c7 * (x - r0) * (x - r0);
          return 0;
        }
        case 8: { // RED Log3G10
          var v8 = x + 0.01;
          return v8 < 0 ? v8 * 15.1927 : 0.224282 * log10(v8 * 155.975327 + 1);
        }
        case 9: // DaVinci Intermediate
          return x <= 0.00262409
            ? x * 10.44426855
            : (log2(x + 0.0075) + 7.0) * 0.07329248;
        case 10: // ACEScct
          return x <= 0.0078125
            ? 10.5402377416545 * x + 0.0729055341958355
            : (log2(x) + 9.72) / 17.52;
        case 11: // Nikon N-Log
          return x < 0.328
            ? (650 * cbrt(x + 0.0075)) / 1023
            : (150 * Math.log(x) + 619) / 1023;
        case 12: // DJI D-Log
          return x <= 0.0078
            ? 6.025 * x + 0.0929
            : log10(x * 0.9892 + 0.0108) * 0.256663 + 0.584555;
        case 13: { // HLG (BT.2100)
          var e = Math.max(0, Math.min(1, x * HLG_SCALE));
          return e <= 1 / 12
            ? Math.sqrt(3 * e)
            : 0.17883277 * Math.log(12 * e - 0.28466892) + 0.55991073;
        }
        default:
          return x;
      }
    }

    // ProCam Rec.709 filmic luminance response from Shaders.java (view709)
    function encodeFilmic709(y) {
      var clampedY = Math.max(y, 1e-4);
      var t = Math.max(0, Math.min(1, (log2(clampedY) - -6.97) / (-2.32 - -6.97)));
      var smooth = t * t * (3 - 2 * t);
      var hs = 1.015 + (0.8 - 1.015) * smooth;
      var y1 = clampedY * hs;
      var lx = log2(y1 / 0.1296);
      var soft = Math.pow(2, -0.06 * lx * Math.exp(-lx * lx * 0.16));
      var c = y1 * soft;
      var f = Math.max(0, Math.min(1, (c * (2.51 * c + 0.03)) / (c * (2.43 * c + 0.59) + 0.14)));
      return f <= 0.0031308 ? 12.92 * f : 1.055 * Math.pow(f, 1 / 2.4) - 0.055;
    }

    var PROFILES = [
      { name: "ARRI LogC3", gamut: "ARRI Wide Gamut 3", white: "D65", tag: "LogC3" },
      { name: "ARRI LogC4", gamut: "ARRI Wide Gamut 4", white: "D65", tag: "LogC4" },
      { name: "Sony S-Log3", gamut: "S-Gamut3.Cine", white: "D65", tag: "SLog3" },
      { name: "Panasonic V-Log", gamut: "V-Gamut", white: "D65", tag: "VLog" },
      { name: "Fujifilm F-Log", gamut: "Rec.2020 / F-Gamut", white: "D65", tag: "FLog" },
      { name: "Fujifilm F-Log2", gamut: "Rec.2020 / F-Gamut", white: "D65", tag: "FLog2" },
      { name: "Canon Log 3", gamut: "Cinema Gamut", white: "D65", tag: "CLog3" },
      { name: "Apple Log", gamut: "Rec.2020 / F-Gamut", white: "D65", tag: "AppleLog" },
      { name: "RED Log3G10", gamut: "REDWideGamutRGB", white: "D65", tag: "Log3G10" },
      { name: "DaVinci Intermediate", gamut: "DaVinci Wide Gamut", white: "D65", tag: "DaVinciIntermediate" },
      { name: "ACEScct", gamut: "ACES AP1", white: "ACES D60", tag: "ACEScct" },
      { name: "Nikon N-Log", gamut: "Rec.2020 / F-Gamut", white: "D65", tag: "NLog" },
      { name: "DJI D-Log", gamut: "DJI D-Gamut", white: "D65", tag: "DLog" },
      { name: "HLG (BT.2100)", gamut: "Rec.2020 / F-Gamut", white: "D65", tag: "HLG" }
    ];

    var buttons = Array.prototype.slice.call(grid.querySelectorAll("button[data-curve]"));
    var probeEl = document.getElementById("curve-probe");
    var selected = 0;
    var hoverStop = null;
    var lastPlot = { padL: 46, plotW: 696, minStop: -6, maxStop: 6 };

    function updateProbeText() {
      if (!probeEl) return;
      if (hoverStop === null) {
        probeEl.textContent = "Move across plot to read code values";
        return;
      }
      var lin = 0.18 * Math.pow(2, hoverStop);
      var logCode = Math.max(0, Math.min(1, encodeCurve(selected, lin)));
      var recCode = Math.max(0, Math.min(1, encodeFilmic709(lin)));
      var sign = hoverStop > 0 ? "+" : "";
      probeEl.textContent =
        sign + hoverStop.toFixed(1) + " EV  |  " +
        Math.round(logCode * 1023) + " log  vs  " +
        Math.round(recCode * 1023) + " Rec.709";
    }

    function draw() {
      var rect = canvas.getBoundingClientRect();
      var cssW = Math.max(300, Math.round(rect.width));
      var cssH = Math.max(200, Math.round(rect.height));
      var dpr = Math.min(window.devicePixelRatio || 1, 2);

      if (canvas.width !== cssW * dpr || canvas.height !== cssH * dpr) {
        canvas.width = cssW * dpr;
        canvas.height = cssH * dpr;
      }

      var ctx = canvas.getContext("2d");
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);

      var padL = 46;
      var padR = 18;
      var padT = 18;
      var padB = 34;
      var plotW = cssW - padL - padR;
      var plotH = cssH - padT - padB;

      var minStop = -6;
      var maxStop = 6;
      var stopsSpan = maxStop - minStop;
      lastPlot = { padL: padL, plotW: plotW, minStop: minStop, maxStop: maxStop };

      function xOf(stop) {
        return padL + ((stop - minStop) / stopsSpan) * plotW;
      }
      function yOf(code) {
        var c = Math.max(0, Math.min(1, code));
        return padT + (1 - c) * plotH;
      }

      // Surface fill (off-black matching --surface-media)
      ctx.fillStyle = "#090b0d";
      ctx.fillRect(0, 0, cssW, cssH);

      // Grid lines
      ctx.lineWidth = 1;
      ctx.font = '11px "IBM Plex Mono", ui-monospace, monospace';
      ctx.textBaseline = "middle";

      var yTicks = [0, 0.25, 0.5, 0.75, 1.0];
      yTicks.forEach(function (val) {
        var y = Math.round(yOf(val)) + 0.5;
        ctx.strokeStyle = val === 0 || val === 1 ? "#242932" : "#181c22";
        ctx.beginPath();
        ctx.moveTo(padL, y);
        ctx.lineTo(padL + plotW, y);
        ctx.stroke();

        ctx.fillStyle = "#848c97";
        ctx.textAlign = "right";
        ctx.fillText(Math.round(val * 1023).toString(), padL - 8, y);
      });

      for (var st = minStop; st <= maxStop; st += 2) {
        var x = Math.round(xOf(st)) + 0.5;
        ctx.strokeStyle = st === 0 ? "#2f3641" : "#181c22";
        ctx.beginPath();
        ctx.moveTo(x, padT);
        ctx.lineTo(x, padT + plotH);
        ctx.stroke();

        ctx.fillStyle = st === 0 ? "#c7ccd3" : "#848c97";
        ctx.textAlign = "center";
        ctx.textBaseline = "top";
        var label = st > 0 ? "+" + st : String(st);
        ctx.fillText(st === 0 ? "0 EV" : label, x, padT + plotH + 9);
      }

      var samples = 140;

      // Subtle ghost curves for all unselected profiles
      ctx.lineWidth = 1;
      ctx.strokeStyle = "rgba(152, 159, 171, 0.14)";
      for (var p = 0; p < PROFILES.length; p++) {
        if (p === selected) continue;
        ctx.beginPath();
        for (var i = 0; i <= samples; i++) {
          var stop = minStop + (i / samples) * stopsSpan;
          var lin = 0.18 * Math.pow(2, stop);
          var code = encodeCurve(p, lin);
          var px = xOf(stop);
          var py = yOf(code);
          if (i === 0) ctx.moveTo(px, py);
          else ctx.lineTo(px, py);
        }
        ctx.stroke();
      }

      // Dashed Rec.709 filmic reference curve
      ctx.save();
      ctx.lineWidth = 1.4;
      ctx.setLineDash([5, 5]);
      ctx.strokeStyle = "#848c97";
      ctx.beginPath();
      for (var r = 0; r <= samples; r++) {
        var rStop = minStop + (r / samples) * stopsSpan;
        var rLin = 0.18 * Math.pow(2, rStop);
        var rCode = encodeFilmic709(rLin);
        var rx = xOf(rStop);
        var ry = yOf(rCode);
        if (r === 0) ctx.moveTo(rx, ry);
        else ctx.lineTo(rx, ry);
      }
      ctx.stroke();
      ctx.restore();

      // Active curve
      ctx.lineWidth = 2.4;
      ctx.strokeStyle = "#eab800";
      ctx.lineJoin = "round";
      ctx.beginPath();
      for (var k = 0; k <= samples; k++) {
        var aStop = minStop + (k / samples) * stopsSpan;
        var aLin = 0.18 * Math.pow(2, aStop);
        var aCode = encodeCurve(selected, aLin);
        var ax = xOf(aStop);
        var ay = yOf(aCode);
        if (k === 0) ctx.moveTo(ax, ay);
        else ctx.lineTo(ax, ay);
      }
      ctx.stroke();

      // 18% middle grey marker dot + horizontal guide
      var midCode = encodeCurve(selected, 0.18);
      var midX = xOf(0);
      var midY = yOf(midCode);
      var mid10 = Math.round(midCode * 1023);

      ctx.save();
      ctx.lineWidth = 1;
      ctx.setLineDash([2, 3]);
      ctx.strokeStyle = "rgba(234, 184, 0, 0.45)";
      ctx.beginPath();
      ctx.moveTo(padL, midY);
      ctx.lineTo(midX, midY);
      ctx.stroke();
      ctx.restore();

      ctx.fillStyle = "#090b0d";
      ctx.beginPath();
      ctx.arc(midX, midY, 6, 0, Math.PI * 2);
      ctx.fill();

      ctx.fillStyle = "#eab800";
      ctx.beginPath();
      ctx.arc(midX, midY, 4, 0, Math.PI * 2);
      ctx.fill();

      // Code label next to middle grey marker (or active pointer crosshair)
      if (hoverStop === null) {
        ctx.fillStyle = "#edf0f3";
        ctx.textAlign = "left";
        ctx.textBaseline = "middle";
        ctx.font = '500 11px "IBM Plex Mono", ui-monospace, monospace';
        ctx.fillText(mid10 + " (" + Math.round(midCode * 100) + "%)", midX + 10, midY + 12);
      } else {
        var pLin = 0.18 * Math.pow(2, hoverStop);
        var pCode = encodeCurve(selected, pLin);
        var pRef = encodeFilmic709(pLin);
        var pxCur = xOf(hoverStop);
        var pyCur = yOf(pCode);
        var pyRef = yOf(pRef);

        ctx.strokeStyle = "rgba(237, 240, 243, 0.22)";
        ctx.lineWidth = 1;
        ctx.beginPath();
        ctx.moveTo(Math.round(pxCur) + 0.5, padT);
        ctx.lineTo(Math.round(pxCur) + 0.5, padT + plotH);
        ctx.stroke();

        ctx.fillStyle = "#848c97";
        ctx.beginPath();
        ctx.arc(pxCur, pyRef, 3.2, 0, Math.PI * 2);
        ctx.fill();

        ctx.fillStyle = "#090b0d";
        ctx.beginPath();
        ctx.arc(pxCur, pyCur, 6, 0, Math.PI * 2);
        ctx.fill();

        ctx.fillStyle = "#eab800";
        ctx.beginPath();
        ctx.arc(pxCur, pyCur, 4, 0, Math.PI * 2);
        ctx.fill();

        var pText = (hoverStop > 0 ? "+" : "") + hoverStop.toFixed(1) + " EV: " + Math.round(Math.max(0, Math.min(1, pCode)) * 1023);
        var alignRight = pxCur > padL + plotW - 125;
        ctx.fillStyle = "#edf0f3";
        ctx.textAlign = alignRight ? "right" : "left";
        ctx.textBaseline = "bottom";
        ctx.font = '500 11px "IBM Plex Mono", ui-monospace, monospace';
        ctx.fillText(pText, alignRight ? pxCur - 10 : pxCur + 10, Math.max(padT + 14, pyCur - 8));
      }
    }

    function selectProfile(idx) {
      selected = Math.max(0, Math.min(PROFILES.length - 1, idx));
      var info = PROFILES[selected];
      var midCode = encodeCurve(selected, 0.18);
      var mid10 = Math.round(midCode * 1023);

      buttons.forEach(function (btn, i) {
        btn.setAttribute("aria-pressed", i === selected ? "true" : "false");
      });

      nameEl.textContent = info.name;
      gamutEl.textContent = "Native gamut: " + info.gamut;
      midEl.textContent = mid10 + " / 1023 (" + Math.round(midCode * 100) + "%)";
      whiteEl.textContent = info.white;
      tagEl.textContent = info.tag;

      updateProbeText();
      draw();
    }

    function handlePointer(clientX) {
      var rect = canvas.getBoundingClientRect();
      var x = clientX - rect.left;
      var t = (x - lastPlot.padL) / Math.max(1, lastPlot.plotW);
      if (t < 0 || t > 1) {
        hoverStop = null;
      } else {
        hoverStop = lastPlot.minStop + t * (lastPlot.maxStop - lastPlot.minStop);
      }
      updateProbeText();
      draw();
    }

    canvas.addEventListener("pointermove", function (event) {
      handlePointer(event.clientX);
    });
    canvas.addEventListener("pointerleave", function () {
      hoverStop = null;
      updateProbeText();
      draw();
    });

    buttons.forEach(function (btn) {
      btn.addEventListener("click", function () {
        selectProfile(parseInt(btn.getAttribute("data-curve"), 10) || 0);
      });
    });

    if (document.fonts && document.fonts.ready) {
      document.fonts.ready.then(draw);
    }

    if ("ResizeObserver" in window) {
      var ro = new ResizeObserver(draw);
      ro.observe(canvas);
    } else {
      window.addEventListener("resize", draw);
    }

    selectProfile(0);
  }

  // ---------- 5. Screenshot viewer & native <dialog> lightbox ----------

  function initGalleryViewer() {
    var viewer = document.getElementById("viewer");
    var image = document.getElementById("viewer-image");
    var title = document.getElementById("viewer-title");
    var text = document.getElementById("viewer-text");
    var counter = document.getElementById("viewer-counter");
    var prevBtn = document.getElementById("viewer-prev");
    var nextBtn = document.getElementById("viewer-next");
    var expandBtn = document.getElementById("viewer-expand");
    var thumbs = Array.prototype.slice.call(document.querySelectorAll("#thumbs button"));

    var lightbox = document.getElementById("lightbox");
    var lbImg = document.getElementById("lightbox-image");
    var lbTitle = document.getElementById("lightbox-title");
    var lbCounter = document.getElementById("lightbox-counter");
    var lbText = document.getElementById("lightbox-text");
    var lbPrev = document.getElementById("lightbox-prev");
    var lbNext = document.getElementById("lightbox-next");
    var lbClose = document.getElementById("lightbox-close");

    if (!viewer || !image || thumbs.length === 0) return;

    var current = 0;
    var swapTimer = null;

    // Preload images for instant switching.
    thumbs.forEach(function (thumb) {
      var preload = new Image();
      preload.src = thumb.getAttribute("data-src");
    });

    function syncLightbox(thumb) {
      if (!lightbox || !lbImg) return;
      lbImg.src = thumb.getAttribute("data-src");
      lbImg.alt = thumb.getAttribute("data-alt") || "";
      lbTitle.textContent = thumb.getAttribute("data-title") || "";
      lbText.textContent = thumb.getAttribute("data-text") || "";
      lbCounter.textContent = (current + 1) + " of " + thumbs.length;
    }

    // instant = true for keyboard-initiated switches (no perceived lag).
    function show(index, scrollThumb, instant) {
      current = (index + thumbs.length) % thumbs.length;
      var thumb = thumbs[current];

      thumbs.forEach(function (btn, i) {
        btn.setAttribute("aria-pressed", i === current ? "true" : "false");
      });

      function apply() {
        image.src = thumb.getAttribute("data-src");
        image.alt = thumb.getAttribute("data-alt") || "";
        title.textContent = thumb.getAttribute("data-title") || "";
        text.textContent = thumb.getAttribute("data-text") || "";
        counter.textContent = (current + 1) + " of " + thumbs.length;
        image.classList.remove("is-swapping");
        syncLightbox(thumb);
      }

      if (swapTimer) {
        window.clearTimeout(swapTimer);
        swapTimer = null;
      }

      if (reduceMotion || instant) {
        apply();
      } else {
        image.classList.add("is-swapping");
        swapTimer = window.setTimeout(apply, 90);
      }

      if (scrollThumb && thumb.scrollIntoView) {
        thumb.scrollIntoView({
          block: "nearest",
          inline: "center",
          behavior: reduceMotion || instant ? "auto" : "smooth"
        });
      }
    }

    thumbs.forEach(function (thumb, idx) {
      thumb.addEventListener("click", function () {
        show(idx, false, false);
      });
    });

    if (prevBtn) {
      prevBtn.addEventListener("click", function () {
        show(current - 1, true, false);
      });
    }

    if (nextBtn) {
      nextBtn.addEventListener("click", function () {
        show(current + 1, true, false);
      });
    }

    function openLightbox() {
      if (!lightbox || !lightbox.showModal) return;
      syncLightbox(thumbs[current]);
      lightbox.showModal();
    }

    if (expandBtn) expandBtn.addEventListener("click", openLightbox);
    image.addEventListener("click", openLightbox);

    if (lbClose) lbClose.addEventListener("click", function () { lightbox.close(); });
    if (lbPrev) lbPrev.addEventListener("click", function () { show(current - 1, true, true); });
    if (lbNext) lbNext.addEventListener("click", function () { show(current + 1, true, true); });

    if (lightbox) {
      lightbox.addEventListener("click", function (event) {
        if (event.target === lightbox) lightbox.close();
      });
      lightbox.addEventListener("keydown", function (event) {
        if (event.key === "ArrowLeft") {
          event.preventDefault();
          show(current - 1, true, true);
        } else if (event.key === "ArrowRight") {
          event.preventDefault();
          show(current + 1, true, true);
        }
      });
    }

    viewer.addEventListener("keydown", function (event) {
      if (event.target !== viewer) return;
      if (event.key === "ArrowLeft") {
        event.preventDefault();
        show(current - 1, true, true);
      } else if (event.key === "ArrowRight") {
        event.preventDefault();
        show(current + 1, true, true);
      } else if (event.key === "Enter" || event.key === " ") {
        event.preventDefault();
        openLightbox();
      }
    });
  }

  // ---------- 6. Bitrate & storage estimator (exact Settings.size formula) ----------

  function initEstimator() {
    var resSel = document.getElementById("calc-res");
    var aspectSel = document.getElementById("calc-aspect");
    var fpsSel = document.getElementById("calc-fps");
    var bppSel = document.getElementById("calc-bpp");
    var audioSel = document.getElementById("calc-audio");
    var noteEl = document.getElementById("calc-note");
    var dimsOut = document.getElementById("out-dims");
    var mbpsOut = document.getElementById("out-mbps");
    var tenOut = document.getElementById("out-10m");
    var hourOut = document.getElementById("out-60m");

    if (!resSel || !aspectSel || !fpsSel || !bppSel || !audioSel) return;

    var RES_W = [3840, 2704, 1920, 1280];
    var RES_H = [2160, 1520, 1080, 720];

    function calcSize(resIdx, aspectIdx) {
      var w = RES_W[resIdx];
      var h = RES_H[resIdx];
      switch (aspectIdx) {
        case 1: w = Math.round((h * 256) / 135); break; // 17:9 DCI
        case 2: h = Math.round(w / 2); break;           // 2:1
        case 3: h = Math.round(w / 2.39); break;        // 2.39:1
        case 4: w = Math.round((h * 4) / 3); break;     // 4:3
        case 5: w = h; break;                           // 1:1
        default: break;
      }
      return [w & ~7, h & ~1];
    }

    function formatSize(bytes) {
      var gb = bytes / 1e9;
      if (gb >= 10) return gb.toFixed(1) + " GB";
      if (gb >= 1) return gb.toFixed(2) + " GB";
      return Math.round(bytes / 1e6) + " MB";
    }

    function update(changedControl) {
      var resIdx = parseInt(resSel.value, 10);
      var aspectIdx = parseInt(aspectSel.value, 10);
      var fps = parseInt(fpsSel.value, 10);
      var bpp = parseFloat(bppSel.value);
      var audioKbps = parseInt(audioSel.value, 10);
      var note = "";

      // Mirror DeviceSetup.java line 540: 60 fps is restricted to 1080p-class width <= 1920.
      var sz = calcSize(resIdx, aspectIdx);
      if (fps >= 60 && sz[0] > 1920) {
        if (changedControl === "fps") {
          resIdx = 2; // drop to 1080p
          resSel.value = "2";
          sz = calcSize(resIdx, aspectIdx);
          if (sz[0] > 1920) {
            // 1080p 17:9 DCI is 2048px wide -> drop to 720p
            resIdx = 3;
            resSel.value = "3";
            sz = calcSize(resIdx, aspectIdx);
          }
          note = "Adjusted resolution to keep width within the 1920 px cap for 60 fps (per DeviceSetup.java).";
        } else {
          fps = 30;
          fpsSel.value = "30";
          note = "60 fps is limited to 1080p-class modes (width 1920 px or below); switched to 30 fps.";
        }
      }

      if (note) {
        noteEl.textContent = note;
        noteEl.hidden = false;
      } else {
        noteEl.hidden = true;
      }

      var videoBps = bpp * sz[0] * sz[1] * fps;
      var totalBytesPerSec = (videoBps + audioKbps * 1000) / 8;

      dimsOut.textContent = sz[0] + " \u00d7 " + sz[1] + " px";
      mbpsOut.textContent = (videoBps / 1e6).toFixed(1) + " Mbps";
      tenOut.textContent = formatSize(totalBytesPerSec * 600);
      hourOut.textContent = formatSize(totalBytesPerSec * 3600);
    }

    resSel.addEventListener("change", function () { update("res"); });
    aspectSel.addEventListener("change", function () { update("aspect"); });
    fpsSel.addEventListener("change", function () { update("fps"); });
    bppSel.addEventListener("change", function () { update("bpp"); });
    audioSel.addEventListener("change", function () { update("audio"); });

    update("init");
  }

  // ---------- 7. Copy Gradle command button ----------

  function initCopyButton() {
    var btn = document.getElementById("copy-gradle");
    var label = document.getElementById("copy-gradle-label");
    if (!btn || !label) return;

    var timer = null;

    function markCopied() {
      btn.classList.add("is-copied");
      label.textContent = "Copied";
      if (timer) window.clearTimeout(timer);
      timer = window.setTimeout(function () {
        btn.classList.remove("is-copied");
        label.textContent = "Copy";
      }, 1800);
    }

    btn.addEventListener("click", function () {
      var text = btn.getAttribute("data-copy") || "";
      if (navigator.clipboard && navigator.clipboard.writeText) {
        navigator.clipboard.writeText(text).then(markCopied, function () {
          fallbackCopy(text, markCopied);
        });
      } else {
        fallbackCopy(text, markCopied);
      }
    });

    function fallbackCopy(text, done) {
      var ta = document.createElement("textarea");
      ta.value = text;
      ta.setAttribute("readonly", "");
      ta.style.position = "fixed";
      ta.style.opacity = "0";
      document.body.appendChild(ta);
      ta.select();
      try {
        document.execCommand("copy");
        done();
      } catch (e) {
        // Ignore clipboard denial on restricted origins.
      }
      document.body.removeChild(ta);
    }
  }

  initObservers();
  initMobileNav();
  initLogToggle();
  initCurveExplorer();
  initGalleryViewer();
  initEstimator();
  initCopyButton();
})();
