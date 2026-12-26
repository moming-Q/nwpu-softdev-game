#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
sprite_sheet_tool.py — 《地穹之上》Sprite Sheet 抠图/净边/脚底对齐/拼图工具

管线: 输入帧目录(或已去背PNG) -> rembg 去背(可选) -> Alpha 净化(去白边/去灰边)
      -> 统一缩放 -> 脚底基线对齐 -> 横向等宽 Sprite Sheet + JSON 元数据

依赖:
    pip install pillow numpy
    pip install "rembg[cpu]"        # 仅 --rembg 时需要; GPU 版: pip install "rembg[gpu]"
    # 首次运行某模型会自动下载 ONNX 权重到 ~/.u2net/ (birefnet-general 约 900MB+,
    # isnet-anime / isnet-general-use 小得多; 网络受限时先在能联网机器下好再拷过去)

用法示例:
    # 1) 原始帧(带背景) -> 去背+拼图, 写实工业风角色用 birefnet-general
    python sprite_sheet_tool.py frames/attack --rembg --model birefnet-general \
        --cell 256x256 --out assets/vanguard_attack.png

    # 2) 二次元/扁平线稿风 -> isnet-anime
    python sprite_sheet_tool.py frames/idle --rembg --model isnet-anime --out idle.png

    # 3) 已是透明 PNG(Nano Banana 3 原生 RGBA / 已去背) -> 跳过去背只净边对齐
    python sprite_sheet_tool.py frames/run --cell 256x256 --baseline-pad 8 --out run.png

    # 4) 边缘发灰/白边重: 加大 alpha 地板与腐蚀
    python sprite_sheet_tool.py frames/boss --rembg --alpha-floor 24 --erode 1 --out boss.png

输出: <out>.png 横向等宽 sheet + <out>.json (帧数/格子尺寸/基线/每帧 bbox)
JavaFX 侧按 cellW 切分: new Image(sheet) 后用 WritableImage/PixelReader 或
ImageView viewport Rectangle2D(i*cellW, 0, cellW, cellH) 逐帧取。
"""
import argparse
import json
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageFilter

IMG_EXTS = {".png", ".jpg", ".jpeg", ".webp", ".bmp"}


def load_frames(src: Path):
    if src.is_file():
        return [src]
    files = sorted(p for p in src.iterdir() if p.suffix.lower() in IMG_EXTS)
    if not files:
        sys.exit(f"目录里没有图片: {src}")
    return files


def rembg_cutout(img: Image.Image, session, alpha_matting: bool,
                 fg_thresh: int, bg_thresh: int, erode_size: int) -> Image.Image:
    from rembg import remove  # 延迟导入: 不用去背时无需装 rembg
    return remove(
        img,
        session=session,
        alpha_matting=alpha_matting,
        alpha_matting_foreground_threshold=fg_thresh,
        alpha_matting_background_threshold=bg_thresh,
        alpha_matting_erode_size=erode_size,
    ).convert("RGBA")


def clean_alpha(img: Image.Image, alpha_floor: int, erode: int,
                despill_bg: tuple | None) -> Image.Image:
    """去白边/发灰边三件套:
    1) alpha_floor: alpha 低于阈值的半透明雾边直接清零(治发灰光晕)
    2) erode: 对 alpha 做 MinFilter 腐蚀 N 像素(治白边, 每 +1 约啃掉 1px 边缘)
    3) despill: 按已知背景色反解前景色 F=(C-(1-a)*B)/a, 去除边缘色溢
       (绿幕/纯色底时传 --bg-color; 复杂背景不传, 靠 1+2)
    """
    arr = np.asarray(img).astype(np.float32)
    rgb, a = arr[..., :3], arr[..., 3]

    if despill_bg is not None:
        bg = np.array(despill_bg, dtype=np.float32)
        af = (a / 255.0)[..., None]
        safe = np.maximum(af, 1e-3)
        fg = (rgb - (1.0 - af) * bg) / safe
        # 只修正半透明像素, 不透明像素保持原样
        semi = (af > 0.02) & (af < 0.98)
        rgb = np.where(semi, np.clip(fg, 0, 255), rgb)

    a = np.where(a < alpha_floor, 0, a)
    # 半透明区 alpha 拉伸: 把 [floor,255] 重映射到 [0,255], 边缘更实、少发灰
    if alpha_floor > 0:
        a = np.clip((a - alpha_floor) * 255.0 / max(1, 255 - alpha_floor), 0, 255)

    out = Image.fromarray(
        np.dstack([rgb, a]).astype(np.uint8), "RGBA")
    for _ in range(erode):
        alpha = out.split()[3].filter(ImageFilter.MinFilter(3))
        out.putalpha(alpha)
    return out


def content_bbox(img: Image.Image, thresh: int = 8):
    alpha = np.asarray(img)[..., 3]
    ys, xs = np.where(alpha > thresh)
    if len(xs) == 0:
        return None
    return int(xs.min()), int(ys.min()), int(xs.max()) + 1, int(ys.max()) + 1


def main():
    ap = argparse.ArgumentParser(description="去背+净边+脚底对齐+横向等宽 Sprite Sheet")
    ap.add_argument("src", help="帧目录或单张图片(按文件名排序即帧序)")
    ap.add_argument("--out", default="sprite_sheet.png", help="输出 PNG 路径")
    ap.add_argument("--cell", default="256x256", help="每格尺寸 WxH, 如 256x256 / 384x256(Boss)")
    ap.add_argument("--baseline-pad", type=int, default=4,
                    help="脚底距格子底部的像素(影子/刀光余量), 默认 4")
    ap.add_argument("--scale-mode", choices=["fit", "none"], default="fit",
                    help="fit=全帧统一缩放进格子(保相对大小); none=不缩放只裁切对齐")
    ap.add_argument("--rembg", action="store_true", help="先用 rembg 去背")
    ap.add_argument("--model", default="birefnet-general",
                    help="rembg 模型: birefnet-general(写实/工业) / isnet-anime(扁平线稿) / "
                         "birefnet-general-lite(快) / isnet-general-use(小)")
    ap.add_argument("--alpha-matting", action="store_true",
                    help="开 Alpha Matting(毛发/菌丝等细边; 慢 2-3 倍, 硬边角色通常不用)")
    ap.add_argument("--am-fg", type=int, default=240, help="Alpha Matting 前景阈值")
    ap.add_argument("--am-bg", type=int, default=10, help="Alpha Matting 背景阈值")
    ap.add_argument("--am-erode", type=int, default=10, help="Alpha Matting 腐蚀尺寸")
    ap.add_argument("--alpha-floor", type=int, default=16,
                    help="alpha 地板: 低于此值的雾边清零并拉伸(0=关; 发灰重调 24-40)")
    ap.add_argument("--erode", type=int, default=1,
                    help="alpha 腐蚀像素数(治白边; 0=关, 一般 1, 白边重 2)")
    ap.add_argument("--bg-color", default=None,
                    help="已知纯色背景 hex 如 00FF00/FFFFFF, 启用色溢反解去边")
    ap.add_argument("--anchor", choices=["foot-center", "center"], default="foot-center",
                    help="foot-center=脚底中心对齐(横版默认); center=内容中心对齐(飞行/Boss 喷吐)")
    args = ap.parse_args()

    cell_w, cell_h = (int(v) for v in args.cell.lower().split("x"))
    despill_bg = None
    if args.bg_color:
        h = args.bg_color.lstrip("#")
        despill_bg = tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))

    session = None
    if args.rembg:
        from rembg import new_session
        session = new_session(args.model)
        print(f"[rembg] model={args.model} alpha_matting={args.alpha_matting}")

    frames = []
    for p in load_frames(Path(args.src)):
        img = Image.open(p).convert("RGBA")
        if args.rembg:
            img = rembg_cutout(img, session, args.alpha_matting,
                               args.am_fg, args.am_bg, args.am_erode)
        img = clean_alpha(img, args.alpha_floor, args.erode, despill_bg)
        bbox = content_bbox(img)
        if bbox is None:
            sys.exit(f"帧 {p.name} 去背后全透明, 检查模型/阈值")
        frames.append((p.name, img.crop(bbox), bbox))
        print(f"  {p.name}: content {bbox[2]-bbox[0]}x{bbox[3]-bbox[1]}")

    # 全帧统一缩放系数: 以最大内容宽高为准, 保证帧间相对大小不跳变
    scale = 1.0
    if args.scale_mode == "fit":
        max_w = max(f[1].width for f in frames)
        max_h = max(f[1].height for f in frames)
        scale = min((cell_w - 8) / max_w, (cell_h - args.baseline_pad - 4) / max_h, 1.0)
    print(f"[sheet] frames={len(frames)} cell={cell_w}x{cell_h} scale={scale:.3f}")

    sheet = Image.new("RGBA", (cell_w * len(frames), cell_h), (0, 0, 0, 0))
    meta = {"cellW": cell_w, "cellH": cell_h, "frames": len(frames),
            "baselineY": cell_h - args.baseline_pad, "scale": round(scale, 4),
            "anchor": args.anchor, "perFrame": []}
    for i, (name, content, bbox) in enumerate(frames):
        if scale != 1.0:
            content = content.resize(
                (max(1, round(content.width * scale)),
                 max(1, round(content.height * scale))), Image.LANCZOS)
        x0 = i * cell_w
        px = x0 + (cell_w - content.width) // 2
        if args.anchor == "foot-center":
            py = cell_h - args.baseline_pad - content.height
        else:
            py = (cell_h - content.height) // 2
        sheet.alpha_composite(content, (px, py))
        meta["perFrame"].append({"file": name, "x": px - x0, "y": py,
                                 "w": content.width, "h": content.height})

    out = Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    sheet.save(out)
    meta_path = out.with_suffix(".json")
    meta_path.write_text(json.dumps(meta, ensure_ascii=False, indent=2),
                         encoding="utf-8")
    print(f"[done] {out} ({sheet.width}x{sheet.height}) + {meta_path}")
    print("验收: 把 sheet 叠在深岩青 #0E2029 与纯白两种底上各看一遍边缘; "
          "再按 cellW 切帧 8-12fps 播放查脚底是否跳动。")


if __name__ == "__main__":
    main()
