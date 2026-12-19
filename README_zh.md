# RA2 Announcer 索菲亚战场播报

<h1 align="center">
  <a href="https://github.com/DeterMination-Wind/Ra2Announcer/releases/latest"><img src="https://img.shields.io/github/v/release/DeterMination-Wind/Ra2Announcer?display_name=release&label=Latest%20Release&color=green"></a>
  <a href="https://github.com/DeterMination-Wind/Ra2Announcer/releases"><img src="https://img.shields.io/github/downloads/DeterMination-Wind/Ra2Announcer/total?label=Downloads&color=blue"></a>
  <a href="https://github.com/DeterMination-Wind/Ra2Announcer"><img src="https://img.shields.io/github/stars/DeterMination-Wind/Ra2Announcer?style=flat&label=Star%20this%20mod!&color=yellow"></a>
</h1>

[中文](README_zh.md) | [English](README.md)

> 红警2副官索菲亚,进驻你的 Mindustry 战场。

Mindustry 客户端 mod:用**红警2原版副官索菲亚(Zofia)的语音**播报战场事件,附带右侧事件卡片、世界浮标与按类别过滤的播报设置。

由 `Ra2Announcer`(高价值目标、自选单位、科技/战役/生产播报)与 `BattleVoice`(权重语音链、敌方集结检测、单控标点、事件卡片、类型白名单)合并而成,合并后的唯一工程就是本目录。

## 播报内容

| 类别 | 触发 | 语音(索菲亚原声,允许泛化) | 提示框里的准确信息 |
|---|---|---|---|
| 波次 | 新一波开始 / 前 5 秒预警 / 波次清空 | Enemy forces in your area / armor battalion detected / Objective complete | 第 N 波:敌方部队来袭! / 警告:第 N+1 波即将到来! / 第 N 波已清除。 |
| 基地 | 开局建基地 / 核心受击 / 核心告急 / 反应堆熔毁 / 持续缺电 | Battlefield Control Standby / Our base is under attack / Base defenses offline / extremely vulnerable here / low power | 事件描述 |
| 损失 | 我方单位或建筑被摧毁 | Unit lost / Critical structure lost | 我方单位损失 / 我方建筑被摧毁:`名称×数量、…` |
| 受袭 | 我方单位被击中 | Be warned, comrade general(被击中时正在挖矿的单位走 miner under attack) | 我方单位受袭 / 采矿单位受袭:`名称×数量` |
| 生产 | 兵厂开始训练 / 生产完成 / 取消 | training / Unit ready / Cancelled | 开始训练:单位名 / 单位就绪:名称×数量 / 已取消生产:工厂名 |
| 集结 | 敌方成批控兵,或终点指向我方核心 | infantry/armor/air/fleet detected(按主力兵种选台词) | `敌方部队集结:潜螺×6、爬虫×12`(按数量列出,超 3 种加“等N种”) |
| 单控 | 敌方或队友手动接管单位/炮塔/建筑、指挥建筑 | 分类台词 / Reinforcements have arrived / Structure garrisoned | 敌方玩家 X 单控了 名称! / 队友 X 指挥 名称 移动。 |
| 高价值 | 规则命中的敌方单位/建筑出现或被摧毁 | 分类台词 / Beacon detected / Superb, Commander! The Pentagon has been destroyed! | 警告!发现敌方 名称! / 高价值敌方单位 名称 已被摧毁 |
| 自选单位 | 名单内敌方单位出现 / 被消灭 | 同上 | 警告!自选目标 名称 出现! / 自选目标 名称 已被摧毁 |
| 单位监控 | 指挥模式选中一个单位后点“监控此单位”;该单位在被玩家操控时被摧毁 | Unit lost | 横幅“监控单位死亡”+ `操控者玩家2(30s前)->玩家1`(昵称按设置截断) |
| 科技与战役 | 解锁科技 / 区块被入侵 / 区块占领 | New technology acquired / Enemy forces in your area / assumed command of this base | 获得新科技:内容名 / 区块 N 正在遭受攻击 / 区块 N 已占领 |
| 地图目标 | 地图里的 objective 完成 | Objective complete(与波次清空共用同一句原版台词) | `地图目标完成:目标文本`(多个目标用、分隔,超 3 项加“等N项”) |
| 胜负 | 胜利 / 失败 | Mission accomplished / Mission failed | 任务完成 / 任务失败 |
| 首领 | 首领波预警 / 首领被消灭 | 按空中或地面选 air armada / armor battalion | 警告:敌方首领 单位名 即将来袭! / 敌方首领 单位名 已被消灭! |
| 敌方核心 | 敌方核心被摧毁 | Enemy base powered down | 敌方核心 建筑名 已被摧毁! |

固定台词全部来自红警2原版录音(索菲亚/Zofia,共 29 条);单位与建筑名来自 TTS 名称包(`zh` 中文名 / `en` 英文名),两包共用同一批固定台词。

## 语音与提示框的分工

**语音不需要准确播报,准确播报交给提示框。** 具体做法:

- **提示框/事件卡片是唯一权威信息源**:具体类型名、数量、玩家名、区块名、波次号、解锁内容一律写在卡片文字里。
- **卡片被关掉时自动兜底**:改用原版提示框(`ui.showInfoToast`)显示同一条准确文字,准确信息不会只剩下语音。设置项“原版提示框(准确信息)”可选 关闭 / 卡片关闭时 / 每次播报。
- **语音只负责氛围**:默认只播索菲亚的固定台词,**不朗读具体名称**,单条播报更短;想要“台词 + 名称”可打开“语音朗读具体名称”。
- **判定标准**:每条播报都必须先落卡片文字、再考虑语音;凡是细节只能从语音听到的地方都算不符合 —— 据此已修正“首领来袭”“兵厂取消”“科技解锁”三处,波次类补上了波次号;敌方集结数量也不再被 24 tick 扫描窗口重复累加(原先会把同一批单位算成 ×2~×3)。

## RA2 中央监控室

点击战局左侧的 **RA2** 按钮，或在 **设置 → RA2 战场播报(索菲亚) → RA2 中央监控室** 打开。可单独隐藏战局按钮。原版和 MindustryX 均可使用，记录和容量设置由 RA2 独立管理。

- 每条生成的文字播报都单独记录。相同卡片续期、语音限流、关闭卡片或浮标都不影响记录。受袭、生产等仍按聚合后的一条播报记录。
- 最新记录在前，可按正文、地图或来源搜索，支持复制原文。点击本局记录的坐标可移动镜头。换图或重开后仍可查看旧记录及坐标。
- 默认保留最近 **500 条**。点击右上角的数量可将上限调到 **1–9999**，超过上限立即移除最早的记录。上限随设置保存，记录只保留到退出客户端。

## 针对“播报过于频繁”的设计

1. **一次只播一条**:所有语音走 `Announcer` 的权重链,链与链之间强制静音间隔(设置项“两条播报之间的最小间隔”,默认 2 秒)。
2. **不排队、只抢占**:正在播报时低权重播报直接丢弃,只有权重更高且达到警报级的播报才打断。
3. **先聚合再播报**:单位受袭(逐发子弹的事件)按单位类型去重合并成一张卡片;生产、损失、集结都在短窗口内合并。
4. **按类型冷却**:受袭/生产/损失/单控/集结各有独立的按类型冷却滑条;摧毁高价值/自选目标的语音受“高价值/自选目标摧毁播报间隔”限流,且不会短于全局“两条播报之间的最小间隔”。
5. **链内按真实时长排期**:每段音频用真实长度排下一条,语音不会互相压盖。
6. **同消息去重**:同一条卡片消息在 1.25 秒内重复触发只续期,不新增卡片。
7. **白名单过滤**:敌方进攻单位、我方受袭单位、我方死亡单位、我方建筑损失各有一套勾选白名单。

## 安装

版本见顶部 **Latest Release** 徽章,需要 **Mindustry v8(v159)或更高版本**(桌面 / 安卓)。

从 [Releases](https://github.com/DeterMination-Wind/Ra2Announcer/releases) 下载 `Ra2Announcer-v<版本>.jar`,放进 `<游戏>/config/mods/` 后重启游戏,在模组列表中启用。纯客户端 mod:多人游戏时,每个想听播报的客户端各自安装。本 mod 不在游戏内模组浏览器中列出,只能通过发布页的 jar 安装。

## 设置

设置 → **RA2 战场播报(索菲亚)**:

- **语音**:名称语音语言(中文/English,未手动选择时跟随游戏语言)、语音朗读具体名称(默认关闭)、语音音量、两条播报之间的最小间隔。
- **播报类别**:波次、基地、核心受击(含间隔)、单位损失、建筑损失、单位受袭、采矿单位受袭(仅正在挖矿时)、生产完成、兵厂训练、敌方核心、首领、敌方集结(最小数量/间隔/核心半径)、单控(敌我分开)、建筑指挥、科技、战役、地图目标完成、胜负。
- **目标与过滤**:高价值目标规则(`core,boss,t4,t5,unit:reign,block:foreshadow`,支持 `t1`-`t5`)、高价值/自选目标摧毁播报间隔、自选单位名单、指挥模式单位监控(昵称截断长度/横幅停留时间)、四套类型过滤对话框。
- **界面与提示框**:事件卡片、世界浮标、连线、原版提示框模式(关闭/卡片关闭时/每次播报)与停留时间、卡片宽度/缩放/不透明度/持续时间/最大条数/间距/偏移、连线宽度与不透明度。
- **颜色**:卡片底色默认分 **警报**(默认 `b51f2a`)/ **情报**(默认 `4a4a52`)两档;每个播报小类(默认强调色、波次、基地、进攻、核心威胁、单控、队友单控、损失、建筑损失、高价值、兵厂、单位就绪、采矿、情报)一行两个色块 —— 左=强调色(左侧色条、连线、浮标),右=该小类自己的卡片底色(未单独设置时跟随警报/情报默认,可一键恢复跟随)。卡片本身是红警2原版风格面板:竖向渐变底、1px 近黑外框、内侧左上高光 + 右下暗边、左侧事件类型强调条,直角无圆角。

## 语音素材

```powershell
# 固定台词:红警2原版索菲亚录音(按 HTTP Range 只下载用到的 29 段,约几 MB)
python tools/fetch_ra2_voice.py            # 全部
python tools/fetch_ra2_voice.py --list     # 查看 key → 原片段 → 原文
python tools/fetch_ra2_voice.py ann_wave   # 单独重取

# 单位/建筑名:从原版 bundle 重建词表 + edge-tts 生成
python tools/build_names.py
python tools/generate_voice.py --lang zh   # 中文(Xiaoxiao)
python tools/generate_voice.py --lang en   # 英文(Aria)

# 静态自检:双语 bundle 键一致性、设置键、消息键、音频文件是否齐全
python tools/verify_pack.py
```

素材来源:[HuggingFace `kingsznhone/Red-Alert-2-Full-Voice-Data`](https://huggingface.co/datasets/kingsznhone/Red-Alert-2-Full-Voice-Data)(RA2/YR 全语音数据集,含 `long_character_anno.txt` 文本转录)。数据集声明**禁止商用**;索菲亚台词是 Westwood/EA 的原版录音,请勿用于商业用途或再分发收费版本。

## 构建

```powershell
./gradlew historyTest # 播报记录回归测试
./gradlew classes     # 快速编译检查
./gradlew deploy      # build/libs/Ra2Announcer.jar + dist/Ra2Announcer.jar(桌面+安卓,含 classes.dex)
./gradlew build       # 额外产出 构建/Ra2Announcer/Ra2Announcer-dev.jar
python tools/verify_pack.py
```

- 依赖优先使用工作区源码产物(`../Mindustry-master/core/build/classes/java/main` + `../Arc/arc-core/build/libs/arc-core-1.0.jar`),缺失时回退 JitPack `MindustryJitpack:core:v159`。
- 安卓 dex 用 D8,查找顺序 `D8_PATH` → `ANDROID_SDK_ROOT/ANDROID_HOME` → 工作区根 `commandlinetools-win-*`。
- Java 17(`--release 17`),源码 UTF-8。

## 已知边界

- 采矿单位受袭按“被击中那一刻是否正在挖矿”判定(`Unit.mining()`):维修、作战、赶路中的独影/幻型/巨像等按普通单位播报,**只有正在挖矿的单位才走矿工专用台词与卡片**。
- 高价值规则的等级项 `t1`-`t5` 覆盖原版两种星球的常规单位(Serpulo 7 条线 + Erekir 3 条线);v8 的 `UnitType` 没有 tier 字段,表按内部名匹配,模组/自定义单位请用 `unit:<内部名>` 规则。
- 客户端-only:`headless` 直接返回;多人下只播客户端能看到的事件(核心血量、电力走轮询,电力仅主机/单人有效)。
- 指挥模式单位监控是纯本地记录:选中单位之前的操控历史无法追溯,时间从选中/接管那一刻开始计;换关/重开地图会清空监控对象。
- 伤害事件是本地模拟的:我方单位受袭在本地客户端可见,极端网络情况下可能延迟或漏报。
- 原版没有“玩家直接接管炮塔”的独立事件,但 v8 的炮塔单控走 `BlockUnit`,已覆盖;纯微处理器逻辑控制不联网同步,不在播报范围内。
- 名称包按“内部名”查音频:缺失的名字会静默跳过(卡片文字仍显示名称),用 `python tools/verify_pack.py` 可以自查覆盖率。
- 同一条目在两种语言下共用红警原声固定台词,语言设置只切换单位/建筑名的朗读语言:未手动选择时跟随游戏语言(zh_CN / zh_TW 用中文名称包,其余语言用英文名称包)。
- 界面文案提供 English / 简体中文 / 繁体中文(繁体由简体经 OpenCC 转换),其余语言回退英文。

## 许可

代码:MIT。固定台词为红警2原版录音(仅供本地个人使用,禁止商用);名称语音由 Microsoft Edge TTS 生成。
