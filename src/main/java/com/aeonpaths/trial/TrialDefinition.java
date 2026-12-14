package com.aeonpaths.trial;

import com.aeonpaths.path.AeonPath;

import java.util.List;

/**
 * 升阶试炼定义（数据化，修改书 5.1）：一场试炼 = 命途 + 目标阶段 + 有序环节表。
 * 环节的判定逻辑按 {@link TrialStepKind} 在 TrialService 中实现，
 * 定义本身只携带参数，禁止把 32 场试炼写成散落的事件监听 if/else。
 *
 * 本地化键约定：
 * - 试炼名 trial.aeonpaths.&lt;id&gt;，说明 trial_desc.aeonpaths.&lt;id&gt;
 * - 环节名 trial_step.aeonpaths.&lt;id&gt;.&lt;序号&gt;，目标 trial_obj.aeonpaths.&lt;id&gt;.&lt;序号&gt;
 */
public record TrialDefinition(AeonPath path, int stage, int version, List<TrialStep> steps) {

    /** 环节目标类型。新增类型时在 TrialService 中补齐进入/判定/清理三处。 */
    public enum TrialStepKind {
        /** 站在合适的土地上确认试炼用地（记录锚点）。 */
        ANCHOR,
        /** 在锚点周围建立满足多样性条件的生态环境（服务端实地核查）。 */
        ECOLOGY,
        /** 守护指定生命目标，击退来袭威胁；目标死亡=本环节失败。 */
        PROTECT,
        /** 依次寻找服务端生成的线索物（拾取推进），带方位提示。 */
        TRACK,
        /** 追猎一只会逃逸/反制的试炼猎物，击杀判定；逃逸过久会重新留下踪迹。 */
        HUNT_TARGET,
        /** 生成试炼结构并观察核心（右键核心完成）。 */
        STRUCTURE_INSPECT,
        /** 按要求破坏试炼结构的关键节点（错拆计数，核心锁定）。 */
        STRUCTURE_NODES,
        /** 破坏已暴露的试炼结构核心。 */
        STRUCTURE_CORE,
        /** 抽取并确认一组随机规则（欢愉）。 */
        RULE_DRAW,
        /** 在随机规则约束下抵达终点（规则违反=本环节失败）。 */
        RULE_RUN,
        /** 抵达服务端在远处生成的目标点。 */
        REACH,
        /** 在黑暗（感知受限）中抵达目标点。 */
        DARK_PATH,
        /** 取回关键物品并带回出发点；死亡/离开过远=本环节失败。 */
        RETRIEVE,
        /** 依次收集记忆残片（拾取推进）。 */
        FRAGMENTS,
        /** 按正确顺序使用记忆残片完成拼合（错误只给线索）。 */
        ASSEMBLE,
        /** 抵达回响之地，触发记忆重现。 */
        REENACT,
        /** 生成演算装置并观察核心（右键完成）。 */
        DEVICE_INSPECT,
        /** 逐个拨动装置杠杆收集数据。 */
        DEVICE_DATA,
        /** 把装置杠杆调到目标组合（服务端按实际状态判定）。 */
        DEVICE_SOLVE,
        /** 逐个找到区域内的共鸣节点（靠近判定）。 */
        NODES_FIND,
        /** 逐个交互连接共鸣节点。 */
        NODES_LINK,
        /** 在随机失谐干扰下维持全部节点稳定指定秒数。 */
        NODES_SUSTAIN,
        /** 生态危机：限时清除入侵的害虫（丰饶 III）。 */
        CRISIS,
        /** 共生抉择：二选一，不同选择走不同收尾（丰饶 III）。 */
        CHOICE,
        /** 真假猎物：多个相似目标中识别并攻击真目标（巡猎 III）。 */
        DECOYS,
        /** 连锁顺序：按给定顺序破坏不同类型的节点（毁灭 III）。 */
        STRUCTURE_ORDER,
        /** 限时核心：限时内破坏核心，超时核心重新封闭、本环节计时重来（毁灭 III）。 */
        STRUCTURE_CORE_TIMED,
        /** 抽取双规则（欢愉 III）。 */
        RULE_DRAW2,
        /** 双规则同时生效下抵达终点（欢愉 III）。 */
        RULE_RUN2,
        /** 双规则跑图，中途一条规则被替换（欢愉 III）。 */
        RULE_SHIFT,
        /** 真假标记：多个标记中抵达真标记，走错被送回起点（虚无 III）。 */
        FALSE_MARKS,
        /** 脆弱的证明：携带时不能跳跃/疾跑的取回（虚无 III）。 */
        RETRIEVE_FRAGILE,
        /** 回响回应：抵达回响之地后二选一作出回应（记忆 III）。 */
        REENACT_ANSWER,
        /** 顺序连接：按指定顺序连接共鸣节点（同谐 III）。 */
        NODES_ORDER,
        /** 竞技场建造：在试炼维度平台上生成世界花园（丰饶 IV）。 */
        ARENA_BUILD,
        /** 三规则同场跑图（欢愉 IV）。 */
        RULE_RUN3,
        /** 回响链：依次抵达多个回响之地（记忆 IV）。 */
        ECHO_SEQ,
        /** 限时演算：限时内完成装置演算，超时换题重来（智识 IV）。 */
        DEVICE_TIMED,
        /** 节点竞速：限时内连接全部共鸣节点（同谐 IV）。 */
        NODES_RACE,
        /** 三规则同场 + 半程突变（欢愉 V 终局）。 */
        RULE_SHIFT3,
        /** 终局演算：限时内完成演算，超时直接失败重置本环节（智识 V 终局）。 */
        DEVICE_FINAL
    }

    /** 单个环节：目标类型 + 通用参数（含义随类型，如 ECOLOGY 的核查半径）。 */
    public record TrialStep(TrialStepKind kind, int param) {
    }

    public String id() {
        return path.id() + "_" + stage;
    }

    public String nameKey() {
        return "trial.aeonpaths." + id();
    }

    public String descKey() {
        return "trial_desc.aeonpaths." + id();
    }

    public String stepNameKey(int stepIndex) {
        return "trial_step.aeonpaths." + id() + "." + stepIndex;
    }

    public String stepObjectiveKey(int stepIndex) {
        return "trial_obj.aeonpaths." + id() + "." + stepIndex;
    }

    public TrialStep step(int stepIndex) {
        return steps.get(stepIndex);
    }

    public int stepCount() {
        return steps.size();
    }
}
