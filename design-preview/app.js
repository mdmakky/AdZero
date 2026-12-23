/* AdZero design prototype. All data below is PROTOTYPE DATA, invented for design review.
   No network access, no storage. Open index.html directly or serve the repo root. */
"use strict";

// ---------- Prototype data ----------
const AVATAR = ["#4d5d92", "#7b4f70", "#3c7a6a", "#8a6a3a", "#5b4f94", "#3b6f90", "#80594a", "#5e7b3e", "#6b5a86"];
const S = {
  arrive: true, // play the connect animation on first load
  tab: "home",
  stacks: { home: [{ id: "home" }], protection: [{ id: "protection" }], apps: [{ id: "apps" }], insights: [{ id: "insights" }] },
  protection: "on", since: "8:02", warn: false,
  firewall: false, profile: "Default",
  dns: { provider: "Cloudflare", proto: "DoH", fallback: "None", status: "ok", latency: 18, custom: "", customState: "idle", customName: "" },
  dnsAdvanced: false, appAdvanced: false, autoHelp: false,
  rulesTab: "lists", rule: "", ruleKind: "Block", ruleErr: "",
  lists: [
    { name: "StevenBlack hosts", cat: "General", names: 91974, on: true, updated: "Dec 18" },
    { name: "HaGeZi Multi Pro", cat: "Ads", names: 239598, on: true, updated: "Dec 23" },
    { name: "HaGeZi Pop-Up Ads", cat: "Ads", names: 72311, on: false, updated: "Dec 22" },
  ],
  threats: [
    { name: "HaGeZi Threat Intelligence (medium)", names: 284743, on: true },
    { name: "Phishing.Database (active)", names: 393120, on: false },
  ],
  presets: [
    { name: "HaGeZi Light", cat: "Ads", names: "~60k" },
    { name: "HaGeZi Multi Normal", cat: "Ads", names: "~197k" },
    { name: "HaGeZi Native Tracker: Samsung", cat: "Trackers", names: "~400" },
  ],
  autoUpdate: true,
  rules: [
    { d: "accounts.example-bank.com", kind: "Allow" },
    { d: "telemetry.vendor-oem.net", kind: "Block" },
    { d: "cdn.shop-example.com", kind: "Allow" },
  ],
  appQuery: "", appFilter: "All",
  apps: [
    { n: "Browser", p: "com.example.browser", rule: null, today: 1840 },
    { n: "Daily News", p: "com.example.news", rule: "Blocked on mobile data", today: 412 },
    { n: "Ludo Star", p: "com.example.ludo", rule: "Blocked everywhere", today: 0 },
    { n: "Messenger Lite", p: "com.example.messenger", rule: null, today: 960 },
    { n: "Music Stream", p: "com.example.music", rule: "Blocked when screen off", today: 233 },
    { n: "Snap Edit", p: "com.example.snapedit", rule: "Blocked everywhere", today: 0 },
    { n: "Wallet", p: "com.example.wallet", rule: null, today: 58 },
    { n: "Weather Now", p: "com.example.weather", rule: "Blocked on mobile data", today: 129 },
    { n: "Android System", p: "android", rule: null, today: 2210, system: true },
  ],
  insights: "privacy", range: "Today", logFilter: "All", diag: "idle",
  profiles: [
    { n: "Default", apps: 4, domains: 1 },
    { n: "Work", apps: 6, domains: 3 },
    { n: "Night", apps: 9, domains: 0 },
  ],
  automation: { "Screen off": null, "Mobile data": null, "Wi-Fi": null, "Metered network": null, "Unmetered network": null },
  theme: "System", logging: true,
  tape: [],
};
const POOL = [
  ["ads.doubleclick.net", "Daily News", "blocked", "HaGeZi Multi Pro", "Ads"],
  ["i.weather-cdn.example", "Weather Now", "allowed"],
  ["app-measurement.com", "Snap Edit", "blocked", "HaGeZi Multi Pro", "Trackers"],
  ["graph.social-example.com", "Messenger Lite", "allowed"],
  ["pixel.adsafeprotected.com", "Browser", "blocked", "StevenBlack hosts", "Ads"],
  ["api.music-example.com", "Music Stream", "allowed"],
  ["sdk.rewarded-ads.example", "Ludo Star", "blocked", "HaGeZi Multi Pro", "Ads"],
  ["connectivitycheck.gstatic.com", "Android System", "allowed"],
  ["login.phish-example.top", "Browser", "blocked", "HaGeZi Threat Intelligence", "Malware"],
  ["telemetry.vendor-oem.net", "Android System", "blocked", "Your rule", "Rule"],
  ["fonts.gstatic.com", "Browser", "allowed"],
  ["tracking.mobile-ads.example", "Weather Now", "blocked", "StevenBlack hosts", "Trackers"],
];
let poolIx = 0, clock = 9 * 60 + 36;
const stamp = () => { clock++; return `${Math.floor(clock / 60)}:${String(clock % 60).padStart(2, "0")}`; };
for (let i = 0; i < 5; i++) S.tape.unshift(entry());
function entry() { const e = POOL[poolIx++ % POOL.length]; return { d: e[0], app: e[1], v: e[2], list: e[3], cat: e[4], t: stamp() }; }
const counts = { blocked: 1284, checked: 18906 };

// ---------- Helpers ----------
const $ = (s, r = document) => r.querySelector(s);
const esc = (s) => String(s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
const fmt = (n) => n.toLocaleString("en-US");
const ic = (id, cls = "") => `<svg class="ic ${cls}" aria-hidden="true"><use href="#i-${id}"/></svg>`;
const avatarColor = (name) => AVATAR[[...name].reduce((a, c) => a + c.charCodeAt(0), 0) % AVATAR.length];
const avatar = (name, size = 36) => `<span class="avatar" style="background:${avatarColor(name)};width:${size}px;height:${size}px;border-radius:${Math.round(size * 0.3)}px;font-size:${Math.round(size * 0.42)}px" aria-hidden="true">${esc(name[0])}</span>`;
const sw = (on, act, label, disabled = false) => `<span class="switch" role="switch" aria-checked="${on}" aria-label="${esc(label)}" ${disabled ? "aria-disabled=true" : ""} data-sw="${act}"></span>`;
const radio = (on) => `<span class="radio" role="radio" aria-checked="${on}"></span>`;

/** One list row. `act` makes it a button. */
function row(o) {
  // A row holding its own button cannot itself be a <button>; it becomes a focusable div.
  const nested = o.act && (o.trail || "").includes("<button");
  const tag = o.act && !nested ? "button" : "div";
  if (nested) { o.cls = `${o.cls || ""} tap`; o.aria = `${o.aria || ""} role="button" tabindex="0"`; }
  const lead = o.avatar ? avatar(o.avatar, o.avSize || 36) : o.icon ? `<span class="lead ${o.leadCls || ""}">${ic(o.icon)}</span>` : o.radio !== undefined ? radio(o.radio) : "";
  const trail = (o.v !== undefined ? `<span class="v">${o.v}</span>` : "") + (o.trail || "") + (o.sw ? o.sw : "") + (o.chev ? `<span class="chev">${ic("chev", "sm")}</span>` : "");
  return `<${tag} class="row ${lead ? "" : "no-ic"} ${o.cls || ""}" ${o.act ? `data-act="${o.act}"` : ""} ${o.aria || ""}>${lead}<span class="body"><span class="t ${o.tCls || ""}">${o.t}</span>${o.d ? `<span class="d ${o.dCls || ""}" style="display:block">${o.d}</span>` : ""}</span>${trail}</${tag}>`;
}
const group = (rows, label, note) => `${label ? `<h2 class="group-label">${label}</h2>` : ""}<div class="group">${rows.join("")}</div>${note ? `<p class="note">${note}</p>` : ""}`;
function bar(title, opts = {}) {
  const back = opts.root ? "" : `<button class="icon-btn" data-act="back" aria-label="Back">${ic("back")}</button>`;
  const wm = opts.mark ? `<svg class="title-wm" aria-hidden="true"><use href="#i-${opts.mark}"/></svg>` : "";
  return `${wm}<header class="appbar ${opts.always ? "always" : ""}">${back}<span class="bar-title">${esc(title)}</span>${opts.actions || ""}</header>${opts.always ? "" : `<h1 class="large-title">${title}${opts.tag || ""}</h1>`}`;
}
const zeroMark = (state) => `<svg class="state-mark ${state} ${state === "on" && S.arrive ? "arrive" : ""}" viewBox="0 0 40 56" aria-hidden="true"><rect class="ring" x="4" y="4" width="32" height="48" rx="16" pathLength="100"/><path class="slash" d="M14.5 36 25.5 20" pathLength="100"/></svg>`;

// ---------- Router ----------
const cur = () => S.stacks[S.tab][S.stacks[S.tab].length - 1];
function go(id, params = {}) { S.stacks[S.tab].push({ id, ...params }); render("fwd"); }
function back() { if (S.stacks[S.tab].length > 1) { S.stacks[S.tab].pop(); render("back"); } else if (S.tab !== "home") { S.tab = "home"; render("fade"); } }
function tab(t) { if (S.tab === t) { if (S.stacks[t].length > 1) { S.stacks[t] = [S.stacks[t][0]]; render("back"); } return; } S.tab = t; render("fade"); }
function jump(t, stack, extra = {}) { S.tab = t; S.stacks[t] = stack; Object.assign(S, extra); render("fade"); }

function render(dir) {
  const vp = $("#viewport"); const old = vp.querySelector(".screen:not(.leave-fwd):not(.leave-back)");
  const el = document.createElement("div"); el.className = "screen"; el.innerHTML = SCREENS[cur().id](cur());
  if (old && dir) { old.classList.add(dir === "back" ? "leave-back" : dir === "fwd" ? "leave-fwd" : "leave-back"); old.style.pointerEvents = "none"; setTimeout(() => old.remove(), 300); } else if (old) old.remove();
  if (dir) el.classList.add(dir === "back" ? "enter-back" : dir === "fwd" ? "enter-fwd" : "enter-fade");
  vp.appendChild(el); el.addEventListener("scroll", onScroll, { passive: true });
  renderNav(); renderRail(); countUp(el); settle();
  setTimeout(() => el.classList.remove("enter-fwd", "enter-back", "enter-fade"), 700);
}
/** Numbers marked data-count roll up from 0 (screen entry, and on connect). */
function countUp(root) {
  if (matchMedia("(prefers-reduced-motion: reduce)").matches) return;
  root.querySelectorAll("[data-count]").forEach((n) => {
    const to = +n.dataset.count, dec = +(n.dataset.dec || 0), t0 = performance.now(), dur = 900;
    const step = (t) => { const k = Math.min(1, (t - t0) / dur), e = 1 - Math.pow(1 - k, 3);
      n.textContent = dec ? (to * e).toFixed(dec) : fmt(Math.round(to * e)); if (k < 1) requestAnimationFrame(step); };
    n.textContent = dec ? (0).toFixed(dec) : "0"; requestAnimationFrame(step);
  });
}
/** The connect animation plays once, then later refreshes draw the settled state. */
function settle() { if (S.arrive) setTimeout(() => { S.arrive = false; }, 50); }
/** Re-render the current screen in place (state change, no transition). */
function refresh() {
  const el = $("#viewport .screen:last-child"); if (!el) return; const y = el.scrollTop; const arrive = S.arrive; el.innerHTML = SCREENS[cur().id](cur()); el.scrollTop = y; onScroll({ target: el }); renderNav(); if (arrive) { countUp(el.querySelector(".ledger") || el); settle(); }
}
function onScroll(e) { const b = e.target.querySelector(".appbar"); if (b) b.classList.toggle("scrolled", e.target.scrollTop > 36); }
function renderNav() {
  const items = [["home", "home", "Home"], ["protection", "shield", "Protection"], ["apps", "apps", "Apps"], ["insights", "insights", "Insights"]];
  const nav = $("#navbar");
  if (!nav.children.length) nav.innerHTML = items.map(([t, i, l]) => `<button data-act="tab:${t}"><span class="pill">${ic(i)}</span>${l}</button>`).join("");
  [...nav.children].forEach((b, k) => { if (S.tab === items[k][0]) b.setAttribute("aria-current", "page"); else b.removeAttribute("aria-current"); });
}

// ---------- Overlays ----------
const CB = {}; let cbId = 0;
const cb = (fn) => { const k = "cb" + cbId++; CB[k] = fn; return k; };
function openSheet(html) { $("#sheet").innerHTML = `<div class="grab"></div>${html}`; $("#sheet").hidden = false; $("#sheet").classList.remove("closing"); $("#scrim").hidden = false; $("#sheet").scrollTop = 0; }
function closeOverlays() {
  const sh = $("#sheet");
  if (!sh.hidden) { sh.classList.add("closing"); setTimeout(() => { sh.hidden = true; sh.classList.remove("closing"); }, 260); }
  $("#dialog").hidden = true; $("#scrim").hidden = true;
}
function dialog(title, body, actions, icon = "", tone = "") {
  const btns = actions.map((a, k) => { const last = k === actions.length - 1; const cls = !last ? "ghost" : (a.kind || "").includes("danger") ? "danger-fill" : "primary"; return `<button class="btn ${cls}" data-act="${a.act}">${a.label}</button>`; }).join("");
  $("#dialog").innerHTML = `${icon ? `<span class="hd-ic ${tone}">${ic(icon)}</span>` : ""}<h3>${title}</h3>${body}<div class="btn-row">${btns}</div>`;
  $("#dialog").hidden = false; $("#scrim").hidden = false;
  setTimeout(() => $("#dialog input")?.focus(), 50);
}
let snackTimer;
function snack(msg, undo) {
  const el = $("#snackbar"); el.innerHTML = `<span>${msg}</span>${undo ? `<button class="btn text" data-act="${cb(() => { undo(); hideSnack(); })}">Undo</button>` : ""}`;
  el.hidden = false; el.style.animation = "none"; void el.offsetWidth; el.style.animation = "";
  clearTimeout(snackTimer); snackTimer = setTimeout(hideSnack, 4200);
}
const hideSnack = () => { $("#snackbar").hidden = true; };

// ---------- Screens ----------
const SCREENS = {};

SCREENS.home = () => {
  const p = S.protection;
  const word = p === "on" ? (S.warn ? "Protected, with a gap" : "Protected") : p === "starting" ? "Starting" : "Not protected";
  const ctx = p === "on"
    ? `Encrypted DNS via ${S.dns.provider} · ${S.lists.filter((l) => l.on).length} lists${S.firewall ? ` · firewall on ${S.apps.filter((a) => a.rule).length} apps` : ""}`
    : p === "starting" ? "Asking Android for the VPN connection…" : "Lookups go to your network's DNS, unfiltered.";
  const tape = p === "off"
    ? `<div class="empty">${ic("shield")}<b>Nothing is being filtered</b>Turn protection on to see each decision here as it happens.</div>`
    : `<div class="group tape" id="tape">${S.tape.map(tapeRow).join("")}</div>`;
  return `
  <div class="home-top">
    <span class="wordmark">AdZero</span>
    <button class="profile-btn" data-act="sheet:profile" aria-label="Profile: ${S.profile}. Change profile">${ic("user", "sm")}${S.profile}${ic("down", "sm")}</button>
    <button class="icon-btn" data-act="go:settings" aria-label="Settings">${ic("settings")}</button>
  </div>
  <section class="state ${p === "on" ? (S.warn ? "warn" : "") : p} ${p === "on" && S.arrive ? "arrive" : ""}" aria-live="polite">
    <svg class="state-bg" viewBox="0 0 40 56" aria-hidden="true"><rect x="4" y="4" width="32" height="48" rx="16" fill="none" stroke="currentColor" stroke-width="3"/><path d="M14.5 36 25.5 20" stroke="currentColor" stroke-width="3" stroke-linecap="round"/></svg>
    ${zeroMark(p)}
    <h1 class="state-word">${word}</h1>
    <p class="state-ctx">${ctx}</p>
  </section>
  ${S.warn && p === "on" ? `<div class="banner">${ic("alert")}<div><b>Private DNS is set in Android</b>Lookups fail while AdZero is on. Set Private DNS to Off or Automatic.<br><button class="btn text" data-act="toast:Opens Android's Private DNS setting">Open Android settings</button></div></div>` : ""}
  <button class="power ${p !== "off" ? "on" : ""}" data-act="power" aria-label="Protection">
    <span class="pt">Protection<span class="pd">${p === "on" ? `On since ${S.since}` : p === "starting" ? "Starting…" : "Off"}</span></span>
    ${sw(p !== "off", "power", "Protection")}
  </button>
  ${p !== "off" ? `<div class="ledger ${S.arrive ? "arrive" : ""}"><div><b class="v" id="nBlocked" data-count="${counts.blocked}">${fmt(counts.blocked)}</b>blocked today</div><div><b id="nChecked" data-count="${counts.checked}">${fmt(counts.checked)}</b>lookups checked</div></div>${dayStrip()}` : ""}
  <div class="tape-head ${p === "off" ? "off" : ""}"><h2><span class="live-dot ${p !== "on" ? "paused" : ""}"></span>Live</h2><button class="btn text" data-act="seeLog">See all</button></div>
  ${tape}
  ${group([
    row({ icon: "layers", t: "App firewall", d: S.firewall ? `Filtering ${S.apps.filter((a) => a.rule).length} apps` : "Off", act: "tab:apps", chev: true }),
    row({ icon: "lock", t: "Encrypted DNS", d: `${S.dns.provider} · ${S.dns.proto}`, act: "jump:dns", chev: true }),
    row({ icon: "list", t: "Blocklists", d: `${S.lists.filter((l) => l.on).length} lists · ${fmt(S.lists.filter((l) => l.on).reduce((a, l) => a + l.names, 0))} names`, act: "jump:rules", chev: true }),
  ], "Controls")}`;
};
// Blocked per hour today (prototype data; the app would count from the activity log). Status bar says 9:41.
const HOURS = [38, 22, 9, 6, 11, 47, 162, 241, 318, 196];
function dayStrip() {
  const max = Math.max(...HOURS);
  const bars = Array.from({ length: 24 }, (_, h) => h < HOURS.length
    ? `<i class="${h === HOURS.length - 1 ? "now" : ""}" style="height:${Math.max(8, Math.round((HOURS[h] / max) * 100))}%"></i>`
    : `<i class="later"></i>`).join("");
  return `<div class="daystrip ${S.arrive ? "arrive" : ""}" role="img" aria-label="Blocked per hour today, busiest at 8 am"><div class="bars24">${bars}</div><div class="axis"><span>12 am</span><span>6</span><span>12 pm</span><span>6</span><span>Now</span></div></div>`;
}
function tapeRow(e, i) {
  return row({ act: `sheet:domain:${i}`, t: `<span class="truncate" style="display:block">${esc(e.d)}</span>`, d: `${esc(e.app)}<span class="time">${e.t}</span>`, trail: `<span class="verdict ${e.v}">${e.v === "blocked" ? "Blocked" : e.v === "allowed" ? "Allowed" : "Failed"}</span>`, cls: "no-ic" });
}

SCREENS.protection = () => `${bar("Protection", { root: true, mark: "shield" })}
  <p class="figure-line"><em data-count="${S.lists.filter((l) => l.on).reduce((a, l) => a + l.names, 0)}">${fmt(S.lists.filter((l) => l.on).reduce((a, l) => a + l.names, 0))}</em> names blocked before they load</p>
  <p class="lede" style="margin-top:8px">What AdZero blocks, and how your lookups leave the phone.</p>
  ${group([
    row({ icon: "lock", leadCls: "violet", t: "DNS protection", d: dnsLine(), act: "go:dns", chev: true, cls: "tall" }),
    row({ icon: "list", leadCls: "violet", t: "Blocklists & rules", d: `${S.lists.filter((l) => l.on).length} lists · ${S.rules.length} rules of your own`, act: "go:rules", chev: true, cls: "tall" }),
  ])}
  ${group([
    row({ icon: "user", t: "Profiles", d: `${S.profile} is active · ${S.profiles.length} profiles`, act: "go:profiles", chev: true }),
    row({ icon: "bolt", t: "Automation", d: autoLine(), act: "go:automation", chev: true }),
    row({ icon: "clock", t: "Schedules", d: "None", act: "toast:Schedules follow the same pattern; not drawn in this prototype", chev: true }),
  ], "When to switch")}
  ${group([
    row({ icon: "alert", t: "Threat protection", d: `${S.threats.filter((t) => t.on).length} of ${S.threats.length} threat lists on`, act: "go:rules", chev: true }),
  ], "Threats", "Threat lists block malware and phishing names. A listing is a signal, not proof.")}`;
const dnsLine = () => `${S.dns.provider} · ${S.dns.proto === "DoH" ? "DNS over HTTPS" : "DNS over TLS"} · ${S.dns.status === "ok" ? "Answering" : "Checking…"}`;
const autoLine = () => { const n = Object.values(S.automation).filter(Boolean).length; return n ? `${n} condition${n > 1 ? "s" : ""} set` : "Off · no conditions"; };

SCREENS.dns = () => {
  const d = S.dns;
  const providers = [["Cloudflare", "cloudflare-dns.com"], ["Quad9", "dns.quad9.net"]];
  if (d.customName) providers.push([d.customName, "Your resolver"]);
  return `${bar("DNS protection")}
  <p class="lede">Every allowed lookup leaves your phone encrypted. The provider can see the names you look up.</p>
  ${group([
    row({ t: `<span class="status-dot ${d.status === "ok" ? "" : "idle"}"></span>${d.status === "ok" ? "Answering" : "Checking…"}`, d: `${d.provider} · ${d.proto === "DoH" ? "DNS over HTTPS" : "DNS over TLS"}${d.status === "ok" ? ` · ${d.latency} ms` : ""}`, trail: d.status === "ok" ? "" : `<span class="spinner"></span>` }),
    row({ t: "Fallback", d: d.fallback === "None" ? "None. If the provider stops answering, lookups fail." : `${d.fallback} takes over if ${d.provider} stops answering.` }),
  ], "Status")}
  ${group(providers.map(([n, h]) => row({ radio: d.provider === n, t: n, d: h, act: `dnsProvider:${n}`, aria: `role="radio" aria-checked="${d.provider === n}"` })), "Provider")}
  <h2 class="group-label">Encryption</h2>
  <div class="seg" role="group" aria-label="Protocol">${["DoH", "DoT"].map((p) => `<button aria-pressed="${d.proto === p}" data-act="dnsProto:${p}">${p === "DoH" ? "HTTPS" : "TLS"}</button>`).join("")}</div>
  <p class="note">Both are encrypted. TLS uses port 853, which some networks block; HTTPS looks like ordinary web traffic.</p>
  <button class="disclose" data-act="toggle:dnsAdvanced" aria-expanded="${S.dnsAdvanced}">Advanced ${ic("down", "sm")}</button>
  ${S.dnsAdvanced ? `<div class="advanced">
    ${group(["None", "Quad9 (TLS)", "Cloudflare (TLS)"].map((f) => row({ radio: d.fallback === f, t: f, act: `dnsFallback:${f}` })), "Fallback", "Used when the main provider stops answering, then for a minute before it is tried again. The fallback also sees your lookups.")}
    <h2 class="group-label">Your own resolver</h2>
    <div class="pad">
      <label class="field ${d.customState === "error" ? "err" : ""}">${ic("globe", "sm")}<input data-bind="custom" value="${esc(d.custom)}" placeholder="https://dns.example/dns-query" aria-label="Resolver address" autocomplete="off" spellcheck="false"></label>
      ${d.customState === "error" ? `<p class="field-help err">The server answered HTTP 405; this is not a DNS-over-HTTPS address.</p>` : d.customState === "format" ? `<p class="field-help err">Enter a full address, like https://dns.example/dns-query</p>` : d.customState === "checking" ? `<p class="field-help" style="display:flex;gap:8px;align-items:center"><span class="spinner"></span>Checking with a real lookup…</p>` : `<p class="field-help">Checked with a real lookup before it is used. Try <b>example.com</b> to see an error.</p>`}
      <div style="margin-top:12px"><button class="btn tonal" data-act="dnsCustom" ${d.customState === "checking" ? "disabled" : ""}>Check and use</button></div>
    </div></div>` : ""}
  <p class="note" style="margin-top:28px">Lookups are only ever sent encrypted. If every resolver fails, lookups fail rather than go out unencrypted.</p>`;
};

SCREENS.rules = () => {
  const total = S.lists.filter((l) => l.on).reduce((a, l) => a + l.names, 0);
  const lists = `
    ${group(S.lists.map((l, i) => row({ t: l.name, d: `${l.cat} · ${fmt(l.names)} names · updated ${l.updated}`, act: `sheet:list:${i}`, sw: sw(l.on, `list:${i}`, l.name), cls: "no-ic" })), "Blocklists", `${fmt(total)} names on. Bigger lists block more, break more and use more memory.`)}
    <div class="pad" style="margin-top:14px"><button class="btn tonal block" data-act="sheet:addList">${ic("plus", "sm")}Add a list</button></div>
    ${group(S.threats.map((t, i) => row({ icon: "alert", t: t.name, d: `Malware and phishing · ${fmt(t.names)} names`, sw: sw(t.on, `threat:${i}`, t.name), act: `swt:threat:${i}` })), "Threat protection")}
    ${group([row({ icon: "clock", t: "Update automatically", d: S.autoUpdate ? "Weekly, on Wi-Fi only" : "Only when you tap Update", sw: sw(S.autoUpdate, "autoUpdate", "Update automatically"), act: "swt:autoUpdate" })], "Updates", "A failed update keeps the old list.")}`;
  const rules = `
    <h2 class="group-label">Add a rule</h2>
    <div class="pad">
      <label class="field ${S.ruleErr ? "err" : ""}">${ic("globe", "sm")}<input data-bind="rule" value="${esc(S.rule)}" placeholder="Domain, like example.com" aria-label="Domain" autocomplete="off" spellcheck="false"></label>
      ${S.ruleErr ? `<p class="field-help err">${S.ruleErr}</p>` : `<p class="field-help">A rule covers the name and its subdomains, and beats every list.</p>`}
      <div style="display:flex;gap:8px;margin-top:12px"><div class="seg inset" style="flex:1" role="group" aria-label="Rule kind">${["Allow", "Block"].map((k) => `<button aria-pressed="${S.ruleKind === k}" data-act="ruleKind:${k}">${k}</button>`).join("")}</div><button class="btn primary" data-act="addRule">Add</button></div>
    </div>
    ${S.rules.length ? group(S.rules.map((r, i) => row({ t: esc(r.d), d: r.kind === "Allow" ? "Allowed everywhere" : "Blocked everywhere", dCls: r.kind === "Block" ? "" : "", trail: `<button class="icon-btn" data-act="delRule:${i}" aria-label="Delete rule for ${esc(r.d)}">${ic("trash", "sm")}</button>`, cls: "no-ic" })), `Your rules · ${S.rules.length}`) : `<div class="empty">${ic("list")}<b>No rules yet</b>Allow a name that a list breaks, or block one no list has.</div>`}`;
  return `${bar("Blocklists & rules")}
  <div class="seg" role="group" aria-label="Section" style="margin-top:8px">${[["lists", "Lists"], ["rules", "Your rules"]].map(([k, l]) => `<button aria-pressed="${S.rulesTab === k}" data-act="rulesTab:${k}">${l}</button>`).join("")}</div>
  ${S.rulesTab === "lists" ? lists : rules}`;
};

SCREENS.apps = () => {
  const q = S.appQuery.toLowerCase();
  const list = S.apps.filter((a) => (!q || a.n.toLowerCase().includes(q)) && (S.appFilter === "All" || (S.appFilter === "Blocked" && a.rule) || (S.appFilter === "Active today" && a.today > 0) || (S.appFilter === "System" && a.system)));
  return `${bar("App firewall", { root: true, mark: "apps", tag: `<span class="tag">Experimental</span>`, actions: `<button class="icon-btn" data-act="sheet:fwAbout" aria-label="What the firewall cannot do">${ic("info")}</button>` })}
  <button class="power ${S.firewall ? "on" : ""}" data-act="firewall" style="margin-top:12px">
    <span class="pt">Firewall<span class="pd">${S.firewall ? "On · rules apply on Wi-Fi and mobile data" : "Off · rules are saved, every app can connect"}</span></span>
    ${sw(S.firewall, "firewall", "Firewall")}
  </button>
  <div class="pad" style="margin-top:20px"><label class="field">${ic("search", "sm")}<input data-bind="appQuery" data-live value="${esc(S.appQuery)}" placeholder="Search apps" aria-label="Search apps"></label></div>
  <div class="chips" style="margin-top:12px">${["All", "Blocked", "Active today", "System"].map((c) => `<button class="chip" aria-pressed="${S.appFilter === c}" data-act="appFilter:${c}">${c}</button>`).join("")}</div>
  ${list.length ? `<div class="group" style="margin-top:16px" id="appList">${list.map((a) => appRow(a)).join("")}</div>` : `<div class="empty">${ic("search")}<b>No apps match</b><button class="btn text" data-act="clearApps">Clear search</button></div>`}
  <p class="note">${S.firewall ? "" : "Rules show what will apply when the firewall is on. "}Tap an app to choose where it may connect.</p>`;
};
const appRow = (a) => row({ avatar: a.n, t: esc(a.n), d: a.rule ? `<span style="color:var(--violet-text)">${a.rule}</span>` : "Allowed", v: a.today ? `${fmt(a.today)}` : "", act: `go:app:${S.apps.indexOf(a)}`, chev: true, aria: `aria-label="${esc(a.n)}, ${a.rule || "Allowed"}"` });

SCREENS.app = (r) => {
  const a = S.apps[r.ix];
  const rule = a.rule || "";
  const wifi = !rule.includes("everywhere");
  const mobile = !rule.includes("everywhere") && !rule.includes("mobile");
  const screenOff = !rule.includes("screen off") && !rule.includes("everywhere");
  return `${bar(a.n, { always: true })}
  <div style="display:flex;gap:16px;align-items:center;padding:8px 24px 4px">${avatar(a.n, 56)}<div><h1 class="large-title" style="margin:0;font-size:28px;line-height:34px">${esc(a.n)}</h1><div class="note" style="margin:2px 0 0">${esc(a.p)}</div></div></div>
  ${group([
    row({ icon: "wifi", t: "Wi-Fi and other networks", sw: sw(wifi, `net:${r.ix}:wifi`, "Wi-Fi"), act: `swt:net:${r.ix}:wifi` }),
    row({ icon: "cell", t: "Mobile data", sw: sw(mobile, `net:${r.ix}:mobile`, "Mobile data"), act: `swt:net:${r.ix}:mobile` }),
    row({ icon: "moon", t: "When the screen is off", sw: sw(screenOff, `net:${r.ix}:screen`, "Screen off"), act: `swt:net:${r.ix}:screen` }),
  ], "Can connect", S.firewall ? "Applies to new and open connections." : "The firewall is off, so these apply once you turn it on.")}
  ${a.rule ? `<div class="pad" style="margin-top:8px"><button class="btn text" data-act="resetApp:${r.ix}">Use the default for apps without a rule</button></div>` : ""}
  <button class="disclose" data-act="toggle:appAdvanced" aria-expanded="${S.appAdvanced}">Today's details ${ic("down", "sm")}</button>
  ${S.appAdvanced ? `<div class="ledger" style="margin-top:12px"><div><b data-count="${a.today}">${fmt(a.today)}</b>lookups</div><div><b class="v" data-count="${Math.round(a.today * 0.21)}">${fmt(Math.round(a.today * 0.21))}</b>blocked</div><div><b>${(a.today / 410).toFixed(1)} MB</b>data</div></div>
    ${a.today ? group([
      row({ t: "api.example-service.com:443", d: "TCP · Wi-Fi · Allowed · 9:38" }),
      row({ t: "ads.doubleclick.net", d: "DNS · Blocked by HaGeZi Multi Pro · 9:37", dCls: "" }),
      row({ t: "203.0.113.24:443", d: "TCP · Mobile data · Blocked by firewall · 9:12" }),
    ].map((h) => h.replace('class="row ', 'class="row no-ic ')), "Recent connections") : `<div class="empty">No connections today.</div>`}` : ""}`;
};

SCREENS.insights = () => {
  const seg = `<div class="seg" role="group" aria-label="Insight" style="margin-top:8px">${[["privacy", "Privacy"], ["network", "Network"], ["log", "Log"]].map(([k, l]) => `<button aria-pressed="${S.insights === k}" data-act="insights:${k}">${l}</button>`).join("")}</div>`;
  const range = `<div class="chips" style="margin-top:16px">${["Today", "7 days", "30 days"].map((c) => `<button class="chip" aria-pressed="${S.range === c}" data-act="range:${c}">${c}</button>`).join("")}</div>`;
  const k = { Today: 1, "7 days": 6.4, "30 days": 25 }[S.range];
  let body = "";
  if (S.insights === "privacy") {
    const cats = [["Ads", 54, "var(--violet)"], ["Trackers", 31, "var(--violet-text)"], ["Malware", 3, "var(--bad)"], ["Your rules", 12, "color-mix(in srgb, var(--violet) 45%, var(--s3))"]];
    body = `${range}
    <p class="figure-line" style="margin-top:22px"><em data-count="${Math.round(counts.blocked * k)}">${fmt(Math.round(counts.blocked * k))}</em> of ${fmt(Math.round(counts.checked * k))} lookups blocked</p>
    <div class="split" role="img" aria-label="Blocked by category: ${cats.map((c) => `${c[0]} ${c[1]}%`).join(", ")}">${cats.map((c) => `<span style="width:${c[1]}%;background:${c[2]}"></span>`).join("")}</div>
    <div class="legend">${cats.map((c) => `<span><i style="background:${c[2]}"></i>${c[0]} ${c[1]}%</span>`).join("")}</div>
    ${group([["app-measurement.com", 7, 412], ["ads.doubleclick.net", 9, 388], ["pixel.adsafeprotected.com", 4, 201]].map(([d, apps, n]) => row({ t: d, d: `${apps} apps · Trackers`, v: fmt(Math.round(n * k)), act: "sheet:domain:x:" + d, cls: "no-ic" })), "Most blocked")}
    ${group(S.apps.filter((a) => a.today).slice(0, 4).map((a) => row({ avatar: a.n, t: a.n, d: `${fmt(Math.round(a.today * 0.21 * k))} blocked of ${fmt(Math.round(a.today * k))}<div class="meter"><b style="width:${Math.min(100, a.today / 22)}%"></b></div>`, act: `jumpApp:${S.apps.indexOf(a)}`, chev: true })), "Apps that reach trackers most")}
    ${group([row({ icon: "check", t: "Privacy checks", d: "2 things to fix", v: `<span class="score">72</span><span style="color:var(--text-3)"> / 100</span>`, act: "sheet:checks", chev: true })], "Checks", "Counts are at least these numbers: Android answers repeated lookups from its own cache.")}`;
  } else if (S.insights === "network") {
    const days = [62, 48, 71, 55, 90, 66, 40];
    body = `${range}
    <p class="figure-line" style="margin-top:22px"><em><span data-count="${(1.4 * k).toFixed(1)}" data-dec="1">${(1.4 * k).toFixed(1)}</span> GB</em> used, ${fmt(Math.round(212 * k))} MB of it in the background</p>
    <div class="bars" role="img" aria-label="Data per day for the last 7 days">${days.map((v, i) => `<span style="height:${v}%"><b style="height:${i === 6 ? 100 : 0}%"></b></span>`).join("")}</div>
    <div class="bars-x">${["Th", "Fr", "Sa", "Su", "Mo", "Tu", "Today"].map((d) => `<span>${d}</span>`).join("")}</div>
    ${group([
      row({ icon: "pulse", t: "Live connections", d: S.firewall ? "23 open now" : "Shown while the firewall is on", act: S.firewall ? "sheet:conns" : "toast:Turn the firewall on to see live connections", chev: true }),
      row({ icon: "shield", t: "Blocked connections", v: fmt(Math.round(312 * k)) }),
      row({ icon: "list", t: "Blocked lookups", v: fmt(Math.round(counts.blocked * k)) }),
    ], "Traffic")}
    ${group(S.apps.filter((a) => a.today).slice(0, 4).map((a) => row({ avatar: a.n, t: a.n, d: `<div class="meter"><b style="width:${Math.min(100, a.today / 22)}%;background:var(--violet)"></b></div>`, v: `${(a.today / 410 * k).toFixed(1)} MB`, act: `jumpApp:${S.apps.indexOf(a)}`, chev: true })), "Most data")}
    <h2 class="group-label">Diagnostics</h2>
    ${S.diag === "idle" ? `<div class="group">${row({ icon: "play", leadCls: "violet", t: "Run network diagnostics", d: "Checks only look. They never change a setting.", act: "diag" })}</div>`
      : S.diag === "running" ? `<div class="group">${["Internet connection", "DNS resolution", "Encrypted DNS", "AdZero VPN"].map((t) => row({ t, trail: `<span class="spinner"></span>`, cls: "no-ic" })).join("")}</div>`
      : group([["Internet connection", "Connected", "ok"], ["DNS resolution", "Names resolve", "ok"], ["Encrypted DNS", "Lookups leave encrypted", "ok"], ["AdZero VPN", "Running", "ok"], ["IPv6", "This network has no IPv6", "warn"]].map(([t, d, s]) => row({ t, d, dCls: s === "warn" ? "warn" : "", icon: s === "ok" ? "check" : "alert", leadCls: s === "ok" ? "violet" : "" })), "", `Checked at 9:41. <button class="btn text" style="min-height:32px;padding:0 6px" data-act="diag">Run again</button>`)}`;
  } else {
    const rows = S.tape.concat(S.tape.map((e) => ({ ...e }))).filter((e) => S.logFilter === "All" || e.v === "blocked");
    body = `<div class="chips" style="margin-top:16px">${["All", "Blocked"].map((c) => `<button class="chip" aria-pressed="${S.logFilter === c}" data-act="logFilter:${c}">${c}</button>`).join("")}</div>
    ${S.logging ? (rows.length ? `<div class="group" style="margin-top:16px">${rows.map((e, i) => tapeRow(e, i % S.tape.length)).join("")}</div><p class="note">Kept on this phone for up to 7 days. Nothing is sent anywhere.</p>` : `<div class="empty"><b>No lookups logged yet</b></div>`)
      : `<div class="empty">${ic("archive")}<b>Activity history is off</b>Turn it on in Settings to see each lookup here.<br><button class="btn text" data-act="go:settings">Open Settings</button></div>`}`;
  }
  return `${bar("Insights", { root: true, mark: "insights", actions: S.insights === "log" ? `<button class="btn text" data-act="clearLog">Clear</button>` : "" })}${seg}${body}`;
};

SCREENS.profiles = () => `${bar("Profiles")}
  <p class="lede">A profile holds app rules, the default for apps without a rule, and domain rules. Lists, DNS and logging apply to every profile.</p>
  ${group(S.profiles.map((p) => row({ radio: S.profile === p.n, t: p.n, d: `${p.apps} app rules · ${p.domains} domain rule${p.domains === 1 ? "" : "s"}`, act: `profile:${p.n}`, trail: `<button class="icon-btn" data-act="sheet:editProfile:${p.n}" aria-label="Edit ${p.n}">${ic("chev", "sm")}</button>` })), "Profiles")}
  <div class="pad" style="margin-top:14px"><button class="btn tonal block" data-act="newProfile">${ic("plus", "sm")}New profile</button></div>
  ${group([
    row({ icon: "bolt", t: "Automation", d: autoLine(), act: "go:automation", chev: true }),
    row({ icon: "clock", t: "Schedules", d: "None", act: "toast:Schedules are not drawn in this prototype", chev: true }),
  ], "Switch on their own")}`;

SCREENS.automation = () => {
  const set = Object.entries(S.automation).filter(([, v]) => v);
  const now = set.length ? (S.automation["Wi-Fi"] ? `Now: screen on · Wi-Fi. Using ${S.automation["Wi-Fi"]}.` : "Now: screen on · Wi-Fi. No condition applies.") : "No condition is set, so none is being watched.";
  const icons = { "Screen off": "moon", "Mobile data": "cell", "Wi-Fi": "wifi", "Metered network": "swap", "Unmetered network": "globe" };
  return `${bar("Automation")}
  <p class="lede">Switch profiles on their own when the screen turns off, or when the network changes.</p>
  ${group([row({ icon: "bolt", leadCls: set.length ? "violet" : "", t: now, tCls: "" })], "Right now")}
  ${group(Object.keys(S.automation).map((c) => row({ icon: icons[c], t: c, v: S.automation[c] ? `${S.automation[c]}${c === "Wi-Fi" ? '<span class="tag violet">Applies now</span>' : ""}` : "Off", act: `sheet:auto:${c}`, chev: true })), "Conditions", "When several hold, the first in this list wins. A profile you pick by hand holds until a condition changes.")}
  <button class="disclose" data-act="toggle:autoHelp" aria-expanded="${S.autoHelp}">How automation works ${ic("down", "sm")}</button>
  ${S.autoHelp ? `<p class="note">Rules work only while protection is on: Android tells AdZero about the screen and the network only while its VPN runs. Metered is what Android reports; some hotspots count as metered. A change waits about a second, so a brief switch does not flip profiles.</p>` : ""}`;
};

SCREENS.settings = () => `${bar("Settings")}
  <h2 class="group-label">Appearance</h2>
  <div class="themes" role="radiogroup" aria-label="Theme">${["System", "Dark", "Light"].map((t) => `<button class="theme-tile ${S.theme === t ? "on" : ""}" role="radio" aria-checked="${S.theme === t}" data-act="theme:${t}"><span class="tp ${t.toLowerCase()}"><i></i><i></i><i class="a"></i></span><span class="tl">${t}</span></button>`).join("")}</div>
  ${group([row({ icon: "archive", leadCls: "tile", t: "Keep activity history", d: "Domains, verdicts and times stay on this phone for up to 7 days.", sw: sw(S.logging, "logging", "Keep activity history"), act: "swt:logging" })], "Privacy")}
  ${group([
    row({ icon: "shield", leadCls: "tile", t: "Protection tile", d: "Turn protection on and off from Quick Settings", act: "tile:protection", trail: `<span class="pill-btn">Add</span>` }),
    row({ icon: "layers", leadCls: "tile", t: "Firewall tile", act: "tile:firewall", trail: `<span class="pill-btn">Add</span>` }),
    row({ icon: "user", leadCls: "tile", t: "Profile tile", act: "tile:profile", trail: `<span class="pill-btn">Add</span>` }),
  ], "Quick Settings", "Android asks before it adds a tile.")}
  ${group([
    row({ icon: "archive", leadCls: "tile", t: "Export settings", d: "Rules, lists, profiles and automation. Never history.", act: "export", chev: true }),
    row({ icon: "swap", leadCls: "tile", t: "Restore from a file", act: "sheet:restore", chev: true }),
  ], "Backup")}
  ${group([row({ icon: "globe", leadCls: "tile", t: "Source code and licences", act: "toast:Opens the licence list", chev: true })], "About")}
  <div class="brand-foot">${zeroMark("on").replace('class="state-mark on ', 'class="state-mark on foot ')}<b>AdZero</b><span>Version 0.8.0</span><span>Your Phone. Your Rules.<br>No account, no cloud, no analytics.</span></div>`;

// ---------- Sheets ----------
/** Sheet header: icon tile, title, one line under it. tone: "" (accent) | "bad" | "warn" | "plain" */
const head = (icon, title, sub, tone = "") => `<div class="sheet-head">${icon ? `<span class="hd-ic ${tone}">${ic(icon)}</span>` : ""}<div class="hd-tx"><h3>${title}</h3>${sub ? `<p class="sub">${sub}</p>` : ""}</div></div>`;
const PROFILE_IC = { Default: "shield", Work: "layers", Night: "moon" };
const SHEETS = {
  profile: () => `${head("user", "Profile", "Switching takes effect at once. Automation can change it again when a condition changes.")}
    <div class="pick" role="radiogroup" aria-label="Profile">${S.profiles.map((p) => { const on = S.profile === p.n; return `<button class="pick-row ${on ? "on" : ""}" role="radio" aria-checked="${on}" data-act="profile:${p.n}"><span class="pick-ic">${ic(PROFILE_IC[p.n] || "user")}</span><span class="body"><span class="t">${esc(p.n)}</span><span class="d">${p.apps} app rule${p.apps === 1 ? "" : "s"} · ${p.domains || 0} domain rule${p.domains === 1 ? "" : "s"}</span></span><span class="pick-check">${ic("check", "sm")}</span></button>`; }).join("")}</div>
    <div class="actions"><button class="btn text" data-act="manageProfiles">${ic("settings", "sm")}Manage profiles</button></div>`,
  domain: (i, name) => {
    const e = name ? { d: name, app: "7 apps", v: "blocked", list: "HaGeZi Multi Pro", cat: "Trackers", t: "today" } : S.tape[+i];
    const blocked = e.v === "blocked";
    return `${head(blocked ? "shield" : "globe", esc(e.d), `<span class="vpill ${blocked ? "blocked" : ""}">${blocked ? "Blocked" : "Allowed"}</span>${blocked ? `on <b>${e.list}</b> · ${e.cat}` : "on none of your lists"}`, blocked ? "" : "plain")}
    ${group([row({ t: "Asked by", v: esc(e.app), cls: "no-ic" }), row({ t: "Seen today", v: "214 times", cls: "no-ic" }), row({ t: "Last", v: e.t, cls: "no-ic" })])}
    <p class="note">${blocked ? "If an app or site broke, allowing this name usually fixes it." : "Block it if you do not want any app to reach it."}</p>
    <div class="actions"><button class="btn tonal" data-act="close">Close</button><button class="btn primary" data-act="${cb(() => decide(e, blocked ? "Allow" : "Block"))}">${blocked ? "Allow" : "Block"}</button></div>`;
  },
  list: (i) => { const l = S.lists[+i]; return `${head("list", l.name, `${l.cat} · ${fmt(l.names)} names`)}
    ${group([row({ t: "Source", v: "github.com/…", cls: "no-ic" }), row({ t: "Licence", v: "GPL-3.0", cls: "no-ic" }), row({ t: "Updated", v: l.updated, cls: "no-ic" }), row({ t: "Checked", v: "Today, 8:02", cls: "no-ic" })])}
    <div class="actions"><button class="btn tonal danger" data-act="${cb(() => confirmRemove(+i))}">Remove</button><button class="btn tonal" data-act="${cb(() => { closeOverlays(); snack(`Checking ${l.name} for a new version…`); })}">Update now</button></div>`; },
  addList: () => `${head("plus", "Add a list", "Not included in AdZero. A list is downloaded from its source only when you add it.")}
    ${group(S.presets.map((p, i) => row({ t: p.name, d: `${p.cat} · ${p.names} names`, trail: p.busy ? `<span class="spinner"></span>` : `<button class="pill-btn" data-act="preset:${i}">Add</button>`, cls: "no-ic" })), "Lists you can download")}
    <h2 class="group-label">From an address</h2>
    <div class="pad"><label class="field">${ic("globe", "sm")}<input placeholder="https://…/hosts.txt" aria-label="List address" spellcheck="false"></label></div>
    <div class="actions"><button class="btn tonal" data-act="close">Done</button></div>`,
  fwAbout: () => `${head("info", "What the firewall can't do", "It is experimental and needs a 64-bit phone.", "warn")}
    ${group(["It cannot see inside encrypted traffic.", "Android runs one VPN at a time.", "Traffic Android cannot match to an app follows your choice under Settings.", "If Android stops AdZero, apps connect freely until it restarts."].map((t) => row({ icon: "info", t: `<span style="font-weight:400;font-size:15px">${t}</span>` })))}
    <div class="actions"><button class="btn tonal" data-act="close">Got it</button></div>`,
  auto: (c) => `${head("bolt", c, "Which profile should apply while this holds?")}
    <div class="pick" role="radiogroup" aria-label="Profile for ${esc(c)}">${[null, ...S.profiles.map((p) => p.n)].map((n, k) => { const on = S.automation[c] === n; return `<button class="pick-row ${on ? "on" : ""}" role="radio" aria-checked="${on}" data-pick="${k}" data-act="${cb(() => { document.querySelectorAll(".pick-row").forEach((b) => b.classList.toggle("on", b.dataset.pick === String(k))); setTimeout(() => { S.automation[c] = n; closeOverlays(); refresh(); snack(n ? `${c} now switches to ${n}` : `${c} removed`); }, 260); })}"><span class="pick-ic">${ic(n ? PROFILE_IC[n] || "user" : "close")}</span><span class="body"><span class="t">${n ? esc(n) : "Off"}</span><span class="d">${n ? `Switch to ${esc(n)} while this holds` : "Do nothing"}</span></span><span class="pick-check">${ic("check", "sm")}</span></button>`; }).join("")}</div>`,
  editProfile: (n) => `${head(PROFILE_IC[n] || "user", n, "Apps without their own rule:")}
    <div class="seg" style="margin:0 16px">${["Allowed", "Mobile blocked", "Blocked"].map((t, i) => `<button aria-pressed="${i === 0}">${t}</button>`).join("")}</div>
    ${group([row({ icon: "apps", t: "App rules", v: S.profiles.find((p) => p.n === n).apps, chev: true, act: "tab:apps" }), row({ icon: "globe", t: "Domain rules", v: S.profiles.find((p) => p.n === n).domains, chev: true, act: "toast:Same editor as Your rules" })], "Holds")}
    <div class="actions">${n === "Default" ? `<button class="btn tonal" data-act="close">Done</button>` : `<button class="btn tonal danger" data-act="${cb(() => { closeOverlays(); dialog(`Delete ${n}?`, `<p>Its app and domain rules are deleted too. Default takes over if ${n} is active.</p>`, [{ label: "Cancel", act: "close" }, { label: "Delete", kind: "text danger", act: cb(() => { S.profiles = S.profiles.filter((p) => p.n !== n); if (S.profile === n) S.profile = "Default"; closeOverlays(); refresh(); snack(`${n} deleted`); }) }], "trash", "bad"); })}">Delete</button><button class="btn tonal" data-act="close">Done</button>`}</div>`,
  checks: () => `${head("check", "Privacy checks", "Each check reports what it measured, or says it could not check.")}
    ${group([
      row({ icon: "alert", leadCls: "tile warn", t: "Always-on VPN is off", d: "Android may start apps before AdZero.", trail: `<button class="pill-btn" data-act="toast:Opens Android VPN settings">Fix</button>` }),
      row({ icon: "alert", leadCls: "tile warn", t: "2 apps use their own DNS", d: "They skip your blocklists.", trail: `<button class="pill-btn" data-act="toast:Shows the two apps">See</button>` }),
      row({ icon: "check", leadCls: "tile ok", t: "A tracker list is on" }),
      row({ icon: "check", leadCls: "tile ok", t: "Lookups are encrypted" }),
    ])}<div class="actions"><button class="btn tonal" data-act="close">Close</button></div>`,
  conns: () => `${head("pulse", "Live connections", `<span class="live-dot"></span>23 open · updates every 2 seconds. Nothing here is saved.`)}
    ${group(S.apps.filter((a) => a.today).slice(0, 5).map((a, i) => row({ avatar: a.n, avSize: 32, t: ["api.example-service.com", "i.weather-cdn.example", "203.0.113.24", "graph.social-example.com", "api.music-example.com"][i], d: `${a.n} · TCP · ${i === 2 ? "Blocked" : "Open"}`, v: `↓${(i + 1) * 3.1} kB` })))}
    <div class="actions"><button class="btn tonal" data-act="close">Close</button></div>`,
  restore: () => `${head("swap", "Restore adzero-backup.json?", "The file was made by AdZero 0.8.0 and has not been changed since.")}
    ${group([["Blocklists", "3"], ["Your rules", "3"], ["Profiles", "3"], ["Automation rules", "1"], ["Firewall", "Off"]].map(([t, v]) => row({ t, v, cls: "no-ic" })), "It replaces")}
    <p class="note">Lists are downloaded again from their sources. History is never in a backup.</p>
    <div class="actions"><button class="btn tonal" data-act="close">Cancel</button><button class="btn primary" data-act="${cb(() => { closeOverlays(); snack("Restored. Lists are downloading."); })}">Restore</button></div>`,
};

// ---------- Actions ----------
function decide(e, kind) {
  closeOverlays(); S.rules.unshift({ d: e.d, kind });
  const prev = e.v; e.v = kind === "Allow" ? "allowed" : "blocked"; refresh();
  snack(`${kind === "Allow" ? "Allowed" : "Blocked"} ${esc(e.d)}`, () => { S.rules.shift(); e.v = prev; refresh(); });
}
function confirmRemove(i) {
  const l = S.lists[i]; closeOverlays();
  dialog(`Remove ${l.name}?`, `<p>${fmt(l.names)} names stop being blocked. You can add it again later; it downloads from its source.</p>`, [{ label: "Cancel", act: "close" }, { label: "Remove", kind: "text danger", act: cb(() => { S.lists.splice(i, 1); closeOverlays(); refresh(); snack(`${l.name} removed`, () => { S.lists.splice(i, 0, l); refresh(); }); }) }], "trash", "bad");
}
function setFirewall(on) {
  dialog("Restart protection?", `<p>Turning the firewall ${on ? "on" : "off"} restarts protection. Open connections reconnect.</p>`, [{ label: "Cancel", act: "close" }, { label: "Continue", kind: "text", act: cb(() => { S.firewall = on; closeOverlays(); refresh(); snack(on ? "Firewall on. App rules apply." : "Firewall off. Every app can connect."); }) }], "swap");
}

const ACTIONS = {
  back, close: closeOverlays,
  tab: (t) => tab(t),
  go: (id, ix) => go(id, ix !== undefined ? { ix: +ix } : {}),
  jump: (id) => jump("protection", [{ id: "protection" }, { id }]),
  jumpApp: (ix) => jump("apps", [{ id: "apps" }, { id: "app", ix: +ix }]),
  seeLog: () => jump("insights", [{ id: "insights" }], { insights: "log" }),
  manageProfiles: () => { closeOverlays(); jump("protection", [{ id: "protection" }, { id: "profiles" }]); },
  power: () => {
    if (S.protection === "on") { S.protection = "off"; refresh(); snack("Protection off. Lookups are not filtered.", () => { S.protection = "on"; refresh(); }); }
    else if (S.protection === "off") { S.protection = "starting"; refresh(); setTimeout(() => { S.protection = "on"; S.since = "9:41"; S.arrive = true; refresh(); }, 1600); }
  },
  firewall: () => setFirewall(!S.firewall),
  toggle: (k) => { S[k] = !S[k]; refresh(); },
  sheet: (name, a, b) => openSheet(SHEETS[name](a, b)),
  profile: (n) => { document.querySelectorAll(".pick-row").forEach((b) => { const on = b.dataset.act === `profile:${n}`; b.classList.toggle("on", on); b.setAttribute("aria-checked", on); }); setTimeout(() => ACTIONS.profileNow(n), 260); },
  profileNow: (n) => { const was = S.profile; S.profile = n; closeOverlays(); refresh(); if (was !== n) snack(`Switched to ${n}`, () => { S.profile = was; refresh(); }); },
  dnsProvider: (n) => { S.dns.provider = n; S.dns.status = "checking"; refresh(); setTimeout(() => { S.dns.status = "ok"; S.dns.latency = 14 + Math.floor(Math.random() * 18); refresh(); }, 900); },
  dnsProto: (p) => { S.dns.proto = p; ACTIONS.dnsProvider(S.dns.provider); },
  dnsFallback: (f) => { S.dns.fallback = f; refresh(); },
  dnsCustom: () => {
    const v = S.dns.custom.trim();
    if (!/^https:\/\/[^/\s]+\.[^/\s]+\/\S*$/.test(v) && !/^[a-z0-9-]+(\.[a-z0-9-]+)+$/i.test(v)) { S.dns.customState = "format"; refresh(); return; }
    S.dns.customState = "checking"; refresh();
    setTimeout(() => {
      if (v.includes("example.com")) { S.dns.customState = "error"; refresh(); return; }
      S.dns.customState = "idle"; S.dns.customName = v.replace(/^https:\/\//, "").split("/")[0]; S.dns.provider = S.dns.customName; S.dns.status = "ok"; refresh(); snack(`Using ${esc(S.dns.customName)}`);
    }, 1300);
  },
  rulesTab: (k) => { S.rulesTab = k; refresh(); },
  ruleKind: (k) => { S.ruleKind = k; refresh(); },
  addRule: () => {
    const v = S.rule.trim().toLowerCase();
    if (!/^[a-z0-9-]+(\.[a-z0-9-]+)+$/.test(v)) { S.ruleErr = v ? "That is not a domain name. Use a name like example.com." : "Enter a domain first."; refresh(); return; }
    if (S.rules.some((r) => r.d === v)) { S.ruleErr = "You already have a rule for this name."; refresh(); return; }
    S.rules.unshift({ d: v, kind: S.ruleKind }); S.rule = ""; S.ruleErr = ""; refresh(); snack(`${S.ruleKind === "Allow" ? "Allowed" : "Blocked"} ${esc(v)}`);
  },
  delRule: (i) => { const r = S.rules.splice(+i, 1)[0]; refresh(); snack(`Rule for ${esc(r.d)} deleted`, () => { S.rules.splice(+i, 0, r); refresh(); }); },
  preset: (i) => {
    const p = S.presets[+i]; p.busy = true; openSheet(SHEETS.addList());
    setTimeout(() => { S.presets.splice(+i, 1); S.lists.push({ name: p.name, cat: p.cat, names: parseInt(p.names.replace(/\D/g, "")) * (p.names.includes("k") ? 1000 : 1), on: true, updated: "today" }); openSheet(SHEETS.addList()); refresh(); snack(`${p.name} added`); }, 1200);
  },
  appFilter: (c) => { S.appFilter = c; refresh(); },
  clearApps: () => { S.appQuery = ""; S.appFilter = "All"; refresh(); },
  resetApp: (i) => { const a = S.apps[+i]; const was = a.rule; a.rule = null; refresh(); snack(`${a.n} follows the default`, () => { a.rule = was; refresh(); }); },
  insights: (k) => { S.insights = k; refresh(); },
  range: (r) => { S.range = r; refresh(); },
  logFilter: (f) => { S.logFilter = f; refresh(); },
  clearLog: () => dialog("Clear activity history?", "<p>Every logged lookup on this phone is deleted. Counts on Home are kept.</p>", [{ label: "Cancel", act: "close" }, { label: "Clear", kind: "text danger", act: cb(() => { const was = S.tape; S.tape = []; closeOverlays(); refresh(); snack("History cleared", () => { S.tape = was; refresh(); }); }) }], "trash", "bad"),
  diag: () => { S.diag = "running"; refresh(); setTimeout(() => { S.diag = "done"; refresh(); }, 1600); },
  newProfile: () => dialog("New profile", `<p>A new profile starts with no rules.</p><label class="field"><input id="pname" placeholder="Name, like Study" aria-label="Profile name"></label><div class="chips" style="padding:8px 0 16px">${["Home", "Work", "Custom"].map((t, i) => `<button class="chip" aria-pressed="${i === 2}">${t}</button>`).join("")}</div>`, [{ label: "Cancel", act: "close" }, { label: "Create", kind: "text", act: cb(() => { const n = ($("#pname").value || "").trim(); if (!n) { $("#pname").closest(".field").classList.add("err"); return; } S.profiles.push({ n, apps: 0, domains: 0 }); closeOverlays(); refresh(); snack(`${esc(n)} created`); }) }], "user"),
  theme: (t) => { S.theme = t; applyTheme(); refresh(); },
  tile: () => snack("Android asks before it adds the tile"),
  export: () => dialog("Export settings", `<p>Protect the file with a password? Anyone with the file can read an unprotected backup.</p><label class="field"><input type="password" placeholder="Password" aria-label="Password" autocomplete="new-password"></label><label class="field"><input type="password" placeholder="Password again" aria-label="Password again" autocomplete="new-password"></label><p class="note" style="margin:0 0 12px">AdZero never stores the password. If you lose it, the file cannot be opened.</p>`, [{ label: "Save without password", act: cb(() => { closeOverlays(); snack("Saved adzero-backup.json"); }) }, { label: "Save", kind: "text", act: cb(() => { closeOverlays(); snack("Saved adzero-backup-encrypted.json"); }) }], "archive"),
  toast: (...m) => snack(m.join(":")),
};
function applyTheme() {
  const dark = S.theme === "Dark" || (S.theme === "System" && !$("#optLight").checked);
  document.documentElement.dataset.theme = dark ? "dark" : "light";
}

// Switch toggles that live inside rows
const SWITCHES = {
  power: () => ACTIONS.power(),
  firewall: () => ACTIONS.firewall(),
  logging: () => { S.logging = !S.logging; refresh(); },
  autoUpdate: () => { S.autoUpdate = !S.autoUpdate; refresh(); },
  list: (i) => { S.lists[+i].on = !S.lists[+i].on; refresh(); },
  threat: (i) => { S.threats[+i].on = !S.threats[+i].on; refresh(); },
  net: (i, k) => {
    const a = S.apps[+i]; const r = a.rule || "";
    let wifi = !r.includes("everywhere"), mobile = !r.includes("everywhere") && !r.includes("mobile"), screen = !r.includes("screen off") && !r.includes("everywhere");
    if (k === "wifi") wifi = !wifi; if (k === "mobile") mobile = !mobile; if (k === "screen") screen = !screen;
    a.rule = !wifi && !mobile ? "Blocked everywhere" : !mobile ? "Blocked on mobile data" : !wifi ? "Blocked on Wi-Fi" : !screen ? "Blocked when screen off" : null;
    refresh();
  },
};

document.addEventListener("click", (ev) => {
  const swEl = ev.target.closest("[data-sw]");
  const el = ev.target.closest("[data-act]");
  if (ev.target === $("#scrim")) return closeOverlays();
  if (swEl && (!el || el.contains(swEl))) {
    const [k, ...a] = swEl.dataset.sw.split(":"); if (SWITCHES[k]) { SWITCHES[k](...a); return; }
  }
  if (!el) return;
  const act = el.dataset.act;
  if (CB[act]) return CB[act]();
  const [k, ...a] = act.split(":");
  if (k === "swt") { const [s, ...rest] = a; return SWITCHES[s](...rest); }
  ACTIONS[k]?.(...a);
});
document.addEventListener("input", (ev) => {
  const b = ev.target.dataset.bind; if (!b) return;
  if (b === "custom") { S.dns.custom = ev.target.value; if (S.dns.customState !== "checking") S.dns.customState = "idle"; }
  else S[b] = ev.target.value;
  if (b === "rule" && S.ruleErr) { S.ruleErr = ""; ev.target.closest(".field").classList.remove("err"); ev.target.closest(".pad").querySelector(".field-help").textContent = "A rule covers the name and its subdomains, and beats every list."; ev.target.closest(".pad").querySelector(".field-help").classList.remove("err"); }
  if ("live" in ev.target.dataset) { const list = $("#appList"); const pos = ev.target.selectionStart; refresh(); const inp = $(`[data-bind="${b}"]`); inp.focus(); inp.setSelectionRange(pos, pos); }
});
document.addEventListener("keydown", (ev) => {
  if (ev.key === "Escape") closeOverlays();
  if ((ev.key === "Enter" || ev.key === " ") && ev.target.matches('.row.tap[role="button"]')) { ev.preventDefault(); ev.target.click(); }
  if (ev.key === "Enter" && ev.target.dataset.bind === "rule") ACTIONS.addRule();
  if (ev.key === "Enter" && ev.target.dataset.bind === "custom") ACTIONS.dnsCustom();
});

// Live tape: a new decision every few seconds while Home is showing and protection is on.
setInterval(() => {
  if (S.protection !== "on" || cur().id !== "home" || !$("#sheet").hidden) return;
  const e = entry(); S.tape.unshift(e); S.tape = S.tape.slice(0, 5);
  counts.checked += 3 + Math.floor(Math.random() * 6); if (e.v === "blocked") counts.blocked++;
  const tapeEl = $("#tape"); if (!tapeEl) return;
  tapeEl.innerHTML = S.tape.map(tapeRow).join(""); tapeEl.firstElementChild.classList.add("new");
  if ($("#nBlocked")) { $("#nBlocked").textContent = fmt(counts.blocked); $("#nChecked").textContent = fmt(counts.checked); }
}, 3200);

// ---------- Prototype rail ----------
const RAIL = [
  ["Home", () => jump("home", [{ id: "home" }])],
  ["DNS protection", () => jump("protection", [{ id: "protection" }, { id: "dns" }])],
  ["Blocklists & rules", () => jump("protection", [{ id: "protection" }, { id: "rules" }])],
  ["App firewall", () => jump("apps", [{ id: "apps" }])],
  ["Privacy intelligence", () => jump("insights", [{ id: "insights" }], { insights: "privacy" })],
  ["Protection profiles", () => jump("protection", [{ id: "protection" }, { id: "profiles" }])],
  ["Automation", () => jump("protection", [{ id: "protection" }, { id: "automation" }])],
  ["Network intelligence", () => jump("insights", [{ id: "insights" }], { insights: "network" })],
  ["Settings", () => jump("home", [{ id: "home" }, { id: "settings" }])],
  ["App detail (advanced)", () => { S.appAdvanced = true; jump("apps", [{ id: "apps" }, { id: "app", ix: 1 }]); }],
  ["Protection tab", () => jump("protection", [{ id: "protection" }])],
  ["Activity log", () => jump("insights", [{ id: "insights" }], { insights: "log" })],
];
function renderRail() {
  const c = cur().id, ins = S.insights;
  const active = (l) => ({ "Home": c === "home", "DNS protection": c === "dns", "Blocklists & rules": c === "rules", "App firewall": c === "apps", "Privacy intelligence": c === "insights" && ins === "privacy", "Protection profiles": c === "profiles", "Automation": c === "automation", "Network intelligence": c === "insights" && ins === "network", "Settings": c === "settings", "App detail (advanced)": c === "app", "Protection tab": c === "protection", "Activity log": c === "insights" && ins === "log" }[l]);
  $("#railNav").innerHTML = RAIL.map(([l], i) => `<button data-rail="${i}" ${active(l) ? 'aria-current="true"' : ""}><span>${i < 9 ? i + 1 : "·"}</span>${l}</button>`).join("");
}
$("#railNav").addEventListener("click", (e) => { const b = e.target.closest("[data-rail]"); if (!b) return; closeOverlays(); RAIL[+b.dataset.rail][1](); document.querySelector(".rail").classList.remove("open"); });
$("#screensFab").addEventListener("click", () => document.querySelector(".rail").classList.toggle("open"));
$("#optOff").addEventListener("change", (e) => { S.protection = e.target.checked ? "off" : "on"; refresh(); });
$("#optLight").addEventListener("change", () => { if (S.theme !== "System") S.theme = "System"; applyTheme(); refresh(); });
const optWarn = document.createElement("label"); optWarn.className = "rail-check"; optWarn.innerHTML = `<input type="checkbox" id="optWarn"> Show a warning state`; $(".rail-controls").appendChild(optWarn);
$("#optPalette").addEventListener("change", (e) => { document.documentElement.dataset.palette = e.target.value; });
$("#optAccent").addEventListener("change", (e) => { const v = e.target.value; if (v === "violet") delete document.documentElement.dataset.accent; else document.documentElement.dataset.accent = v; });
$("#optGlow").addEventListener("change", (e) => { document.documentElement.toggleAttribute("data-glow", e.target.checked); });
$("#optWarn").addEventListener("change", (e) => { S.warn = e.target.checked; refresh(); });

applyTheme();
render();

// Preset from URL, e.g. ?palette=oled&accent=mono&glow=1
{
  const q = new URLSearchParams(location.search);
  for (const [key, id] of [["palette", "#optPalette"], ["accent", "#optAccent"]]) {
    const el = $(id);
    if (q.has(key) && [...el.options].some((o) => o.value === q.get(key))) { el.value = q.get(key); el.dispatchEvent(new Event("change")); }
  }
  if (q.get("glow") === "1") { $("#optGlow").checked = true; $("#optGlow").dispatchEvent(new Event("change")); }
}
