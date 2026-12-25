#!/usr/bin/env python3
"""Generate compact UTF-8 subset alpha-bitmap font header for Recovery minui."""
import argparse
import os
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

ROOT = os.environ.get("TOP", str(Path(__file__).resolve().parents[3]))
FONT_TTC = os.path.join(ROOT, "external/noto-fonts/notosanscjk/NotoSansCJK-Regular.ttc")
TTC_INDEX = 2  # Noto Sans CJK SC
SYS_FONT_PNG = os.path.join(ROOT, "out/target/product/kirby/recovery/root/res/images/font.png")
MENU_FONT_PNG = os.path.join(ROOT, "out/target/product/kirby/recovery/root/res/images/font_menu.png")
I18N_CPP = os.path.join(ROOT, "bootable/recovery/recovery_ui/i18n.cpp")
OUT_H = os.path.join(ROOT, "bootable/recovery/minui/i18n_font_data.h")
PREVIEW_PNG = os.environ.get("PREVIEW_PNG", "")


def measure_ascii_baseline(png_path):
    im = Image.open(png_path).convert("L")
    cell_w = im.width // 96
    cell_h = im.height // 2
    idx = ord("H") - 0x20
    crop = im.crop((idx * cell_w, 0, (idx + 1) * cell_w, cell_h))
    bbox = crop.getbbox()
    top_y = bbox[1] if bbox else 4
    base_y = bbox[3] if bbox else cell_h - 6
    cap_h = base_y - top_y
    return im, cell_w, cell_h, base_y, cap_h


def collect_codepoints():
    cps = set()
    cps.add(0x0401)  # Ё
    cps.add(0x0451)  # ё
    for cp in range(0x0410, 0x0450):
        cps.add(cp)
    for ch in "«»—–…，。？！：；（）【】、·「」“”":
        cps.add(ord(ch))
    with open(I18N_CPP, "r", encoding="utf-8") as f:
        src = f.read()
    for ch in src:
        if ord(ch) >= 0x80:
            cps.add(ord(ch))
    return sorted(cps)


def is_cjk_wide(cp):
    return (
        (0x2E80 <= cp <= 0x9FFF)
        or (0xFF00 <= cp <= 0xFFEF)
        or (0x3000 <= cp <= 0x303F)
        or (cp in (0x2014, 0x2026))
    )


def choose_group_metrics(cps_group, cell_h, ascii_base, max_sz):
    """Pick the largest font size & near-ASCII baseline so ZERO glyphs clip."""
    if not cps_group:
        return max_sz, ascii_base, (0, 0)
    base_candidates = [ascii_base, ascii_base + 1, ascii_base - 1]
    pad_x, pad_y = 16, 16
    for sz in range(max_sz, 11, -1):
        font = ImageFont.truetype(FONT_TTC, sz, index=TTC_INDEX)
        # Measure actual inked extents relative to baseline (anchor='ls')
        min_rel_y = 999
        max_rel_y = -999
        for cp in cps_group:
            bb = font.getbbox(chr(cp), anchor="ls")
            if not bb:
                continue
            if bb[1] < min_rel_y:
                min_rel_y = bb[1]
            if bb[3] > max_rel_y:
                max_rel_y = bb[3]
        if min_rel_y > max_rel_y:
            return sz, ascii_base, (0, 0)
        for base_y in base_candidates:
            y_top = base_y + min_rel_y
            y_bot = base_y + max_rel_y
            if y_top >= 1 and y_bot <= cell_h - 1:
                return sz, base_y, (y_top, y_bot)
    raise RuntimeError(f"Could not fit glyph group into cell_h={cell_h} without clipping")


def rasterize_tier(cps, ascii_png_path):
    _, cell_w, cell_h, ascii_base, cap_h = measure_ascii_baseline(ascii_png_path)
    cjk_cps = [cp for cp in cps if is_cjk_wide(cp)]
    other_cps = [cp for cp in cps if not is_cjk_wide(cp)]

    cjk_sz, cjk_base, cjk_span = choose_group_metrics(cjk_cps, cell_h, ascii_base, cell_h)
    oth_sz, oth_base, oth_span = choose_group_metrics(other_cps, cell_h, ascii_base, cell_h)
    cjk_font = ImageFont.truetype(FONT_TTC, cjk_sz, index=TTC_INDEX)
    oth_font = ImageFont.truetype(FONT_TTC, oth_sz, index=TTC_INDEX)

    print(
        f"Tier {os.path.basename(ascii_png_path)}: cell={cell_w}x{cell_h} ascii_base={ascii_base} cap_h={cap_h} | "
        f"CJK sz={cjk_sz} base={cjk_base} y=[{cjk_span[0]}..{cjk_span[1]}] | "
        f"OTHER sz={oth_sz} base={oth_base} y=[{oth_span[0]}..{oth_span[1]}]"
    )

    glyphs = []
    alpha_blob = bytearray()
    pad_x, pad_y = 16, 16
    canvas_w = cell_h * 2 + pad_x * 2
    canvas_h = cell_h + pad_y * 2
    clipped = 0

    for cp in cps:
        ch = chr(cp)
        wide = is_cjk_wide(cp)
        font = cjk_font if wide else oth_font
        base_y = cjk_base if wide else oth_base

        adv_f = font.getlength(ch)
        if wide:
            adv = max(int(round(adv_f)), int(round(cell_h * 0.90)))
            draw_x = max(0.0, (adv - adv_f) / 2.0)
        else:
            adv = max(int(round(adv_f)), 1)
            if cp == 0x2013:
                adv = max(adv, cell_w // 2)
            draw_x = 0.0

        im = Image.new("L", (canvas_w, canvas_h), 0)
        d = ImageDraw.Draw(im)
        d.text((draw_x + pad_x, base_y + pad_y), ch, fill=255, font=font, anchor="ls")
        bbox = im.getbbox()
        if not bbox:
            glyphs.append((cp, 0, 0, 0, 0, 0, adv))
            continue

        x0, y0, x1, y1 = bbox
        out_x0 = x0 - pad_x
        out_y0 = y0 - pad_y
        crop_w = x1 - x0
        crop_h = y1 - y0

        if out_x0 < 0:
            out_x0 = 0
            adv = max(adv, crop_w)
        if adv < out_x0 + crop_w:
            adv = out_x0 + crop_w

        if out_y0 < 0 or out_y0 + crop_h > cell_h:
            clipped += 1
            print(f"  ERROR CLIPPED cp=U+{cp:04X} ({ch}) oy={out_y0} h={crop_h} cell_h={cell_h}")

        assert 0 <= out_y0 and out_y0 + crop_h <= cell_h, (
            f"Glyph U+{cp:04X} ({ch}) clipped vertically: oy={out_y0}, h={crop_h}, cell_h={cell_h}"
        )
        assert 0 <= out_x0 and out_x0 + crop_w <= adv, (
            f"Glyph U+{cp:04X} ({ch}) overflows advance: ox={out_x0}, w={crop_w}, adv={adv}"
        )

        crop = im.crop((x0, y0, x1, y1))
        data = crop.tobytes()
        offset_idx = len(alpha_blob)
        alpha_blob.extend(data)
        glyphs.append((cp, offset_idx, crop_w, crop_h, out_x0, out_y0, adv))

        if cp == 0x91CD:
            print(f"  U+91CD '重' metrics: w={crop_w} h={crop_h} ox={out_x0} oy={out_y0} adv={adv}")

    assert clipped == 0, f"Found {clipped} clipped glyphs!"
    print(f"  clipped=0 across all {len(glyphs)} glyphs")
    return cell_w, cell_h, glyphs, bytes(alpha_blob)


def emit_header(sys_tier, menu_tier):
    def fmt_glyphs(name, glyphs):
        lines = [f"static constexpr I18nGlyph {name}[] = {{"]
        for cp, off, w, h, ox, oy, adv in glyphs:
            lines.append(f"    {{0x{cp:04x}, {off}u, {w}, {h}, {ox}, {oy}, {adv}}},")
        lines.append("};")
        return "\n".join(lines)

    def fmt_blob(name, blob):
        lines = [f"static constexpr uint8_t {name}[] = {{"]
        for i in range(0, len(blob), 20):
            chunk = ", ".join(f"{b}" for b in blob[i:i+20])
            lines.append(f"    {chunk},")
        lines.append("};")
        return "\n".join(lines)

    _, _, sglyphs, sblob = sys_tier
    _, _, mglyphs, mblob = menu_tier
    content = f"""// Auto-generated by bootable/recovery/minui/gen_i18n_font.py. Do not edit manually.
#pragma once

#include <stddef.h>
#include <stdint.h>

namespace minui_i18n {{

struct I18nGlyph {{
  uint32_t codepoint;
  uint32_t offset;
  uint8_t width;
  uint8_t height;
  int8_t offset_x;
  int8_t offset_y;
  uint8_t advance;
}};

{fmt_blob("kSysAlpha", sblob)}

{fmt_glyphs("kSysGlyphs", sglyphs)}

static constexpr size_t kSysGlyphCount = {len(sglyphs)};

{fmt_blob("kMenuAlpha", mblob)}

{fmt_glyphs("kMenuGlyphs", mglyphs)}

static constexpr size_t kMenuGlyphCount = {len(mglyphs)};

}}  // namespace minui_i18n
"""
    with open(OUT_H, "w", encoding="utf-8", newline="\n") as f:
        f.write(content)
    print(f"WROTE {OUT_H}: glyphs={len(sglyphs)} sys_alpha={len(sblob)}B menu_alpha={len(mblob)}B total_alpha={len(sblob)+len(mblob)}B")


def render_preview(sys_tier, menu_tier):
    os.makedirs(os.path.dirname(PREVIEW_PNG), exist_ok=True)
    sim = Image.open(SYS_FONT_PNG).convert("L")
    mim = Image.open(MENU_FONT_PNG).convert("L")
    W, H = 1200, 680
    out = Image.new("RGB", (W, H), (18, 20, 24))
    draw = ImageDraw.Draw(out)

    def draw_mixed_line(img, ascii_im, tier, x, y, text, color, draw_boxes=False):
        cw, ch, glyphs, blob = tier
        gmap = {g[0]: g for g in glyphs}
        d = ImageDraw.Draw(img)
        for c in text:
            cp = ord(c)
            if 0x20 <= cp <= 0x7E:
                idx = cp - 0x20
                crop = ascii_im.crop((idx * cw, 0, (idx + 1) * cw, ch))
                layer = Image.new("RGB", (cw, ch), color)
                img.paste(layer, (x, y), crop)
                if draw_boxes:
                    d.rectangle([x, y, x + cw - 1, y + ch - 1], outline=(55, 65, 80))
                x += cw
            elif cp in gmap:
                _, off, gw, gh, ox, oy, adv = gmap[cp]
                if gw > 0 and gh > 0:
                    crop = Image.frombytes("L", (gw, gh), blob[off:off + gw * gh])
                    layer = Image.new("RGB", (gw, gh), color)
                    img.paste(layer, (x + ox, y + oy), crop)
                if draw_boxes:
                    d.rectangle([x, y, x + adv - 1, y + ch - 1], outline=(55, 65, 80))
                x += adv

    samples_menu = [
        ("立即重启系统  |  应用更新  |  ADB Sideload 刷入", (235, 240, 248)),
        ("恢复出厂设置  |  高级选项  |  槽位 A / 槽位 B", (142, 202, 255)),
        ("Перезагрузить систему  |  Установка через ADB", (235, 240, 248)),
        ("ЙЁДЦЩрцущф  |  Reboot to bootloader", (252, 211, 77)),
    ]
    y = 20
    for txt, col in samples_menu:
        draw_mixed_line(out, mim, menu_tier, 24, y, txt, col, draw_boxes=True)
        y += 60

    samples_sys = [
        "版本：12.14  |  设备代号：kirby  |  当前活动槽位：a",
        '请在电脑端执行 "adb sideload <文件名>" 发送要刷入的更新包...',
        "Версия: 12.14  |  Устройство: kirby  |  Активный слот: a",
        "ЙЁДЦЩрцущф  «»—–…，。？！：；（）【】、·「」“”",
    ]
    y += 14
    for txt in samples_sys:
        draw_mixed_line(out, sim, sys_tier, 24, y, txt, (190, 200, 215), draw_boxes=False)
        y += 40

    # 2x zoom crop of "立即重启系统" and "恢复出厂设置" rendered from baked menu glyphs
    zoom_src = Image.new("RGB", (540, 56), (18, 20, 24))
    draw_mixed_line(zoom_src, mim, menu_tier, 8, 4, "立即重启系统  恢复出厂设置", (255, 255, 255), draw_boxes=True)
    zoomed = zoom_src.resize((zoom_src.width * 2, zoom_src.height * 2), Image.NEAREST)
    draw.text((24, y + 18), "2x ZOOM baked MENU(48) glyphs (verify top stroke of 重, 立, 启, 系, 复):", fill=(250, 204, 21))
    out.paste(zoomed, (24, y + 40))

    out.save(PREVIEW_PNG)
    print(f"WROTE preview: {PREVIEW_PNG}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--preview", default=PREVIEW_PNG, help="Optional output path for preview PNG")
    args = parser.parse_args()
    cps = collect_codepoints()
    print(f"Total unique non-ASCII codepoints: {len(cps)}")
    sys_tier = rasterize_tier(cps, SYS_FONT_PNG)
    menu_tier = rasterize_tier(cps, MENU_FONT_PNG)
    emit_header(sys_tier, menu_tier)
    if args.preview:
        globals()["PREVIEW_PNG"] = args.preview
        render_preview(sys_tier, menu_tier)


if __name__ == "__main__":
    main()
