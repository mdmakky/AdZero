// Progressive enhancement only: every section is readable without this file.
const $ = (s, el = document) => el.querySelector(s);
const calm = matchMedia("(prefers-reduced-motion: reduce)").matches;

// Hero: the same sequence as the app. Off is a plain zero, starting orbits, on strikes the slash.
const hero = $(".hero");
if (hero) {
  const tap = $(".tap", hero);
  let timer;
  const set = (on, wait = 900) => {
    clearTimeout(timer);
    tap.setAttribute("aria-checked", on);
    hero.dataset.state = on ? "starting" : "off";
    if (on) timer = setTimeout(() => { hero.dataset.state = "on"; }, calm ? 0 : wait);
  };
  tap.addEventListener("click", () => set(tap.getAttribute("aria-checked") !== "true"));
  if (calm) $(".ring", hero).pauseAnimations();
  if (!calm && scrollY < 200) set(true, 1000);
}

// How it works
const flow = $(".flow");
if (flow) {
  const text = {
    block: "Blocked by a list. The lookup stops on the phone and the ad server is never contacted.",
    pass: "Not on a list. The name is looked up over an encrypted connection, and the site loads as usual.",
  };
  flow.addEventListener("click", (e) => {
    const pick = e.target.closest("[data-pick]")?.dataset.pick;
    if (!pick) return;
    flow.dataset.v = pick;
    for (const b of flow.querySelectorAll("[data-pick]")) b.setAttribute("aria-pressed", b.dataset.pick === pick);
    $(".flow-out", flow).textContent = text[pick];
  });
}

// Screens
const reel = $(".reel");
for (const b of document.querySelectorAll("[data-dir]")) {
  b.addEventListener("click", () => reel.scrollBy({ left: b.dataset.dir * reel.clientWidth * 0.6, behavior: calm ? "auto" : "smooth" }));
}

// Mobile menu closes after a choice or on Escape
const menu = $(".menu");
menu?.addEventListener("click", (e) => { if (e.target.closest("a")) menu.open = false; });
addEventListener("keydown", (e) => { if (e.key === "Escape" && menu?.open) { menu.open = false; $("summary", menu).focus(); } });
