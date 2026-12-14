package com.aeonpaths.service;

import com.aeonpaths.data.PlayerPathData;
import com.aeonpaths.data.QuestData;
import com.aeonpaths.path.AeonPath;
import com.aeonpaths.path.ObjectiveType;
import com.aeonpaths.path.PathQuest;
import com.aeonpaths.path.PathStage;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * V0.6 任务与成长：升阶试炼与命途任务链的服务端逻辑。
 *
 * 升阶规则（项目书第五章「升阶还须专属试炼」）：
 * - 共鸣涨到下一阶段门槛前一位时会停住（卡点），除非该阶段的升阶试炼已通过；
 * - TRIAL-REWORK 后，升阶试炼为 TrialService 的多环节修行试炼（检查点制）；
 *   本类只保留卡点/晋升衔接，试炼完成判定走 TrialService.isStageTrialComplete
 *   （尚无新定义的命途/阶段在过渡期回退 V0.6 的计数结果，第 6 批移除回退）；
 * - 试炼通过且共鸣已在门槛前一位时，自动补足临门一脚并正式晋升；
 * - 试炼先通过、共鸣后涨满时，共鸣跨过门槛的瞬间同样自动晋升。
 * 管理员命令走 addResonance 的 bypass 通道，不受卡点限制（测试/数据修复用）。
 *
 * 命途任务链：每命途 4 环，行为达标自动完成并发放奖励（共鸣+专属资源），
 * 随后自动开启下一环；任务有开启阶段要求，未达阶段时不计进度。
 */
public final class QuestService {

    private QuestService() {
    }

    /** 当前共鸣上限：下一阶段升阶试炼未通过时，卡在门槛前一位（TRIAL-REWORK：判定走 TrialService）。 */
    public static int resonanceCap(ServerPlayer player) {
        QuestData quest = PathService.quest(player);
        if (quest.attainedStage >= 5) {
            return 1000;
        }
        int next = quest.attainedStage + 1;
        return TrialService.isStageTrialComplete(player, next)
                ? 1000 : PathStage.byIndex(next).minDepth() - 1;
    }

    /**
     * 检查晋升：试炼已通过且共鸣达标（或正卡在门槛前一位）时正式晋升，
     * 可连续跨越多个阶段。返回是否发生了晋升。
     */
    public static boolean tryAdvance(ServerPlayer player) {
        PlayerPathData data = PathService.data(player);
        QuestData quest = PathService.quest(player);
        boolean advanced = false;
        while (quest.attainedStage < 5) {
            int next = quest.attainedStage + 1;
            if (!TrialService.isStageTrialComplete(player, next)) {
                break;
            }
            int threshold = PathStage.byIndex(next).minDepth();
            if (data.resonance < threshold) {
                if (data.resonance == threshold - 1) {
                    data.resonance = threshold; // 试炼通过，补足临门一脚
                } else {
                    break;
                }
            }
            quest.attainedStage = next;
            quest.trialProgress = 0;
            advanced = true;
        }
        return advanced;
    }

    /** 已锚定且不在转锚中的理念行为：同时推进升阶试炼与当前命途任务。 */
    public static void onBehavior(ServerPlayer player, ObjectiveType type, int amount) {
        PlayerPathData data = PathService.data(player);
        AeonPath path = data.currentPath().orElse(null);
        if (path == null) {
            return;
        }
        QuestData quest = PathService.quest(player);
        boolean changed = false;

        // TRIAL-REWORK：升阶试炼改由 TrialService 的修行试炼推进（环节/检查点制），
        // 不再按理念行为次数累计。行为事件在此转发给试炼框架（语境类环节用）。
        TrialService.onBehavior(player, type, amount);

        // 命途任务链
        PathQuest current = PathQuest.at(path, quest.questIndex);
        if (current != null && quest.attainedStage >= current.minStage() && current.objective() == type) {
            quest.questProgress = Math.min(current.target(), quest.questProgress + amount);
            changed = true;
            if (quest.questProgress >= current.target()) {
                quest.questIndex++;
                quest.questProgress = 0;
                quest.completedQuests.add(current.id());
                player.sendSystemMessage(Component.translatable("message.aeonpaths.quest_complete",
                        Component.translatable(current.nameKey()), current.rewardResonance(),
                        Component.translatable(path.resourceKey()), current.rewardResource()));
                PathService.playLevelUp(player);
                PathService.addResonance(player, current.rewardResonance());
                PathService.addPathResource(player, current.rewardResource());
                PathQuest nextQuest = PathQuest.at(path, quest.questIndex);
                if (nextQuest != null) {
                    player.sendSystemMessage(Component.translatable("message.aeonpaths.quest_new",
                            Component.translatable(nextQuest.nameKey())));
                } else {
                    EventService.recordEvent(player, "chain"); // V0.7：任务链全部完成记入事件日志
                }
            } else {
                player.displayClientMessage(Component.translatable("message.aeonpaths.quest_progress",
                        Component.translatable(current.nameKey()),
                        Component.translatable(type.translationKey()),
                        quest.questProgress, current.target()), true);
            }
        }

        // V0.7 星神与事件：每日注视判定、命途回响、注视后续试炼推进
        EventService.tryDailyGazeRoll(player, type);
        EventService.tryEcho(player, type);
        EventService.progressGazeTrial(player, type, amount);

        if (changed) {
            PathService.sync(player);
        }
    }
}
