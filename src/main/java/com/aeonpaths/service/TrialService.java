package com.aeonpaths.service;

import com.aeonpaths.config.AeonConfig;
import com.aeonpaths.data.PlayerPathData;
import com.aeonpaths.data.QuestData;
import com.aeonpaths.data.TrialData;
import com.aeonpaths.entity.ModEntities;
import com.aeonpaths.entity.SproutEntity;
import com.aeonpaths.path.AeonPath;
import com.aeonpaths.path.ObjectiveType;
import com.aeonpaths.path.PathStage;
import com.aeonpaths.trial.TrialDefinition;
import com.aeonpaths.trial.TrialDefinitions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Fox;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * TRIAL-REWORK 升阶试炼服务端逻辑（修改书第 3、5 节）：
 * 状态机、检查点、失败只重置当前环节、完成发奖一次、服务端权威判定。
 *
 * 门槛衔接：QuestService 的共鸣卡点与晋升判定改查 {@link #isStageTrialComplete}。
 * 32 场试炼已全部落地（第 6 批 1.6.0 收官）：门槛只认新试炼完成记录，
 * 旧版计数（QuestData 的 trialMask/trialProgress）冻结为 legacy 存档、仅供一次性迁移。
 * 试炼总开关关闭时视为无门槛；无对应定义的阶段同样无门槛（防卡死）。
 *
 * 协作：队长开试炼时符合条件的队员进入影子试炼跟随（PartyService + personalMask
 * 参与位结算，全程在场才记完成）；单人路径恒可独立完成、无任何配置可关闭。
 */
public final class TrialService {

    private static final String TAG_OWNER = "aeon_trial_owner";
    private static final String TAG_ROLE = "aeon_trial_role";

    /** 试炼维度（阶段 IV/V 专属空间，数据文件 data/aeonpaths/dimension/trial.json）。 */
    public static final net.minecraft.resources.ResourceKey<Level> TRIAL_DIMENSION =
            net.minecraft.resources.ResourceKey.create(
                    net.minecraft.core.registries.Registries.DIMENSION,
                    ResourceLocation.fromNamespaceAndPath("aeonpaths", "trial"));
    private static final int ARENA_Y = 64;          // 竞技场地面（脚位）高度
    private static final int ARENA_SPACING = 512;   // 每个竞技场槽位的间隔
    private static final int ARENA_RADIUS = 30;     // 平台半边长（61x61）

    /** 可作为「沃土」的方块（确认用地时检查脚下）。 */
    private static final Set<Block> SOILS = Set.of(
            Blocks.GRASS_BLOCK, Blocks.DIRT, Blocks.COARSE_DIRT, Blocks.ROOTED_DIRT,
            Blocks.FARMLAND, Blocks.PODZOL, Blocks.MYCELIUM);

    /** 生态核查认可的植物方块 id（按种类去重，防同种刷量）。 */
    private static final Set<String> PLANT_IDS = Set.of(
            "wheat", "carrots", "potatoes", "beetroots", "melon_stem", "pumpkin_stem",
            "sugar_cane", "sweet_berry_bush", "bamboo", "nether_wart", "cocoa",
            "oak_sapling", "spruce_sapling", "birch_sapling", "jungle_sapling",
            "acacia_sapling", "dark_oak_sapling", "cherry_sapling", "mangrove_propagule");

    private TrialService() {
    }

    // ---------- 迁移（旧版计数试炼 → 历史记录，只执行一次/本程） ----------

    /** 由 PathService.trial() 在数据就绪后调用：把旧版通过记录迁为 legacy 历史。 */
    static void migrateLegacy(ServerPlayer player, QuestData quest, TrialData trial) {
        if (trial.migrated) {
            return;
        }
        trial.migrated = true;
        String pathId = PathService.data(player).currentPathId;
        if (pathId == null || pathId.isEmpty()) {
            return;
        }
        for (int stage = 2; stage <= 5; stage++) {
            if ((quest.isTrialDone(stage) || stage <= quest.attainedStage) && !trial.isTrialDone(stage)) {
                trial.markTrialDone(stage);
                trial.recordHistory(pathId, stage, "legacy", "solo", 0L);
            }
        }
    }

    // ---------- 门槛判定（供 QuestService 卡点/晋升调用） ----------

    /**
     * 该阶段的升阶试炼是否已完成（第 6 批起 32 场齐备，旧计数判定已移除）：
     * 试炼总开关关闭 = 无门槛；无对应定义 = 无门槛（防卡死）；其余只认新试炼记录。
     * QuestData 的 trialMask 自此冻结为 legacy 存档，不再参与判定。
     */
    public static boolean isStageTrialComplete(ServerPlayer player, int stage) {
        if (stage <= 1) {
            return true;
        }
        if (!AeonConfig.TRIAL_ENABLED.get()) {
            return true;
        }
        PlayerPathData data = PathService.data(player);
        if (TrialDefinitions.find(data.currentPathId, stage).isEmpty()) {
            return true;
        }
        return PathService.trial(player).isTrialDone(stage);
    }

    /** 当前活动试炼的定义（无活动/定义缺失时为空）。 */
    public static Optional<TrialDefinition> currentDefinition(ServerPlayer player) {
        TrialData trial = PathService.trial(player);
        if (!trial.hasActive()) {
            return Optional.empty();
        }
        return TrialDefinitions.find(PathService.data(player).currentPathId, trial.activeStage);
    }

    // ---------- 生命周期 ----------

    /** 开始下一阶段的升阶试炼（玩家入口与管理员共用，全部条件服务端校验）。 */
    public static void startTrial(ServerPlayer player) {
        PlayerPathData data = PathService.data(player);
        if (!AeonConfig.TRIAL_ENABLED.get()) {
            player.sendSystemMessage(Component.translatable("error.aeonpaths.trial_disabled"));
            return;
        }
        if (!data.isAnchored()) {
            player.sendSystemMessage(Component.translatable("error.aeonpaths.not_anchored"));
            return;
        }
        if (data.isInTransfer()) {
            player.sendSystemMessage(Component.translatable("error.aeonpaths.trial_in_transfer"));
            return;
        }
        QuestData quest = PathService.quest(player);
        if (quest.attainedStage >= 5) {
            player.sendSystemMessage(Component.translatable("error.aeonpaths.trial_stage_max"));
            return;
        }
        TrialData trial = PathService.trial(player);
        if (trial.hasActive()) {
            player.sendSystemMessage(Component.translatable("error.aeonpaths.trial_already_active"));
            return;
        }
        int next = quest.attainedStage + 1;
        if (trial.isTrialDone(next)) {
            player.sendSystemMessage(Component.translatable("error.aeonpaths.trial_already_done"));
            return;
        }
        Optional<TrialDefinition> def = TrialDefinitions.find(data.currentPathId, next);
        if (def.isEmpty()) {
            player.sendSystemMessage(Component.translatable("error.aeonpaths.trial_not_available"));
            return;
        }
        trial.activeStage = next;
        trial.activeStep = 0;
        trial.completedMask = 0;
        trial.trialVersion = def.get().version();
        trial.startedAt = System.currentTimeMillis();
        trial.updatedAt = trial.startedAt;
        String pid = PartyService.partyOf(player.getUUID());
        trial.partyId = pid != null && PartyService.isLeader(player.getUUID()) ? pid : "";
        initStepState(trial, def.get());
        if (next >= 4) {
            enterArena(player, trial); // 阶段 IV 起进入专属试炼空间（锚点=竞技场中心）
        }
        activateStep(player, trial, def.get());
        player.sendSystemMessage(Component.translatable("message.aeonpaths.ascension_started",
                Component.translatable(def.get().nameKey())));
        player.sendSystemMessage(Component.translatable(def.get().descKey()));
        PathService.playLevelUp(player);
        PathService.sync(player);
        if (!trial.partyId.isEmpty()) {
            startShadows(player, def.get());
        }
    }

    /** 主动放弃：清除活动试炼与其实体，已完成的其他阶段记录不受影响。 */
    public static void abandonTrial(ServerPlayer player) {
        TrialData trial = PathService.trial(player);
        if (!trial.hasActive()) {
            return;
        }
        String pid = trial.partyId;
        cleanupTrialEntities(player);
        removeTrialBlocks(player, trial);
        cleanupGarden(player, trial);
        player.removeEffect(net.minecraft.world.effect.MobEffects.DARKNESS);
        trial.clearActive();
        exitArena(player);
        if (!pid.isEmpty()) {
            clearShadows(player, pid);
        }
        player.sendSystemMessage(Component.translatable("message.aeonpaths.ascension_abandoned"));
        PathService.sync(player);
    }

    /** 转锚/强制锚定等场景的静默清理（在 PathService.trial() 重置旧数据前调用）。 */
    public static void onRunReset(ServerPlayer player) {
        TrialData trial = player.getData(com.aeonpaths.data.ModAttachments.PLAYER_TRIAL);
        String pid = trial.partyId;
        cleanupTrialEntities(player);
        removeTrialBlocks(player, trial);
        if (!pid.isEmpty()) {
            clearShadows(player, pid);
        }
    }

    private static void initStepState(TrialData trial, TrialDefinition def) {
        trial.stepProgress = 0;
        trial.targetUuid = "";
        trial.stepState = switch (def.step(trial.activeStep).kind()) {
            case PROTECT, STRUCTURE_INSPECT, DEVICE_INSPECT, NODES_FIND, RETRIEVE,
                    RETRIEVE_FRAGILE, CRISIS, ARENA_BUILD -> "awaiting";
            default -> "";
        };
        trial.updatedAt = System.currentTimeMillis();
    }

    private static void completeStep(ServerPlayer player, TrialDefinition def) {
        TrialData trial = PathService.trial(player);
        TrialDefinition.TrialStep finished = def.step(trial.activeStep);
        // 环节收尾：清本环节目标实体、移除试炼施加的效果、记忆回响演出
        discardStepTarget(player, trial, finished.kind());
        if (finished.kind() == TrialDefinition.TrialStepKind.FALSE_MARKS) {
            cleanupTrialEntities(player);
        }
        if (finished.kind() == TrialDefinition.TrialStepKind.DARK_PATH
                || finished.kind() == TrialDefinition.TrialStepKind.FALSE_MARKS) {
            player.removeEffect(net.minecraft.world.effect.MobEffects.DARKNESS);
        }
        if (finished.kind() == TrialDefinition.TrialStepKind.REENACT) {
            playEchoFanfare(player, def);
        }
        trial.markStepDone(trial.activeStep);
        if (trial.activeStep >= def.stepCount() - 1) {
            completeTrial(player, def);
            return;
        }
        trial.activeStep++;
        initStepState(trial, def);
        activateStep(player, trial, def);
        PathService.playLevelUp(player);
        player.sendSystemMessage(Component.translatable("message.aeonpaths.ascension_step_complete",
                Component.translatable(def.stepNameKey(trial.activeStep - 1))));
        player.sendSystemMessage(Component.translatable("message.aeonpaths.ascension_checkpoint"));
        player.sendSystemMessage(Component.translatable("message.aeonpaths.ascension_next_step",
                Component.translatable(def.stepNameKey(trial.activeStep)),
                Component.translatable(def.stepObjectiveKey(trial.activeStep))));
        propagateStep(player, def);
        PathService.sync(player);
    }

    private static void completeTrial(ServerPlayer player, TrialDefinition def) {
        TrialData trial = PathService.trial(player);
        int stage = trial.activeStage;
        cleanupTrialEntities(player);
        removeTrialBlocks(player, trial);
        cleanupGarden(player, trial);
        trial.markTrialDone(stage);
        trial.recordHistory(PathService.data(player).currentPathId, stage,
                String.valueOf(def.version()),
                trial.partyId == null || trial.partyId.isEmpty() ? "solo" : "party",
                System.currentTimeMillis());
        propagateCompletion(player, def, stage);
        trial.clearActive();
        exitArena(player);
        PathService.playLevelUp(player);
        player.sendSystemMessage(Component.translatable("message.aeonpaths.ascension_complete",
                Component.translatable(def.nameKey()),
                Component.translatable(PathStage.byIndex(stage).nameKey())));
        // 完成奖励（少量共鸣，一次性）：走正常共鸣通道，卡点已随试炼完成解除，可直接晋升
        int reward = AeonConfig.TRIAL_COMPLETION_RESONANCE.get();
        if (reward > 0) {
            PathService.addResonance(player, reward);
        }
        PathService.sync(player);
    }

    /** 当前环节失败：只重置当前环节（检查点关闭时整场重来），已完成环节保留。 */
    private static void failStep(ServerPlayer player, Component reason) {
        TrialData trial = PathService.trial(player);
        Optional<TrialDefinition> defOpt = currentDefinition(player);
        if (defOpt.isEmpty()) {
            return;
        }
        TrialDefinition def = defOpt.get();
        TrialDefinition.TrialStepKind kind = def.step(trial.activeStep).kind();
        // 按类型重置本环节的运行时状态（共享结构/装置/节点不销毁，只复位）
        switch (kind) {
            case STRUCTURE_INSPECT, DEVICE_INSPECT -> removeTrialBlocks(player, trial);
            case STRUCTURE_NODES, STRUCTURE_CORE, STRUCTURE_ORDER, STRUCTURE_CORE_TIMED ->
                    buildStructure(player, trial);
            case DEVICE_DATA, DEVICE_SOLVE, DEVICE_TIMED, DEVICE_FINAL -> resetDevice(player, trial);
            case NODES_FIND, NODES_LINK, NODES_SUSTAIN, NODES_ORDER, NODES_RACE ->
                    resetNodes(player, trial);
            default -> cleanupTrialEntities(player);
        }
        if (kind == TrialDefinition.TrialStepKind.DARK_PATH
                || kind == TrialDefinition.TrialStepKind.FALSE_MARKS) {
            player.removeEffect(net.minecraft.world.effect.MobEffects.DARKNESS);
        }
        if (!AeonConfig.TRIAL_CHECKPOINT_ENABLED.get()) {
            cleanupTrialEntities(player);
            removeTrialBlocks(player, trial);
            trial.activeStep = 0;
            trial.completedMask = 0;
            if (trial.activeStage < 4) {
                trial.anchor = ""; // 试炼维度内锚点是竞技场中心，整场重开也要保留
            }
            resetShadows(player);
        }
        initStepState(trial, def);
        activateStep(player, trial, def);
        player.sendSystemMessage(reason);
        player.sendSystemMessage(Component.translatable("message.aeonpaths.ascension_step_retry"));
        PathService.sync(player);
    }

    // ---------- 客户端动作入口（意图包，服务端验证） ----------

    public static void handleAction(ServerPlayer player, String action) {
        TrialData trial = PathService.trial(player);
        // 影子试炼中的队员：只能退出跟随，其余动作由队长驱动
        if (trial.hasActive() && isShadowTrial(player, trial)) {
            if (action.equals("abandon")) {
                clearShadowSelf(player, false);
                player.sendSystemMessage(Component.translatable(
                        "message.aeonpaths.ascension_abandoned"));
            } else {
                player.sendSystemMessage(Component.translatable(
                        "message.aeonpaths.trial_shadow_wait"));
            }
            return;
        }
        switch (action) {
            case "start" -> startTrial(player);
            case "abandon" -> abandonTrial(player);
            case "enter" -> {
                if (trial.hasActive() && trial.activeStage >= 4
                        && !player.serverLevel().dimension().equals(TRIAL_DIMENSION)) {
                    enterArena(player, trial);
                    Optional<TrialDefinition> defOpt = currentDefinition(player);
                    defOpt.ifPresent(def -> {
                        // 重新进入时若当前环节目标已随区块卸载丢失，activateStep 会按需重建的环节才处理；
                        // 其余环节的目标实体随区块重新加载恢复，这里只同步状态
                    });
                    PathService.sync(player);
                }
            }
            case "choice_a", "choice_b" -> {
                if (!trial.hasActive()) {
                    return;
                }
                Optional<TrialDefinition> defOpt = currentDefinition(player);
                if (defOpt.isEmpty()) {
                    return;
                }
                TrialDefinition def = defOpt.get();
                boolean choiceA = action.equals("choice_a");
                switch (def.step(trial.activeStep).kind()) {
                    case CHOICE -> resolveChoice(player, trial, def, choiceA);
                    case REENACT_ANSWER -> {
                        if (trial.stepState.equals("awaiting_answer")) {
                            com.aeonpaths.service.EventService.recordEvent(player,
                                    "trial_choice:" + def.id() + ":" + (choiceA ? "a" : "b"));
                            player.sendSystemMessage(Component.translatable(
                                    "message.aeonpaths.trial_choice_made",
                                    Component.translatable(
                                            "trial_choice.aeonpaths." + def.id()
                                                    + (choiceA ? ".a" : ".b"))));
                            completeStep(player, def);
                        }
                    }
                    default -> {
                    }
                }
            }
            case "confirm", "verify", "trigger" -> {
                if (!trial.hasActive()) {
                    return;
                }
                Optional<TrialDefinition> defOpt = currentDefinition(player);
                if (defOpt.isEmpty()) {
                    return;
                }
                TrialDefinition def = defOpt.get();
                TrialDefinition.TrialStep step = def.step(trial.activeStep);
                if (action.equals("trigger") && trial.stepState.equals("awaiting")) {
                    switch (step.kind()) {
                        case PROTECT -> {
                            startProtectEncounter(player, trial, def, step.param());
                            PathService.sync(player);
                        }
                        case STRUCTURE_INSPECT -> {
                            if (buildStructure(player, trial)) {
                                trial.stepState = "active";
                                player.sendSystemMessage(Component.translatable(
                                        "message.aeonpaths.trial_structure_ready"));
                            } else {
                                player.sendSystemMessage(Component.translatable(
                                        "error.aeonpaths.trial_no_site"));
                            }
                            PathService.sync(player);
                        }
                        case DEVICE_INSPECT -> {
                            if (buildDevice(player, trial)) {
                                trial.stepState = "active";
                                player.sendSystemMessage(Component.translatable(
                                        "message.aeonpaths.trial_device_ready"));
                            } else {
                                player.sendSystemMessage(Component.translatable(
                                        "error.aeonpaths.trial_no_site"));
                            }
                            PathService.sync(player);
                        }
                        case NODES_FIND -> {
                            spawnNodes(player, trial, step.param());
                            trial.stepState = "active";
                            PathService.sync(player);
                        }
                        case RETRIEVE, RETRIEVE_FRAGILE -> {
                            startRetrieve(player, trial, def, step.param());
                            PathService.sync(player);
                        }
                        case CRISIS -> {
                            startCrisis(player, trial, def, step.param());
                            PathService.sync(player);
                        }
                        case ARENA_BUILD -> {
                            if (buildGarden(player, trial)) {
                                trial.stepState = "active";
                                player.sendSystemMessage(Component.translatable(
                                        "message.aeonpaths.trial_garden_built"));
                                completeStep(player, def);
                            } else {
                                player.sendSystemMessage(Component.translatable(
                                        "error.aeonpaths.trial_no_site"));
                                PathService.sync(player);
                            }
                        }
                        default -> {
                        }
                    }
                    return;
                }
                switch (step.kind()) {
                    case ANCHOR -> {
                        if (action.equals("confirm")) {
                            confirmAnchor(player, trial);
                        }
                    }
                    case RULE_DRAW -> {
                        if (action.equals("confirm")) {
                            String rule = rollRule(player.getRandom());
                            player.sendSystemMessage(Component.translatable(
                                    "message.aeonpaths.trial_rule_drawn",
                                    Component.translatable("trial_rule.aeonpaths." + rule)));
                            completeStep(player, def);
                        }
                    }
                    case RULE_DRAW2 -> {
                        if (action.equals("confirm")) {
                            List<String> rules = rollRules(player.getRandom(), 2);
                            player.sendSystemMessage(Component.translatable(
                                    "message.aeonpaths.trial_rules_drawn2",
                                    Component.translatable("trial_rule.aeonpaths." + rules.get(0)),
                                    Component.translatable("trial_rule.aeonpaths." + rules.get(1))));
                            completeStep(player, def);
                        }
                    }
                    case ECOLOGY -> {
                        if (action.equals("verify")) {
                            EcologyResult result = checkEcology(player, trial, step.param());
                            if (result.ok()) {
                                completeStep(player, def);
                            } else {
                                player.sendSystemMessage(Component.translatable(
                                        "message.aeonpaths.ascension_ecology_missing",
                                        result.plantTypes(), result.minPlants(),
                                        result.water() ? "✓" : "✗",
                                        result.flower() ? "✓" : "✗",
                                        result.animals(), result.minAnimals()));
                            }
                        }
                    }
                    case DEVICE_SOLVE, DEVICE_TIMED, DEVICE_FINAL -> {
                        if (action.equals("verify")) {
                            sendDeviceTarget(player, trial);
                        }
                    }
                    case TRACK, FRAGMENTS, REACH, DARK_PATH, REENACT, RETRIEVE, HUNT_TARGET,
                            RETRIEVE_FRAGILE, RULE_RUN, RULE_RUN2, RULE_SHIFT, RULE_RUN3,
                            RULE_SHIFT3, REENACT_ANSWER, ECHO_SEQ -> {
                        if (action.equals("verify")) {
                            sendHint(player, trial);
                        }
                    }
                    default -> {
                    }
                }
            }
            default -> {
            }
        }
    }

    // ---------- 事件与每秒巡检 ----------

    /** 理念行为发生时调用（与任务链并行）：本批环节以巡检/动作为主，此处保留框架入口。 */
    public static void onBehavior(ServerPlayer player, ObjectiveType type, int amount) {
        // 后续批次的「语境行为」类环节在此推进（区域+实例校验后计入 stepProgress）
    }

    /** 每秒巡检（由 AbilityService.tickSecond 调用）：推进需要持续判定的环节。 */
    public static void tickSecond(ServerPlayer player) {
        TrialData trial = PathService.trial(player);
        // 试炼维度安全网：无高阶段活动试炼却滞留维度内 → 送回；坠落虚空 → 拉回平台
        if (player.serverLevel().dimension().equals(TRIAL_DIMENSION)) {
            if (!trial.hasActive() || trial.activeStage < 4) {
                exitArena(player);
                return;
            }
            if (player.getY() < ARENA_Y - 32) {
                BlockPos anchor = parseAnchor(trial.anchor);
                if (anchor != null) {
                    player.teleportTo(player.serverLevel(), anchor.getX() + 0.5,
                            ARENA_Y, anchor.getZ() + 0.5, player.getYRot(), player.getXRot());
                    player.setDeltaMovement(0, 0, 0);
                    player.sendSystemMessage(Component.translatable(
                            "message.aeonpaths.trial_fall_recovered"));
                }
                return;
            }
        }
        if (!trial.hasActive()) {
            return;
        }
        Optional<TrialDefinition> def = currentDefinition(player);
        if (def.isEmpty()) {
            return;
        }
        // 队伍状态收尾：服务器重启后队伍已散——队长转单人继续，队员影子清除
        if (!trial.partyId.isEmpty() && PartyService.members(trial.partyId) == null) {
            if (trial.partyId.equals(player.getUUID().toString())) {
                trial.partyId = "";
            } else {
                clearShadowSelf(player, true);
                return;
            }
        }
        // 影子试炼（队员跟随）：不跑任何环节机制，只等队长推进/结束
        if (isShadowTrial(player, trial)) {
            shadowTick(player, trial);
            return;
        }
        TrialDefinition.TrialStep step = def.get().step(trial.activeStep);
        // 节点巡检兜底：节点实体被极端情况移除时自动重生
        switch (step.kind()) {
            case NODES_FIND, NODES_LINK, NODES_SUSTAIN, NODES_ORDER, NODES_RACE ->
                    ensureNodes(player, trial, def.get());
            default -> {
            }
        }
        switch (step.kind()) {
            case ECOLOGY -> {
                if (checkEcology(player, trial, step.param()).ok()) {
                    completeStep(player, def.get());
                }
            }
            case PROTECT -> {
                if (trial.stepState.equals("active")) {
                    tickProtect(player, trial, def.get());
                }
            }
            case TRACK, FRAGMENTS -> {
                if (player.level().getGameTime() % 10 == 0) {
                    sendHint(player, trial);
                }
            }
            case HUNT_TARGET -> tickHunt(player, trial, def.get());
            case REACH, REENACT -> {
                Entity target = findTrialEntity(player, trial.targetUuid);
                if (target != null && player.distanceToSqr(target) <= 12.25) {
                    completeStep(player, def.get());
                }
            }
            case DARK_PATH -> {
                player.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                        net.minecraft.world.effect.MobEffects.DARKNESS, 80, 0, false, false));
                Entity target = findTrialEntity(player, trial.targetUuid);
                if (target != null && player.distanceToSqr(target) <= 12.25) {
                    completeStep(player, def.get());
                }
            }
            case RULE_RUN, RULE_RUN2, RULE_SHIFT, RULE_RUN3, RULE_SHIFT3 ->
                    tickRuleRun(player, trial, def.get());
            case ECHO_SEQ -> tickEchoSeq(player, trial, def.get(), step);
            case DEVICE_TIMED -> tickDeviceTimed(player, trial, def.get(), step.param());
            case DEVICE_FINAL -> tickDeviceFinal(player, trial, def.get(), step.param());
            case NODES_RACE -> tickNodesRace(player, trial, def.get(), step.param());
            case RETRIEVE, RETRIEVE_FRAGILE -> tickRetrieve(player, trial, def.get());
            case CRISIS -> tickCrisis(player, trial, def.get());
            case CHOICE -> tickChoice(player, trial, def.get());
            case DECOYS -> tickDecoys(player, trial);
            case FALSE_MARKS -> tickFalseMarks(player, trial, def.get());
            case STRUCTURE_CORE_TIMED -> tickCoreTimed(player, trial, step.param());
            case REENACT_ANSWER -> tickReenactAnswer(player, trial, def.get());
            case DEVICE_SOLVE -> tickDeviceSolve(player, trial, def.get());
            case NODES_FIND -> tickNodesFind(player, trial, def.get());
            case NODES_SUSTAIN -> tickNodesSustain(player, trial, def.get());
            default -> {
            }
        }
    }

    // ---------- 环节实现：ANCHOR ----------

    private static void confirmAnchor(ServerPlayer player, TrialData trial) {
        ServerLevel level = player.serverLevel();
        if (level.dimension() != Level.OVERWORLD) {
            player.sendSystemMessage(Component.translatable("error.aeonpaths.trial_anchor_dimension"));
            return;
        }
        BlockPos pos = player.blockPosition();
        if (!SOILS.contains(level.getBlockState(pos.below()).getBlock())) {
            player.sendSystemMessage(Component.translatable("error.aeonpaths.trial_anchor_soil"));
            return;
        }
        if (!level.canSeeSky(pos)) {
            player.sendSystemMessage(Component.translatable("error.aeonpaths.trial_anchor_sky"));
            return;
        }
        trial.anchor = pos.getX() + "," + pos.getY() + "," + pos.getZ();
        currentDefinition(player).ifPresent(def -> completeStep(player, def));
    }

    // ---------- 环节实现：ECOLOGY ----------

    private record EcologyResult(boolean ok, int plantTypes, boolean water, boolean flower,
                                 int animals, int minPlants, int minAnimals) {
    }

    private static EcologyResult checkEcology(ServerPlayer player, TrialData trial, int radius) {
        // 阶段 III 起要求更成熟的生态：植物种类与动物数量门槛提高
        boolean mature = trial.activeStage >= 3;
        int minPlants = mature ? 3 : 2;
        int minAnimals = mature ? 4 : 2;
        BlockPos anchor = parseAnchor(trial.anchor);
        if (anchor == null) {
            return new EcologyResult(false, 0, false, false, 0, minPlants, minAnimals);
        }
        ServerLevel level = overworld(player);
        if (level == null || !level.hasChunk(anchor.getX() >> 4, anchor.getZ() >> 4)) {
            return new EcologyResult(false, 0, false, false, 0, minPlants, minAnimals);
        }
        Set<String> plants = new HashSet<>();
        boolean water = false;
        boolean flower = false;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                for (int dy = -3; dy <= 5; dy++) {
                    cursor.set(anchor.getX() + dx, anchor.getY() + dy, anchor.getZ() + dz);
                    BlockState state = level.getBlockState(cursor);
                    if (state.is(Blocks.WATER)) {
                        water = true;
                    }
                    if (state.is(BlockTags.FLOWERS)) {
                        flower = true;
                    }
                    ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
                    if (PLANT_IDS.contains(id.getPath())) {
                        plants.add(id.getPath());
                    }
                }
            }
        }
        AABB box = new AABB(anchor).inflate(radius, 4, radius);
        int animals = level.getEntitiesOfClass(Animal.class, box,
                animal -> !animal.getPersistentData().contains(TAG_OWNER)).size();
        boolean ok = plants.size() >= minPlants && water && flower && animals >= minAnimals;
        return new EcologyResult(ok, plants.size(), water, flower, animals, minPlants, minAnimals);
    }

    // ---------- 环节实现：PROTECT ----------

    private static void tag(Entity entity, ServerPlayer owner, String role) {
        entity.getPersistentData().putString(TAG_OWNER, owner.getStringUUID());
        entity.getPersistentData().putString(TAG_ROLE, role);
    }

    private static void startProtectEncounter(ServerPlayer player, TrialData trial,
                                              TrialDefinition def, int threatCount) {
        BlockPos anchor = parseAnchor(trial.anchor);
        ServerLevel level = overworld(player);
        if (anchor == null || level == null) {
            return;
        }
        // 初生灵芽：专属的发光小苗实体（以前是拿小牛犊顶的，
        // 信息框会冒出牛的「生长时间」，还老站在鸡背上）
        SproutEntity guardian = ModEntities.SPROUT.get().create(level);
        if (guardian == null) {
            return;
        }
        guardian.moveTo(anchor.getX() + 0.5, anchor.getY() + 1.0, anchor.getZ() + 0.5, 0.0f, 0.0f);
        guardian.setCustomName(Component.translatable("trial.aeonpaths." + def.id() + ".guardian"));
        guardian.setCustomNameVisible(true);
        guardian.setPersistenceRequired();
        guardian.setNoAi(true);
        if (guardian.getAttribute(Attributes.MAX_HEALTH) != null) {
            guardian.getAttribute(Attributes.MAX_HEALTH).setBaseValue(40.0);
        }
        guardian.setHealth(40.0f);
        tag(guardian, player, "guardian");
        level.addFreshEntity(guardian);
        trial.targetUuid = guardian.getStringUUID();

        for (int i = 0; i < threatCount; i++) {
            Zombie zombie = EntityType.ZOMBIE.create(level);
            if (zombie == null) {
                continue;
            }
            double angle = (Math.PI * 2 / Math.max(1, threatCount)) * i + 0.5;
            int zx = anchor.getX() + (int) Math.round(Math.cos(angle) * 9);
            int zz = anchor.getZ() + (int) Math.round(Math.sin(angle) * 9);
            int zy = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    zx, zz);
            zombie.moveTo(zx + 0.5, zy, zz + 0.5, (float) Math.toDegrees(angle), 0.0f);
            zombie.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET)); // 防日晒自燃
            zombie.setPersistenceRequired();
            zombie.setCanPickUpLoot(false);
            tag(zombie, player, "threat");
            level.addFreshEntity(zombie);
            zombie.setTarget(guardian);
        }
        trial.stepState = "active";
        trial.stepProgress = threatCount;
        trial.updatedAt = System.currentTimeMillis();
        player.sendSystemMessage(Component.translatable("message.aeonpaths.ascension_protect_started"));
    }

    private static void tickProtect(ServerPlayer player, TrialData trial, TrialDefinition def) {
        BlockPos anchor = parseAnchor(trial.anchor);
        ServerLevel level = overworld(player);
        if (anchor == null || level == null
                || !level.hasChunk(anchor.getX() >> 4, anchor.getZ() >> 4)) {
            return; // 区域未加载时不判定（断线/远离自动挂起，回来继续）
        }
        String owner = player.getStringUUID();
        LivingEntity guardian = null;
        List<Zombie> threats = new ArrayList<>();
        AABB box = new AABB(anchor).inflate(36, 16, 36);
        for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, box,
                e -> owner.equals(e.getPersistentData().getString(TAG_OWNER)))) {
            String role = entity.getPersistentData().getString(TAG_ROLE);
            if (role.equals("guardian") && entity.isAlive()) {
                guardian = entity;
            } else if (role.equals("threat") && entity.isAlive() && entity instanceof Zombie zombie) {
                threats.add(zombie);
            }
        }
        if (guardian == null) {
            failStep(player, Component.translatable("message.aeonpaths.ascension_protect_failed"));
            return;
        }
        if (threats.isEmpty()) {
            player.sendSystemMessage(Component.translatable("message.aeonpaths.ascension_guardian_saved"));
            completeStep(player, def);
            return;
        }
        // 每秒重申目标，防止原版目标选择把守护目标冲掉
        for (Zombie zombie : threats) {
            if (zombie.getTarget() != guardian) {
                zombie.setTarget(guardian);
            }
            if (zombie.distanceToSqr(guardian) > 100.0) {
                zombie.getNavigation().moveTo(guardian, 1.0);
            }
        }
        if (trial.stepProgress != threats.size()) {
            trial.stepProgress = threats.size();
            PathService.sync(player);
        }
    }

    /** 清除该玩家全部带试炼标记的实体（跨维度扫描，只认标记，不按范围粗暴删除）。 */
    private static void cleanupTrialEntities(ServerPlayer player) {
        String owner = player.getStringUUID();
        List<Entity> doomed = new ArrayList<>();
        for (ServerLevel level : player.getServer().getAllLevels()) {
            for (Entity entity : level.getAllEntities()) {
                if (owner.equals(entity.getPersistentData().getString(TAG_OWNER))) {
                    doomed.add(entity);
                }
            }
        }
        doomed.forEach(Entity::discard);
    }

    private static BlockPos parseAnchor(String anchor) {
        if (anchor == null || anchor.isEmpty()) {
            return null;
        }
        String[] parts = anchor.split(",");
        if (parts.length != 3) {
            return null;
        }
        try {
            return new BlockPos(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]),
                    Integer.parseInt(parts[2]));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // ---------- 第 2 批：环节激活与通用助手 ----------

    /** 环节激活钩子：环节开始（试炼开始/上一环节完成/失败重试）时生成所需目标。 */
    private static void activateStep(ServerPlayer player, TrialData trial, TrialDefinition def) {
        TrialDefinition.TrialStep step = def.step(trial.activeStep);
        switch (step.kind()) {
            case TRACK -> spawnClue(player, trial, def);
            case FRAGMENTS -> spawnFragment(player, trial, def);
            case HUNT_TARGET -> spawnPrey(player, trial, def, step.param());
            case REACH, DARK_PATH, REENACT, REENACT_ANSWER, ECHO_SEQ ->
                    spawnGoal(player, trial, def, step);
            case RULE_RUN -> startRuleRun(player, trial, def, step.param(), 1, false);
            case RULE_RUN2 -> startRuleRun(player, trial, def, step.param(), 2, false);
            case RULE_SHIFT -> startRuleRun(player, trial, def, step.param(), 2, true);
            case RULE_RUN3 -> startRuleRun(player, trial, def, step.param(), 3, false);
            case RULE_SHIFT3 -> startRuleRun(player, trial, def, step.param(), 3, true);
            case DEVICE_TIMED, DEVICE_FINAL -> {
                setupDeviceSolve(player, trial);
                trial.stepState = trial.stepState + ";t=" + step.param();
            }
            case NODES_RACE -> {
                resetNodes(player, trial);
                int total = findNodes(player, trial).size();
                trial.stepState = "t=" + step.param() + ";total=" + total;
            }
            case ASSEMBLE -> setupAssemble(player, trial, def);
            case DEVICE_SOLVE -> setupDeviceSolve(player, trial);
            case NODES_SUSTAIN -> setupSustain(player, trial);
            case DECOYS -> spawnDecoys(player, trial, def, step.param());
            case FALSE_MARKS -> spawnFalseMarks(player, trial, def, step.param());
            case STRUCTURE_ORDER -> setupOrder(player, trial);
            case STRUCTURE_CORE_TIMED -> trial.stepState = "t=" + step.param();
            case NODES_ORDER -> setupNodeOrder(player, trial);
            default -> {
            }
        }
    }

    /** 目标类环节完成时清掉其目标实体（线索/猎物等由各自流程处理）。 */
    private static void discardStepTarget(ServerPlayer player, TrialData trial,
                                          TrialDefinition.TrialStepKind kind) {
        switch (kind) {
            case REACH, DARK_PATH, REENACT, RULE_RUN, RULE_RUN3, RULE_SHIFT3, ECHO_SEQ -> {
                Entity target = findTrialEntity(player, trial.targetUuid);
                if (target != null) {
                    target.discard();
                }
                LAST_POS.remove(player.getUUID());
            }
            default -> {
            }
        }
    }

    private static void playEchoFanfare(ServerPlayer player, TrialDefinition def) {
        ServerLevel level = player.serverLevel();
        level.playSound(null, player.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME,
                SoundSource.PLAYERS, 1.0f, 1.0f);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.ENCHANT,
                player.getX(), player.getY() + 1.5, player.getZ(), 40, 1.2, 1.0, 1.2, 0.05);
        player.sendSystemMessage(Component.translatable("trial_echo.aeonpaths." + def.id()));
    }

    /**
     * 试炼机制的工作维度：玩家在试炼维度内时用试炼维度，否则主世界。
     * 阶段 II/III 的机制在主世界运行，阶段 IV 在试炼维度运行，同一套代码通用。
     */
    private static ServerLevel overworld(ServerPlayer player) {
        ServerLevel current = player.serverLevel();
        if (current.dimension().equals(TRIAL_DIMENSION)) {
            return current;
        }
        return player.getServer().getLevel(Level.OVERWORLD);
    }

    private static Entity findTrialEntity(ServerPlayer player, String uuidString) {
        if (uuidString == null || uuidString.isEmpty()) {
            return null;
        }
        ServerLevel level = overworld(player);
        if (level == null) {
            return null;
        }
        try {
            return level.getEntity(java.util.UUID.fromString(uuidString));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** 在中心周围随机找一个地表点（优先已加载区块），返回脚位坐标。试炼维度内改为平台内取点。 */
    private static BlockPos randomSurfacePos(ServerLevel level, BlockPos center,
                                             int minDist, int maxDist, RandomSource random) {
        if (level.dimension().equals(TRIAL_DIMENSION)) {
            int cx = Math.floorDiv(center.getX(), ARENA_SPACING) * ARENA_SPACING
                    + ARENA_SPACING / 2;
            for (int attempt = 0; attempt < 12; attempt++) {
                double angle = random.nextDouble() * Math.PI * 2;
                double dist = minDist + random.nextDouble() * Math.max(1, maxDist - minDist);
                int x = center.getX() + (int) Math.round(Math.cos(angle) * dist);
                int z = center.getZ() + (int) Math.round(Math.sin(angle) * dist);
                x = Math.max(cx - ARENA_RADIUS + 2, Math.min(cx + ARENA_RADIUS - 2, x));
                z = Math.max(-ARENA_RADIUS + 2, Math.min(ARENA_RADIUS - 2, z));
                return new BlockPos(x, ARENA_Y, z);
            }
        }
        BlockPos fallback = center;
        for (int attempt = 0; attempt < 12; attempt++) {
            double angle = random.nextDouble() * Math.PI * 2;
            double dist = minDist + random.nextDouble() * Math.max(1, maxDist - minDist);
            int x = center.getX() + (int) Math.round(Math.cos(angle) * dist);
            int z = center.getZ() + (int) Math.round(Math.sin(angle) * dist);
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos candidate = new BlockPos(x, y, z);
            fallback = candidate;
            if (level.hasChunk(x >> 4, z >> 4)
                    && level.getFluidState(candidate.below()).isEmpty()) {
                return candidate;
            }
        }
        return fallback;
    }

    /** 找一处平整空地（5x5 头顶 4 格无遮挡），返回平台层坐标；找不到返回 null。 */
    private static BlockPos findSite(ServerPlayer player, ServerLevel level) {
        BlockPos base = player.blockPosition();
        for (int attempt = 0; attempt < 12; attempt++) {
            int x;
            int z;
            if (attempt == 0) {
                net.minecraft.core.Direction facing = player.getDirection();
                x = base.getX() + facing.getStepX() * 10;
                z = base.getZ() + facing.getStepZ() * 10;
            } else {
                double angle = player.getRandom().nextDouble() * Math.PI * 2;
                double dist = 8 + player.getRandom().nextDouble() * 6;
                x = base.getX() + (int) Math.round(Math.cos(angle) * dist);
                z = base.getZ() + (int) Math.round(Math.sin(angle) * dist);
            }
            if (!level.hasChunk(x >> 4, z >> 4)) {
                continue;
            }
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            boolean clear = true;
            for (int dx = -2; dx <= 2 && clear; dx++) {
                for (int dz = -2; dz <= 2 && clear; dz++) {
                    for (int dy = 0; dy <= 3; dy++) {
                        BlockState state = level.getBlockState(new BlockPos(x + dx, y + dy, z + dz));
                        if (!(state.isAir() || state.is(Blocks.SHORT_GRASS)
                                || state.is(Blocks.TALL_GRASS) || state.is(Blocks.SNOW))) {
                            clear = false;
                            break;
                        }
                    }
                }
            }
            if (clear) {
                return new BlockPos(x, y, z);
            }
        }
        return null;
    }

    private static ArmorStand spawnGoalStand(ServerLevel level, BlockPos pos, Component name,
                                             ServerPlayer owner, String role) {
        ArmorStand stand = EntityType.ARMOR_STAND.create(level);
        if (stand == null) {
            return null;
        }
        stand.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0.0f, 0.0f);
        stand.setInvulnerable(true);
        stand.setCustomName(name);
        stand.setCustomNameVisible(true);
        stand.setGlowingTag(true);
        tag(stand, owner, role);
        level.addFreshEntity(stand);
        return stand;
    }

    private static ItemEntity spawnClueItem(ServerLevel level, BlockPos pos, ItemStack stack,
                                            ServerPlayer owner, String role) {
        ItemEntity item = new ItemEntity(level, pos.getX() + 0.5, pos.getY() + 0.3,
                pos.getZ() + 0.5, stack);
        item.setPickUpDelay(0);
        item.setGlowingTag(true);
        item.setUnlimitedLifetime();
        tag(item, owner, role);
        level.addFreshEntity(item);
        return item;
    }

    /** 方位提示（动作栏）：八方位 + 距离带，不给精确坐标。 */
    private static void sendHint(ServerPlayer player, TrialData trial) {
        Entity target = findTrialEntity(player, trial.targetUuid);
        if (target == null) {
            return;
        }
        double dx = target.getX() - player.getX();
        double dz = target.getZ() - player.getZ();
        double dist = Math.sqrt(dx * dx + dz * dz);
        double deg = Math.toDegrees(Math.atan2(dx, -dz));
        if (deg < 0) {
            deg += 360;
        }
        String[] dirs = {"n", "ne", "e", "se", "s", "sw", "w", "nw"};
        String dir = dirs[(int) Math.round(deg / 45.0) % 8];
        String band = dist < 10 ? "near" : dist < 24 ? "mid" : dist < 48 ? "far" : "vfar";
        player.displayClientMessage(Component.translatable("message.aeonpaths.trial_hint",
                Component.translatable("trial_dir.aeonpaths." + dir),
                Component.translatable("trial_band.aeonpaths." + band)), true);
    }

    private static String stateValue(String state, String key) {
        if (state == null) {
            return null;
        }
        for (String part : state.split(";")) {
            if (part.startsWith(key + "=")) {
                return part.substring(key.length() + 1);
            }
        }
        return null;
    }

    private static int stateInt(String state, String key, int fallback) {
        String value = stateValue(state, key);
        if (value == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static String withState(String state, String key, String value) {
        List<String> parts = new ArrayList<>();
        if (state != null && !state.isEmpty()) {
            for (String part : state.split(";")) {
                if (!part.startsWith(key + "=") && !part.isEmpty()) {
                    parts.add(part);
                }
            }
        }
        parts.add(key + "=" + value);
        return String.join(";", parts);
    }

    // ---------- 环节实现：TRACK / FRAGMENTS（线索链） ----------

    private static void spawnClue(ServerPlayer player, TrialData trial, TrialDefinition def) {
        ServerLevel level = overworld(player);
        if (level == null) {
            return;
        }
        boolean far = def.stage() >= 3;
        BlockPos pos = randomSurfacePos(level, player.blockPosition(),
                far ? 30 : 18, far ? 55 : 34, player.getRandom());
        ItemStack stack = new ItemStack(Items.BONE);
        stack.set(DataComponents.CUSTOM_NAME,
                Component.translatable("trial.aeonpaths." + def.id() + ".clue"));
        ItemEntity item = spawnClueItem(level, pos, stack, player, "clue");
        trial.targetUuid = item.getStringUUID();
    }

    private static void spawnFragment(ServerPlayer player, TrialData trial, TrialDefinition def) {
        ServerLevel level = overworld(player);
        if (level == null) {
            return;
        }
        int index = trial.stepProgress;
        boolean far = def.stage() >= 3;
        BlockPos pos = randomSurfacePos(level, player.blockPosition(),
                far ? 24 : 16, far ? 44 : 30, player.getRandom());
        ItemStack stack = new ItemStack(Items.PAPER);
        stack.set(DataComponents.CUSTOM_NAME,
                Component.translatable("trial.aeonpaths." + def.id() + ".fragment", index + 1));
        CustomData.update(DataComponents.CUSTOM_DATA, stack,
                tag -> tag.putInt("aeon_fragment", index));
        ItemEntity item = spawnClueItem(level, pos, stack, player, "clue");
        trial.targetUuid = item.getStringUUID();
    }

    // ---------- 环节实现：HUNT_TARGET ----------

    private static void spawnPrey(ServerPlayer player, TrialData trial, TrialDefinition def,
                                  int healthOverride) {
        ServerLevel level = overworld(player);
        if (level == null) {
            return;
        }
        BlockPos pos = randomSurfacePos(level, player.blockPosition(), 14, 22, player.getRandom());
        Fox fox = EntityType.FOX.create(level);
        if (fox == null) {
            return;
        }
        fox.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0.0f, 0.0f);
        fox.setCustomName(Component.translatable("trial.aeonpaths." + def.id() + ".prey"));
        fox.setCustomNameVisible(true);
        fox.setPersistenceRequired();
        double maxHealth = healthOverride > 0 ? healthOverride
                : def.stage() >= 3 ? 50.0 : 30.0;
        if (fox.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH) != null) {
            fox.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH)
                    .setBaseValue(maxHealth);
        }
        fox.setHealth((float) maxHealth);
        tag(fox, player, "prey");
        level.addFreshEntity(fox);
        trial.targetUuid = fox.getStringUUID();
        trial.stepState = "active";
        trial.stepProgress = 0;
        player.sendSystemMessage(Component.translatable("message.aeonpaths.trial_prey_spawned"));
        sendHint(player, trial);
    }

    private static void tickHunt(ServerPlayer player, TrialData trial, TrialDefinition def) {
        Entity prey = findTrialEntity(player, trial.targetUuid);
        if (prey == null) {
            trial.stepProgress++;
            if (trial.stepProgress > 10) {
                spawnPrey(player, trial, def, def.step(trial.activeStep).param());
                player.sendSystemMessage(Component.translatable(
                        "message.aeonpaths.trial_prey_escaped"));
            }
            return;
        }
        if (trial.stepProgress != 0) {
            trial.stepProgress = 0;
        }
        // 阶段 III 猎物反制：生命过半时唤来两只同类混淆视线（仅一次）
        if (def.stage() >= 3 && prey instanceof LivingEntity living
                && living.getHealth() < living.getMaxHealth() / 2
                && stateValue(trial.stepState, "reinforced") == null) {
            trial.stepState = withState(trial.stepState, "reinforced", "1");
            ServerLevel level = overworld(player);
            if (level != null) {
                for (int i = 0; i < 2; i++) {
                    BlockPos pos = randomSurfacePos(level, prey.blockPosition(), 4, 9,
                            player.getRandom());
                    Fox decoy = EntityType.FOX.create(level);
                    if (decoy == null) {
                        continue;
                    }
                    decoy.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0.0f, 0.0f);
                    decoy.setCustomName(Component.translatable(
                            "trial.aeonpaths." + def.id() + ".prey"));
                    decoy.setCustomNameVisible(true);
                    decoy.setPersistenceRequired();
                    tag(decoy, player, "decoy");
                    level.addFreshEntity(decoy);
                }
            }
            player.sendSystemMessage(Component.translatable(
                    "message.aeonpaths.trial_prey_reinforced"));
        }
        if (player.level().getGameTime() % 10 == 0) {
            sendHint(player, trial);
        }
    }

    // ---------- 环节实现：STRUCTURE（毁灭试炼结构） ----------

    private record TrialBlockSpec(int dx, int dy, int dz, Block block) {
    }

    private static final List<TrialBlockSpec> STRUCTURE_LAYOUT = buildStructureLayout(2);
    private static final List<TrialBlockSpec> STRUCTURE_LAYOUT_III = buildStructureLayout(3);
    private static final List<TrialBlockSpec> STRUCTURE_LAYOUT_IV = buildStructureLayout(4);

    private static List<TrialBlockSpec> structureLayout(TrialData trial) {
        if (trial.activeStage >= 4) {
            return STRUCTURE_LAYOUT_IV;
        }
        return trial.activeStage >= 3 ? STRUCTURE_LAYOUT_III : STRUCTURE_LAYOUT;
    }
    private static final List<TrialBlockSpec> DEVICE_LAYOUT = List.of(
            new TrialBlockSpec(-2, 0, 0, Blocks.COBBLESTONE),
            new TrialBlockSpec(0, 0, 0, Blocks.COBBLESTONE),
            new TrialBlockSpec(2, 0, 0, Blocks.COBBLESTONE),
            new TrialBlockSpec(-2, 1, 0, Blocks.LEVER),
            new TrialBlockSpec(0, 1, 0, Blocks.LEVER),
            new TrialBlockSpec(2, 1, 0, Blocks.LEVER));

    /** 阶段 III 联机装置：左右两组各三根杠杆。 */
    private static final List<TrialBlockSpec> DEVICE_LAYOUT_III = List.of(
            new TrialBlockSpec(-5, 0, 0, Blocks.COBBLESTONE),
            new TrialBlockSpec(-3, 0, 0, Blocks.COBBLESTONE),
            new TrialBlockSpec(-1, 0, 0, Blocks.COBBLESTONE),
            new TrialBlockSpec(1, 0, 0, Blocks.COBBLESTONE),
            new TrialBlockSpec(3, 0, 0, Blocks.COBBLESTONE),
            new TrialBlockSpec(5, 0, 0, Blocks.COBBLESTONE),
            new TrialBlockSpec(-5, 1, 0, Blocks.LEVER),
            new TrialBlockSpec(-3, 1, 0, Blocks.LEVER),
            new TrialBlockSpec(-1, 1, 0, Blocks.LEVER),
            new TrialBlockSpec(1, 1, 0, Blocks.LEVER),
            new TrialBlockSpec(3, 1, 0, Blocks.LEVER),
            new TrialBlockSpec(5, 1, 0, Blocks.LEVER));

    /** 阶段 IV 巨型装置：三组各三根杠杆。 */
    private static final List<TrialBlockSpec> DEVICE_LAYOUT_IV = buildDeviceLayoutIv();

    private static List<TrialBlockSpec> buildDeviceLayoutIv() {
        List<TrialBlockSpec> list = new ArrayList<>();
        for (int dx = -8; dx <= 8; dx += 2) {
            list.add(new TrialBlockSpec(dx, 0, 0, Blocks.COBBLESTONE));
        }
        for (int dx = -8; dx <= 8; dx += 2) {
            list.add(new TrialBlockSpec(dx, 1, 0, Blocks.LEVER));
        }
        return list;
    }

    private static List<TrialBlockSpec> deviceLayout(TrialData trial) {
        if (trial.activeStage >= 4) {
            return DEVICE_LAYOUT_IV;
        }
        return trial.activeStage >= 3 ? DEVICE_LAYOUT_III : DEVICE_LAYOUT;
    }

    private static List<TrialBlockSpec> buildStructureLayout(int stage) {
        List<TrialBlockSpec> list = new ArrayList<>();
        if (stage >= 4) {
            // 巨构：7x7 平台、四角高柱、四种节点、中央双核
            for (int dx = -3; dx <= 3; dx++) {
                for (int dz = -3; dz <= 3; dz++) {
                    list.add(new TrialBlockSpec(dx, 0, dz, Blocks.STONE_BRICKS));
                }
            }
            int[][] corners = {{-3, -3}, {-3, 3}, {3, -3}, {3, 3}};
            for (int[] corner : corners) {
                for (int dy = 1; dy <= 4; dy++) {
                    list.add(new TrialBlockSpec(corner[0], dy, corner[1], Blocks.STONE_BRICKS));
                }
            }
            list.add(new TrialBlockSpec(3, 1, 0, Blocks.CRACKED_STONE_BRICKS));
            list.add(new TrialBlockSpec(-3, 1, 0, Blocks.MOSSY_STONE_BRICKS));
            list.add(new TrialBlockSpec(0, 1, 3, Blocks.CHISELED_STONE_BRICKS));
            list.add(new TrialBlockSpec(0, 1, -3, Blocks.CRACKED_DEEPSLATE_BRICKS));
            list.add(new TrialBlockSpec(0, 1, 0, Blocks.STONE_BRICKS));
            list.add(new TrialBlockSpec(0, 2, 0, Blocks.CRYING_OBSIDIAN));
            list.add(new TrialBlockSpec(0, 3, 0, Blocks.STONE_BRICKS));
            list.add(new TrialBlockSpec(0, 4, 0, Blocks.CRYING_OBSIDIAN));
            return list;
        }
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                list.add(new TrialBlockSpec(dx, 0, dz, Blocks.STONE_BRICKS));
            }
        }
        int[][] corners = {{-2, -2}, {-2, 2}, {2, -2}, {2, 2}};
        for (int[] corner : corners) {
            for (int dy = 1; dy <= 3; dy++) {
                list.add(new TrialBlockSpec(corner[0], dy, corner[1], Blocks.STONE_BRICKS));
            }
        }
        list.add(new TrialBlockSpec(2, 1, 0, Blocks.CRACKED_STONE_BRICKS));
        if (stage >= 3) {
            // 连锁瓦解：三个节点是三种不同的石砖，破坏顺序有意义
            list.add(new TrialBlockSpec(-2, 1, 0, Blocks.MOSSY_STONE_BRICKS));
            list.add(new TrialBlockSpec(0, 1, 2, Blocks.CHISELED_STONE_BRICKS));
        } else {
            list.add(new TrialBlockSpec(-2, 1, 0, Blocks.CRACKED_STONE_BRICKS));
            list.add(new TrialBlockSpec(0, 1, 2, Blocks.CRACKED_STONE_BRICKS));
        }
        list.add(new TrialBlockSpec(0, 1, -2, Blocks.STONE_BRICKS));
        list.add(new TrialBlockSpec(0, 2, 0, Blocks.CRYING_OBSIDIAN));
        return list;
    }

    /** 搭建/重建试炼结构（锚点已有则原地重建）。成功返回 true。 */
    private static boolean buildStructure(ServerPlayer player, TrialData trial) {
        ServerLevel level = overworld(player);
        if (level == null) {
            return false;
        }
        BlockPos anchor = parseAnchor(trial.anchor);
        if (anchor == null) {
            anchor = findSite(player, level);
            if (anchor == null) {
                return false;
            }
            trial.anchor = anchor.getX() + "," + anchor.getY() + "," + anchor.getZ();
        }
        // 阶段 IV 起结构落在竞技场北侧，避开中心花园（IV 试炼恒在试炼维度内运行）
        BlockPos site = trial.activeStage >= 4 ? anchor.offset(0, 0, -14) : anchor;
        for (TrialBlockSpec spec : structureLayout(trial)) {
            level.setBlock(site.offset(spec.dx(), spec.dy(), spec.dz()),
                    spec.block().defaultBlockState(), 3);
        }
        return true;
    }

    /** 按布局清单移除试炼方块：只移除与清单完全一致的方块，玩家改动过的不会被误删。 */
    private static void removeTrialBlocks(ServerPlayer player, TrialData trial) {
        BlockPos anchor = parseAnchor(trial.anchor);
        if (anchor == null) {
            return;
        }
        Optional<TrialDefinition> def = TrialDefinitions.find(trial.runPathId, trial.activeStage);
        if (def.isEmpty()) {
            return;
        }
        boolean structure = def.get().steps().stream().anyMatch(s -> s.kind().name().startsWith("STRUCTURE"));
        boolean device = def.get().steps().stream().anyMatch(s -> s.kind().name().startsWith("DEVICE"));
        List<TrialBlockSpec> layout = structure ? structureLayout(trial)
                : device ? deviceLayout(trial) : List.of();
        ServerLevel level = blockLevel(player, trial);
        if (level == null) {
            return;
        }
        BlockPos site = anchor;
        if (trial.activeStage >= 4) {
            site = structure ? anchor.offset(0, 0, -14)
                    : device ? anchor.offset(10, 0, 12) : anchor;
        }
        for (TrialBlockSpec spec : layout) {
            BlockPos pos = site.offset(spec.dx(), spec.dy(), spec.dz());
            if (level.getBlockState(pos).getBlock() == spec.block()) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            }
        }
    }

    // ---------- 环节实现：DEVICE（智识演算装置） ----------

    private static boolean buildDevice(ServerPlayer player, TrialData trial) {
        ServerLevel level = overworld(player);
        if (level == null) {
            return false;
        }
        BlockPos anchor = parseAnchor(trial.anchor);
        if (anchor == null) {
            anchor = findSite(player, level);
            if (anchor == null) {
                return false;
            }
            trial.anchor = anchor.getX() + "," + anchor.getY() + "," + anchor.getZ();
        }
        // 阶段 IV 起装置落在竞技场东南侧
        BlockPos site = trial.activeStage >= 4 ? anchor.offset(10, 0, 12) : anchor;
        for (TrialBlockSpec spec : deviceLayout(trial)) {
            BlockPos pos = site.offset(spec.dx(), spec.dy(), spec.dz());
            if (spec.block() == Blocks.LEVER) {
                level.setBlock(pos, Blocks.LEVER.defaultBlockState()
                        .setValue(LeverBlock.FACE, AttachFace.FLOOR)
                        .setValue(LeverBlock.POWERED, false), 3);
            } else {
                level.setBlock(pos, spec.block().defaultBlockState(), 3);
            }
        }
        return true;
    }

    private static List<BlockPos> deviceLeverPositions(TrialData trial, BlockPos anchor) {
        BlockPos site = trial.activeStage >= 4 ? anchor.offset(10, 0, 12) : anchor;
        List<BlockPos> positions = new ArrayList<>();
        for (TrialBlockSpec spec : deviceLayout(trial)) {
            if (spec.block() == Blocks.LEVER) {
                positions.add(site.offset(spec.dx(), spec.dy(), spec.dz()));
            }
        }
        return positions;
    }

    private static boolean isDeviceBlockPos(TrialData trial, BlockPos pos) {
        BlockPos anchor = parseAnchor(trial.anchor);
        if (anchor == null) {
            return false;
        }
        BlockPos site = trial.activeStage >= 4 ? anchor.offset(10, 0, 12) : anchor;
        for (TrialBlockSpec spec : deviceLayout(trial)) {
            if (site.offset(spec.dx(), spec.dy(), spec.dz()).equals(pos)) {
                return true;
            }
        }
        return false;
    }

    private static void resetDevice(ServerPlayer player, TrialData trial) {
        BlockPos anchor = parseAnchor(trial.anchor);
        ServerLevel level = overworld(player);
        if (anchor == null || level == null) {
            return;
        }
        for (BlockPos pos : deviceLeverPositions(trial, anchor)) {
            BlockState state = level.getBlockState(pos);
            if (state.is(Blocks.LEVER) && state.getValue(LeverBlock.POWERED)) {
                level.setBlock(pos, state.setValue(LeverBlock.POWERED, false), 3);
            }
        }
    }

    private static void setupDeviceSolve(ServerPlayer player, TrialData trial) {
        int leverCount = deviceLayout(trial).size() / 2;
        int bits = 1 + player.getRandom().nextInt(7); // 甲组 001..111，避免全灭的平凡解
        StringBuilder base = new StringBuilder();
        for (int i = 2; i >= 0; i--) {
            base.append(((bits >> i) & 1) == 1 ? '1' : '0');
        }
        // 联动规则：偶数组=甲组原样，奇数组=甲组反码（III 两组、IV 三组）
        StringBuilder target = new StringBuilder();
        int groups = leverCount / 3;
        for (int g = 0; g < groups; g++) {
            for (int i = 0; i < 3; i++) {
                char c = base.charAt(i);
                target.append(g % 2 == 1 ? (c == '1' ? '0' : '1') : c);
            }
        }
        trial.stepState = "target=" + target;
        sendDeviceTarget(player, trial);
    }

    private static String patternVisual(String bits) {
        StringBuilder visual = new StringBuilder();
        for (char c : bits.toCharArray()) {
            visual.append(c == '1' ? "■" : "□").append(' ');
        }
        return visual.toString().trim();
    }

    private static void sendDeviceTarget(ServerPlayer player, TrialData trial) {
        String target = stateValue(trial.stepState, "target");
        if (target == null) {
            return;
        }
        if (target.length() >= 9) {
            player.sendSystemMessage(Component.translatable(
                    "message.aeonpaths.trial_device_link_target3",
                    Component.literal(patternVisual(target.substring(0, 3))),
                    Component.literal(patternVisual(target.substring(3, 6))),
                    Component.literal(patternVisual(target.substring(6, 9)))));
        } else if (target.length() > 3) {
            player.sendSystemMessage(Component.translatable(
                    "message.aeonpaths.trial_device_link_target",
                    Component.literal(patternVisual(target.substring(0, 3))),
                    Component.literal(patternVisual(target.substring(3)))));
        } else {
            player.sendSystemMessage(Component.translatable(
                    "message.aeonpaths.trial_target_pattern",
                    Component.literal(patternVisual(target))));
        }
    }

    private static void tickDeviceSolve(ServerPlayer player, TrialData trial, TrialDefinition def) {
        BlockPos anchor = parseAnchor(trial.anchor);
        ServerLevel level = overworld(player);
        String target = stateValue(trial.stepState, "target");
        if (anchor == null || level == null || target == null) {
            return;
        }
        StringBuilder current = new StringBuilder();
        for (BlockPos pos : deviceLeverPositions(trial, anchor)) {
            BlockState state = level.getBlockState(pos);
            current.append(state.is(Blocks.LEVER) && state.getValue(LeverBlock.POWERED) ? '1' : '0');
        }
        if (current.toString().equals(target)) {
            completeStep(player, def);
        }
    }

    // ---------- 环节实现：RULE_RUN（欢愉随机规则） ----------

    private static final List<String> RULES = List.of("no_jump", "no_stop", "hold", "grounded");
    private static final List<String> HOLD_ITEMS = List.of(
            "minecraft:stick", "minecraft:bread", "minecraft:poppy");
    private static final java.util.Map<java.util.UUID, Vec3> LAST_POS = new java.util.HashMap<>();

    private static String rollRule(RandomSource random) {
        return RULES.get(random.nextInt(RULES.size()));
    }

    private static List<String> rollRules(RandomSource random, int count) {
        List<String> pool = new ArrayList<>(RULES);
        List<String> result = new ArrayList<>();
        for (int i = 0; i < count && !pool.isEmpty(); i++) {
            result.add(pool.remove(random.nextInt(pool.size())));
        }
        return result;
    }

    /** 当前生效的规则规格列表（rule / rule2 两个状态键）。 */
    private static List<String> ruleSpecs(TrialData trial) {
        List<String> specs = new ArrayList<>();
        for (String key : new String[]{"rule", "rule2", "rule3"}) {
            String value = stateValue(trial.stepState, key);
            if (value != null && !value.isEmpty()) {
                specs.add(value);
            }
        }
        return specs;
    }

    private static String specName(String spec) {
        return spec.split(":")[0];
    }

    /** 把一条规则名转成带参数的规格，并完成发放道具等副作用。 */
    private static String makeRuleSpec(ServerPlayer player, TrialDefinition def, String rule) {
        switch (rule) {
            case "hold" -> {
                String itemId = HOLD_ITEMS.get(player.getRandom().nextInt(HOLD_ITEMS.size()));
                Item item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(itemId));
                ItemStack stack = new ItemStack(item);
                stack.set(DataComponents.CUSTOM_NAME,
                        Component.translatable("trial.aeonpaths." + def.id() + ".prop"));
                if (!player.getInventory().add(stack)) {
                    player.drop(stack, false);
                }
                return "hold:" + itemId;
            }
            case "grounded" -> {
                return "grounded:" + (int) Math.floor(player.getY());
            }
            default -> {
                return rule;
            }
        }
    }

    private static void startRuleRun(ServerPlayer player, TrialData trial,
                                     TrialDefinition def, int distance,
                                     int ruleCount, boolean shift) {
        ServerLevel level = overworld(player);
        if (level == null) {
            return;
        }
        BlockPos goalPos = randomSurfacePos(level, player.blockPosition(),
                Math.max(10, distance - 8), distance + 8, player.getRandom());
        ArmorStand stand = spawnGoalStand(level, goalPos,
                Component.translatable("trial.aeonpaths.goal"), player, "goal");
        if (stand != null) {
            trial.targetUuid = stand.getStringUUID();
        }
        trial.anchor = goalPos.getX() + "," + goalPos.getY() + "," + goalPos.getZ();
        List<String> rules = rollRules(player.getRandom(), ruleCount);
        StringBuilder state = new StringBuilder();
        for (int i = 0; i < rules.size(); i++) {
            if (i > 0) {
                state.append(';');
            }
            state.append(i == 0 ? "rule=" : i == 1 ? "rule2=" : "rule3=")
                    .append(makeRuleSpec(player, def, rules.get(i)));
            player.sendSystemMessage(Component.translatable("message.aeonpaths.trial_rule_applied",
                    Component.translatable("trial_rule.aeonpaths." + rules.get(i))));
        }
        if (shift) {
            double d0 = player.position().distanceTo(goalPos.getCenter());
            state.append(";shift=pending;d0=").append((int) Math.ceil(d0));
        }
        trial.stepState = state.toString();
        trial.stepProgress = 0;
    }

    private static void tickRuleRun(ServerPlayer player, TrialData trial, TrialDefinition def) {
        Entity goal = findTrialEntity(player, trial.targetUuid);
        if (goal != null && player.distanceToSqr(goal) <= 12.25) {
            completeStep(player, def);
            return;
        }
        // RULE_SHIFT：行程过半时替换一条规则
        if ("pending".equals(stateValue(trial.stepState, "shift")) && goal != null) {
            int d0 = stateInt(trial.stepState, "d0", 0);
            if (d0 > 0 && player.position().distanceTo(goal.position()) <= d0 / 2.0) {
                List<String> specs = ruleSpecs(trial);
                if (!specs.isEmpty()) {
                    int replaceIdx = player.getRandom().nextInt(specs.size());
                    java.util.Set<String> usedNames = new java.util.HashSet<>();
                    for (String s : specs) {
                        usedNames.add(specName(s));
                    }
                    String fresh;
                    do {
                        fresh = rollRule(player.getRandom());
                    } while (usedNames.contains(fresh));
                    String newSpec = makeRuleSpec(player, def, fresh);
                    String key = replaceIdx == 0 ? "rule"
                            : replaceIdx == 1 ? "rule2" : "rule3";
                    trial.stepState = withState(trial.stepState, key, newSpec);
                    trial.stepState = withState(trial.stepState, "shift", "done");
                    player.sendSystemMessage(Component.translatable(
                            "message.aeonpaths.trial_rule_shifted",
                            Component.translatable("trial_rule.aeonpaths." + fresh)));
                }
            }
        }
        for (String spec : ruleSpecs(trial)) {
            String failKey = enforceRuleSpec(player, trial, spec);
            if (failKey != null) {
                failStep(player, Component.translatable(failKey));
                return;
            }
        }
    }

    /** 执行单条规则判定；违规返回失败提示键，否则 null。 */
    private static String enforceRuleSpec(ServerPlayer player, TrialData trial, String spec) {
        switch (specName(spec)) {
            case "no_stop" -> {
                Vec3 last = LAST_POS.get(player.getUUID());
                if (last != null && player.position().distanceToSqr(last) < 0.04) {
                    trial.stepProgress++;
                } else {
                    trial.stepProgress = 0;
                }
                LAST_POS.put(player.getUUID(), player.position());
                if (trial.stepProgress >= 3) {
                    return "message.aeonpaths.trial_rule_broken_stop";
                }
            }
            case "hold" -> {
                String itemId = spec.substring("hold:".length());
                Item required = BuiltInRegistries.ITEM.get(ResourceLocation.parse(itemId));
                int grace = stateInt(trial.stepState, "hg", 0);
                if (player.getMainHandItem().is(required)) {
                    if (grace != 0) {
                        trial.stepState = withState(trial.stepState, "hg", "0");
                    }
                } else if (++grace >= 3) {
                    return "message.aeonpaths.trial_rule_broken_hold";
                } else {
                    trial.stepState = withState(trial.stepState, "hg", String.valueOf(grace));
                }
            }
            case "grounded" -> {
                int startY;
                if (spec.contains(":")) {
                    startY = Integer.parseInt(spec.substring("grounded:".length()));
                } else {
                    startY = stateInt(trial.stepState, "sy", (int) Math.floor(player.getY()));
                }
                if (player.getY() > startY + 5 || player.getAbilities().flying) {
                    return "message.aeonpaths.trial_rule_broken_ground";
                }
            }
            default -> {
            }
        }
        return null;
    }

    // ---------- 环节实现：REACH / DARK_PATH / REENACT / RETRIEVE ----------

    private static void spawnGoal(ServerPlayer player, TrialData trial,
                                  TrialDefinition def, TrialDefinition.TrialStep step) {
        ServerLevel level = overworld(player);
        if (level == null) {
            return;
        }
        BlockPos pos = randomSurfacePos(level, player.blockPosition(),
                Math.max(8, step.param() - 6), step.param() + 6, player.getRandom());
        Component name = step.kind() == TrialDefinition.TrialStepKind.REENACT
                || step.kind() == TrialDefinition.TrialStepKind.REENACT_ANSWER
                ? Component.translatable("trial.aeonpaths." + def.id() + ".site")
                : Component.translatable("trial.aeonpaths.goal");
        ArmorStand stand = spawnGoalStand(level, pos, name, player, "goal");
        if (stand != null) {
            trial.targetUuid = stand.getStringUUID();
        }
        sendHint(player, trial);
    }

    private static void startRetrieve(ServerPlayer player, TrialData trial,
                                      TrialDefinition def, int distance) {
        ServerLevel level = overworld(player);
        if (level == null) {
            return;
        }
        BlockPos start = player.blockPosition();
        trial.anchor = start.getX() + "," + start.getY() + "," + start.getZ();
        BlockPos pos = randomSurfacePos(level, start, Math.max(8, distance - 4),
                distance + 8, player.getRandom());
        ItemStack stack = new ItemStack(Items.ECHO_SHARD);
        stack.set(DataComponents.CUSTOM_NAME,
                Component.translatable("trial.aeonpaths." + def.id() + ".proof"));
        CustomData.update(DataComponents.CUSTOM_DATA, stack,
                tag -> tag.putInt("aeon_proof", 1));
        ItemEntity item = spawnClueItem(level, pos, stack, player, "proof");
        trial.targetUuid = item.getStringUUID();
        trial.stepState = "seek";
        player.sendSystemMessage(Component.translatable("message.aeonpaths.trial_proof_spawned"));
        sendHint(player, trial);
    }

    private static boolean hasProof(ServerPlayer player) {
        for (ItemStack stack : player.getInventory().items) {
            if (isProof(stack)) {
                return true;
            }
        }
        return isProof(player.getOffhandItem());
    }

    private static boolean isProof(ItemStack stack) {
        return stack.is(Items.ECHO_SHARD)
                && stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                        .copyTag().getInt("aeon_proof") == 1;
    }

    private static void consumeProof(ServerPlayer player) {
        for (ItemStack stack : player.getInventory().items) {
            if (isProof(stack)) {
                stack.shrink(1);
                return;
            }
        }
        if (isProof(player.getOffhandItem())) {
            player.getOffhandItem().shrink(1);
        }
    }

    private static void tickRetrieve(ServerPlayer player, TrialData trial, TrialDefinition def) {
        if (!trial.stepState.equals("carried")) {
            return;
        }
        // 脆弱的证明（虚无 III）：疾跑超过 2 秒即震碎
        if (def.step(trial.activeStep).kind() == TrialDefinition.TrialStepKind.RETRIEVE_FRAGILE) {
            if (player.isSprinting()) {
                if (++trial.stepProgress >= 2) {
                    failStep(player, Component.translatable(
                            "message.aeonpaths.trial_fragile_sprint"));
                    return;
                }
            } else if (trial.stepProgress != 0) {
                trial.stepProgress = 0;
            }
        }
        if (!hasProof(player)) {
            trial.stepState = "seek";
            player.sendSystemMessage(Component.translatable(
                    "message.aeonpaths.trial_proof_dropped"));
            sendHint(player, trial);
            PathService.sync(player);
            return;
        }
        BlockPos anchor = parseAnchor(trial.anchor);
        if (anchor == null) {
            return;
        }
        if (player.blockPosition().distSqr(anchor) <= 9) {
            consumeProof(player);
            completeStep(player, def);
            return;
        }
        if (player.position().distanceToSqr(anchor.getCenter()) > 64.0 * 64.0) {
            failStep(player, Component.translatable("message.aeonpaths.trial_left_area"));
        }
    }

    // ---------- 环节实现：ASSEMBLE（记忆拼合） ----------

    private static void setupAssemble(ServerPlayer player, TrialData trial, TrialDefinition def) {
        // 残片数量取本场试炼 FRAGMENTS 环节的参数（II=3，III=4），顺序随机洗牌
        int count = def.steps().stream()
                .filter(s -> s.kind() == TrialDefinition.TrialStepKind.FRAGMENTS)
                .mapToInt(TrialDefinition.TrialStep::param).findFirst().orElse(3);
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            order.add(i);
        }
        for (int i = count - 1; i > 0; i--) {
            int j = player.getRandom().nextInt(i + 1);
            int tmp = order.get(i);
            order.set(i, order.get(j));
            order.set(j, tmp);
        }
        StringBuilder raw = new StringBuilder();
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                raw.append(',');
            }
            raw.append(order.get(i));
        }
        trial.stepState = "order=" + raw + ";next=0";
        player.sendSystemMessage(Component.translatable("message.aeonpaths.trial_assemble_hint"));
    }

    // ---------- 环节实现：NODES（同谐共鸣节点） ----------

    private static final Block[] NODE_WOOL = {
            Blocks.LIGHT_BLUE_WOOL, Blocks.MAGENTA_WOOL, Blocks.LIME_WOOL,
            Blocks.YELLOW_WOOL, Blocks.RED_WOOL};

    private static void spawnNodes(ServerPlayer player, TrialData trial, int count) {
        ServerLevel level = overworld(player);
        if (level == null) {
            return;
        }
        BlockPos center = player.blockPosition();
        trial.anchor = center.getX() + "," + center.getY() + "," + center.getZ();
        for (int i = 0; i < count; i++) {
            BlockPos pos = randomSurfacePos(level, center, 8, 14, player.getRandom());
            ArmorStand stand = EntityType.ARMOR_STAND.create(level);
            if (stand == null) {
                continue;
            }
            stand.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0.0f, 0.0f);
            stand.setItemSlot(EquipmentSlot.HEAD, new ItemStack(NODE_WOOL[i % NODE_WOOL.length]));
            stand.setCustomName(Component.translatable("trial.aeonpaths.node_name", i + 1));
            stand.setCustomNameVisible(true);
            stand.setInvulnerable(true);
            tag(stand, player, "node");
            stand.getPersistentData().putInt("aeon_trial_node", i);
            level.addFreshEntity(stand);
        }
        player.sendSystemMessage(Component.translatable("message.aeonpaths.trial_nodes_spawned"));
    }

    private static java.util.Map<Integer, ArmorStand> findNodes(ServerPlayer player, TrialData trial) {
        java.util.Map<Integer, ArmorStand> result = new java.util.HashMap<>();
        BlockPos anchor = parseAnchor(trial.anchor);
        ServerLevel level = overworld(player);
        if (anchor == null || level == null) {
            return result;
        }
        String owner = player.getStringUUID();
        AABB box = new AABB(anchor).inflate(28, 12, 28);
        for (ArmorStand stand : level.getEntitiesOfClass(ArmorStand.class, box,
                e -> owner.equals(e.getPersistentData().getString(TAG_OWNER))
                        && "node".equals(e.getPersistentData().getString(TAG_ROLE)))) {
            result.put(stand.getPersistentData().getInt("aeon_trial_node"), stand);
        }
        return result;
    }

    private static void tickNodesFind(ServerPlayer player, TrialData trial, TrialDefinition def) {
        int total = def.step(trial.activeStep).param();
        int fullMask = (1 << total) - 1;
        int mask = trial.stepProgress;
        boolean changed = false;
        for (var entry : findNodes(player, trial).entrySet()) {
            int bit = 1 << entry.getKey();
            if ((mask & bit) == 0 && player.distanceToSqr(entry.getValue()) <= 6.25) {
                mask |= bit;
                changed = true;
                player.sendSystemMessage(Component.translatable(
                        "message.aeonpaths.trial_node_found", Integer.bitCount(mask), total));
            }
        }
        if (mask == fullMask) {
            completeStep(player, def);
            return;
        }
        if (changed) {
            trial.stepProgress = mask;
            PathService.sync(player);
        }
    }

    private static void setupSustain(ServerPlayer player, TrialData trial) {
        for (ArmorStand stand : findNodes(player, trial).values()) {
            stand.setGlowingTag(true);
        }
        trial.stepState = "detuned=-1;dt=0;next=6";
        trial.stepProgress = 0;
    }

    private static void resetNodes(ServerPlayer player, TrialData trial) {
        for (var entry : findNodes(player, trial).entrySet()) {
            entry.getValue().setGlowingTag(false);
            entry.getValue().setCustomName(
                    Component.translatable("trial.aeonpaths.node_name", entry.getKey() + 1));
        }
    }

    private static void tickNodesSustain(ServerPlayer player, TrialData trial, TrialDefinition def) {
        int detuned = stateInt(trial.stepState, "detuned", -1);
        int dt = stateInt(trial.stepState, "dt", 0);
        int next = stateInt(trial.stepState, "next", 6);
        if (detuned >= 0) {
            dt++;
            if (dt > 12) {
                failStep(player, Component.translatable(
                        "message.aeonpaths.trial_node_lost"));
                return;
            }
            trial.stepState = "detuned=" + detuned + ";dt=" + dt + ";next=" + next;
            return;
        }
        trial.stepProgress++;
        if (trial.stepProgress >= def.step(trial.activeStep).param()) {
            completeStep(player, def);
            return;
        }
        next--;
        if (next <= 0) {
            var nodes = findNodes(player, trial);
            if (!nodes.isEmpty()) {
                List<Integer> keys = new ArrayList<>(nodes.keySet());
                int idx = keys.get(player.getRandom().nextInt(keys.size()));
                ArmorStand stand = nodes.get(idx);
                stand.setGlowingTag(false);
                stand.setCustomName(Component.translatable("trial.aeonpaths.node_detuned", idx + 1));
                detuned = idx;
                dt = 0;
                next = 6 + player.getRandom().nextInt(5);
                player.sendSystemMessage(Component.translatable(
                        "message.aeonpaths.trial_node_detuned"));
            }
        }
        trial.stepState = "detuned=" + detuned + ";dt=" + dt + ";next=" + next;
    }

    // ---------- 事件钩子（由 PathEvents 调用，全部服务端判定） ----------

    /** 方块破坏：试炼结构类环节的判定。返回 true 表示拦截本次破坏。 */
    public static boolean onBlockBreak(ServerPlayer player, BlockPos pos, BlockState state) {
        TrialData trial = PathService.trial(player);
        if (!trial.hasActive()) {
            return false;
        }
        Optional<TrialDefinition> defOpt = currentDefinition(player);
        if (defOpt.isEmpty()) {
            return false;
        }
        TrialDefinition def = defOpt.get();
        TrialDefinition.TrialStep step = def.step(trial.activeStep);
        BlockPos anchor = parseAnchor(trial.anchor);
        if (anchor == null || pos.distSqr(anchor) > 256) {
            return false;
        }
        Block block = state.getBlock();
        boolean palette = block == Blocks.STONE_BRICKS || block == Blocks.CRACKED_STONE_BRICKS
                || block == Blocks.MOSSY_STONE_BRICKS || block == Blocks.CHISELED_STONE_BRICKS
                || block == Blocks.CRACKED_DEEPSLATE_BRICKS || block == Blocks.CRYING_OBSIDIAN;
        if (!palette) {
            return false;
        }
        switch (step.kind()) {
            case STRUCTURE_INSPECT -> {
                player.sendSystemMessage(Component.translatable(
                        "message.aeonpaths.trial_inspect_first"));
                return true;
            }
            case STRUCTURE_NODES -> {
                if (block == Blocks.CRACKED_STONE_BRICKS) {
                    trial.stepProgress++;
                    player.sendSystemMessage(Component.translatable(
                            "message.aeonpaths.trial_node_done", trial.stepProgress, step.param()));
                    if (trial.stepProgress >= step.param()) {
                        completeStep(player, def);
                    } else {
                        PathService.sync(player);
                    }
                    return false;
                }
                if (block == Blocks.CRYING_OBSIDIAN) {
                    player.sendSystemMessage(Component.translatable(
                            "message.aeonpaths.trial_core_locked"));
                    return true;
                }
                int mistakes = stateInt(trial.stepState, "m", 0) + 1;
                if (mistakes >= 3) {
                    failStep(player, Component.translatable(
                            "message.aeonpaths.trial_node_wrong_fail"));
                } else {
                    trial.stepState = "m=" + mistakes;
                    player.sendSystemMessage(Component.translatable(
                            "message.aeonpaths.trial_node_wrong", mistakes, 3));
                }
                return true;
            }
            case STRUCTURE_CORE, STRUCTURE_CORE_TIMED -> {
                if (block == Blocks.CRYING_OBSIDIAN) {
                    completeStep(player, def);
                    return false;
                }
                player.sendSystemMessage(Component.translatable(
                        "message.aeonpaths.trial_core_only"));
                return true;
            }
            case STRUCTURE_ORDER -> {
                List<Block> nodeTypes = nodeTypes(trial.activeStage);
                if (block == Blocks.CRYING_OBSIDIAN) {
                    player.sendSystemMessage(Component.translatable(
                            "message.aeonpaths.trial_core_locked"));
                    return true;
                }
                if (nodeTypes.contains(block)) {
                    String orderRaw = stateValue(trial.stepState, "order");
                    int next = stateInt(trial.stepState, "next", 0);
                    if (orderRaw == null) {
                        return true;
                    }
                    List<Integer> order = new ArrayList<>();
                    for (String part : orderRaw.split(",")) {
                        order.add(Integer.parseInt(part));
                    }
                    if (next < order.size() && nodeTypes.get(order.get(next)) == block) {
                        next++;
                        player.sendSystemMessage(Component.translatable(
                                "message.aeonpaths.trial_node_done", next, order.size()));
                        if (next >= order.size()) {
                            completeStep(player, def);
                        } else {
                            trial.stepState = withState(trial.stepState, "next",
                                    String.valueOf(next));
                            PathService.sync(player);
                        }
                        return false;
                    }
                    failStep(player, Component.translatable(
                            "message.aeonpaths.trial_order_wrong"));
                    return true;
                }
                int mistakes = stateInt(trial.stepState, "m", 0) + 1;
                if (mistakes >= 3) {
                    failStep(player, Component.translatable(
                            "message.aeonpaths.trial_node_wrong_fail"));
                } else {
                    trial.stepState = withState(trial.stepState, "m", String.valueOf(mistakes));
                    player.sendSystemMessage(Component.translatable(
                            "message.aeonpaths.trial_node_wrong", mistakes, 3));
                }
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    /** 方块右键：结构观察、装置观察/数据采集。 */
    public static void onBlockInteract(ServerPlayer player, BlockPos pos, BlockState state) {
        TrialData trial = PathService.trial(player);
        if (!trial.hasActive() || !trial.stepState.equals("active")) {
            return;
        }
        Optional<TrialDefinition> defOpt = currentDefinition(player);
        if (defOpt.isEmpty()) {
            return;
        }
        TrialDefinition def = defOpt.get();
        TrialDefinition.TrialStep step = def.step(trial.activeStep);
        switch (step.kind()) {
            case STRUCTURE_INSPECT -> {
                BlockPos anchor = parseAnchor(trial.anchor);
                if (state.is(Blocks.CRYING_OBSIDIAN) && anchor != null
                        && pos.distSqr(anchor) <= 256) {
                    player.sendSystemMessage(Component.translatable(
                            "message.aeonpaths.trial_inspect_done"));
                    completeStep(player, def);
                }
            }
            case DEVICE_INSPECT -> {
                if (isDeviceBlockPos(trial, pos)) {
                    player.sendSystemMessage(Component.translatable(
                            "message.aeonpaths.trial_device_observed"));
                    completeStep(player, def);
                }
            }
            case DEVICE_DATA -> {
                if (state.is(Blocks.LEVER) && isDeviceBlockPos(trial, pos)) {
                    String seen = stateValue(trial.stepState, "seen");
                    List<String> entries = new ArrayList<>();
                    if (seen != null && !seen.isEmpty()) {
                        entries.addAll(List.of(seen.split("\\|")));
                    }
                    String key = pos.getX() + "," + pos.getY() + "," + pos.getZ();
                    if (!entries.contains(key)) {
                        entries.add(key);
                        trial.stepState = withState(trial.stepState, "seen",
                                String.join("|", entries));
                        int total = deviceLayout(trial).size() / 2;
                        player.sendSystemMessage(Component.translatable(
                                "message.aeonpaths.trial_data_seen", entries.size(), total));
                        if (entries.size() >= total) {
                            completeStep(player, def);
                        } else {
                            PathService.sync(player);
                        }
                    }
                }
            }
            default -> {
            }
        }
    }

    /** 实体右键：同谐节点连接/重新共鸣。 */
    public static void onEntityInteract(ServerPlayer player, Entity target) {
        if (!player.getStringUUID().equals(target.getPersistentData().getString(TAG_OWNER))
                || !"node".equals(target.getPersistentData().getString(TAG_ROLE))) {
            return;
        }
        TrialData trial = PathService.trial(player);
        if (!trial.hasActive()) {
            return;
        }
        Optional<TrialDefinition> defOpt = currentDefinition(player);
        if (defOpt.isEmpty()) {
            return;
        }
        TrialDefinition def = defOpt.get();
        int idx = target.getPersistentData().getInt("aeon_trial_node");
        switch (def.step(trial.activeStep).kind()) {
            case NODES_LINK -> {
                int total = def.step(trial.activeStep).param();
                int bit = 1 << idx;
                if ((trial.stepProgress & bit) == 0) {
                    trial.stepProgress |= bit;
                    target.setGlowingTag(true);
                    player.sendSystemMessage(Component.translatable(
                            "message.aeonpaths.trial_node_linked",
                            Integer.bitCount(trial.stepProgress), total));
                    if (trial.stepProgress == (1 << total) - 1) {
                        completeStep(player, def);
                    } else {
                        PathService.sync(player);
                    }
                }
            }
            case NODES_RACE -> {
                int total = stateInt(trial.stepState, "total", 0);
                int bit = 1 << idx;
                if (total > 0 && (trial.stepProgress & bit) == 0) {
                    trial.stepProgress |= bit;
                    target.setGlowingTag(true);
                    player.sendSystemMessage(Component.translatable(
                            "message.aeonpaths.trial_node_linked",
                            Integer.bitCount(trial.stepProgress), total));
                    if (trial.stepProgress == (1 << total) - 1) {
                        completeStep(player, def);
                    } else {
                        PathService.sync(player);
                    }
                }
            }
            case NODES_ORDER -> {
                String orderRaw = stateValue(trial.stepState, "order");
                int next = stateInt(trial.stepState, "next", 0);
                if (orderRaw == null) {
                    return;
                }
                List<Integer> order = new ArrayList<>();
                for (String part : orderRaw.split(",")) {
                    order.add(Integer.parseInt(part));
                }
                if (next < order.size() && order.get(next) == idx) {
                    target.setGlowingTag(true);
                    next++;
                    if (next >= order.size()) {
                        completeStep(player, def);
                    } else {
                        trial.stepState = withState(trial.stepState, "next",
                                String.valueOf(next));
                        glowNodeTarget(player, trial, order.get(next));
                        player.sendSystemMessage(Component.translatable(
                                "message.aeonpaths.trial_next_node", order.get(next) + 1));
                        PathService.sync(player);
                    }
                } else {
                    player.sendSystemMessage(Component.translatable(
                            "message.aeonpaths.trial_node_wrong_order"));
                }
            }
            case NODES_SUSTAIN -> {
                if (stateInt(trial.stepState, "detuned", -1) == idx
                        && target instanceof ArmorStand stand) {
                    stand.setGlowingTag(true);
                    stand.setCustomName(Component.translatable(
                            "trial.aeonpaths.node_name", idx + 1));
                    trial.stepState = withState(trial.stepState, "detuned", "-1");
                    trial.stepState = withState(trial.stepState, "dt", "0");
                    player.sendSystemMessage(Component.translatable(
                            "message.aeonpaths.trial_node_retuned"));
                }
            }
            default -> {
            }
        }
    }

    /** 物品使用（右键手持）：记忆残片拼合。 */
    public static void onUseItem(ServerPlayer player, ItemStack stack) {
        TrialData trial = PathService.trial(player);
        if (!trial.hasActive()) {
            return;
        }
        Optional<TrialDefinition> defOpt = currentDefinition(player);
        if (defOpt.isEmpty()
                || defOpt.get().step(trial.activeStep).kind()
                        != TrialDefinition.TrialStepKind.ASSEMBLE) {
            return;
        }
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (!tag.contains("aeon_fragment")) {
            return;
        }
        int idx = tag.getInt("aeon_fragment");
        String orderRaw = stateValue(trial.stepState, "order");
        int next = stateInt(trial.stepState, "next", 0);
        if (orderRaw == null) {
            return;
        }
        List<Integer> order = new ArrayList<>();
        for (String part : orderRaw.split(",")) {
            order.add(Integer.parseInt(part));
        }
        if (next < order.size() && order.get(next) == idx) {
            next++;
            if (next >= order.size()) {
                completeStep(player, defOpt.get());
            } else {
                trial.stepState = withState(trial.stepState, "next", String.valueOf(next));
                player.sendSystemMessage(Component.translatable(
                        "message.aeonpaths.trial_fragment_right", next, 3));
                PathService.sync(player);
            }
        } else {
            player.sendSystemMessage(Component.translatable(
                    "message.aeonpaths.trial_fragment_wrong", order.indexOf(idx) + 1));
        }
    }

    /** 拾取物品：线索/残片/存在证明。 */
    public static void onPickup(ServerPlayer player, ItemEntity itemEntity) {
        if (!player.getStringUUID().equals(itemEntity.getPersistentData().getString(TAG_OWNER))) {
            return;
        }
        TrialData trial = PathService.trial(player);
        if (!trial.hasActive()) {
            return;
        }
        Optional<TrialDefinition> defOpt = currentDefinition(player);
        if (defOpt.isEmpty()) {
            return;
        }
        TrialDefinition def = defOpt.get();
        TrialDefinition.TrialStep step = def.step(trial.activeStep);
        String role = itemEntity.getPersistentData().getString(TAG_ROLE);
        switch (step.kind()) {
            case TRACK -> {
                if (!role.equals("clue")) {
                    return;
                }
                trial.stepProgress++;
                if (trial.stepProgress >= step.param()) {
                    completeStep(player, def);
                } else {
                    player.sendSystemMessage(Component.translatable(
                            "message.aeonpaths.trial_clue_found", trial.stepProgress, step.param()));
                    spawnClue(player, trial, def);
                    PathService.sync(player);
                }
            }
            case FRAGMENTS -> {
                if (!role.equals("clue")) {
                    return;
                }
                trial.stepProgress++;
                if (trial.stepProgress >= step.param()) {
                    completeStep(player, def);
                } else {
                    player.sendSystemMessage(Component.translatable(
                            "message.aeonpaths.trial_fragment_found", trial.stepProgress, step.param()));
                    spawnFragment(player, trial, def);
                    PathService.sync(player);
                }
            }
            case RETRIEVE -> {
                if (role.equals("proof")) {
                    trial.stepState = "carried";
                    player.sendSystemMessage(Component.translatable(
                            "message.aeonpaths.trial_proof_carried"));
                    PathService.sync(player);
                }
            }
            default -> {
            }
        }
    }

    /** 击杀判定：试炼猎物；生态危机/抉择硬仗的害虫计数。 */
    public static void onEntityKilled(ServerPlayer player, LivingEntity entity) {
        if (!player.getStringUUID().equals(entity.getPersistentData().getString(TAG_OWNER))) {
            return;
        }
        String role = entity.getPersistentData().getString(TAG_ROLE);
        TrialData trial = PathService.trial(player);
        if (!trial.hasActive()) {
            return;
        }
        currentDefinition(player).ifPresent(def -> {
            TrialDefinition.TrialStepKind kind = def.step(trial.activeStep).kind();
            if (role.equals("prey") && kind == TrialDefinition.TrialStepKind.HUNT_TARGET) {
                completeStep(player, def);
                return;
            }
            if (role.equals("pest") && (kind == TrialDefinition.TrialStepKind.CRISIS
                    || (kind == TrialDefinition.TrialStepKind.CHOICE
                            && trial.stepState.startsWith("branch=hard")))) {
                int total = stateInt(trial.stepState, "n", 4);
                trial.stepProgress++;
                player.sendSystemMessage(Component.translatable(
                        "message.aeonpaths.trial_pest_down", trial.stepProgress, total));
                if (trial.stepProgress >= total) {
                    completeStep(player, def);
                } else {
                    PathService.sync(player);
                }
            }
        });
    }

    /** 受伤判定：猎物受惊加速（逃逸反制）；真假猎物的识别判定。 */
    public static void onEntityDamaged(ServerPlayer attacker, LivingEntity entity) {
        String role = entity.getPersistentData().getString(TAG_ROLE);
        if (role.equals("prey")) {
            if (!entity.hasEffect(net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED)) {
                entity.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                        net.minecraft.world.effect.MobEffects.MOVEMENT_SPEED, 200, 1, false, false));
            }
            return;
        }
        if (attacker == null
                || !attacker.getStringUUID().equals(entity.getPersistentData().getString(TAG_OWNER))) {
            return;
        }
        TrialData trial = PathService.trial(attacker);
        if (!trial.hasActive()) {
            return;
        }
        currentDefinition(attacker).ifPresent(def -> {
            if (def.step(trial.activeStep).kind() != TrialDefinition.TrialStepKind.DECOYS) {
                return;
            }
            if (role.equals("realprey")) {
                attacker.sendSystemMessage(Component.translatable(
                        "message.aeonpaths.trial_decoy_found"));
                cleanupTrialEntities(attacker);
                completeStep(attacker, def);
            } else if (role.equals("decoy")) {
                ServerLevel level = overworld(attacker);
                if (level != null) {
                    BlockPos pos = randomSurfacePos(level, attacker.blockPosition(),
                            10, 16, attacker.getRandom());
                    entity.teleportTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
                }
                attacker.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                        net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN, 60, 0, false, false));
                attacker.sendSystemMessage(Component.translatable(
                        "message.aeonpaths.trial_decoy_wrong"));
            }
        });
    }

    /** 跳跃判定：欢愉「不许跳跃」规则；虚无脆弱证明携带中跳跃。 */
    public static void onJump(ServerPlayer player) {
        TrialData trial = PathService.trial(player);
        if (!trial.hasActive()) {
            return;
        }
        currentDefinition(player).ifPresent(def -> {
            TrialDefinition.TrialStepKind kind = def.step(trial.activeStep).kind();
            if ((kind == TrialDefinition.TrialStepKind.RULE_RUN
                    || kind == TrialDefinition.TrialStepKind.RULE_RUN2
                    || kind == TrialDefinition.TrialStepKind.RULE_SHIFT
                    || kind == TrialDefinition.TrialStepKind.RULE_RUN3
                    || kind == TrialDefinition.TrialStepKind.RULE_SHIFT3)
                    && ruleSpecs(trial).stream().anyMatch(s -> specName(s).equals("no_jump"))) {
                failStep(player, Component.translatable(
                        "message.aeonpaths.trial_rule_broken_jump"));
            } else if (kind == TrialDefinition.TrialStepKind.RETRIEVE_FRAGILE
                    && trial.stepState.equals("carried")) {
                failStep(player, Component.translatable(
                        "message.aeonpaths.trial_fragile_jump"));
            }
        });
    }

    /** 死亡判定：携带存在证明时死亡 = 本环节失败（修改书虚无 II 环节 3）。 */
    public static void onPlayerDeath(ServerPlayer player) {
        TrialData trial = PathService.trial(player);
        if (!trial.hasActive()) {
            return;
        }
        currentDefinition(player).ifPresent(def -> {
            if (def.step(trial.activeStep).kind() == TrialDefinition.TrialStepKind.RETRIEVE
                    && trial.stepState.equals("carried")) {
                failStep(player, Component.translatable(
                        "message.aeonpaths.trial_proof_lost"));
            }
        });
    }

    // ---------- 第 3 批：阶段 III 机制 ----------

    /** 节点类型表（按阶段）：III 三种，IV 四种。 */
    private static List<Block> nodeTypes(int stage) {
        if (stage >= 4) {
            return List.of(Blocks.CRACKED_STONE_BRICKS, Blocks.MOSSY_STONE_BRICKS,
                    Blocks.CHISELED_STONE_BRICKS, Blocks.CRACKED_DEEPSLATE_BRICKS);
        }
        return List.of(Blocks.CRACKED_STONE_BRICKS, Blocks.MOSSY_STONE_BRICKS,
                Blocks.CHISELED_STONE_BRICKS);
    }

    /** 连锁顺序：随机生成节点破坏顺序并明示给玩家。 */
    private static void setupOrder(ServerPlayer player, TrialData trial) {
        List<Block> nodeTypes = nodeTypes(trial.activeStage);
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < nodeTypes.size(); i++) {
            order.add(i);
        }
        for (int i = order.size() - 1; i > 0; i--) {
            int j = player.getRandom().nextInt(i + 1);
            int tmp = order.get(i);
            order.set(i, order.get(j));
            order.set(j, tmp);
        }
        StringBuilder raw = new StringBuilder();
        for (int i = 0; i < order.size(); i++) {
            if (i > 0) {
                raw.append(',');
            }
            raw.append(order.get(i));
        }
        trial.stepState = "order=" + raw + ";next=0";
        if (order.size() >= 4) {
            player.sendSystemMessage(Component.translatable("message.aeonpaths.trial_order_seq4",
                    nodeTypes.get(order.get(0)).getName(),
                    nodeTypes.get(order.get(1)).getName(),
                    nodeTypes.get(order.get(2)).getName(),
                    nodeTypes.get(order.get(3)).getName()));
        } else {
            player.sendSystemMessage(Component.translatable("message.aeonpaths.trial_order_seq",
                    nodeTypes.get(order.get(0)).getName(),
                    nodeTypes.get(order.get(1)).getName(),
                    nodeTypes.get(order.get(2)).getName()));
        }
    }

    /** 限时核心：超时不失败，核心「重新封闭」、计时重来（修改书毁灭 III 环节 3）。 */
    private static void tickCoreTimed(ServerPlayer player, TrialData trial, int seconds) {
        int t = stateInt(trial.stepState, "t", seconds) - 1;
        if (t <= 0) {
            trial.stepState = "t=" + seconds;
            player.sendSystemMessage(Component.translatable(
                    "message.aeonpaths.trial_core_resealed", seconds));
        } else {
            trial.stepState = "t=" + t;
            if (t <= 10 || t % 15 == 0) {
                player.displayClientMessage(Component.translatable(
                        "message.aeonpaths.trial_core_time", t), true);
            }
        }
    }

    private static void spawnPests(ServerPlayer player, TrialData trial,
                                   TrialDefinition def, int count) {
        ServerLevel level = overworld(player);
        if (level == null) {
            return;
        }
        BlockPos center = parseAnchor(trial.anchor);
        if (center == null) {
            center = player.blockPosition();
        }
        for (int i = 0; i < count; i++) {
            BlockPos pos = randomSurfacePos(level, center, 2, 6, player.getRandom());
            net.minecraft.world.entity.monster.Silverfish pest =
                    EntityType.SILVERFISH.create(level);
            if (pest == null) {
                continue;
            }
            pest.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0.0f, 0.0f);
            pest.setCustomName(Component.translatable(
                    "trial.aeonpaths." + def.id() + ".pest"));
            pest.setPersistenceRequired();
            tag(pest, player, "pest");
            level.addFreshEntity(pest);
        }
    }

    private static void startCrisis(ServerPlayer player, TrialData trial,
                                    TrialDefinition def, int count) {
        int seconds = def.stage() >= 4 ? 60 : 90;
        spawnPests(player, trial, def, count);
        trial.stepState = "active;n=" + count + ";t=" + seconds;
        trial.stepProgress = 0;
        player.sendSystemMessage(Component.translatable(
                "message.aeonpaths.trial_crisis_started", count, seconds));
    }

    private static void tickCrisis(ServerPlayer player, TrialData trial, TrialDefinition def) {
        if (!trial.stepState.startsWith("active")) {
            return;
        }
        int t = stateInt(trial.stepState, "t", 90) - 1;
        if (t <= 0) {
            failStep(player, Component.translatable("message.aeonpaths.trial_crisis_timeout"));
            return;
        }
        trial.stepState = withState(trial.stepState, "t", String.valueOf(t));
        if (t % 15 == 0 || t <= 10) {
            player.displayClientMessage(Component.translatable(
                    "message.aeonpaths.trial_crisis_time", t), true);
        }
    }

    /** 共生抉择：记录选择（档案事件），甲=稳妥收尾，乙=迎战硬仗后收尾。 */
    private static void resolveChoice(ServerPlayer player, TrialData trial,
                                      TrialDefinition def, boolean choiceA) {
        com.aeonpaths.service.EventService.recordEvent(player,
                "trial_choice:" + def.id() + ":" + (choiceA ? "a" : "b"));
        player.sendSystemMessage(Component.translatable("message.aeonpaths.trial_choice_made",
                Component.translatable("trial_choice.aeonpaths." + def.id()
                        + (choiceA ? ".a" : ".b"))));
        if (choiceA) {
            completeStep(player, def);
            return;
        }
        spawnPests(player, trial, def, 6);
        trial.stepState = "branch=hard;n=6;t=60";
        trial.stepProgress = 0;
        player.sendSystemMessage(Component.translatable(
                "message.aeonpaths.trial_choice_hard", 6, 60));
        PathService.sync(player);
    }

    private static void tickChoice(ServerPlayer player, TrialData trial, TrialDefinition def) {
        if (!trial.stepState.startsWith("branch=hard")) {
            return;
        }
        int t = stateInt(trial.stepState, "t", 60) - 1;
        if (t <= 0) {
            failStep(player, Component.translatable("message.aeonpaths.trial_crisis_timeout"));
            return;
        }
        trial.stepState = withState(trial.stepState, "t", String.valueOf(t));
        if (t % 15 == 0 || t <= 10) {
            player.displayClientMessage(Component.translatable(
                    "message.aeonpaths.trial_crisis_time", t), true);
        }
    }

    private static void spawnDecoys(ServerPlayer player, TrialData trial,
                                    TrialDefinition def, int count) {
        ServerLevel level = overworld(player);
        if (level == null) {
            return;
        }
        for (int i = 0; i < count; i++) {
            BlockPos pos = randomSurfacePos(level, player.blockPosition(), 10, 18,
                    player.getRandom());
            Fox fox = EntityType.FOX.create(level);
            if (fox == null) {
                continue;
            }
            fox.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0.0f, 0.0f);
            fox.setCustomName(Component.translatable(
                    "trial.aeonpaths." + def.id() + ".beast"));
            fox.setCustomNameVisible(true);
            fox.setPersistenceRequired();
            tag(fox, player, i == 0 ? "realprey" : "decoy");
            level.addFreshEntity(fox);
        }
        trial.stepState = "active";
        player.sendSystemMessage(Component.translatable("message.aeonpaths.trial_decoys_spawned"));
    }

    /** 气味辨认：靠近时按最近一只试炼兽的真假给出动作栏提示。 */
    private static void tickDecoys(ServerPlayer player, TrialData trial) {
        if (player.level().getGameTime() % 40 != 0) {
            return;
        }
        ServerLevel level = overworld(player);
        if (level == null) {
            return;
        }
        String owner = player.getStringUUID();
        AABB box = new AABB(player.blockPosition()).inflate(5, 3, 5);
        Fox nearest = null;
        double best = Double.MAX_VALUE;
        for (Fox fox : level.getEntitiesOfClass(Fox.class, box,
                e -> owner.equals(e.getPersistentData().getString(TAG_OWNER)))) {
            double d = player.distanceToSqr(fox);
            if (d < best) {
                best = d;
                nearest = fox;
            }
        }
        if (nearest != null) {
            boolean real = "realprey".equals(nearest.getPersistentData().getString(TAG_ROLE));
            player.displayClientMessage(Component.translatable(real
                    ? "message.aeonpaths.trial_scent_true"
                    : "message.aeonpaths.trial_scent_false"), true);
        }
    }

    private static void spawnFalseMarks(ServerPlayer player, TrialData trial,
                                        TrialDefinition def, int count) {
        ServerLevel level = overworld(player);
        if (level == null) {
            return;
        }
        BlockPos start = player.blockPosition();
        trial.anchor = start.getX() + "," + start.getY() + "," + start.getZ();
        for (int i = 0; i < count; i++) {
            BlockPos pos = randomSurfacePos(level, start, 18, 30, player.getRandom());
            spawnGoalStand(level, pos,
                    Component.translatable("trial.aeonpaths." + def.id() + ".mark"),
                    player, i == 0 ? "goal" : "fakemark");
        }
        trial.stepState = "active";
        player.sendSystemMessage(Component.translatable(
                "message.aeonpaths.trial_marks_spawned", count));
    }

    private static void tickFalseMarks(ServerPlayer player, TrialData trial, TrialDefinition def) {
        player.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                net.minecraft.world.effect.MobEffects.DARKNESS, 80, 0, false, false));
        ServerLevel level = overworld(player);
        if (level == null) {
            return;
        }
        String owner = player.getStringUUID();
        AABB box = new AABB(player.blockPosition()).inflate(4, 3, 4);
        for (ArmorStand stand : level.getEntitiesOfClass(ArmorStand.class, box,
                e -> owner.equals(e.getPersistentData().getString(TAG_OWNER)))) {
            String role = stand.getPersistentData().getString(TAG_ROLE);
            if (role.equals("goal")) {
                completeStep(player, def);
                return;
            }
            if (role.equals("fakemark")) {
                BlockPos anchor = parseAnchor(trial.anchor);
                if (anchor != null) {
                    player.teleportTo(level, anchor.getX() + 0.5, anchor.getY(),
                            anchor.getZ() + 0.5, player.getYRot(), player.getXRot());
                }
                player.sendSystemMessage(Component.translatable(
                        "message.aeonpaths.trial_false_mark"));
                return;
            }
        }
    }

    /** 回响回应：抵达后演出并等待玩家在档案中作出回应。 */
    private static void tickReenactAnswer(ServerPlayer player, TrialData trial,
                                          TrialDefinition def) {
        if (trial.stepState.equals("awaiting_answer")) {
            return;
        }
        Entity target = findTrialEntity(player, trial.targetUuid);
        if (target != null && player.distanceToSqr(target) <= 12.25) {
            target.discard();
            playEchoFanfare(player, def);
            trial.stepState = "awaiting_answer";
            player.sendSystemMessage(Component.translatable(
                    "message.aeonpaths.trial_answer_prompt"));
            PathService.sync(player);
        }
    }

    private static void setupNodeOrder(ServerPlayer player, TrialData trial) {
        var nodes = findNodes(player, trial);
        List<Integer> order = new ArrayList<>(nodes.keySet());
        order.sort(Integer::compareTo);
        for (int i = order.size() - 1; i > 0; i--) {
            int j = player.getRandom().nextInt(i + 1);
            int tmp = order.get(i);
            order.set(i, order.get(j));
            order.set(j, tmp);
        }
        if (order.isEmpty()) {
            return;
        }
        StringBuilder raw = new StringBuilder();
        for (int i = 0; i < order.size(); i++) {
            if (i > 0) {
                raw.append(',');
            }
            raw.append(order.get(i));
        }
        trial.stepState = "order=" + raw + ";next=0";
        glowNodeTarget(player, trial, order.get(0));
        player.sendSystemMessage(Component.translatable(
                "message.aeonpaths.trial_next_node", order.get(0) + 1));
    }

    private static void glowNodeTarget(ServerPlayer player, TrialData trial, int idx) {
        ArmorStand stand = findNodes(player, trial).get(idx);
        if (stand != null) {
            stand.setGlowingTag(true);
        }
    }

    // ---------- 第 4 批：试炼维度与竞技场 ----------

    private static int arenaSlot(ServerPlayer player) {
        return Math.floorMod(player.getUUID().hashCode(), 64);
    }

    private static BlockPos arenaCenter(ServerPlayer player) {
        return new BlockPos(arenaSlot(player) * ARENA_SPACING + ARENA_SPACING / 2,
                ARENA_Y, 0);
    }

    /** 搭建（或复用）该玩家的竞技场平台：61x61 石砖台，中心点在 ARENA_Y-1 层。 */
    private static void buildArena(ServerLevel dim, BlockPos center) {
        if (dim.getBlockState(center.below()).is(Blocks.STONE_BRICKS)) {
            return; // 已建好
        }
        for (int dx = -ARENA_RADIUS; dx <= ARENA_RADIUS; dx++) {
            for (int dz = -ARENA_RADIUS; dz <= ARENA_RADIUS; dz++) {
                dim.setBlock(new BlockPos(center.getX() + dx, ARENA_Y - 1, center.getZ() + dz),
                        Blocks.STONE_BRICKS.defaultBlockState(), 2);
            }
        }
    }

    /**
     * 进入试炼空间：首次进入前把返回点（维度+坐标+朝向）存进玩家持久数据；
     * 锚点设为竞技场中心。维度资源缺失时返回 false 并保持原地（降级，不崩溃）。
     */
    private static boolean enterArena(ServerPlayer player, TrialData trial) {
        ServerLevel dim = player.getServer().getLevel(TRIAL_DIMENSION);
        if (dim == null) {
            com.aeonpaths.AeonPaths.LOGGER.warn("Trial dimension aeonpaths:trial missing!");
            return false;
        }
        saveReturnPoint(player);
        BlockPos center = arenaCenter(player);
        buildArena(dim, center);
        trial.anchor = center.getX() + "," + center.getY() + "," + center.getZ();
        player.teleportTo(dim, center.getX() + 0.5, ARENA_Y, center.getZ() + 0.5,
                player.getYRot(), player.getXRot());
        player.sendSystemMessage(Component.translatable("message.aeonpaths.trial_arena_entered"));
        return true;
    }

    /** 离开试炼空间：回到进入前记录的返回点；无记录则回主世界出生点。不在维度内时无操作。 */
    private static void exitArena(ServerPlayer player) {
        if (!player.serverLevel().dimension().equals(TRIAL_DIMENSION)) {
            return;
        }
        net.minecraft.nbt.CompoundTag tag = player.getPersistentData();
        String raw = tag.getString("aeon_trial_return");
        tag.remove("aeon_trial_return");
        ServerLevel target = null;
        double x = 0;
        double y = 65;
        double z = 0;
        float yaw = 0;
        float pitch = 0;
        if (raw != null && !raw.isEmpty()) {
            try {
                String[] parts = raw.split(";");
                target = player.getServer().getLevel(net.minecraft.resources.ResourceKey.create(
                        net.minecraft.core.registries.Registries.DIMENSION,
                        ResourceLocation.parse(parts[0])));
                x = Double.parseDouble(parts[1]);
                y = Double.parseDouble(parts[2]);
                z = Double.parseDouble(parts[3]);
                yaw = Float.parseFloat(parts[4]);
                pitch = Float.parseFloat(parts[5]);
            } catch (RuntimeException ignored) {
                target = null;
            }
        }
        if (target == null) {
            target = player.getServer().getLevel(Level.OVERWORLD);
            if (target == null) {
                return;
            }
            BlockPos spawn = target.getSharedSpawnPos();
            x = spawn.getX() + 0.5;
            y = spawn.getY();
            z = spawn.getZ() + 0.5;
        }
        player.teleportTo(target, x, y, z, yaw, pitch);
    }

    /** 记录返回点（维度+坐标+朝向）到玩家持久数据，只记第一次（嵌套进入不覆盖）。 */
    private static void saveReturnPoint(ServerPlayer player) {
        net.minecraft.nbt.CompoundTag tag = player.getPersistentData();
        if (!tag.contains("aeon_trial_return")) {
            tag.putString("aeon_trial_return",
                    player.serverLevel().dimension().location() + ";"
                            + player.getX() + ";" + player.getY() + ";" + player.getZ()
                            + ";" + player.getYRot() + ";" + player.getXRot());
        }
    }

    // ---------- 第 6 批：队伍影子试炼 ----------

    private static final double PARTY_RANGE_SQR = 96.0 * 96.0;

    /** 是否处于「影子试炼」（队员跟随队长的试炼，自己不驱动任何环节）。 */
    static boolean isShadowTrial(ServerPlayer player, TrialData trial) {
        if (trial.partyId == null || trial.partyId.isEmpty()) {
            return false;
        }
        if (PartyService.members(trial.partyId) == null) {
            return false;
        }
        return !PartyService.isLeader(player.getUUID());
    }

    /** 队长开试炼后，为符合条件的队员建立影子试炼（同命途、同阶段、未完成、无进行中试炼）。 */
    private static void startShadows(ServerPlayer leader, TrialDefinition def) {
        TrialData leaderTrial = PathService.trial(leader);
        java.util.Set<UUID> members = PartyService.members(leaderTrial.partyId);
        if (members == null) {
            return;
        }
        for (UUID memberId : members) {
            if (memberId.equals(leader.getUUID())) {
                continue;
            }
            ServerPlayer member = leader.getServer().getPlayerList().getPlayer(memberId);
            if (member == null) {
                continue;
            }
            TrialData mt = PathService.trial(member);
            boolean eligible = !mt.hasActive()
                    && PathService.data(member).currentPathId.equals(leaderTrial.runPathId)
                    && PathService.quest(member).attainedStage + 1 == leaderTrial.activeStage
                    && !mt.isTrialDone(leaderTrial.activeStage);
            if (!eligible) {
                member.sendSystemMessage(Component.translatable(
                        "message.aeonpaths.trial_party_ineligible",
                        Component.translatable(def.nameKey())));
                continue;
            }
            mt.runPathId = leaderTrial.runPathId;
            mt.activeStage = leaderTrial.activeStage;
            mt.activeStep = 0;
            mt.stepProgress = 0;
            mt.personalMask = 0;
            mt.completedMask = 0;
            mt.stepState = "shadow";
            mt.partyId = leaderTrial.partyId;
            mt.trialVersion = def.version();
            mt.startedAt = System.currentTimeMillis();
            mt.updatedAt = mt.startedAt;
            mt.anchor = leaderTrial.anchor;
            if (leaderTrial.activeStage >= 4) {
                enterArenaGuest(member, leaderTrial);
            }
            member.sendSystemMessage(Component.translatable(
                    "message.aeonpaths.trial_party_joined",
                    Component.translatable(def.nameKey())));
            PathService.sync(member);
        }
    }

    /** 队员进入队长的竞技场（共用队长平台）。 */
    private static void enterArenaGuest(ServerPlayer member, TrialData leaderTrial) {
        ServerLevel dim = member.getServer().getLevel(TRIAL_DIMENSION);
        BlockPos anchor = parseAnchor(leaderTrial.anchor);
        if (dim == null || anchor == null) {
            return;
        }
        saveReturnPoint(member);
        member.teleportTo(dim, anchor.getX() + 0.5, ARENA_Y, anchor.getZ() + 0.5,
                member.getYRot(), member.getXRot());
    }

    /** 队长完成一个环节后，把在场（同维度 96 格内）且同步的队员推进同一环节，并记参与位。 */
    private static void propagateStep(ServerPlayer leader, TrialDefinition def) {
        TrialData leaderTrial = PathService.trial(leader);
        if (leaderTrial.partyId.isEmpty()) {
            return;
        }
        java.util.Set<UUID> members = PartyService.members(leaderTrial.partyId);
        if (members == null) {
            return;
        }
        int finishedStep = leaderTrial.activeStep - 1;
        if (finishedStep < 0) {
            return;
        }
        for (UUID memberId : members) {
            if (memberId.equals(leader.getUUID())) {
                continue;
            }
            ServerPlayer member = leader.getServer().getPlayerList().getPlayer(memberId);
            if (member == null) {
                continue;
            }
            TrialData mt = PathService.trial(member);
            if (!mt.hasActive() || !leaderTrial.partyId.equals(mt.partyId)
                    || mt.activeStep != finishedStep) {
                continue;
            }
            if (member.serverLevel() == leader.serverLevel()
                    && member.distanceToSqr(leader) <= PARTY_RANGE_SQR) {
                mt.personalMask |= (1 << finishedStep);
                mt.activeStep = leaderTrial.activeStep;
                mt.stepState = "shadow";
                member.sendSystemMessage(Component.translatable(
                        "message.aeonpaths.trial_party_step",
                        Component.translatable(def.stepNameKey(finishedStep))));
            } else {
                member.sendSystemMessage(Component.translatable(
                        "message.aeonpaths.trial_party_missed",
                        Component.translatable(def.stepNameKey(finishedStep))));
            }
            PathService.sync(member);
        }
    }

    /**
     * 队长整场完成后结算队员：全程参与（personalMask 满位）才记完成并发奖——防蹭的核心判定。
     * 在队长 clearActive 之前调用。
     */
    private static void propagateCompletion(ServerPlayer leader, TrialDefinition def, int stage) {
        TrialData leaderTrial = PathService.trial(leader);
        if (leaderTrial.partyId.isEmpty()) {
            return;
        }
        java.util.Set<UUID> members = PartyService.members(leaderTrial.partyId);
        if (members == null) {
            return;
        }
        int lastStep = def.stepCount() - 1;
        int fullMask = (1 << def.stepCount()) - 1;
        for (UUID memberId : members) {
            if (memberId.equals(leader.getUUID())) {
                continue;
            }
            ServerPlayer member = leader.getServer().getPlayerList().getPlayer(memberId);
            if (member == null) {
                continue;
            }
            TrialData mt = PathService.trial(member);
            if (!mt.hasActive() || !leaderTrial.partyId.equals(mt.partyId)) {
                continue;
            }
            if (mt.activeStep == lastStep
                    && member.serverLevel() == leader.serverLevel()
                    && member.distanceToSqr(leader) <= PARTY_RANGE_SQR) {
                mt.personalMask |= (1 << lastStep);
            }
            boolean full = mt.personalMask == fullMask;
            if (full) {
                mt.markTrialDone(stage);
                mt.recordHistory(leaderTrial.runPathId, stage,
                        String.valueOf(def.version()), "party", System.currentTimeMillis());
            }
            mt.clearActive();
            exitArena(member);
            if (full) {
                member.sendSystemMessage(Component.translatable(
                        "message.aeonpaths.trial_party_credit",
                        Component.translatable(def.nameKey())));
                int reward = AeonConfig.TRIAL_COMPLETION_RESONANCE.get();
                if (reward > 0) {
                    PathService.addResonance(member, reward);
                }
            } else {
                member.sendSystemMessage(Component.translatable(
                        "message.aeonpaths.trial_party_no_credit",
                        Component.translatable(def.nameKey())));
            }
            PathService.sync(member);
        }
    }

    /** 队长试炼终止（放弃/重置/转锚）时清除全部队员影子。 */
    private static void clearShadows(ServerPlayer leader, String partyId) {
        java.util.Set<UUID> members = PartyService.members(partyId);
        if (members == null) {
            return;
        }
        for (UUID memberId : new ArrayList<>(members)) {
            if (memberId.equals(leader.getUUID())) {
                continue;
            }
            ServerPlayer member = leader.getServer().getPlayerList().getPlayer(memberId);
            if (member != null) {
                clearShadowSelf(member, true);
            }
        }
    }

    /** 队长整场重开（检查点关闭时的 failStep）时，队员影子同步归零。 */
    private static void resetShadows(ServerPlayer leader) {
        TrialData leaderTrial = PathService.trial(leader);
        if (leaderTrial.partyId.isEmpty()) {
            return;
        }
        java.util.Set<UUID> members = PartyService.members(leaderTrial.partyId);
        if (members == null) {
            return;
        }
        for (UUID memberId : members) {
            if (memberId.equals(leader.getUUID())) {
                continue;
            }
            ServerPlayer member = leader.getServer().getPlayerList().getPlayer(memberId);
            if (member == null) {
                continue;
            }
            TrialData mt = PathService.trial(member);
            if (mt.hasActive() && leaderTrial.partyId.equals(mt.partyId)) {
                mt.activeStep = 0;
                mt.personalMask = 0;
                mt.stepState = "shadow";
                member.sendSystemMessage(Component.translatable(
                        "message.aeonpaths.trial_party_restarted"));
                PathService.sync(member);
            }
        }
    }

    /** 清除自己的影子试炼（队员退出跟随/队伍解散/队长试炼结束）。 */
    static void clearShadowSelf(ServerPlayer player, boolean notifyEnded) {
        TrialData trial = PathService.trial(player);
        if (!trial.hasActive() || trial.partyId.isEmpty()) {
            return;
        }
        trial.clearActive();
        exitArena(player);
        if (notifyEnded) {
            player.sendSystemMessage(Component.translatable(
                    "message.aeonpaths.trial_party_ended"));
        }
        PathService.sync(player);
    }

    /** 影子每秒巡检：队长试炼已不在（在线且无活动试炼）→ 影子结束；队长离线则冻结等待。 */
    private static void shadowTick(ServerPlayer player, TrialData trial) {
        ServerPlayer leader = player.getServer().getPlayerList()
                .getPlayer(UUID.fromString(trial.partyId));
        if (leader == null) {
            return;
        }
        TrialData leaderTrial = PathService.trial(leader);
        if (!leaderTrial.hasActive() || !trial.partyId.equals(leaderTrial.partyId)) {
            clearShadowSelf(player, true);
        }
    }

    /** PartyService 离队回调：队员清影子；队长解散时清全部队员影子并把自己的试炼转单人。 */
    public static void onPartyLeave(ServerPlayer player) {
        TrialData trial = PathService.trial(player);
        if (!trial.hasActive() || trial.partyId.isEmpty()) {
            return;
        }
        if (isShadowTrial(player, trial) || PartyService.members(trial.partyId) == null
                && !trial.partyId.equals(player.getUUID().toString())) {
            clearShadowSelf(player, true);
            return;
        }
        // 队长本人：队员影子逐个清（队伍已解散时 members 为 null，改按 partyId 找队员不可得，
        // 故解散流程中 PartyService 已逐个回调队员的 onPartyLeave）
        trial.partyId = "";
        PathService.sync(player);
    }

    // ---------- 第 6 批：节点巡检兜底 ----------

    /** 节点类环节巡检：节点实体全部丢失（被极端情况移除）时按本场定义重生。 */
    private static void ensureNodes(ServerPlayer player, TrialData trial, TrialDefinition def) {
        if (trial.stepState.equals("awaiting")) {
            return;
        }
        if (!findNodes(player, trial).isEmpty()) {
            return;
        }
        int count = 0;
        for (TrialDefinition.TrialStep s : def.steps()) {
            if (s.kind() == TrialDefinition.TrialStepKind.NODES_FIND && s.param() > 0) {
                count = s.param();
                break;
            }
        }
        if (count == 0) {
            count = Math.max(1, def.step(trial.activeStep).param());
        }
        spawnNodes(player, trial, count);
        TrialDefinition.TrialStepKind kind = def.step(trial.activeStep).kind();
        if (kind == TrialDefinition.TrialStepKind.NODES_ORDER) {
            setupNodeOrder(player, trial);
        } else if (kind == TrialDefinition.TrialStepKind.NODES_RACE) {
            int t = stateInt(trial.stepState, "t", def.step(trial.activeStep).param());
            trial.stepState = "t=" + t + ";total=" + count;
            trial.stepProgress = 0;
        }
        player.sendSystemMessage(Component.translatable(
                "message.aeonpaths.trial_nodes_respawned"));
    }

    // ---------- 第 4 批：世界花园 ----------

    private static final Set<Block> GARDEN_PALETTE = Set.of(
            Blocks.GRASS_BLOCK, Blocks.WATER, Blocks.FARMLAND, Blocks.WHEAT,
            Blocks.POPPY, Blocks.DANDELION, Blocks.OAK_SAPLING, Blocks.BAMBOO,
            Blocks.SUGAR_CANE, Blocks.SHORT_GRASS, Blocks.OAK_FENCE,
            Blocks.OAK_LOG, Blocks.OAK_LEAVES);

    /** 在竞技场中心生成世界花园：草甸、水塘、农田与植被、栅栏与 4 只动物（无试炼标记，自然生态）。 */
    private static boolean buildGarden(ServerPlayer player, TrialData trial) {
        ServerLevel level = overworld(player);
        BlockPos anchor = parseAnchor(trial.anchor);
        if (level == null || anchor == null) {
            return false;
        }
        int topY = anchor.getY() - 1;
        // 先清掉上一轮花园散养的无标记动物，避免累积
        AABB clearBox = new AABB(anchor).inflate(9, 4, 9);
        for (net.minecraft.world.entity.animal.Animal animal
                : level.getEntitiesOfClass(net.minecraft.world.entity.animal.Animal.class,
                        clearBox, e -> e.getPersistentData().getString(TAG_OWNER).isEmpty())) {
            animal.discard();
        }
        for (int dx = -5; dx <= 5; dx++) {
            for (int dz = -5; dz <= 5; dz++) {
                level.setBlock(new BlockPos(anchor.getX() + dx, topY, anchor.getZ() + dz),
                        Blocks.GRASS_BLOCK.defaultBlockState(), 2);
            }
        }
        // 水塘（北侧 3x3）
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -4; dz <= -2; dz++) {
                level.setBlock(new BlockPos(anchor.getX() + dx, topY, anchor.getZ() + dz),
                        Blocks.WATER.defaultBlockState(), 2);
            }
        }
        // 农田 + 小麦
        level.setBlock(anchor.offset(3, -1, 3), Blocks.FARMLAND.defaultBlockState(), 2);
        level.setBlock(anchor.offset(3, 0, 3), Blocks.WHEAT.defaultBlockState(), 2);
        level.setBlock(anchor.offset(4, -1, 3), Blocks.FARMLAND.defaultBlockState(), 2);
        level.setBlock(anchor.offset(4, 0, 3), Blocks.WHEAT.defaultBlockState(), 2);
        // 植被：树苗、竹子、甘蔗（靠水塘）、花、草
        level.setBlock(anchor.offset(-4, 0, 4), Blocks.OAK_SAPLING.defaultBlockState(), 2);
        level.setBlock(anchor.offset(5, 0, -5), Blocks.OAK_SAPLING.defaultBlockState(), 2);
        level.setBlock(anchor.offset(-5, 0, -1), Blocks.BAMBOO.defaultBlockState(), 2);
        level.setBlock(anchor.offset(-5, 0, 0), Blocks.BAMBOO.defaultBlockState(), 2);
        level.setBlock(anchor.offset(2, 0, -2), Blocks.SUGAR_CANE.defaultBlockState(), 2);
        level.setBlock(anchor.offset(-2, 0, 2), Blocks.POPPY.defaultBlockState(), 2);
        level.setBlock(anchor.offset(1, 0, 5), Blocks.DANDELION.defaultBlockState(), 2);
        level.setBlock(anchor.offset(-3, 0, -5), Blocks.SHORT_GRASS.defaultBlockState(), 2);
        level.setBlock(anchor.offset(5, 0, 1), Blocks.SHORT_GRASS.defaultBlockState(), 2);
        // 小树（西南角）：树干 + 树冠
        BlockPos trunkBase = anchor.offset(-5, 0, 5);
        for (int i = 0; i < 3; i++) {
            level.setBlock(trunkBase.above(i), Blocks.OAK_LOG.defaultBlockState(), 2);
        }
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                level.setBlock(trunkBase.offset(dx, 2, dz),
                        Blocks.OAK_LEAVES.defaultBlockState(), 2);
            }
        }
        level.setBlock(trunkBase.above(3), Blocks.OAK_LEAVES.defaultBlockState(), 2);
        // 栅栏一圈（南侧留口）
        for (int d = -6; d <= 6; d++) {
            if (d != 0) {
                level.setBlock(anchor.offset(d, 0, 6), Blocks.OAK_FENCE.defaultBlockState(), 2);
            }
            level.setBlock(anchor.offset(d, 0, -6), Blocks.OAK_FENCE.defaultBlockState(), 2);
            level.setBlock(anchor.offset(6, 0, d), Blocks.OAK_FENCE.defaultBlockState(), 2);
            level.setBlock(anchor.offset(-6, 0, d), Blocks.OAK_FENCE.defaultBlockState(), 2);
        }
        // 动物：2 牛 2 羊（不打标记，生态核查按自然动物计数）
        spawnGardenAnimal(level, EntityType.COW, anchor.offset(-2, 0, -4));
        spawnGardenAnimal(level, EntityType.COW, anchor.offset(3, 0, 4));
        spawnGardenAnimal(level, EntityType.SHEEP, anchor.offset(-3, 0, 1));
        spawnGardenAnimal(level, EntityType.SHEEP, anchor.offset(4, 0, -4));
        return true;
    }

    private static void spawnGardenAnimal(ServerLevel level,
                                          EntityType<? extends net.minecraft.world.entity.animal.Animal> type,
                                          BlockPos pos) {
        net.minecraft.world.entity.animal.Animal animal = type.create(level);
        if (animal == null) {
            return;
        }
        animal.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0.0f, 0.0f);
        animal.setPersistenceRequired();
        level.addFreshEntity(animal);
    }

    /**
     * 试炼方块所在的维度（清理用）：阶段 IV+ 的方块在试炼维度，其余在主世界。
     * 按阶段选维度而不是按玩家当前位置——玩家死亡回主世界后放弃试炼也能清干净。
     */
    private static ServerLevel blockLevel(ServerPlayer player, TrialData trial) {
        if (trial.activeStage >= 4) {
            ServerLevel dim = player.getServer().getLevel(TRIAL_DIMENSION);
            if (dim != null) {
                return dim;
            }
        }
        return player.getServer().getLevel(Level.OVERWORLD);
    }

    /** 清理花园方块：地面层恢复石砖平台，地面以上清空（仅限花园调色板内的方块）。 */
    private static void cleanupGarden(ServerPlayer player, TrialData trial) {
        if (trial.activeStage < 4) {
            return;
        }
        ServerLevel level = blockLevel(player, trial);
        BlockPos anchor = parseAnchor(trial.anchor);
        if (level == null || anchor == null) {
            return;
        }
        for (int dx = -6; dx <= 6; dx++) {
            for (int dz = -6; dz <= 6; dz++) {
                BlockPos ground = new BlockPos(anchor.getX() + dx, anchor.getY() - 1,
                        anchor.getZ() + dz);
                if (GARDEN_PALETTE.contains(level.getBlockState(ground).getBlock())) {
                    level.setBlock(ground, Blocks.STONE_BRICKS.defaultBlockState(), 2);
                }
                for (int dy = 0; dy <= 4; dy++) {
                    BlockPos pos = anchor.offset(dx, dy, dz);
                    if (GARDEN_PALETTE.contains(level.getBlockState(pos).getBlock())) {
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }
        }
    }

    // ---------- 第 4 批：回响链 / 限时演算 / 节点竞速 ----------

    private static void tickEchoSeq(ServerPlayer player, TrialData trial,
                                    TrialDefinition def, TrialDefinition.TrialStep step) {
        Entity target = findTrialEntity(player, trial.targetUuid);
        if (target != null && player.distanceToSqr(target) <= 12.25) {
            if (trial.stepProgress + 1 >= step.param()) {
                completeStep(player, def);
                return;
            }
            trial.stepProgress++;
            target.discard();
            playEchoFanfare(player, def);
            spawnGoal(player, trial, def, step);
            player.sendSystemMessage(Component.translatable(
                    "message.aeonpaths.trial_echo_next", trial.stepProgress, step.param()));
            PathService.sync(player);
        }
    }

    private static void tickDeviceTimed(ServerPlayer player, TrialData trial,
                                        TrialDefinition def, int seconds) {
        int before = trial.activeStep;
        tickDeviceSolve(player, trial, def);
        if (!trial.hasActive() || trial.activeStep != before) {
            return;
        }
        int t = stateInt(trial.stepState, "t", seconds) - 1;
        if (t <= 0) {
            resetDevice(player, trial);
            setupDeviceSolve(player, trial);
            trial.stepState = trial.stepState + ";t=" + seconds;
            player.sendSystemMessage(Component.translatable(
                    "message.aeonpaths.trial_device_resealed", seconds));
        } else {
            trial.stepState = withState(trial.stepState, "t", String.valueOf(t));
            if (t <= 10 || t % 15 == 0) {
                player.displayClientMessage(Component.translatable(
                        "message.aeonpaths.trial_time_left", t), true);
            }
        }
    }

    /** 终局演算：与限时演算同构，但超时 = 本环节失败重置（终局的代价）。 */
    private static void tickDeviceFinal(ServerPlayer player, TrialData trial,
                                        TrialDefinition def, int seconds) {
        int before = trial.activeStep;
        tickDeviceSolve(player, trial, def);
        if (!trial.hasActive() || trial.activeStep != before) {
            return;
        }
        int t = stateInt(trial.stepState, "t", seconds) - 1;
        if (t <= 0) {
            failStep(player, Component.translatable("message.aeonpaths.trial_final_timeout"));
            return;
        }
        trial.stepState = withState(trial.stepState, "t", String.valueOf(t));
        if (t <= 10 || t % 15 == 0) {
            player.displayClientMessage(Component.translatable(
                    "message.aeonpaths.trial_time_left", t), true);
        }
    }

    private static void tickNodesRace(ServerPlayer player, TrialData trial,
                                      TrialDefinition def, int seconds) {
        int t = stateInt(trial.stepState, "t", seconds) - 1;
        if (t <= 0) {
            failStep(player, Component.translatable("message.aeonpaths.trial_race_timeout"));
            return;
        }
        trial.stepState = withState(trial.stepState, "t", String.valueOf(t));
        if (t <= 10 || t % 15 == 0) {
            player.displayClientMessage(Component.translatable(
                    "message.aeonpaths.trial_time_left", t), true);
        }
    }

    // ---------- 管理员 ----------

    /** 管理员强制完成当前环节（日志由命令侧记录）。 */
    public static boolean adminCompleteStep(ServerPlayer player) {
        TrialData trial = PathService.trial(player);
        Optional<TrialDefinition> def = currentDefinition(player);
        if (!trial.hasActive() || def.isEmpty()) {
            return false;
        }
        completeStep(player, def.get());
        return true;
    }

    /** 管理员清除活动试炼（不影响完成记录）。 */
    public static boolean adminReset(ServerPlayer player) {
        TrialData trial = PathService.trial(player);
        if (!trial.hasActive()) {
            return false;
        }
        String pid = trial.partyId;
        cleanupTrialEntities(player);
        removeTrialBlocks(player, trial);
        cleanupGarden(player, trial);
        trial.clearActive();
        exitArena(player);
        if (!pid.isEmpty()) {
            clearShadows(player, pid);
        }
        PathService.sync(player);
        return true;
    }
}
