# 《地穹之上》VFX 序列帧资产清单与版权署名说明（v0.5.1）

> **仓库可见性与使用边界（重要）**
> 本目录接入的 9 套高精手绘 RGBA 序列帧（位于 `src/main/resources/assets/vfx/`）均来源于作者明确授权用于个人及商业成品游戏的免费资产包 / Free Sampler。
> 根据各原始作者许可证条款，**允许在《地穹之上》成品游戏及团队内部研发中使用与二次裁切调色，但禁止将素材源文件作为独立素材包公开发布、再分发或转售**。
> 因此**本游戏仓库须保持私有（Private）**；若将来计划公开发布代码仓库，请预先替换为 CC0 / CC BY 4.0 备选素材或单独取得公开再分发授权。

## 已接入 9 套 1×N 正方形横排 RGBA 序列帧总表

| 资源路径（`src/main/resources/assets/`） | 战斗用途 | 帧数 N | 单帧尺寸 | 混合模式 | 作者 / 来源 | 协议与署名要求 |
| :--- | :--- | :---: | :---: | :---: | :--- | :--- |
| `vfx/vfx_heat_pillar.png` | 白垩热熔弹 (`PURIFY_HEAT`) | 12 | 256×256 | `BlendMode.ADD` | **Dolkyns** — *Fire VFX Pack* (`14 Flame Geyser / Orange`)<br>https://dolkyns.itch.io/fire-vfx-pack-animated-2d-effects | 免费游戏商用许可（禁单独再分发素材）；建议署名：`Fire VFX assets by Dolkyns` |
| `vfx/vfx_spore_burst.png` | 苔庭孢子网 (`SPORE_SLOW`) | 8 | 256×256 | `BlendMode.SCREEN` | **SovDigital** — *Free Ambient Effects* (`toxic_gas`)<br>https://sovdigital.itch.io/free-ambient-effects | 免费游戏商用许可（禁单独再分发素材）；建议署名：`Effects by SovDigital` |
| `vfx/vfx_sonic_blast.png` | 地穹声波雷 (`SONIC_STUN`) & `[T]` 声波打断 | 12 | 256×256 | `BlendMode.ADD` | **Dolkyns** — *Electric VFX Pack* (`Electric_Shockwave_Effect / Ice_Blue_Turquoise`)<br>https://dolkyns.itch.io/electric-vfx-pack | 免费游戏商用许可（禁单独再分发素材）；建议署名：`Electric VFX assets by Dolkyns` |
| `vfx/vfx_gale_slash.png` | 回廊风压壁 (`GALE_KNOCKBACK`) | 12 | 512×512 | `BlendMode.ADD` | **diwa2100** — *Cartoon Elemental Slashes 24 VFX* (`wind_horizontal_slash` Free Sample)<br>https://diwa2100.itch.io/cartoon-elemental-slashes-24-vfx | Free Pack 个人/商用游戏许可（禁单独再分发）；建议署名：`VFX by diwa2100` |
| `vfx/vfx_arc_wave.png` | 阿锈 `[E/U]` 穿透月牙剑气（朝右循环） | 6 | 256×256 | `BlendMode.ADD` | **Worlds Without End** — *Combat VFX 100 Animated Effects* (`Demo 20 Vol 2 · 01_01_quick_cut_0`)<br>https://worldswithoutend.itch.io/combat-vfx-100-animated-effects | Free Sampler 成品游戏许可（禁单独再分发）；建议署名：`Combat VFX by Worlds Without End` |
| `vfx/vfx_hit_impact.png` | 近战普通命中斜向斩花 | 6 | 256×256 | `BlendMode.ADD` | **Worlds Without End** — *Combat VFX 100 Animated Effects* (`Demo 20 Vol 2 · 02_02_sword_hit_0`)<br>https://worldswithoutend.itch.io/combat-vfx-100-animated-effects | Free Sampler 成品游戏许可（禁单独再分发）；建议署名：`Combat VFX by Worlds Without End` |
| `vfx/vfx_break_impact.png` | 破绽暴击 (`BreakStrikeTriggered`) / 铁壁弹反金色星环爆花 | 8 | 256×256 | `BlendMode.ADD` | **nashbde** — *IMPACT Combat VFX* (`Free 6 · I037 Golden Reversal`)<br>https://nashbde.itch.io/impact-combat-vfx | Free Pack 个人/商用许可（禁单独再分发）；**必须署名：`IMPACT by nashbde`** |
| `vfx/vfx_proj_fire.png` | 敌方陨火 / 熔核彗星弹 (`ENEMY_SCORCH` / `BOSS_ASH_FAN`，朝左循环) | 8 | 256×256 | `BlendMode.ADD` | **SEAMPROOF** — *Free VFX Sampler* (`fireball loose_512`)<br>https://seamproof.itch.io/free-vfx-sampler | 免费商用许可（禁单独再分发）；建议署名：`VFX by SEAMPROOF` |
| `vfx/vfx_proj_acid.png` | 敌方毒液漩涡球 / 共鸣环弹 (`ENEMY_ACID` / `ENEMY_RING_ORB`，朝左循环) | 8 | 256×256 | `BlendMode.SCREEN` | **KanaWorks_AI** — *KanaWorks Sakuga VFX* (`assets/poison/poison_projectile_01`)<br>https://github.com/kanaworksai-hue/kanaworks-sakuga-vfx | KanaWorks_AI VFX Asset License（个人/商用免费，年营收 <100 万美元，禁单独再分发）；**必须署名：`VFX: KanaWorks_AI (@KanaWorks_AI)`** |

## 游戏致谢文案（可直接用于关于页 / 答辩手册）

- **必须保留署名**：
  - `IMPACT by nashbde`
  - `VFX: KanaWorks_AI (@KanaWorks_AI)`
- **联合致谢作者**：
  - `Dolkyns`（Fire & Electric VFX Packs）
  - `SovDigital`（Free Ambient Effects）
  - `diwa2100`（Cartoon Elemental Slashes）
  - `Worlds Without End`（Combat VFX Sampler）
  - `SEAMPROOF`（Free VFX Sampler）

> 注：本项目保持私有仓库开发与内部分发，不向公开素材站或公开仓库再分发原始 VFX 素材文件。
