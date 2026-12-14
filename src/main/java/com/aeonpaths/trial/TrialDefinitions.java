package com.aeonpaths.trial;

import com.aeonpaths.path.AeonPath;
import com.aeonpaths.trial.TrialDefinition.TrialStep;
import com.aeonpaths.trial.TrialDefinition.TrialStepKind;

import java.util.List;
import java.util.Optional;

/**
* 升阶试炼注册表：32 场试炼（8 命途 × 阶段 II–V）在此集中注册。
* 分批落地：第 1 批丰饶 II；第 2 批补齐其余七命途 II。未注册的（命途，阶段）
* 返回空，门槛判定在过渡期回退旧版计数试炼（见 TrialService.isStageTrialComplete），
* 全部 32 场注册完成后于第 6 批移除回退。
*/
public final class TrialDefinitions {

private static final List<TrialDefinition> ALL = List.of(
// 丰饶 II：寻得沃土 → 培育生态 → 守护初生（开放世界）
new TrialDefinition(AeonPath.ABUNDANCE, 2, 1, List.of(
new TrialStep(TrialStepKind.ANCHOR, 0),
new TrialStep(TrialStepKind.ECOLOGY, 10),
new TrialStep(TrialStepKind.PROTECT, 3))),
// 巡猎 II：发现踪迹 → 锁定目标 → 完成狩猎
new TrialDefinition(AeonPath.HUNT, 2, 1, List.of(
new TrialStep(TrialStepKind.TRACK, 1),
new TrialStep(TrialStepKind.TRACK, 2),
new TrialStep(TrialStepKind.HUNT_TARGET, 0))),
// 毁灭 II：识别结构 → 精准破坏 → 瓦解核心
new TrialDefinition(AeonPath.DESTRUCTION, 2, 1, List.of(
new TrialStep(TrialStepKind.STRUCTURE_INSPECT, 0),
new TrialStep(TrialStepKind.STRUCTURE_NODES, 3),
new TrialStep(TrialStepKind.STRUCTURE_CORE, 0))),
// 欢愉 II：接受邀请 → 即兴应对 → 谢幕
new TrialDefinition(AeonPath.ELATION, 2, 1, List.of(
new TrialStep(TrialStepKind.RULE_DRAW, 0),
new TrialStep(TrialStepKind.RULE_RUN, 40),
new TrialStep(TrialStepKind.RULE_RUN, 55))),
// 虚无 II：找到边界 → 穿越寂静 → 带回存在证明
new TrialDefinition(AeonPath.NIHILITY, 2, 1, List.of(
new TrialStep(TrialStepKind.REACH, 36),
new TrialStep(TrialStepKind.DARK_PATH, 26),
new TrialStep(TrialStepKind.RETRIEVE, 20))),
// 记忆 II：寻找残片 → 拼合记忆 → 重现片段
new TrialDefinition(AeonPath.REMEMBRANCE, 2, 1, List.of(
new TrialStep(TrialStepKind.FRAGMENTS, 3),
new TrialStep(TrialStepKind.ASSEMBLE, 0),
new TrialStep(TrialStepKind.REENACT, 20))),
// 智识 II：发现装置 → 收集数据 → 完成演算
new TrialDefinition(AeonPath.ERUDITION, 2, 1, List.of(
new TrialStep(TrialStepKind.DEVICE_INSPECT, 0),
new TrialStep(TrialStepKind.DEVICE_DATA, 0),
new TrialStep(TrialStepKind.DEVICE_SOLVE, 0))),
// 同谐 II：寻找共鸣点 → 建立连接 → 稳定共鸣
new TrialDefinition(AeonPath.HARMONY, 2, 1, List.of(
new TrialStep(TrialStepKind.NODES_FIND, 3),
new TrialStep(TrialStepKind.NODES_LINK, 3),
new TrialStep(TrialStepKind.NODES_SUSTAIN, 20))),
            // ===== 阶段 III（第 3 批）=====
            // 丰饶 III【共生抉择】：沃土再临 → 成熟生态 → 生态危机 → 共生抉择
            new TrialDefinition(AeonPath.ABUNDANCE, 3, 1, List.of(
                    new TrialStep(TrialStepKind.ANCHOR, 0),
                    new TrialStep(TrialStepKind.ECOLOGY, 14),
                    new TrialStep(TrialStepKind.CRISIS, 4),
                    new TrialStep(TrialStepKind.CHOICE, 0))),
            // 巡猎 III【猎手与猎物】：深入猎区 → 识别真目标 → 追猎与终结
            new TrialDefinition(AeonPath.HUNT, 3, 1, List.of(
                    new TrialStep(TrialStepKind.TRACK, 3),
                    new TrialStep(TrialStepKind.DECOYS, 4),
                    new TrialStep(TrialStepKind.HUNT_TARGET, 0))),
            // 毁灭 III【连锁瓦解】：识别结构 → 连锁顺序 → 限时核心
            new TrialDefinition(AeonPath.DESTRUCTION, 3, 1, List.of(
                    new TrialStep(TrialStepKind.STRUCTURE_INSPECT, 0),
                    new TrialStep(TrialStepKind.STRUCTURE_ORDER, 3),
                    new TrialStep(TrialStepKind.STRUCTURE_CORE_TIMED, 45))),
            // 欢愉 III【双幕联演】：双规则抽取 → 双幕齐演 → 规则突变
            new TrialDefinition(AeonPath.ELATION, 3, 1, List.of(
                    new TrialStep(TrialStepKind.RULE_DRAW2, 0),
                    new TrialStep(TrialStepKind.RULE_RUN2, 45),
                    new TrialStep(TrialStepKind.RULE_SHIFT, 60))),
            // 虚无 III【多重寂静】：第一重寂静 → 真假标记 → 脆弱的证明
            new TrialDefinition(AeonPath.NIHILITY, 3, 1, List.of(
                    new TrialStep(TrialStepKind.DARK_PATH, 34),
                    new TrialStep(TrialStepKind.FALSE_MARKS, 3),
                    new TrialStep(TrialStepKind.RETRIEVE_FRAGILE, 22))),
            // 记忆 III【他山之忆】：远方的残片 → 长卷拼合 → 回应
            new TrialDefinition(AeonPath.REMEMBRANCE, 3, 1, List.of(
                    new TrialStep(TrialStepKind.FRAGMENTS, 4),
                    new TrialStep(TrialStepKind.ASSEMBLE, 0),
                    new TrialStep(TrialStepKind.REENACT_ANSWER, 22))),
            // 智识 III【联机演算】：双生装置 → 双组数据 → 联动演算
            new TrialDefinition(AeonPath.ERUDITION, 3, 1, List.of(
                    new TrialStep(TrialStepKind.DEVICE_INSPECT, 0),
                    new TrialStep(TrialStepKind.DEVICE_DATA, 0),
                    new TrialStep(TrialStepKind.DEVICE_SOLVE, 0))),
            // 同谐 III【共鸣网络】：五个节点 → 顺序连接 → 全网稳定
            new TrialDefinition(AeonPath.HARMONY, 3, 1, List.of(
                    new TrialStep(TrialStepKind.NODES_FIND, 5),
                    new TrialStep(TrialStepKind.NODES_ORDER, 5),
                    new TrialStep(TrialStepKind.NODES_SUSTAIN, 25))),
            // ===== 阶段 IV（第 4 批，全部位于试炼维度）=====
            // 丰饶 IV【世界花园】：建造花园 → 生态核查 → 守护灵芽 → 虫害危机
            new TrialDefinition(AeonPath.ABUNDANCE, 4, 1, List.of(
                    new TrialStep(TrialStepKind.ARENA_BUILD, 0),
                    new TrialStep(TrialStepKind.ECOLOGY, 6),
                    new TrialStep(TrialStepKind.PROTECT, 5),
                    new TrialStep(TrialStepKind.CRISIS, 6))),
            // 巡猎 IV【猎区决战】：追踪 → 辨真 → 猎杀（60 血）→ 决战（100 血）
            new TrialDefinition(AeonPath.HUNT, 4, 1, List.of(
                    new TrialStep(TrialStepKind.TRACK, 3),
                    new TrialStep(TrialStepKind.DECOYS, 5),
                    new TrialStep(TrialStepKind.HUNT_TARGET, 60),
                    new TrialStep(TrialStepKind.HUNT_TARGET, 100))),
            // 毁灭 IV【巨构瓦解】：观察 → 四节点连锁 → 限时核心 → 第二核心
            new TrialDefinition(AeonPath.DESTRUCTION, 4, 1, List.of(
                    new TrialStep(TrialStepKind.STRUCTURE_INSPECT, 0),
                    new TrialStep(TrialStepKind.STRUCTURE_ORDER, 4),
                    new TrialStep(TrialStepKind.STRUCTURE_CORE_TIMED, 40),
                    new TrialStep(TrialStepKind.STRUCTURE_CORE, 0))),
            // 欢愉 IV【规则迷宫】：双规则抽取 → 双规则 → 规则突变 → 三规则
            new TrialDefinition(AeonPath.ELATION, 4, 1, List.of(
                    new TrialStep(TrialStepKind.RULE_DRAW2, 0),
                    new TrialStep(TrialStepKind.RULE_RUN2, 24),
                    new TrialStep(TrialStepKind.RULE_SHIFT, 26),
                    new TrialStep(TrialStepKind.RULE_RUN3, 28))),
            // 虚无 IV【无光之境】：黑暗穿越 → 真假标记 → 脆弱证明 → 五重真假
            new TrialDefinition(AeonPath.NIHILITY, 4, 1, List.of(
                    new TrialStep(TrialStepKind.DARK_PATH, 26),
                    new TrialStep(TrialStepKind.FALSE_MARKS, 4),
                    new TrialStep(TrialStepKind.RETRIEVE_FRAGILE, 20),
                    new TrialStep(TrialStepKind.FALSE_MARKS, 5))),
            // 记忆 IV【长河回溯】：五残片 → 长卷拼合 → 回应 → 回响链
            new TrialDefinition(AeonPath.REMEMBRANCE, 4, 1, List.of(
                    new TrialStep(TrialStepKind.FRAGMENTS, 5),
                    new TrialStep(TrialStepKind.ASSEMBLE, 0),
                    new TrialStep(TrialStepKind.REENACT_ANSWER, 20),
                    new TrialStep(TrialStepKind.ECHO_SEQ, 3))),
            // 智识 IV【巨型演算】：观察九杠杆装置 → 双组数据 → 联动演算 → 限时演算
            new TrialDefinition(AeonPath.ERUDITION, 4, 1, List.of(
                    new TrialStep(TrialStepKind.DEVICE_INSPECT, 0),
                    new TrialStep(TrialStepKind.DEVICE_DATA, 0),
                    new TrialStep(TrialStepKind.DEVICE_SOLVE, 0),
                    new TrialStep(TrialStepKind.DEVICE_TIMED, 60))),
            // 同谐 IV【星图共鸣】：七节点 → 顺序连接 → 全网稳定 → 限时竞速
            new TrialDefinition(AeonPath.HARMONY, 4, 1, List.of(
                    new TrialStep(TrialStepKind.NODES_FIND, 7),
                    new TrialStep(TrialStepKind.NODES_ORDER, 7),
                    new TrialStep(TrialStepKind.NODES_SUSTAIN, 30),
                    new TrialStep(TrialStepKind.NODES_RACE, 45))),
            // ===== 阶段 V（第 5 批，终局试炼，试炼维度内）=====
            // 丰饶 V【生命礼赞】：建园 → 核查 → 守护 6 敌 → 危机 8 虫 → 终局抉择
            new TrialDefinition(AeonPath.ABUNDANCE, 5, 1, List.of(
                    new TrialStep(TrialStepKind.ARENA_BUILD, 0),
                    new TrialStep(TrialStepKind.ECOLOGY, 6),
                    new TrialStep(TrialStepKind.PROTECT, 6),
                    new TrialStep(TrialStepKind.CRISIS, 8),
                    new TrialStep(TrialStepKind.CHOICE, 0))),
            // 巡猎 V【终猎】：四线索 → 六兽辨真 → 80 血 → 120 血终猎
            new TrialDefinition(AeonPath.HUNT, 5, 1, List.of(
                    new TrialStep(TrialStepKind.TRACK, 4),
                    new TrialStep(TrialStepKind.DECOYS, 6),
                    new TrialStep(TrialStepKind.HUNT_TARGET, 80),
                    new TrialStep(TrialStepKind.HUNT_TARGET, 120))),
            // 毁灭 V【万物倾颓】：巨构 → 四节点连锁 → 35 秒限时核心 → 第二核心
            new TrialDefinition(AeonPath.DESTRUCTION, 5, 1, List.of(
                    new TrialStep(TrialStepKind.STRUCTURE_INSPECT, 0),
                    new TrialStep(TrialStepKind.STRUCTURE_ORDER, 4),
                    new TrialStep(TrialStepKind.STRUCTURE_CORE_TIMED, 35),
                    new TrialStep(TrialStepKind.STRUCTURE_CORE, 0))),
            // 欢愉 V【永恒剧场】：双抽 → 双规则 → 三规则 → 三规则突变
            new TrialDefinition(AeonPath.ELATION, 5, 1, List.of(
                    new TrialStep(TrialStepKind.RULE_DRAW2, 0),
                    new TrialStep(TrialStepKind.RULE_RUN2, 22),
                    new TrialStep(TrialStepKind.RULE_RUN3, 26),
                    new TrialStep(TrialStepKind.RULE_SHIFT3, 30))),
            // 虚无 V【寂静之底】：长穿 → 五重真假 → 脆弱证明 → 六重真假
            new TrialDefinition(AeonPath.NIHILITY, 5, 1, List.of(
                    new TrialStep(TrialStepKind.DARK_PATH, 28),
                    new TrialStep(TrialStepKind.FALSE_MARKS, 5),
                    new TrialStep(TrialStepKind.RETRIEVE_FRAGILE, 22),
                    new TrialStep(TrialStepKind.FALSE_MARKS, 6))),
            // 记忆 V【记忆长河】：六残片 → 六片拼合 → 回响链 → 回应
            new TrialDefinition(AeonPath.REMEMBRANCE, 5, 1, List.of(
                    new TrialStep(TrialStepKind.FRAGMENTS, 6),
                    new TrialStep(TrialStepKind.ASSEMBLE, 0),
                    new TrialStep(TrialStepKind.ECHO_SEQ, 3),
                    new TrialStep(TrialStepKind.REENACT_ANSWER, 20))),
            // 智识 V【真理之门】：观察 → 全量数据 → 限时演算 → 终局演算（超时真失败）
            new TrialDefinition(AeonPath.ERUDITION, 5, 1, List.of(
                    new TrialStep(TrialStepKind.DEVICE_INSPECT, 0),
                    new TrialStep(TrialStepKind.DEVICE_DATA, 0),
                    new TrialStep(TrialStepKind.DEVICE_TIMED, 60),
                    new TrialStep(TrialStepKind.DEVICE_FINAL, 90))),
            // 同谐 V【寰宇共鸣】：七节点 → 顺序连接 → 稳定 35 秒 → 40 秒竞速
            new TrialDefinition(AeonPath.HARMONY, 5, 1, List.of(
                    new TrialStep(TrialStepKind.NODES_FIND, 7),
                    new TrialStep(TrialStepKind.NODES_ORDER, 7),
                    new TrialStep(TrialStepKind.NODES_SUSTAIN, 35),
                    new TrialStep(TrialStepKind.NODES_RACE, 40)))
);

private TrialDefinitions() {
}

public static Optional<TrialDefinition> find(String pathId, int stage) {
return ALL.stream()
.filter(def -> def.path().id().equals(pathId) && def.stage() == stage)
.findFirst();
}

public static Optional<TrialDefinition> find(AeonPath path, int stage) {
return path == null? Optional.empty(): find(path.id(), stage);
}

public static List<TrialDefinition> all() {
return ALL;
}
}
