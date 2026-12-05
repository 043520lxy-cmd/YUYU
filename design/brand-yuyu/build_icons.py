"""根据原始图标素材生成余屿（YUYU）Android 应用图标与品牌资源。"""
from collections import deque
from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[2]
BRAND_DIR = Path(__file__).resolve().parent
SRC = BRAND_DIR / "yuyu_icon_source.jpg"
RES = ROOT / "app" / "src" / "main" / "res"

BG_RGB = (253, 244, 236)  # #FDF4EC
ADAPTIVE_SCALE = 0.60  # 将 1024×1024 主视觉缩放到 108dp 画布的 60%，兼顾圆角矩形与圆形裁切安全区


def clean_master(src_path: Path) -> Image.Image:
    """去除原始 JPG 四角黑色圆角遮罩，生成无缝铺满底色的 1024×1024 RGB 母图。"""
    im = Image.open(src_path).convert("RGB")
    w, h = im.size
    px = im.load()

    exterior = [[False] * w for _ in range(h)]
    q: deque[tuple[int, int]] = deque()
    for cx, cy in ((0, 0), (w - 1, 0), (0, h - 1), (w - 1, h - 1)):
        exterior[cy][cx] = True
        q.append((cx, cy))

    def is_corner_exterior(r: int, g: int, b: int) -> bool:
        dist_bg = abs(r - BG_RGB[0]) + abs(g - BG_RGB[1]) + abs(b - BG_RGB[2])
        is_red_art = (r - b) > 35
        return (not is_red_art) and (dist_bg > 22)

    while q:
        x, y = q.popleft()
        for nx, ny in ((x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1)):
            if 0 <= nx < w and 0 <= ny < h and not exterior[ny][nx]:
                if is_corner_exterior(*px[nx, ny]):
                    exterior[ny][nx] = True
                    q.append((nx, ny))

    # 向内轻度膨胀 2px，清除四角抗锯齿灰边
    for _ in range(2):
        to_add: list[tuple[int, int]] = []
        for y in range(h):
            for x in range(w):
                if not exterior[y][x]:
                    r, g, b = px[x, y]
                    if (r - b) <= 30 and any(
                        0 <= nx < w and 0 <= ny < h and exterior[ny][nx]
                        for nx, ny in ((x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1))
                    ):
                        to_add.append((x, y))
        for x, y in to_add:
            exterior[y][x] = True

    cleaned = im.copy()
    cpx = cleaned.load()
    for y in range(h):
        for x in range(w):
            if exterior[y][x]:
                cpx[x, y] = BG_RGB
            else:
                r, g, b = cpx[x, y]
                if (
                    abs(r - BG_RGB[0]) <= 12
                    and abs(g - BG_RGB[1]) <= 12
                    and abs(b - BG_RGB[2]) <= 12
                ):
                    cpx[x, y] = BG_RGB
    return cleaned


def extract_foreground_and_monochrome(master: Image.Image) -> tuple[Image.Image, Image.Image]:
    """从母图提取透明底前景图（保留建筑/书本原色）与单色剪影图（供 Android 13+ 主题图标）。"""
    w, h = master.size
    mpx = master.load()

    # 计算每个像素与米白背景的色差，得到平滑抗锯齿 alpha
    # 红砖建筑像素的色差明显，背景色差为 0
    fg = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    mono = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    fpx = fg.load()
    mono_px = mono.load()

    br, bg, bb = BG_RGB
    for y in range(h):
        for x in range(w):
            r, g, b = mpx[x, y]
            # 使用红蓝通道差 + 亮度差平滑估计覆盖率
            diff = max(abs(r - br), abs(g - bg), abs(b - bb))
            if diff <= 10:
                continue
            # 覆盖率：diff>=48 视为 100% 不透明，10..48 平滑过渡
            alpha_f = min(1.0, max(0.0, (diff - 10) / 38.0))
            a = int(round(alpha_f * 255))
            # 反解与米白底混合前的真实前景色，消除边缘白边
            if alpha_f > 0.05:
                fr = int(round(min(255, max(0, (r - br * (1.0 - alpha_f)) / alpha_f))))
                fg_c = int(round(min(255, max(0, (g - bg * (1.0 - alpha_f)) / alpha_f))))
                fb = int(round(min(255, max(0, (b - bb * (1.0 - alpha_f)) / alpha_f))))
            else:
                fr, fg_c, fb = r, g, b
            fpx[x, y] = (fr, fg_c, fb, a)
            mono_px[x, y] = (255, 255, 255, a)

    return fg, mono


def place_centered(src: Image.Image, canvas_size: int, scale: float, bg: tuple[int, int, int, int] = (0, 0, 0, 0)) -> Image.Image:
    """将方形图按比例居中放置到 canvas_size×canvas_size 画布中（微调垂直居中）。"""
    target = max(1, round(canvas_size * scale))
    resized = src.resize((target, target), Image.LANCZOS)
    canvas = Image.new("RGBA", (canvas_size, canvas_size), bg)
    dx = (canvas_size - target) // 2
    # 原图视觉中心略偏上约 1%，轻微下移使时钟塔尖与底书整体平衡
    dy = (canvas_size - target) // 2 + round(canvas_size * 0.006)
    canvas.alpha_composite(resized, (dx, dy))
    return canvas


def render_legacy_icon(master: Image.Image, size: int, mask: str | None) -> Image.Image:
    """生成 4 倍超采样的传统图标（圆角方形、圆形或全幅方形）。"""
    big = size * 4
    if mask == "circle":
        # 圆形裁切时略微缩小留白，避免书本两侧翼角贴边
        base = place_centered(master.convert("RGBA"), big, 0.87, BG_RGB + (255,))
    else:
        base = master.convert("RGBA").resize((big, big), Image.LANCZOS)

    if mask:
        m = Image.new("L", (big, big), 0)
        d = ImageDraw.Draw(m)
        if mask == "circle":
            d.ellipse((0, 0, big - 1, big - 1), fill=255)
        elif mask == "rounded":
            d.rounded_rectangle((0, 0, big - 1, big - 1), radius=round(big * 0.225), fill=255)
        base.putalpha(m)

    return base.resize((size, size), Image.LANCZOS)


def main() -> None:
    master = clean_master(SRC)
    fg, mono = extract_foreground_and_monochrome(master)

    # 保存品牌母图与商店图标
    master.save(BRAND_DIR / "yuyu_icon_1024.png")
    render_legacy_icon(master, 512, None).save(BRAND_DIR / "yuyu_play_store_512.png")
    render_legacy_icon(master, 512, "rounded").save(BRAND_DIR / "yuyu_logo.png")

    # 自适应图标前景层与单色层（108dp 基准画布）
    for bucket, px in {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}.items():
        d = RES / f"drawable-{bucket}"
        d.mkdir(parents=True, exist_ok=True)
        place_centered(fg, px, ADAPTIVE_SCALE).save(d / "ic_launcher_foreground.png")
        place_centered(mono, px, ADAPTIVE_SCALE).save(d / "ic_launcher_monochrome.png")

    # 传统启动图标（48dp 基准画布）
    for bucket, px in {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}.items():
        d = RES / f"mipmap-{bucket}"
        d.mkdir(parents=True, exist_ok=True)
        render_legacy_icon(master, px, "rounded").save(d / "ic_launcher.png")
        render_legacy_icon(master, px, "circle").save(d / "ic_launcher_round.png")

    # 应用内展示图标与商店 512px 图标
    nodpi = RES / "drawable-nodpi"
    nodpi.mkdir(parents=True, exist_ok=True)
    render_legacy_icon(master, 384, "rounded").save(nodpi / "ic_yuyu_logo.png")
    render_legacy_icon(master, 512, None).save(nodpi / "ic_launcher_playstore.png")

    print("YUYU icons generated successfully.")


if __name__ == "__main__":
    main()
