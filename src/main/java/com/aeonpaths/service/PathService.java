package com.aeonpaths.service;

import com.aeonpaths.ability.AbilityService;
import com.aeonpaths.ability.InterferenceService;
import com.aeonpaths.config.AeonConfig;
import com.aeonpaths.data.CreationData;
import com.aeonpaths.data.EventData;
import com.aeonpaths.data.ExplorationData;
import com.aeonpaths.data.InterferenceData;
import com.aeonpaths.data.ModAttachments;
import com.aeonpaths.data.PlayerPathData;
import com.aeonpaths.data.QuestData;
import com.aeonpaths.data.TrialData;
import com.aeonpaths.network.ModPayloads;
import com.aeonpaths.path.AeonPath;
import com.aeonpaths.path.ObjectiveType;
import com.aeonpaths.path.PathStage;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Optional;

/**
 * Path Core 服务端权威逻辑：锚定、试炼推进、转锚状态机、共鸣成长。
 * 客户端发来的所有请求都先经过这里验证状态，客户端不能伪造结果。
 */
public final class PathService {

    private PathService() {
    }

    public static PlayerPathData data(Player player) {
        return player.getData(ModAttachments.PLAYER_PATH);
    }

    public static ExplorationData exploration(Player player) {
        return player.getData(ModAttachments.PLAYER_EXPLORATION);
    }

    public static CreationData creation(Player player) {
        return player.getData(ModAttachments.PLAYER_CREATION);
    }

    public static InterferenceData interference(Player player) {
        return player.getData(ModAttachments.PLAYER_INTERFERENCE);
    }

    public static QuestData quest(Player player) {
        QuestData quest = player.getData(ModAttachments.PLAYER_QUEST);
        // 试炼与任务链属于「当前命途这一程」：换命途后自动重置本程状态（完成记录保留）
        String currentPathId = data(player).currentPathId;
        if (!quest.runPathId.equals(currentPathId)) {
            quest.resetRun(currentPathId);
        }
        return quest;
    }

    public static EventData event(Player player) {
        EventData event = player.getData(ModAttachments.PLAYER_EVENT);
        // 注视资格/加持/后续试炼属于「当前命途这一程」：换命途后自动重置（记录与日志保留）
        String currentPathId = data(player).currentPathId;
        if (!event.runPathId.equals(currentPathId)) {
            event.resetRun(currentPathId);
        }
        return event;
    }

    public static TrialData trial(Player player) {
        TrialData trial = player.getData(ModAttachments.PLAYER_TRIAL);
        // 升阶试炼属于「当前命途这一程」：换命途后自动重置本程状态（历史记录保留）
        String currentPathId = data(player).currentPathId;
        if (!trial.runPathId.equals(currentPathId)) {
            boolean hadActive = trial.hasActive();
            if (hadActive && player instanceof ServerPlayer serverPlayer) {
                TrialService.onRunReset(serverPlayer); // 先按旧数据清掉标记实体/试炼方块，再重置
            }
            trial.resetRun(currentPathId);
        }
        if (player instanceof ServerPlayer serverPlayer) {
            TrialService.migrateLegacy(serverPlayer, quest(player), trial);
        }
        return trial;
    }

    public static void sync(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, new ModPayloads.SyncPathDataPayload(
                data(player).toTag(), exploration(player).toTag(), quest(player).toTag(),
                event(player).toTag(), trial(player).toTag()));
    }

    // ---------- 初始锚定 ----------

    /** 未锚定玩家选定命途，进入初始共鸣试炼。 */
    public static void choosePath(ServerPlayer player, String pathId) {
        PlayerPathData data = data(player);
        Optional<AeonPath> path = AeonPath.byId(pathId);
        if (path.isEmpty()) {
            return;
        }
        if (data.anchorState != PlayerPathData.ANCHOR_UNANCHORED) {
            player.sendSystemMessage(Component.translatable("error.aeonpaths.already_anchored"));
            return;
        }
        data.trialPathId = path.get().id();
        data.anchorState = PlayerPathData.ANCHOR_TRIAL;
        data.trialProgress = 0;
        player.sendSystemMessage(Component.translatable("message.aeonpaths.trial_started",
                Component.translatable(path.get().nameKey()),
                Component.translatable(path.get().objective().translationKey()),
                path.get().trialCount()));
        sync(player);
    }

    // ---------- 理念行为推进（锚定试炼 / 转锚理解 / 转锚试炼共用） ----------

    private record ActiveObjective(AeonPath path, int target) {
    }

    private static ActiveObjective activeObjective(ServerPlayer player, PlayerPathData data) {
        if (data.anchorState == PlayerPathData.ANCHOR_TRIAL) {
            return data.trialPath()
                    .map(p -> new ActiveObjective(p, p.trialCount()))
                    .orElse(null);
        }
        // V0.9：令使转锚难度倍增——离开曾被注视的命途时，理解/试炼需求 ×3
        int mult = event(player).transferCountMultiplier(data.currentPathId);
        if (data.transferState == PlayerPathData.TRANSFER_UNDERSTANDING) {
            return data.transferTarget()
                    .map(p -> new ActiveObjective(p, p.understandingCount() * mult))
                    .orElse(null);
        }
        if (data.transferState == PlayerPathData.TRANSFER_TRIAL) {
            return data.transferTarget()
                    .map(p -> new ActiveObjective(p, p.transferTrialCount() * mult))
                    .orElse(null);
        }
        return null;
    }

    private static int currentProgress(PlayerPathData data) {
        return data.anchorState == PlayerPathData.ANCHOR_TRIAL ? data.trialProgress : data.transferProgress;
    }

    private static void setProgress(PlayerPathData data, int value) {
        if (data.anchorState == PlayerPathData.ANCHOR_TRIAL) {
            data.trialProgress = value;
        } else {
            data.transferProgress = value;
        }
    }

    /** 玩家完成了一次与某命途理念相符的行为时调用。类型不匹配当前目标时忽略。 */
    public static void addObjectiveProgress(ServerPlayer player, ObjectiveType type, int amount) {
        if (amount <= 0) {
            return;
        }
        PlayerPathData data = data(player);
        ActiveObjective active = activeObjective(player, data);
        if (active == null || active.path().objective() != type) {
            // 不在锚定/转锚试炼流程中：已锚定玩家的理念行为推进升阶试炼与命途任务（V0.6）
            if (data.isAnchored() && !data.isInTransfer()) {
                QuestService.onBehavior(player, type, amount);
            }
            return;
        }
        int progress = Math.min(active.target(), currentProgress(data) + amount);
        setProgress(data, progress);
        if (progress >= active.target()) {
            advance(player, data, active.path());
        } else {
            player.displayClientMessage(Component.translatable("message.aeonpaths.objective_progress",
                    Component.translatable(type.translationKey()), progress, active.target()), true);
            sync(player);
        }
    }

    private static void advance(ServerPlayer player, PlayerPathData data, AeonPath path) {
        if (data.anchorState == PlayerPathData.ANCHOR_TRIAL) {
            data.anchorState = PlayerPathData.ANCHOR_ANCHORED;
            data.currentPathId = path.id();
            data.trialPathId = "";
            data.trialProgress = 0;
            data.resonance = Math.max(data.resonance, 10);
            data.ability = new PlayerPathData.AbilityState();
            data.currentRunMaxStage = data.stage().index();
            data.currentRunAnchoredAtMillis = System.currentTimeMillis();
            player.sendSystemMessage(Component.translatable("message.aeonpaths.anchor_complete",
                    Component.translatable(path.nameKey())));
            playLevelUp(player);
        } else if (data.transferState == PlayerPathData.TRANSFER_UNDERSTANDING) {
            data.transferState = PlayerPathData.TRANSFER_TRIAL;
            data.transferProgress = 0;
            player.sendSystemMessage(Component.translatable("message.aeonpaths.transfer_trial_started",
                    Component.translatable(path.nameKey()),
                    Component.translatable(path.objective().translationKey()),
                    path.transferTrialCount() * event(player).transferCountMultiplier(data.currentPathId)));
        } else if (data.transferState == PlayerPathData.TRANSFER_TRIAL) {
            data.transferState = PlayerPathData.TRANSFER_FAREWELL;
            data.transferProgress = 0;
            player.sendSystemMessage(Component.translatable("message.aeonpaths.transfer_farewell_ready",
                    Component.translatable(path.nameKey())));
        }
        sync(player);
    }

    // ---------- 转锚 ----------

    /** 阶段A：提出转锚意愿，进入目标命途的理念理解阶段。 */
    public static void startTransfer(ServerPlayer player, String targetPathId) {
        PlayerPathData data = data(player);
        Optional<AeonPath> target = AeonPath.byId(targetPathId);
        if (target.isEmpty()) {
            return;
        }
        if (!AeonConfig.ALLOW_PATH_TRANSFER.get()) {
            player.sendSystemMessage(Component.translatable("error.aeonpaths.transfer_disabled"));
            return;
        }
        if (!data.isAnchored()) {
            player.sendSystemMessage(Component.translatable("error.aeonpaths.not_anchored"));
            return;
        }
        if (data.isInTransfer()) {
            player.sendSystemMessage(Component.translatable("error.aeonpaths.transfer_in_progress"));
            return;
        }
        if (target.get().id().equals(data.currentPathId)) {
            player.sendSystemMessage(Component.translatable("error.aeonpaths.same_path"));
            return;
        }
        long now = System.currentTimeMillis();
        if (now < data.transferCooldownUntilMillis) {
            long hours = (data.transferCooldownUntilMillis - now + 3_599_999L) / 3_600_000L;
            player.sendSystemMessage(Component.translatable("error.aeonpaths.transfer_cooldown", hours));
            return;
        }
        data.transferState = PlayerPathData.TRANSFER_UNDERSTANDING;
        data.transferTargetId = target.get().id();
        data.transferProgress = 0;
        TrialService.adminReset(player); // 提出转锚即终止进行中的升阶试炼（清标记实体，修改书第 7 节）
        int mult = event(player).transferCountMultiplier(data.currentPathId);
        player.sendSystemMessage(Component.translatable("message.aeonpaths.transfer_started",
                Component.translatable(target.get().nameKey()),
                Component.translatable(target.get().objective().translationKey()),
                target.get().understandingCount() * mult));
        if (mult > 1) {
            // V0.9：令使转锚的代价预先明示
            player.sendSystemMessage(Component.translatable("message.aeonpaths.transfer_emissary_warning"));
        }
        sync(player);
    }

    /** 阶段D+E：告别旧命途并重新锚定。旧命途写入历史档案，权能与进度封存，不做换算。 */
    public static void confirmFarewell(ServerPlayer player) {
        PlayerPathData data = data(player);
        if (data.transferState != PlayerPathData.TRANSFER_FAREWELL) {
            player.sendSystemMessage(Component.translatable("error.aeonpaths.not_in_farewell"));
            return;
        }
        Optional<AeonPath> target = data.transferTarget();
        Optional<AeonPath> old = data.currentPath();
        if (target.isEmpty() || old.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        data.history.add(new PlayerPathData.HistoryEntry(
                old.get().id(), data.currentRunMaxStage, data.currentRunAnchoredAtMillis, now));

        data.currentPathId = target.get().id();
        data.resonance = 30; // 转锚试炼成绩给予有限起始共鸣，不继承旧命途进度
        data.pathResource = 0;
        data.ability = new PlayerPathData.AbilityState(); // 旧命途权能状态一并封存
        exploration(player).clearAnchor(); // 记忆锚点属于旧命途，一并清除（行为记录保留）
        AbilityService.clearCreations(player); // 旧命途的造物（装置/容器/伙伴）随告别消散
        InterferenceService.clearInterference(player); // 干涉状态（预览/队列/快照/领域）一并清除
        data.currentRunMaxStage = data.stage().index();
        data.currentRunAnchoredAtMillis = now;
        data.transferState = PlayerPathData.TRANSFER_NONE;
        data.transferTargetId = "";
        data.transferProgress = 0;
        int cooldownHours = AeonConfig.TRANSFER_COOLDOWN_HOURS.get();
        data.transferCooldownUntilMillis = cooldownHours > 0 ? now + cooldownHours * 3_600_000L : 0L;
        // V0.9：令使的告别代价更高——注视遗物被星神收回，且 7 天内无法再次转锚
        boolean emissaryLeaving = event(player).hasGaze(old.get().id());
        boolean relicConsumed = emissaryLeaving && EventService.consumeRelic(player, old.get());
        if (emissaryLeaving) {
            data.transferCooldownUntilMillis = Math.max(data.transferCooldownUntilMillis,
                    now + 7L * 24 * 3_600_000L);
        }

        player.sendSystemMessage(Component.translatable("message.aeonpaths.transfer_complete",
                Component.translatable(old.get().nameKey()),
                Component.translatable(target.get().nameKey())));
        if (relicConsumed) {
            player.sendSystemMessage(Component.translatable("message.aeonpaths.transfer_relic_consumed",
                    Component.translatable(old.get().aeonKey())));
        }
        if (emissaryLeaving) {
            player.sendSystemMessage(Component.translatable("message.aeonpaths.transfer_emissary_lock"));
        }
        playLevelUp(player);
        sync(player);
    }

    /** 放弃转锚：保留当前命途与全部进度。 */
    public static void cancelTransfer(ServerPlayer player) {
        PlayerPathData data = data(player);
        if (!data.isInTransfer()) {
            return;
        }
        data.transferState = PlayerPathData.TRANSFER_NONE;
        data.transferTargetId = "";
        data.transferProgress = 0;
        player.sendSystemMessage(Component.translatable("message.aeonpaths.transfer_cancelled"));
        sync(player);
    }

    // ---------- 共鸣成长 ----------

    public static void addResonance(ServerPlayer player, int amount) {
        addResonance(player, amount, false);
    }

    /**
     * 共鸣增减。正常流程受升阶试炼卡点约束（V0.6）：下一阶段试炼未通过时，
     * 共鸣停在门槛前一位；试炼已通过时跨过门槛自动晋升。
     * bypassGate=true 为管理员直通（命令/数据修复）：不受卡点限制，
     * 并把达成阶段与试炼状态同步到共鸣对应的阶段。
     */
    public static void addResonance(ServerPlayer player, int amount, boolean bypassGate) {
        PlayerPathData data = data(player);
        QuestData quest = quest(player);
        PathStage before = data.stage();
        if (bypassGate) {
            data.resonance = Math.max(0, Math.min(1000, data.resonance + amount));
            int stageIndex = data.stage().index();
            if (stageIndex > quest.attainedStage) {
                quest.attainedStage = stageIndex;
                TrialData trialData = trial(player);
                for (int s = 2; s <= stageIndex; s++) {
                    quest.markTrialDone(s);
                    if (!trialData.isTrialDone(s)) {
                        trialData.markTrialDone(s);
                        trialData.recordHistory(data.currentPathId, s, "admin", "admin",
                                System.currentTimeMillis());
                    }
                }
            }
        } else {
            int target = data.resonance + amount;
            if (amount > 0) {
                int cap = QuestService.resonanceCap(player);
                if (target > cap) {
                    target = cap;
                    if (data.resonance >= cap) {
                        data.currentPath().ifPresent(path -> player.displayClientMessage(
                                Component.translatable("message.aeonpaths.resonance_capped",
                                        Component.translatable(path.objective().translationKey())), true));
                    }
                }
            }
            data.resonance = Math.max(0, Math.min(1000, target));
            QuestService.tryAdvance(player);
        }
        afterResonanceChanged(player, before);
    }

    /** 共鸣被改动后的收尾：更新本程最高阶段、晋升提示与同步。 */
    static void afterResonanceChanged(ServerPlayer player, PathStage before) {
        PlayerPathData data = data(player);
        PathStage after = data.stage();
        data.currentRunMaxStage = Math.max(data.currentRunMaxStage, after.index());
        if (after.index() > before.index()) {
            player.sendSystemMessage(Component.translatable("message.aeonpaths.stage_up",
                    Component.translatable(after.nameKey())));
            playLevelUp(player);
            EventService.recordEvent(player, "promotion");
        }
        sync(player);
    }

    // ---------- 管理员操作（与普通流程分离，项目书 2.1/2.4） ----------

    /** 强制锚定（跳过试炼），仅供管理员测试/数据修复。 */
    public static void forceAnchor(ServerPlayer player, AeonPath path) {
        PlayerPathData data = data(player);
        long now = System.currentTimeMillis();
        data.currentPath().ifPresent(old -> {
            if (!old.id().equals(path.id())) {
                data.history.add(new PlayerPathData.HistoryEntry(
                        old.id(), data.currentRunMaxStage, data.currentRunAnchoredAtMillis, now));
            }
        });
        data.anchorState = PlayerPathData.ANCHOR_ANCHORED;
        data.currentPathId = path.id();
        data.trialPathId = "";
        data.trialProgress = 0;
        data.transferState = PlayerPathData.TRANSFER_NONE;
        data.transferTargetId = "";
        data.transferProgress = 0;
        data.ability = new PlayerPathData.AbilityState();
        exploration(player).clearAnchor();
        AbilityService.clearCreations(player);
        InterferenceService.clearInterference(player);
        if (data.resonance <= 0) {
            data.resonance = 10;
        }
        data.currentRunMaxStage = Math.max(1, data.stage().index());
        data.currentRunAnchoredAtMillis = now;
        sync(player);
    }

    /** 调整专属资源（管理员测试用；日常积累走 AbilityService 的资源循环）。 */
    public static void addPathResource(ServerPlayer player, int amount) {
        PlayerPathData data = data(player);
        data.pathResource = Math.max(0, Math.min(999, data.pathResource + amount));
        sync(player);
    }

    /** 重置为未锚定（管理员数据修复）。历史记录一并清空。 */
    public static void resetData(ServerPlayer player) {
        AbilityService.clearCreations(player); // 先清世界里的造物，再换数据
        InterferenceService.clearInterference(player);
        TrialService.adminReset(player); // 清掉试炼标记实体
        player.setData(ModAttachments.PLAYER_PATH, new PlayerPathData());
        player.setData(ModAttachments.PLAYER_EXPLORATION, new ExplorationData());
        player.setData(ModAttachments.PLAYER_CREATION, new CreationData());
        player.setData(ModAttachments.PLAYER_INTERFERENCE, new InterferenceData());
        player.setData(ModAttachments.PLAYER_QUEST, new QuestData());
        player.setData(ModAttachments.PLAYER_EVENT, new EventData());
        player.setData(ModAttachments.PLAYER_TRIAL, new TrialData());
        sync(player);
    }

    static void playLevelUp(ServerPlayer player) {
        player.level().playSound(null, player.blockPosition(),
                SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.7f, 1.0f);
    }
}
