package com.aeonpaths.data;

import com.aeonpaths.path.AeonPath;
import com.aeonpaths.path.PathStage;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 玩家命途档案（Path Core 核心数据）。
 * 通过 NeoForge 数据附件挂在玩家身上，随玩家存档持久化，死亡保留。
 *
 * anchorState: 0=未锚定 1=初始共鸣试炼中 2=已锚定
 * transferState: 0=无 1=理念理解 2=命途试炼 3=旧命途告别（待最终确认）
 */
public class PlayerPathData {
    public static final int DATA_VERSION = 2;

    public static final int ANCHOR_UNANCHORED = 0;
    public static final int ANCHOR_TRIAL = 1;
    public static final int ANCHOR_ANCHORED = 2;

    public static final int TRANSFER_NONE = 0;
    public static final int TRANSFER_UNDERSTANDING = 1;
    public static final int TRANSFER_TRIAL = 2;
    public static final int TRANSFER_FAREWELL = 3;

    /** 一段已结束的命途旅程记录：转锚后保留为命途印记/旅途档案。 */
    public record HistoryEntry(String pathId, int maxStage, long anchoredAtMillis, long leftAtMillis) {
        public static final Codec<HistoryEntry> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.STRING.fieldOf("path").forGetter(HistoryEntry::pathId),
                Codec.INT.fieldOf("max_stage").forGetter(HistoryEntry::maxStage),
                Codec.LONG.fieldOf("anchored_at").forGetter(HistoryEntry::anchoredAtMillis),
                Codec.LONG.fieldOf("left_at").forGetter(HistoryEntry::leftAtMillis)
        ).apply(instance, HistoryEntry::new));
    }

    public int dataVersion = DATA_VERSION;
    public String currentPathId = "";
    public int anchorState = ANCHOR_UNANCHORED;
    public String trialPathId = "";
    public int trialProgress = 0;
    public int resonance = 0;
    public int pathResource = 0;
    public int currentRunMaxStage = 1;
    public long currentRunAnchoredAtMillis = 0;
    public int transferState = TRANSFER_NONE;
    public String transferTargetId = "";
    public int transferProgress = 0;
    public long transferCooldownUntilMillis = 0;
    public List<HistoryEntry> history = new ArrayList<>();
    public List<String> gazeRecords = new ArrayList<>();
    /** V0.2 权能运行状态（负荷、冷却、标记、历史快照）。旧存档缺失时用默认值。 */
    public AbilityState ability = new AbilityState();

    /**
     * 权能运行状态。load = -1 表示尚未初始化（按当前阶段上限视为满负荷）。
     * 快照槽 1/2/3 为记忆命途「历史回溯」用：每 10 秒滚动记录一次生命与饱食度，
     * 槽 3 约为 30 秒前的状态。
     */
    public static class AbilityState {
        public int load = -1;
        public Map<String, Long> cooldowns = new HashMap<>();
        public String markedUuid = "";
        public long markedUntilTick = 0;
        public long strikeUntilTick = 0;
        public long lastResourceGainTick = -100;
        public float snap1Health = 0;
        public int snap1Food = 0;
        public long snap1Tick = 0;
        public float snap2Health = 0;
        public int snap2Food = 0;
        public long snap2Tick = 0;
        public float snap3Health = 0;
        public int snap3Food = 0;
        public long snap3Tick = 0;

        public AbilityState() {
        }

        public AbilityState(int load, Map<String, Long> cooldowns, String markedUuid, long markedUntilTick,
                            long strikeUntilTick, long lastResourceGainTick,
                            float snap1Health, int snap1Food, long snap1Tick,
                            float snap2Health, int snap2Food, long snap2Tick,
                            float snap3Health, int snap3Food, long snap3Tick) {
            this.load = load;
            this.cooldowns = new HashMap<>(cooldowns);
            this.markedUuid = markedUuid;
            this.markedUntilTick = markedUntilTick;
            this.strikeUntilTick = strikeUntilTick;
            this.lastResourceGainTick = lastResourceGainTick;
            this.snap1Health = snap1Health;
            this.snap1Food = snap1Food;
            this.snap1Tick = snap1Tick;
            this.snap2Health = snap2Health;
            this.snap2Food = snap2Food;
            this.snap2Tick = snap2Tick;
            this.snap3Health = snap3Health;
            this.snap3Food = snap3Food;
            this.snap3Tick = snap3Tick;
        }

        public static final Codec<AbilityState> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.INT.optionalFieldOf("load", -1).forGetter(s -> s.load),
                Codec.unboundedMap(Codec.STRING, Codec.LONG).optionalFieldOf("cooldowns", Map.of()).forGetter(s -> s.cooldowns),
                Codec.STRING.optionalFieldOf("marked_uuid", "").forGetter(s -> s.markedUuid),
                Codec.LONG.optionalFieldOf("marked_until", 0L).forGetter(s -> s.markedUntilTick),
                Codec.LONG.optionalFieldOf("strike_until", 0L).forGetter(s -> s.strikeUntilTick),
                Codec.LONG.optionalFieldOf("last_gain_tick", -100L).forGetter(s -> s.lastResourceGainTick),
                Codec.FLOAT.optionalFieldOf("snap1_health", 0f).forGetter(s -> s.snap1Health),
                Codec.INT.optionalFieldOf("snap1_food", 0).forGetter(s -> s.snap1Food),
                Codec.LONG.optionalFieldOf("snap1_tick", 0L).forGetter(s -> s.snap1Tick),
                Codec.FLOAT.optionalFieldOf("snap2_health", 0f).forGetter(s -> s.snap2Health),
                Codec.INT.optionalFieldOf("snap2_food", 0).forGetter(s -> s.snap2Food),
                Codec.LONG.optionalFieldOf("snap2_tick", 0L).forGetter(s -> s.snap2Tick),
                Codec.FLOAT.optionalFieldOf("snap3_health", 0f).forGetter(s -> s.snap3Health),
                Codec.INT.optionalFieldOf("snap3_food", 0).forGetter(s -> s.snap3Food),
                Codec.LONG.optionalFieldOf("snap3_tick", 0L).forGetter(s -> s.snap3Tick)
        ).apply(instance, AbilityState::new));
    }

    public PlayerPathData() {
    }

    public PlayerPathData(int dataVersion, String currentPathId, int anchorState, String trialPathId,
                          int trialProgress, int resonance, int pathResource, int currentRunMaxStage,
                          long currentRunAnchoredAtMillis, int transferState, String transferTargetId,
                          int transferProgress, long transferCooldownUntilMillis,
                          List<HistoryEntry> history, List<String> gazeRecords, AbilityState ability) {
        this.dataVersion = dataVersion;
        this.currentPathId = currentPathId;
        this.anchorState = anchorState;
        this.trialPathId = trialPathId;
        this.trialProgress = trialProgress;
        this.resonance = resonance;
        this.pathResource = pathResource;
        this.currentRunMaxStage = currentRunMaxStage;
        this.currentRunAnchoredAtMillis = currentRunAnchoredAtMillis;
        this.transferState = transferState;
        this.transferTargetId = transferTargetId;
        this.transferProgress = transferProgress;
        this.transferCooldownUntilMillis = transferCooldownUntilMillis;
        this.history = new ArrayList<>(history);
        this.gazeRecords = new ArrayList<>(gazeRecords);
        this.ability = ability == null ? new AbilityState() : ability;
    }

    public static final Codec<PlayerPathData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.INT.optionalFieldOf("data_version", DATA_VERSION).forGetter(d -> d.dataVersion),
            Codec.STRING.optionalFieldOf("current_path", "").forGetter(d -> d.currentPathId),
            Codec.INT.optionalFieldOf("anchor_state", ANCHOR_UNANCHORED).forGetter(d -> d.anchorState),
            Codec.STRING.optionalFieldOf("trial_path", "").forGetter(d -> d.trialPathId),
            Codec.INT.optionalFieldOf("trial_progress", 0).forGetter(d -> d.trialProgress),
            Codec.INT.optionalFieldOf("resonance", 0).forGetter(d -> d.resonance),
            Codec.INT.optionalFieldOf("path_resource", 0).forGetter(d -> d.pathResource),
            Codec.INT.optionalFieldOf("current_run_max_stage", 1).forGetter(d -> d.currentRunMaxStage),
            Codec.LONG.optionalFieldOf("current_run_anchored_at", 0L).forGetter(d -> d.currentRunAnchoredAtMillis),
            Codec.INT.optionalFieldOf("transfer_state", TRANSFER_NONE).forGetter(d -> d.transferState),
            Codec.STRING.optionalFieldOf("transfer_target", "").forGetter(d -> d.transferTargetId),
            Codec.INT.optionalFieldOf("transfer_progress", 0).forGetter(d -> d.transferProgress),
            Codec.LONG.optionalFieldOf("transfer_cooldown_until", 0L).forGetter(d -> d.transferCooldownUntilMillis),
            HistoryEntry.CODEC.listOf().optionalFieldOf("history", List.of()).forGetter(d -> d.history),
            Codec.STRING.listOf().optionalFieldOf("gaze_records", List.of()).forGetter(d -> d.gazeRecords),
            AbilityState.CODEC.optionalFieldOf("ability", new AbilityState()).forGetter(d -> d.ability)
    ).apply(instance, PlayerPathData::new));

    /** 当前有效负荷：未初始化（-1）时按阶段上限视为满值。 */
    public int effectiveLoad() {
        return ability.load < 0 ? stage().loadCap() : Math.min(ability.load, stage().loadCap());
    }

    public Optional<AeonPath> currentPath() {
        return AeonPath.byId(currentPathId);
    }

    public Optional<AeonPath> trialPath() {
        return AeonPath.byId(trialPathId);
    }

    public Optional<AeonPath> transferTarget() {
        return AeonPath.byId(transferTargetId);
    }

    public boolean isAnchored() {
        return anchorState == ANCHOR_ANCHORED && currentPath().isPresent();
    }

    public boolean isInTransfer() {
        return transferState != TRANSFER_NONE;
    }

    public PathStage stage() {
        return PathStage.fromResonance(resonance);
    }

    public CompoundTag toTag() {
        return CODEC.encodeStart(NbtOps.INSTANCE, this)
                .result()
                .filter(tag -> tag instanceof CompoundTag)
                .map(tag -> (CompoundTag) tag)
                .orElseGet(CompoundTag::new);
    }

    public static PlayerPathData fromTag(CompoundTag tag) {
        if (tag == null) {
            return new PlayerPathData();
        }
        return CODEC.parse(NbtOps.INSTANCE, tag).result().orElseGet(PlayerPathData::new);
    }
}
