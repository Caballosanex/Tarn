#!/usr/bin/env python3
"""Draws the watch face from its document, to look at it without a watch and to make its preview.

Only what the document uses, and only roughly the letters: the real one is drawn by the system.
usage: render.py <res folder> <out.png> [--time 10:08] [--rest] [--lake picture.png] [--font file] [--slots json]
"""
import argparse, json, math, re, sys
import xml.etree.ElementTree as ET
from PIL import Image, ImageChops, ImageDraw, ImageFont

ap = argparse.ArgumentParser()
ap.add_argument('res'); ap.add_argument('out')
ap.add_argument('--time', default='10:08'); ap.add_argument('--date', default='mié 23')
ap.add_argument('--rest', action='store_true'); ap.add_argument('--lake'); ap.add_argument('--slots', default='{}')
ap.add_argument('--second', type=float, default=0.0, help='seconds past the minute, for the moving lake')
a = ap.parse_args()
hour, minute = a.time.split(':')
root = ET.parse(f'{a.res}/raw/watchface.xml').getroot()
W = int(root.get('width'))
slots = {int(k): v for k, v in json.loads(a.slots).items()}
fonts = {f.get('name'): {c.get('name'): c for c in f} for f in root.find('BitmapFonts')}


def picture(name):
    return Image.open(name if name.endswith('.png') else f'{a.res}/drawable-nodpi/{name}.png').convert('RGBA')


def value(e, data):
    e = e.strip()
    e = re.sub(r'\[HOUR_0_23\]', str(int(hour)), e)
    e = re.sub(r'\[SECOND_MILLISECOND\]', repr(a.second), e)
    e = re.sub(r'\[DAY_OF_WEEK_S\]', repr(a.date.split()[0]), e)
    e = re.sub(r'\[DAY\]', repr(a.date.split()[1]), e)
    e = re.sub(r'\[COMPLICATION\.([A-Z_]+)\]', lambda m: repr(data.get(m[1])), e).replace('null', 'None')
    return eval(e, {'clamp': lambda v, lo, hi: max(lo, min(v, hi)), 'round': round, 'floor': math.floor})


def fade(im, k):
    if k < 255: im.putalpha(im.getchannel('A').point(lambda v: v * k // 255))
    return im


def colour(c):
    c = c.lstrip('#'); c = c if len(c) == 8 else 'FF' + c
    return tuple(int(c[i:i + 2], 16) for i in (2, 4, 6, 0))


def draw(node, onto, x0, y0, data):
    """Draws one node onto the full screen, at the corner of its parent."""
    tag = node.tag
    if tag == 'Condition':
        names = {e.get('name'): e.text for e in node.find('Expressions')}
        for c in node.findall('Compare'):
            if value(names[c.get('expression')], data):
                for n in c: draw(n, onto, x0, y0, data)
                return
        for n in node.find('Default') if node.find('Default') is not None else []: draw(n, onto, x0, y0, data)
        return
    if tag not in ('Group', 'PartImage', 'PartText', 'PartDraw', 'DigitalClock', 'ComplicationSlot', 'TimeText'): return
    moved = {t.get('target'): value(t.get('value'), data) for t in node.findall('Transform')}
    x, y, w, h = (float(moved.get(k, node.get(k))) for k in ('x', 'y', 'width', 'height'))
    alpha = int(node.get('alpha', 255))
    for v in node.findall('Variant'):
        if a.rest and v.get('target') == 'alpha': alpha = int(v.get('value'))
    if not alpha: return
    layer = Image.new('RGBA', onto.size)
    x, y = x0 + x, y0 + y
    if tag == 'ComplicationSlot':
        n = int(node.get('slotId')); d = slots.get(n, {'type': 'EMPTY'})
        kind = d['type']; assert kind in node.get('supportedTypes').split(), (n, kind)
        for c in node.findall('Complication'):
            if c.get('type') == kind:
                for k in c: draw(k, layer, x, y, d)
    elif tag in ('Group', 'DigitalClock'):
        for k in node: draw(k, layer, x, y, data)
    elif tag == 'TimeText':
        f = node.find('BitmapFont'); glyphs = fonts[f.get('family')]; k = float(f.get('size'))
        cells = [glyphs[c] for c in f'{hour}:{minute}']
        px = x + (w - sum(float(c.get('width')) * k / float(c.get('height')) for c in cells)) / 2
        for c in cells:
            s = k / float(c.get('height')); im = picture(c.get('resource'))
            assert im.size == (int(c.get('width')), int(c.get('height')))
            layer.alpha_composite(im, (round(px), round(y))); px += float(c.get('width')) * s
    elif tag == 'PartImage':
        r = node.find('Image').get('resource')
        if r.startswith('['): r = value(r, data)
        im = picture(r)
        if im.size != (round(w), round(h)): im = im.resize((round(w), round(h)), Image.NEAREST)
        if node.get('tintColor'):
            t = Image.new('RGBA', im.size, colour(node.get('tintColor'))); t.putalpha(im.getchannel('A')); im = t
        left, top = round(x), round(y)
        im = im.crop((max(-left, 0), max(-top, 0), min(im.width, W - left), min(im.height, W - top)))
        layer.alpha_composite(im, (max(left, 0), max(top, 0)))
    elif tag == 'PartText':
        t = node.find('Text'); f = t.find('Font'); tpl = f.find('.//Template')
        text = tpl.text % tuple(value(p.get('expression'), data) for p in tpl)
        if f.find('.//Upper') is not None: text = text.upper()
        size = float(f.get('size')); d = ImageDraw.Draw(layer)
        while True:
            font = ImageFont.truetype(f'{a.res}/font/{f.get("family")}.ttf', size)
            if d.textlength(text, font) <= w or size < 9: break
            size -= 1
            if t.get('isAutoSize') != 'TRUE': print('too wide', text, file=sys.stderr); break
        up, down = font.getmetrics(); at = (x + w / 2, y + (h - up - down) / 2)
        s = f.find('Shadow')
        if s is not None: d.text((at[0] + float(s.get('offsetX')), at[1] + float(s.get('offsetY'))), text, colour(s.get('color')), font, 'ma')
        d.text(at, text, colour(f.get('color')), font, 'ma')
    elif tag == 'PartDraw':
        K = 4
        for arc in node.findall('Arc'):
            s = arc.find('Stroke'); start, end = float(arc.get('startAngle')), float(arc.get('endAngle'))
            t = arc.find('Transform')
            if t is not None: end = value(t.get('value'), data)
            r = float(arc.get('width')) / 2; cx, cy = x + float(arc.get('centerX')), y + float(arc.get('centerY')); half = float(s.get('thickness')) / 2
            on, off = (float(v) for v in s.get('dashIntervals').split())
            big = Image.new('L', (W * K, W * K)); d = ImageDraw.Draw(big); p = start
            while p < end:
                q = min(end, p + math.degrees(on / r))
                d.polygon([((cx + rr * math.sin(math.radians(g))) * K, (cy - rr * math.cos(math.radians(g))) * K)
                           for rr, g in ((r - half, p), (r + half, p), (r + half, q), (r - half, q))], fill=255)
                p += math.degrees((on + off) / r)
            m = big.resize((W, W), Image.BOX); c = colour(s.get('color'))
            im = Image.new('RGBA', layer.size, c); im.putalpha(m.point(lambda v: v * c[3] // 255)); layer.alpha_composite(im)
    onto.alpha_composite(fade(layer, alpha))


screen = Image.new('RGBA', (W, W), (0, 0, 0, 255))
if a.lake: slots[0] = {'type': 'PHOTO_IMAGE', 'PHOTO_IMAGE': a.lake}
for n in root.find('Scene'): draw(n, screen, 0, 0, {})
disc = Image.new('L', (W * 4, W * 4)); ImageDraw.Draw(disc).ellipse((0, 0, W * 4 - 1, W * 4 - 1), fill=255)
if a.rest:
    lit = Image.composite(screen, Image.new('RGBA', screen.size, (0, 0, 0, 255)), disc.resize((W, W), Image.BOX)).convert('RGB')
    b = lit.tobytes(); px = [b[i:i + 3] for i in range(0, len(b), 3)]; area = math.pi * (W / 2) ** 2
    print(f'lit {100 * sum(max(p) > 8 for p in px) / area:.1f} % of the pixels, light {100 * sum(sum(p) for p in px) / 765 / area:.1f} %')
screen.putalpha(disc.resize((W, W), Image.LANCZOS))
screen.save(a.out)
