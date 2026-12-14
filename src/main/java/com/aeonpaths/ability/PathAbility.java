package com.aeonpaths.ability;

import com.aeonpaths.path.AeonPath;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * V0.2 基础权能清单：每条命途三项 —— 一项被动自然显化（阶段 I 起）、
 * 一项基础主动权能（阶段 I 起）、一项强力主动权能（阶段 II 起）。
 * 负荷/冷却数值按项目书第六章首轮平衡基准：感知 2–5、基础干涉 5–12、
 * 强力干涉 15–30 负荷；冷却简单 1–5 秒、普通 5–15 秒、强力 20–60 秒。
 * 名称与说明走语言文件（ability.aeonpaths.<id> / ability_desc.aeonpaths.<id>）。
 */
public enum PathAbility {
    // 丰饶
    ABUNDANCE_REGEN("abundance_regen", AeonPath.ABUNDANCE, Kind.PASSIVE, 1, 0, 0, 0),
    ABUNDANCE_GROWTH("abundance_growth", AeonPath.ABUNDANCE, Kind.ACTIVE, 1, 6, 1, 5),
    ABUNDANCE_DRAIN("abundance_drain", AeonPath.ABUNDANCE, Kind.ACTIVE, 2, 14, 3, 15),
    // 巡猎
    HUNT_SWIFTNESS("hunt_swiftness", AeonPath.HUNT, Kind.PASSIVE, 1, 0, 0, 0),
    HUNT_LOCK("hunt_lock", AeonPath.HUNT, Kind.ACTIVE, 1, 5, 0, 8),
    HUNT_STRIKE("hunt_strike", AeonPath.HUNT, Kind.ACTIVE, 2, 16, 2, 20),
    // 毁灭
    DESTRUCTION_CHARGE("destruction_charge", AeonPath.DESTRUCTION, Kind.PASSIVE, 1, 0, 0, 0),
    DESTRUCTION_BLAST("destruction_blast", AeonPath.DESTRUCTION, Kind.ACTIVE, 1, 10, 2, 10),
    DESTRUCTION_CRUSH("destruction_crush", AeonPath.DESTRUCTION, Kind.ACTIVE, 2, 15, 3, 12),
    // 欢愉
    ELATION_FORTUNE("elation_fortune", AeonPath.ELATION, Kind.PASSIVE, 1, 0, 0, 0),
    ELATION_DICE("elation_dice", AeonPath.ELATION, Kind.ACTIVE, 1, 6, 1, 12),
    ELATION_SWAP("elation_swap", AeonPath.ELATION, Kind.ACTIVE, 2, 16, 3, 25),
    // 虚无
    NIHILITY_SHROUD("nihility_shroud", AeonPath.NIHILITY, Kind.PASSIVE, 1, 0, 0, 0),
    NIHILITY_ERODE("nihility_erode", AeonPath.NIHILITY, Kind.ACTIVE, 1, 8, 2, 10),
    NIHILITY_DISPEL("nihility_dispel", AeonPath.NIHILITY, Kind.ACTIVE, 2, 14, 3, 30),
    // 记忆
    REMEMBRANCE_RECORD("remembrance_record", AeonPath.REMEMBRANCE, Kind.PASSIVE, 1, 0, 0, 0),
    REMEMBRANCE_FREEZE("remembrance_freeze", AeonPath.REMEMBRANCE, Kind.ACTIVE, 1, 10, 2, 15),
    REMEMBRANCE_REWIND("remembrance_rewind", AeonPath.REMEMBRANCE, Kind.ACTIVE, 2, 18, 4, 60),
    // 智识
    ERUDITION_ANALYSIS("erudition_analysis", AeonPath.ERUDITION, Kind.PASSIVE, 1, 0, 0, 0),
    ERUDITION_SCAN("erudition_scan", AeonPath.ERUDITION, Kind.ACTIVE, 1, 5, 0, 8),
    ERUDITION_STRIKE("erudition_strike", AeonPath.ERUDITION, Kind.ACTIVE, 2, 14, 3, 25),
    // 同谐
    HARMONY_ENSEMBLE("harmony_ensemble", AeonPath.HARMONY, Kind.PASSIVE, 1, 0, 0, 0),
    HARMONY_BARRIER("harmony_barrier", AeonPath.HARMONY, Kind.ACTIVE, 1, 12, 2, 30),
    HARMONY_CLEANSE("harmony_cleanse", AeonPath.HARMONY, Kind.ACTIVE, 2, 15, 3, 35),
    // ===== V0.3 探索与生存（每命途 +2：探索一、生存一；顺序在 V0.2 三项之后） =====
    ABUNDANCE_SENSE("abundance_sense", AeonPath.ABUNDANCE, Kind.ACTIVE, 2, 4, 0, 10),
    ABUNDANCE_PURIFY("abundance_purify", AeonPath.ABUNDANCE, Kind.ACTIVE, 2, 8, 2, 30),
    HUNT_TRACK("hunt_track", AeonPath.HUNT, Kind.ACTIVE, 2, 4, 0, 12),
    HUNT_DANGER("hunt_danger", AeonPath.HUNT, Kind.PASSIVE, 2, 0, 0, 0),
    DESTRUCTION_STRATA("destruction_strata", AeonPath.DESTRUCTION, Kind.ACTIVE, 2, 4, 0, 12),
    DESTRUCTION_DESPERATION("destruction_desperation", AeonPath.DESTRUCTION, Kind.PASSIVE, 3, 0, 0, 0),
    ELATION_WANDER("elation_wander", AeonPath.ELATION, Kind.ACTIVE, 2, 6, 1, 20),
    ELATION_DECOY("elation_decoy", AeonPath.ELATION, Kind.PASSIVE, 3, 0, 0, 0),
    NIHILITY_ERASE("nihility_erase", AeonPath.NIHILITY, Kind.ACTIVE, 2, 5, 1, 20),
    NIHILITY_HIDE("nihility_hide", AeonPath.NIHILITY, Kind.PASSIVE, 2, 0, 0, 0),
    REMEMBRANCE_ANCHOR("remembrance_anchor", AeonPath.REMEMBRANCE, Kind.ACTIVE, 2, 6, 2, 30),
    REMEMBRANCE_PRESERVE("remembrance_preserve", AeonPath.REMEMBRANCE, Kind.PASSIVE, 3, 0, 0, 0),
    ERUDITION_SURVIVAL("erudition_survival", AeonPath.ERUDITION, Kind.ACTIVE, 2, 4, 0, 20),
    ERUDITION_DEEPSCAN("erudition_deepscan", AeonPath.ERUDITION, Kind.ACTIVE, 3, 6, 0, 20),
    HARMONY_SENSE("harmony_sense", AeonPath.HARMONY, Kind.ACTIVE, 2, 4, 0, 12),
    HARMONY_BALANCE("harmony_balance", AeonPath.HARMONY, Kind.ACTIVE, 2, 10, 2, 40),
    // ===== V0.4 创造系统（每命途 +2~3：II 基础创造、III 中型创造、IV 高阶创造） =====
    ABUNDANCE_CULTIVATE("abundance_cultivate", AeonPath.ABUNDANCE, Kind.ACTIVE, 2, 10, 3, 30),
    HUNT_TRAP("hunt_trap", AeonPath.HUNT, Kind.ACTIVE, 2, 8, 2, 20),
    DESTRUCTION_DETONATOR("destruction_detonator", AeonPath.DESTRUCTION, Kind.ACTIVE, 2, 12, 3, 30),
    ELATION_CONJURE("elation_conjure", AeonPath.ELATION, Kind.ACTIVE, 2, 6, 2, 25),
    NIHILITY_VAULT("nihility_vault", AeonPath.NIHILITY, Kind.ACTIVE, 2, 4, 1, 10),
    REMEMBRANCE_CREATE("remembrance_create", AeonPath.REMEMBRANCE, Kind.ACTIVE, 2, 8, 3, 20),
    ERUDITION_TRANSMUTE("erudition_transmute", AeonPath.ERUDITION, Kind.ACTIVE, 2, 6, 2, 15),
    HARMONY_NODE("harmony_node", AeonPath.HARMONY, Kind.ACTIVE, 2, 12, 3, 45),
    ABUNDANCE_WEAVE("abundance_weave", AeonPath.ABUNDANCE, Kind.ACTIVE, 3, 16, 5, 60),
    HUNT_ARMORY("hunt_armory", AeonPath.HUNT, Kind.ACTIVE, 3, 12, 3, 120),
    DESTRUCTION_DECONSTRUCT("destruction_deconstruct", AeonPath.DESTRUCTION, Kind.ACTIVE, 3, 8, 2, 20),
    ELATION_TRICK("elation_trick", AeonPath.ELATION, Kind.ACTIVE, 3, 10, 3, 45),
    NIHILITY_STRUCTURE("nihility_structure", AeonPath.NIHILITY, Kind.ACTIVE, 3, 12, 3, 45),
    REMEMBRANCE_VESSEL("remembrance_vessel", AeonPath.REMEMBRANCE, Kind.ACTIVE, 3, 6, 2, 15),
    ERUDITION_DEVICE("erudition_device", AeonPath.ERUDITION, Kind.ACTIVE, 3, 12, 3, 60),
    HARMONY_NETWORK("harmony_network", AeonPath.HARMONY, Kind.PASSIVE, 3, 0, 0, 0),
    ABUNDANCE_FRUIT("abundance_fruit", AeonPath.ABUNDANCE, Kind.ACTIVE, 4, 18, 6, 120),
    HUNT_HOUND("hunt_hound", AeonPath.HUNT, Kind.ACTIVE, 4, 16, 5, 300),
    REMEMBRANCE_SPIRIT("remembrance_spirit", AeonPath.REMEMBRANCE, Kind.ACTIVE, 4, 16, 5, 240),
    ERUDITION_MECH("erudition_mech", AeonPath.ERUDITION, Kind.ACTIVE, 4, 18, 6, 240),
    // ===== V0.5 世界干涉（走干涉引擎：预览→确认→分批执行，可中断/撤销） =====
    ABUNDANCE_EXPAND("abundance_expand", AeonPath.ABUNDANCE, Kind.ACTIVE, 3, 30, 8, 120),
    ABUNDANCE_DOMAIN("abundance_domain", AeonPath.ABUNDANCE, Kind.ACTIVE, 4, 40, 10, 300),
    ABUNDANCE_LUSH("abundance_lush", AeonPath.ABUNDANCE, Kind.ACTIVE, 4, 35, 12, 600),
    HUNT_MARKZONE("hunt_markzone", AeonPath.HUNT, Kind.ACTIVE, 3, 20, 5, 90),
    HUNT_DOMAIN("hunt_domain", AeonPath.HUNT, Kind.ACTIVE, 4, 40, 10, 300),
    DESTRUCTION_COLLAPSE("destruction_collapse", AeonPath.DESTRUCTION, Kind.ACTIVE, 3, 35, 10, 180),
    DESTRUCTION_RUIN("destruction_ruin", AeonPath.DESTRUCTION, Kind.ACTIVE, 5, 60, 20, 600),
    ELATION_TERRAIN("elation_terrain", AeonPath.ELATION, Kind.ACTIVE, 3, 25, 8, 150),
    ELATION_STAGE("elation_stage", AeonPath.ELATION, Kind.ACTIVE, 4, 40, 10, 300),
    NIHILITY_ZONE("nihility_zone", AeonPath.NIHILITY, Kind.ACTIVE, 3, 25, 8, 150),
    NIHILITY_DOMAIN("nihility_domain", AeonPath.NIHILITY, Kind.ACTIVE, 4, 40, 10, 300),
    REMEMBRANCE_RESTORE("remembrance_restore", AeonPath.REMEMBRANCE, Kind.ACTIVE, 3, 30, 8, 180),
    REMEMBRANCE_DOMAIN("remembrance_domain", AeonPath.REMEMBRANCE, Kind.ACTIVE, 4, 40, 10, 300),
    ERUDITION_RESTRUCTURE("erudition_restructure", AeonPath.ERUDITION, Kind.ACTIVE, 3, 30, 8, 150),
    ERUDITION_NETWORK("erudition_network", AeonPath.ERUDITION, Kind.ACTIVE, 4, 40, 10, 300),
    HARMONY_DOMAIN("harmony_domain", AeonPath.HARMONY, Kind.ACTIVE, 4, 40, 10, 300),
    HARMONY_CONCERT("harmony_concert", AeonPath.HARMONY, Kind.ACTIVE, 5, 50, 15, 600),
    // ===== V0.8 令使权能（每命途 1 项，需星神注视解锁；阶段五之上） =====
    ABUNDANCE_EMISSARY("abundance_emissary", AeonPath.ABUNDANCE, Kind.ACTIVE, 5, 30, 15, 600, true),
    HUNT_EMISSARY("hunt_emissary", AeonPath.HUNT, Kind.ACTIVE, 5, 35, 15, 600, true),
    DESTRUCTION_EMISSARY("destruction_emissary", AeonPath.DESTRUCTION, Kind.ACTIVE, 5, 40, 20, 900, true),
    ELATION_EMISSARY("elation_emissary", AeonPath.ELATION, Kind.ACTIVE, 5, 35, 15, 600, true),
    NIHILITY_EMISSARY("nihility_emissary", AeonPath.NIHILITY, Kind.ACTIVE, 5, 35, 15, 600, true),
    REMEMBRANCE_EMISSARY("remembrance_emissary", AeonPath.REMEMBRANCE, Kind.ACTIVE, 5, 35, 15, 900, true),
    ERUDITION_EMISSARY("erudition_emissary", AeonPath.ERUDITION, Kind.ACTIVE, 5, 35, 15, 600, true),
    HARMONY_EMISSARY("harmony_emissary", AeonPath.HARMONY, Kind.ACTIVE, 5, 40, 20, 900, true),
    // ===== V0.9 令使权能组补齐：每命途再加 1 项令使被动 + 1 项令使主动 =====
    // （升阶令使后原命途权能全面停用，令使只使用令使权能组：被动 + 标志主动 + 本主动）
    ABUNDANCE_EMISSARY_PASSIVE("abundance_emissary_passive", AeonPath.ABUNDANCE, Kind.PASSIVE, 5, 0, 0, 0, true),
    ABUNDANCE_EMISSARY2("abundance_emissary2", AeonPath.ABUNDANCE, Kind.ACTIVE, 5, 20, 10, 90, true),
    HUNT_EMISSARY_PASSIVE("hunt_emissary_passive", AeonPath.HUNT, Kind.PASSIVE, 5, 0, 0, 0, true),
    HUNT_EMISSARY2("hunt_emissary2", AeonPath.HUNT, Kind.ACTIVE, 5, 15, 5, 45, true),
    DESTRUCTION_EMISSARY_PASSIVE("destruction_emissary_passive", AeonPath.DESTRUCTION, Kind.PASSIVE, 5, 0, 0, 0, true),
    DESTRUCTION_EMISSARY2("destruction_emissary2", AeonPath.DESTRUCTION, Kind.ACTIVE, 5, 25, 10, 120, true),
    ELATION_EMISSARY_PASSIVE("elation_emissary_passive", AeonPath.ELATION, Kind.PASSIVE, 5, 0, 0, 0, true),
    ELATION_EMISSARY2("elation_emissary2", AeonPath.ELATION, Kind.ACTIVE, 5, 20, 10, 120, true),
    NIHILITY_EMISSARY_PASSIVE("nihility_emissary_passive", AeonPath.NIHILITY, Kind.PASSIVE, 5, 0, 0, 0, true),
    NIHILITY_EMISSARY2("nihility_emissary2", AeonPath.NIHILITY, Kind.ACTIVE, 5, 25, 10, 90, true),
    REMEMBRANCE_EMISSARY_PASSIVE("remembrance_emissary_passive", AeonPath.REMEMBRANCE, Kind.PASSIVE, 5, 0, 0, 0, true),
    REMEMBRANCE_EMISSARY2("remembrance_emissary2", AeonPath.REMEMBRANCE, Kind.ACTIVE, 5, 25, 10, 180, true),
    ERUDITION_EMISSARY_PASSIVE("erudition_emissary_passive", AeonPath.ERUDITION, Kind.PASSIVE, 5, 0, 0, 0, true),
    ERUDITION_EMISSARY2("erudition_emissary2", AeonPath.ERUDITION, Kind.ACTIVE, 5, 20, 8, 90, true),
    HARMONY_EMISSARY_PASSIVE("harmony_emissary_passive", AeonPath.HARMONY, Kind.PASSIVE, 5, 0, 0, 0, true),
    HARMONY_EMISSARY2("harmony_emissary2", AeonPath.HARMONY, Kind.ACTIVE, 5, 20, 10, 120, true);

    public enum Kind {
        PASSIVE, ACTIVE
    }

    private final String id;
    private final AeonPath path;
    private final Kind kind;
    /** 解锁所需共鸣阶段（1 起） */
    private final int minStage;
    private final int loadCost;
    private final int resourceCost;
    private final int cooldownSeconds;
    /** V0.8 令使权能：除阶段外，还需获得本命途的星神注视（令使身份）。 */
    private final boolean emissaryOnly;

    PathAbility(String id, AeonPath path, Kind kind, int minStage, int loadCost, int resourceCost, int cooldownSeconds) {
        this(id, path, kind, minStage, loadCost, resourceCost, cooldownSeconds, false);
    }

    PathAbility(String id, AeonPath path, Kind kind, int minStage, int loadCost, int resourceCost,
                int cooldownSeconds, boolean emissaryOnly) {
        this.id = id;
        this.path = path;
        this.kind = kind;
        this.minStage = minStage;
        this.loadCost = loadCost;
        this.resourceCost = resourceCost;
        this.cooldownSeconds = cooldownSeconds;
        this.emissaryOnly = emissaryOnly;
    }

    public boolean emissaryOnly() {
        return emissaryOnly;
    }

    public String id() {
        return id;
    }

    public AeonPath path() {
        return path;
    }

    public Kind kind() {
        return kind;
    }

    public boolean isPassive() {
        return kind == Kind.PASSIVE;
    }

    public int minStage() {
        return minStage;
    }

    public int loadCost() {
        return loadCost;
    }

    public int resourceCost() {
        return resourceCost;
    }

    public int cooldownSeconds() {
        return cooldownSeconds;
    }

    public String nameKey() {
        return "ability.aeonpaths." + id;
    }

    public String descKey() {
        return "ability_desc.aeonpaths." + id;
    }

    public static Optional<PathAbility> byId(String id) {
        if (id == null || id.isEmpty()) {
            return Optional.empty();
        }
        for (PathAbility ability : values()) {
            if (ability.id.equals(id)) {
                return Optional.of(ability);
            }
        }
        return Optional.empty();
    }

    /** 某命途的三项权能，顺序：被动、主动一、主动二。 */
    public static List<PathAbility> ofPath(AeonPath path) {
        List<PathAbility> result = new ArrayList<>(3);
        for (PathAbility ability : values()) {
            if (ability.path == path) {
                result.add(ability);
            }
        }
        return result;
    }

    public static PathAbility passiveOf(AeonPath path) {
        return ofPath(path).get(0);
    }

    public static PathAbility active1Of(AeonPath path) {
        return ofPath(path).get(1);
    }

    public static PathAbility active2Of(AeonPath path) {
        return ofPath(path).get(2);
    }
}
