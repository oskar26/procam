// Screenshot viewer: swap the main image from the thumbnail buttons.
// No framework, no dependencies — the first screenshot works without JS.

(function () {
  "use strict";

  var viewer = document.getElementById("viewer");
  var image = document.getElementById("viewer-image");
  var title = document.getElementById("viewer-title");
  var text = document.getElementById("viewer-text");
  var counter = document.getElementById("viewer-counter");
  var prevButton = document.getElementById("viewer-prev");
  var nextButton = document.getElementById("viewer-next");
  var thumbs = Array.prototype.slice.call(
    document.querySelectorAll("#thumbs button")
  );

  if (!viewer || !image || thumbs.length === 0) return;

  var current = 0;
  var reduceMotion = Boolean(
    window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches
  );

  // Preload the rest so switching feels instant.
  thumbs.forEach(function (thumb) {
    var preloaded = new Image();
    preloaded.src = thumb.getAttribute("data-src");
  });

  function pad(number) {
    return (number < 10 ? "0" : "") + number;
  }

  function show(index, focusThumb) {
    current = (index + thumbs.length) % thumbs.length;
    var thumb = thumbs[current];

    thumbs.forEach(function (item, i) {
      item.setAttribute("aria-pressed", i === current ? "true" : "false");
    });

    function apply() {
      image.src = thumb.getAttribute("data-src");
      image.alt = thumb.getAttribute("data-alt") || "";
      title.textContent = thumb.getAttribute("data-title") || "";
      text.textContent = thumb.getAttribute("data-text") || "";
      counter.textContent = pad(current + 1) + " / " + pad(thumbs.length);
      image.classList.remove("is-changing");
    }

    if (reduceMotion) {
      apply();
    } else {
      image.classList.add("is-changing");
      window.setTimeout(apply, 120);
    }

    if (focusThumb && thumb.scrollIntoView) {
      thumb.scrollIntoView({ block: "nearest", inline: "center", behavior: reduceMotion ? "auto" : "smooth" });
    }
  }

  thumbs.forEach(function (thumb, index) {
    thumb.addEventListener("click", function () {
      show(index, false);
    });
  });

  prevButton.addEventListener("click", function () {
    show(current - 1, true);
  });

  nextButton.addEventListener("click", function () {
    show(current + 1, true);
  });

  viewer.addEventListener("keydown", function (event) {
    if (event.target !== viewer) return;
    if (event.key === "ArrowLeft") {
      event.preventDefault();
      show(current - 1, true);
    } else if (event.key === "ArrowRight") {
      event.preventDefault();
      show(current + 1, true);
    }
  });
})();
