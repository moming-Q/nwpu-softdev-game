#!/usr/bin/env python3
"""
《地穹之上》离线角色/怪物贴图与序列帧预处理脚本（Python 3 + Pillow）。

功能：
  1. 支持单张 PNG 或 --frames 3 等横向 N 帧序列帧切分批处理；
  2. Alpha 腐蚀内缩 1px，去除 AI 抠图残留的白/灰毛边；
  3. 叠加统一 2px #0E2029 深墨外描边，强化前哨低明度背景下的可读性；
  4. 基于非透明包围盒做脚底居中基线对齐并拼回标准尺寸 PNG（零 Java 运行时 CPU 开销）。

示例：
  python scripts/preprocess_sprites.py raw/vanguard_sheet.png out/pioneer_vanguard_attack_sheet.png --frames 3 --size 96x96
  python scripts/preprocess_sprites.py raw_dir/ out_dir/ --frames 1 --size 128x128 --outline-px 2 --outline-color #0E2029
"""

from __future__ import annotations

import argparse
from pathlib import Path
from typing import Tuple

try:
    from PIL import Image, ImageFilter
except ImportError as exc:
    raise SystemExit("缺少 Pillow 依赖，请先执行: pip install pillow") from exc


def parse_hex_color(value: str) -> Tuple[int, int, int]:
    cleaned = value.strip().lstrip("#")
    if len(cleaned) != 6:
        raise ValueError(f"非法十六进制颜色: {value}（示例: #0E2029）")
    return int(cleaned[0:2], 16), int(cleaned[2:4], 16), int(cleaned[4:6], 16)


def parse_size(value: str) -> Tuple[int, int]:
    parts = value.lower().split("x")
    if len(parts) != 2:
        raise ValueError(f"非法尺寸参数: {value}（示例: 96x96）")
    w, h = int(parts[0]), int(parts[1])
    if w <= 0 or h <= 0:
        raise ValueError("目标尺寸必须为正整数")
    return w, h


def erode_alpha(img: Image.Image, pixels: int) -> Image.Image:
    """Alpha 通道向内腐蚀以消除 AI 抠图白/灰杂边。"""
    if pixels <= 0:
        return img
    rgba = img.convert("RGBA")
    r, g, b, a = rgba.split()
    size = pixels * 2 + 1
    eroded = a.filter(ImageFilter.MinFilter(size))
    # 清除极低透明度残留噪点
    cleaned = eroded.point(lambda v: 0 if v < 24 else v)
    return Image.merge("RGBA", (r, g, b, cleaned))


def add_ink_outline(img: Image.Image, outline_px: int, rgb: Tuple[int, int, int]) -> Image.Image:
    """向外膨胀 Alpha 生成统一深墨轮廓描边。"""
    if outline_px <= 0:
        return img
    rgba = img.convert("RGBA")
    _, _, _, a = rgba.split()
    size = outline_px * 2 + 1
    dilated = a.filter(ImageFilter.MaxFilter(size))
    outline_layer = Image.new("RGBA", rgba.size, (*rgb, 0))
    outline_layer.putalpha(dilated)
    return Image.alpha_composite(outline_layer, rgba)


def align_foot_baseline(frame: Image.Image, target_w: int, target_h: int, bottom_pad: int) -> Image.Image:
    """按非透明包围盒等比缩放并统一脚底居中基线对齐。"""
    rgba = frame.convert("RGBA")
    bbox = rgba.getbbox()
    canvas = Image.new("RGBA", (target_w, target_h), (0, 0, 0, 0))
    if bbox is None:
        return canvas

    cropped = rgba.crop(bbox)
    cw, ch = cropped.size
    avail_w = max(1, target_w - 4)
    avail_h = max(1, target_h - bottom_pad - 2)
    scale = min(avail_w / cw, avail_h / ch)
    new_w = max(1, int(round(cw * scale)))
    new_h = max(1, int(round(ch * scale)))
    resized = cropped.resize((new_w, new_h), Image.Resampling.LANCZOS)

    paste_x = (target_w - new_w) // 2
    paste_y = max(0, target_h - bottom_pad - new_h)
    canvas.alpha_composite(resized, (paste_x, paste_y))
    return canvas


def process_image(
    src: Path,
    dst: Path,
    frames: int,
    target_size: Tuple[int, int],
    erode_px: int,
    outline_px: int,
    outline_rgb: Tuple[int, int, int],
    bottom_pad: int,
) -> None:
    if frames < 1:
        raise ValueError("--frames 必须 >= 1")
    target_w, target_h = target_size
    with Image.open(src) as raw:
        sheet = raw.convert("RGBA")
        sw, sh = sheet.size
        frame_w = sw // frames
        if frame_w <= 0:
            raise ValueError(f"图片宽度 {sw} 不足以按 {frames} 帧切分: {src}")

        out_sheet = Image.new("RGBA", (target_w * frames, target_h), (0, 0, 0, 0))
        for idx in range(frames):
            left = idx * frame_w
            right = sw if idx == frames - 1 else (idx + 1) * frame_w
            cell = sheet.crop((left, 0, right, sh))
            cell = erode_alpha(cell, erode_px)
            cell = add_ink_outline(cell, outline_px, outline_rgb)
            cell = align_foot_baseline(cell, target_w, target_h, bottom_pad)
            out_sheet.alpha_composite(cell, (idx * target_w, 0))

        dst.parent.mkdir(parents=True, exist_ok=True)
        out_sheet.save(dst, format="PNG")
    print(f"[OK] {src} -> {dst} ({target_w * frames}x{target_h}, frames={frames})")


def main() -> None:
    parser = argparse.ArgumentParser(description="《地穹之上》离线贴图去杂边/描边/基线对齐批处理工具")
    parser.add_argument("input", type=Path, help="输入 PNG 文件或目录")
    parser.add_argument("output", type=Path, help="输出 PNG 文件或目录")
    parser.add_argument("--frames", type=int, default=1, help="横向序列帧数量（默认 1，支持 3）")
    parser.add_argument("--size", type=str, default="96x96", help="单帧标准输出尺寸 WxH（默认 96x96）")
    parser.add_argument("--erode-px", type=int, default=1, help="Alpha 内缩去毛边像素（默认 1）")
    parser.add_argument("--outline-px", type=int, default=2, help="深墨外描边像素（默认 2）")
    parser.add_argument("--outline-color", type=str, default="#0E2029", help="外描边颜色（默认 #0E2029）")
    parser.add_argument("--bottom-pad", type=int, default=4, help="脚底对齐留白像素（默认 4）")
    args = parser.parse_args()

    target_size = parse_size(args.size)
    outline_rgb = parse_hex_color(args.outline_color)

    if args.input.is_dir():
        pngs = sorted(p for p in args.input.iterdir() if p.is_file() and p.suffix.lower() == ".png")
        if not pngs:
            raise SystemExit(f"目录内未找到 PNG 文件: {args.input}")
        for png in pngs:
            process_image(
                png,
                args.output / png.name,
                args.frames,
                target_size,
                args.erode_px,
                args.outline_px,
                outline_rgb,
                args.bottom_pad,
            )
    elif args.input.is_file():
        dst = args.output / args.input.name if args.output.is_dir() else args.output
        process_image(
            args.input,
            dst,
            args.frames,
            target_size,
            args.erode_px,
            args.outline_px,
            outline_rgb,
            args.bottom_pad,
        )
    else:
        raise SystemExit(f"输入路径不存在: {args.input}")


if __name__ == "__main__":
    main()
