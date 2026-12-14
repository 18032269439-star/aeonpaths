package com.aeonpaths.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;

import java.util.ArrayList;
import java.util.List;

/**
 * TRIAL-REWORK 升阶试炼数据（第七附件，独立于 QuestData）：
 * 非令使阶段 II–V 的「命途修行试炼」本程状态与历史完成记录。
 *
 * 设计要点（修改书第 3、6 节）：
 * - 试炼属于「当前命途这一程」：runPathId 与当前命途不一致时由
 *   PathService.trial() 懒重置本程状态；历史记录（history）跨程保留。
 * - 检查点：completedMask 记录本次试炼已完成的环节，失败只重置当前环节。
 * - 旧版迁移：migrated 标记保证 V0.6 计数式试炼的通过记录只迁移一次，
 *   生成 version=legacy 的历史记录并点亮 completedTrials 对应位；
 *   已达成阶段（QuestData.attainedStage）永不因迁移改变。
 * - completedTrials 是本程内「新试炼已完成」的位掩码（bit stage-2 对应 II–V），
 *   与 QuestData.trialMask（旧版）分开保存，互不覆盖。
 */
public class TrialData {
    /** 本程状态所属命途 id。 */
    public String runPathId = "";
    /** 正在进行的试炼目标阶段（2–5）；0 表示无活动试炼。 */
    public int activeStage = 0;
    /** 当前环节序号（0 起）。 */
    public int activeStep = 0;
    /** 本次试炼已完成环节的位掩码（bit=环节序号）。 */
    public int completedMask = 0;
    /** 当前环节的通用进度计数（显示用/环节内逻辑用）。 */
    public int stepProgress = 0;
    /** 当前环节的子状态（如守护环节 awaiting/active）。 */
    public String stepState = "";
    /** 试炼锚点坐标 "x,y,z"（开放世界类试炼的场地中心）。 */
    public String anchor = "";
    /** 当前环节关键目标实体 UUID（守护目标等）。 */
    public String targetUuid = "";
    /** 本程已完成的新试炼位掩码：bit (stage-2) 对应阶段 II–V。 */
    public int completedTrials = 0;
    /** 历史完成记录："pathId;stage;version;mode;millis"，version 为 legacy 或定义版本。 */
    public List<String> history = new ArrayList<>();
    /** 旧版计数试炼记录是否已迁移（只迁移一次）。 */
    public boolean migrated = false;
    /** 队伍标识（多人协作，第 6 批完整化；空=单人）。 */
    public String partyId = "";
    /** 个人验证标记（多人关键环节的个人完成位）。 */
    public int personalMask = 0;
    /** 本次试炼开始时间（毫秒）。 */
    public long startedAt = 0L;
    /** 本次试炼最近更新时间（毫秒）。 */
    public long updatedAt = 0L;
    /** 活动试炼的定义版本。 */
    public int trialVersion = 0;

    public boolean hasActive() {
        return activeStage >= 2;
    }

    public boolean isTrialDone(int stageIndex) {
        if (stageIndex <= 1) {
            return true;
        }
        return (completedTrials & (1 << (stageIndex - 2))) != 0;
    }

    public void markTrialDone(int stageIndex) {
        if (stageIndex >= 2) {
            completedTrials |= (1 << (stageIndex - 2));
        }
    }

    public boolean isStepDone(int stepIndex) {
        return (completedMask & (1 << stepIndex)) != 0;
    }

    public void markStepDone(int stepIndex) {
        completedMask |= (1 << stepIndex);
    }

    /** 清除活动试炼状态（完成/放弃/失败回退共用），保留完成位与历史。 */
    public void clearActive() {
        activeStage = 0;
        activeStep = 0;
        completedMask = 0;
        stepProgress = 0;
        stepState = "";
        anchor = "";
        targetUuid = "";
        partyId = "";
        personalMask = 0;
        startedAt = 0L;
        trialVersion = 0;
    }

    /** 换命途时重置本程状态（历史记录与迁移标记保留）。 */
    public void resetRun(String pathId) {
        runPathId = pathId;
        clearActive();
        completedTrials = 0;
        updatedAt = 0L;
    }

    public void recordHistory(String pathId, int stage, String version, String mode, long millis) {
        history.add(pathId + ";" + stage + ";" + version + ";" + mode + ";" + millis);
        if (history.size() > 40) {
            history.remove(0);
        }
    }

    public static final Codec<TrialData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.optionalFieldOf("run_path", "").forGetter(d -> d.runPathId),
            Codec.INT.optionalFieldOf("active_stage", 0).forGetter(d -> d.activeStage),
            Codec.INT.optionalFieldOf("active_step", 0).forGetter(d -> d.activeStep),
            Codec.INT.optionalFieldOf("completed_mask", 0).forGetter(d -> d.completedMask),
            Codec.INT.optionalFieldOf("step_progress", 0).forGetter(d -> d.stepProgress),
            Codec.STRING.optionalFieldOf("step_state", "").forGetter(d -> d.stepState),
            Codec.STRING.optionalFieldOf("anchor", "").forGetter(d -> d.anchor),
            Codec.STRING.optionalFieldOf("target_uuid", "").forGetter(d -> d.targetUuid),
            Codec.INT.optionalFieldOf("completed_trials", 0).forGetter(d -> d.completedTrials),
            Codec.STRING.listOf().optionalFieldOf("history", List.of()).forGetter(d -> d.history),
            Codec.BOOL.optionalFieldOf("migrated", false).forGetter(d -> d.migrated),
            Codec.STRING.optionalFieldOf("party_id", "").forGetter(d -> d.partyId),
            Codec.INT.optionalFieldOf("personal_mask", 0).forGetter(d -> d.personalMask),
            Codec.LONG.optionalFieldOf("started_at", 0L).forGetter(d -> d.startedAt),
            Codec.LONG.optionalFieldOf("updated_at", 0L).forGetter(d -> d.updatedAt),
            Codec.INT.optionalFieldOf("trial_version", 0).forGetter(d -> d.trialVersion)
    ).apply(instance, (runPath, activeStage, activeStep, completedMask, stepProgress, stepState,
                       anchor, targetUuid, completedTrials, history, migrated, partyId, personalMask,
                       startedAt, updatedAt, trialVersion) -> {
        TrialData data = new TrialData();
        data.runPathId = runPath;
        data.activeStage = activeStage;
        data.activeStep = activeStep;
        data.completedMask = completedMask;
        data.stepProgress = stepProgress;
        data.stepState = stepState;
        data.anchor = anchor;
        data.targetUuid = targetUuid;
        data.completedTrials = completedTrials;
        data.history = new ArrayList<>(history);
        data.migrated = migrated;
        data.partyId = partyId;
        data.personalMask = personalMask;
        data.startedAt = startedAt;
        data.updatedAt = updatedAt;
        data.trialVersion = trialVersion;
        return data;
    }));

    public CompoundTag toTag() {
        return CODEC.encodeStart(NbtOps.INSTANCE, this)
                .result()
                .filter(tag -> tag instanceof CompoundTag)
                .map(tag -> (CompoundTag) tag)
                .orElseGet(CompoundTag::new);
    }

    public static TrialData fromTag(CompoundTag tag) {
        if (tag == null) {
            return new TrialData();
        }
        return CODEC.parse(NbtOps.INSTANCE, tag).result().orElseGet(TrialData::new);
    }
}
