/* ============================================================
   Primer: the guided tour, hosted by Leo the lion.
   Runs on every page load and again whenever someone asks.
   ============================================================ */

(() => {
  "use strict";

  const $ = (id) => document.getElementById(id);
  const tour = $("tour");
  const spot = $("tourSpot");
  const card = $("tourCard");
  const lion = $("tourLion");
  const dock = $("mascotDock");
  const shell = $("appShell");
  const still = () => window.matchMedia("(prefers-reduced-motion: reduce)").matches;

  const journey = [
    ["You send a batch", "CSV or JSON, through the form or the REST API."],
    ["The API answers at once", "202 Accepted with a job ID, before processing finishes."],
    ["A worker thread picks it up", "A thread pool parses it with the matching strategy."],
    ["Every record is checked", "Valid rows are counted, bad rows are rejected with a reason."],
    ["Everything is written down", "MySQL keeps the job and its audit trail."],
  ];

  const steps = [
    {
      title: "Hi, I'm Leo",
      body: `<p>DataFlow takes in batches of data in the background and tells you what happened to every record.</p>
             <p>Give me a minute and I'll show you around. Know it already? Skip.</p>`,
    },
    {
      title: "How a job travels",
      wide: true,
      body: `<ol class="journey">${journey.map(([head, text], i) =>
        `<li style="--i:${i}"><b>${i + 1}</b><div><strong>${head}</strong><span>${text}</span></div></li>`).join("")}</ol>`,
    },
    {
      view: "dashboard", target: "#pipelinePanel",
      title: "The pipeline",
      body: "<p>Live counts for each stage: queued, running, then completed or failed. The belts move while work is in flight.</p>",
    },
    {
      view: "dashboard", target: "#quickPanel",
      title: "Try it in one click",
      body: "<p>Send a sample batch. Pick the broken row to watch validation reject a bad price.</p>",
    },
    {
      view: "submit", target: '[data-view="submit"]', nav: true,
      title: "Send your own data",
      body: "<p>Paste CSV or JSON, choose a priority, and read the raw response, rate-limit headers included.</p>",
    },
    {
      view: "jobs", target: '[data-view="jobs"]', nav: true,
      title: "Follow each job",
      body: "<p>Filter by status and click any row for its audit trail. Pending jobs can be cancelled.</p>",
    },
    {
      view: "metrics", target: '[data-view="metrics"]', nav: true,
      title: "Measure it",
      body: "<p>Success rate, throughput, queue depth, JVM memory and jobs over a time range.</p>",
    },
    {
      view: "health", target: '[data-view="health"]', nav: true,
      title: "Check it is alive",
      body: "<p>Spring Actuator reports the app and database. Settings lets you point the console at another backend.</p>",
    },
    {
      view: "dashboard", target: "#themeDial",
      title: "Make it yours",
      body: "<p>Turn the dial for Dark, Light, Signal or Lavender.</p>",
    },
    {
      view: "dashboard", target: "#primerBtn",
      title: "That's the tour",
      body: "<p>I'll wait up here. Press Primer, or click me, whenever you want it again.</p>",
    },
  ];

  let step = 0;
  let opener = null;

  function start() {
    if (!tour.hidden) return;
    opener = document.activeElement;
    step = 0;
    tour.hidden = false;
    shell.inert = true;
    dock.classList.add("is-away");
    show();
  }

  function finish() {
    if (tour.hidden) return;
    const from = lion.getBoundingClientRect();
    tour.hidden = true;
    shell.inert = false;
    $("sidebar").classList.remove("is-open");
    window.DataFlow.setView("dashboard");
    window.scrollTo(0, 0);
    flyHome(from);
    (opener && opener !== document.body ? opener : $("primerBtn")).focus({ preventScroll: true });
  }

  // Leo jumps from the tour card to his spot beside the Primer button.
  function flyHome(from) {
    const arrive = () => {
      dock.classList.remove("is-away");
      // restart the bubble's pop animation
      const bubble = $("bubble");
      bubble.style.animation = "none";
      void bubble.offsetWidth;
      bubble.style.animation = "";
    };
    if (still()) { arrive(); return; }

    const to = $("mascotBtn").getBoundingClientRect();
    const flyer = lion.firstElementChild.cloneNode(true);
    Object.assign(flyer.style, {
      position: "fixed", zIndex: 95, pointerEvents: "none",
      left: `${to.left}px`, top: `${to.top}px`, width: `${to.width}px`, height: `${to.height}px`,
      transformOrigin: "top left",
    });
    document.body.appendChild(flyer);
    const dx = from.left - to.left;
    const dy = from.top - to.top;
    flyer.animate(
      [
        { transform: `translate(${dx}px, ${dy}px) scale(${from.width / to.width})` },
        { transform: `translate(${dx / 2}px, ${Math.min(dy, 0) / 2 + 40}px) rotate(12deg) scale(1.2)`, offset: 0.5 },
        { transform: "none" },
      ],
      { duration: 650, easing: "cubic-bezier(0.77, 0, 0.175, 1)" }
    ).finished.finally(() => { flyer.remove(); if (tour.hidden) arrive(); });
  }

  function show() {
    const s = steps[step];
    if (s.view) window.DataFlow.setView(s.view);
    const narrow = window.matchMedia("(max-width: 880px)").matches;
    $("sidebar").classList.toggle("is-open", Boolean(s.nav && narrow));

    $("tourTitle").textContent = s.title;
    const body = $("tourBody");
    body.innerHTML = s.body;
    body.style.animation = "none";
    void body.offsetWidth;
    body.style.animation = "";

    card.classList.toggle("is-wide", Boolean(s.wide));
    $("tourProgress").textContent = `${step + 1} of ${steps.length}`;
    $("tourBack").hidden = step === 0;
    $("tourNext").textContent = step === 0 ? "Show me" : step === steps.length - 1 ? "Finish" : "Next";
    $("tourSkip").hidden = step === steps.length - 1;

    lion.classList.remove("hop");
    void lion.offsetWidth;
    lion.classList.add("hop");

    const target = s.target && document.querySelector(s.target);
    // menu items are always on screen; scrolling to a sliding drawer shifts the page
    if (!s.nav) target?.scrollIntoView({ block: "nearest", inline: "nearest" });
    // wait for the mobile drawer to finish sliding before measuring it
    place();
    if (s.nav && narrow) setTimeout(place, 280);
    $("tourNext").focus({ preventScroll: true });
  }

  const clamp = (n, min, max) => Math.min(Math.max(n, min), Math.max(min, max));

  // Spotlight the target and put the card where it fits.
  function place() {
    if (tour.hidden) return;
    const s = steps[step];
    const target = s.target && document.querySelector(s.target);
    const width = card.offsetWidth;
    const height = card.offsetHeight;
    const gap = 16;
    const edge = 12;
    const topRoom = 48; // space for Leo's head

    if (!target) {
      spot.classList.add("is-blank");
      Object.assign(spot.style, { top: "50%", left: "50%", width: "0px", height: "0px" });
      Object.assign(card.style, {
        left: `${(innerWidth - width) / 2}px`,
        top: `${clamp((innerHeight - height) / 2, topRoom, innerHeight - height - edge)}px`,
      });
      return;
    }

    const box = target.getBoundingClientRect();
    const pad = 6;
    spot.classList.remove("is-blank");
    Object.assign(spot.style, {
      top: `${box.top - pad}px`, left: `${box.left - pad}px`,
      width: `${box.width + pad * 2}px`, height: `${box.height + pad * 2}px`,
    });

    let top = box.bottom + gap + topRoom;
    let left = box.left;
    if (top + height > innerHeight - edge) {
      if (box.right + gap + width < innerWidth - edge) {        // to the right
        left = box.right + gap;
        top = box.top;
      } else if (box.left - gap - width > edge) {               // to the left
        left = box.left - gap - width;
        top = box.top;
      } else {                                                  // above, else bottom edge
        top = box.top - gap - height;
        if (top < topRoom) top = innerHeight - height - edge;
      }
    }
    card.style.left = `${clamp(left, edge, innerWidth - width - edge)}px`;
    card.style.top = `${clamp(top, topRoom, innerHeight - height - edge)}px`;
  }

  function move(delta) {
    const next = step + delta;
    if (next < 0) return;
    if (next >= steps.length) { finish(); return; }
    step = next;
    show();
  }

  $("tourNext").addEventListener("click", () => move(1));
  $("tourBack").addEventListener("click", () => move(-1));
  $("tourSkip").addEventListener("click", finish);
  $("primerBtn").addEventListener("click", start);
  $("mascotBtn").addEventListener("click", start);
  $("bubble").addEventListener("click", start);
  document.addEventListener("keydown", (e) => {
    if (tour.hidden) return;
    if (e.key === "Escape") finish();
    if (e.key === "ArrowRight") move(1);
    if (e.key === "ArrowLeft") move(-1);
  });
  window.addEventListener("resize", place);
  window.addEventListener("scroll", place, { passive: true });

  start();
})();
