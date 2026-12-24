#!/usr/bin/env python3
"""Builds the PDF of every document, and one combined PDF, with headless Chrome.

Markdown and Mermaid are rendered by libraries loaded from jsDelivr, so this needs a network connection.
Run from anywhere: python3 documentation/tools/build_pdf.py
"""
import json, pathlib, re, subprocess, sys, tempfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
OUT = ROOT / "pdf"
CHROME = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"

FONT = (ROOT.parent / "core/design/src/main/res/font/hanken_grotesk.ttf").as_uri()

CSS = """
@font-face { font-family: Hanken; src: url(FONT) format('truetype'); font-weight: 100 900; }
@page { size: A4; margin: 22mm 17mm 20mm;
  @top-left { content: "ADZERO"; font: 700 8pt Hanken; letter-spacing: 2px; color: #1b7f5c; }
  @top-right { content: "RUNNING"; font: 500 8pt Hanken; color: #7b8a83; }
  @bottom-left { content: "Version 0.8.0  \\00B7  24 December 2026  \\00B7  GPL-3.0-or-later"; font: 500 7.5pt Hanken; color: #9aa8a1; }
  @bottom-right { content: counter(page); font: 700 9pt Hanken; color: #1b7f5c; } }
@page cover { margin: 0; @top-left { content: none } @top-right { content: none } @bottom-left { content: none } @bottom-right { content: none } }
* { -webkit-print-color-adjust: exact; print-color-adjust: exact; }
body { font: 10.5pt/1.58 Hanken, -apple-system, Arial, sans-serif; color: #1c2723; margin: 0; }
.doc { break-before: page; } .doc:first-of-type { break-before: auto; }
.sub { margin-top: 30px; } .sub h1 { font-size: 15pt; }
.eyebrow { font-size: 8pt; font-weight: 700; letter-spacing: 2.5px; text-transform: uppercase; color: #1b7f5c; margin-bottom: 4px; }
h1 { font-size: 24pt; line-height: 1.15; font-weight: 750; letter-spacing: -0.4px; color: #07110d; margin: 0 0 18px; padding-bottom: 14px;
     background: linear-gradient(#1b7f5c, #1b7f5c) left bottom / 46px 4px no-repeat, linear-gradient(#dce6e1, #dce6e1) left bottom 1.5px / 100% 1px no-repeat; }
h2 { font-size: 14pt; font-weight: 700; color: #0f3d2d; margin: 24px 0 8px; }
h3 { font-size: 11pt; font-weight: 700; color: #17704f; margin: 16px 0 6px; }
h1, h2, h3 { break-after: avoid; }
p { margin: 7px 0; } strong { font-weight: 700; color: #07110d; }
ul, ol { padding-left: 18px; } li { margin: 3px 0; } li::marker { color: #1b7f5c; font-weight: 700; }
table { border-collapse: separate; border-spacing: 0; width: 100%; margin: 10px 0 14px; font-size: 9.3pt; line-height: 1.45;
        border: 1px solid #dce6e1; border-radius: 7px; overflow: hidden; }
th { background: #0f3d2d; color: #eafff5; font-weight: 700; font-size: 8pt; letter-spacing: 0.8px; text-transform: uppercase; }
th, td { padding: 6px 9px; text-align: left; vertical-align: top; }
td { border-top: 1px solid #e6eeea; }
tr:nth-child(even) td { background: #f5f9f7; } tr { break-inside: avoid; } thead { display: table-header-group; }
td.id { white-space: nowrap; font-weight: 700; color: #17704f; }
code { font: 8.6pt Menlo, monospace; background: #edf5f1; color: #0f3d2d; padding: 1px 4px; border-radius: 3px; }
th code { background: none; color: inherit; }
pre { background: #0b1612; border-left: 4px solid #1b7f5c; border-radius: 6px; padding: 12px 14px; white-space: pre-wrap; break-inside: avoid; }
pre code { background: none; color: #d8f5e8; padding: 0; }
.mermaid { text-align: center; break-inside: avoid; margin: 12px 0; padding: 14px 10px; border: 1px solid #dce6e1; border-radius: 9px; background: #fbfdfc; }
.mermaid svg { max-width: 100%; max-height: 165mm; }
img { max-width: 27%; height: auto; border-radius: 10px; margin: 3px 0.6%; }
a { color: #17704f; text-decoration: none; }
.cover { page: cover; width: 210mm; height: 296mm; background: #000; color: #fff; position: relative; overflow: hidden; }
.cover .rings { position: absolute; right: -70mm; top: -55mm; width: 190mm; height: 190mm; border-radius: 50%;
  background: repeating-radial-gradient(circle, transparent 0 13mm, rgba(95,211,159,0.38) 13mm 13.4mm); }
.cover .inner { position: absolute; left: 22mm; right: 22mm; bottom: 24mm; }
.cover .mark { width: 24mm; height: 24mm; margin: 0 0 6mm -4mm; }
.cover .brand { font-size: 62pt; font-weight: 800; letter-spacing: -2px; line-height: 1; }
.cover .brand span { color: #5fd39f; }
.cover .title { font-size: 21pt; font-weight: 300; margin: 6px 0 4px; color: #d8f5e8; }
.cover .tag { font-size: 11pt; color: #8fa79c; max-width: 120mm; }
.cover .meta { display: grid; grid-template-columns: repeat(4, 1fr); gap: 6mm; margin-top: 22mm; padding-top: 6mm; border-top: 1px solid #1f3a30; font-size: 10pt; }
.cover .meta b { display: block; font-size: 7.5pt; letter-spacing: 2px; text-transform: uppercase; color: #5fd39f; margin-bottom: 2px; }
.toc .part { font-size: 8pt; font-weight: 700; letter-spacing: 2.5px; text-transform: uppercase; color: #1b7f5c; margin: 13px 0 2px; }
.toc .row { display: flex; align-items: baseline; gap: 8px; padding: 2.5px 0; font-size: 11pt; }
.toc .row i { font-style: normal; width: 7mm; color: #8a9a92; font-size: 9pt; }
.toc .row s { flex: 1; text-decoration: none; border-bottom: 1px dotted #c3d1ca; }
.toc .row b { font-weight: 700; color: #17704f; }
""".replace("FONT", FONT)

PARTS = {"01": "Product", "02": "Requirements", "03": "Architecture", "04": "Design", "05": "Security",
         "06": "Quality", "07": "Operations", "08": "Reports"}

THEME = {"theme": "base", "fontFamily": "Hanken, Arial", "themeVariables": {
    "fontFamily": "Hanken, Arial", "primaryColor": "#e3f4ec", "primaryBorderColor": "#1b7f5c", "primaryTextColor": "#0b1612",
    "secondaryColor": "#f1f7f4", "tertiaryColor": "#f7faf9", "lineColor": "#4f6e62", "clusterBkg": "#f7faf9",
    "clusterBorder": "#b9d3c7", "noteBkgColor": "#fff4df", "noteBorderColor": "#d9a54a", "actorBkg": "#0f3d2d",
    "actorTextColor": "#ffffff", "actorBorder": "#0f3d2d", "pie1": "#1b7f5c", "pie2": "#c9362e",
    "doneTaskBkgColor": "#8fd3b3", "doneTaskBorderColor": "#1b7f5c", "activeTaskBkgColor": "#fff4df",
    "activeTaskBorderColor": "#d9a54a", "cScale0": "#8be6bd", "cScale1": "#bfead7", "cScale2": "#d5efe3", "cScale3": "#a9dcc6", "cScale4": "#e3f4ec",
    "xyChart": {"plotColorPalette": "#1b7f5c"}}}

PAGE = """<!doctype html><meta charset="utf-8"><title>%(title)s</title><base href="%(base)s"><style>%(css)s</style>
<body><div id="out"></div>
<script src="https://cdn.jsdelivr.net/npm/marked@15.0.7/marked.min.js"></script>
<script src="https://cdn.jsdelivr.net/npm/mermaid@11.6.0/dist/mermaid.min.js"></script>
<script>
const parts = %(parts)s;
document.getElementById('out').innerHTML = parts.map(p => p.html ??
  (p.sub ? '<section class="sub">' : '<section class="doc"><div class="eyebrow">' + p.eyebrow + '</div>') + marked.parse(p.md) + '</section>').join('');
document.querySelectorAll('code.language-mermaid').forEach(c => {
  const d = document.createElement('div'); d.className = 'mermaid'; d.textContent = c.textContent; c.parentElement.replaceWith(d);
});
// A relative link would point at this computer's temporary files inside the PDF.
document.querySelectorAll('a[href]').forEach(a => { if (!/^https?:/.test(a.getAttribute('href'))) a.removeAttribute('href'); });
document.querySelectorAll('td:first-child').forEach(c => { if (/^[A-Z]+-?\\d+$/.test(c.textContent)) c.className = 'id'; });
mermaid.initialize(Object.assign({ startOnLoad: false }, %(theme)s));
(async () => {
  await document.fonts.load('400 14px Hanken');
  let failed = 0;
  for (const [i, el] of [...document.querySelectorAll('.mermaid')].entries()) {
    try { el.innerHTML = (await mermaid.render('m' + i, el.textContent)).svg; }
    catch (e) { failed++; el.textContent = 'DIAGRAM ERROR: ' + e.message; }
  }
  document.body.dataset.failed = failed;
})();
</script>"""


def documents():
    """The order of the index table in README.md."""
    index = (ROOT / "README.md").read_text()
    for number, title, path, pdf in re.findall(r"^\| (\d+) \| \[(.+?)\]\((.+?)\) \| \[PDF\]\(pdf/(.+?)\) \|", index, re.M):
        files = [ROOT / path]
        if path.endswith("decisions/README.md"):
            files += sorted(files[0].parent.glob("0*.md"))
        yield title, files, pdf


def build(title, parts, base, pdf):
    with tempfile.TemporaryDirectory() as tmp:
        page = pathlib.Path(tmp, "page.html")
        data = json.dumps(parts).replace("</", "<\\/")
        page.write_text(PAGE % {"title": title, "css": CSS.replace("RUNNING", title), "base": base.as_uri() + "/",
                                "parts": data, "theme": json.dumps(THEME)})
        chrome = [CHROME, "--headless=new", "--disable-gpu", "--allow-file-access-from-files", "--virtual-time-budget=20000"]
        dom = subprocess.run(chrome + ["--dump-dom", page.as_uri()], capture_output=True, text=True, timeout=120).stdout
        state = re.search(r'data-failed="(\d+)"', dom)
        if not state or state.group(1) != "0":
            errors = re.findall(r"DIAGRAM ERROR: [^<]{0,200}", dom)
            sys.exit(f"{title}: diagrams did not render ({errors or 'libraries not loaded'})")
        subprocess.run(chrome + ["--no-pdf-header-footer", f"--print-to-pdf={OUT / pdf}", page.as_uri()],
                       capture_output=True, check=True, timeout=120)
    print("built", pdf)
    info = subprocess.run(["pdfinfo", str(OUT / pdf)], capture_output=True, text=True, check=True).stdout
    return int(re.search(r"Pages:\s+(\d+)", info).group(1))


COVER = """<section class="cover"><div class="rings"></div><div class="inner">
<svg class="mark" viewBox="26 26 56 56"><path d="M54,33A14,14 0,0 1,68 47V61A14,14 0,0 1,40 61V47A14,14 0,0 1,54 33ZM49,60L59,48" fill="none" stroke="#5fd39f" stroke-width="7" stroke-linecap="round"/></svg>
<div class="brand">Ad<span>Zero</span></div><div class="title">Project documentation</div>
<div class="tag">On-device blocking of advertising, tracking and malicious domains for Android.</div>
<div class="meta"><div><b>Version</b>0.8.0</div><div><b>Date</b>24 December 2026</div><div><b>Status</b>Pre-release</div>
<div><b>Licence</b>GPL-3.0-or-later</div></div></div></section>"""


def main():
    OUT.mkdir(exist_ok=True)
    built = []
    for title, files, pdf in documents():
        part = PARTS[files[0].relative_to(ROOT).parts[0][:2]]
        parts = [{"md": f.read_text(), "eyebrow": part, "sub": i > 0} for i, f in enumerate(files)]
        # Image paths are relative to each document; all documents with images sit two levels below the root.
        built.append((part, title, parts, build(title, parts, files[0].parent, pdf)))

    # Every document starts on a new page, so its page in the combined file follows from the page counts.
    # The cover and the contents take one page each.
    rows, page, everything = [], 3, []
    for part in PARTS.values():
        mine = [b for b in built if b[0] == part]
        rows.append(f'<div class="part">{part}</div>')
        for _, title, parts, pages in mine:
            rows.append(f'<div class="row"><i>{len(everything) + 1:02d}</i>{title}<s></s><b>{page}</b></div>')
            page += pages
            everything.append(parts)
    contents = {"html": '<section class="doc toc"><h1>Contents</h1>' + "".join(rows) + "</section>"}
    total = build("Project documentation", [{"html": COVER}, contents] + [p for parts in everything for p in parts],
                  ROOT / "04-design", "AdZero-documentation.pdf")
    assert total == page - 1, f"contents page numbers are off: {total} pages, expected {page - 1}"


if __name__ == "__main__":
    main()
