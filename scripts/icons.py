"""Writes the app's vector drawables. Usage: icons.py <res/drawable dir> [<dir with Material Symbols SVG files>]

The habit icons, tabs and faces are drawn for this app: scripts/icons.json holds one soft area and one line for each.
The small tool icons are Material Symbols Rounded by Google, Apache License 2.0.
"""
import json, pathlib, re, sys

HEAD = '<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="{0}" android:viewportHeight="{0}">\n'
SYMBOLS = {
    "add": "ic_add", "close": "ic_close", "arrow_back": "ic_back", "chevron_right": "ic_next", "chevron_left": "ic_previous", "check": "ic_check",
    "undo": "ic_undo", "edit": "ic_edit", "remove": "ic_remove", "drag_indicator": "ic_drag", "warning": "ic_warning", "play_circle": "ic_video",
}
FILLED = {"play_arrow": "ic_play", "pause": "ic_pause"}

target = pathlib.Path(sys.argv[1])
for name, (area, line) in json.loads((pathlib.Path(__file__).parent / "icons.json").read_text()).items():
    soft = f'    <path android:fillColor="#FF000000" android:fillAlpha=".22" android:pathData="{area}" />\n' if area else ""
    drawn = f'    <path android:strokeColor="#FF000000" android:strokeWidth="1.75" android:strokeLineCap="round" android:strokeLineJoin="round" android:pathData="{line}" />\n'
    (target / f"{name}.xml").write_text(HEAD.format(24) + soft + drawn + "</vector>\n")
if len(sys.argv) > 2:
    for names, suffix in ((SYMBOLS, "default"), (FILLED, "fill1")):
        for name, out in names.items():
            path = re.search(r'<path d="([^"]+)"', (pathlib.Path(sys.argv[2]) / f"{name}{suffix}.svg").read_text())[1]
            (target / f"{out}.xml").write_text(HEAD.format(960) + f'    <group android:translateY="960"><path android:fillColor="#FF000000" android:pathData="{path}" /></group>\n</vector>\n')
