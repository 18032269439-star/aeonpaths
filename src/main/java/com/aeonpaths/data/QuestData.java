package com.aeonpaths.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;

import java.util.ArrayList;
import java.util.List;

/**
 * V0.6 任务与成长数据（独立附件）：
 * 升阶试炼（已达成的最高阶段、已通过试炼的位掩码、当前试炼进度）与
 * 命途任务链（当前任务序号与进度、已完成任务记录）。
 * 试炼与任务链都属于「当前命途这一程」：转锚/强制锚定到另一条命途时，
 * 由 PathService.quest() 在路径不一致时自动重置本程状态；
 * 已完成任务记录（completedQuests）是历史档案，不随转锚清除。
 */
public class QuestData {
    /** 本程状态所属的命途 id（与当前命途不一致时自动重置本程状态）。 */
    public String runPathId = "";
    /** 已通过升阶试炼并正式达成的阶段（1–5）。共鸣可以先涨，阶段以此为准入门槛。 */
    public int attainedStage = 1;
    /** 已通过的升阶试炼位掩码：bit (stage-2) 对应阶段 II–V 的试炼。 */
    public int trialMask = 0;
    /** 当前下一阶段试炼的进度。 */
    public int trialProgress = 0;
    /** 命途任务链当前序号（在本命途任务列表中的下标）。 */
    public int questIndex = 0;
    /** 当前任务进度。 */
    public int questProgress = 0;
    /** 已完成任务 id 记录（历史档案）。 */
    public List<String> completedQuests = new ArrayList<>();

    public boolean isTrialDone(int stageIndex) {
        if (stageIndex <= 1) {
            return true;
        }
        return (trialMask & (1 << (stageIndex - 2))) != 0;
    }

    public void markTrialDone(int stageIndex) {
        if (stageIndex >= 2) {
            trialMask |= (1 << (stageIndex - 2));
        }
    }

    /** 换命途时重置本程状态（已完成任务记录保留）。 */
    public void resetRun(String pathId) {
        runPathId = pathId;
        attainedStage = 1;
        trialMask = 0;
        trialProgress = 0;
        questIndex = 0;
        questProgress = 0;
    }

    public static final Codec<QuestData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.optionalFieldOf("run_path", "").forGetter(d -> d.runPathId),
            Codec.INT.optionalFieldOf("attained_stage", 1).forGetter(d -> d.attainedStage),
            Codec.INT.optionalFieldOf("trial_mask", 0).forGetter(d -> d.trialMask),
            Codec.INT.optionalFieldOf("trial_progress", 0).forGetter(d -> d.trialProgress),
            Codec.INT.optionalFieldOf("quest_index", 0).forGetter(d -> d.questIndex),
            Codec.INT.optionalFieldOf("quest_progress", 0).forGetter(d -> d.questProgress),
            Codec.STRING.listOf().optionalFieldOf("completed_quests", List.of()).forGetter(d -> d.completedQuests)
    ).apply(instance, (runPath, attained, mask, trialProgress, questIndex, questProgress, completed) -> {
        QuestData data = new QuestData();
        data.runPathId = runPath;
        data.attainedStage = attained;
        data.trialMask = mask;
        data.trialProgress = trialProgress;
        data.questIndex = questIndex;
        data.questProgress = questProgress;
        data.completedQuests = new ArrayList<>(completed);
        return data;
    }));

    public CompoundTag toTag() {
        return CODEC.encodeStart(NbtOps.INSTANCE, this)
                .result()
                .filter(tag -> tag instanceof CompoundTag)
                .map(tag -> (CompoundTag) tag)
                .orElseGet(CompoundTag::new);
    }

    public static QuestData fromTag(CompoundTag tag) {
        if (tag == null) {
            return new QuestData();
        }
        return CODEC.parse(NbtOps.INSTANCE, tag).result().orElseGet(QuestData::new);
    }
}
