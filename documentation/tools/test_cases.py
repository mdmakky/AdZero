#!/usr/bin/env python3
"""Writes 06-quality/test-cases.md from the @Test methods in the source tree."""
import pathlib, re

ROOT = pathlib.Path(__file__).resolve().parents[2]
TEST = re.compile(r"@(?:org\.junit\.)?Test\b(?:\([^)]*\))?(?:\s*@\w+(?:\([^)]*\))?)*\s*fun\s+(`[^`]+`|\w+)")

rows = {}
for f in sorted(ROOT.rglob("*.kt")):
    parts = f.relative_to(ROOT).parts
    if "src" not in parts or parts[0].startswith("."):
        continue
    kind = parts[parts.index("src") + 1]
    if kind not in ("test", "androidTest"):
        continue
    names = TEST.findall(f.read_text())
    if names:
        module = ":" + ":".join(parts[:parts.index("src")])
        rows.setdefault((kind, module), []).append((f.stem, names))


def words(name):
    name = name.strip("`")
    return name if " " in name else re.sub(r"(?<=[a-z0-9])(?=[A-Z])", " ", name).lower()


out = ["# Test case specification", "", "Generated from the source by `documentation/tools/test_cases.py`. Each test name states the expected behaviour.", ""]
total, n = {}, 0
for (kind, module), classes in sorted(rows.items(), key=lambda r: (r[0][0] != "test", r[0][1])):
    out += [f"## {'Unit' if kind == 'test' else 'Instrumented'}: `{module}`", "", "| ID | Class | Expected behaviour |", "|---|---|---|"]
    for cls, names in classes:
        for name in names:
            n += 1
            total[kind] = total.get(kind, 0) + 1
            out.append(f"| TC-{n:03d} | {cls} | {words(name)} |")
    out.append("")
(ROOT / "documentation/06-quality/test-cases.md").write_text("\n".join(out))
print(total)
