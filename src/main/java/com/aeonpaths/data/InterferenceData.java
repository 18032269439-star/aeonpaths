package com.aeonpaths.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.ArrayList;
import java.util.List;

/**
 * V0.5 世界干涉数据（独立附件，仅服务端使用）：
 * 待确认的预览、正在分批执行的操作队列与原件记录（用于撤销/回滚）、
 * 上一次操作的撤销存档、记忆·历史重现的区域快照、正在维持的领域。
 *
 * 编码约定：
 * - pendingOp："abilityId;dimension;x;y;z;expiryTick"
 * - opQueue / lastUndo / snapshot 条目："x;y;z;blockId"
 * - domains 条目："abilityId;dimension;x;y;z;radius;expiryTick"
 * 操作状态随存档持久化：玩家中途下线，操作会在重新上线后继续执行（可中断恢复）。
 */
public class InterferenceData {
    public String pendingOp = "";
    public String activeKind = "";
    public String activeDim = "";
    public List<String> opQueue = new ArrayList<>();
    public List<String> opOriginals = new ArrayList<>();
    public int opTotal = 0;
    public String lastUndoDim = "";
    public long lastUndoExpiry = 0;
    public List<String> lastUndo = new ArrayList<>();
    public String snapshotDim = "";
    public String snapshotCenter = "";
    public List<String> snapshot = new ArrayList<>();
    public List<String> domains = new ArrayList<>();

    public static final Codec<InterferenceData> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.optionalFieldOf("pending", "").forGetter(d -> d.pendingOp),
            Codec.STRING.optionalFieldOf("active_kind", "").forGetter(d -> d.activeKind),
            Codec.STRING.optionalFieldOf("active_dim", "").forGetter(d -> d.activeDim),
            Codec.STRING.listOf().optionalFieldOf("op_queue", List.of()).forGetter(d -> d.opQueue),
            Codec.STRING.listOf().optionalFieldOf("op_originals", List.of()).forGetter(d -> d.opOriginals),
            Codec.INT.optionalFieldOf("op_total", 0).forGetter(d -> d.opTotal),
            Codec.STRING.optionalFieldOf("undo_dim", "").forGetter(d -> d.lastUndoDim),
            Codec.LONG.optionalFieldOf("undo_expiry", 0L).forGetter(d -> d.lastUndoExpiry),
            Codec.STRING.listOf().optionalFieldOf("undo", List.of()).forGetter(d -> d.lastUndo),
            Codec.STRING.optionalFieldOf("snapshot_dim", "").forGetter(d -> d.snapshotDim),
            Codec.STRING.optionalFieldOf("snapshot_center", "").forGetter(d -> d.snapshotCenter),
            Codec.STRING.listOf().optionalFieldOf("snapshot", List.of()).forGetter(d -> d.snapshot),
            Codec.STRING.listOf().optionalFieldOf("domains", List.of()).forGetter(d -> d.domains)
    ).apply(instance, (pending, activeKind, activeDim, queue, originals, total, undoDim, undoExpiry,
                       undo, snapDim, snapCenter, snapshot, domains) -> {
        InterferenceData data = new InterferenceData();
        data.pendingOp = pending;
        data.activeKind = activeKind;
        data.activeDim = activeDim;
        data.opQueue = new ArrayList<>(queue);
        data.opOriginals = new ArrayList<>(originals);
        data.opTotal = total;
        data.lastUndoDim = undoDim;
        data.lastUndoExpiry = undoExpiry;
        data.lastUndo = new ArrayList<>(undo);
        data.snapshotDim = snapDim;
        data.snapshotCenter = snapCenter;
        data.snapshot = new ArrayList<>(snapshot);
        data.domains = new ArrayList<>(domains);
        return data;
    }));
}
