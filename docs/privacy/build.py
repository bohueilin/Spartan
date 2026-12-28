#!/usr/bin/env python3
"""Make the hostable privacy page from docs/PRIVACY_POLICY.md, so the two never differ.

usage: build.py --developer NAME --contact ADDRESS --effective "January 5, 2027" [--out index.html]

Without the three details it writes a page marked DRAFT, which must not be published.
"""
import argparse, html, re
from pathlib import Path

HERE = Path(__file__).resolve().parent
ap = argparse.ArgumentParser()
for name in ("developer", "contact", "effective"):
    ap.add_argument("--" + name)
ap.add_argument("--out", default=str(HERE / "index.html"))
a = ap.parse_args()
draft = not (a.developer and a.contact and a.effective)


def inline(text):
    text = html.escape(text, quote=False)
    text = re.sub(r"\*\*(.+?)\*\*", r"<strong>\1</strong>", text)
    return re.sub(r"\[(.+?)\]\((https://.+?)\)", r'<a href="\2">\1</a>', text)


source = (HERE.parent / "PRIVACY_POLICY.md").read_text()
body = source[source.index("## 1."):source.index("## 7.")]
out, in_list = [], False
for line in filter(None, (x.strip() for x in body.splitlines())):
    if in_list != line.startswith("- "):
        in_list = not in_list
        out.append("<ul>" if in_list else "</ul>")
    if in_list:
        out.append("<li>%s</li>" % inline(line[2:]))
    elif line.startswith("## "):
        out.append("<h2>%s</h2>" % inline(line[3:]))
    else:
        out.append("<p>%s</p>" % inline(line))
if in_list:
    out.append("</ul>")

developer, contact, effective = (html.escape(v or "[to be supplied]") for v in (a.developer, a.contact, a.effective))
Path(a.out).write_text(f"""<!doctype html>
<html lang="en">
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Spartan privacy policy</title>
<style>
:root {{ color-scheme: light dark; --page: #fff; --ink: #10201d; --soft: #45524e; --link: #0b5d4e }}
@media (prefers-color-scheme: dark) {{ :root {{ --page: #0f1a18; --ink: #ecf3f0; --soft: #b4c2bd; --link: #85cbb6 }} }}
body {{ margin: 0 auto; padding: 40px 20px 80px; max-width: 68ch; background: var(--page); color: var(--ink);
  font: 17px/1.6 system-ui, sans-serif }}
h1 {{ font-size: 2.1rem; line-height: 1.15 }} h2 {{ margin-top: 2.2em; font-size: 1.3rem; line-height: 1.3 }}
li {{ margin: .6em 0 }} a {{ color: var(--link) }} .meta {{ color: var(--soft) }}
.draft {{ padding: 12px 16px; border: 2px solid currentColor; font-weight: 700 }}
</style>
<h1>Spartan privacy policy</h1>
{'<p class="draft">DRAFT. Not in effect. Do not publish.</p>' if draft else ''}
<p class="meta">Developer: {developer}<br>Effective: {effective}</p>
{chr(10).join(out)}
<h2>7. Contact and updates</h2>
<p>Questions about privacy: {contact}. When this policy changes in a way that matters, the release notes say so and the date above changes.</p>
</html>
""")
print("draft" if draft else "ready", a.out)
