"""Source regression for every Android window registered by the overlay package."""
import re
import sys
from pathlib import Path

root = Path(__file__).resolve().parents[1] / 'app/src/main/java/com/chessvision/ai/core/overlay'
files = [Path(sys.argv[1])] if len(sys.argv) > 1 else list(root.glob('*.kt'))
errors = []
seen = set()
for path in files:
    text = path.read_text()
    params = {}
    for match in re.finditer(r'val (\w+) = WindowManager\.LayoutParams\((.*?)\n\s*\)(?:\.apply\s*\{(.*?)\n\s*\})?', text, re.S):
        params[match[1]] = (match[2], match[3] or '')
    for view, layout in re.findall(r'windowManager\.addView\((\w+),\s*(\w+)\)', text):
        if view in seen: errors.append(f'{view}: duplicate window')
        seen.add(view)
        flags, applied = params.get(layout, ('', ''))
        if 'FLAG_NOT_FOCUSABLE' not in flags:
            errors.append(f'{view}: missing NOT_FOCUSABLE or unknown layout')
        if view == 'layer':
            if 'FLAG_NOT_TOUCHABLE' not in flags:
                errors.append(f'{view}: drawing window accepts touch')
            alpha = re.search(r'\balpha = (\d+\.\d+)f', applied)
            if not alpha or not 0 < float(alpha[1]) <= 0.7:
                errors.append(f'{view}: drawing window has no conservative opacity cap')
        elif view == 'hud':
            if 'FLAG_NOT_TOUCH_MODAL' not in flags:
                errors.append(f'{view}: missing explicit NOT_TOUCH_MODAL')
            if flags.count('WRAP_CONTENT') != 2 or 'MATCH_PARENT' in flags:
                errors.append(f'{view}: interactive window is not content-sized')
        else:
            errors.append(f'{view}: unverified window role')
if seen != {'hud', 'layer'}:
    errors.append(f'window registration set was {seen!r}, expected HUD and drawing layer')
if errors:
    print('\n'.join('FAIL '+e for e in errors))
    sys.exit(1)
print('PASS all registered overlay windows: bounded non-modal HUD and non-touchable low-opacity drawing layer')
