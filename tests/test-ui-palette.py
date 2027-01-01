#!/usr/bin/env python3
"""Deterministic contrast checks for the native cockpit palette; not a full accessibility audit."""
from pathlib import Path
import re
s=(Path(__file__).resolve().parents[1]/"app/src/main/java/io/github/tbols2721/ambientsounds/MainActivity.java").read_text()
palette={k:v for k,v in re.findall(r"([A-Z_]+)=0xff([0-9a-f]{6})",s)}
def luminosity(value):
    rgb=[int(value[i:i+2],16)/255 for i in (0,2,4)]
    linear=[n/12.92 if n<=.04045 else ((n+.055)/1.055)**2.4 for n in rgb]
    return sum(a*b for a,b in zip(linear,(.2126,.7152,.0722)))
def contrast(a,b):
    x,y=sorted((luminosity(palette[a]),luminosity(palette[b])))
    return (y+.05)/(x+.05)
for a,b,minimum in [
    ("INK","BACKGROUND",4.5),("INK","PANEL_TOP",4.5),("MUTED","BACKGROUND",4.5),
    ("MUTED","PANEL_TOP",4.5),("ACCENT","PANEL_TOP",4.5),("INK","CRIMSON",4.5),
    ("INK","CRIMSON_DARK",4.5),("TRACK","PANEL_TOP",3),("CONTROL_BORDER","BACKGROUND",3),
]:
    ratio=contrast(a,b);assert ratio>=minimum,(a,b,ratio);print(f"{a}/{b}: {ratio:.2f}:1")
