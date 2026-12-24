package ra2;

import arc.Core;
import arc.Events;
import arc.graphics.Color;
import arc.graphics.Texture;
import arc.graphics.g2d.TextureRegion;
import arc.scene.Element;
import arc.scene.event.ChangeListener;
import arc.scene.style.Drawable;
import arc.scene.style.TextureRegionDrawable;
import arc.scene.ui.Image;
import arc.scene.ui.Label;
import arc.scene.ui.TextButton;
import arc.scene.ui.TextField;
import arc.scene.ui.layout.Scl;
import arc.scene.ui.layout.Table;
import arc.struct.IntSet;
import arc.struct.ObjectMap;
import arc.struct.ObjectSet;
import arc.struct.Seq;
import arc.util.Interval;
import arc.util.Time;
import mindustry.content.StatusEffects;
import mindustry.game.EventType.BlockBuildEndEvent;
import mindustry.game.EventType.BlockDestroyEvent;
import mindustry.game.EventType.BuildDamageEvent;
import mindustry.game.EventType.ConfigEvent;
import mindustry.game.EventType.LoseEvent;
import mindustry.game.EventType.ResetEvent;
import mindustry.game.EventType.SectorCaptureEvent;
import mindustry.game.EventType.SectorInvasionEvent;
import mindustry.game.EventType.Trigger;
import mindustry.game.EventType.UnitCreateEvent;
import mindustry.game.EventType.UnitDamageEvent;
import mindustry.game.EventType.UnitDestroyEvent;
import mindustry.game.EventType.UnitSpawnEvent;
import mindustry.game.EventType.UnlockEvent;
import mindustry.game.EventType.WaveEvent;
import mindustry.game.EventType.WinEvent;
import mindustry.game.EventType.WorldLoadEvent;
import mindustry.game.SpawnGroup;
import mindustry.gen.Building;
import mindustry.gen.Icon;
import mindustry.gen.Tex;
import mindustry.gen.Unit;
import mindustry.type.UnitType;
import mindustry.type.unit.MissileUnitType;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.BaseDialog;
import mindustry.ui.dialogs.SettingsMenuDialog;
import mindustry.world.Block;
import mindustry.world.blocks.power.NuclearReactor;
import mindustry.world.blocks.power.PowerGraph;
import mindustry.world.blocks.storage.CoreBlock;
import mindustry.world.blocks.units.UnitFactory;
import mindustry.mod.Mod;
import mindustry.mod.Mods;

import static mindustry.Vars.*;

/**
 * RA2 战场播报(索菲亚语音)。
 *
 * <p>由 {@code BattleVoice}(权重语音链、集结检测、单控标点、事件卡片)与
 * {@code Ra2Announcer}(高价值目标、自选单位、科技/战役/生产播报)合并而来,
 * 固定台词统一换成红警2原版副官索菲亚(Zofia)的录音,单位与建筑名沿用 TTS 名称包。</p>
 *
 * <p>三条设计约束:</p>
 * <ol>
 *   <li><b>限流</b>:所有语音都经 {@link Announcer} 的权重链,链与链之间强制静音间隔,
 *       高频事件(单位受袭、生产、损失、集结)先聚合再播报。</li>
 *   <li><b>详细类别</b>:被摧毁的建筑、受袭的单位、生产的单位都会朗读具体类型名,
 *       卡片文字同样带上“名称×数量”。</li>
 *   <li><b>客户端-only</b>:headless 直接返回;多人下只播客户端能看到的事件。</li>
 * </ol>
 */
public class Ra2Announcer extends Mod{

    /** Neon aggregation hook: keeps settings available when absorbed into a bundle. */
    public static boolean bekBundled = false;

    private static final long COOLDOWN_ALERT = 30_000L;
    private static final long COOLDOWN_DETECT = 30_000L;
    /** 默认高价值规则:核心/首领/T4/T5,外加关键建筑、T4 单位与高阶处理器/组装厂 */
    private static final String HIGH_VALUE_DEFAULT = "core,boss,t5,t4,block:scathe,block:malign,block:foreshadow,block:smite,block:tetrative-reconstructor,block:exponential-reconstructor,unit:arkyid,unit:vela,unit:scepter,block:flux-reactor,block:neoplasia-reactor,unit:aegires,unit:sei,unit:quad,unit:antumbra,block:impact-reactor,block:tank-assembler,block:ship-assembler,block:mech-assembler,block:basic-assembler-module,block:logic-processor,block:hyper-processor";

    private static final String[] colorPresets = {
        "ef3d46", "b51f2a", "ff7e46", "ffb347", "ffd166", "a3e048", "4ce0c8",
        "64a0ff", "7d6bff", "b47fff", "ff7eb6", "e8e8e8", "9aa0a6", "33334d"
    };

    private final ObjectSet<PowerGraph> powerGraphs = new ObjectSet<>();
    private final ObjectMap<String, Long> detectedAt = new ObjectMap<>();
    private final ObjectMap<String, TextButton> colorSwatches = new ObjectMap<>();
    /** 按核心 id 分别记录上次血量比例与告急状态,避免多核心地图只盯着第一个核心 */
    private final ObjectMap<Integer, Float> lastCoreHealths = new ObjectMap<>();
    private final IntSet coreCriticalReported = new IntSet();
    /** 按反应堆 id 记录已触发过热警报的本方反应堆,避免重复刷屏与误报敌方反应堆 */
    private final IntSet reactorOverheatReported = new IntSet();
    /** 缓存所有 NuclearReactor 方块(含模组扩展),便于直接走 TeamData.getBuildings 索引 */
    private final Seq<NuclearReactor> reactorBlocks = new Seq<>();
    private boolean reactorBlocksLoaded;
    private final Interval timer = new Interval(3);

    private TextButton nameLangButton;

    private boolean waveWarned;
    private boolean wasWaiting;
    private float lowPowerTicks;
    //0 = 尚未播报:不能用 Long.MIN_VALUE,减法会在首次检查时溢出成负数,导致播报永远被拦下
    private long lastCoreAttackAt = 0L;
    /** 上次我方反应堆过热播报时间(毫秒),同时节流卡片与语音 */
    private long lastReactorAlertAt = 0L;
    /** 上次敌方高价值/自选目标摧毁语音时间(毫秒),由“高价值/自选目标摧毁播报间隔”节流 */
    private long lastTargetDestroyedAt = 0L;
    /** 上次我方高价值目标被摧毁语音时间(毫秒),与敌方高价值目标独立节流 */
    private long lastFriendlyHighValueLostAt = 0L;

    @Override
    public void init(){
        if(headless) return;

        Announcer.load();
        EventFeedOverlay.init();
        MonitorBanner.init();
        UnitWatch.init();
        ControlWatch.register();
        registerEvents();
        if(!bekBundled){
            ui.settings.addCategory(Core.bundle.get("ra2ann.settings.name", "RA2 Announcer"), settingsCategoryIcon(), this::bekBuildSettings);
        }
    }

    /** 设置菜单左侧分类图标:直接复用本模组的 icon.png(原版红警2镰刀锤子徽),加载失败时回退到齿轮图标。 */
    private static Drawable settingsCategoryIcon(){
        try{
            Mods.LoadedMod mod = mods == null ? null : mods.getMod(Ra2Announcer.class);
            if(mod != null){
                if(mod.iconTexture != null){
                    return new TextureRegionDrawable(new TextureRegion(mod.iconTexture));
                }
                if(mod.root != null && mod.root.child("icon.png").exists()){
                    Texture tex = new Texture(mod.root.child("icon.png"));
                    tex.setFilter(Texture.TextureFilter.linear);
                    return new TextureRegionDrawable(new TextureRegion(tex));
                }
            }
        }catch(Throwable ignored){
        }
        return Icon.settings;
    }

    /** Re-resolves every clip after the name-pack language changed. */
    public static void reloadVoicePack(){
        Announcer.reload();
    }

    //region events

    private void registerEvents(){
        Events.on(WaveEvent.class, e -> {
            waveWarned = false;
            checkGuardian();
            if(!Core.settings.getBool("ra2ann-wave", true)) return;
            announceAtCore(Core.bundle.format("ra2ann.wave.line", state.wave), 30_000L, "ann_wave", "ra2ann-wave-color", "ann_wave", EventFeedOverlay.mapSource());
        });

        Events.on(WorldLoadEvent.class, e -> {
            resetRound();
            if(state.rules.editor) return;
            if(!Core.settings.getBool("ra2ann-base", true)) return;
            showAtCore("ra2ann.base.line", COOLDOWN_ALERT, "ann_base", "ra2ann-base-color", "ann_base", EventFeedOverlay.serverOrMapSource());
        });

        //精确捕获受袭核心(带具体 CoreBuild,多核心地图下连线直接指向受袭核心)
        Events.on(BuildDamageEvent.class, e -> {
            if(player == null || !(e.build instanceof CoreBlock.CoreBuild core)) return;
            if(core.team != player.team()) return;
            if(e.source != null && e.source.team == core.team) return;
            playCoreAttack(core);
        });

        //核心受击兜底(非子弹伤害如燃烧/溅射触发 Trigger.teamCoreDamage 时,按掉血/受击状态定位真正受袭的核心)
        Events.run(Trigger.teamCoreDamage, () -> playCoreAttack(findAttackedCore()));

        //反应堆过热改在 update() 里按 player.team() 的建筑单独监测:
        //原版 Trigger.thoriumReactorOverheat 不区分阵营(敌方反应堆过热也会触发)且在客户端 kill() 无效时会每帧刷屏。

        Events.on(UnitDestroyEvent.class, e -> {
            if(e.unit == null) return;
            UnitWatch.onUnitDestroy(e.unit);

            if(player == null) return;
            if(e.unit.team == player.team()){
                if(!isMissile(e.unit) && e.unit.type != null && friendlyHighValueLost(e.unit)) return;
                LossTracker.onUnitDestroy(e.unit);
                return;
            }
            if(isMissile(e.unit) || e.unit.type == null) return;

            EventFeedOverlay.Source source = EventFeedOverlay.teamSource(e.unit.team);
            if(e.unit.isBoss() && Core.settings.getBool("ra2ann-boss", true)){
                String name = e.unit.type.localizedName;
                EventFeedOverlay.show(Core.bundle.format("ra2ann.boss.kill.line", name), e.unit.x, e.unit.y, e.unit.type.uiIcon, name, "ra2ann-attack-color", source);
                Announcer.chain(Announcer.P_ALARM, COOLDOWN_ALERT, "ann_boss_kill", "ann_boss_kill", nameKey(e.unit.type));
                return;
            }
            if(watchKill(e.unit)) return;
            if(highValueMatches(e.unit)){
                String name = e.unit.type.localizedName;
                EventFeedOverlay.show(Core.bundle.format("ra2ann.high.value.unit", name), e.unit.x, e.unit.y, e.unit.type.uiIcon, name, "ra2ann-high-value-color", source);
                announceTargetDestroyed(nameKey(e.unit.type));
            }
        });

        //敌方单位出现:高价值目标 / 自选单位
        Events.on(UnitSpawnEvent.class, e -> detect(e.unit));
        Events.on(UnitCreateEvent.class, e -> {
            UnitReports.onUnitReady(e.unit, e.spawner);
            detect(e.unit, e.spawner);
        });

        //我方单位受袭:聚合后播报,并朗读具体单位名
        Events.on(UnitDamageEvent.class, e -> {
            if(e.unit == null) return;
            boolean friendlyFire = e.bullet != null && e.bullet.team == e.unit.team;
            UnitReports.onUnitDamaged(e.unit, friendlyFire);
        });

        //敌方高价值建筑落成
        Events.on(BlockBuildEndEvent.class, e -> {
            if(player == null || e.tile == null || e.tile.build == null || e.breaking) return;
            Building build = e.tile.build;
            if(build.team == player.team() || build.block == null) return;
            if(!highValueMatches(build)) return;
            if(!cooldownOk("block:" + build.block.name)) return;
            String name = build.block.localizedName;
            EventFeedOverlay.show(Core.bundle.format("ra2ann.high.value.block.detected", name), build.x, build.y, build.block.uiIcon, name,
                "ra2ann-high-value-color", EventFeedOverlay.teamSource(build.team));
            Announcer.chain(Announcer.P_ALARM, 0L, null, "ann_high_value_block", blockKey(build.block));
        });

        Events.on(BlockDestroyEvent.class, e -> {
            if(e.tile == null || e.tile.build == null) return;
            Building build = e.tile.build;
            if(player == null) return;
            if(build.team == player.team()){
                if(build.block != null && friendlyHighValueLost(build, e.tile.worldx(), e.tile.worldy())) return;
                LossTracker.onBlockDestroy(build);
                return;
            }
            if(build.block == null) return;

            EventFeedOverlay.Source source = EventFeedOverlay.teamSource(build.team);
            if(build instanceof CoreBlock.CoreBuild && Core.settings.getBool("ra2ann-enemy-base", true)){
                String name = build.block.localizedName;
                EventFeedOverlay.show(Core.bundle.format("ra2ann.enemy.base.line", name), e.tile.worldx(), e.tile.worldy(), build.block.uiIcon, name, "ra2ann-attack-color", source);
                Announcer.chain(Announcer.P_ALARM, COOLDOWN_ALERT, "ann_enemy_base", "ann_enemy_base", blockKey(build.block));
                return;
            }
            if(highValueMatches(build)){
                String name = build.block.localizedName;
                EventFeedOverlay.show(Core.bundle.format("ra2ann.high.value.block", name), e.tile.worldx(), e.tile.worldy(), build.block.uiIcon, name, "ra2ann-high-value-color", source);
                announceTargetDestroyed(blockKey(build.block));
            }
        });

        //兵厂训练/取消:带具体单位名(ConfigEvent#tile 实际是 Building)
        Events.on(ConfigEvent.class, e -> {
            if(player == null || e.tile == null || e.tile.block == null) return;
            Building build = e.tile;
            if(build.team != player.team() || !(e.value instanceof Integer)) return;
            if(!(build.block instanceof UnitFactory factory)) return;
            if(!Core.settings.getBool("ra2ann-factory", true)) return;

            int plan = (Integer)e.value;
            UnitType unit = plan >= 0 && plan < factory.plans.size ? factory.plans.get(plan).unit : null;
            EventFeedOverlay.Source source = EventFeedOverlay.teamSource(build.team);

            if(unit == null){
                String factoryName = build.block.localizedName;
                EventFeedOverlay.show(Core.bundle.format("ra2ann.cancel.line", factoryName), build.x, build.y, build.block.uiIcon, factoryName, "ra2ann-factory-color", source);
                Announcer.play(Announcer.P_INFO, 6_000L, "ann_cancel", "ann_cancel");
                return;
            }
            String name = unit.localizedName;
            EventFeedOverlay.show(Core.bundle.format("ra2ann.training.line", name), build.x, build.y, unit.uiIcon, name, "ra2ann-factory-color", source);
            Announcer.chain(Announcer.P_INFO, 6_000L, "ann_training", "ann_training", nameKey(unit));
        });

        Events.on(UnlockEvent.class, e -> {
            if(!Core.settings.getBool("ra2ann-research", true)) return;
            String name = e.content == null ? Core.bundle.get("ra2ann.unknown.target", "?") : e.content.localizedName;
            announceAtCore(Core.bundle.format("ra2ann.research.line", name), COOLDOWN_ALERT, "ann_research", "ra2ann-info-color", "ann_research", EventFeedOverlay.mapSource());
        });

        Events.on(WinEvent.class, e -> {
            if(!Core.settings.getBool("ra2ann-outcome", true)) return;
            showAtCore("ra2ann.victory.line", 0L, "ann_victory", "ra2ann-info-color", "ann_victory", EventFeedOverlay.serverOrMapSource());
        });
        Events.on(LoseEvent.class, e -> {
            if(!Core.settings.getBool("ra2ann-outcome", true)) return;
            showAtCore("ra2ann.defeat.line", 0L, "ann_defeat", "ra2ann-info-color", "ann_defeat", EventFeedOverlay.serverOrMapSource());
        });

        Events.on(SectorInvasionEvent.class, e -> {
            if(!Core.settings.getBool("ra2ann-campaign", true)) return;
            String name = sectorName(e.sector);
            EventFeedOverlay.show(Core.bundle.format("ra2ann.sector.line", name), Float.NaN, Float.NaN, null, name, "ra2ann-info-color", EventFeedOverlay.mapSource());
            Announcer.play(Announcer.P_ALARM, COOLDOWN_ALERT, "ann_sector", "ann_sector");
        });
        Events.on(SectorCaptureEvent.class, e -> {
            if(!Core.settings.getBool("ra2ann-campaign", true)) return;
            String name = sectorName(e.sector);
            EventFeedOverlay.show(Core.bundle.format("ra2ann.sector.captured.line", name), Float.NaN, Float.NaN, null, name, "ra2ann-info-color", EventFeedOverlay.mapSource());
            Announcer.play(Announcer.P_ALARM, COOLDOWN_ALERT, "ann_sector_captured", "ann_sector_captured");
        });

        Events.on(ResetEvent.class, e -> resetRound());

        Events.run(Trigger.update, this::update);
    }

    private void update(){
        Announcer.update();
        Announcer.checkLangReload();
        if(player == null || !state.isGame()) return;

        //监控单位:操控者切换要逐帧采样,不能等到 12 帧的聚合节流
        UnitWatch.update();

        if(!timer.get(12f)) return;

        LossTracker.flush();
        UnitReports.flush();
        ThreatScanner.update();
        ObjectiveWatch.update();

        //下一波前 5 秒预警
        if(state.rules.waves && state.rules.waveTimer && !state.gameOver && !waveWarned
        && state.wavetime > 0f && state.wavetime <= 5f * 60f){
            waveWarned = true;
            if(Core.settings.getBool("ra2ann-wave", true)){
                announceAtCore(Core.bundle.format("ra2ann.wave.warn.line", state.wave + 1), COOLDOWN_ALERT, nextWaveLine(), "ra2ann-wave-color", "ann_wave_warn", EventFeedOverlay.mapSource());
            }
        }

        //波次清空
        boolean waiting = logic.isWaitingWave();
        if(wasWaiting && !waiting && state.rules.waves && Core.settings.getBool("ra2ann-wave", true)){
            announceAtCore(Core.bundle.format("ra2ann.wave.cleared.line", state.wave), COOLDOWN_ALERT, "ann_wave_cleared", "ra2ann-wave-color", "ann_wave_cleared", EventFeedOverlay.mapSource());
        }
        wasWaiting = waiting;

        //全核心血量监测:多人客户端与多核心地图下都能定位到实际受袭/告急的那一座核心
        Seq<CoreBlock.CoreBuild> cores = player.team().cores();
        if(cores != null && !cores.isEmpty()){
            for(CoreBlock.CoreBuild core : cores){
                if(core == null || core.dead) continue;
                float hp = core.healthf();
                Float prev = lastCoreHealths.get(core.id);
                if(prev != null && hp < prev - 0.02f){
                    playCoreAttack(core);
                }
                lastCoreHealths.put(core.id, hp);

                if(!coreCriticalReported.contains(core.id) && hp < 0.5f){
                    coreCriticalReported.add(core.id);
                    if(Core.settings.getBool("ra2ann-base", true)){
                        announceAt(Core.bundle.get("ra2ann.core.critical.line", "ann_core_critical"),
                            core.x, core.y, COOLDOWN_ALERT, "ann_core_critical", "ra2ann-base-color", "ann_core_critical", friendlyTeamSource());
                    }
                }else if(coreCriticalReported.contains(core.id) && hp > 0.6f){
                    coreCriticalReported.remove(core.id);
                }
            }
            if(lastCoreHealths.size > cores.size + 16){
                lastCoreHealths.clear();
                for(CoreBlock.CoreBuild core : cores){
                    if(core != null && !core.dead) lastCoreHealths.put(core.id, core.healthf());
                }
            }
        }else{
            lastCoreHealths.clear();
            coreCriticalReported.clear();
        reactorOverheatReported.clear();
        }

        //我方反应堆过热(按 NuclearReactor 类型索引扫描) + 电力不足监测
        if(Core.settings.getBool("ra2ann-base", true)){
            checkReactors();
            float deficit = 0f;
            var data = player.team().data();
            if(data != null){
                powerGraphs.clear();
                for(Building b : data.buildings){
                    if(b.power != null && b.power.graph != null){
                        powerGraphs.add(b.power.graph);
                    }
                }
                for(PowerGraph graph : powerGraphs){
                    deficit += graph.getPowerNeeded() - graph.getPowerProduced();
                }
            }
            if(deficit > 2f){
                lowPowerTicks += 12f;
                if(lowPowerTicks > 20f * 60f){
                    lowPowerTicks = 0f;
                    showAtCore("ra2ann.low.power.line", COOLDOWN_ALERT, "ann_low_power", "ra2ann-base-color", "ann_low_power", friendlyTeamSource());
                }
            }else{
                lowPowerTicks = 0f;
            }
        }
    }

    private void ensureReactorBlocks(){
        if(reactorBlocksLoaded) return;
        reactorBlocksLoaded = true;
        reactorBlocks.clear();
        if(content == null || content.blocks() == null) return;
        for(Block block : content.blocks()){
            if(block instanceof NuclearReactor reactor){
                reactorBlocks.add(reactor);
            }
        }
    }

    /** 按 NuclearReactor 方块类型直接查 TeamData 索引,只遍历本方反应堆,不扫描无关建筑。 */
    private void checkReactors(){
        if(player == null || player.team() == null) return;
        var data = player.team().data();
        if(data == null) return;
        ensureReactorBlocks();
        for(NuclearReactor block : reactorBlocks){
            Seq<Building> list = data.getBuildings(block);
            if(list == null || list.isEmpty()) continue;
            float threshold = Math.max(0.5f, block.flashThreshold);
            for(Building b : list){
                if(!(b instanceof NuclearReactor.NuclearReactorBuild reactor) || reactor.dead) continue;
                if(!reactorOverheatReported.contains(reactor.id) && reactor.heat >= threshold){
                    reactorOverheatReported.add(reactor.id);
                    long now = Time.millis();
                    if(now - lastReactorAlertAt >= COOLDOWN_ALERT){
                        lastReactorAlertAt = now;
                        announceAt(Core.bundle.get("ra2ann.reactor.line", "ann_reactor"),
                            reactor.x, reactor.y, 0L, "ann_reactor", "ra2ann-base-color", "ann_reactor", friendlyTeamSource());
                    }
                }else if(reactorOverheatReported.contains(reactor.id) && reactor.heat < threshold * 0.6f){
                    reactorOverheatReported.remove(reactor.id);
                }
            }
        }
    }

    /** 定位当前受袭的核心:优先选相对上次采样掉血最多的,其次选最近受击(hitTime 最大),最后回退到血量最低或主核心。 */
    private CoreBlock.CoreBuild findAttackedCore(){
        if(player == null || player.team() == null) return null;
        Seq<CoreBlock.CoreBuild> cores = player.team().cores();
        if(cores == null || cores.isEmpty()) return player.team().core();
        if(cores.size == 1) return cores.first();

        CoreBlock.CoreBuild bestDropCore = null;
        float bestDrop = 0f;
        CoreBlock.CoreBuild bestHitCore = null;
        float bestHit = 0f;
        CoreBlock.CoreBuild lowestHpCore = null;
        float lowestHp = 1f;

        for(CoreBlock.CoreBuild core : cores){
            if(core == null || core.dead) continue;
            float hp = core.healthf();
            Float prev = lastCoreHealths.get(core.id);
            if(prev != null){
                float drop = prev - hp;
                if(drop > bestDrop){
                    bestDrop = drop;
                    bestDropCore = core;
                }
            }
            if(core.hitTime > bestHit){
                bestHit = core.hitTime;
                bestHitCore = core;
            }
            if(hp < lowestHp){
                lowestHp = hp;
                lowestHpCore = core;
            }
        }

        if(bestDropCore != null) return bestDropCore;
        if(bestHitCore != null) return bestHitCore;
        if(lowestHpCore != null) return lowestHpCore;
        return player.team().core();
    }

    private void playCoreAttack(CoreBlock.CoreBuild core){
        if(!Core.settings.getBool("ra2ann-base", true) || !Core.settings.getBool("ra2ann-core-damage", true)) return;
        long cooldown = Math.max(5, Core.settings.getInt("ra2ann-core-damage-cooldown", 60)) * 1000L;
        long now = Time.millis();
        if(now - lastCoreAttackAt < cooldown) return;
        lastCoreAttackAt = now;

        float x = Float.NaN, y = Float.NaN;
        if(core != null){
            x = core.x;
            y = core.y;
            lastCoreHealths.put(core.id, core.healthf());
        }else if(player != null && player.team() != null && player.team().core() != null){
            x = player.team().core().x;
            y = player.team().core().y;
        }
        announceAt(Core.bundle.get("ra2ann.core.attack.line", "ann_core_attack"), x, y, 0L,
            "ann_core_attack", "ra2ann-base-color", "ann_core_attack", friendlyTeamSource());
    }

    /** 首领波预警:按首领是空中还是地面单位选“空军来袭/装甲营来袭”,再接单位名。 */
    private void checkGuardian(){
        if(!Core.settings.getBool("ra2ann-boss", true)) return;
        int max = 10;
        int winWave = state.rules.winWave > 0 ? state.rules.winWave : Integer.MAX_VALUE;

        for(int i = state.wave - 1; i <= Math.min(state.wave + max, winWave - 2); i++){
            for(SpawnGroup group : state.rules.spawns){
                if(group.effect == StatusEffects.boss && group.getSpawned(i) > 0){
                    if((i + 2) - state.wave == 1){
                        UnitType type = group.type;
                        String line = type != null && type.flying ? "ann_force_air" : "ann_boss";
                        String name = type == null ? Core.bundle.get("ra2ann.unknown.target", "?") : type.localizedName;
                        announceAtCore(Core.bundle.format("ra2ann.boss.line", name), COOLDOWN_ALERT, line,
                            "ra2ann-attack-color", "ann_boss", EventFeedOverlay.mapSource(), nameKey(type));
                    }
                    return;
                }
            }
        }
    }

    private void resetRound(){
        Announcer.reset();
        ThreatScanner.reset();
        ObjectiveWatch.reset();
        ControlWatch.reset();
        LossTracker.reset();
        UnitReports.reset();
        UnitWatch.reset();
        detectedAt.clear();
        lastCoreHealths.clear();
        coreCriticalReported.clear();
        waveWarned = false;
        wasWaiting = false;
        lowPowerTicks = 0f;
        lastCoreAttackAt = 0L;
        lastReactorAlertAt = 0L;
        lastTargetDestroyedAt = 0L;
        lastFriendlyHighValueLostAt = 0L;
        AnnouncementHistory.nextRound();
        EventFeedOverlay.clear();
    }

    //endregion

    //region detection (high value + watch list)

    private void detect(Unit unit){
        detect(unit, null);
    }

    private void detect(Unit unit, Building spawner){
        if(player == null || unit == null || unit.type == null || unit.team == player.team() || isMissile(unit)) return;
        boolean inWorld = unit.isAdded();
        //兵厂/升级器产出的单位在 payload 里就触发 UnitCreateEvent(x=y=0),用产出的建筑兜底定位。
        float x = !inWorld && spawner != null ? spawner.x : unit.x;
        float y = !inWorld && spawner != null ? spawner.y : unit.y;
        if(watchDetected(unit, x, y)) return;
        if(!highValueMatches(unit)) return;
        if(!cooldownOk("unit:" + unit.type.name)) return;

        String name = unit.type.localizedName;
        EventFeedOverlay.show(Core.bundle.format("ra2ann.high.value.unit.detected", name), x, y, unit.type.uiIcon, name,
            "ra2ann-high-value-color", EventFeedOverlay.teamSource(unit.team));
        Announcer.chain(Announcer.P_ALARM, 0L, null, categoryLine(unit.type), nameKey(unit.type));
    }

    /** @return true when the unit is on the watch list and the detection was handled. */
    private boolean watchDetected(Unit unit, float x, float y){
        if(!watchMatches(unit.type)) return false;
        if(!cooldownOk("watch:" + unit.type.name)) return true;

        String name = unit.type.localizedName;
        EventFeedOverlay.show(Core.bundle.format("ra2ann.watch.unit.detected", name), x, y, unit.type.uiIcon, name,
            "ra2ann-high-value-color", EventFeedOverlay.teamSource(unit.team));
        Announcer.chain(Announcer.P_ALARM, 0L, null, categoryLine(unit.type), nameKey(unit.type));
        return true;
    }

    /** @return true when the destroyed unit was on the watch list. */
    private boolean watchKill(Unit unit){
        if(!watchMatches(unit.type)) return false;
        if(!cooldownOk("watchkill:" + unit.type.name)) return true;

        String name = unit.type.localizedName;
        EventFeedOverlay.show(Core.bundle.format("ra2ann.watch.unit.destroyed", name), unit.x, unit.y, unit.type.uiIcon, name,
            "ra2ann-high-value-color", EventFeedOverlay.teamSource(unit.team));
        announceTargetDestroyed(nameKey(unit.type));
        return true;
    }

    /**
     * 我方高价值单位被摧毁的独立播报。
     * 命中高价值规则且开关开启时单独走高优先级卡片与语音,不再混入普通单位损失聚合。
     */
    private boolean friendlyHighValueLost(Unit unit){
        if(!Core.settings.getBool("ra2ann-friendly-high-value-loss", true)) return false;
        if(!highValueRuleMatches(unit)) return false;
        String name = unit.type.localizedName;
        EventFeedOverlay.show(Core.bundle.format("ra2ann.friendly.high.value.unit", name), unit.x, unit.y, unit.type.uiIcon, name,
            "ra2ann-friendly-high-value-color", EventFeedOverlay.teamSource(unit.team));
        announceFriendlyHighValueLost("ann_unit_lost", nameKey(unit.type));
        return true;
    }

    /**
     * 我方高价值建筑被摧毁的独立播报。
     * 命中高价值规则且开关开启时单独走高优先级卡片与语音,不再混入普通建筑损失聚合。
     */
    private boolean friendlyHighValueLost(Building build, float x, float y){
        if(!Core.settings.getBool("ra2ann-friendly-high-value-loss", true)) return false;
        if(!highValueRuleMatches(build)) return false;
        String name = build.block.localizedName;
        EventFeedOverlay.show(Core.bundle.format("ra2ann.friendly.high.value.block", name), x, y, build.block.uiIcon, name,
            "ra2ann-friendly-high-value-color", EventFeedOverlay.teamSource(build.team));
        announceFriendlyHighValueLost("ann_structure_lost", blockKey(build.block));
        return true;
    }

    /**
     * 我方高价值目标被摧毁时的语音警报(与敌方高价值目标独立节流,卡片不受节流影响)。
     */
    private void announceFriendlyHighValueLost(String voiceLine, String nameClip){
        long interval = Math.max(5, Core.settings.getInt("ra2ann-high-value-cooldown", 30)) * 1000L;
        int gapSeconds = Math.max(0, Math.min(8, Core.settings.getInt("ra2ann-voice-gap", 2)));
        long now = Time.millis();
        if(now - lastFriendlyHighValueLostAt < Math.max(interval, gapSeconds * 1000L)) return;
        lastFriendlyHighValueLostAt = now;
        Announcer.chain(Announcer.P_ALARM, 0L, null, voiceLine, nameClip);
    }

    /**
     * 高价值/自选目标被摧毁时的语音确认。
     * 这类语音是警报级(可打断低权重播报),必须再过一道“高价值/自选目标摧毁播报间隔”,
     * 且不短于全局“两条播报之间的最小间隔”,否则连续摧毁目标会无视频率设置连播。
     * 卡片不受节流影响:目标名与数量等信息永远照常显示。
     */
    private void announceTargetDestroyed(String nameClip){
        long interval = Math.max(5, Core.settings.getInt("ra2ann-high-value-cooldown", 30)) * 1000L;
        int gapSeconds = Math.max(0, Math.min(8, Core.settings.getInt("ra2ann-voice-gap", 2)));
        long now = Time.millis();
        if(now - lastTargetDestroyedAt < Math.max(interval, gapSeconds * 1000L)) return;
        lastTargetDestroyedAt = now;
        Announcer.chain(Announcer.P_ALARM, 0L, null, "ann_watch_destroyed", nameClip);
    }

    private boolean cooldownOk(String key){
        long now = Time.millis();
        if(now - detectedAt.get(key, 0L) < COOLDOWN_DETECT) return false;
        detectedAt.put(key, now);
        if(detectedAt.size > 256) detectedAt.clear();
        return true;
    }

    /** Matches a unit against the player-configured watch list (internal or localized names). */
    private boolean watchMatches(UnitType type){
        if(type == null || !Core.settings.getBool("ra2ann-watch", true)) return false;
        String configured = Core.settings.getString("ra2ann-watch-units", "");
        if(configured == null || configured.trim().isEmpty()) return false;
        String internal = type.name.toLowerCase();
        String local = type.localizedName.toLowerCase();
        for(String item : configured.split("[,，]")){
            String rule = item.trim().toLowerCase();
            if(rule.isEmpty()) continue;
            if(rule.equals(internal) || rule.equals(local)) return true;
        }
        return false;
    }

    private boolean highValueMatches(Unit unit){
        if(!Core.settings.getBool("ra2ann-high-value", true)) return false;
        return highValueRuleMatches(unit);
    }

    private boolean highValueMatches(Building build){
        if(!Core.settings.getBool("ra2ann-high-value", true)) return false;
        return highValueRuleMatches(build);
    }

    private boolean highValueRuleMatches(Unit unit){
        if(unit == null || unit.type == null) return false;
        for(String item : highValueRules()){
            String rule = item.trim().toLowerCase();
            if(rule.isEmpty()) continue;
            if(rule.equals("boss") && unit.isBoss()) return true;
            if(rule.length() == 2 && rule.charAt(0) == 't'){
                int wanted = rule.charAt(1) - '0';
                if(wanted >= 1 && wanted <= 5 && tier(unit.type) == wanted) return true;
            }
            if(rule.equals("unit:" + unit.type.name.toLowerCase())) return true;
        }
        return false;
    }

    private boolean highValueRuleMatches(Building build){
        if(build == null || build.block == null) return false;
        String name = build.block.name.toLowerCase();
        for(String item : highValueRules()){
            String rule = item.trim().toLowerCase();
            if(rule.equals("core") && build instanceof CoreBlock.CoreBuild) return true;
            if(rule.equals("block:" + name)) return true;
        }
        return false;
    }

    private String[] highValueRules(){
        String configured = Core.settings.getString("ra2ann-high-value-targets", HIGH_VALUE_DEFAULT);
        //与自选单位列表一致:中英文逗号都能用,避免中文输入法逗号把整行规则变成一个不命中的字符串
        return configured == null ? new String[0] : configured.split("[,，]");
    }

    /**
     * 单位等级(1-5)。v8 的 {@code UnitType} 没有 tier 字段,只能按内部名表判断;
     * 表覆盖原版两种星球的常规单位(Serpulo 7 条线 + Erekir 3 条线),模组单位用 {@code unit:<内部名>} 规则。
     */
    private static int tier(UnitType type){
        if(type == null || type.name == null) return -1;
        return switch(type.name.toLowerCase()){
            //Serpulo: 地面/支援/步行/空军/矿机/海军攻击/海军支援,Erekir: 坦克/机甲/飞船
            case "dagger", "nova", "crawler", "flare", "mono", "risso", "retusa",
                 "stell", "merui", "elude" -> 1;
            case "mace", "pulsar", "atrax", "horizon", "poly", "minke", "oxynoe",
                 "locus", "cleroi", "avert" -> 2;
            case "fortress", "quasar", "spiroct", "zenith", "mega", "bryde", "cyerce",
                 "precept", "anthicus", "obviate" -> 3;
            case "scepter", "vela", "arkyid", "antumbra", "quad", "sei", "aegires",
                 "vanquish", "tecta", "quell" -> 4;
            case "reign", "corvus", "toxopid", "eclipse", "oct", "omura", "navanax",
                 "conquer", "collaris", "disrupt" -> 5;
            default -> -1;
        };
    }

    //endregion

    //region announcement plumbing

    static boolean forceEnabled(){
        return Announcer.enabled() && Core.settings.getBool("ra2ann-force", true);
    }

    static boolean isMissile(Unit unit){
        return unit != null && (unit.isMissile() || unit.type instanceof MissileUnitType);
    }

    static String nameKey(UnitType type){
        return type == null ? null : "name-unit-" + type.name;
    }

    static String blockKey(Block block){
        return block == null ? null : "name-block-" + block.name;
    }

    /**
     * Picks the RA2 category line for a unit: the original advisor announces infantry / armor /
     * air / naval separately, which is what gives every report its "详细类别".
     */
    static String categoryLine(UnitType type){
        if(type == null) return "ann_force_armor";
        if(type.naval) return "ann_force_naval";
        if(type.flying) return "ann_force_air";
        return type.health >= 1000f ? "ann_force_armor" : "ann_force_infantry";
    }

    /**
     * Category line for the wave that is about to start, taken from the actual spawn composition.
     * 语音不要求准确,但也不该说反 —— 空中波次不该播“装甲营”。准确信息仍在卡片(波次号)里。
     */
    private String nextWaveLine(){
        int ground = 0, air = 0, naval = 0;
        for(SpawnGroup group : state.rules.spawns){
            if(group.type == null) continue;
            int count = group.getSpawned(state.wave); // 下一个波次的 0 基索引就是当前波号
            if(count <= 0) continue;
            if(group.type.naval) naval += count;
            else if(group.type.flying) air += count;
            else ground += count;
        }
        if(naval > ground && naval >= air) return "ann_force_naval";
        if(air > ground && air > naval) return "ann_force_air";
        return ground > 0 ? "ann_force_armor" : "ann_wave_warn";
    }

    private String sectorName(mindustry.type.Sector sector){
        try{
            String name = sector == null ? null : sector.name();
            return name == null || name.isEmpty() ? Core.bundle.get("ra2ann.unknown.sector", "?") : name;
        }catch(Throwable ignored){
            return Core.bundle.get("ra2ann.unknown.sector", "?");
        }
    }

    private EventFeedOverlay.Source friendlyTeamSource(){
        return EventFeedOverlay.teamSource(player == null ? null : player.team());
    }

    private void showAtCore(String messageKey, long cooldown, String sound, String colorKey, String cooldownKey, EventFeedOverlay.Source source){
        announceAtCore(Core.bundle.get(messageKey, sound), cooldown, sound, colorKey, cooldownKey, source);
    }

    /**
     * 卡片文字 + 语音一起播报:卡片负责“准确播报”(具体名称、数量、波及对象),
     * 语音只播索菲亚的固定台词,名称片段由 {@code ra2ann-voice-names} 决定是否附上。
     */
    private void announceAtCore(String message, long cooldown, String sound, String colorKey, String cooldownKey, EventFeedOverlay.Source source, String... nameClips){
        float x = Float.NaN, y = Float.NaN;
        if(player != null && player.team() != null && player.team().core() != null){
            x = player.team().core().x;
            y = player.team().core().y;
        }
        announceAt(message, x, y, cooldown, sound, colorKey, cooldownKey, source, nameClips);
    }

    private void announceAt(String message, float x, float y, long cooldown, String sound, String colorKey, String cooldownKey, EventFeedOverlay.Source source, String... nameClips){
        EventFeedOverlay.show(message, x, y, null, null, colorKey, source);
        Seq<String> keys = new Seq<>();
        keys.add(sound);
        for(String clip : nameClips){
            if(clip != null) keys.add(clip);
        }
        Announcer.chain(Announcer.P_ALARM, cooldown, cooldownKey, keys.toArray(String.class));
    }

    //endregion

    //region settings

    /** Neon aggregation contract: the settings page is built here so Neon can absorb it. */
    public void bekBuildSettings(SettingsMenuDialog.SettingsTable table){
        table.checkPref("ra2ann-enabled", true);
        SettingsRows.custom(table, t -> t.button(Core.bundle.get("ra2ann.history.title"), Icon.list,
            () -> new HistoryDialog().show()).height(45f).growX().padTop(7f).row());
        table.checkPref("ra2ann-history-button", true);

        SettingsRows.title(table, "ra2ann.category.voice");
        nameLangRow(table);
        table.checkPref("ra2ann-voice-names", false);
        table.sliderPref("ra2ann-voice-volume", 100, 0, 100, 5, value -> value + "%");
        table.sliderPref("ra2ann-voice-gap", 2, 0, 8, 1, value -> Core.bundle.format("ra2ann.seconds", value));

        SettingsRows.title(table, "ra2ann.category.announcements");
        table.checkPref("ra2ann-wave", true);
        table.checkPref("ra2ann-base", true);
        table.checkPref("ra2ann-core-damage", true);
        table.sliderPref("ra2ann-core-damage-cooldown", 60, 5, 300, 5, value -> Core.bundle.format("ra2ann.seconds", value));
        table.checkPref("ra2ann-loss-units", true);
        table.checkPref("ra2ann-loss-blocks", true);
        table.sliderPref("ra2ann-loss-cooldown", 15, 3, 120, 3, value -> Core.bundle.format("ra2ann.seconds", value));
        table.sliderPref("ra2ann-loss-block-cooldown", 45, 5, 300, 5, value -> Core.bundle.format("ra2ann.seconds", value));
        table.checkPref("ra2ann-unit-attack", true);
        table.checkPref("ra2ann-miner-attack", true);
        table.sliderPref("ra2ann-attack-cooldown", 20, 3, 120, 1, value -> Core.bundle.format("ra2ann.seconds", value));
        table.checkPref("ra2ann-unit-ready", true);
        table.sliderPref("ra2ann-ready-cooldown", 12, 3, 120, 1, value -> Core.bundle.format("ra2ann.seconds", value));
        table.checkPref("ra2ann-factory", true);
        table.checkPref("ra2ann-enemy-base", true);
        table.checkPref("ra2ann-boss", true);
        table.checkPref("ra2ann-force", true);
        table.sliderPref("ra2ann-force-min", 3, 1, 20, 1, value -> Integer.toString(value));
        table.sliderPref("ra2ann-force-cooldown", 30, 5, 180, 5, value -> Core.bundle.format("ra2ann.seconds", value));
        table.sliderPref("ra2ann-core-radius", 40, 10, 120, 5, value -> value + "t");
        table.checkPref("ra2ann-control-enemy", true);
        table.checkPref("ra2ann-control-friendly", true);
        table.checkPref("ra2ann-building-command", true);
        table.sliderPref("ra2ann-control-cooldown", 15, 3, 120, 3, value -> Core.bundle.format("ra2ann.seconds", value));
        table.checkPref("ra2ann-research", true);
        table.checkPref("ra2ann-campaign", true);
        table.checkPref("ra2ann-objective", true);
        table.checkPref("ra2ann-outcome", true);

        SettingsRows.title(table, "ra2ann.category.targets");
        table.checkPref("ra2ann-high-value", true);
        table.checkPref("ra2ann-friendly-high-value-loss", true);
        table.sliderPref("ra2ann-high-value-cooldown", 30, 5, 300, 5, value -> Core.bundle.format("ra2ann.seconds", value));
        table.textPref("ra2ann-high-value-targets", HIGH_VALUE_DEFAULT);
        table.checkPref("ra2ann-watch", true);
        table.textPref("ra2ann-watch-units", "");
        table.sliderPref("ra2ann-monitor-name-length", 12, 3, 32, 1, value -> value + "");
        table.sliderPref("ra2ann-monitor-banner-duration", 6, 3, 15, 1, value -> Core.bundle.format("ra2ann.seconds", value));
        SettingsRows.custom(table, t -> TypeFilters.addFilterButtons(t));

        SettingsRows.title(table, "ra2ann.category.ui");
        table.checkPref("ra2ann-ui-enabled", true);
        table.checkPref("ra2ann-ui-show-source", true);
        table.checkPref("ra2ann-marker-enabled", true);
        table.checkPref("ra2ann-line-enabled", true);
        table.checkPref("ra2ann-line-solid", true);
        table.sliderPref("ra2ann-toast-mode", 1, 0, 2, 1, this::toastModeLabel);
        table.sliderPref("ra2ann-toast-duration", 5, 2, 12, 1, value -> Core.bundle.format("ra2ann.seconds", value));
        table.sliderPref("ra2ann-ui-width", 320, 240, 560, 20, value -> value + "px");
        table.sliderPref("ra2ann-ui-scale", 100, 80, 160, 5, value -> value + "%");
        table.sliderPref("ra2ann-ui-opacity", 85, 30, 100, 5, value -> value + "%");
        table.sliderPref("ra2ann-ui-duration", 4, 1, 12, 1, value -> Core.bundle.format("ra2ann.seconds", value));
        table.sliderPref("ra2ann-marker-duration", 8, 2, 20, 1, value -> Core.bundle.format("ra2ann.seconds", value));
        table.sliderPref("ra2ann-ui-max-entries", 6, 3, 10, 1, value -> Integer.toString(value));
        table.sliderPref("ra2ann-ui-spacing", 4, 0, 12, 1, value -> value + "px");
        table.sliderPref("ra2ann-ui-offset-x", 12, 0, 1000, 4, value -> value + "px");
        table.sliderPref("ra2ann-ui-offset-y", 72, 0, 600, 4, value -> value + "px");
        table.sliderPref("ra2ann-line-width", 3, 1, 6, 1, value -> value + "px");
        table.sliderPref("ra2ann-line-alpha", 95, 35, 100, 5, value -> value + "%");

        SettingsRows.title(table, "ra2ann.category.colors");
        colorHint(table);
        colorRow(table, "ra2ann-card-alert-color", EventFeedOverlay.alertBackgroundHex());
        colorRow(table, "ra2ann-card-info-color", EventFeedOverlay.infoBackgroundHex());
        for(String[] category : EventFeedOverlay.colorCategories){
            categoryColorRow(table, category[0]);
        }

        SettingsRows.custom(table, t -> t.button(Core.bundle.get("ra2ann.test", "Test announcement"), () -> {
            String[] keys = Announcer.FIXED_LINES;
            String key = keys[(int)(Math.random() * keys.length)];
            EventFeedOverlay.show(Core.bundle.get("ra2ann.test.line", key), Float.NaN, Float.NaN, null, null, null, EventFeedOverlay.systemSource());
            Announcer.play(Announcer.P_INFO, 0L, null, key);
        }).width(220f).padTop(8f).row());
    }

    /** Name-pack language toggle: 中文/English unit & building names (RA2 lines are shared). */
    private void nameLangRow(SettingsMenuDialog.SettingsTable table){
        SettingsRows.custom(table, t -> {
            nameLangButton = t.button("", Styles.flatTogglet, () -> {
                Core.settings.put("ra2ann-name-lang", "en".equals(Announcer.nameLang()) ? "zh" : "en");
                reloadVoicePack();
                refreshNameLangButton();
            }).width(320f).height(45f).padTop(7f).get();
            refreshNameLangButton();
            t.row();
        });
    }

    private void refreshNameLangButton(){
        if(nameLangButton == null) return;
        String current = Core.bundle.get("en".equals(Announcer.nameLang()) ? "ra2ann.lang.en" : "ra2ann.lang.zh", "?");
        nameLangButton.setText(Core.bundle.format("ra2ann.lang.current", current));
    }

    /** 原版提示框模式:0 关闭 / 1 卡片关闭时兜底 / 2 每次播报都弹。 */
    private String toastModeLabel(int value){
        if(value <= 0) return Core.bundle.get("ra2ann.toast.off", "off");
        return Core.bundle.get(value == 1 ? "ra2ann.toast.fallback" : "ra2ann.toast.always", "?");
    }

    /** 颜色区说明:一行两个色块的读法。 */
    private void colorHint(SettingsMenuDialog.SettingsTable table){
        SettingsRows.custom(table, t -> {
            Label hint = new Label(Core.bundle.get("ra2ann.colors.hint",
                "Each row has two swatches: accent (bar / line / marker) and card background."));
            hint.setWrap(true);
            hint.setColor(Color.lightGray);
            t.add(hint).colspan(2).growX().left().padLeft(10f).padTop(2f).padBottom(2f).row();
        });
    }

    /** 警报/情报两档默认底色:小类没有单独设置时跟随它们。 */
    private void colorRow(SettingsMenuDialog.SettingsTable table, String colorKey, String colorDefault){
        String label = Core.bundle.get("setting." + colorKey + ".name", colorKey);
        SettingsRows.custom(table, t -> {
            Table row = new Table();
            row.add(label).growX().height(45f).left().padLeft(10f);
            String value = Core.settings.getString(colorKey, colorDefault);
            TextButton swatch = row.button(value, Styles.flatTogglet, () -> showColorEditor(colorKey, colorDefault))
                .width(112f).height(45f).padLeft(6f).get();
            swatch.getLabel().setColor(parseHexOr(value, colorDefault));
            //重建(原版 rebuild / MindustryX build)会换一个新按钮,这里始终指向最新实例
            colorSwatches.put(colorKey, swatch);
            t.add(row).minWidth(Math.min(500f, Core.graphics.getWidth() / 1.2f / Scl.scl(1f)))
                .fillX().height(45f).left().padTop(7f);
            t.row();
        });
    }

    /** 播报小类:左色块=强调色(侧边条/连线/浮标),右色块=该小类自己的卡片底色。 */
    private void categoryColorRow(SettingsMenuDialog.SettingsTable table, String accentKey){
        String label = Core.bundle.get("setting." + accentKey + ".name", accentKey);
        String backgroundKey = EventFeedOverlay.backgroundKey(accentKey);
        SettingsRows.custom(table, t -> {
            Table row = new Table();
            row.add(label).growX().height(45f).left().padLeft(10f);

            String accent = EventFeedOverlay.accentHex(accentKey);
            String accentDefault = EventFeedOverlay.accentDefaultHex(accentKey);
            TextButton accentSwatch = row.button(accent, Styles.flatTogglet,
                    () -> showColorEditor(accentKey, accentDefault))
                .width(112f).height(45f).padLeft(6f)
                .tooltip(Core.bundle.get("ra2ann.color.accent.hint", "Accent: left bar, connection line and marker.")).get();
            accentSwatch.getLabel().setColor(parseHexOr(accent, accentDefault));
            colorSwatches.put(accentKey, accentSwatch);

            String background = EventFeedOverlay.cardBackgroundHex(accentKey);
            TextButton backgroundSwatch = row.button(backgroundText(background), Styles.flatTogglet,
                    () -> showColorEditor(backgroundKey, EventFeedOverlay.defaultBackgroundHex(accentKey), true))
                .width(112f).height(45f).padLeft(6f)
                .tooltip(Core.bundle.get("ra2ann.color.background.hint", "Card background; follows the alert/info default until set.")).get();
            backgroundSwatch.getLabel().setColor(parseHexOr(background, "ffffff"));
            colorSwatches.put(backgroundKey, backgroundSwatch);

            t.add(row).minWidth(Math.min(500f, Core.graphics.getWidth() / 1.2f / Scl.scl(1f)))
                .fillX().height(45f).left().padTop(7f);
            t.row();
        });
    }

    private static String backgroundText(String value){
        return Core.bundle.get("ra2ann.color.bgShort", "BG") + " " + value;
    }

    /** 设置变动后统一刷新所有色块:改警报/情报默认底色时,继承它的小类底色也要跟着变。 */
    private void refreshColorSwatches(){
        updateSwatch("ra2ann-card-alert-color", EventFeedOverlay.alertBackgroundHex(), false);
        updateSwatch("ra2ann-card-info-color", EventFeedOverlay.infoBackgroundHex(), false);
        for(String[] category : EventFeedOverlay.colorCategories){
            updateSwatch(category[0], EventFeedOverlay.accentHex(category[0]), false);
            updateSwatch(category[1], EventFeedOverlay.cardBackgroundHex(category[0]), true);
        }
    }

    private void updateSwatch(String key, String value, boolean background){
        TextButton swatch = colorSwatches.get(key);
        if(swatch == null) return;
        swatch.setText(background ? backgroundText(value) : value);
        swatch.getLabel().setColor(parseHexOr(value, "ffffff"));
    }

    private void showColorEditor(String key, String colorDefault){
        showColorEditor(key, colorDefault, false);
    }

    /** @param inheritable 底色键:删掉覆盖值即回落到警报/情报默认底色 */
    private void showColorEditor(String key, String colorDefault, boolean inheritable){
        String current = Core.settings.getString(key, colorDefault);
        String title = Core.bundle.get("ra2ann.color.title", "Color");
        if(inheritable) title += " - " + Core.bundle.get("setting." + key + ".name", key);
        BaseDialog dialog = new BaseDialog(title);
        dialog.cont.margin(16f);

        if(inheritable){
            Label hint = new Label(Core.bundle.get("ra2ann.color.inherit.hint",
                "Unset follows the alert/info default background."));
            hint.setWrap(true);
            hint.setColor(Color.lightGray);
            dialog.cont.add(hint).width(320f).padBottom(6f).row();
        }

        Table top = new Table();
        Image preview = new Image(Tex.whiteui);
        preview.setColor(parseHexOr(current, colorDefault));
        TextField field = new TextField(current == null ? "" : current, Styles.defaultField);
        field.setMessageText("ef3d46");
        field.addListener(new ChangeListener(){
            @Override
            public void changed(ChangeListener.ChangeEvent event, Element actor){
                preview.setColor(parseHexOr(field.getText(), colorDefault));
            }
        });
        top.add(preview).size(48f).padRight(12f);
        top.add(field).width(200f).height(48f);
        dialog.cont.add(top).row();

        Table grid = new Table();
        for(int i = 0; i < colorPresets.length; i++){
            String hex = colorPresets[i];
            TextButton preset = grid.button(hex, Styles.flatTogglet, () -> field.setText(hex)).size(76f, 40f).get();
            preset.getLabel().setColor(Color.valueOf(hex));
            if((i + 1) % 7 == 0) grid.row();
        }
        dialog.cont.add(grid).padTop(10f).row();

        dialog.buttons.defaults().width(120f);
        if(inheritable){
            dialog.buttons.button(Core.bundle.get("ra2ann.color.inherit", "Use default"), () -> {
                Core.settings.remove(key);
                refreshColorSwatches();
                dialog.hide();
            });
        }
        dialog.buttons.button("@ok", () -> {
            String value = field.getText().trim().replace("#", "").toLowerCase();
            if(value.matches("[0-9a-f]{6}([0-9a-f]{2})?")){
                Core.settings.put(key, value);
                refreshColorSwatches();
                dialog.hide();
            }
        });
        dialog.buttons.button("@cancel", dialog::hide);
        dialog.show();
    }

    private static Color parseHexOr(String value, String fallback){
        if(value != null){
            String clean = value.trim().replace("#", "");
            if(clean.length() == 6 || clean.length() == 8){
                try{
                    return Color.valueOf(clean);
                }catch(Throwable ignored){
                }
            }
        }
        return Color.valueOf(fallback);
    }

    //endregion
}