"""Embed the same offline layout editor in S3-B and P4 pages."""
import json
import sys
from base64 import b64encode
from pathlib import Path
from struct import unpack_from


def write_page(s, dst):
    root = Path(__file__).resolve().parent
    model = (root.parents[1] / 'android-app/res/raw/layout_features.bin').read_bytes()
    if model[:4] != b'LAY2':
        raise ValueError('Invalid layout_features.bin')
    # The Android training tool writes each BMP title, key code, dimensions and 20x20 patch.
    # Build the web preset from those same records instead of maintaining a second key list.
    targets, patches, pos = [], bytearray(), 4
    while pos < len(model):
        length, = unpack_from('>H', model, pos)
        pos += 2
        name = model[pos:pos+length].decode('utf-8')
        pos += length
        targets.append([name, *unpack_from('>hHHH', model, pos)])
        pos += 8
        patches.extend(model[pos:pos+400])
        pos += 400
    if pos != len(model) or not targets or targets[-1][1] != -3:
        raise ValueError('Incomplete calibration data')
    addon = (root / 'layout-ui.html').read_text(encoding='utf-8')
    addon = addon.replace('@@WORKER@@', (root / 'layout-worker.js').read_text(encoding='utf-8'))
    addon = addon.replace('@@TARGETS@@', json.dumps(targets)).replace('@@MODEL@@', b64encode(patches).decode('ascii'))
    assert s.count('</body>') == 1 and 'id="openBtn"' in s and 'id="undoBtn"' in s
    s = s.replace('</body>', addon + '\n</body>')
    out = Path(dst)
    out.parent.mkdir(parents=True, exist_ok=True)
    if not out.exists() or out.read_text(encoding='utf-8') != s:
        out.write_text(s, encoding='utf-8')


if __name__ == '__main__':
    src, dst = sys.argv[1:]
    write_page(Path(src).read_text(encoding='utf-8'), dst)
