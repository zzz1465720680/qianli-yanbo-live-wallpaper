# 分层画稿与生成提示词

《千里烟波》的实时场景由三层宋式青绿山水画稿叠加 OpenGL ES 3.0 着色器构成。以下三张 PNG 原图均由 GPT Image 2.6 生成，随后导出为 WebP 资源并配合环境/发光遮罩（`app/src/main/assets/art/`）用于手机端实时渲染。

---

## 1. 中景双屏长卷（`mid_scroll.png`）

- **用途**：主视觉长卷，无缝衔接锁屏、首页（江舟瀑布）与次页（松亭石桥远塔）。
- **比例**：`16:9`

```text
Museum-grade Northern Song Dynasty horizontal twin-scroll landscape painting in the restrained style of Wang Ximeng's A Thousand Li of Rivers and Mountains blended with Mi Fu misty ink wash. Mineral azurite blue-green, celadon, muted ochre-sienna rock highlights, delicate ink-wash brushwork on subtle silk texture. Soft neutral overcast even daylight, balanced atmospheric perspective. STRICT VERTICAL BANDS: top 25% across the entire width is completely clean uniform pale warm off-white empty silk sky (#F4F1E8), pure untouched negative space with zero mountains touching the top border; upper-mid 25% to 45% is soft pale misty valleys and faint receding celadon hills floating above a gentle horizontal white mist ribbon; lower-mid 45% to 78% is the hero twin-scroll landscape; bottom 78% to 100% is calm dark muted ink-celadon reflective river water. SEAMLESS HORIZONTAL TWIN-SCROLL COMPOSITION spanning continuously edge to edge: far-left bank (0%-15%) has mossy rocks, slender lakeside reeds and a simple weathered wooden mooring post; left-center (24%-38%) has a misty cliff with a whisper-thin silver waterfall thread above one tiny solitary covered Chinese wooden boat (wupeng boat) resting on calm reflective water; center corridor (38%-52%) is a graceful continuous S-curve misty river and soft cloud ribbon bridging left and right smoothly; right-center hero (52%-68%) features a sculpted mineral blue-green rocky peninsula with one leaning ancient Song pine tree and a miniature understated dark-tiled wooden waterside pavilion; right-mid (72%-82%) has a misty creek bend with a tiny low single-arch weathered stone footbridge and delicate sparse willow and subtle autumn-tinted ochre-maple accents; far-right distant cliff (86%-96%) shows a faint miniature ink-silhouette pagoda receding into pale mist. Full-bleed borderless painting, serene uninhabited natural landscape, clean empty upper sky. STRICT ZERO TEXT: no Chinese characters, no letters, no calligraphy, no red seals, no borders.
```

---

## 2. 远山层（`far_mountains.png`）

- **用途**：独立远景视差层，随左右翻页与陀螺仪倾角缓慢错动。
- **比例 / 背景**：`3:4`，透明底（RGBA）

```text
Minimalist Northern Song Dynasty distant mountain ridgeline background layer painted in very soft low-contrast ink wash and pale mineral celadon atmospheric haze on a completely transparent background. Top 38% across the entire width is completely empty transparent space. Spanning smoothly from the left edge to the right edge across the middle 38% to 70% are gently undulating, layered distant mineral blue-green and pale indigo-celadon mountain silhouettes with poetic misty horizon ridges. Lower 70% to 100% fades gently downward into soft translucent white mountain mist. Neutral soft overcast daylight, restrained atmospheric perspective, pure uninhabited distant peaks, borderless edge-to-edge composition. STRICT ZERO TEXT, no seals, no borders.
```

---

## 3. 近景框景层（`near_framing.png`）

- **用途**：四角松枝与芦苇近景视差层，增强 2.5D 纵深感。
- **比例 / 背景**：`1:1`，透明底（RGBA）

```text
Northern Song Dynasty ink-and-mineral-green botanical foreground framing asset sheet isolated on a completely transparent background, with a huge completely empty transparent center occupying over 75% of the canvas. Strictly four cleanly separated botanical motifs extending modestly inward from the four outer edges only: top-left corner has one delicate drooping Song pine bough with fine dark-jade pine needles; top-right corner has one sparse minimal wispy pine needle sprig; bottom-left corner has a small sparse cluster of slender lakeside reed blades rising modestly from the bottom-left corner; bottom-right corner has a small sparse cluster of slender lakeside reed blades and mossy twigs rising modestly from the bottom-right corner. Crisp feathery ink-wash brushwork, neutral soft overcast daylight, zero overlap between corners. STRICT ZERO TEXT, no seals, no borders.
```
