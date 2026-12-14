package com.aeonpaths.data;

import net.minecraft.nbt.CompoundTag;

/**
 * 客户端侧的命途档案缓存。只保存数据本身，不引用任何客户端类，
 * 因此可以安全地被通用网络代码引用；界面与 HUD 从这里读取。
 */
public final class ClientPathCache {
    private static volatile PlayerPathData current;
    private static volatile ExplorationData exploration;
    private static volatile QuestData quest;
    private static volatile EventData event;
    private static volatile TrialData trial;
    private static volatile boolean hasData;

    private ClientPathCache() {
    }

    public static void update(CompoundTag tag, CompoundTag explorationTag, CompoundTag questTag,
                              CompoundTag eventTag, CompoundTag trialTag) {
        current = PlayerPathData.fromTag(tag);
        exploration = ExplorationData.fromTag(explorationTag);
        quest = QuestData.fromTag(questTag);
        event = EventData.fromTag(eventTag);
        trial = TrialData.fromTag(trialTag);
        hasData = true;
    }

    public static void clear() {
        current = null;
        exploration = null;
        quest = null;
        event = null;
        trial = null;
        hasData = false;
    }

    public static boolean hasData() {
        return hasData;
    }

    /** 可能为 null（尚未收到服务端同步）。 */
    public static PlayerPathData current() {
        return current;
    }

    /** 可能为 null（尚未收到服务端同步）。 */
    public static ExplorationData exploration() {
        return exploration;
    }

    /** 可能为 null（尚未收到服务端同步）。 */
    public static QuestData quest() {
        return quest;
    }

    /** 可能为 null（尚未收到服务端同步）。 */
    public static EventData event() {
        return event;
    }

    /** 可能为 null（尚未收到服务端同步）。 */
    public static TrialData trial() {
        return trial;
    }
}
