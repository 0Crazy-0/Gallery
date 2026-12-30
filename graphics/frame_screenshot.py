#!/usr/bin/env python3
"""Frame a raw mobile screenshot into the Gallery promo mockup (1080x1920).

Examples:
    # Add a new screenshot with a custom title:
    python3 graphics/frame_screenshot.py input.png graphics/new_screenshot.png --title "Quick Preview"

    # Replace an existing framed screenshot while keeping its original title:
    python3 graphics/frame_screenshot.py input.png graphics/spaces_screenshot.png \
        --template graphics/spaces_screenshot.png --keep-title
"""

from __future__ import annotations

import argparse
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

GRAPHICS_DIR = Path(__file__).resolve().parent
DEFAULT_TEMPLATE = GRAPHICS_DIR / "folders_screenshot.png"
DEFAULT_FONT = "/usr/share/fonts/noto/NotoSans-Bold.ttf"

# Screen inner bounding box inside the 1080x1920 phone mockup frame (inclusive).
SX0, SY0, SX1, SY1 = 195, 322, 885, 1817
SCREEN_W = SX1 - SX0 + 1  # 691
SCREEN_H = SY1 - SY0 + 1  # 1496
CORNER_RADIUS = 62
MASK_SUPERSAMPLE = 4

# Title styling matching the existing framed screenshots.
TITLE_FONT_SIZE = 84
TITLE_CAP_TOP_Y = 123
GRADIENT_Y_RANGE = (80, 236)
GRADIENT_X_RANGE = (180, 900)


def build_screen_mask(
    width: int = SCREEN_W,
    height: int = SCREEN_H,
    radius: int = CORNER_RADIUS,
    scale: int = MASK_SUPERSAMPLE,
) -> Image.Image:
    """Create a supersampled anti-aliased rounded-rectangle alpha mask."""
    hi_res = Image.new("L", (width * scale, height * scale), 0)
    draw = ImageDraw.Draw(hi_res)
    draw.rounded_rectangle(
        [0, 0, width * scale - 1, height * scale - 1],
        radius=radius * scale,
        fill=255,
    )
    return hi_res.resize((width, height), Image.Resampling.LANCZOS)


def replace_title(
    image: Image.Image,
    title: str,
    font_path: str = DEFAULT_FONT,
    font_size: int = TITLE_FONT_SIZE,
) -> Image.Image:
    """Erase the template title by interpolating the linear background gradient, then draw title."""
    arr = np.array(image).astype(np.float64)
    y0, y1 = GRADIENT_Y_RANGE
    x_left, x_right = GRADIENT_X_RANGE

    for y in range(y0, y1):
        color_left = arr[y, x_left - 10 : x_left, :3].mean(axis=0)
        color_right = arr[y, x_right : x_right + 10, :3].mean(axis=0)
        t = np.linspace(0.0, 1.0, x_right - x_left)[:, None]
        arr[y, x_left:x_right, :3] = color_left * (1.0 - t) + color_right * t
        arr[y, x_left:x_right, 3] = 255.0

    result = Image.fromarray(np.clip(np.round(arr), 0, 255).astype(np.uint8), "RGBA")
    font = ImageFont.truetype(font_path, font_size)

    ref_bbox = font.getbbox("Clean UI")
    bbox = font.getbbox(title)
    text_w = bbox[2] - bbox[0]
    tx = (result.width - text_w) // 2 - bbox[0]
    ty = TITLE_CAP_TOP_Y - ref_bbox[1]

    draw = ImageDraw.Draw(result)
    draw.text((tx, ty), title, fill=(255, 255, 255, 255), font=font)
    return result


def frame_screenshot(
    input_path: Path,
    output_path: Path,
    template_path: Path = DEFAULT_TEMPLATE,
    title: str | None = None,
    keep_title: bool = False,
    font_path: str = DEFAULT_FONT,
    font_size: int = TITLE_FONT_SIZE,
) -> None:
    """Composite input_path inside template_path's phone bezel and save to output_path."""
    if not keep_title and not title:
        raise ValueError("Provide --title TEXT or pass --keep-title.")

    base = Image.open(template_path).convert("RGBA")
    if base.size != (1080, 1920):
        raise ValueError(f"Expected 1080x1920 template, got {base.size}.")

    screen_mask = build_screen_mask()

    # Clear the inner screen area to black so no old template pixels bleed at the corners.
    black_screen = Image.new("RGBA", (SCREEN_W, SCREEN_H), (0, 0, 0, 255))
    base.paste(black_screen, (SX0, SY0), screen_mask)

    if not keep_title:
        base = replace_title(base, title=title, font_path=font_path, font_size=font_size)

    shot = Image.open(input_path).convert("RGBA")
    shot_resized = shot.resize((SCREEN_W, SCREEN_H), Image.Resampling.LANCZOS)
    base.paste(shot_resized, (SX0, SY0), screen_mask)

    output_path.parent.mkdir(parents=True, exist_ok=True)
    base.save(output_path, format="PNG", optimize=True)


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Wrap a raw screenshot in the Gallery phone frame and cover banner."
    )
    parser.add_argument("input", type=Path, help="Path to the raw screenshot (e.g. 1080x2400 PNG).")
    parser.add_argument("output", type=Path, help="Path where the framed PNG will be saved.")
    parser.add_argument(
        "--template",
        type=Path,
        default=DEFAULT_TEMPLATE,
        help=f"Existing 1080x1920 framed PNG used as frame/background (default: {DEFAULT_TEMPLATE.name}).",
    )
    title_group = parser.add_mutually_exclusive_group(required=True)
    title_group.add_argument("--title", help="Banner title text to render above the phone.")
    title_group.add_argument(
        "--keep-title",
        action="store_true",
        help="Keep the template image's existing banner title unchanged.",
    )
    parser.add_argument(
        "--font",
        default=DEFAULT_FONT,
        help=f"Path to the TTF/OTF font for --title (default: {DEFAULT_FONT}).",
    )
    parser.add_argument(
        "--font-size",
        type=int,
        default=TITLE_FONT_SIZE,
        help=f"Font size in pixels for --title (default: {TITLE_FONT_SIZE}).",
    )
    return parser.parse_args()


def main() -> None:
    args = parse_args()
    frame_screenshot(
        input_path=args.input,
        output_path=args.output,
        template_path=args.template,
        title=args.title,
        keep_title=args.keep_title,
        font_path=args.font,
        font_size=args.font_size,
    )
    print(f"Saved {args.output}")


if __name__ == "__main__":
    main()
