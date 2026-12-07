import os, sys
from PIL import Image, ImageDraw, ImageFont, ImageFilter
RAW, OUT = sys.argv[1], sys.argv[2]   # store/raw, fastlane/metadata/android
FONT = '/usr/share/fonts/opentype/noto/NotoSansCJK-{w}.ttc'
MAP = {"en": ("en-US", 0), "zh-TW": ("zh-TW", 3), "zh-CN": ("zh-CN", 2), "ja": ("ja-JP", 0), "ko": ("ko-KR", 1)}
CAP = {
 "1_results":  {"en": ("Your Snore Score", "every morning"), "zh-TW": ("每天早上", "看你的打呼分數"), "zh-CN": ("每天早上", "看你的打鼾分数"), "ja": ("毎朝わかる", "いびきスコア"), "ko": ("매일 아침 확인하는", "코골이 점수")},
 "2_recording":{"en": ("Records all night,", "easy on battery"), "zh-TW": ("整晚錄音", "省電又省記憶體"), "zh-CN": ("整晚录音", "省电又省内存"), "ja": ("一晩中録音しても", "電池にやさしい"), "ko": ("밤새 녹음해도", "배터리 걱정 없이")},
 "3_history":  {"en": ("See if a change", "really helps"), "zh-TW": ("每一晚都有紀錄", "改變有沒有效一看就知"), "zh-CN": ("每一晚都有记录", "改变是否有效一看便知"), "ja": ("毎晩の記録で", "効果がひと目でわかる"), "ko": ("매일 밤 기록으로", "변화를 한눈에")},
 "4_start":    {"en": ("Tap Start,", "then just sleep"), "zh-TW": ("按下開始", "安心睡覺就好"), "zh-CN": ("按下开始", "安心睡觉就好"), "ja": ("開始をタップして", "眠るだけ"), "ko": ("시작을 누르고", "그냥 주무세요")},
 "5_settings": {"en": ("Private by design:", "nothing leaves your phone"), "zh-TW": ("重視隱私", "資料只留在你的手機"), "zh-CN": ("重视隐私", "数据只留在你的手机"), "ja": ("プライバシー重視", "データは端末の中だけ"), "ko": ("개인정보 보호", "데이터는 휴대폰에만")},
}
W, H = 1080, 1920
def gradient():
    img = Image.new("RGB", (W, H)); d = ImageDraw.Draw(img)
    top, bot = (30, 40, 76), (14, 20, 36)
    for y in range(H):
        t = y / (H - 1); d.line([(0, y), (W, y)], fill=tuple(int(top[i] + (bot[i] - top[i]) * t) for i in range(3)))
    return img
for lang, (loc, fidx) in MAP.items():
    outdir = os.path.join(OUT, loc, "images", "phoneScreenshots"); os.makedirs(outdir, exist_ok=True)
    for f in os.listdir(outdir): os.remove(os.path.join(outdir, f))
    for n, key in enumerate(sorted(CAP), start=1):
        shot = Image.open(os.path.join(RAW, lang, key + ".png")).convert("RGB")
        img = gradient(); d = ImageDraw.Draw(img)
        l1, l2 = CAP[key][lang]
        f1 = ImageFont.truetype(FONT.format(w="Bold"), 72, index=fidx)
        f2 = ImageFont.truetype(FONT.format(w="Bold"), 72, index=fidx)
        for txt, fnt, y, col in [(l1, f1, 90, "#FFFFFF"), (l2, f2, 190, "#FFB74D")]:
            size = 72
            while d.textlength(txt, font=fnt) > W - 120 and size > 40:
                size -= 4; fnt = ImageFont.truetype(FONT.format(w="Bold"), size, index=fidx)
            d.text(((W - d.textlength(txt, font=fnt)) / 2, y), txt, font=fnt, fill=col)
        sh = 1500; sw = int(shot.width * sh / shot.height)
        s = shot.resize((sw, sh), Image.LANCZOS)
        x, y = (W - sw) // 2, 350
        shadow = Image.new("L", (W, H), 0)
        ImageDraw.Draw(shadow).rounded_rectangle([x - 6, y + 10, x + sw + 6, y + sh + 22], radius=56, fill=150)
        img.paste((0, 0, 0), (0, 0), shadow.filter(ImageFilter.GaussianBlur(24)))
        frame = Image.new("L", (sw + 24, sh + 24), 0)
        ImageDraw.Draw(frame).rounded_rectangle([0, 0, sw + 23, sh + 23], radius=58, fill=255)
        img.paste((58, 68, 104), (x - 12, y - 12), frame)
        mask = Image.new("L", (sw, sh), 0); ImageDraw.Draw(mask).rounded_rectangle([0, 0, sw - 1, sh - 1], radius=46, fill=255)
        img.paste(s, (x, y), mask)
        img.save(os.path.join(outdir, f"{n}.png"))
print("ok")
