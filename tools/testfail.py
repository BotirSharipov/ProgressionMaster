#!/usr/bin/env python3
"""Print the failures of the last Gradle test run, grouped by message."""
import collections, glob, sys, xml.etree.ElementTree as E
sys.stdout.reconfigure(encoding="utf8")
g, n = collections.OrderedDict(), 0
for f in glob.glob("build/test-results/test/*.xml"):
    for c in E.parse(f).getroot().iter("testcase"):
        n += 1
        for x in c.findall("failure"):
            t = (x.text or "").split("\n")
            own = [l.strip() for l in t if "dev.progressionmaster" in l and "at " in l][:2]
            cause = [l for l in t if l.startswith("Caused by")][:2]
            g.setdefault((t[0][:300], tuple(cause)), []).append((c.get("name"), own))
print(n, "tests,", sum(len(v) for v in g.values()), "failed")
for (m, cause), v in g.items():
    print("*", m, *cause, sep="\n   "); [print("     -", a, *o) for a, o in v[:4]]; print("     ... and", len(v) - 4) if len(v) > 4 else None
