# 《地穹之上》VFX 序列帧与写实音频资产清单及版权署名说明（v0.7.0）

> **仓库可见性与使用边界（重要）**
> 本目录接入的高精手绘 RGBA 序列帧（位于 `src/main/resources/assets/vfx/`）均来源于作者明确授权用于个人及商业成品游戏的免费资产包 / Free Sampler（渲染层统一采用纯 `BlendMode.SRC_OVER`，绝不使用 `BlendMode.ADD` / `BlendMode.SCREEN`）。
> 根据各原始作者许可证条款，**允许在《地穹之上》成品游戏及团队内部研发中使用与二次裁切调色，但禁止将素材源文件作为独立素材包公开发布、再分发或转售**。
> 因此**本游戏仓库须保持私有（Private）**；若将来计划公开发布代码仓库，请预先替换为 CC0 / CC BY 4.0 备选素材或单独取得公开再分发授权。

## 已接入 9 套 1×N 正方形横排 RGBA 序列帧总表

| 资源路径（`src/main/resources/assets/`） | 战斗用途 | 帧数 N | 单帧尺寸 | 混合模式 | 作者 / 来源 | 协议与署名要求 |
| :--- | :--- | :---: | :---: | :---: | :--- | :--- |
| `vfx/vfx_heat_pillar.png` | 白垩热熔弹 (`PURIFY_HEAT`) | 4 | 512×512 | `BlendMode.SRC_OVER` | **项目组定制火山烈焰火柱（v0.7.0 升级）**<br>（原 12 帧 Dolkyns *Fire VFX Pack* 备选留存于 `assets_raw/muse_vfx_backups/`） | 项目组原创预处理透明 RGBA；若切换回备选 12 帧须保留署名：`Fire VFX assets by Dolkyns` |
| `vfx/vfx_spore_burst.png` | 苔庭孢子网 (`SPORE_SLOW`) | 8 | 256×256 | `BlendMode.SRC_OVER` | **SovDigital** — *Free Ambient Effects* (`toxic_gas`)<br>https://sovdigital.itch.io/free-ambient-effects | 免费游戏商用许可（禁单独再分发素材）；建议署名：`Effects by SovDigital` |
| `vfx/vfx_sonic_blast.png` | 地穹声波雷 (`SONIC_STUN`) & `[T]` 声波打断 | 12 | 256×256 | `BlendMode.SRC_OVER` | **Dolkyns** — *Electric VFX Pack* (`Electric_Shockwave_Effect / Ice_Blue_Turquoise`)<br>https://dolkyns.itch.io/electric-vfx-pack | 免费游戏商用许可（禁单独再分发素材）；建议署名：`Electric VFX assets by Dolkyns` |
| `vfx/vfx_gale_slash.png` | 回廊风压壁 (`GALE_KNOCKBACK`) | 12 | 512×512 | `BlendMode.SRC_OVER` | **diwa2100** — *Cartoon Elemental Slashes 24 VFX* (`wind_horizontal_slash` Free Sample)<br>https://diwa2100.itch.io/cartoon-elemental-slashes-24-vfx | Free Pack 个人/商用游戏许可（禁单独再分发）；建议署名：`VFX by diwa2100` |
| `vfx/vfx_arc_wave.png` | 阿锈 `[E/U]` 穿透月牙剑气（朝右循环） | 6 | 256×256 | `BlendMode.SRC_OVER` | **Worlds Without End** — *Combat VFX 100 Animated Effects* (`Demo 20 Vol 2 · 01_01_quick_cut_0`)<br>https://worldswithoutend.itch.io/combat-vfx-100-animated-effects | Free Sampler 成品游戏许可（禁单独再分发）；建议署名：`Combat VFX by Worlds Without End` |
| `vfx/vfx_hit_impact.png` | 近战普通命中斜向斩花 | 6 | 256×256 | `BlendMode.SRC_OVER` | **Worlds Without End** — *Combat VFX 100 Animated Effects* (`Demo 20 Vol 2 · 02_02_sword_hit_0`)<br>https://worldswithoutend.itch.io/combat-vfx-100-animated-effects | Free Sampler 成品游戏许可（禁单独再分发）；建议署名：`Combat VFX by Worlds Without End` |
| `vfx/vfx_break_impact.png` | 破绽暴击 (`BreakStrikeTriggered`) / 铁壁弹反金色星环爆花 | 8 | 256×256 | `BlendMode.SRC_OVER` | **nashbde** — *IMPACT Combat VFX* (`Free 6 · I037 Golden Reversal`)<br>https://nashbde.itch.io/impact-combat-vfx | Free Pack 个人/商用许可（禁单独再分发）；**必须署名：`IMPACT by nashbde`** |
| `vfx/vfx_proj_fire.png` | 敌方陨火 / 熔核彗星弹 (`ENEMY_SCORCH` / `BOSS_ASH_FAN`，朝左循环) | 8 | 256×256 | `BlendMode.SRC_OVER` | **SEAMPROOF** — *Free VFX Sampler* (`fireball loose_512`)<br>https://seamproof.itch.io/free-vfx-sampler | 免费商用许可（禁单独再分发）；建议署名：`VFX by SEAMPROOF` |
| `vfx/vfx_proj_acid.png` | 敌方毒液漩涡球 / 共鸣环弹 (`ENEMY_ACID` / `ENEMY_RING_ORB`，朝左循环) | 8 | 256×256 | `BlendMode.SRC_OVER` | **KanaWorks_AI** — *KanaWorks Sakuga VFX* (`assets/poison/poison_projectile_01`)<br>https://github.com/kanaworksai-hue/kanaworks-sakuga-vfx | KanaWorks_AI VFX Asset License（个人/商用免费，年营收 <100 万美元，禁单独再分发）；**必须署名：`VFX: KanaWorks_AI (@KanaWorks_AI)`** |

## 已接入写实音效与原创配乐署名（v0.7.0，`src/main/resources/assets/audio/`）

### 1. 第三方写实音效署名（14 条 `44.1kHz / 16-bit PCM WAV`）

- Sound effects: "Fire impact 1", "Wind effects 5" by **ViRiX Dreamcore (David Mckee)** www.soundcloud.com/virix, via OpenGameArt.org, licensed under **CC BY 3.0** (https://creativecommons.org/licenses/by/3.0/). Trimmed and loudness-normalized.
- Sound effect: "Rumble/explosion" by **Michel Baradari** (apollo-music.de), via OpenGameArt.org, licensed under **CC BY 3.0** (https://creativecommons.org/licenses/by/3.0/). Layered, trimmed and loudness-normalized.
- Additional CC0 sound effects by **artisticdude**, **bart**, **qubodup** and **Kenney** (www.kenney.nl) via OpenGameArt.org (**CC0**, no attribution required).

### 2. 原创配乐（5 首 Lyria 4 无损 BGM，`44.1kHz / 16-bit PCM WAV`，`-16 LUFS`）

- `audio/bgm_underground_menu.wav` — *Echoes of the Deep*（主菜单 / 选关 / 博物志 / 战绩 / 后台）
- `audio/bgm_ash_plain_battle.wav` — *Ashfall Skirmish*（1-1 灰井出口）
- `audio/bgm_glass_highway.wav` — *Vitrified Run*（1-2 玻璃化公路）
- `audio/bgm_boss_tide_throat.wav` — *Subterranean Leviathan*（1-3 潮喉沙渊 Boss 战）
- `audio/bgm_victory_ending.wav` — *Dawn Over Ruins*（通关胜利 / 三结局结语）

## 游戏致谢文案（可直接用于关于页 / 答辩手册）

- **必须保留署名**：
  - `IMPACT by nashbde`
  - `VFX: KanaWorks_AI (@KanaWorks_AI)`
  - `Sound effects: "Fire impact 1", "Wind effects 5" by ViRiX Dreamcore (David Mckee) www.soundcloud.com/virix, via OpenGameArt.org, licensed under CC BY 3.0`
  - `Sound effect: "Rumble/explosion" by Michel Baradari (apollo-music.de), via OpenGameArt.org, licensed under CC BY 3.0`
- **联合致谢作者**：
  - `Dolkyns`（Fire & Electric VFX Packs）
  - `SovDigital`（Free Ambient Effects）
  - `diwa2100`（Cartoon Elemental Slashes）
  - `Worlds Without End`（Combat VFX Sampler）
  - `SEAMPROOF`（Free VFX Sampler）
  - `artisticdude`, `bart`, `qubodup`, `Kenney (www.kenney.nl)`（CC0 Sound Effects via OpenGameArt.org）

> 注：本项目保持私有仓库开发与内部分发，不向公开素材站或公开仓库再分发原始 VFX 素材文件。
