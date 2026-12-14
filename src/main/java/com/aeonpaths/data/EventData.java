package com.aeonpaths.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;

import java.util.ArrayList;
import java.util.List;

/**
 * V0.7 星神与事件数据（独立附件）：
 * - gazeRecords / events 是终身历史（转锚保留）：注视记录与特殊事件日志；
 * - 其余字段属于「当前命途这一程」：由 PathService.event() 在换命途时自动重置本程字段。
 * 注视记录编码："pathId;millis"；事件编码："kind;pathId;millis"。
 */
public class EventData {
    /** 本程状态所属命途 id。 */
    public String runPathId = "";
    /** 星神注视记录（终身）：每条命途至多一条。 */
    public List<String> gazeRecords = new ArrayList<>();
    /** 特殊事件日志（终身，最多保留 50 条）。 */
    public List<String> events = new ArrayList<>();
    /** 本程是否完成过宏大世界事件（干涉 ≥512 块，或阶段五展开领域）——注视资格之一。 */
    public boolean grandActDone = false;
    /** 注视加持到期时间（游戏刻）。 */
    public long gazeBuffUntil = 0;
    /** 上次「每日注视判定」所在的游戏日（gameTime/24000），-1 表示未判定。 */
    public long lastDayRoll = -1;
    /** 上次命途回响的游戏刻（节流）。 */
    public long lastEchoTick = -100000;
    /** 注视后续试炼进度（本程、本命途）。 */
    public int gazeTrialProgress = 0;
    /** 注视后续试炼是否完成。 */
    public boolean gazeTrialDone = false;

    public boolean hasGaze(String pathId) {
        return gazeMillis(pathId) > 0;
    }

    /** V0.9：令使转锚的难度倍数——离开曾被注视的命途时，理解/试炼需求 ×3；否则 ×1。 */
    public int transferCountMultiplier(String currentPathId) {
        return hasGaze(currentPathId) ? 3 : 1;
    }

    public long gazeMillis(String pathId) {
        for (String record : gazeRecords) {
            String[] parts = record.split(";");
            if (parts.length >= 2 && parts[0].equals(pathId)) {
                try {
                    return Long.parseLong(parts[1]);
                } catch (NumberFormatException ignored) {
                    return 0;
                }
            }
        }
        return 0;
    }

    /** 换命途时重置本程字段（注视记录与事件日志保留）。 */
    public void resetRun(String pathId) {
        runPathId = pathId;
        grandActDone = false;
        gazeBuffUntil = 0;
        lastDayRoll = -1;
        gazeTrialProgress = 0;
        gazeTrialDone = false;
    }

    public static final Codec<EventData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.optionalFieldOf("run_path", "").forGetter(d -> d.runPathId),
            Codec.STRING.listOf().optionalFieldOf("gaze_records", List.of()).forGetter(d -> d.gazeRecords),
            Codec.STRING.listOf().optionalFieldOf("events", List.of()).forGetter(d -> d.events),
            Codec.BOOL.optionalFieldOf("grand_act", false).forGetter(d -> d.grandActDone),
            Codec.LONG.optionalFieldOf("gaze_buff_until", 0L).forGetter(d -> d.gazeBuffUntil),
            Codec.LONG.optionalFieldOf("last_day_roll", -1L).forGetter(d -> d.lastDayRoll),
            Codec.LONG.optionalFieldOf("last_echo_tick", -100000L).forGetter(d -> d.lastEchoTick),
            Codec.INT.optionalFieldOf("gaze_trial_progress", 0).forGetter(d -> d.gazeTrialProgress),
            Codec.BOOL.optionalFieldOf("gaze_trial_done", false).forGetter(d -> d.gazeTrialDone)
    ).apply(instance, (runPath, gazeRecords, events, grandAct, buffUntil, dayRoll, echoTick,
                       trialProgress, trialDone) -> {
        EventData data = new EventData();
        data.runPathId = runPath;
        data.gazeRecords = new ArrayList<>(gazeRecords);
        data.events = new ArrayList<>(events);
        data.grandActDone = grandAct;
        data.gazeBuffUntil = buffUntil;
        data.lastDayRoll = dayRoll;
        data.lastEchoTick = echoTick;
        data.gazeTrialProgress = trialProgress;
        data.gazeTrialDone = trialDone;
        return data;
    }));

    public CompoundTag toTag() {
        return CODEC.encodeStart(NbtOps.INSTANCE, this)
                .result()
                .filter(tag -> tag instanceof CompoundTag)
                .map(tag -> (CompoundTag) tag)
                .orElseGet(CompoundTag::new);
    }

    public static EventData fromTag(CompoundTag tag) {
        if (tag == null) {
            return new EventData();
        }
        return CODEC.parse(NbtOps.INSTANCE, tag).result().orElseGet(EventData::new);
    }
}
