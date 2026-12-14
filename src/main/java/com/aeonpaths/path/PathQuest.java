package com.aeonpaths.path;

import java.util.ArrayList;
import java.util.List;

/**
 * V0.6 命途任务链：每条命途 4 环 sequential 任务，
 * 以理念行为（ObjectiveType）为目标，完成奖励共鸣与专属资源。
 * 任务按声明顺序推进；minStage 为开启所需的已达成阶段。
 */
public enum PathQuest {
    ABUNDANCE_SOWER("abundance_sower", AeonPath.ABUNDANCE, 1, ObjectiveType.PLANT_SEEDS, 10, 15, 10),
    ABUNDANCE_GUARDIAN("abundance_guardian", AeonPath.ABUNDANCE, 2, ObjectiveType.KILL_MOBS, 8, 25, 20),
    ABUNDANCE_HARVEST("abundance_harvest", AeonPath.ABUNDANCE, 3, ObjectiveType.FEED_ANIMALS, 12, 40, 30),
    ABUNDANCE_GIFT("abundance_gift", AeonPath.ABUNDANCE, 4, ObjectiveType.PLANT_SEEDS, 40, 60, 50),

    HUNT_FIRST("hunt_first", AeonPath.HUNT, 1, ObjectiveType.KILL_MOBS, 10, 15, 10),
    HUNT_TRACKER("hunt_tracker", AeonPath.HUNT, 2, ObjectiveType.BREAK_BLOCKS, 30, 25, 20),
    HUNT_TRIAL("hunt_trial", AeonPath.HUNT, 3, ObjectiveType.KILL_MOBS, 25, 40, 30),
    HUNT_APEX("hunt_apex", AeonPath.HUNT, 4, ObjectiveType.KILL_MOBS, 60, 60, 50),

    DESTRUCTION_BREAK("destruction_break", AeonPath.DESTRUCTION, 1, ObjectiveType.BREAK_BLOCKS, 30, 15, 10),
    DESTRUCTION_RUINS("destruction_ruins", AeonPath.DESTRUCTION, 2, ObjectiveType.KILL_MOBS, 12, 25, 20),
    DESTRUCTION_ANNIHILATE("destruction_annihilate", AeonPath.DESTRUCTION, 3, ObjectiveType.BREAK_BLOCKS, 120, 40, 30),
    DESTRUCTION_END("destruction_end", AeonPath.DESTRUCTION, 4, ObjectiveType.BREAK_BLOCKS, 300, 60, 50),

    ELATION_OPENING("elation_opening", AeonPath.ELATION, 1, ObjectiveType.USE_FIREWORKS, 5, 15, 10),
    ELATION_IMPROV("elation_improv", AeonPath.ELATION, 2, ObjectiveType.CRAFT_ITEMS, 15, 25, 20),
    ELATION_GALA("elation_gala", AeonPath.ELATION, 3, ObjectiveType.USE_FIREWORKS, 15, 40, 30),
    ELATION_KING("elation_king", AeonPath.ELATION, 4, ObjectiveType.USE_FIREWORKS, 40, 60, 50),

    NIHILITY_SINK("nihility_sink", AeonPath.NIHILITY, 1, ObjectiveType.DARKNESS_SECONDS, 30, 15, 10),
    NIHILITY_SILENCE("nihility_silence", AeonPath.NIHILITY, 2, ObjectiveType.DARKNESS_SECONDS, 60, 25, 20),
    NIHILITY_DISSOLVE("nihility_dissolve", AeonPath.NIHILITY, 3, ObjectiveType.KILL_MOBS, 15, 40, 30),
    NIHILITY_REALM("nihility_realm", AeonPath.NIHILITY, 4, ObjectiveType.DARKNESS_SECONDS, 180, 60, 50),

    REMEMBRANCE_RECORD("remembrance_record", AeonPath.REMEMBRANCE, 1, ObjectiveType.READ_BOOKS, 5, 15, 10),
    REMEMBRANCE_COLLECT("remembrance_collect", AeonPath.REMEMBRANCE, 2, ObjectiveType.CRAFT_ITEMS, 20, 25, 20),
    REMEMBRANCE_RECALL("remembrance_recall", AeonPath.REMEMBRANCE, 3, ObjectiveType.READ_BOOKS, 15, 40, 30),
    REMEMBRANCE_ARCHIVE("remembrance_archive", AeonPath.REMEMBRANCE, 4, ObjectiveType.READ_BOOKS, 30, 60, 50),

    ERUDITION_SEEK("erudition_seek", AeonPath.ERUDITION, 1, ObjectiveType.CRAFT_ITEMS, 10, 15, 10),
    ERUDITION_PARSE("erudition_parse", AeonPath.ERUDITION, 2, ObjectiveType.READ_BOOKS, 8, 25, 20),
    ERUDITION_COMPUTE("erudition_compute", AeonPath.ERUDITION, 3, ObjectiveType.CRAFT_ITEMS, 40, 40, 30),
    ERUDITION_OMNISCIENCE("erudition_omniscience", AeonPath.ERUDITION, 4, ObjectiveType.CRAFT_ITEMS, 100, 60, 50),

    HARMONY_HELPER("harmony_helper", AeonPath.HARMONY, 1, ObjectiveType.FEED_ANIMALS, 8, 15, 10),
    HARMONY_RESONATE("harmony_resonate", AeonPath.HARMONY, 2, ObjectiveType.CRAFT_ITEMS, 15, 25, 20),
    HARMONY_CHORUS("harmony_chorus", AeonPath.HARMONY, 3, ObjectiveType.FEED_ANIMALS, 25, 40, 30),
    HARMONY_UNIVERSAL("harmony_universal", AeonPath.HARMONY, 4, ObjectiveType.FEED_ANIMALS, 50, 60, 50);

    private final String id;
    private final AeonPath path;
    private final int minStage;
    private final ObjectiveType objective;
    private final int target;
    private final int rewardResonance;
    private final int rewardResource;

    PathQuest(String id, AeonPath path, int minStage, ObjectiveType objective, int target,
              int rewardResonance, int rewardResource) {
        this.id = id;
        this.path = path;
        this.minStage = minStage;
        this.objective = objective;
        this.target = target;
        this.rewardResonance = rewardResonance;
        this.rewardResource = rewardResource;
    }

    public String id() {
        return id;
    }

    public AeonPath path() {
        return path;
    }

    public int minStage() {
        return minStage;
    }

    public ObjectiveType objective() {
        return objective;
    }

    public int target() {
        return target;
    }

    public int rewardResonance() {
        return rewardResonance;
    }

    public int rewardResource() {
        return rewardResource;
    }

    public String nameKey() {
        return "quest.aeonpaths." + id;
    }

    /** 本命途的任务链（按声明顺序）。 */
    public static List<PathQuest> ofPath(AeonPath path) {
        List<PathQuest> result = new ArrayList<>();
        for (PathQuest quest : values()) {
            if (quest.path == path) {
                result.add(quest);
            }
        }
        return result;
    }

    /** 本命途任务链中第 index 环（越界返回 null，表示已全部完成）。 */
    public static PathQuest at(AeonPath path, int index) {
        List<PathQuest> chain = ofPath(path);
        return index >= 0 && index < chain.size() ? chain.get(index) : null;
    }
}
