# 8-Bit Den store screenshot composer (adapted from Cartridge Den's compose.py / compose_landscape.py).
# Portrait 1080x1920 and landscape 1920x1080, brand colours from ui/theme/Theme.kt.
import os, sys
from PIL import Image, ImageDraw, ImageFont, ImageFilter

RAW = sys.argv[1] if len(sys.argv) > 1 else '/mnt/user-data/uploads/AndroidStudioProjects/NES Emulator/store-assets/screenshots/raw/'
OUT = sys.argv[2] if len(sys.argv) > 2 else '/home/claude/pv/out/'
os.makedirs(OUT, exist_ok=True)
FD = '/usr/share/fonts/opentype/inter/'
def font(w, s): return ImageFont.truetype(FD + f'Inter-{w}.otf', s)

# Theme.kt: Night #121218, Charcoal #2B2B33, ArcadeRed #FF6B5E, Cream #FFF4E0, cool blue #9FB7FF
TOP = (18, 18, 24)
BOT = (46, 38, 52)
RED = (255, 107, 94)
BLUE = (159, 183, 255)
CREAM = (255, 244, 224)
WHITE = CREAM
DIM = (196, 188, 182)
GLOW = (110, 46, 46)

def gradient(W, H, ell):
    bg = Image.new('RGB', (1, H))
    for y in range(H):
        t = y / (H - 1)
        bg.putpixel((0, y), tuple(int(TOP[i] + (BOT[i] - TOP[i]) * t) for i in range(3)))
    bg = bg.resize((W, H))
    glow = Image.new('L', (W // 4, H // 4), 0)
    ImageDraw.Draw(glow).ellipse(tuple(v / 4 for v in ell), fill=80)
    glow = glow.filter(ImageFilter.GaussianBlur(40)).resize((W, H))
    return Image.composite(Image.new('RGB', (W, H), GLOW), bg, glow)

def rmask(size, r, ss=3):
    w, h = size
    m = Image.new('L', (w * ss, h * ss), 0)
    ImageDraw.Draw(m).rounded_rectangle((0, 0, w * ss - 1, h * ss - 1), r * ss, fill=255)
    return m.resize(size, Image.LANCZOS)

def ring(img, cx, cy, r, color=RED, width=8):
    ss = 3; r = int(r); pad = r + width + 4
    m = Image.new('L', (pad * 2 * ss, pad * 2 * ss), 0)
    ImageDraw.Draw(m).ellipse(((pad - r) * ss, (pad - r) * ss, (pad + r) * ss, (pad + r) * ss), outline=255, width=width * ss)
    m = m.resize((pad * 2, pad * 2), Image.LANCZOS)
    img.paste(Image.new('RGB', m.size, color), (int(cx - pad), int(cy - pad)), m)

def frame(img, shot, x0, y0, w, h, bezel, radius):
    W, H = img.size
    fw, fh = w + 2 * bezel, h + 2 * bezel
    sh_l = Image.new('L', (W // 4, H // 4), 0)
    ImageDraw.Draw(sh_l).rounded_rectangle(((x0 + 6) / 4, (y0 + 28) / 4, (x0 + fw - 6) / 4, (y0 + fh + 22) / 4), radius / 4, fill=160)
    sh_l = sh_l.filter(ImageFilter.GaussianBlur(9)).resize((W, H))
    img.paste(Image.new('RGB', (W, H), (6, 6, 10)), (0, 0), sh_l)
    img.paste(Image.new('RGB', (fw, fh), (12, 12, 16)), (x0, y0), rmask((fw, fh), radius))
    img.paste(Image.new('RGB', (fw - 4, fh - 4), (70, 62, 72)), (x0 + 2, y0 + 2), rmask((fw - 4, fh - 4), radius - 2))
    img.paste(Image.new('RGB', (fw - 8, fh - 8), (12, 12, 16)), (x0 + 4, y0 + 4), rmask((fw - 8, fh - 8), radius - 4))
    img.paste(shot.resize((w, h), Image.LANCZOS), (x0 + bezel, y0 + bezel), rmask((w, h), radius - bezel + 4))
    return x0 + bezel, y0 + bezel, w / shot.width

# ---------------- portrait ----------------
PW, PH = 1080, 1920

def p_bg(): return gradient(PW, PH, (PW * 0.08, PH * 0.32, PW * 0.92, PH * 0.98))

def fit(text, maxw, start=96, weight='ExtraBold'):
    s = start
    while s > 40 and font(weight, s).getlength(text) > maxw: s -= 2
    return s

def p_caption(img, l1, l2, y=78, maxw=990):
    d = ImageDraw.Draw(img)
    s = min(fit(l1, maxw), fit(l2, maxw)); f = font('ExtraBold', s)
    for i, (t, c) in enumerate(((l1, WHITE), (l2, RED))):
        d.text(((PW - f.getlength(t)) / 2, y + i * s * 1.18), t, font=f, fill=c)
    return y + 2 * s * 1.18

def crop(name, top, bottom, left=0, right=0):
    im = Image.open(RAW + name).convert('RGB')
    return im.crop((left, top, im.width - right, im.height - bottom))

def phone_p(img, shot, top, maxh, maxw=None, cx=PW / 2, bezel=18, radius=58):
    h = int(maxh - 2 * bezel); w = round(shot.width * h / shot.height)
    if maxw and w + 2 * bezel > maxw:
        w = maxw - 2 * bezel; h = round(shot.height * w / shot.width)
    return frame(img, shot, int(cx - (w + 2 * bezel) / 2), int(top), w, h, bezel, radius)

def p_feature(n, l1, l2, raw, top, bottom, marks=()):
    img = p_bg()
    cy = p_caption(img, l1, l2)
    shot = crop(raw, top, bottom)
    ptop = cy + 40
    ox, oy, sc = phone_p(img, shot, ptop, PH - ptop - 60, maxw=PW - 80)
    for (x, y, r) in marks: ring(img, ox + x * sc, oy + (y - top) * sc, r * sc)
    img.save(OUT + n, 'PNG')

def icon_crop(raw, box, size, circle=False, radius=None):
    im = Image.open(RAW + raw).convert('RGB').crop(box).resize((size, size), Image.LANCZOS)
    if circle:
        m = Image.new('L', (size * 3, size * 3), 0); ImageDraw.Draw(m).ellipse((0, 0, size * 3 - 1, size * 3 - 1), fill=255)
        return im, m.resize((size, size), Image.LANCZOS)
    return im, rmask((size, size), radius or size // 4)

def pill(img, x, y, text, f, fill, fg, padx=28, h=72):
    w = int(f.getlength(text) + 2 * padx)
    img.paste(Image.new('RGB', (w, h), fill), (int(x), int(y)), rmask((w, h), h // 2))
    ImageDraw.Draw(img).text((x + padx, y + h / 2), text, font=f, fill=fg, anchor='lm')
    return w

def hero():
    img = p_bg()
    cy = p_caption(img, 'Your 8-bit classics', 'all in one den', y=124)
    shot = crop('P05_home.png', 80, 240)
    ptop = cy + 70; ph = 1130
    phone_p(img, shot, ptop, ph, maxw=600, cx=40 + 300)
    feats = [  # (raw, box, circle), title, subtitle
        (('b02_game.png', (323, 1302, 455, 1434), True), 'Rewind', 'Undo any mistake'),
        (('b02_game.png', (625, 1302, 757, 1434), True), 'Fast-forward', '2x or 4x speed'),
        (('e06_states.png', (60, 1130, 520, 1520), False), 'Save states', 'Slots with snapshots'),
        (('P01_cheats.png', (880, 1995, 1035, 2075), False), 'Cheat codes', '6/8-letter, PAR, raw'),
        (('L11_crt.png', (1300, 380, 1500, 580), False), 'TV filters', 'CRT & composite look'),
        (('b02_game.png', (817, 1649, 921, 1753), True), 'Turbo buttons', 'Adjustable auto-fire'),
        (('P05_home.png', (102, 1728, 195, 1821), False), 'ROM hacks', '.ips  .bps  .ups'),
        (('P05_home.png', (605, 1728, 698, 1821), False), 'Save sync', 'Saves in your folder'),
    ]
    x_icon, x_text = 668, 768
    rowh = ph / len(feats)
    d = ImageDraw.Draw(img)
    ft, fs = font('Bold', 36), font('Medium', 27)
    for i, ((raw, box, circ), t, s) in enumerate(feats):
        yc = ptop + rowh * (i + 0.5)
        if raw == 'e06_states.png':
            ic = Image.open(RAW + raw).convert('RGB').crop(box).resize((80, 68), Image.LANCZOS)
            img.paste(ic, (x_icon, int(yc - 34)), rmask((80, 68), 12))
        elif raw == 'P01_cheats.png':
            ic = Image.open(RAW + raw).convert('RGB').crop(box).resize((80, 48), Image.LANCZOS)
            img.paste(ic, (x_icon, int(yc - 24)), rmask((80, 48), 24))
        else:
            ic, m = icon_crop(raw, box, 80, circle=circ)
            img.paste(ic, (x_icon, int(yc - 40)), m)
        d.text((x_text, yc - 4), t, font=ft, fill=WHITE, anchor='ls')
        d.text((x_text, yc + 6), s, font=fs, fill=DIM, anchor='lt')
    fc = font('Bold', 31)
    chips = [('No ads', RED, TOP), ('One-time purchase', BLUE, TOP), ('Your games, your files', (72, 64, 78), WHITE)]
    widths = [fc.getlength(c[0]) + 56 for c in chips]
    gap = 18; x = (PW - sum(widths) - gap * 2) / 2; y = ptop + ph + 70
    for (t, bg, fg), w in zip(chips, widths):
        pill(img, x, y, t, fc, bg, fg); x += w + gap
    d.text((PW / 2, y + 72 + 90), 'Plays your .nes .fds .unf & .nsf files  ·  .zip .7z', font=font('SemiBold', 33), fill=DIM, anchor='mm')
    img.save(OUT + '01_hero.png', 'PNG')

# ---------------- landscape ----------------
LW, LH = 1920, 1080

def l_bg(): return gradient(LW, LH, (LW * 0.15, LH * 0.35, LW * 0.85, LH * 1.05))

def l_caption(img, a, b, y=58):
    d = ImageDraw.Draw(img)
    s = 84
    while True:
        f = font('ExtraBold', s); w = f.getlength(a + ' ') + f.getlength(b)
        if w <= 1760 or s < 50: break
        s -= 2
    x = (LW - w) / 2
    d.text((x, y), a + ' ', font=f, fill=WHITE)
    d.text((x + f.getlength(a + ' '), y), b, font=f, fill=RED)
    return y + s * 1.2

def l_shot(name, a, b, s, marks=(), labels=()):
    img = l_bg()
    cy = l_caption(img, a, b)
    top = int(cy + 34); maxh = LH - top - 46
    bez, rad = 16, 46
    h = maxh - 2 * bez; w = round(s.width * h / s.height)
    if w + 2 * bez > LW - 80: w = LW - 80 - 2 * bez; h = round(s.height * w / s.width)
    ox, oy, sc = frame(img, s, (LW - w - 2 * bez) // 2, top, w, h, bez, rad)
    for (x, y, r) in marks: ring(img, ox + x * sc, oy + y * sc, r * sc)
    d = ImageDraw.Draw(img)
    fl = font('Bold', 30)
    for (x, y, t) in labels:
        cx, cy2 = ox + x * sc, oy + y * sc
        tw = fl.getlength(t) + 40
        img.paste(Image.new('RGB', (int(tw), 54), (18, 18, 24)), (int(cx - tw / 2), int(cy2 - 27)), rmask((int(tw), 54), 27))
        d.text((cx, cy2), t, font=fl, fill=WHITE, anchor='mm')
    img.save(OUT + name, 'PNG')

def raw(n): return Image.open(RAW + n).convert('RGB')

def split_tv():
    crisp, crt = raw('L12_crisp.png'), raw('L11_crt.png')
    out = crisp.copy()
    out.paste(crt.crop((1200, 0, 2400, 1080)), (1200, 0))
    d = ImageDraw.Draw(out)
    d.rectangle((1197, 150, 1203, 905), fill=CREAM)
    return out

if __name__ == '__main__':
    hero()
    l_shot('02_rewind_landscape.png', 'Made a mistake?', 'Just rewind.', raw('L05_rew.png'), marks=[(143, 355, 78)])
    p_feature('03_play_your_way.png', 'Play your way', 'portrait or landscape', 'e04.png', 0, 40)
    p_feature('04_save_states.png', 'Save anywhere', 'slots with snapshots', 'e06_states.png', 90, 60)
    l_shot('05_tv_filters_landscape.png', 'That real TV look:', 'CRT & composite', split_tv(),
           labels=[(800, 200, 'Crisp pixels'), (1600, 200, 'CRT + composite')])
    p_feature('06_cheats.png', 'Cheat codes built in', '6 & 8-letter, PAR, raw', 'P01_cheats.png', 90, 60)
    p_feature('07_picture.png', 'Picture just right', 'filters, palettes, 4:3', 'P03_menu.png', 300, 2400 - 2150)
    l_shot('08_controls_landscape.png', 'Controls your way:', 'themes, sizes, turbo', raw('L15_editor.png'))
    files = sorted(f for f in os.listdir(OUT) if f[0].isdigit())
    tw, th = 270, 480; lw = 480
    sheet = Image.new('RGB', (16 + 5 * (tw + 16) + 3 * (lw + 16), th + 32), (230, 230, 236))
    x = 16
    for f in files:
        t = Image.open(OUT + f)
        t = t.resize((tw, th) if t.height > t.width else (lw, 270), Image.LANCZOS)
        sheet.paste(t, (x, 16 + (th - t.height) // 2)); x += t.width + 16
    sheet = sheet.crop((0, 0, x, th + 32))
    sheet.save(OUT + '../contact_sheet_final.png')
    print(files)
