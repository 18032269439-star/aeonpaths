package com.aeonpaths.path;

import net.minecraft.util.StringRepresentable;
import org.jetbrains.annotations.NotNull;

import java.util.Optional;

/**
 * 八大命途定义。名称、星神、理念描述、专属资源名走语言文件（i18n），
 * 这里只保存机制数据：绑定的理念行为目标、三档试炼计数、代表色。
 */
public enum AeonPath implements StringRepresentable {
    ABUNDANCE("abundance", ObjectiveType.PLANT_SEEDS, 5, 8, 12, 0xFF6FCF6A),
    HUNT("hunt", ObjectiveType.KILL_MOBS, 3, 5, 8, 0xFF7FD4C1),
    DESTRUCTION("destruction", ObjectiveType.BREAK_BLOCKS, 10, 16, 24, 0xFFE05252),
    ELATION("elation", ObjectiveType.USE_FIREWORKS, 3, 5, 8, 0xFFC77DFF),
    NIHILITY("nihility", ObjectiveType.DARKNESS_SECONDS, 10, 20, 30, 0xFF9D8EC4),
    REMEMBRANCE("remembrance", ObjectiveType.READ_BOOKS, 3, 5, 8, 0xFF9AD1F5),
    ERUDITION("erudition", ObjectiveType.CRAFT_ITEMS, 5, 8, 12, 0xFFF5C86B),
    HARMONY("harmony", ObjectiveType.FEED_ANIMALS, 3, 5, 8, 0xFFF5A8C0);

    private final String id;
    private final ObjectiveType objective;
    /** 初始共鸣试炼所需次数 */
    private final int trialCount;
    /** 转锚·理念理解阶段所需次数 */
    private final int understandingCount;
    /** 转锚·命途试炼阶段所需次数 */
    private final int transferTrialCount;
    private final int color;

    AeonPath(String id, ObjectiveType objective, int trialCount, int understandingCount, int transferTrialCount, int color) {
        this.id = id;
        this.objective = objective;
        this.trialCount = trialCount;
        this.understandingCount = understandingCount;
        this.transferTrialCount = transferTrialCount;
        this.color = color;
    }

    public String id() {
        return id;
    }

    public ObjectiveType objective() {
        return objective;
    }

    public int trialCount() {
        return trialCount;
    }

    public int understandingCount() {
        return understandingCount;
    }

    /** V0.6 升阶试炼目标数：晋升到指定阶段（2–5）所需的理念行为次数。 */
    public int stageTrialCount(int stageIndex) {
        return switch (stageIndex) {
            case 2 -> understandingCount;
            case 3 -> transferTrialCount;
            case 4 -> transferTrialCount * 2;
            default -> transferTrialCount * 3;
        };
    }

    public int transferTrialCount() {
        return transferTrialCount;
    }

    public int color() {
        return color;
    }

    public String nameKey() {
        return "path.aeonpaths." + id;
    }

    public String aeonKey() {
        return "aeon.aeonpaths." + id;
    }

    public String descKey() {
        return "path_desc.aeonpaths." + id;
    }

    public String resourceKey() {
        return "resource.aeonpaths." + id;
    }

    @Override
    public @NotNull String getSerializedName() {
        return id;
    }

    public static Optional<AeonPath> byId(String id) {
        if (id == null || id.isEmpty()) {
            return Optional.empty();
        }
        for (AeonPath path : values()) {
            if (path.id.equals(id)) {
                return Optional.of(path);
            }
        }
        return Optional.empty();
    }
}
