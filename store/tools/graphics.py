import io, os, sys, random
import cairosvg
from PIL import Image, ImageDraw, ImageFont, ImageFilter
OUT = sys.argv[1]  # fastlane/metadata/android
FONT = '/usr/share/fonts/opentype/noto/NotoSansCJK-{w}.ttc'
FIDX = {"en-US": 0, "ja-JP": 0, "ko-KR": 1, "zh-CN": 2, "zh-TW": 3}
def font(loc, size, w="Bold"): return ImageFont.truetype(FONT.format(w=w), size, index=FIDX[loc])

BG = "#1B2440"
MOON = "M38.96,36.03A18.0,18.0 0,1 0,56.96,60.03A15.0,15.0 0,0 1,38.96,36.03z"
BARS = "M60.5,50.25a2.25,2.25 0,0 1,4.5,0v7.50a2.25,2.25 0,0 1,-4.5,0zM67.5,44.25a2.25,2.25 0,0 1,4.5,0v19.50a2.25,2.25 0,0 1,-4.5,0zM74.5,48.25a2.25,2.25 0,0 1,4.5,0v11.50a2.25,2.25 0,0 1,-4.5,0zM81.5,52.25a2.25,2.25 0,0 1,4.5,0v3.50a2.25,2.25 0,0 1,-4.5,0z"
def icon_png(size, with_bg=True, view="18 18 72 72"):
    bg = f'<rect x="0" y="0" width="108" height="108" fill="{BG}"/>' if with_bg else ''
    svg = f'''<svg xmlns="http://www.w3.org/2000/svg" viewBox="{view}" width="{size}" height="{size}">{bg}
<path fill="#FFE082" d="{MOON}"/><path fill="#FFB74D" d="{BARS}"/></svg>'''
    return Image.open(io.BytesIO(cairosvg.svg2png(bytestring=svg.encode()))).convert("RGBA")

TAG = {
 "en-US": ("Know how you snore", "Record overnight · Snore Score · Play back your snoring"),
 "zh-TW": ("看清楚你的打呼", "整晚錄音 · 打呼分數 · 回放打呼片段"),
 "zh-CN": ("看清楚你的打鼾", "整晚录音 · 打鼾分数 · 回放打鼾片段"),
 "ja-JP": ("自分のいびきを知ろう", "一晩録音 · いびきスコア · いびきを再生"),
 "ko-KR": ("내 코골이를 알아보세요", "밤새 녹음 · 코골이 점수 · 코골이 다시 듣기"),
}

def gradient(w, h, top=(14, 20, 36), bottom=(30, 40, 72)):
    img = Image.new("RGB", (w, h))
    d = ImageDraw.Draw(img)
    for y in range(h):
        t = y / (h - 1)
        d.line([(0, y), (w, y)], fill=tuple(int(top[i] + (bottom[i] - top[i]) * t) for i in range(3)))
    return img

def timeline(d, x0, y0, w, h, seed=3):
    r = random.Random(seed)
    cols = {0: (52, 67, 107), 1: (255, 213, 79), 2: (255, 152, 0), 3: (244, 81, 30)}
    n = 64; bw = w / n
    lv = 0
    for i in range(n):
        if r.random() < 0.18: lv = r.choice([0, 0, 1, 2, 2, 3])
        hh = h * (0.12 + 0.05 * r.random()) if lv == 0 else h * (0.3 + 0.233 * lv) * (0.85 + 0.15 * r.random())
        d.rounded_rectangle([x0 + i * bw + 1, y0 + h - hh, x0 + (i + 1) * bw - 1, y0 + h], radius=2, fill=cols[lv])

def feature(loc):
    W, H = 1024, 500
    img = gradient(W, H).convert("RGBA")
    # soft stars
    d = ImageDraw.Draw(img)
    r = random.Random(7)
    for _ in range(60):
        x, y = r.randrange(W), r.randrange(H); s = r.choice([1, 1, 2])
        d.ellipse([x, y, x + s, y + s], fill=(255, 255, 255, r.randrange(60, 160)))
    ic = icon_png(220)
    mask = Image.new("L", ic.size, 0); ImageDraw.Draw(mask).rounded_rectangle([0, 0, 219, 219], radius=48, fill=255)
    img.paste(ic, (64, 72), mask)
    d = ImageDraw.Draw(img)
    d.text((316, 88), "SnoreTrack", font=font("en-US", 78), fill="#FFFFFF")
    head, sub = TAG[loc]
    d.text((320, 196), head, font=font(loc, 46), fill="#FFB74D")
    d.text((322, 264), sub, font=font(loc, 26, "Regular"), fill="#C9D3EE")
    timeline(d, 64, 340, W - 128, 120)
    return img.convert("RGB")

for loc in TAG:
    p = os.path.join(OUT, loc, "images"); os.makedirs(p, exist_ok=True)
    icon_png(512).save(os.path.join(p, "icon.png"))  # 32-bit PNG, full square; Play applies its own mask
    feature(loc).save(os.path.join(p, "featureGraphic.png"))
print("ok")
