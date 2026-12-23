# -*- coding: utf-8 -*-
"""
AsafNuvio TV's name over Nuvio Arc's in the app's texts (kept since 2026-12-09; the same rule as every Arc merge
before): in string values only, 'Nuvio Arc' -> 'AsafNuvio TV' and a lone 'Arc' -> 'AsafNuvio'. Lines that credit Arc
and its author (ysosrs123, its GitHub address) stay as they are. Safe to run again: renamed texts do not change.

    python tools/asafnuvio_rename.py [files...]     (no files: every values*/*.xml under app/src/main/res)
"""
import glob
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
files = sys.argv[1:] or glob.glob(os.path.join(ROOT, 'app', 'src', 'main', 'res', 'values*', '*.xml'))
VALUE = re.compile(r'(<(string|item)\b[^>]*>)(.*?)(</\2>)', re.S)


def rename(text: str) -> str:
    if 'ysosrs' in text or 'github.com' in text or 'NuvioTV-Fork' in text:
        return text
    text = text.replace('Nuvio Arc', 'AsafNuvio TV')
    # Next to a hyphen or another script it is still the name ("Arc-Einstellungen", "ש-Arc", "Arcでは").
    return re.sub(r'(?<![A-Za-z0-9/.])Arc(?![A-Za-z0-9])', 'AsafNuvio', text)


changed = 0
for f in files:
    s = open(f, encoding='utf-8').read()
    out = VALUE.sub(lambda m: m.group(1) + rename(m.group(3)) + m.group(4), s)
    if out != s:
        open(f, 'w', encoding='utf-8', newline='').write(out)
        changed += 1
print(f'{changed} of {len(files)} files renamed')

# Our own Hebrew for texts that came without it: once the base project ships a text's Hebrew, ours goes (two would not build).
OURS = os.path.join(ROOT, 'app', 'src', 'main', 'res', 'values-iw', 'asafnuvio_texts.xml')
if os.path.exists(OURS):
    names = set()
    for f in glob.glob(os.path.join(os.path.dirname(OURS), '*.xml')):
        if os.path.abspath(f) != os.path.abspath(OURS):
            names |= set(re.findall(r'<string name="([^"]+)"', open(f, encoding='utf-8').read()))
    lines = open(OURS, encoding='utf-8').read().splitlines(True)
    kept = [l for l in lines if not (m := re.search(r'<string name="([^"]+)"', l)) or m.group(1) not in names]
    if len(kept) != len(lines):
        open(OURS, 'w', encoding='utf-8', newline='').writelines(kept)
    print(f'{len(lines) - len(kept)} of our Hebrew texts dropped (the base project has its own)')
