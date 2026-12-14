package com.aeonpaths.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;

import java.util.HashMap;
import java.util.Map;

/**
 * V0.3 探索与生存数据（独立附件，与命途档案分开存放）：
 * 命途行为记录（初步版，V0.6 任务系统的数据地基）、记忆命途的地点锚点、
 * 若干被动权能的触发节流时间戳、记忆·意识留存的待返还经验。
 * 行为记录是玩家的终身记录，转锚不清除；地点锚点在转锚/强制锚定时清除。
 */
public class ExplorationData {
    public static final int DATA_VERSION = 1;

    public int dataVersion = DATA_VERSION;
    /** 理念行为计数，键为 ObjectiveType 的 id（如 plant_seeds）。 */
    public Map<String, Integer> behaviorCounts = new HashMap<>();
    /** 记忆·地点回溯的锚点。 */
    public boolean hasAnchor = false;
    public String anchorDim = "";
    public int anchorX = 0;
    public int anchorY = 0;
    public int anchorZ = 0;
    /** 被动触发节流（游戏刻）。 */
    public long lastWarnTick = -1000;
    public long lastDesperationTick = -1000;
    public long lastElationSaveTick = -1000;
    /** 记忆·意识留存：死亡时留存、复活时返还的经验点数。 */
    public int deathXp = 0;
    /** 践行折算共鸣的已发放水位（1.12.2）：理念行为每若干次折算 +1 共鸣，按此水位防重复发放、支持历史计数补发。 */
    public int practiceResonancePaid = 0;

    public ExplorationData() {
    }

    public ExplorationData(int dataVersion, Map<String, Integer> behaviorCounts,
                           boolean hasAnchor, String anchorDim, int anchorX, int anchorY, int anchorZ,
                           long lastWarnTick, long lastDesperationTick, long lastElationSaveTick, int deathXp,
                           int practiceResonancePaid) {
        this.dataVersion = dataVersion;
        this.behaviorCounts = new HashMap<>(behaviorCounts);
        this.hasAnchor = hasAnchor;
        this.anchorDim = anchorDim;
        this.anchorX = anchorX;
        this.anchorY = anchorY;
        this.anchorZ = anchorZ;
        this.lastWarnTick = lastWarnTick;
        this.lastDesperationTick = lastDesperationTick;
        this.lastElationSaveTick = lastElationSaveTick;
        this.deathXp = deathXp;
        this.practiceResonancePaid = practiceResonancePaid;
    }

    public static final Codec<ExplorationData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.INT.optionalFieldOf("data_version", DATA_VERSION).forGetter(d -> d.dataVersion),
            Codec.unboundedMap(Codec.STRING, Codec.INT).optionalFieldOf("behavior_counts", Map.of()).forGetter(d -> d.behaviorCounts),
            Codec.BOOL.optionalFieldOf("has_anchor", false).forGetter(d -> d.hasAnchor),
            Codec.STRING.optionalFieldOf("anchor_dim", "").forGetter(d -> d.anchorDim),
            Codec.INT.optionalFieldOf("anchor_x", 0).forGetter(d -> d.anchorX),
            Codec.INT.optionalFieldOf("anchor_y", 0).forGetter(d -> d.anchorY),
            Codec.INT.optionalFieldOf("anchor_z", 0).forGetter(d -> d.anchorZ),
            Codec.LONG.optionalFieldOf("last_warn_tick", -1000L).forGetter(d -> d.lastWarnTick),
            Codec.LONG.optionalFieldOf("last_desperation_tick", -1000L).forGetter(d -> d.lastDesperationTick),
            Codec.LONG.optionalFieldOf("last_elation_save_tick", -1000L).forGetter(d -> d.lastElationSaveTick),
            Codec.INT.optionalFieldOf("death_xp", 0).forGetter(d -> d.deathXp),
            Codec.INT.optionalFieldOf("practice_resonance_paid", 0).forGetter(d -> d.practiceResonancePaid)
    ).apply(instance, ExplorationData::new));

    public void clearAnchor() {
        hasAnchor = false;
        anchorDim = "";
        anchorX = 0;
        anchorY = 0;
        anchorZ = 0;
    }

    public CompoundTag toTag() {
        return CODEC.encodeStart(NbtOps.INSTANCE, this)
                .result()
                .filter(tag -> tag instanceof CompoundTag)
                .map(tag -> (CompoundTag) tag)
                .orElseGet(CompoundTag::new);
    }

    public static ExplorationData fromTag(CompoundTag tag) {
        if (tag == null) {
            return new ExplorationData();
        }
        return CODEC.parse(NbtOps.INSTANCE, tag).result().orElseGet(ExplorationData::new);
    }
}
