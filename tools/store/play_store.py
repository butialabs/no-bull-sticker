#!/usr/bin/env python3
from __future__ import annotations

import argparse
import shutil
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parents[2]
RAW = ROOT / "tools" / "store" / "screenshots"
OUT = ROOT / "fastlane" / "metadata" / "android"
ICON = OUT / "en-US" / "images" / "icon.png"

BRAND = (0x00, 0x55, 0xFD)
BRAND_DARK = (0x00, 0x2E, 0x99)

SCREENS = {
    "en-US": [
        ("1_packs.png", "Make stickers for WhatsApp"),
        ("2_pack.png", "Add a whole pack in one tap"),
        ("3_editor.png", "Words, emoji and any border"),
        ("4_cutout.png", "Cut anything out of a photo"),
        ("5_sticker.png", "Give your stickers a sound"),
        ("6_select.png", "Select, then merge, move or delete"),
        ("7_share.png", "Send a whole pack to a friend"),
        ("8_settings.png", "Backup and app lock, no account"),
    ],
    "pt-BR": [
        ("1_packs.png", "Crie figurinhas pro WhatsApp"),
        ("2_pack.png", "Adicione o pacote todo num toque"),
        ("3_editor.png", "Texto, emoji e a borda que quiser"),
        ("4_cutout.png", "Recorte o que quiser de uma foto"),
        ("5_sticker.png", "Coloque som nas figurinhas"),
        ("6_select.png", "Selecione e unifique, mova ou apague"),
        ("7_share.png", "Mande um pacote inteiro pros amigos"),
        ("8_settings.png", "Backup e bloqueio, sem criar conta"),
    ],
}

TAGLINE = {
    "en-US": ["Stickers for WhatsApp.", "No account, no ads, no internet."],
    "pt-BR": ["Figurinhas pro WhatsApp.", "Sem conta, anúncio ou internet."],
}

FONT_CANDIDATES = [
    "C:/Windows/Fonts/segoeuib.ttf",
    "/usr/share/fonts/truetype/roboto/unhinted/RobotoTTF/Roboto-Bold.ttf",
    "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
    "/System/Library/Fonts/Supplemental/Arial Bold.ttf",
]


def find_font(explicit: str | None) -> str:
    for candidate in ([explicit] if explicit else []) + FONT_CANDIDATES:
        if candidate and Path(candidate).is_file():
            return candidate
    raise SystemExit("No bold TrueType font found; pass --font path/to/Bold.ttf")


def vertical_gradient(size: tuple[int, int], top: tuple, bottom: tuple) -> Image.Image:
    w, h = size
    column = Image.new("RGB", (1, h))
    for y in range(h):
        t = y / (h - 1)
        column.putpixel((0, y), tuple(round(a + (b - a) * t) for a, b in zip(top, bottom)))
    return column.resize((w, h))


def wrap(draw: ImageDraw.ImageDraw, text: str, font, max_width: int) -> list[str]:
    """One line if it fits, otherwise the most even split in two."""
    if draw.textlength(text, font=font) <= max_width:
        return [text]
    words = text.split()
    splits = [(" ".join(words[:i]), " ".join(words[i:])) for i in range(1, len(words))]
    return list(min(splits, key=lambda s: max(draw.textlength(line, font=font) for line in s)))


def rounded(image: Image.Image, radius: int) -> Image.Image:
    mask = Image.new("L", image.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, *image.size), radius, fill=255)
    out = image.convert("RGBA")
    out.putalpha(mask)
    return out


def paste_with_shadow(canvas: Image.Image, image: Image.Image, xy: tuple[int, int], blur: int, opacity: int):
    shadow = Image.new("RGBA", canvas.size, (0, 0, 0, 0))
    alpha = image.getchannel("A").point(lambda a: a * opacity // 255)
    shadow.paste(Image.new("RGBA", image.size, (0, 0, 0, 255)), (xy[0], xy[1] + blur // 2), alpha)
    canvas.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(blur)))
    canvas.alpha_composite(image, xy)


def screenshot(raw: Path, caption: str, font_path: str) -> Image.Image:
    w, h = 1080, 1920
    canvas = vertical_gradient((w, h), BRAND, BRAND_DARK).convert("RGBA")
    draw = ImageDraw.Draw(canvas)

    font = ImageFont.truetype(font_path, 66)
    lines = wrap(draw, caption, font, w - 2 * 90)
    line_height = 84
    top = 120 + (2 - len(lines)) * line_height // 2
    for i, line in enumerate(lines):
        draw.text((w / 2, top + i * line_height), line, font=font, fill="white", anchor="mt")

    shot_h = 1500
    shot = Image.open(raw).convert("RGB")
    shot = shot.resize((round(shot.width * shot_h / shot.height), shot_h), Image.LANCZOS)
    shot = rounded(shot, 44)
    paste_with_shadow(canvas, shot, ((w - shot.width) // 2, h - shot_h - 70), blur=28, opacity=110)
    return canvas.convert("RGB")


def feature_graphic(locale: str, font_path: str) -> Image.Image:
    w, h = 1024, 500
    canvas = vertical_gradient((w, h), BRAND, BRAND_DARK).convert("RGBA")
    draw = ImageDraw.Draw(canvas)
    icon = rounded(Image.open(ICON).convert("RGB").resize((300, 300), Image.LANCZOS), 66)
    paste_with_shadow(canvas, icon, (70, (h - 300) // 2), blur=22, opacity=110)

    x = 420
    title = ImageFont.truetype(font_path, 74)
    draw.text((x, 225), "No Bull Sticker", font=title, fill="white", anchor="ls")
    tagline_font = ImageFont.truetype(font_path, 32)
    for i, line in enumerate(TAGLINE[locale]):
        draw.text((x, 290 + i * 46), line, font=tagline_font, fill="white", anchor="ls")
    return canvas.convert("RGB")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--font", help="bold .ttf used for captions and the feature graphic")
    font_path = find_font(parser.parse_args().font)

    for locale, screens in SCREENS.items():
        images = OUT / locale / "images"
        target = images / "phoneScreenshots"
        shutil.rmtree(target, ignore_errors=True)
        target.mkdir(parents=True)
        for index, (name, caption) in enumerate(screens, start=1):
            stem = name.split("_", 1)[1]
            screenshot(RAW / locale / name, caption, font_path).save(target / f"{index}_{stem}", optimize=True)
        feature_graphic(locale, font_path).save(images / "featureGraphic.png", optimize=True)
        print(f"{locale}: {len(screens)} screenshots + featureGraphic.png")


if __name__ == "__main__":
    main()
