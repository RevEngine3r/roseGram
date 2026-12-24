import os
from PIL import Image, ImageDraw

SRC = r"C:\Users\Saeed\.qoder\tmp\D--Sources-Kotlin-roseGram\images\82851946-c0f1-402b-9c71-494985112e87\ce193de3-964c-4e63-84f8-b4bd9bd56354--b733d461-36c7-4c82-83d4-37e7d273cf1c.jpg"
RES = r"D:\Sources\Kotlin\roseGram\TMessagesProj\src\main\res"
BG = (5, 8, 26, 255)

art = Image.open(SRC).convert("RGBA")
art = art.resize((2048, 2048), Image.LANCZOS)

def circle_masked(img):
    out = Image.new("RGBA", img.size, (0, 0, 0, 0))
    mask = Image.new("L", img.size, 0)
    ImageDraw.Draw(mask).ellipse([0, 0, img.size[0] - 1, img.size[1] - 1], fill=255)
    out.paste(img, (0, 0), mask)
    return out

def place(img, size, scale=1.0, circle=False):
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    inner = int(size * scale)
    art_r = img.resize((inner, inner), Image.LANCZOS)
    if circle:
        art_r = circle_masked(art_r)
    canvas.paste(art_r, ((size - inner) // 2, (size - inner) // 2), art_r)
    return canvas

densities = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}
for d, f in densities.items():
    legacy = int(48 * f)
    fg = int(108 * f)
    for name, img in [
        (f"ic_launcher.png", place(art, legacy)),
        (f"ic_launcher_round.png", place(art, legacy, circle=True)),
        (f"icon_foreground.png", place(art, fg)),
        (f"icon_foreground_round.png", place(art, fg)),
    ]:
        img.save(os.path.join(RES, f"mipmap-{d}", name))
    print("done", d)

Image.open(SRC).convert("RGB").resize((512, 512), Image.LANCZOS).save(
    r"D:\Sources\Kotlin\roseGram\TMessagesProj\src\main\ic_launcher-playstore.png")

place(art, 432, circle=True).save(os.path.join(RES, "drawable-nodpi", "ic_rosegram_splash.png"))
art.resize((1024, 1024), Image.LANCZOS).convert("RGB").save(
    r"D:\Sources\Kotlin\roseGram\Tools\rose_assets\rose_plane_master.png")
print("all done")
