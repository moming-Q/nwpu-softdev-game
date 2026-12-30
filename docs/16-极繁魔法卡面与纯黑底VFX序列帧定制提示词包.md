# 《地穹之上》极繁主义魔法卡面 & 纯黑底 VFX 序列帧定制提示词包

> **用途**：供用户用 Nano Banana 3 / Flow Pro（换号或明日额度重置后）直接定制最后 2 块“商业独游皇冠资产”——**4 张极繁主义塔罗魔法卡面 + 1 张雕花边框 + 6 张纯黑底 `#000000` 暗黑厚涂 VFX 序列帧**。  
> **最大爽点**：所有 VFX 序列帧全部生成在 **纯黑底 `#000000`** 上，代码端已启用硬件加速 **`BlendMode.ADD / SCREEN`**，**一张图都不用抠背**，下载直接扔进 `src/main/resources/assets/vfx/` 立刻自带真实 HDR 辉光与柔和烟边！

---

## 一、极繁主义魔法卡面（Nano Banana 3 · 比例 `2:3` 竖版 · 放 `assets/cards/`）

> **画风锚定**：《重返未来：1999》Art Nouveau 炼金塔罗 × 暗黑废土金属蚀刻（暗金细线、极繁巴洛克/哥特纹饰、手绘厚涂中央插画，**严禁生成文字和数字**，卡名和等级由程序清晰叠加）。

### 1. 白垩热熔弹 → `card_heat.png`
```text
Ornate maximalist dark fantasy tarot magic card illustration, vertical 2:3 full-bleed artwork, inspired by Reverse: 1999 Art Nouveau alchemy and Dark Souls gothic metalwork. Intricate antique tarnished gold filigree border framing a dramatic painterly center scene: an incandescent molten white-gold solar crucible erupting in fierce amber-orange flames and floating ash embers inside dark obsidian industrial arches. Rich weathered parchment and blackened bronze ornamentation, celestial astrolabe corners, deep charcoal shadows (#0A0E12) contrasting glowing molten amber (#FF9F43) and incandescent ivory core (#FFF6E8). High-density museum-grade illustration, ZERO text, ZERO letters, ZERO numbers, ZERO watermarks.
```

### 2. 苔庭孢子网 → `card_spore.png`
```text
Ornate maximalist dark fantasy tarot magic card illustration, vertical 2:3 full-bleed artwork, inspired by Reverse: 1999 Art Nouveau botanical occultism and Darkest Dungeon gothic etching. Intricate tarnished brass and thorny ivy filigree border framing a dramatic painterly center scene: a bioluminescent emerald spore chalice overflowing with glowing toxic jade mist, tangled subterranean mycelium vines, and floating luminous spore motes over cracked dark stone. Deep obsidian-teal shadows (#0A1614) contrasting eerie vibrant bioluminescent emerald (#4ADE80) and pale bone-white spores. High-density museum-grade illustration, ZERO text, ZERO letters, ZERO numbers, ZERO watermarks.
```

### 3. 地穹声波雷 → `card_sonic.png`
```text
Ornate maximalist dark fantasy tarot magic card illustration, vertical 2:3 full-bleed artwork, inspired by Reverse: 1999 Art Nouveau occult mechanics and Hollow Knight mystical relics. Intricate weathered silver-gold geometric filigree border framing a dramatic painterly center scene: a towering gothic brass resonance tuning fork and cracked acoustic bell unleashing concentric glowing electric-cyan shockwaves and jagged lightning arcs through shattered cathedral air. Deep abyssal slate shadows (#0A121C) contrasting piercing cyan-sky resonance energy (#38BDF8) and bright white core flares. High-density museum-grade illustration, ZERO text, ZERO letters, ZERO numbers, ZERO watermarks.
```

### 4. 回廊风压壁 → `card_gale.png`
```text
Ornate maximalist dark fantasy tarot magic card illustration, vertical 2:3 full-bleed artwork, inspired by Reverse: 1999 Art Nouveau tarot and Sekiro ink-wash tempest art. Intricate aged silver and wind-etched bronze filigree border framing a dramatic painterly center scene: twin razor-sharp crescent gale wind blades spiraling around an ancient broken windmill vane, sweeping silver-cyan air currents, torn banners, and ash dust in a violent cyclone. Deep steel-ink shadows (#0C141A) contrasting luminous pale ice-cyan wind ribbons (#C8F6FF) and sharp white motion streaks. High-density museum-grade illustration, ZERO text, ZERO letters, ZERO numbers, ZERO watermarks.
```

---

## 二、纯黑底 `#000000` 暗黑厚涂 VFX 序列帧（Nano Banana 3 · 比例 `16:9` · 放 `assets/vfx/`）

> **核心秘籍**：全部要求 **纯黑无杂色背景 `#000000` + 4 帧水平均分（1×4 横排）**！  
> 下载后无需复杂抠图，只需一键裁成 `2048×512`（4 格每格 `512×512`）并压黑低噪点即可通过 JavaFX `BlendMode.ADD` 完美透明叠光！

### 1. 白垩热熔弹火柱爆发 → `vfx_heat_pillar.png`（4 帧横排，`ADD`）
```text
2D game VFX flipbook sprite sheet, strictly 4 frames arranged in a single horizontal row (4 columns x 1 row) with equal spacing, isolated on a PURE SOLID PITCH BLACK background (#000000) for additive blending. High-impact dark-painterly stylized anime flame pillar eruption (Hades and Sekiro VFX style): Frame 1 ground ignition spark flare, Frame 2 roaring vertical jagged amber-orange fire column bursting upward, Frame 3 peak incandescent white-gold inferno plume with flying cinders and swirling fiery arcs, Frame 4 dissipating glowing embers and soft fading flame wisps. Crisp dramatic hand-painted fire strokes, glowing bright core fading cleanly to pure black edges, ZERO ground plane, ZERO grid lines, ZERO text, ZERO UI.
```

### 2. 苔庭孢子毒雾爆发 → `vfx_spore_burst.png`（4 帧横排，`SCREEN` / `ADD`）
```text
2D game VFX flipbook sprite sheet, strictly 4 frames arranged in a single horizontal row (4 columns x 1 row) with equal spacing, isolated on a PURE SOLID PITCH BLACK background (#000000) for screen/additive blending. Dark-fantasy hand-painted bioluminescent toxic spore burst (Hollow Knight and Hades VFX style): Frame 1 compact glowing emerald spore core swelling, Frame 2 explosive splash of organic billowing neon-jade toxic mist tendrils and glowing droplets, Frame 3 wide swirling ghostly emerald miasma cloud with floating luminous spore dust and thorny energy veins, Frame 4 softly fading emerald mist wisps and lingering glowing particles. Organic painterly brushwork (NO geometric hexagons, NO pixel art), edges fading seamlessly to pure black, ZERO grid lines, ZERO text.
```

### 3. 地穹声波雷震荡爆破 → `vfx_sonic_blast.png`（4 帧横排，`ADD`）
```text
2D game VFX flipbook sprite sheet, strictly 4 frames arranged in a single horizontal row (4 columns x 1 row) with equal spacing, isolated on a PURE SOLID PITCH BLACK background (#000000) for additive blending. High-impact stylized hand-painted acoustic shockwave explosion (Hades and Katana ZERO VFX style): Frame 1 intense blinding cyan-white implosion star core, Frame 2 violent expanding broken crescent sonic pressure rings with jagged electric-blue lightning arcs, Frame 3 wide shattering cyan-white shockwave blast with radial energy spikes, Frame 4 thin dissipating electric resonance ripples and fading cyan sparks. Dramatic sharp painterly energy strokes fading cleanly to pure black edges, ZERO grid lines, ZERO text.
```

### 4. 回廊风压壁月牙狂风斩 → `vfx_gale_slash.png`（4 帧横排，`ADD`）
```text
2D game VFX flipbook sprite sheet, strictly 4 frames arranged in a single horizontal row (4 columns x 1 row) with equal spacing, isolated on a PURE SOLID PITCH BLACK background (#000000) for additive blending. High-speed hand-painted tempest wind slash VFX facing RIGHT (Sekiro and Hades VFX style): Frame 1 tight coiled silver-cyan air vortex gathering, Frame 2 razor-sharp sweeping twin crescent wind blades lunging forward to the right with dynamic smear lines, Frame 3 wide tearing hurricane wave crest with bright white cutting edges and flying wind ribbons, Frame 4 wispy trailing silver air streaks fading out. Painterly ink-and-glow brushwork fading cleanly to pure black, ZERO grid lines, ZERO text.
```

### 5. 阿锈 `[E/U]` 穿透电弧月牙剑气 → `vfx_arc_wave.png`（4 帧横排循环，`ADD`）
```text
2D game VFX flipbook sprite sheet, strictly 4 frames arranged in a single horizontal row (4 columns x 1 row) with equal spacing, isolated on a PURE SOLID PITCH BLACK background (#000000) for additive blending. Looping flying horizontal crescent sword-wave projectile facing strictly RIGHT (Hollow Knight and Sekiro energy slash style): huge razor-sharp curved glowing cyan-white energy crescent blade with blazing electric-teal aura, dynamic painterly smear tail streaming backward to the left, and flickering sparks shifting smoothly across all 4 frames for seamless loop. Fierce iconic anime/dark-fantasy blade wave, fading cleanly to pure black edges, ZERO character, ZERO grid lines, ZERO text.
```

### 6. 敌方暗红陨火彗星弹（通用敌弹升级）→ `vfx_proj_fire.png`（4 帧横排循环，`ADD`）
```text
2D game VFX flipbook sprite sheet, strictly 4 frames arranged in a single horizontal row (4 columns x 1 row) with equal spacing, isolated on a PURE SOLID PITCH BLACK background (#000000) for additive blending. Looping hostile magic comet projectile flying strictly LEFT (Hades and Dark Souls hostile orb style): blinding ivory-white core wrapped in fierce crimson-red (#E5324B) painterly flames with a dynamic tapering fiery comet tail and fluttering embers streaming backward to the right, animating smoothly across 4 looping frames. Ultra-readable silhouette fading seamlessly to pure black edges, ZERO grid lines, ZERO text.
```

---

## 三、拿到图后的 10 秒零代码接入方式
1. 把 4 张卡面命名为 `card_heat.png`、`card_spore.png`、`card_sonic.png`、`card_gale.png` 发给本窗口（我帮你统一裁成清晰 2× 竖版塔罗尺寸）→ 放进 `src/main/resources/assets/cards/`；
2. 把黑底 VFX 横排图发给本窗口（我用 3 秒脚本自动均匀切 4 格、清理纯黑噪点底噪、锁中心导出 `2048×512`）→ 放进 `src/main/resources/assets/vfx/`，进游戏直接 `BlendMode.ADD` 满特效炸屏！
