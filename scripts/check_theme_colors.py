"""Check Material container overlays against M3ColorPalette, or refresh with --write."""
from pathlib import Path
from ctypes import c_float
import re
import sys

def f(x):
    return c_float(x).value

def blend(a, b, ratio):
    # Match ColorUtils.blendARGB float operations and truncation.
    t = f(ratio)
    return '#' + bytes(int(f(f(x * f(1 - t)) + f(y * t)))
                       for x, y in zip(bytes.fromhex(a[1:]), bytes.fromhex(b[1:]))).hex().upper()

def update(match):
    style = match.group()
    colors = dict(re.findall(r'name="(color\w+)">(#\w+)<', style))
    white = '#FFFFFF'
    targets = [('Lowest', '#000000', .42), ('Low', white, .04), ('Highest', white, .12)] if night else [
        ('Lowest', white, .72), ('Low', colors['colorOutlineVariant'], .06),
        ('Highest', colors['colorOutlineVariant'], .16)]
    for suffix, tint, ratio in targets:
        key = 'colorSurfaceContainer' + suffix
        value = blend(colors['colorSurface'], tint, ratio)
        style = style.replace(f'"{key}">{colors[key]}<', f'"{key}">{value}<')
    return style

for night in (False, True):
    path = Path(__file__).resolve().parents[1] / 'app/src/main/res' / ('values-night' if night else 'values') / 'themes.xml'
    original = path.read_text()
    result, count = re.subn(r'<style name="ThemeOverlay\.WakeupSchedule\.Palette\d+".*?</style>', update, original, flags=re.S)
    assert count == 5
    if result != original:
        if '--write' not in sys.argv:
            sys.exit(f'Container colors out of sync in {path}')
        path.write_text(result)
