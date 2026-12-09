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
