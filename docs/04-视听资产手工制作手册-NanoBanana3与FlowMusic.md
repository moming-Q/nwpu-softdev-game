# 《地穹之上》视听资产手工制作手册（Nano Banana 3 + Flow Music + 音效）

> **目的**：本手册供组长或组员在自己的普通浏览器中直接复制粘贴提示词、手工挑选最满意的高品质画面与原声配乐（零反爬拦截、不消耗编码对话额度）。
> 制作好的文件按下方**精确路径与文件名**放入 `src/main/resources/assets/` 后，游戏代码中的 `AssetKeys` 与 `AssetManager` 会**自动识别加载并预生成受击闪白帧**，无需改一行代码！

---

## 一、资源落盘目录与文件名总表（100% 对齐 `AssetKeys.java`）

请先在项目根目录下确认或新建以下 4 个目录：
- `src/main/resources/assets/audio/`
- `src/main/resources/assets/bg/`
- `src/main/resources/assets/sprites/`
- `src/main/resources/assets/cards/`（可选，供 M2 手牌卡面美化）

| 资源类型 | 精确落盘路径（必须一字不差） | 建议格式与规格 |
| :--- | :--- | :--- |
| 主菜单配乐 | `src/main/resources/assets/audio/bgm_underground_menu.wav` | WAV（无损，1:00–1:30） |
| 落灰原战斗配乐 | `src/main/resources/assets/audio/bgm_ash_plain_battle.wav` | WAV（可顺手保存 Split stems 分轨） |
| Boss《潮喉》配乐 | `src/main/resources/assets/audio/bgm_boss_tide_throat.wav` | WAV（高张力燃曲） |
| 战斗短音效 ×5 | `src/main/resources/assets/audio/sfx_card_draw.wav`<br>`src/main/resources/assets/audio/sfx_card_merge.wav`<br>`src/main/resources/assets/audio/sfx_melee_slash.wav`<br>`src/main/resources/assets/audio/sfx_break_strike.wav`<br>`src/main/resources/assets/audio/sfx_sonic_interrupt.wav` | WAV（0.15s–0.6s 短音效） |
| 战场 3 层背景 | `src/main/resources/assets/bg/ash_plain_sky.png`<br>`src/main/resources/assets/bg/ash_plain_mid.png`<br>`src/main/resources/assets/bg/ash_plain_ground.png` | PNG，`1280×720`（中景/前景留透明底） |
| 我方角色与信标 | `src/main/resources/assets/sprites/pioneer_07_upper.png`<br>`src/main/resources/assets/sprites/pioneer_vanguard_lower.png`<br>`src/main/resources/assets/sprites/beacon_tower.png` | 透明底 PNG，约 `256×256`（角色面朝**右侧**） |
| 落灰原 4 怪 | `src/main/resources/assets/sprites/enemy_ash_mite.png`<br>`src/main/resources/assets/sprites/enemy_flash_moth.png`<br>`src/main/resources/assets/sprites/enemy_spore_rat.png`<br>`src/main/resources/assets/sprites/enemy_rust_hound.png` | 透明底 PNG，约 `192×192`–`256×256`（全部面朝**左侧**） |
| 三阶段 Boss | `src/main/resources/assets/sprites/boss_tide_throat.png` | 透明底 PNG，约 `512×512`（面朝**左侧**） |

---

## 二、Part 1：Google Flow Music（Lyria 3.5）原声配乐手工操盘

> **入口**：https://www.flowmusic.app/session （使用 Google AI Pro 账号 `qsz715421@gmail.com` 登录，现有 10,530+ 点数，零门槛畅通）

### 统一操作步骤（防坑要点）
1. 浏览器窗口尽量拉宽（≥1440px），折叠左侧边栏，完整露出右侧 **`Compose`** 面板；确认顶部模型为 **`Lyria 3.5`**。
2. 展开 **`Advanced`**：
   - 打开 **`Instrumental`** 开关（纯器乐无歌词）；
   - 按下表填入 **`BPM`** 与 **`Length`**（注意：Flow Music 最短时长为 `1:00`，切勿只输 `30` 否则会变成 `3:00`）。
3. 复制下方提示词粘贴生成，试听挑最满意的一版。
4. **导出无损 WAV（避坑路径）**：点击曲目卡片右上角 `...`（`More options`）→ 悬停 `Download >` → 子菜单会向**左侧**展开，**先水平向左移到菜单内，再垂直向下点 `WAV`**（斜线移动会关掉子菜单）。
5. **加分彩蛋（分轨动态音乐）**：对战斗曲和 Boss 曲可以顺手点一次 `Split stems` → `Get stems`，这样后期 M1 音频引擎可以实现“平时播鼓与贝斯，高灰纹或 Boss 二阶段无缝叠入主旋律”的商业级动态配乐！

---

### 曲目 1：主菜单《地穹-07 归巢城》→ 存为 `bgm_underground_menu.wav`
- **参数**：`Instrumental: ON` ｜ `BPM: 76` ｜ `Length: 1:15`
- **复制提示词**：
```text
Atmospheric post-apocalyptic sci-fi game main menu soundtrack, underground concrete megacity awakening after 3000 years. Deep resonant subterranean drones, distant echoing metallic chimes, slow pulsing analog bass synth, delicate melancholic solo cello melody with subtle glass-like shimmer harmonics. Calm, mysterious, awe-inspiring yet hopeful mood, seamless looping structure, clean studio mix, no vocals, no sudden harsh drops.
```

### 曲目 2：《落灰原》前哨战斗曲 → 存为 `bgm_ash_plain_battle.wav`
- **参数**：`Instrumental: ON` ｜ `BPM: 118` ｜ `Length: 1:30`
- **复制提示词**：
```text
High-energy 2D tactical action game battle theme, dusty sunlit post-nuclear wasteland frontier. Driving industrial percussion, tight electronic drums, punchy bassline, sharp staccato strings blended with subtle eerie Eastern pentatonic synth lead and metallic scrapes. Urgent, rhythmic, heroic tactical momentum, designed for smooth looping, crisp modern indie game OST production like Arknights and Hollow Knight, no vocals.
```

### 曲目 3：Boss《潮喉》三阶段决战曲 → 存为 `bgm_boss_tide_throat.wav`
- **参数**：`Instrumental: ON` ｜ `BPM: 138` ｜ `Length: 1:30`
- **复制提示词**：
```text
Epic intense indie game boss battle soundtrack against a colossal subterranean sandworm Leviathan. Massive brass horn blasts, thunderous taiko and industrial war drums, aggressive distorted bass synth, frantic urgent violin ostinato, dramatic rising tension building into a climactic triumphant chorus. Fierce, overwhelming, cinematic high-stakes combat energy, clean punchy master, no vocals.
```

---

## 三、Part 2：Nano Banana 3 2D 剪影美术手工操盘

> **入口**：https://gemini.google.com/image （使用 Google AI Pro 账号登录，确认顶部模式为 `4 Neon / 更深入的分析` 或 `自动`，输入框下方已点亮 **`图片`** 芯片）

### 第一步：先出 2 张「风格定妆参考图」（16:9），发群里 1 分钟定死最终画风与色板！
> 目的：你们目前还没彻底锁死配色，先花 2 分钟生成下面 A、B 两张横版战斗概念图给 4 个人投票；**选定哪张，后面所有角色、怪物、背景就全部把这张定妆图通过 `+ → 上传文件` 作为参考图锁死画风！**

#### 定妆方案 A：《地穹之上》过曝灰白地表 + 高饱和荧光剪影（最推荐：教室投影最清晰！）
- **设置**：`宽高比: 16:9` ｜ `格式: 图片`
- **复制提示词**：
```text
2D side-scrolling tactical action game battlefield concept art in stylized layered paper-cut silhouette illustration style, inspired by indie games like Hollow Knight and Patapon with clean vector edges. Overexposed pale ash-white sky (#E6E1D3) and misty pale cyan horizon (#BFD8DA), layered distant ruined megastructure silhouettes in slate teal (#1B5561). On the left is an elevated rusted concrete bastion platform with a glowing amber mining beacon (#F3805A) and a hooded commander silhouette; on the lower flat desert highway road, a nimble melee warrior with a glowing cyan energy blade (#66E0D0) slashes toward incoming dark biomechanical insect monsters with bright spore-green glowing weak points (#8CB369). Crisp high-contrast silhouettes, flat matte shading, clean visual readability, zero UI text, zero watermarks, 2D game art direction sheet.
```

#### 定妆方案 B：深井暗幕 + 高反差流光剪影（备选：暗黑酷炫高对比风）
- **设置**：`宽高比: 16:9` ｜ `格式: 图片`
- **复制提示词**：
```text
2D side-scrolling tactical action game battlefield concept art in dramatic dark layered silhouette illustration style with luminous neon rim lighting. Deep abyssal petrol-black cavern sky (#0E2029) and misty rock-teal ruin silhouettes (#1B5561), dramatic warm amber spotlight beams (#F3805A) illuminating a left-side high defense tower and a lower battle lane. A agile cloaked swordsman leaving a bright bioluminescent teal slash arc (#66E0D0) clashing against mutated dark silhouette beasts with glowing rust-orange eyes (#B45B37) and toxic spore-green cores (#8CB369). Razor-sharp 2D vector silhouette art, ultra-clean composition, rich atmosphere, zero text, zero UI, no watermark.
```

---

### 第二步：风格定死后，在同一对话内批量量产全套精灵与背景！

> **统一锁画风秘诀（极其重要！）**：
> 1. 就在刚刚定妆的对话里（或新开对话点击 `+ → 上传文件` 把你选中的那张定妆图上传作为参考图）；
> 2. **全部角色与怪物必须用纯白背景 `#FFFFFF`、无地面投影、完整全身不裁切、严格 2D 正侧面朝向**（我方全部**朝右**，敌方全部**朝左**），这样抠图 10 秒干净且放进游戏 100% 协调！
> 3. 如果单张局部有瑕疵（比如多出文字、背景有灰影、朝向反了），**不要重抽**，直接点图片进**灯箱** → 底部点 `描述要进行的修改` 输入“移除所有地面阴影，背景改为绝对纯白 #FFFFFF，不改动主体”即可精准修复！

#### 1. 战场 3 层视差背景（`宽高比: 16:9`）
- **`bg/ash_plain_sky.png`（远景天空与裂口）**：
```text
Match the exact 2D layered flat-vector silhouette art style and color palette of the reference image. Wide 16:9 horizontal 2D game far background layer only: desolate post-nuclear sky with soft atmospheric haze, a faint colossal broken orbital elevator silhouette far on the horizon, minimal clean texture, plenty of clean empty space in the middle for foreground gameplay readability. Strictly no characters, no monsters, no foreground objects, no text, no UI.
```
- **`bg/ash_plain_mid.png`（中景废墟剪影，纯白底便于去底叠视差）**：
```text
Match the exact 2D layered silhouette art style of the reference image. Seamless horizontal midground ruined industrial cityscape silhouette strip along the bottom half: corroded steel bridges, broken ventilation towers, giant fungal spore stalks in muted dark teal silhouette. Pure solid white background (#FFFFFF) in the upper sky area so it can be cleanly keyed out as a transparent parallax layer. Strictly no characters, no monsters, no text.
```
- **`bg/ash_plain_ground.png`（地面公路与左侧高台基底）**：
```text
Match the exact 2D flat-vector silhouette art style of the reference image. Horizontal 2D side-scrolling game ground layer along the bottom 30% of the frame: vitrified cracked ash highway surface with subtle rusted metal grating and glowing fissure cracks on the right, and a sturdy rusted industrial cliff bastion platform on the far left. Pure solid white background (#FFFFFF) above the ground line for clean transparency extraction. No characters, no text.
```

#### 2. 我方角色与信标（`宽高比: 1:1`，全部**严格侧面朝右**、纯白底无阴影）
- **`sprites/pioneer_07_upper.png`（上层指挥官・拓荒者 07）**：
```text
Match the exact 2D stylized layered silhouette game sprite art style of the reference image. Single standalone 2D side-view character sprite facing strictly RIGHT: a post-apocalyptic pioneer captain wearing a tattered slate-grey hooded cloak, an amber-lit industrial respirator mask (#F3805A), glowing cyan ash-mark runes (#66E0D0) along the left forearm, carrying a compact tactical beacon-emitter backpack, holding a glowing command baton ready to cast tactical signals. Full body centered with generous margin, crisp dark silhouette outline with flat color blocks and one bright fluorescent accent, strictly isolated on a flat pure white background (#FFFFFF), zero drop shadow, zero ground floor, no text, no frame.
```
- **`sprites/pioneer_vanguard_lower.png`（下层近战先锋）**：
```text
Match the exact 2D stylized layered silhouette game sprite art style of the reference image. Single standalone 2D side-view action game character sprite facing strictly RIGHT: an agile frontline melee vanguard in a sleek dark armored scouting coat and visor helmet, crouched in a dynamic combat-ready stance gripping a high-frequency vibro-blade glowing faintly with cyan energy (#66E0D0). Full body centered with generous padding, bold readable 2D silhouette, crisp flat vector edges, strictly isolated on a flat pure white background (#FFFFFF), zero drop shadow, zero floor, no text.
```
- **`sprites/beacon_tower.png`（前哨蓝尘信标塔）**：
```text
Match the exact 2D stylized layered silhouette game art style of the reference image. Single standalone 2D side-view game prop sprite: a sturdy weathered industrial outpost signal beacon tower made of dark riveted steel plates with a tall antenna array and a bright glowing amber-gold energy core (#F3805A) inside a protective cage at the top. Centered with generous margin, strictly isolated on a flat pure white background (#FFFFFF), zero drop shadow, no ground, no text.
```

#### 3. 落灰原 4 怪 + Boss《潮喉》（`宽高比: 1:1`，全部**严格侧面朝左**、纯白底无阴影）
- **`sprites/enemy_ash_mite.png`（灰螨・群聚爆尘）**：
```text
Match the exact 2D stylized layered silhouette game sprite art style of the reference image. Single standalone 2D side-view small monster sprite facing strictly LEFT: a compact biomechanical dust-mite creature with a rounded dark chitin shell, six sharp insect legs, a swollen ash-grey spore sac on its back, and bright glowing cyan compound eyes (#66E0D0) as its single fluorescent focal point. Bold readable silhouette even when scaled down to 64 pixels, centered with generous margin, strictly isolated on a flat pure white background (#FFFFFF), zero shadow, no text.
```
- **`sprites/enemy_flash_moth.png`（闪蛾・空中致盲）**：
```text
Match the exact 2D stylized layered silhouette game sprite art style of the reference image. Single standalone 2D side-view flying monster sprite facing strictly LEFT: a hovering mutated giant moth with sharp angular translucent crystalline wings and a blinding bright amber-white bioluminescent lantern abdomen (#F3805A). Crisp 2D silhouette design with clear wingspan readability, centered with generous margin, strictly isolated on a flat pure white background (#FFFFFF), zero shadow, no text.
```
- **`sprites/enemy_spore_rat.png`（孢鼠・高速自爆）**：
```text
Match the exact 2D stylized layered silhouette game sprite art style of the reference image. Single standalone 2D side-view fast charging monster sprite facing strictly LEFT: a sleek low-slung mutated lab-rat predator lunging forward, dark silhouette body with swollen toxic neon spore-green fungal sacs (#8CB369) glowing brightly along its spine and tail. Sharp readable 2D silhouette, centered with generous margin, strictly isolated on a flat pure white background (#FFFFFF), zero shadow, no text.
```
- **`sprites/enemy_rust_hound.png`（锈犬・重甲破障）**：
```text
Match the exact 2D stylized layered silhouette game sprite art style of the reference image. Single standalone 2D side-view heavy armored beast sprite facing strictly LEFT: a hulking post-nuclear military hound with heavy corroded rust-orange steel ribcage armor plates (#B45B37) shielding its front chest and shoulders, dark iron silhouette limbs, and fierce glowing crimson-orange sensor eyes. Powerful unmistakable silhouette, centered with generous margin, strictly isolated on a flat pure white background (#FFFFFF), zero shadow, no text.
```
- **`sprites/boss_tide_throat.png`（三阶段 Boss《潮喉》・巨型沙虫）**：
```text
Match the exact 2D stylized layered silhouette game art style of the reference image. Single standalone 2D side-view colossal Boss monster sprite facing strictly LEFT: "Tide-Throat", a terrifying giant subterranean biomechanical sandworm Leviathan emerging with an open circular jaw lined with jagged crystalline ash-fangs, segmented corroded industrial carapace plates along its arched body, and an intensely glowing cyan acoustic resonance core (#66E0D0) visible inside its throat and neck vents. Grand epic boss silhouette, crisp flat layered vector style, centered with generous margin, strictly isolated on a flat pure white background (#FFFFFF), zero drop shadow, no ground, no text.
```

*(提示：下载后在灯箱点右上角 `...` → `下载`，保存原始高清图。)*

---

## 四、Part 3：1 分钟纯白底批量抠透明 PNG（2 种零门槛方案）

Nano Banana 3 网页版下载的是纯白底 `.jpeg`，转成透明底 `.png` 放到 `sprites/` 只需任选其一：

### 方案 A：最省心可视化工具（适合 10 张以内，3 分钟全搞定）
- 打开免费在线去背景工具（如 Adobe Express Remove Background / Photopea / 本地免费软件 **Krita** 魔棒选中白底按 Delete）→ 导出透明 `PNG` → 按本文第一章表格精确重命名并放进 `src/main/resources/assets/sprites/`。

### 方案 B：利用你的 Google Colab Pro（200 GPU 单元/月）全自动批量抠图 + 居中缩放
1. 打开 https://colab.research.google.com/ 新建笔记本，把 Nano Banana 3 下载的所有图拖进左侧文件栏 `raw/` 目录（先按最终英文名重命名好，如 `enemy_ash_mite.jpeg`）；
2. 粘贴运行下面这段代码，30 秒自动全量 AI 发丝抠图 + 自动裁剪留白 + 输出打包 `sprites_ready.zip` 下载解压到 `src/main/resources/assets/sprites/` 即可！
```python
!pip -q install rembg onnxruntime pillow
import os, glob, zipfile
from PIL import Image
from rembg import remove

os.makedirs("out", exist_ok=True)
for path in glob.glob("raw/*.*"):
    name = os.path.splitext(os.path.basename(path))[0] + ".png"
    img = Image.open(path).convert("RGBA")
    cut = remove(img)
    bbox = cut.getbbox()
    if bbox:
        cut = cut.crop(bbox)
    target = 512 if "boss" in name else 256
    cut.thumbnail((target, target), Image.Resampling.LANCZOS)
    canvas = Image.new("RGBA", (target, target), (0, 0, 0, 0))
    canvas.paste(cut, ((target - cut.width) // 2, target - cut.height))
    canvas.save(os.path.join("out", name))

with zipfile.ZipFile("sprites_ready.zip", "w") as z:
    for f in glob.glob("out/*.png"):
        z.write(f, os.path.basename(f))
print("全部抠图完成！请下载左侧 sprites_ready.zip")
```

---

## 五、Part 4：5 个清脆战斗短音效（3 分钟搞定打击感）

> **免安装免费入口**：https://sfxr.me/ （打开网页即点即下 WAV）

按顺序点击左侧预设，微调 1–2 次听到最清脆爽快的版本后点右侧 **`Export WAV`**，按下面精确文件名放进 `src/main/resources/assets/audio/`：
1. **`sfx_card_draw.wav`**：点 `Pickup/Coin`（清脆短促电子翻牌提示音）
2. **`sfx_card_merge.wav`**：点 `Powerup`（上扬合成进化充能音）
3. **`sfx_melee_slash.wav`**：点 `Laser/Shoot` 或 `Hit/Hurt`（短促凌厉高频斩击音）
4. **`sfx_break_strike.wav`**：点 `Explosion`（偏低沉有力，触发“破绽” 2 倍重击时与顿帧震屏同步播放！）
5. **`sfx_sonic_interrupt.wav`**：点 `Synth` / `Blip/Select`（高频声波震荡，用于声波牌打断 Boss《潮喉》蓄力！）

---

## 六、资产就位后的验证方法
把上述 WAV 和 PNG 放入 `src/main/resources/assets/` 对应子目录后：
1. 直接回到**编码编排器窗口**，告诉它：“`src/main/resources/assets/` 已放入正式美术 PNG 与 Flow Music 原声 WAV，请接入 `AudioEngine` 播放 BGM/SFX 并检查 `AssetManager` 的贴图锚点缩放与受击闪白效果”；
2. 运行 `mvn javafx:run`，立刻验收获商业级视听体验！
