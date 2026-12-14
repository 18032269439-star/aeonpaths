package com.aeonpaths.ability;

import com.aeonpaths.AeonPaths;
import com.aeonpaths.data.InterferenceData;
import com.aeonpaths.data.PlayerPathData;
import com.aeonpaths.service.PathService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.CaveVines;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * V0.5 世界干涉引擎（项目书第十章）：
 * 所有干涉权能统一走「预览 → 二次确认 → 分批执行」流程，并支持中断与撤销（回滚）：
 * - 第一次释放 = 预览：以释放位置为中心计算影响范围与预计变更数，粒子勾勒边界，
 *   对照当前阶段方块预算（16/64/256/1024/4096）校验，15 秒内有效，免费；
 * - 第二次释放同一权能 = 确认：通过冷却/负荷/资源校验后结算并开始执行；
 * - 方块操作分批执行（每 tick 至多 64 块），跳过未加载区块（区块加载预算）；
 *   执行状态随存档持久化，玩家下线重连后继续；
 * - 执行中再次释放同一权能 = 中断（已变更部分保留，可撤销）；
 * - 潜行释放任一干涉权能（历史重现除外）= 撤销上一次操作（10 分钟内，
 *   把变更过的方块按原件记录分批恢复；撤销本身也会留下新的原件记录，可再撤销回来）；
 * - 记忆·历史重现：潜行释放 = 记录当前区域快照，普通释放经预览确认后恢复快照；
 * - 领域类干涉在确认后即时展开，按秒结算持续效果，到期自动消散。
 * 每次操作的开始/完成/中断/撤销都写入服务器日志（操作日志）。
 * 以上预算与分批均为技术安全措施，不是世界观限制（项目书第十章）。
 */
public final class InterferenceService {

    public enum Result {
        /** 已确认，调用方应结算负荷/资源/冷却 */
        CHARGE,
        /** 已处理，不收费 */
        FREE,
        /** 失败（原因已发送），不收费 */
        FAIL
    }

    private static final Set<PathAbility> BLOCK_OPS = EnumSet.of(
            PathAbility.ABUNDANCE_EXPAND, PathAbility.DESTRUCTION_COLLAPSE, PathAbility.DESTRUCTION_RUIN,
            PathAbility.ELATION_TERRAIN, PathAbility.NIHILITY_ZONE, PathAbility.REMEMBRANCE_RESTORE,
            PathAbility.ERUDITION_RESTRUCTURE);
    private static final Set<PathAbility> DOMAINS = EnumSet.of(
            PathAbility.ABUNDANCE_DOMAIN, PathAbility.ABUNDANCE_LUSH, PathAbility.HUNT_DOMAIN, PathAbility.ELATION_STAGE,
            PathAbility.NIHILITY_DOMAIN, PathAbility.REMEMBRANCE_DOMAIN, PathAbility.ERUDITION_NETWORK,
            PathAbility.HARMONY_DOMAIN, PathAbility.HARMONY_CONCERT,
            PathAbility.ELATION_EMISSARY, PathAbility.HARMONY_EMISSARY);
    /** 每 tick 分批处理的方块上限。 */
    private static final int BATCH_PER_TICK = 64;
    /** 预览有效期（tick）。 */
    private static final long PREVIEW_TICKS = 300;
    /** 撤销存档保留期（tick，10 分钟）。 */
    private static final long UNDO_TICKS = 12000;

    private InterferenceService() {
    }

    public static boolean isInterference(PathAbility ability) {
        return BLOCK_OPS.contains(ability) || DOMAINS.contains(ability)
                || ability == PathAbility.HUNT_MARKZONE;
    }

    // ================= 释放流程 =================

    public static Result handle(ServerPlayer player, PlayerPathData data, PathAbility ability) {
        InterferenceData idata = PathService.interference(player);
        long now = player.level().getGameTime();

        if (player.isShiftKeyDown()) {
            if (ability == PathAbility.REMEMBRANCE_RESTORE) {
                recordSnapshot(player, data, idata);
                return Result.FREE;
            }
            return startUndo(player, idata, now) ? Result.FREE : Result.FAIL;
        }

        if (!idata.activeKind.isEmpty()) {
            if (idata.activeKind.equals(ability.id())) {
                cancelOp(player, idata, now);
                return Result.FREE;
            }
            AbilityService.error(player, "error.aeonpaths.op_running",
                    idata.opOriginals.size(), idata.opTotal);
            return Result.FAIL;
        }

        String[] pending = parsePending(idata);
        if (pending != null && now <= Long.parseLong(pending[5])) {
            if (pending[0].equals(ability.id())) {
                return confirm(player, data, ability, idata, pending, now);
            }
        }
        idata.pendingOp = "";
        return preview(player, data, ability, idata, now);
    }

    private static String[] parsePending(InterferenceData idata) {
        if (idata.pendingOp.isEmpty()) {
            return null;
        }
        String[] parts = idata.pendingOp.split(";");
        return parts.length >= 6 ? parts : null;
    }

    private static Result preview(ServerPlayer player, PlayerPathData data, PathAbility ability,
                                  InterferenceData idata, long now) {
        long readyAt = data.ability.cooldowns.getOrDefault(ability.id(), 0L);
        if (now < readyAt) {
            AbilityService.error(player, "error.aeonpaths.ability_cooldown", (readyAt - now + 19) / 20);
            return Result.FAIL;
        }
        BlockPos center = player.blockPosition();
        String dim = player.level().dimension().location().toString();
        int stage = data.stage().index();

        if (DOMAINS.contains(ability)) {
            int radius = empoweredRadius(player, domainRadius(ability));
            setPending(idata, ability, dim, center, now);
            ring(player, center, radius, ability);
            player.displayClientMessage(Component.translatable("message.aeonpaths.preview_domain",
                    Component.translatable(ability.nameKey()), radius), false);
            return Result.FREE;
        }
        if (ability == PathAbility.HUNT_MARKZONE) {
            int radius = empoweredRadius(player, radiusFor(ability, stage));
            int count = monstersIn(player.serverLevel(), center, radius).size();
            if (count == 0) {
                AbilityService.error(player, "error.aeonpaths.op_no_targets");
                return Result.FAIL;
            }
            setPending(idata, ability, dim, center, now);
            ring(player, center, radius, ability);
            player.displayClientMessage(Component.translatable("message.aeonpaths.preview_entities",
                    Component.translatable(ability.nameKey()), radius, count), false);
            return Result.FREE;
        }
        // 方块操作
        if (ability == PathAbility.REMEMBRANCE_RESTORE) {
            if (idata.snapshot.isEmpty()) {
                AbilityService.error(player, "error.aeonpaths.snapshot_none");
                return Result.FAIL;
            }
            if (!idata.snapshotDim.equals(dim)) {
                AbilityService.error(player, "error.aeonpaths.snapshot_dim");
                return Result.FAIL;
            }
        }
        int radius = empoweredRadius(player, radiusFor(ability, stage));
        List<String> changes = buildChanges(player, ability, player.serverLevel(), center, radius, idata);
        if (changes.isEmpty()) {
            AbilityService.error(player, "error.aeonpaths.op_nothing");
            return Result.FAIL;
        }
        int budget = empoweredBudget(player, data);
        if (changes.size() > budget) {
            AbilityService.error(player, "error.aeonpaths.budget_exceeded", changes.size(), budget);
            return Result.FAIL;
        }
        setPending(idata, ability, dim, center, now);
        ring(player, center, radius, ability);
        player.displayClientMessage(Component.translatable("message.aeonpaths.preview",
                Component.translatable(ability.nameKey()), radius, changes.size(), budget), false);
        return Result.FREE;
    }

    private static void setPending(InterferenceData idata, PathAbility ability, String dim,
                                   BlockPos center, long now) {
        idata.pendingOp = ability.id() + ";" + dim + ";" + center.getX() + ";" + center.getY()
                + ";" + center.getZ() + ";" + (now + PREVIEW_TICKS);
    }

    private static Result confirm(ServerPlayer player, PlayerPathData data, PathAbility ability,
                                  InterferenceData idata, String[] pending, long now) {
        long readyAt = data.ability.cooldowns.getOrDefault(ability.id(), 0L);
        if (now < readyAt) {
            AbilityService.error(player, "error.aeonpaths.ability_cooldown", (readyAt - now + 19) / 20);
            return Result.FAIL;
        }
        if (data.effectiveLoad() < AbilityService.effectiveLoadCost(player, ability)) {
            AbilityService.error(player, "error.aeonpaths.ability_no_load");
            return Result.FAIL;
        }
        if (data.pathResource < AbilityService.effectiveResourceCost(player, ability)) {
            AbilityService.error(player, "error.aeonpaths.ability_no_resource",
                    Component.translatable(ability.path().resourceKey()));
            return Result.FAIL;
        }
        ServerLevel level = levelOf(player.getServer(), pending[1]);
        if (level == null) {
            idata.pendingOp = "";
            return Result.FAIL;
        }
        BlockPos center = new BlockPos(Integer.parseInt(pending[2]), Integer.parseInt(pending[3]),
                Integer.parseInt(pending[4]));
        int stage = data.stage().index();

        if (DOMAINS.contains(ability)) {
            boolean sameKind = idata.domains.stream().anyMatch(d -> d.startsWith(ability.id() + ";"));
            if (!sameKind && idata.domains.size() >= 2) {
                AbilityService.error(player, "error.aeonpaths.domain_limit");
                return Result.FAIL;
            }
            int radius = empoweredRadius(player, domainRadius(ability));
            long duration = domainDuration(ability);
            idata.domains.removeIf(d -> d.startsWith(ability.id() + ";"));
            idata.domains.add(ability.id() + ";" + pending[1] + ";" + center.getX() + ";" + center.getY()
                    + ";" + center.getZ() + ";" + radius + ";" + (now + duration));
            idata.pendingOp = "";
            player.displayClientMessage(Component.translatable("message.aeonpaths.domain_started",
                    Component.translatable(ability.nameKey()), radius), false);
            AeonPaths.LOGGER.info("[AeonPaths] {} started domain {} at {} (r={})",
                    player.getGameProfile().getName(), ability.id(), center, radius);
            if (ability == PathAbility.ABUNDANCE_LUSH) {
                // 繁茂赐福：领域落成即改造地表（覆苔生花、杜鹃成树、垂落发光浆果藤）
                lushInitialTransform(player, level, center, radius);
            }
            if (stage >= 5) {
                // V0.7：阶段五展开领域计入注视资格所需的宏大世界事件
                com.aeonpaths.service.EventService.markGrandAct(player);
            }
            return Result.CHARGE;
        }
        if (ability == PathAbility.HUNT_MARKZONE) {
            int radius = empoweredRadius(player, radiusFor(ability, stage));
            List<Monster> targets = monstersIn(level, center, radius);
            for (Monster monster : targets) {
                monster.addEffect(new MobEffectInstance(MobEffects.GLOWING, 1200, 0, false, false));
                monster.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 200, 0, false, false));
            }
            idata.pendingOp = "";
            player.displayClientMessage(Component.translatable("message.aeonpaths.markzone_done",
                    targets.size()), false);
            AeonPaths.LOGGER.info("[AeonPaths] {} marked {} targets at {}",
                    player.getGameProfile().getName(), targets.size(), center);
            return Result.CHARGE;
        }
        List<String> changes = buildChanges(player, ability, level, center,
                empoweredRadius(player, radiusFor(ability, stage)), idata);
        if (changes.isEmpty()) {
            idata.pendingOp = "";
            AbilityService.error(player, "error.aeonpaths.op_nothing");
            return Result.FAIL;
        }
        idata.activeKind = ability.id();
        idata.activeDim = pending[1];
        idata.opQueue = new ArrayList<>(changes);
        idata.opOriginals = new ArrayList<>();
        idata.opTotal = changes.size();
        idata.pendingOp = "";
        player.displayClientMessage(Component.translatable("message.aeonpaths.op_started",
                Component.translatable(ability.nameKey()), changes.size()), false);
        AeonPaths.LOGGER.info("[AeonPaths] {} started interference {} at {} ({} blocks)",
                player.getGameProfile().getName(), ability.id(), center, changes.size());
        return Result.CHARGE;
    }

    // ================= 分批执行 / 中断 / 撤销 =================

    /** 每 tick 调用：推进正在执行的操作（至多 64 块/tick）。 */
    public static void processActiveOp(ServerPlayer player) {
        InterferenceData idata = PathService.interference(player);
        if (idata.activeKind.isEmpty()) {
            return;
        }
        ServerLevel level = levelOf(player.getServer(), idata.activeDim);
        if (level == null) {
            return;
        }
        int processed = 0;
        while (processed < BATCH_PER_TICK && !idata.opQueue.isEmpty()) {
            String entry = idata.opQueue.remove(idata.opQueue.size() - 1);
            processed++;
            String[] parts = entry.split(";");
            if (parts.length < 4) {
                continue;
            }
            BlockPos pos = new BlockPos(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]),
                    Integer.parseInt(parts[2]));
            if (!level.hasChunkAt(pos)) {
                continue; // 区块加载预算：未加载区块直接跳过，不强制加载
            }
            if (level.getBlockEntity(pos) != null) {
                continue; // 安全（1.6.1 审查修复）：不触碰带方块实体的位置——保护容器内容，
                // 也防止撤销/恢复覆盖操作之后被放置的方块实体
            }
            String currentId = blockId(level.getBlockState(pos).getBlock());
            if (currentId.equals(parts[3])) {
                continue;
            }
            idata.opOriginals.add(parts[0] + ";" + parts[1] + ";" + parts[2] + ";" + currentId);
            level.setBlock(pos, blockById(parts[3]).defaultBlockState(), 2);
        }
        if (!idata.opQueue.isEmpty()) {
            return;
        }
        // 执行完毕：原件记录转为撤销存档
        boolean wasUndo = idata.activeKind.equals("undo");
        int changed = idata.opOriginals.size();
        idata.lastUndo = new ArrayList<>(idata.opOriginals);
        idata.lastUndoDim = idata.activeDim;
        idata.lastUndoExpiry = level.getGameTime() + UNDO_TICKS;
        AeonPaths.LOGGER.info("[AeonPaths] {} finished interference {} ({} blocks changed)",
                player.getGameProfile().getName(), idata.activeKind, changed);
        if (!wasUndo) {
            // V0.7：宏大干涉（≥512 块）记入事件，并进行星神注视判定
            com.aeonpaths.service.EventService.onInterferenceComplete(player, changed);
        }
        player.displayClientMessage(Component.translatable(
                wasUndo ? "message.aeonpaths.undo_complete" : "message.aeonpaths.op_complete",
                wasUndo ? changed : Component.translatable(abilityNameKey(idata.activeKind)), changed), false);
        idata.activeKind = "";
        idata.activeDim = "";
        idata.opOriginals = new ArrayList<>();
        idata.opTotal = 0;
    }

    private static String abilityNameKey(String abilityId) {
        if ("undo".equals(abilityId)) {
            return "ability.aeonpaths.undo_op";
        }
        return PathAbility.byId(abilityId).map(PathAbility::nameKey).orElse("ability.aeonpaths.unknown");
    }

    private static void cancelOp(ServerPlayer player, InterferenceData idata, long now) {
        int changed = idata.opOriginals.size();
        idata.lastUndo = new ArrayList<>(idata.opOriginals);
        idata.lastUndoDim = idata.activeDim;
        idata.lastUndoExpiry = now + UNDO_TICKS;
        AeonPaths.LOGGER.info("[AeonPaths] {} interrupted interference {} ({}/{})",
                player.getGameProfile().getName(), idata.activeKind, changed, idata.opTotal);
        player.displayClientMessage(Component.translatable("message.aeonpaths.op_cancelled",
                Component.translatable(abilityNameKey(idata.activeKind)), changed, idata.opTotal), false);
        idata.activeKind = "";
        idata.activeDim = "";
        idata.opQueue = new ArrayList<>();
        idata.opOriginals = new ArrayList<>();
        idata.opTotal = 0;
    }

    private static boolean startUndo(ServerPlayer player, InterferenceData idata, long now) {
        if (!idata.activeKind.isEmpty()) {
            AbilityService.error(player, "error.aeonpaths.op_running",
                    idata.opOriginals.size(), idata.opTotal);
            return false;
        }
        if (idata.lastUndo.isEmpty() || now > idata.lastUndoExpiry) {
            idata.lastUndo = new ArrayList<>();
            AbilityService.error(player, "error.aeonpaths.undo_none");
            return false;
        }
        idata.activeKind = "undo";
        idata.activeDim = idata.lastUndoDim;
        idata.opQueue = new ArrayList<>(idata.lastUndo);
        idata.opOriginals = new ArrayList<>();
        idata.opTotal = idata.opQueue.size();
        idata.lastUndo = new ArrayList<>();
        player.displayClientMessage(Component.translatable("message.aeonpaths.undo_started",
                idata.opTotal), false);
        AeonPaths.LOGGER.info("[AeonPaths] {} started undo ({} blocks)",
                player.getGameProfile().getName(), idata.opTotal);
        return true;
    }

    // ================= 历史快照（记忆·历史重现） =================

    private static void recordSnapshot(ServerPlayer player, PlayerPathData data, InterferenceData idata) {
        int half = data.stage().index() >= 5 ? 5 : data.stage().index() >= 4 ? 4 : 3;
        BlockPos center = player.blockPosition();
        ServerLevel level = player.serverLevel();
        List<String> entries = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-half, -half, -half),
                center.offset(half, half, half))) {
            entries.add(pos.getX() + ";" + pos.getY() + ";" + pos.getZ() + ";"
                    + blockId(level.getBlockState(pos).getBlock()));
        }
        idata.snapshot = entries;
        idata.snapshotDim = level.dimension().location().toString();
        idata.snapshotCenter = center.getX() + ";" + center.getY() + ";" + center.getZ();
        player.displayClientMessage(Component.translatable("message.aeonpaths.snapshot_recorded",
                entries.size(), half), false);
        AeonPaths.LOGGER.info("[AeonPaths] {} recorded history snapshot at {} ({} blocks)",
                player.getGameProfile().getName(), center, entries.size());
    }

    // ================= 变更清单构建 =================

    private static final Set<Block> EXPANDABLE = Set.of(Blocks.DIRT, Blocks.STONE, Blocks.GRAVEL,
            Blocks.SAND, Blocks.RED_SAND, Blocks.COARSE_DIRT, Blocks.ROOTED_DIRT);
    private static final List<String> FLORA = List.of("minecraft:short_grass", "minecraft:dandelion",
            "minecraft:poppy", "minecraft:oxeye_daisy", "minecraft:cornflower", "minecraft:azure_bluet");
    private static final List<String> TERRAIN_PALETTE = List.of("minecraft:pink_wool", "minecraft:lime_wool",
            "minecraft:cyan_wool", "minecraft:pumpkin", "minecraft:melon", "minecraft:hay_block",
            "minecraft:note_block", "minecraft:grass_block");
    private static final Set<Block> LIGHT_BLOCKS = Set.of(Blocks.TORCH, Blocks.WALL_TORCH, Blocks.LANTERN,
            Blocks.SOUL_LANTERN, Blocks.SOUL_TORCH, Blocks.SOUL_WALL_TORCH, Blocks.GLOWSTONE,
            Blocks.SEA_LANTERN, Blocks.SHROOMLIGHT, Blocks.END_ROD, Blocks.JACK_O_LANTERN,
            Blocks.REDSTONE_LAMP, Blocks.CAMPFIRE, Blocks.SOUL_CAMPFIRE);
    private static final Map<Block, String> RESTRUCTURE_RULES = Map.of(
            Blocks.STONE, "minecraft:stone_bricks",
            Blocks.COBBLESTONE, "minecraft:stone",
            Blocks.SAND, "minecraft:sandstone",
            Blocks.RED_SAND, "minecraft:red_sandstone",
            Blocks.NETHERRACK, "minecraft:nether_bricks");

    private static List<String> buildChanges(ServerPlayer player, PathAbility ability, ServerLevel level,
                                             BlockPos center, int radius, InterferenceData idata) {
        List<String> changes = new ArrayList<>();
        switch (ability) {
            case ABUNDANCE_EXPAND -> {
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (dx * dx + dz * dz > radius * radius) {
                            continue;
                        }
                        BlockPos top = topBlock(level, center, dx, dz);
                        if (top == null) {
                            continue;
                        }
                        Block block = level.getBlockState(top).getBlock();
                        if (EXPANDABLE.contains(block)) {
                            changes.add(entry(top, "minecraft:grass_block"));
                        } else if (block == Blocks.GRASS_BLOCK && level.getBlockState(top.above()).isAir()
                                && player.getRandom().nextFloat() < 0.25f) {
                            changes.add(entry(top.above(),
                                    FLORA.get(player.getRandom().nextInt(FLORA.size()))));
                        }
                    }
                }
            }
            case ELATION_TERRAIN -> {
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (dx * dx + dz * dz > radius * radius) {
                            continue;
                        }
                        BlockPos top = topBlock(level, center, dx, dz);
                        if (top == null) {
                            continue;
                        }
                        BlockState state = level.getBlockState(top);
                        if (state.getBlock() == Blocks.BEDROCK || state.hasBlockEntity()) {
                            continue;
                        }
                        String next = TERRAIN_PALETTE.get(player.getRandom().nextInt(TERRAIN_PALETTE.size()));
                        if (!next.equals(blockId(state.getBlock()))) {
                            changes.add(entry(top, next));
                        }
                    }
                }
            }
            case DESTRUCTION_COLLAPSE, DESTRUCTION_RUIN -> {
                float maxHardness = ability == PathAbility.DESTRUCTION_RUIN ? 50.0f : 25.0f;
                for (BlockPos pos : BlockPos.betweenClosed(center.offset(-radius, -radius, -radius),
                        center.offset(radius, radius, radius))) {
                    if (pos.distSqr(center) > (double) radius * radius) {
                        continue;
                    }
                    BlockState state = level.getBlockState(pos);
                    if (state.isAir() || state.hasBlockEntity()) {
                        continue;
                    }
                    float hardness = state.getDestroySpeed(level, pos);
                    if (hardness >= 0 && hardness <= maxHardness) {
                        changes.add(entry(pos, "minecraft:air"));
                    }
                }
            }
            case NIHILITY_ZONE -> {
                for (BlockPos pos : BlockPos.betweenClosed(center.offset(-radius, -radius, -radius),
                        center.offset(radius, radius, radius))) {
                    if (pos.distSqr(center) > (double) radius * radius) {
                        continue;
                    }
                    BlockState lightState = level.getBlockState(pos);
                    if (LIGHT_BLOCKS.contains(lightState.getBlock()) && !lightState.hasBlockEntity()) {
                        changes.add(entry(pos, "minecraft:air"));
                    }
                }
            }
            case ERUDITION_RESTRUCTURE -> {
                for (BlockPos pos : BlockPos.betweenClosed(center.offset(-radius, -radius, -radius),
                        center.offset(radius, radius, radius))) {
                    if (pos.distSqr(center) > (double) radius * radius) {
                        continue;
                    }
                    String next = RESTRUCTURE_RULES.get(level.getBlockState(pos).getBlock());
                    if (next != null) {
                        changes.add(entry(pos, next));
                    }
                }
            }
            case REMEMBRANCE_RESTORE -> {
                for (String snapshotEntry : idata.snapshot) {
                    String[] parts = snapshotEntry.split(";");
                    if (parts.length < 4) {
                        continue;
                    }
                    BlockPos pos = new BlockPos(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]),
                            Integer.parseInt(parts[2]));
                    if (!blockId(level.getBlockState(pos).getBlock()).equals(parts[3])) {
                        changes.add(snapshotEntry);
                    }
                }
            }
            default -> {
            }
        }
        return changes;
    }

    private static String entry(BlockPos pos, String blockId) {
        return pos.getX() + ";" + pos.getY() + ";" + pos.getZ() + ";" + blockId;
    }

    private static BlockPos topBlock(ServerLevel level, BlockPos center, int dx, int dz) {
        for (int dy = 8; dy >= -8; dy--) {
            BlockPos pos = center.offset(dx, dy, dz);
            if (!level.getBlockState(pos).isAir()) {
                return pos;
            }
        }
        return null;
    }

    // ================= 领域 =================

    private static int domainRadius(PathAbility ability) {
        return switch (ability) {
            case ELATION_STAGE -> 10;
            case ERUDITION_NETWORK, HARMONY_DOMAIN -> 14;
            case HARMONY_CONCERT -> 18;
            case ELATION_EMISSARY -> 20;
            case HARMONY_EMISSARY -> 24;
            default -> 12;
        };
    }

    private static long domainDuration(PathAbility ability) {
        return switch (ability) {
            case HARMONY_CONCERT -> 9000;
            case ELATION_EMISSARY, HARMONY_EMISSARY -> 12000;
            default -> 6000;
        };
    }

    /** V0.8：注视余辉期间，干涉半径 ×1.5、方块预算 ×2。 */
    private static int empoweredRadius(ServerPlayer player, int base) {
        return com.aeonpaths.service.EventService.isEmpowered(player)
                ? (int) Math.ceil(base * 1.5) : base;
    }

    private static int empoweredBudget(ServerPlayer player, PlayerPathData data) {
        return com.aeonpaths.service.EventService.isEmpowered(player)
                ? data.stage().blockBudget() * 2 : data.stage().blockBudget();
    }

    /** V0.8 令使权能用：跳过预览/确认/预算，直接启动一个方块干涉操作（仍分批执行、可中断可撤销）。 */
    public static boolean startDirect(ServerPlayer player, PathAbility ability, int radius) {
        return startDirect(player, ability, radius, false);
    }

    public static boolean startDirect(ServerPlayer player, PathAbility ability, int radius, boolean silent) {
        InterferenceData idata = PathService.interference(player);
        if (!idata.activeKind.isEmpty()) {
            if (!silent) {
                AbilityService.error(player, "error.aeonpaths.op_running",
                        idata.opOriginals.size(), idata.opTotal);
            }
            return false;
        }
        ServerLevel level = player.serverLevel();
        if (ability == PathAbility.REMEMBRANCE_RESTORE
                && !idata.snapshotDim.equals(level.dimension().location().toString())) {
            return false; // 快照不在当前维度（静默失败，令使时光倒流的其他效果照常）
        }
        BlockPos center = player.blockPosition();
        List<String> changes = buildChanges(player, ability, level, center, radius, idata);
        if (changes.isEmpty()) {
            if (!silent) {
                AbilityService.error(player, "error.aeonpaths.op_nothing");
            }
            return false;
        }
        idata.activeKind = ability.id();
        idata.activeDim = level.dimension().location().toString();
        idata.opQueue = new ArrayList<>(changes);
        idata.opOriginals = new ArrayList<>();
        idata.opTotal = changes.size();
        player.displayClientMessage(Component.translatable("message.aeonpaths.op_started",
                Component.translatable(ability.nameKey()), changes.size()), false);
        AeonPaths.LOGGER.info("[AeonPaths] {} started direct interference {} at {} ({} blocks)",
                player.getGameProfile().getName(), ability.id(), center, changes.size());
        return true;
    }

    /** 每秒调用：结算玩家名下领域的持续效果与到期消散。 */
    public static void processDomains(ServerPlayer player) {
        InterferenceData idata = PathService.interference(player);
        if (idata.domains.isEmpty()) {
            return;
        }
        long now = player.level().getGameTime();
        List<String> remaining = new ArrayList<>();
        for (String entry : idata.domains) {
            String[] parts = entry.split(";");
            if (parts.length < 7) {
                continue;
            }
            PathAbility ability = PathAbility.byId(parts[0]).orElse(null);
            if (ability == null) {
                continue;
            }
            if (now >= Long.parseLong(parts[6])) {
                player.displayClientMessage(Component.translatable("message.aeonpaths.domain_ended",
                        Component.translatable(ability.nameKey())), false);
                AeonPaths.LOGGER.info("[AeonPaths] domain {} of {} expired",
                        ability.id(), player.getGameProfile().getName());
                continue;
            }
            remaining.add(entry);
            ServerLevel level = levelOf(player.getServer(), parts[1]);
            if (level == null || level != player.level()) {
                continue;
            }
            BlockPos center = new BlockPos(Integer.parseInt(parts[2]), Integer.parseInt(parts[3]),
                    Integer.parseInt(parts[4]));
            int radius = Integer.parseInt(parts[5]);
            applyDomainEffects(player, ability, level, center, radius, now);
            ringParticles(level, center, radius, ability);
        }
        idata.domains.clear();
        idata.domains.addAll(remaining);
    }

    // ================= 繁茂赐福（1.9.0 用户拍板：时效型，疯长一阵、植被留下） =================

    private static final List<Block> LUSH_FLORA = List.of(Blocks.SHORT_GRASS, Blocks.FERN,
            Blocks.DANDELION, Blocks.POPPY, Blocks.OXEYE_DAISY, Blocks.CORNFLOWER,
            Blocks.AZURE_BLUET, Blocks.RED_TULIP, Blocks.LILY_OF_THE_VALLEY);

    /** 找一列的地表：以领域中心高度为基准上下扫描第一个非空气方块（与织毯同口径）。 */
    private static BlockPos lushSurface(ServerLevel level, BlockPos center, int x, int z) {
        for (int dy = 6; dy >= -10; dy--) {
            BlockPos pos = new BlockPos(x, center.getY() + dy, z);
            if (!level.getBlockState(pos).isAir()) {
                return pos;
            }
        }
        return null;
    }

    /** 繁茂赐福·落地生根：领域落成时的一次性地表改造。植被在领域消散后保留。 */
    private static void lushInitialTransform(ServerPlayer player, ServerLevel level, BlockPos center, int radius) {
        RandomSource rand = player.getRandom();
        int trees = 0;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz > radius * radius) {
                    continue;
                }
                BlockPos surface = lushSurface(level, center, center.getX() + dx, center.getZ() + dz);
                if (surface == null) {
                    continue;
                }
                Block ground = level.getBlockState(surface).getBlock();
                // 浅水水面：探出一片大垂滴叶
                if (ground == Blocks.WATER) {
                    BlockPos below = surface.below();
                    if (level.getBlockState(surface.above()).isAir()
                            && level.getBlockState(below).isSolidRender(level, below)
                            && rand.nextFloat() < 0.3f) {
                        level.setBlock(surface, Blocks.BIG_DRIPLEAF.defaultBlockState(), 2);
                    }
                    continue;
                }
                if (ground == Blocks.DIRT || ground == Blocks.COARSE_DIRT || ground == Blocks.ROOTED_DIRT
                        || ground == Blocks.GRAVEL || ground == Blocks.SAND) {
                    ground = rand.nextFloat() < 0.15f ? Blocks.MOSS_BLOCK : Blocks.GRASS_BLOCK;
                    level.setBlock(surface, ground.defaultBlockState(), 2);
                } else if (ground == Blocks.STONE && rand.nextFloat() < 0.25f) {
                    ground = Blocks.MOSS_BLOCK;
                    level.setBlock(surface, ground.defaultBlockState(), 2);
                } else if (ground == Blocks.GRASS_BLOCK && rand.nextFloat() < 0.08f) {
                    ground = Blocks.MOSS_BLOCK;
                    level.setBlock(surface, ground.defaultBlockState(), 2);
                }
                if (ground != Blocks.GRASS_BLOCK && ground != Blocks.MOSS_BLOCK) {
                    continue;
                }
                BlockPos above = surface.above();
                if (!level.getBlockState(above).isAir()) {
                    continue;
                }
                float roll = rand.nextFloat();
                if (roll < 0.10f && trees < 2 && dx * dx + dz * dz > 9
                        && growAzaleaTree(level, surface, rand)) {
                    trees++;
                    continue;
                }
                if (roll < 0.45f) {
                    float pick = rand.nextFloat();
                    Block flora = pick < 0.28f ? Blocks.MOSS_CARPET
                            : pick < 0.34f ? Blocks.AZALEA
                            : pick < 0.39f ? Blocks.FLOWERING_AZALEA
                            : LUSH_FLORA.get(rand.nextInt(LUSH_FLORA.size()));
                    level.setBlock(above, flora.defaultBlockState(), 2);
                }
            }
        }
        AeonPaths.LOGGER.info("[AeonPaths] lush blessing transformed the land at {} (r={}, {} azalea trees)",
                center, radius, trees);
    }

    /** 长一棵小杜鹃树：橡木干＋杜鹃树冠，冠下垂发光浆果藤、点孢子花。空间不足时放弃并返回 false。 */
    private static boolean growAzaleaTree(ServerLevel level, BlockPos surface, RandomSource rand) {
        int height = 3 + rand.nextInt(2);
        for (int i = 1; i <= height; i++) {
            BlockState s = level.getBlockState(surface.offset(0, i, 0));
            if (!s.isAir() && s.getBlock() != Blocks.SHORT_GRASS && s.getBlock() != Blocks.MOSS_CARPET) {
                return false;
            }
        }
        for (int i = 1; i <= height; i++) {
            level.setBlock(surface.offset(0, i, 0), Blocks.OAK_LOG.defaultBlockState(), 2);
        }
        List<BlockPos> leaves = new ArrayList<>();
        for (int dy = height - 1; dy <= height + 1; dy++) {
            int r = dy == height + 1 ? 1 : 2;
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.abs(dx) == r && Math.abs(dz) == r && (dy == height + 1 || rand.nextFloat() < 0.6f)) {
                        continue;
                    }
                    BlockPos pos = surface.offset(dx, dy, dz);
                    if (level.getBlockState(pos).isAir()) {
                        Block leaf = rand.nextFloat() < 0.3f ? Blocks.FLOWERING_AZALEA_LEAVES : Blocks.AZALEA_LEAVES;
                        level.setBlock(pos, leaf.defaultBlockState(), 2);
                        leaves.add(pos);
                    }
                }
            }
        }
        // 冠下垂落发光浆果藤（至多 3 串）与一朵孢子花
        int vines = 0;
        boolean blossom = false;
        for (BlockPos leaf : leaves) {
            BlockPos below = leaf.below();
            if (!level.getBlockState(below).isAir()) {
                continue;
            }
            if (!blossom && rand.nextFloat() < 0.25f) {
                level.setBlock(below, Blocks.SPORE_BLOSSOM.defaultBlockState(), 2);
                blossom = true;
                continue;
            }
            if (vines >= 3) {
                continue;
            }
            int len = 1 + rand.nextInt(3);
            boolean berries = rand.nextFloat() < 0.6f;
            for (int i = 0; i < len; i++) {
                BlockPos pos = below.below(i);
                if (!level.getBlockState(pos).isAir()) {
                    break;
                }
                Block vine = i == len - 1 ? Blocks.CAVE_VINES : Blocks.CAVE_VINES_PLANT;
                level.setBlock(pos, vine.defaultBlockState().setValue(CaveVines.BERRIES, berries), 2);
            }
            vines++;
        }
        return true;
    }

    /** 繁茂赐福·疯长脉冲（每秒）：催熟可催生之物、空地自生新芽，伴随孢子微光。 */
    private static void lushPulse(ServerPlayer owner, ServerLevel level, BlockPos center, int radius) {
        RandomSource rand = owner.getRandom();
        for (int i = 0; i < 6; i++) {
            int dx = rand.nextInt(radius * 2 + 1) - radius;
            int dz = rand.nextInt(radius * 2 + 1) - radius;
            if (dx * dx + dz * dz > radius * radius) {
                continue;
            }
            BlockPos surface = lushSurface(level, center, center.getX() + dx, center.getZ() + dz);
            if (surface == null) {
                continue;
            }
            BlockState state = level.getBlockState(surface);
            if (state.getBlock() instanceof BonemealableBlock growable
                    && growable.isValidBonemealTarget(level, surface, state)) {
                growable.performBonemeal(level, rand, surface, state);
                continue;
            }
            BlockPos above = surface.above();
            Block ground = state.getBlock();
            if ((ground == Blocks.GRASS_BLOCK || ground == Blocks.MOSS_BLOCK)
                    && level.getBlockState(above).isAir() && rand.nextFloat() < 0.22f) {
                float pick = rand.nextFloat();
                Block sprout = pick < 0.45f ? LUSH_FLORA.get(rand.nextInt(LUSH_FLORA.size()))
                        : pick < 0.7f ? Blocks.MOSS_CARPET
                        : pick < 0.9f ? Blocks.SHORT_GRASS
                        : pick < 0.96f ? Blocks.AZALEA : Blocks.FLOWERING_AZALEA;
                level.setBlock(above, sprout.defaultBlockState(), 2);
            }
        }
        for (int i = 0; i < 4; i++) {
            double px = center.getX() + 0.5 + (rand.nextDouble() * 2 - 1) * radius;
            double pz = center.getZ() + 0.5 + (rand.nextDouble() * 2 - 1) * radius;
            double py = center.getY() + 1.0 + rand.nextDouble() * 2.5;
            level.sendParticles(ParticleTypes.SPORE_BLOSSOM_AIR, px, py, pz, 1, 0.1, 0.1, 0.1, 0.0);
            if (rand.nextFloat() < 0.4f) {
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER, px, py, pz, 1, 0.1, 0.1, 0.1, 0.0);
            }
        }
    }

    private static void applyDomainEffects(ServerPlayer owner, PathAbility ability, ServerLevel level,
                                           BlockPos center, int radius, long now) {
        AABB box = new AABB(center).inflate(radius);
        Vec3 centerVec = center.getCenter();
        List<ServerPlayer> players = level.getEntitiesOfClass(ServerPlayer.class, box,
                p -> p.isAlive() && p.position().distanceToSqr(centerVec) <= (double) radius * radius);
        List<Monster> monsters = level.getEntitiesOfClass(Monster.class, box,
                m -> m.isAlive() && m.position().distanceToSqr(centerVec) <= (double) radius * radius);
        switch (ability) {
            case ABUNDANCE_DOMAIN -> {
                for (ServerPlayer target : players) {
                    target.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 60, 0, false, false));
                }
                for (int i = 0; i < 4; i++) {
                    BlockPos pos = center.offset(owner.getRandom().nextInt(radius * 2 + 1) - radius,
                            owner.getRandom().nextInt(5) - 2, owner.getRandom().nextInt(radius * 2 + 1) - radius);
                    BlockState state = level.getBlockState(pos);
                    if (state.getBlock() instanceof CropBlock crop && !crop.isMaxAge(state)) {
                        level.setBlock(pos, crop.getStateForAge(Math.min(crop.getMaxAge(),
                                crop.getAge(state) + 1)), 2);
                    }
                }
            }
            case ABUNDANCE_LUSH -> lushPulse(owner, level, center, radius);
            case HUNT_DOMAIN -> {
                for (Monster monster : monsters) {
                    monster.addEffect(new MobEffectInstance(MobEffects.GLOWING, 60, 0, false, false));
                }
                if (players.contains(owner)) {
                    owner.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 30, 0, false, false));
                }
            }
            case ELATION_STAGE -> {
                if ((now / 20) % 20 == 0) {
                    List<MobEffectInstance> pool = List.of(
                            new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 200, 0, false, false),
                            new MobEffectInstance(MobEffects.JUMP, 200, 1, false, false),
                            new MobEffectInstance(MobEffects.DIG_SPEED, 200, 0, false, false),
                            new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 200, 0, false, false),
                            new MobEffectInstance(MobEffects.CONFUSION, 160, 0, false, false),
                            new MobEffectInstance(MobEffects.LEVITATION, 60, 0, false, false));
                    MobEffectInstance effect = pool.get(owner.getRandom().nextInt(pool.size()));
                    for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, box,
                            e -> e.isAlive() && e.position().distanceToSqr(centerVec) <= (double) radius * radius)) {
                        target.addEffect(new MobEffectInstance(effect));
                    }
                }
            }
            case NIHILITY_DOMAIN -> {
                for (Monster monster : monsters) {
                    monster.addEffect(new MobEffectInstance(MobEffects.WITHER, 60, 0, false, false));
                    if (owner.getRandom().nextFloat() < 0.3f) {
                        monster.setTarget(null);
                    }
                }
            }
            case REMEMBRANCE_DOMAIN -> {
                for (ServerPlayer target : players) {
                    target.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 240, 0, false, false));
                }
                if ((now / 20) % 5 == 0) {
                    for (Monster monster : monsters) {
                        monster.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, 4, false, false));
                    }
                }
            }
            case ERUDITION_NETWORK -> {
                for (ServerPlayer target : players) {
                    target.addEffect(new MobEffectInstance(MobEffects.DIG_SPEED, 60, 0, false, false));
                }
                if (players.contains(owner) && (now / 20) % 3 == 0) {
                    AbilityService.grantResource(owner, 1, true);
                }
            }
            case HARMONY_DOMAIN -> {
                for (ServerPlayer target : players) {
                    target.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 60, 0, false, false));
                    target.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 60, 0, false, false));
                }
                for (Monster monster : monsters) {
                    if (owner.getRandom().nextFloat() < 0.5f) {
                        monster.setTarget(null);
                    }
                }
            }
            case HARMONY_CONCERT -> {
                for (ServerPlayer target : players) {
                    target.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 60, 1, false, false));
                    target.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 60, 0, false, false));
                    target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 60, 0, false, false));
                }
                for (Monster monster : monsters) {
                    monster.setTarget(null);
                }
            }
            case ELATION_EMISSARY -> {
                // 永恒剧场：每 10 秒换一组更强的舞台规则（等级更高、持续更久）
                if ((now / 20) % 10 == 0) {
                    List<MobEffectInstance> pool = List.of(
                            new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 240, 1, false, false),
                            new MobEffectInstance(MobEffects.JUMP, 240, 2, false, false),
                            new MobEffectInstance(MobEffects.DIG_SPEED, 240, 1, false, false),
                            new MobEffectInstance(MobEffects.REGENERATION, 240, 0, false, false),
                            new MobEffectInstance(MobEffects.LUCK, 240, 1, false, false),
                            new MobEffectInstance(MobEffects.LEVITATION, 40, 0, false, false));
                    for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class, box,
                            e -> e.isAlive() && e.position().distanceToSqr(centerVec) <= (double) radius * radius)) {
                        target.addEffect(new MobEffectInstance(
                                pool.get(owner.getRandom().nextInt(pool.size()))));
                    }
                }
            }
            case HARMONY_EMISSARY -> {
                // 寰宇同歌：全面增益（再生更强）+ 完全安抚
                for (ServerPlayer target : players) {
                    target.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 60, 1, false, false));
                    target.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 60, 0, false, false));
                    target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 60, 0, false, false));
                    target.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 60, 0, false, false));
                }
                for (Monster monster : monsters) {
                    monster.setTarget(null);
                }
            }
            default -> {
            }
        }
    }

    // ================= 工具 =================

    private static int radiusFor(PathAbility ability, int stage) {
        return switch (ability) {
            case ABUNDANCE_EXPAND, NIHILITY_ZONE -> stage >= 5 ? 10 : stage >= 4 ? 8 : 6;
            case DESTRUCTION_COLLAPSE -> stage >= 5 ? 8 : stage >= 4 ? 6 : 4;
            case DESTRUCTION_RUIN -> 9;
            case ELATION_TERRAIN -> stage >= 5 ? 8 : stage >= 4 ? 6 : 5;
            case ERUDITION_RESTRUCTURE -> stage >= 5 ? 9 : stage >= 4 ? 7 : 5;
            case HUNT_MARKZONE -> stage >= 5 ? 18 : stage >= 4 ? 14 : 10;
            default -> 6;
        };
    }

    private static List<Monster> monstersIn(ServerLevel level, BlockPos center, int radius) {
        return level.getEntitiesOfClass(Monster.class, new AABB(center).inflate(radius),
                m -> m.isAlive() && m.position().distanceToSqr(center.getCenter()) <= (double) radius * radius);
    }

    private static ServerLevel levelOf(MinecraftServer server, String dim) {
        if (server == null || dim == null || dim.isEmpty()) {
            return null;
        }
        return server.getLevel(ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(dim)));
    }

    private static String blockId(Block block) {
        return BuiltInRegistries.BLOCK.getKey(block).toString();
    }

    private static Block blockById(String id) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id));
    }

    private static void ring(ServerPlayer player, BlockPos center, int radius, PathAbility ability) {
        ringParticles(player.serverLevel(), center, radius, ability);
    }

    private static void ringParticles(ServerLevel level, BlockPos center, int radius, PathAbility ability) {
        int color = ability.path().color();
        DustParticleOptions dust = new DustParticleOptions(new Vector3f(
                ((color >> 16) & 0xFF) / 255.0f, ((color >> 8) & 0xFF) / 255.0f, (color & 0xFF) / 255.0f), 1.4f);
        for (int i = 0; i < 24; i++) {
            double angle = Math.PI * 2 * i / 24.0;
            double x = center.getX() + 0.5 + Math.cos(angle) * radius;
            double z = center.getZ() + 0.5 + Math.sin(angle) * radius;
            level.sendParticles(dust, x, center.getY() + 1.0, z, 1, 0, 0.3, 0, 0);
            level.sendParticles(ParticleTypes.END_ROD, x, center.getY() + 2.5, z, 1, 0, 0.1, 0, 0);
        }
    }

    /** 转锚/强制锚定/重置时调用：干涉状态整体清除（执行中的操作直接终止，不留撤销存档）。 */
    public static void clearInterference(ServerPlayer player) {
        InterferenceData idata = PathService.interference(player);
        idata.pendingOp = "";
        idata.activeKind = "";
        idata.activeDim = "";
        idata.opQueue = new ArrayList<>();
        idata.opOriginals = new ArrayList<>();
        idata.opTotal = 0;
        idata.lastUndo = new ArrayList<>();
        idata.lastUndoDim = "";
        idata.lastUndoExpiry = 0;
        idata.snapshot = new ArrayList<>();
        idata.snapshotDim = "";
        idata.snapshotCenter = "";
        idata.domains = new ArrayList<>();
    }
}
