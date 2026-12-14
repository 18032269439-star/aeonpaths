package com.aeonpaths.path;

/**
 * 理念行为目标类型：锚定试炼与转锚理解/试炼都通过检测这类行为推进。
 * 每条命途绑定一种目标类型（见 {@link AeonPath}）。
 */
public enum ObjectiveType {
    PLANT_SEEDS("plant_seeds"),
    KILL_MOBS("kill_mobs"),
    BREAK_BLOCKS("break_blocks"),
    USE_FIREWORKS("use_fireworks"),
    DARKNESS_SECONDS("darkness_seconds"),
    READ_BOOKS("read_books"),
    CRAFT_ITEMS("craft_items"),
    FEED_ANIMALS("feed_animals");

    private final String id;

    ObjectiveType(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    public String translationKey() {
        return "objective.aeonpaths." + id;
    }
}
