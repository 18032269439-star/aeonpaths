package com.aeonpaths.ability;

import com.aeonpaths.config.AeonConfig;
import com.aeonpaths.data.CreationData;
import com.aeonpaths.data.ExplorationData;
import com.aeonpaths.data.PlayerPathData;
import com.aeonpaths.path.AeonPath;
import com.aeonpaths.path.ObjectiveType;
import com.aeonpaths.service.EventService;
import com.aeonpaths.service.PathService;
import com.aeonpaths.service.QuestService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * V0.2 权能服务端逻辑：释放验证（锚定/命途/阶段/冷却/负荷/专属资源）、
 * 24 项基础权能效果、被动自然显化、负荷回复与专属资源循环。
 * 全部状态变更在服务端完成，客户端只发释放意图（项目书第十一章）。
 */
public final class AbilityService {

    /** 专属资源上限（V0.2 基础循环）。 */
    public static final int MAX_RESOURCE = 999;
    /** 负荷每秒回复。 */
    private static final int LOAD_REGEN_PER_SECOND = 3;
    /** 毁灭·物质粉碎可破坏的硬度上限（黑曜石 50、远古残骸 30 不在此列）。 */
    private static final float CRUSH_MAX_HARDNESS = 25.0f;

    private AbilityService() {
    }

    // ================= 释放 =================

    public static void cast(ServerPlayer player, String abilityId) {
        PlayerPathData data = PathService.data(player);
        PathAbility ability = PathAbility.byId(abilityId).orElse(null);
        if (ability == null) {
            return;
        }
        if (!data.isAnchored() || !ability.path().id().equals(data.currentPathId)) {
            error(player, "error.aeonpaths.ability_wrong_path");
            return;
        }
        if (ability.isPassive()) {
            return;
        }
        if (data.stage().index() < ability.minStage()) {
            error(player, "error.aeonpaths.ability_stage_locked",
                    Component.translatable("stage.aeonpaths." + ability.minStage()));
            return;
        }
        // V0.9：令使已超越原命途权能——原权能全面停用，令使只使用令使权能组
        if (EventService.isEmissary(player) && !ability.emissaryOnly()) {
            error(player, "error.aeonpaths.emissary_transcended");
            return;
        }
        // V0.8 令使权能：除阶段外，还需本命途的星神注视
        if (ability.emissaryOnly() && !EventService.isEmissary(player)) {
            error(player, "error.aeonpaths.emissary_locked");
            return;
        }
        // 世界干涉权能走干涉引擎（预览→确认→分批执行）：预览/取消/撤销不收费，
        // 确认时由引擎完成冷却/负荷/资源校验，这里只做最终结算。
        if (InterferenceService.isInterference(ability)) {
            if (InterferenceService.handle(player, data, ability) != InterferenceService.Result.CHARGE) {
                return;
            }
            long confirmNow = player.level().getGameTime();
            data.ability.load = data.effectiveLoad() - effectiveLoadCost(player, ability);
            data.pathResource -= effectiveResourceCost(player, ability);
            data.ability.cooldowns.put(ability.id(), confirmNow + effectiveCooldownTicks(player, ability));
            player.displayClientMessage(Component.translatable("message.aeonpaths.cast",
                    Component.translatable(ability.nameKey())), true);
            burst(player, ability.path());
            PathService.sync(player);
            return;
        }
        long now = player.level().getGameTime();
        long readyAt = data.ability.cooldowns.getOrDefault(ability.id(), 0L);
        if (now < readyAt) {
            error(player, "error.aeonpaths.ability_cooldown", (readyAt - now + 19) / 20);
            return;
        }
        if (data.effectiveLoad() < effectiveLoadCost(player, ability)) {
            error(player, "error.aeonpaths.ability_no_load");
            return;
        }
        if (data.pathResource < effectiveResourceCost(player, ability)) {
            error(player, "error.aeonpaths.ability_no_resource",
                    Component.translatable(ability.path().resourceKey()));
            return;
        }
        if (!execute(player, data, ability)) {
            return; // 效果方法已发送具体失败原因，不扣资源不进冷却
        }
        data.ability.load = data.effectiveLoad() - effectiveLoadCost(player, ability);
        data.pathResource -= effectiveResourceCost(player, ability);
        data.ability.cooldowns.put(ability.id(), now + effectiveCooldownTicks(player, ability));
        player.displayClientMessage(Component.translatable("message.aeonpaths.cast",
                Component.translatable(ability.nameKey())), true);
        burst(player, ability.path());
        PathService.sync(player);
    }

    // ================= V0.8 注视余辉加持（消耗/冷却/威力修正） =================

    /** 余辉期间负荷消耗减半（至少 1）。 */
    public static int effectiveLoadCost(ServerPlayer player, PathAbility ability) {
        return EventService.isEmpowered(player) ? Math.max(1, ability.loadCost() / 2) : ability.loadCost();
    }

    /** 余辉期间专属资源消耗减半（至少 1；原本免费的仍免费）。 */
    public static int effectiveResourceCost(ServerPlayer player, PathAbility ability) {
        if (ability.resourceCost() <= 0) {
            return 0;
        }
        return EventService.isEmpowered(player)
                ? Math.max(1, ability.resourceCost() / 2) : ability.resourceCost();
    }

    /** 余辉期间冷却缩短为 3/4。 */
    public static long effectiveCooldownTicks(ServerPlayer player, PathAbility ability) {
        long ticks = ability.cooldownSeconds() * 20L;
        return EventService.isEmpowered(player) ? ticks * 3 / 4 : ticks;
    }

    /** 余辉期间直接伤害权能的威力 ×1.5。 */
    private static float empoweredDamage(ServerPlayer player, float base) {
        return EventService.isEmpowered(player) ? base * 1.5f : base;
    }

    private static boolean execute(ServerPlayer player, PlayerPathData data, PathAbility ability) {
        return switch (ability) {
            case ABUNDANCE_GROWTH -> growth(player);
            case ABUNDANCE_DRAIN -> drain(player);
            case HUNT_LOCK -> lock(player, data);
            case HUNT_STRIKE -> strike(player, data);
            case DESTRUCTION_BLAST -> blast(player);
            case DESTRUCTION_CRUSH -> crush(player);
            case ELATION_DICE -> dice(player);
            case ELATION_SWAP -> swap(player);
            case NIHILITY_ERODE -> erode(player);
            case NIHILITY_DISPEL -> dispel(player);
            case REMEMBRANCE_FREEZE -> freeze(player);
            case REMEMBRANCE_REWIND -> rewind(player, data);
            case ERUDITION_SCAN -> scan(player);
            case ERUDITION_STRIKE -> calculatedStrike(player, data);
            case HARMONY_BARRIER -> barrier(player);
            case HARMONY_CLEANSE -> cleanse(player);
            case ABUNDANCE_SENSE -> senseLife(player);
            case ABUNDANCE_PURIFY -> purify(player);
            case HUNT_TRACK -> track(player);
            case DESTRUCTION_STRATA -> strata(player);
            case ELATION_WANDER -> wander(player);
            case NIHILITY_ERASE -> eraseTraces(player);
            case REMEMBRANCE_ANCHOR -> memoryAnchor(player);
            case ERUDITION_DEEPSCAN -> deepScan(player);
            case ERUDITION_SURVIVAL -> survivalAnalysis(player);
            case HARMONY_SENSE -> senseHarmony(player);
            case HARMONY_BALANCE -> balance(player);
            case ABUNDANCE_CULTIVATE -> cultivate(player);
            case ABUNDANCE_WEAVE -> weave(player);
            case ABUNDANCE_FRUIT -> lifeFruit(player);
            case HUNT_TRAP -> placeTrap(player);
            case HUNT_ARMORY -> armory(player);
            case HUNT_HOUND -> summonHound(player);
            case DESTRUCTION_DETONATOR -> placeCharge(player);
            case DESTRUCTION_DECONSTRUCT -> deconstruct(player);
            case ELATION_CONJURE -> conjure(player);
            case ELATION_TRICK -> placeTrick(player);
            case NIHILITY_VAULT -> vault(player);
            case NIHILITY_STRUCTURE -> structure(player);
            case REMEMBRANCE_CREATE -> memorizeCreate(player);
            case REMEMBRANCE_VESSEL -> vessel(player);
            case REMEMBRANCE_SPIRIT -> summonSpirit(player);
            case ERUDITION_TRANSMUTE -> transmute(player);
            case ERUDITION_DEVICE -> placeEruditionDevice(player);
            case ERUDITION_MECH -> summonMech(player);
            case HARMONY_NODE -> placeNode(player);
            case ABUNDANCE_EMISSARY -> emissaryGrowth(player);
            case HUNT_EMISSARY -> emissaryJudgment(player);
            case DESTRUCTION_EMISSARY -> emissaryRuin(player);
            case NIHILITY_EMISSARY -> emissarySilence(player);
            case REMEMBRANCE_EMISSARY -> emissaryRewind(player);
            case ERUDITION_EMISSARY -> emissaryTruth(player);
            case ABUNDANCE_EMISSARY2 -> emissaryHymn(player);
            case HUNT_EMISSARY2 -> emissaryDash(player);
            case DESTRUCTION_EMISSARY2 -> emissaryNova(player);
            case ELATION_EMISSARY2 -> emissaryCarnival(player);
            case NIHILITY_EMISSARY2 -> emissaryErase(player);
            case REMEMBRANCE_EMISSARY2 -> emissarySpirits(player);
            case ERUDITION_EMISSARY2 -> emissaryEye(player);
            case HARMONY_EMISSARY2 -> emissaryLink(player);
            default -> false;
        };
    }

    // ================= 权能效果 =================

    /** 丰饶·植物催生：对准的植物/作物立即生长一次（等同骨粉）。 */
    private static boolean growth(ServerPlayer player) {
        if (!(player.pick(5.0, 1.0f, false) instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
            error(player, "error.aeonpaths.ability_no_target");
            return false;
        }
        boolean ok = BoneMealItem.growCrop(new ItemStack(Items.BONE_MEAL), player.level(), hit.getBlockPos());
        if (!ok) {
            error(player, "error.aeonpaths.ability_not_growable");
            return false;
        }
        player.serverLevel().sendParticles(ParticleTypes.HAPPY_VILLAGER,
                hit.getBlockPos().getX() + 0.5, hit.getBlockPos().getY() + 0.5, hit.getBlockPos().getZ() + 0.5,
                12, 0.4, 0.4, 0.4, 0.0);
        return true;
    }

    /** 丰饶·生命汲取：抽取最近生物的生命回复自身。 */
    private static boolean drain(ServerPlayer player) {
        LivingEntity target = nearestLiving(player, 6.5);
        if (target == null) {
            error(player, "error.aeonpaths.ability_no_target");
            return false;
        }
        target.hurt(player.level().damageSources().magic(), 3.0f);
        player.heal(2.0f);
        player.serverLevel().sendParticles(ParticleTypes.HEART,
                target.getX(), target.getY() + 1.0, target.getZ(), 5, 0.3, 0.3, 0.3, 0.0);
        return true;
    }

    /** 巡猎·猎物锁定：标记视线中的目标，击杀标记目标获得额外追猎印记。 */
    private static boolean lock(ServerPlayer player, PlayerPathData data) {
        LivingEntity target = raycastLiving(player, 32.0);
        if (target == null) {
            error(player, "error.aeonpaths.ability_no_target");
            return false;
        }
        target.addEffect(new MobEffectInstance(MobEffects.GLOWING, 400, 0));
        data.ability.markedUuid = target.getUUID().toString();
        data.ability.markedUntilTick = player.level().getGameTime() + 400;
        player.displayClientMessage(Component.translatable("message.aeonpaths.marked",
                target.getDisplayName()), true);
        return true;
    }

    /** 巡猎·追猎打击：对已锁定目标发动重击（40 格内、标记未过期）。 */
    private static boolean strike(ServerPlayer player, PlayerPathData data) {
        LivingEntity target = markedTarget(player, data);
        if (target == null) {
            error(player, "error.aeonpaths.ability_no_mark");
            return false;
        }
        target.hurt(player.level().damageSources().playerAttack(player), empoweredDamage(player, 8.0f));
        target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 1));
        player.serverLevel().sendParticles(ParticleTypes.CRIT,
                target.getX(), target.getY() + 1.0, target.getZ(), 14, 0.4, 0.5, 0.4, 0.2);
        data.ability.markedUuid = "";
        data.ability.markedUntilTick = 0;
        return true;
    }

    /** 毁灭·毁灭冲击：以自身为中心的冲击波，伤害并击退周围生物（不破坏方块）。 */
    private static boolean blast(ServerPlayer player) {
        List<LivingEntity> targets = player.level().getEntitiesOfClass(LivingEntity.class,
                player.getBoundingBox().inflate(4.5), e -> e != player && e.isAlive());
        for (LivingEntity target : targets) {
            target.hurt(player.level().damageSources().magic(), empoweredDamage(player, 5.0f));
            Vec3 dir = target.position().subtract(player.position());
            dir = new Vec3(dir.x, 0, dir.z);
            if (dir.lengthSqr() > 0.001) {
                dir = dir.normalize();
                target.setDeltaMovement(dir.scale(0.9).add(0, 0.35, 0));
                target.hurtMarked = true;
            }
        }
        player.level().playSound(null, player.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(),
                SoundSource.PLAYERS, 0.6f, 1.2f);
        player.serverLevel().sendParticles(ParticleTypes.EXPLOSION,
                player.getX(), player.getY() + 1.0, player.getZ(), 6, 0.6, 0.4, 0.6, 0.0);
        return true;
    }

    /** 毁灭·物质粉碎：直接粉碎对准的方块（硬度有上限，不可破坏基岩类）。 */
    private static boolean crush(ServerPlayer player) {
        if (!(player.pick(6.0, 1.0f, false) instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
            error(player, "error.aeonpaths.ability_no_target");
            return false;
        }
        BlockPos pos = hit.getBlockPos();
        BlockState state = player.level().getBlockState(pos);
        float hardness = state.getDestroySpeed(player.level(), pos);
        if (hardness < 0) {
            error(player, "error.aeonpaths.ability_unbreakable");
            return false;
        }
        if (hardness > CRUSH_MAX_HARDNESS) {
            error(player, "error.aeonpaths.ability_too_hard");
            return false;
        }
        player.level().destroyBlock(pos, true, player);
        return true;
    }

    /** 欢愉·命运骰子：随机获得一种短暂效果，偶尔会抽到升空这种荒诞结果。 */
    private static boolean dice(ServerPlayer player) {
        List<MobEffectInstance> pool = List.of(
                new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 200, 0),
                new MobEffectInstance(MobEffects.DIG_SPEED, 200, 0),
                new MobEffectInstance(MobEffects.JUMP, 200, 1),
                new MobEffectInstance(MobEffects.REGENERATION, 100, 0),
                new MobEffectInstance(MobEffects.NIGHT_VISION, 300, 0),
                new MobEffectInstance(MobEffects.LUCK, 200, 0),
                new MobEffectInstance(MobEffects.LEVITATION, 40, 0));
        MobEffectInstance rolled = pool.get(player.getRandom().nextInt(pool.size()));
        player.addEffect(new MobEffectInstance(rolled));
        player.displayClientMessage(Component.translatable("message.aeonpaths.dice_result",
                Component.translatable(rolled.getEffect().value().getDescriptionId())), true);
        player.serverLevel().sendParticles(ParticleTypes.NOTE,
                player.getX(), player.getY() + 2.0, player.getZ(), 6, 0.4, 0.2, 0.4, 0.3);
        return true;
    }

    /** 欢愉·戏剧反转：与视线中的生物交换位置。 */
    private static boolean swap(ServerPlayer player) {
        LivingEntity target = raycastLiving(player, 20.0);
        if (target == null) {
            error(player, "error.aeonpaths.ability_no_target");
            return false;
        }
        Vec3 mine = player.position();
        Vec3 theirs = target.position();
        target.teleportTo(mine.x, mine.y, mine.z);
        player.teleportTo(theirs.x, theirs.y, theirs.z);
        player.level().playSound(null, player.blockPosition(), SoundEvents.ENDERMAN_TELEPORT,
                SoundSource.PLAYERS, 0.7f, 1.0f);
        player.serverLevel().sendParticles(ParticleTypes.PORTAL,
                player.getX(), player.getY() + 1.0, player.getZ(), 16, 0.4, 0.6, 0.4, 0.2);
        return true;
    }

    /** 虚无·存在侵蚀：令目标逐渐衰朽（凋零+缓慢）。 */
    private static boolean erode(ServerPlayer player) {
        LivingEntity target = raycastLiving(player, 12.0);
        if (target == null) {
            error(player, "error.aeonpaths.ability_no_target");
            return false;
        }
        target.addEffect(new MobEffectInstance(MobEffects.WITHER, 100, 0));
        target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 100, 0));
        player.serverLevel().sendParticles(ParticleTypes.WITCH,
                target.getX(), target.getY() + 1.0, target.getZ(), 10, 0.3, 0.5, 0.3, 0.1);
        return true;
    }

    /** 虚无·效果消解：抹除目标身上的全部增益效果。 */
    private static boolean dispel(ServerPlayer player) {
        LivingEntity target = raycastLiving(player, 12.0);
        if (target == null) {
            error(player, "error.aeonpaths.ability_no_target");
            return false;
        }
        int removed = 0;
        for (MobEffectInstance effect : new ArrayList<>(target.getActiveEffects())) {
            if (effect.getEffect().value().isBeneficial()) {
                target.removeEffect(effect.getEffect());
                removed++;
            }
        }
        if (removed == 0) {
            error(player, "error.aeonpaths.ability_nothing_to_dispel");
            return false;
        }
        player.serverLevel().sendParticles(ParticleTypes.REVERSE_PORTAL,
                target.getX(), target.getY() + 1.0, target.getZ(), 12, 0.3, 0.5, 0.3, 0.1);
        return true;
    }

    /** 记忆·记忆冻结：将目标定格在这一瞬（强力减速+虚弱+冻结）。 */
    private static boolean freeze(ServerPlayer player) {
        LivingEntity target = raycastLiving(player, 12.0);
        if (target == null) {
            error(player, "error.aeonpaths.ability_no_target");
            return false;
        }
        target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 80, 9));
        target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 80, 0));
        target.setDeltaMovement(Vec3.ZERO);
        target.setTicksFrozen(140);
        player.serverLevel().sendParticles(ParticleTypes.SNOWFLAKE,
                target.getX(), target.getY() + 1.0, target.getZ(), 14, 0.4, 0.6, 0.4, 0.05);
        return true;
    }

    /** 记忆·历史回溯：把自身生命与饱食度恢复到约 30 秒前留存的状态。 */
    private static boolean rewind(ServerPlayer player, PlayerPathData data) {
        PlayerPathData.AbilityState state = data.ability;
        float health;
        int food;
        if (state.snap3Tick > 0) {
            health = state.snap3Health;
            food = state.snap3Food;
        } else if (state.snap2Tick > 0) {
            health = state.snap2Health;
            food = state.snap2Food;
        } else if (state.snap1Tick > 0) {
            health = state.snap1Health;
            food = state.snap1Food;
        } else {
            error(player, "error.aeonpaths.ability_no_snapshot");
            return false;
        }
        player.setHealth(Math.min(health, player.getMaxHealth()));
        player.getFoodData().setFoodLevel(food);
        player.level().playSound(null, player.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP,
                SoundSource.PLAYERS, 0.8f, 0.7f);
        player.serverLevel().sendParticles(ParticleTypes.ENCHANT,
                player.getX(), player.getY() + 1.2, player.getZ(), 18, 0.4, 0.6, 0.4, 0.3);
        return true;
    }

    /** 智识·物质解析：扫描周围 5 格内的矿脉并汇报，找到矿脉可积累认知数据。 */
    private static boolean scan(ServerPlayer player) {
        BlockPos center = player.blockPosition();
        int count = 0;
        List<BlockPos> samples = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-5, -5, -5), center.offset(5, 5, 5))) {
            BlockState state = player.level().getBlockState(pos);
            if (isOre(state)) {
                count++;
                if (samples.size() < 6) {
                    samples.add(pos.immutable());
                }
            }
        }
        if (count == 0) {
            player.displayClientMessage(Component.translatable("message.aeonpaths.scan_none"), true);
            return false;
        }
        for (BlockPos pos : samples) {
            player.serverLevel().sendParticles(ParticleTypes.GLOW,
                    pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 4, 0.2, 0.2, 0.2, 0.0);
        }
        player.sendSystemMessage(Component.translatable("message.aeonpaths.scan_result", count));
        grantResource(player, Math.min(3, 1 + count / 5), true);
        return true;
    }

    /** 智识·演算一击：接下来 10 秒内的下一次攻击造成双倍伤害。 */
    private static boolean calculatedStrike(ServerPlayer player, PlayerPathData data) {
        data.ability.strikeUntilTick = player.level().getGameTime() + 200;
        player.displayClientMessage(Component.translatable("message.aeonpaths.strike_ready"), true);
        player.serverLevel().sendParticles(ParticleTypes.CRIT,
                player.getX(), player.getY() + 1.2, player.getZ(), 10, 0.4, 0.4, 0.4, 0.1);
        return true;
    }

    /** 同谐·共鸣屏障：为自己与 10 格内的同伴披上吸收护盾。 */
    private static boolean barrier(ServerPlayer player) {
        List<ServerPlayer> targets = allies(player, 10.0);
        targets.add(player);
        for (ServerPlayer target : targets) {
            target.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 400, 0));
            target.serverLevel().sendParticles(ParticleTypes.END_ROD,
                    target.getX(), target.getY() + 1.2, target.getZ(), 8, 0.4, 0.5, 0.4, 0.05);
        }
        player.level().playSound(null, player.blockPosition(), SoundEvents.SHIELD_BLOCK,
                SoundSource.PLAYERS, 0.7f, 1.1f);
        return true;
    }

    /** 同谐·状态调和：清除自己与 10 格内同伴的全部负面效果。 */
    private static boolean cleanse(ServerPlayer player) {
        List<ServerPlayer> targets = allies(player, 10.0);
        targets.add(player);
        int removed = 0;
        for (ServerPlayer target : targets) {
            for (MobEffectInstance effect : new ArrayList<>(target.getActiveEffects())) {
                if (!effect.getEffect().value().isBeneficial()) {
                    target.removeEffect(effect.getEffect());
                    removed++;
                }
            }
        }
        if (removed == 0) {
            error(player, "error.aeonpaths.ability_nothing_to_cleanse");
            return false;
        }
        return true;
    }

    // ================= V0.3 探索与生存权能 =================

    /** 丰饶·生命感知：统计 24 格内生物构成，并指出最近的生物。 */
    private static boolean senseLife(ServerPlayer player) {
        int animals = 0;
        int monsters = 0;
        int others = 0;
        for (LivingEntity entity : player.level().getEntitiesOfClass(LivingEntity.class,
                player.getBoundingBox().inflate(24), e -> e != player && e.isAlive())) {
            if (entity instanceof Animal) {
                animals++;
            } else if (entity instanceof Monster) {
                monsters++;
            } else {
                others++;
            }
        }
        player.sendSystemMessage(Component.translatable("message.aeonpaths.sense_result", animals, monsters, others));
        LivingEntity nearest = nearestLiving(player, 24);
        if (nearest != null) {
            player.sendSystemMessage(Component.translatable("message.aeonpaths.nearest_creature",
                    nearest.getDisplayName(), (int) Math.round(player.distanceTo(nearest)), directionTo(player, nearest)));
        }
        return true;
    }

    /** 丰饶·异常修复：清除自身全部负面效果并恢复少许生命。 */
    private static boolean purify(ServerPlayer player) {
        int removed = 0;
        for (MobEffectInstance effect : new ArrayList<>(player.getActiveEffects())) {
            if (!effect.getEffect().value().isBeneficial()) {
                player.removeEffect(effect.getEffect());
                removed++;
            }
        }
        if (removed == 0) {
            error(player, "error.aeonpaths.ability_nothing_to_cleanse");
            return false;
        }
        player.heal(2.0f);
        player.serverLevel().sendParticles(ParticleTypes.HEART,
                player.getX(), player.getY() + 1.2, player.getZ(), 6, 0.4, 0.5, 0.4, 0.0);
        return true;
    }

    /** 巡猎·痕迹追踪：报告 64 格内最近生物的种类、距离与方位（不给坐标，遵循项目书反透视约束）。 */
    private static boolean track(ServerPlayer player) {
        LivingEntity nearest = nearestLiving(player, 64);
        if (nearest == null) {
            player.displayClientMessage(Component.translatable("message.aeonpaths.track_none"), true);
            return false;
        }
        player.sendSystemMessage(Component.translatable("message.aeonpaths.track_found",
                nearest.getDisplayName(), (int) Math.round(player.distanceTo(nearest)), directionTo(player, nearest)));
        return true;
    }

    /** 毁灭·地层感知：探测脚下基岩深度、下方空洞与附近熔岩。 */
    private static boolean strata(ServerPlayer player) {
        int px = player.getBlockX();
        int py = player.getBlockY();
        int pz = player.getBlockZ();
        int bedrockDepth = -1;
        for (int y = py - 1; y >= Math.max(player.level().getMinBuildHeight(), py - 64); y--) {
            if (player.level().getBlockState(new BlockPos(px, y, pz)).is(Blocks.BEDROCK)) {
                bedrockDepth = py - y;
                break;
            }
        }
        if (bedrockDepth > 0) {
            player.sendSystemMessage(Component.translatable("message.aeonpaths.strata_bedrock", bedrockDepth));
        } else {
            player.sendSystemMessage(Component.translatable("message.aeonpaths.strata_no_bedrock"));
        }
        int air = 0;
        for (BlockPos pos : BlockPos.betweenClosed(px - 4, py - 10, pz - 4, px + 4, py - 1, pz + 4)) {
            if (player.level().getBlockState(pos).isAir()) {
                air++;
            }
        }
        if (air >= 20) {
            player.sendSystemMessage(Component.translatable("message.aeonpaths.strata_cave", air));
        }
        boolean lava = false;
        for (BlockPos pos : BlockPos.betweenClosed(px - 8, py - 10, pz - 8, px + 8, py + 2, pz + 8)) {
            if (player.level().getBlockState(pos).is(Blocks.LAVA)) {
                lava = true;
                break;
            }
        }
        if (lava) {
            player.sendSystemMessage(Component.translatable("message.aeonpaths.strata_lava"));
        }
        return true;
    }

    /** 欢愉·随机漫步：随机传送到 8–16 格外的一处落脚点。 */
    private static boolean wander(ServerPlayer player) {
        if (!tryTeleportRandom(player, 8, 16, 10)) {
            error(player, "error.aeonpaths.ability_wander_fail");
            return false;
        }
        player.level().playSound(null, player.blockPosition(), SoundEvents.ENDERMAN_TELEPORT,
                SoundSource.PLAYERS, 0.7f, 1.2f);
        player.serverLevel().sendParticles(ParticleTypes.PORTAL,
                player.getX(), player.getY() + 1.0, player.getZ(), 16, 0.4, 0.6, 0.4, 0.2);
        return true;
    }

    /** 虚无·痕迹消除：让 24 格内正追踪你的敌人忘记你，并抹除自身的发光标记。 */
    private static boolean eraseTraces(ServerPlayer player) {
        int erased = 0;
        for (Monster monster : player.level().getEntitiesOfClass(Monster.class,
                player.getBoundingBox().inflate(24), m -> m.isAlive() && m.getTarget() == player)) {
            monster.setTarget(null);
            erased++;
        }
        if (player.hasEffect(MobEffects.GLOWING)) {
            player.removeEffect(MobEffects.GLOWING);
            erased++;
        }
        if (erased == 0) {
            error(player, "error.aeonpaths.ability_erase_none");
            return false;
        }
        player.displayClientMessage(Component.translatable("message.aeonpaths.erase_done", erased), true);
        return true;
    }

    /** 记忆·地点回溯：记录当前位置为锚点；再次释放返回锚点（潜行释放=重新记录；跨维度不可返回）。 */
    private static boolean memoryAnchor(ServerPlayer player) {
        ExplorationData exploration = PathService.exploration(player);
        String dimension = player.level().dimension().location().toString();
        boolean sneaking = player.isShiftKeyDown();
        if (exploration.hasAnchor && !sneaking) {
            if (!exploration.anchorDim.equals(dimension)) {
                error(player, "error.aeonpaths.ability_anchor_wrong_dim");
                return false;
            }
            player.teleportTo(exploration.anchorX + 0.5, exploration.anchorY, exploration.anchorZ + 0.5);
            player.level().playSound(null, player.blockPosition(), SoundEvents.ENDERMAN_TELEPORT,
                    SoundSource.PLAYERS, 0.6f, 0.8f);
            player.displayClientMessage(Component.translatable("message.aeonpaths.anchor_return"), true);
            return true;
        }
        exploration.hasAnchor = true;
        exploration.anchorDim = dimension;
        exploration.anchorX = player.getBlockX();
        exploration.anchorY = player.getBlockY();
        exploration.anchorZ = player.getBlockZ();
        player.displayClientMessage(Component.translatable("message.aeonpaths.anchor_set"), true);
        PathService.sync(player);
        return true;
    }

    /** 智识·深度扫描：10 格半径全矿脉统计（含下界矿），汇报总量与最多的三种。 */
    private static boolean deepScan(ServerPlayer player) {
        BlockPos center = player.blockPosition();
        Map<Block, Integer> counts = new LinkedHashMap<>();
        List<BlockPos> samples = new ArrayList<>();
        int total = 0;
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-10, -10, -10), center.offset(10, 10, 10))) {
            BlockState state = player.level().getBlockState(pos);
            if (isOre(state)) {
                counts.merge(state.getBlock(), 1, Integer::sum);
                total++;
                if (samples.size() < 6) {
                    samples.add(pos.immutable());
                }
            }
        }
        if (total == 0) {
            player.displayClientMessage(Component.translatable("message.aeonpaths.scan_none"), true);
            return false;
        }
        for (BlockPos pos : samples) {
            player.serverLevel().sendParticles(ParticleTypes.GLOW,
                    pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, 4, 0.2, 0.2, 0.2, 0.0);
        }
        List<Map.Entry<Block, Integer>> top = new ArrayList<>(counts.entrySet());
        top.sort((a, b) -> b.getValue() - a.getValue());
        Component summary = Component.empty();
        for (int i = 0; i < Math.min(3, top.size()); i++) {
            if (i > 0) {
                summary = summary.copy().append(Component.literal("、"));
            }
            summary = summary.copy().append(top.get(i).getKey().getName())
                    .append(Component.literal("×" + top.get(i).getValue()));
        }
        player.sendSystemMessage(Component.translatable("message.aeonpaths.deepscan_result", total, summary));
        grantResource(player, Math.min(4, 1 + total / 6), true);
        return true;
    }

    /** 智识·生存分析：汇报自身状态、周围威胁与综合风险评估。 */
    private static boolean survivalAnalysis(ServerPlayer player) {
        int hostiles = player.level().getEntitiesOfClass(Monster.class,
                player.getBoundingBox().inflate(16), m -> m.isAlive()).size();
        int light = player.level().getMaxLocalRawBrightness(player.blockPosition());
        float healthRatio = player.getHealth() / player.getMaxHealth();
        int score = hostiles * 2 + (healthRatio < 0.3f ? 3 : healthRatio < 0.6f ? 1 : 0) + (light < 4 ? 1 : 0);
        String riskKey = score <= 1 ? "risk.aeonpaths.low" : score <= 4 ? "risk.aeonpaths.mid" : "risk.aeonpaths.high";
        player.sendSystemMessage(Component.translatable("message.aeonpaths.survival_status",
                (int) Math.ceil(player.getHealth()), (int) player.getMaxHealth(), player.getFoodData().getFoodLevel()));
        player.sendSystemMessage(Component.translatable("message.aeonpaths.survival_threat",
                hostiles, light, Component.translatable(riskKey)));
        return true;
    }

    /** 同谐·共鸣感知：感知 96 格内的其他玩家，报告人数与最近者的方位。 */
    private static boolean senseHarmony(ServerPlayer player) {
        ServerPlayer nearest = null;
        double best = Double.MAX_VALUE;
        int count = 0;
        for (Player other : player.level().players()) {
            if (other instanceof ServerPlayer serverOther && other != player && other.isAlive()
                    && player.distanceTo(other) <= 96) {
                count++;
                double dist = player.distanceToSqr(other);
                if (dist < best) {
                    best = dist;
                    nearest = serverOther;
                }
            }
        }
        if (nearest == null) {
            player.displayClientMessage(Component.translatable("message.aeonpaths.sense_none"), true);
            return false;
        }
        player.sendSystemMessage(Component.translatable("message.aeonpaths.sense_players",
                count, nearest.getDisplayName(), (int) Math.round(player.distanceTo(nearest)), directionTo(player, nearest)));
        return true;
    }

    /** 同谐·能量平衡：把自己与 10 格内同伴的生命向平均值拉齐（单次最多移动 6 点，不致死）。 */
    private static boolean balance(ServerPlayer player) {
        List<ServerPlayer> group = allies(player, 10.0);
        if (group.isEmpty()) {
            error(player, "error.aeonpaths.ability_no_target");
            return false;
        }
        group.add(player);
        float totalHealth = 0;
        for (ServerPlayer member : group) {
            totalHealth += member.getHealth();
        }
        float average = totalHealth / group.size();
        for (ServerPlayer member : group) {
            float delta = Math.max(-6.0f, Math.min(6.0f, average - member.getHealth()));
            float newHealth = Math.max(1.0f, Math.min(member.getMaxHealth(), member.getHealth() + delta));
            member.setHealth(newHealth);
            member.serverLevel().sendParticles(ParticleTypes.END_ROD,
                    member.getX(), member.getY() + 1.2, member.getZ(), 6, 0.4, 0.5, 0.4, 0.05);
        }
        player.displayClientMessage(Component.translatable("message.aeonpaths.balance_done"), true);
        return true;
    }

    /** 随机落点传送：尝试若干次，找到脚下坚实、身体处为空气的位置。 */
    // ================= V0.4 创造系统 =================

    private static CreationData creation(ServerPlayer player) {
        return PathService.creation(player);
    }

    private static void giveItem(ServerPlayer player, ItemStack stack) {
        int remaining = stack.getCount();
        while (remaining > 0) {
            ItemStack part = stack.copy();
            part.setCount(Math.min(remaining, stack.getMaxStackSize()));
            if (!player.getInventory().add(part)) {
                player.drop(part, false);
            }
            remaining -= part.getCount();
        }
    }

    private static String itemId(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    private static Item itemById(String id) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
    }

    /** 丰饶·生命培育：周围作物一次成熟、幼崽长大。 */
    private static boolean cultivate(ServerPlayer player) {
        int grown = 0;
        BlockPos center = player.blockPosition();
        ServerLevel level = player.serverLevel();
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-5, -2, -5), center.offset(5, 3, 5))) {
            BlockState state = level.getBlockState(pos);
            if (state.getBlock() instanceof CropBlock crop) {
                if (!crop.isMaxAge(state)) {
                    level.setBlock(pos, crop.getStateForAge(crop.getMaxAge()), 2);
                    grown++;
                }
            } else if (state.getBlock() instanceof BonemealableBlock bonemealable
                    && bonemealable.isValidBonemealTarget(level, pos, state)) {
                bonemealable.performBonemeal(level, player.getRandom(), pos, state);
                grown++;
            }
            if (grown >= 32) {
                break;
            }
        }
        for (Animal animal : level.getEntitiesOfClass(Animal.class,
                player.getBoundingBox().inflate(5), a -> a.isAlive() && a.isBaby())) {
            animal.setAge(0);
            grown++;
        }
        if (grown == 0) {
            error(player, "error.aeonpaths.cultivate_none");
            return false;
        }
        player.displayClientMessage(Component.translatable("message.aeonpaths.cultivate_done", grown), false);
        return true;
    }

    /** 丰饶·植被织毯：把周围裸露地表改造成草地并点缀花草（真实修改世界）。 */
    private static boolean weave(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        BlockPos center = player.blockPosition();
        List<Block> flora = List.of(Blocks.SHORT_GRASS, Blocks.DANDELION, Blocks.POPPY,
                Blocks.OXEYE_DAISY, Blocks.CORNFLOWER, Blocks.AZURE_BLUET);
        int converted = 0;
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                if (dx * dx + dz * dz > 17) {
                    continue;
                }
                BlockPos surface = null;
                for (int dy = 2; dy >= -5; dy--) {
                    BlockPos pos = center.offset(dx, dy, dz);
                    if (!level.getBlockState(pos).isAir()) {
                        surface = pos;
                        break;
                    }
                }
                if (surface == null) {
                    continue;
                }
                Block block = level.getBlockState(surface).getBlock();
                BlockPos above = surface.above();
                if (!level.getBlockState(above).isAir()) {
                    continue;
                }
                if (block == Blocks.DIRT || block == Blocks.STONE || block == Blocks.GRAVEL
                        || block == Blocks.SAND || block == Blocks.COARSE_DIRT || block == Blocks.ROOTED_DIRT) {
                    level.setBlock(surface, Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                    converted++;
                    block = Blocks.GRASS_BLOCK;
                }
                if (block == Blocks.GRASS_BLOCK && player.getRandom().nextFloat() < 0.3f) {
                    level.setBlock(above, flora.get(player.getRandom().nextInt(flora.size())).defaultBlockState(), 2);
                }
            }
        }
        if (converted == 0) {
            error(player, "error.aeonpaths.weave_none");
            return false;
        }
        player.displayClientMessage(Component.translatable("message.aeonpaths.weave_done", converted), false);
        return true;
    }

    /** 丰饶·生命果实（阶段 IV）：培育一枚带命途标记的果实，吃下触发额外生机效果（见 onItemConsumed）。 */
    private static boolean lifeFruit(ServerPlayer player) {
        ItemStack fruit = new ItemStack(Items.GOLDEN_APPLE);
        fruit.set(DataComponents.CUSTOM_NAME, Component.translatable("item.aeonpaths.life_fruit"));
        CompoundTag tag = new CompoundTag();
        tag.putString("aeonpaths", "life_fruit");
        fruit.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        giveItem(player, fruit);
        player.displayClientMessage(Component.translatable("message.aeonpaths.fruit_created"), false);
        return true;
    }

    /** 吃下生命果实时的额外效果（由 PathEvents 的用物完成事件调用）。 */
    public static void onItemConsumed(ServerPlayer player, ItemStack stack) {
        String marker = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                .copyTag().getString("aeonpaths");
        if (!"life_fruit".equals(marker)) {
            return;
        }
        player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 200, 1, false, false));
        player.addEffect(new MobEffectInstance(MobEffects.ABSORPTION, 400, 1, false, false));
        player.displayClientMessage(Component.translatable("message.aeonpaths.fruit_eaten"), true);
    }

    // ---------- 装置（布下后持续生效，状态存 CreationData.devices） ----------

    private static String encodeDevice(String kind, ServerPlayer player, BlockPos pos, long extra) {
        return kind + ";" + player.level().dimension().location() + ";" + pos.getX() + ";" + pos.getY()
                + ";" + pos.getZ() + ";" + extra;
    }

    private static BlockPos placementPos(ServerPlayer player) {
        if (player.pick(8.0, 1.0f, false) instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            return hit.getBlockPos().relative(hit.getDirection());
        }
        return player.blockPosition().relative(player.getDirection(), 2);
    }

    private static boolean placeDevice(ServerPlayer player, String kind, Block block, int maxCount,
                                       long extra, String limitKey, String placedKey) {
        CreationData data = creation(player);
        if (data.countDevices(kind) >= maxCount) {
            error(player, limitKey);
            return false;
        }
        BlockPos pos = placementPos(player);
        if (!player.level().getBlockState(pos).canBeReplaced()) {
            error(player, "error.aeonpaths.place_fail");
            return false;
        }
        player.level().setBlock(pos, block.defaultBlockState(), 3);
        data.devices.add(encodeDevice(kind, player, pos, extra));
        player.displayClientMessage(Component.translatable(placedKey, data.countDevices(kind)), false);
        return true;
    }

    private static boolean placeTrap(ServerPlayer player) {
        return placeDevice(player, "trap", Blocks.STONE_PRESSURE_PLATE, 3, 0,
                "error.aeonpaths.trap_limit", "message.aeonpaths.trap_set");
    }

    private static boolean placeTrick(ServerPlayer player) {
        return placeDevice(player, "trick", Blocks.NOTE_BLOCK, 2, 0,
                "error.aeonpaths.trick_limit", "message.aeonpaths.trick_set");
    }

    private static boolean placeNode(ServerPlayer player) {
        return placeDevice(player, "node", Blocks.SEA_LANTERN, 3, 0,
                "error.aeonpaths.node_limit", "message.aeonpaths.node_placed");
    }

    private static boolean placeEruditionDevice(ServerPlayer player) {
        return placeDevice(player, "device", Blocks.SMITHING_TABLE, 2, 0,
                "error.aeonpaths.device_limit", "message.aeonpaths.device_placed");
    }

    /** 毁灭·定向爆破：安放爆破装置（外观为 TNT），3 秒后真实引爆；提前拆掉即可拆除。 */
    private static boolean placeCharge(ServerPlayer player) {
        boolean ok = placeDevice(player, "charge", Blocks.TNT, 2,
                player.level().getGameTime() + 60,
                "error.aeonpaths.charge_limit", "message.aeonpaths.charge_set");
        if (ok) {
            player.level().playSound(null, player.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP,
                    SoundSource.PLAYERS, 0.8f, 0.6f);
        }
        return ok;
    }

    /** 虚无·虚无结构：在脚下具现 3×3 的临时虚无平台，30 秒后消散。 */
    private static boolean structure(ServerPlayer player) {
        CreationData data = creation(player);
        long expiry = player.level().getGameTime() + 600;
        BlockPos base = player.blockPosition().below();
        int placed = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                BlockPos pos = base.offset(dx, 0, dz);
                if (player.level().getBlockState(pos).canBeReplaced()) {
                    player.level().setBlock(pos, Blocks.BLACK_STAINED_GLASS.defaultBlockState(), 3);
                    data.devices.add(encodeDevice("platform", player, pos, expiry));
                    placed++;
                }
            }
        }
        if (placed == 0) {
            error(player, "error.aeonpaths.place_fail");
            return false;
        }
        player.displayClientMessage(Component.translatable("message.aeonpaths.platform_done"), false);
        return true;
    }

    // ---------- 造物与转化 ----------

    /** 欢愉·荒诞造物：具现一件完全随机的物品（偶尔有惊喜）。 */
    private static boolean conjure(ServerPlayer player) {
        List<ItemStack> pool = List.of(
                new ItemStack(Items.CAKE), new ItemStack(Items.FIREWORK_ROCKET, 3),
                new ItemStack(Items.GOLDEN_CARROT, 2), new ItemStack(Items.ENDER_PEARL),
                new ItemStack(Items.EXPERIENCE_BOTTLE, 4), new ItemStack(Items.TNT),
                new ItemStack(Items.AMETHYST_SHARD, 2), new ItemStack(Items.COOKIE, 4),
                new ItemStack(Items.EMERALD), new ItemStack(Items.MUSIC_DISC_CAT));
        ItemStack gift = player.getRandom().nextFloat() < 0.05f
                ? new ItemStack(Items.DIAMOND)
                : pool.get(player.getRandom().nextInt(pool.size())).copy();
        giveItem(player, gift);
        player.displayClientMessage(Component.translatable("message.aeonpaths.conjure_got",
                gift.getDisplayName()), false);
        return true;
    }

    /** 巡猎·狩猎武装：具现一套猎具（弓 + 箭矢）。 */
    private static boolean armory(ServerPlayer player) {
        giveItem(player, new ItemStack(Items.BOW));
        giveItem(player, new ItemStack(Items.ARROW, 16));
        giveItem(player, new ItemStack(Items.SPECTRAL_ARROW, 4));
        player.displayClientMessage(Component.translatable("message.aeonpaths.armory_done"), false);
        return true;
    }

    /** 虚无·虚无容器：把手持的一组物品存入虚无，或从虚无中取出（只存物品本体，附魔会被虚无磨平）。 */
    private static boolean vault(ServerPlayer player) {
        CreationData data = creation(player);
        ItemStack hand = player.getMainHandItem();
        if (!hand.isEmpty() && data.voidCount == 0) {
            data.voidItemId = itemId(hand);
            data.voidCount = hand.getCount();
            player.displayClientMessage(Component.translatable("message.aeonpaths.vault_stored",
                    hand.getDisplayName(), data.voidCount), false);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            return true;
        }
        if (hand.isEmpty() && data.voidCount > 0) {
            ItemStack stack = new ItemStack(itemById(data.voidItemId), data.voidCount);
            player.displayClientMessage(Component.translatable("message.aeonpaths.vault_retrieved",
                    stack.getDisplayName(), data.voidCount), false);
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            data.voidItemId = "";
            data.voidCount = 0;
            return true;
        }
        error(player, !hand.isEmpty() ? "error.aeonpaths.vault_occupied" : "error.aeonpaths.vault_empty");
        return false;
    }

    /** 记忆·记忆造物：潜行释放记住手持物品（的"形"），普通释放按记忆具现一份。 */
    private static boolean memorizeCreate(ServerPlayer player) {
        CreationData data = creation(player);
        if (player.isShiftKeyDown()) {
            ItemStack hand = player.getMainHandItem();
            if (hand.isEmpty()) {
                error(player, "error.aeonpaths.memorize_empty_hand");
                return false;
            }
            data.memItemId = itemId(hand);
            data.memCount = Math.min(hand.getCount(), 32);
            player.displayClientMessage(Component.translatable("message.aeonpaths.memorize_set",
                    hand.getDisplayName(), data.memCount), false);
            return true;
        }
        if (data.memCount <= 0) {
            error(player, "error.aeonpaths.memorize_none");
            return false;
        }
        ItemStack stack = new ItemStack(itemById(data.memItemId), data.memCount);
        giveItem(player, stack);
        player.displayClientMessage(Component.translatable("message.aeonpaths.memorize_created",
                stack.getDisplayName()), false);
        return true;
    }

    private static int xpForLevel(int level) {
        if (level <= 16) {
            return level * level + 6 * level;
        }
        if (level <= 31) {
            return (int) (2.5 * level * level - 40.5 * level + 360);
        }
        return (int) (4.5 * level * level - 162.5 * level + 2220);
    }

    private static int currentXpPoints(ServerPlayer player) {
        return xpForLevel(player.experienceLevel)
                + Math.round(player.experienceProgress * player.getXpNeededForNextLevel());
    }

    /** 记忆·记忆容器：经验银行。潜行释放存入（单次至多 200 点），普通释放全部取出。 */
    private static boolean vessel(ServerPlayer player) {
        CreationData data = creation(player);
        if (player.isShiftKeyDown()) {
            int points = currentXpPoints(player);
            int store = Math.min(Math.min(200, points), 1000 - data.xpBank);
            if (store <= 0 && data.xpBank >= 1000) {
                error(player, "error.aeonpaths.vessel_full");
                return false;
            }
            if (store < 10) {
                error(player, "error.aeonpaths.vessel_no_xp");
                return false;
            }
            player.setExperiencePoints(points - store);
            data.xpBank += store;
            player.displayClientMessage(Component.translatable("message.aeonpaths.vessel_stored",
                    store, data.xpBank), false);
            return true;
        }
        if (data.xpBank <= 0) {
            error(player, "error.aeonpaths.vessel_empty");
            return false;
        }
        player.setExperiencePoints(currentXpPoints(player) + data.xpBank);
        player.displayClientMessage(Component.translatable("message.aeonpaths.vessel_withdrew", data.xpBank), false);
        data.xpBank = 0;
        return true;
    }

    private record Convert(Item in, int inCount, Item out, int outCount) {
    }

    private static final List<Convert> TRANSMUTES = List.of(
            new Convert(Items.COBBLESTONE, 1, Items.STONE, 1),
            new Convert(Items.GRAVEL, 1, Items.FLINT, 1),
            new Convert(Items.SAND, 1, Items.GLASS, 1),
            new Convert(Items.CLAY_BALL, 1, Items.BRICK, 1),
            new Convert(Items.SNOW_BLOCK, 1, Items.ICE, 1),
            new Convert(Items.ROTTEN_FLESH, 1, Items.LEATHER, 1),
            new Convert(Items.BONE, 1, Items.BONE_MEAL, 3),
            new Convert(Items.WHEAT, 1, Items.BREAD, 1),
            new Convert(Items.POTATO, 1, Items.BAKED_POTATO, 1),
            new Convert(Items.STRING, 4, Items.WHITE_WOOL, 1));

    private static final List<Convert> DECONSTRUCTS = List.of(
            new Convert(Items.IRON_SWORD, 1, Items.IRON_INGOT, 1),
            new Convert(Items.IRON_PICKAXE, 1, Items.IRON_INGOT, 2),
            new Convert(Items.IRON_AXE, 1, Items.IRON_INGOT, 2),
            new Convert(Items.IRON_SHOVEL, 1, Items.IRON_INGOT, 1),
            new Convert(Items.IRON_HOE, 1, Items.IRON_INGOT, 1),
            new Convert(Items.IRON_HELMET, 1, Items.IRON_INGOT, 3),
            new Convert(Items.IRON_CHESTPLATE, 1, Items.IRON_INGOT, 4),
            new Convert(Items.IRON_LEGGINGS, 1, Items.IRON_INGOT, 4),
            new Convert(Items.IRON_BOOTS, 1, Items.IRON_INGOT, 2),
            new Convert(Items.SHIELD, 1, Items.IRON_INGOT, 1),
            new Convert(Items.BOW, 1, Items.STRING, 2),
            new Convert(Items.GOLDEN_SWORD, 1, Items.GOLD_INGOT, 1),
            new Convert(Items.GOLDEN_PICKAXE, 1, Items.GOLD_INGOT, 2),
            new Convert(Items.GOLDEN_AXE, 1, Items.GOLD_INGOT, 2),
            new Convert(Items.GOLDEN_SHOVEL, 1, Items.GOLD_INGOT, 1),
            new Convert(Items.GOLDEN_HOE, 1, Items.GOLD_INGOT, 1),
            new Convert(Items.GOLDEN_HELMET, 1, Items.GOLD_INGOT, 3),
            new Convert(Items.GOLDEN_CHESTPLATE, 1, Items.GOLD_INGOT, 4),
            new Convert(Items.GOLDEN_LEGGINGS, 1, Items.GOLD_INGOT, 4),
            new Convert(Items.GOLDEN_BOOTS, 1, Items.GOLD_INGOT, 2),
            new Convert(Items.DIAMOND_SWORD, 1, Items.DIAMOND, 1),
            new Convert(Items.DIAMOND_PICKAXE, 1, Items.DIAMOND, 2),
            new Convert(Items.DIAMOND_AXE, 1, Items.DIAMOND, 2),
            new Convert(Items.DIAMOND_SHOVEL, 1, Items.DIAMOND, 1),
            new Convert(Items.DIAMOND_HOE, 1, Items.DIAMOND, 1),
            new Convert(Items.DIAMOND_HELMET, 1, Items.DIAMOND, 3),
            new Convert(Items.DIAMOND_CHESTPLATE, 1, Items.DIAMOND, 4),
            new Convert(Items.DIAMOND_LEGGINGS, 1, Items.DIAMOND, 4),
            new Convert(Items.DIAMOND_BOOTS, 1, Items.DIAMOND, 2));

    /** 智识·知识具现：按已解析的规律转化手持物品。 */
    private static boolean transmute(ServerPlayer player) {
        ItemStack hand = player.getMainHandItem();
        for (Convert rule : TRANSMUTES) {
            if (hand.getItem() == rule.in()) {
                int conversions = hand.getCount() / rule.inCount();
                if (conversions == 0) {
                    break;
                }
                hand.shrink(conversions * rule.inCount());
                ItemStack result = new ItemStack(rule.out(), conversions * rule.outCount());
                giveItem(player, result);
                player.displayClientMessage(Component.translatable("message.aeonpaths.transmute_done",
                        result.getDisplayName(), result.getCount()), false);
                return true;
            }
        }
        error(player, "error.aeonpaths.transmute_none");
        return false;
    }

    /** 毁灭·物质拆解：把手持装备拆回基础材料（附魔随之消散）。 */
    private static boolean deconstruct(ServerPlayer player) {
        ItemStack hand = player.getMainHandItem();
        for (Convert rule : DECONSTRUCTS) {
            if (hand.getItem() == rule.in()) {
                int total = hand.getCount() * rule.outCount();
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                ItemStack result = new ItemStack(rule.out(), total);
                giveItem(player, result);
                player.displayClientMessage(Component.translatable("message.aeonpaths.deconstruct_done",
                        result.getDisplayName(), total), false);
                return true;
            }
        }
        error(player, "error.aeonpaths.deconstruct_none");
        return false;
    }

    // ---------- 具现实体（高阶创造） ----------

    private static Entity findEntity(MinecraftServer server, UUID uuid) {
        for (ServerLevel level : server.getAllLevels()) {
            Entity entity = level.getEntity(uuid);
            if (entity != null) {
                return entity;
            }
        }
        return null;
    }

    /** 巡猎·猎犬具现（阶段 IV）：召唤一只永久追随的驯服猎犬，同时只能有一只。 */
    private static boolean summonHound(ServerPlayer player) {
        CreationData data = creation(player);
        if (!data.houndUuid.isEmpty()) {
            Entity existing = findEntity(player.getServer(), UUID.fromString(data.houndUuid));
            if (existing != null && existing.isAlive()) {
                error(player, "error.aeonpaths.hound_exists");
                return false;
            }
            data.houndUuid = "";
        }
        Wolf wolf = EntityType.WOLF.create(player.level());
        if (wolf == null) {
            return false;
        }
        wolf.moveTo(player.getX() + 1.0, player.getY(), player.getZ() + 1.0, player.getYRot(), 0.0f);
        wolf.tame(player);
        wolf.setCustomName(Component.translatable("entity.aeonpaths.hound"));
        wolf.setCustomNameVisible(true);
        player.level().addFreshEntity(wolf);
        data.houndUuid = wolf.getUUID().toString();
        player.displayClientMessage(Component.translatable("message.aeonpaths.hound_summoned"), false);
        return true;
    }

    /** 记忆·忆灵培育（阶段 IV）：具现一只忆灵（悦灵），陪伴 5 分钟后消散。 */
    private static boolean summonSpirit(ServerPlayer player) {
        Allay allay = EntityType.ALLAY.create(player.level());
        if (allay == null) {
            return false;
        }
        allay.moveTo(player.getX(), player.getY() + 1.0, player.getZ(), player.getYRot(), 0.0f);
        allay.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.AMETHYST_SHARD));
        allay.getBrain().setMemory(MemoryModuleType.LIKED_PLAYER, player.getUUID());
        allay.setCustomName(Component.translatable("entity.aeonpaths.spirit"));
        allay.setCustomNameVisible(true);
        player.level().addFreshEntity(allay);
        creation(player).companions.add("allay;" + allay.getUUID() + ";" + (player.level().getGameTime() + 6000));
        player.displayClientMessage(Component.translatable("message.aeonpaths.spirit_summoned"), false);
        return true;
    }

    /** 智识·智能机械（阶段 IV）：组装一台演算机体（铁傀儡），服役 3 分钟，会跟随与迎敌。 */
    private static boolean summonMech(ServerPlayer player) {
        IronGolem golem = EntityType.IRON_GOLEM.create(player.level());
        if (golem == null) {
            return false;
        }
        golem.moveTo(player.getX() + 1.5, player.getY(), player.getZ(), player.getYRot(), 0.0f);
        golem.setPlayerCreated(true);
        golem.setCustomName(Component.translatable("entity.aeonpaths.mech"));
        golem.setCustomNameVisible(true);
        player.level().addFreshEntity(golem);
        creation(player).companions.add("golem;" + golem.getUUID() + ";" + (player.level().getGameTime() + 3600));
        player.displayClientMessage(Component.translatable("message.aeonpaths.mech_summoned"), false);
        return true;
    }

    // ---------- 装置与伙伴的持续处理（每秒，由 tickSecond 调用） ----------

    private static void processCreations(ServerPlayer player, PlayerPathData data, long gameTime) {
        CreationData creation = creation(player);
        if (!creation.devices.isEmpty()) {
            List<String> remaining = new ArrayList<>();
            for (String entry : creation.devices) {
                if (processDevice(player, data, creation, entry, gameTime)) {
                    remaining.add(entry);
                }
            }
            creation.devices.clear();
            creation.devices.addAll(remaining);
        }
        processCompanions(player, gameTime);
    }

    /** 伙伴结算（跟随/到期消散）。令使状态下装置休眠，但伙伴仍要结算——从 processCreations 拆出共用。 */
    private static void processCompanions(ServerPlayer player, long gameTime) {
        CreationData creation = creation(player);
        if (!creation.companions.isEmpty()) {
            List<String> remaining = new ArrayList<>();
            for (String entry : creation.companions) {
                if (processCompanion(player, entry, gameTime)) {
                    remaining.add(entry);
                }
            }
            creation.companions.clear();
            creation.companions.addAll(remaining);
        }
    }

    /** 返回 true 表示装置继续存在；false 表示应移除记录。 */
    private static boolean processDevice(ServerPlayer owner, PlayerPathData ownerData, CreationData creation,
                                         String entry, long gameTime) {
        String[] parts = entry.split(";");
        if (parts.length < 6) {
            return false;
        }
        String kind = parts[0];
        ServerLevel level = owner.getServer().getLevel(
                ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(parts[1])));
        if (level == null) {
            return true;
        }
        BlockPos pos = new BlockPos(Integer.parseInt(parts[2]), Integer.parseInt(parts[3]), Integer.parseInt(parts[4]));
        long extra = Long.parseLong(parts[5]);
        Block block = level.getBlockState(pos).getBlock();
        switch (kind) {
            case "trap" -> {
                if (block != Blocks.STONE_PRESSURE_PLATE) {
                    return false;
                }
                List<Monster> prey = level.getEntitiesOfClass(Monster.class,
                        new AABB(pos).inflate(1.1), m -> m.isAlive());
                if (prey.isEmpty()) {
                    return true;
                }
                Monster target = prey.get(0);
                target.hurt(level.damageSources().magic(), 10.0f);
                target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 3, false, false));
                level.playSound(null, pos, SoundEvents.ARROW_HIT_PLAYER, SoundSource.BLOCKS, 0.8f, 1.0f);
                level.sendParticles(ParticleTypes.CRIT, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                        10, 0.4, 0.3, 0.4, 0.1);
                owner.displayClientMessage(Component.translatable("message.aeonpaths.trap_triggered"), true);
                return false;
            }
            case "charge" -> {
                if (gameTime < extra) {
                    return true;
                }
                if (block == Blocks.TNT) {
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                    level.explode(null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                            3.0f, false, Level.ExplosionInteraction.BLOCK);
                }
                return false;
            }
            case "platform" -> {
                if (gameTime < extra) {
                    return true;
                }
                if (block == Blocks.BLACK_STAINED_GLASS) {
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
                }
                return false;
            }
            case "node" -> {
                if (block != Blocks.SEA_LANTERN) {
                    return false;
                }
                boolean network = AeonPath.HARMONY.id().equals(ownerData.currentPathId)
                        && ownerData.stage().index() >= 3;
                double radius = network ? 14.0 : 10.0;
                Vec3 centerPos = pos.getCenter();
                for (ServerPlayer target : level.getEntitiesOfClass(ServerPlayer.class,
                        new AABB(pos).inflate(radius), p -> p.isAlive())) {
                    if (target.position().distanceToSqr(centerPos) <= radius * radius) {
                        target.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 60, 0, false, false));
                        if (network) {
                            target.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 60, 0, false, false));
                        }
                    }
                }
                return true;
            }
            case "trick" -> {
                if (block != Blocks.NOTE_BLOCK) {
                    return false;
                }
                List<LivingEntity> victims = level.getEntitiesOfClass(LivingEntity.class,
                        new AABB(pos).inflate(2.2), e -> e.isAlive() && !(e instanceof Player));
                if (victims.isEmpty()) {
                    return true;
                }
                LivingEntity victim = victims.get(0);
                switch (owner.getRandom().nextInt(4)) {
                    case 0 -> {
                        victim.setDeltaMovement(victim.getDeltaMovement().x, 1.25, victim.getDeltaMovement().z);
                        victim.hurtMarked = true;
                    }
                    case 1 -> {
                        victim.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 160, 0, false, false));
                        victim.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 100, 1, false, false));
                    }
                    case 2 -> victim.hurt(level.damageSources().magic(), 3.0f);
                    default -> {
                        victim.addEffect(new MobEffectInstance(MobEffects.LEVITATION, 40, 1, false, false));
                    }
                }
                level.playSound(null, pos, SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.BLOCKS, 0.7f, 1.0f);
                level.sendParticles(ParticleTypes.FIREWORK, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5,
                        14, 0.4, 0.4, 0.4, 0.15);
                owner.displayClientMessage(Component.translatable("message.aeonpaths.trick_triggered"), true);
                return false;
            }
            case "device" -> {
                if (block != Blocks.SMITHING_TABLE) {
                    return false;
                }
                if (owner.level() == level && owner.position().distanceToSqr(pos.getCenter()) <= 100.0
                        && gameTime - creation.lastDeviceTick >= 100) {
                    creation.lastDeviceTick = gameTime;
                    grantResource(owner, 1, true);
                    owner.giveExperiencePoints(1);
                    owner.addEffect(new MobEffectInstance(MobEffects.DIG_SPEED, 60, 0, false, false));
                }
                return true;
            }
            default -> {
                return false;
            }
        }
    }

    /** 返回 true 表示伙伴记录继续保留。 */
    private static boolean processCompanion(ServerPlayer owner, String entry, long gameTime) {
        String[] parts = entry.split(";");
        if (parts.length < 3) {
            return false;
        }
        Entity entity = findEntity(owner.getServer(), UUID.fromString(parts[1]));
        if (entity == null || !entity.isAlive()) {
            // 找不到（区块未加载等）时保留到到期为止；已死亡则清除记录
            return gameTime < Long.parseLong(parts[2]);
        }
        if (gameTime >= Long.parseLong(parts[2])) {
            if (entity.level() instanceof ServerLevel level) {
                level.sendParticles(ParticleTypes.POOF, entity.getX(), entity.getY() + 1.0, entity.getZ(),
                        16, 0.4, 0.5, 0.4, 0.05);
            }
            entity.discard();
            return false;
        }
        if ("golem".equals(parts[0]) && entity.level() == owner.level()
                && entity.position().distanceToSqr(owner.position()) > 196.0) {
            entity.teleportTo(owner.getX(), owner.getY(), owner.getZ());
        }
        return true;
    }

    /** 转锚/强制锚定/重置时调用：旧命途的造物随之消散（猎犬作为驯服宠物留在世界中）。 */
    // ================= V0.8 令使权能效果 =================

    /** 丰饶·令使「万物生长」：半径 16 生态扩张（干涉队列）+ 治愈范围内的玩家与动物。 */
    private static boolean emissaryGrowth(ServerPlayer player) {
        InterferenceService.startDirect(player, PathAbility.ABUNDANCE_EXPAND, 16);
        for (LivingEntity entity : player.level().getEntitiesOfClass(LivingEntity.class,
                player.getBoundingBox().inflate(16),
                e -> e.isAlive() && (e instanceof ServerPlayer || e instanceof Animal))) {
            entity.heal(10.0f);
            if (entity instanceof ServerPlayer target) {
                target.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 200, 1, false, false));
            }
        }
        player.displayClientMessage(Component.translatable("message.aeonpaths.emissary_abundance"), true);
        return true;
    }

    /** 巡猎·令使「天弓裁决」：裁决 40 格内所有怪物（巨额伤害+发光+减速）。 */
    private static boolean emissaryJudgment(ServerPlayer player) {
        List<Monster> targets = player.level().getEntitiesOfClass(Monster.class,
                player.getBoundingBox().inflate(40), m -> m.isAlive());
        if (targets.isEmpty()) {
            error(player, "error.aeonpaths.ability_no_target");
            return false;
        }
        float damage = empoweredDamage(player, 40.0f);
        for (Monster monster : targets) {
            monster.hurt(player.level().damageSources().magic(), damage);
            monster.addEffect(new MobEffectInstance(MobEffects.GLOWING, 1200, 0, false, false));
            monster.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 100, 1, false, false));
        }
        player.displayClientMessage(Component.translatable("message.aeonpaths.emissary_hunt",
                targets.size()), true);
        return true;
    }

    /** 毁灭·令使「终焉宣告」：半径 11 的终焉崩解（干涉队列分批执行，无预算限制）。 */
    private static boolean emissaryRuin(ServerPlayer player) {
        return InterferenceService.startDirect(player, PathAbility.DESTRUCTION_RUIN, 11);
    }

    /** 虚无·令使「万物归寂」：熄灭半径 16 的光源（干涉队列），并令 20 格内怪物凋零、失明、遗忘目标。 */
    private static boolean emissarySilence(ServerPlayer player) {
        int affected = 0;
        for (Monster monster : player.level().getEntitiesOfClass(Monster.class,
                player.getBoundingBox().inflate(20), m -> m.isAlive())) {
            monster.addEffect(new MobEffectInstance(MobEffects.WITHER, 200, 2, false, false));
            monster.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 100, 0, false, false));
            monster.setTarget(null);
            affected++;
        }
        boolean opStarted = InterferenceService.startDirect(player, PathAbility.NIHILITY_ZONE, 16, true);
        if (affected == 0 && !opStarted) {
            error(player, "error.aeonpaths.ability_no_target");
            return false;
        }
        player.displayClientMessage(Component.translatable("message.aeonpaths.emissary_nihility"), true);
        return true;
    }

    /** 记忆·令使「时光倒流」：回满生命与饱食、清除负面状态、回到记忆锚点，并恢复历史快照区域。 */
    private static boolean emissaryRewind(ServerPlayer player) {
        player.setHealth(player.getMaxHealth());
        player.getFoodData().setFoodLevel(20);
        player.getFoodData().setSaturation(10.0f);
        for (MobEffectInstance effect : new ArrayList<>(player.getActiveEffects())) {
            if (!effect.getEffect().value().isBeneficial()) {
                player.removeEffect(effect.getEffect());
            }
        }
        ExplorationData exploration = PathService.exploration(player);
        String dimension = player.level().dimension().location().toString();
        if (exploration.hasAnchor && exploration.anchorDim.equals(dimension)) {
            player.teleportTo(exploration.anchorX + 0.5, exploration.anchorY, exploration.anchorZ + 0.5);
        }
        InterferenceService.startDirect(player, PathAbility.REMEMBRANCE_RESTORE, 0, true);
        player.displayClientMessage(Component.translatable("message.aeonpaths.emissary_remembrance"), true);
        return true;
    }

    /** 智识·令使「真理具现」：半径 12 物质重组（干涉队列）+ 大量经验。 */
    private static boolean emissaryTruth(ServerPlayer player) {
        InterferenceService.startDirect(player, PathAbility.ERUDITION_RESTRUCTURE, 12, true);
        player.giveExperiencePoints(150);
        player.displayClientMessage(Component.translatable("message.aeonpaths.emissary_erudition"), true);
        return true;
    }

    // ================= V0.9 令使被动与第二令使主动 =================

    /** 令使被动（每秒结算）：取代原命途被动，强度为化身级别。 */
    private static void applyEmissaryPassive(ServerPlayer player, AeonPath path, long gameTime) {
        switch (path) {
            case ABUNDANCE -> {
                // 不朽之躯：持续再生 + 饱食维系
                player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 70, 0, false, false));
                if (gameTime % 600 == 0 && player.getFoodData().getFoodLevel() < 18) {
                    player.getFoodData().eat(1, 0.5f);
                }
            }
            case HUNT -> {
                // 疾风化身：常驻迅捷 + 每 10 秒为 24 格内猎物打上发光标记
                player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 70, 0, false, false));
                if (gameTime % 200 == 0) {
                    for (Monster monster : player.level().getEntitiesOfClass(Monster.class,
                            player.getBoundingBox().inflate(24), m -> m.isAlive())) {
                        monster.addEffect(new MobEffectInstance(MobEffects.GLOWING, 100, 0, false, false));
                    }
                }
            }
            case DESTRUCTION -> {
                // 湮灭之心：常驻力量 + 每 2 秒灼伤 6 格内的敌人
                player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_BOOST, 70, 0, false, false));
                if (gameTime % 40 == 0) {
                    for (Monster monster : player.level().getEntitiesOfClass(Monster.class,
                            player.getBoundingBox().inflate(6), m -> m.isAlive())) {
                        monster.hurt(player.level().damageSources().magic(), 2.0f);
                    }
                }
            }
            case ELATION -> {
                // 永乐之魂：常驻幸运 II + 每 30 秒随机获得一条强力增益
                player.addEffect(new MobEffectInstance(MobEffects.LUCK, 70, 1, false, false));
                long slot = gameTime / 20 + (player.getUUID().hashCode() & 0x3FF);
                if (slot % 30 == 0) {
                    List<MobEffectInstance> pool = List.of(
                            new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 200, 1, false, false),
                            new MobEffectInstance(MobEffects.JUMP, 200, 1, false, false),
                            new MobEffectInstance(MobEffects.DIG_SPEED, 200, 1, false, false),
                            new MobEffectInstance(MobEffects.DAMAGE_BOOST, 200, 0, false, false),
                            new MobEffectInstance(MobEffects.NIGHT_VISION, 240, 0, false, false));
                    player.addEffect(pool.get(player.getRandom().nextInt(pool.size())));
                }
            }
            case NIHILITY -> {
                // 虚无之影：夜视 + 抗性 + 抹除黑暗类效果；身边的敌人会遗忘你
                player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 240, 0, false, false));
                player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 70, 0, false, false));
                player.removeEffect(MobEffects.BLINDNESS);
                player.removeEffect(MobEffects.DARKNESS);
                if (gameTime % 100 == 0) {
                    for (Monster monster : player.level().getEntitiesOfClass(Monster.class,
                            player.getBoundingBox().inflate(12),
                            m -> m.isAlive() && m.getTarget() == player)) {
                        monster.setTarget(null);
                    }
                }
            }
            case REMEMBRANCE -> {
                // 永恒记忆：夜视 + 经验如记忆般自行回流
                player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 240, 0, false, false));
                if (gameTime % 200 == 0) {
                    player.giveExperiencePoints(3);
                }
            }
            case ERUDITION -> {
                // 全知回路：急速 II + 算力盈余（每 30 秒 +1 资源）
                player.addEffect(new MobEffectInstance(MobEffects.DIG_SPEED, 70, 1, false, false));
                if (gameTime % 600 == 0) {
                    grantResource(player, 1, false);
                }
            }
            case HARMONY -> {
                // 万众同心：自身与 10 格内同伴持续再生
                player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 70, 0, false, false));
                if (gameTime % 20 == 0) {
                    for (ServerPlayer ally : player.level().getEntitiesOfClass(ServerPlayer.class,
                            player.getBoundingBox().inflate(10), p -> p != player && p.isAlive())) {
                        ally.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 70, 0, false, false));
                    }
                }
            }
        }
    }

    /** 丰饶·令使「生命礼赞」：治愈并净化 12 格内的玩家，动物一并治愈。 */
    private static boolean emissaryHymn(ServerPlayer player) {
        for (LivingEntity entity : player.level().getEntitiesOfClass(LivingEntity.class,
                player.getBoundingBox().inflate(12),
                e -> e.isAlive() && (e instanceof ServerPlayer || e instanceof Animal))) {
            entity.heal(8.0f);
            if (entity instanceof ServerPlayer target) {
                for (MobEffectInstance effect : new ArrayList<>(target.getActiveEffects())) {
                    if (!effect.getEffect().value().isBeneficial()) {
                        target.removeEffect(effect.getEffect());
                    }
                }
            }
        }
        return true;
    }

    /** 巡猎·令使「绝影」：沿视线方向突进至多 10 格（逐格找落点），并获得爆发速度。 */
    private static boolean emissaryDash(ServerPlayer player) {
        Vec3 look = player.getLookAngle();
        Vec3 origin = player.position();
        for (int d = 10; d >= 2; d--) {
            double tx = origin.x + look.x * d;
            double tz = origin.z + look.z * d;
            BlockPos feet = BlockPos.containing(tx, origin.y, tz);
            if (player.level().getBlockState(feet).isAir()
                    && player.level().getBlockState(feet.above()).isAir()
                    && !player.level().getBlockState(feet.below()).isAir()) {
                player.teleportTo(tx, origin.y, tz);
                player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 100, 2, false, false));
                player.level().playSound(null, player.blockPosition(), SoundEvents.ENDERMAN_TELEPORT,
                        SoundSource.PLAYERS, 0.6f, 1.4f);
                return true;
            }
        }
        error(player, "error.aeonpaths.ability_no_target");
        return false;
    }

    /** 毁灭·令使「湮灭新星」：8 格内所有实体吃高额魔法伤害并被强力击飞（不伤方块）。 */
    private static boolean emissaryNova(ServerPlayer player) {
        List<LivingEntity> targets = player.level().getEntitiesOfClass(LivingEntity.class,
                player.getBoundingBox().inflate(8), e -> e != player && e.isAlive());
        if (targets.isEmpty()) {
            error(player, "error.aeonpaths.ability_no_target");
            return false;
        }
        for (LivingEntity target : targets) {
            target.hurt(player.level().damageSources().magic(), empoweredDamage(player, 25.0f));
            Vec3 dir = target.position().subtract(player.position());
            dir = new Vec3(dir.x, 0, dir.z);
            if (dir.lengthSqr() > 0.001) {
                target.setDeltaMovement(dir.normalize().scale(1.6).add(0, 0.5, 0));
                target.hurtMarked = true;
            }
        }
        player.serverLevel().sendParticles(ParticleTypes.EXPLOSION_EMITTER,
                player.getX(), player.getY() + 1.0, player.getZ(), 1, 0, 0, 0, 0);
        return true;
    }

    /** 欢愉·令使「狂欢时刻」：16 格内所有玩家各获得三条随机强力增益（30 秒）。 */
    private static boolean emissaryCarnival(ServerPlayer player) {
        List<MobEffectInstance> pool = List.of(
                new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 600, 1, false, false),
                new MobEffectInstance(MobEffects.JUMP, 600, 1, false, false),
                new MobEffectInstance(MobEffects.DIG_SPEED, 600, 1, false, false),
                new MobEffectInstance(MobEffects.DAMAGE_BOOST, 600, 0, false, false),
                new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 600, 0, false, false),
                new MobEffectInstance(MobEffects.REGENERATION, 600, 0, false, false),
                new MobEffectInstance(MobEffects.LUCK, 600, 1, false, false));
        for (ServerPlayer target : player.level().getEntitiesOfClass(ServerPlayer.class,
                player.getBoundingBox().inflate(16), p -> p.isAlive())) {
            for (int i = 0; i < 3; i++) {
                target.addEffect(new MobEffectInstance(pool.get(player.getRandom().nextInt(pool.size()))));
            }
        }
        player.serverLevel().sendParticles(ParticleTypes.FIREWORK,
                player.getX(), player.getY() + 2.0, player.getZ(), 30, 1.2, 0.8, 1.2, 0.25);
        return true;
    }

    /** 虚无·令使「存在抹消」：抹消 16 格内最近的一只怪物（巨额虚空伤害）。 */
    private static boolean emissaryErase(ServerPlayer player) {
        Monster nearest = null;
        double best = Double.MAX_VALUE;
        for (Monster monster : player.level().getEntitiesOfClass(Monster.class,
                player.getBoundingBox().inflate(16), m -> m.isAlive())) {
            double dist = monster.distanceToSqr(player);
            if (dist < best) {
                best = dist;
                nearest = monster;
            }
        }
        if (nearest == null) {
            error(player, "error.aeonpaths.ability_no_target");
            return false;
        }
        nearest.hurt(player.level().damageSources().fellOutOfWorld(), 60.0f);
        player.serverLevel().sendParticles(ParticleTypes.SMOKE,
                nearest.getX(), nearest.getY() + 1.0, nearest.getZ(), 24, 0.4, 0.6, 0.4, 0.05);
        return true;
    }

    /** 记忆·令使「忆海回响」：召唤两只忆灵（悦灵）护卫 10 分钟。 */
    private static boolean emissarySpirits(ServerPlayer player) {
        for (int i = 0; i < 2; i++) {
            Allay allay = EntityType.ALLAY.create(player.level());
            if (allay == null) {
                continue;
            }
            allay.moveTo(player.getX() + (i == 0 ? 1.0 : -1.0), player.getY() + 1.0, player.getZ(),
                    player.getYRot(), 0.0f);
            allay.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.AMETHYST_SHARD));
            allay.getBrain().setMemory(MemoryModuleType.LIKED_PLAYER, player.getUUID());
            allay.setCustomName(Component.translatable("entity.aeonpaths.spirit"));
            allay.setCustomNameVisible(true);
            player.level().addFreshEntity(allay);
            creation(player).companions.add("allay;" + allay.getUUID() + ";"
                    + (player.level().getGameTime() + 12000));
        }
        return true;
    }

    /** 智识·令使「真理之瞳」：32 格内怪物全部发光 30 秒 + 16 格矿脉普查 + 自身夜视。 */
    private static boolean emissaryEye(ServerPlayer player) {
        for (Monster monster : player.level().getEntitiesOfClass(Monster.class,
                player.getBoundingBox().inflate(32), m -> m.isAlive())) {
            monster.addEffect(new MobEffectInstance(MobEffects.GLOWING, 600, 0, false, false));
        }
        player.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 1200, 0, false, false));
        BlockPos center = player.blockPosition();
        Map<Block, Integer> counts = new LinkedHashMap<>();
        int total = 0;
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-16, -16, -16), center.offset(16, 16, 16))) {
            BlockState state = player.level().getBlockState(pos);
            if (isOre(state)) {
                counts.merge(state.getBlock(), 1, Integer::sum);
                total++;
            }
        }
        if (total == 0) {
            player.displayClientMessage(Component.translatable("message.aeonpaths.scan_none"), true);
        } else {
            player.displayClientMessage(Component.translatable("message.aeonpaths.emissary_eye", total), true);
        }
        return true;
    }

    /** 同谐·令使「共鸣链接」：24 格内所有玩家回血并获得抗性与速度（30 秒）。 */
    private static boolean emissaryLink(ServerPlayer player) {
        for (ServerPlayer target : player.level().getEntitiesOfClass(ServerPlayer.class,
                player.getBoundingBox().inflate(24), p -> p.isAlive())) {
            target.heal(6.0f);
            target.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 600, 0, false, false));
            target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 600, 0, false, false));
        }
        return true;
    }

    public static void clearCreations(ServerPlayer player) {
        CreationData creation = creation(player);
        for (String entry : creation.devices) {
            String[] parts = entry.split(";");
            if (parts.length < 6) {
                continue;
            }
            ServerLevel level = player.getServer().getLevel(
                    ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(parts[1])));
            if (level == null) {
                continue;
            }
            BlockPos pos = new BlockPos(Integer.parseInt(parts[2]), Integer.parseInt(parts[3]),
                    Integer.parseInt(parts[4]));
            Block expected = switch (parts[0]) {
                case "trap" -> Blocks.STONE_PRESSURE_PLATE;
                case "charge" -> Blocks.TNT;
                case "platform" -> Blocks.BLACK_STAINED_GLASS;
                case "node" -> Blocks.SEA_LANTERN;
                case "trick" -> Blocks.NOTE_BLOCK;
                case "device" -> Blocks.SMITHING_TABLE;
                default -> null;
            };
            if (expected != null && level.getBlockState(pos).getBlock() == expected) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
            }
        }
        for (String entry : creation.companions) {
            String[] parts = entry.split(";");
            if (parts.length >= 2) {
                Entity entity = findEntity(player.getServer(), UUID.fromString(parts[1]));
                if (entity != null) {
                    entity.discard();
                }
            }
        }
        creation.devices.clear();
        creation.companions.clear();
        creation.voidItemId = "";
        creation.voidCount = 0;
        creation.memItemId = "";
        creation.memCount = 0;
        creation.xpBank = 0;
        creation.houndUuid = "";
    }

    private static boolean tryTeleportRandom(ServerPlayer player, int minRange, int maxRange, int attempts) {
        for (int i = 0; i < attempts; i++) {
            double angle = player.getRandom().nextDouble() * Math.PI * 2;
            double dist = minRange + player.getRandom().nextDouble() * (maxRange - minRange);
            int tx = (int) Math.floor(player.getX() + Math.cos(angle) * dist);
            int tz = (int) Math.floor(player.getZ() + Math.sin(angle) * dist);
            for (int dy = 6; dy >= -10; dy--) {
                BlockPos feet = new BlockPos(tx, player.getBlockY() + dy, tz);
                BlockState below = player.level().getBlockState(feet.below());
                if (below.isSolid() && !below.is(Blocks.LAVA)
                        && player.level().getBlockState(feet).isAir()
                        && player.level().getBlockState(feet.above()).isAir()) {
                    player.teleportTo(feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5);
                    return true;
                }
            }
        }
        return false;
    }

    /** 八方位词（0=北，顺时针）。 */
    private static Component directionTo(ServerPlayer player, Entity target) {
        double dx = target.getX() - player.getX();
        double dz = target.getZ() - player.getZ();
        int idx = (int) Math.round(Math.atan2(dx, -dz) / (Math.PI / 4)) & 7;
        return Component.translatable("direction.aeonpaths." + idx);
    }

    /** 毁灭·绝境爆发的冲击（比毁灭冲击更大）。 */
    private static void desperationBlast(ServerPlayer player) {
        for (LivingEntity target : player.level().getEntitiesOfClass(LivingEntity.class,
                player.getBoundingBox().inflate(5), e -> e != player && e.isAlive())) {
            target.hurt(player.level().damageSources().magic(), 7.0f);
            Vec3 dir = target.position().subtract(player.position());
            dir = new Vec3(dir.x, 0, dir.z);
            if (dir.lengthSqr() > 0.001) {
                dir = dir.normalize();
                target.setDeltaMovement(dir.scale(1.1).add(0, 0.4, 0));
                target.hurtMarked = true;
            }
        }
        player.level().playSound(null, player.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(),
                SoundSource.PLAYERS, 0.8f, 0.9f);
        player.serverLevel().sendParticles(ParticleTypes.EXPLOSION,
                player.getX(), player.getY() + 1.0, player.getZ(), 10, 0.8, 0.5, 0.8, 0.0);
        player.displayClientMessage(Component.translatable("message.aeonpaths.desperation_triggered"), true);
    }

    /** 欢愉·荒诞替身：受击时概率抵消伤害并戏剧性脱离。返回 true 表示已抵消。 */
    public static boolean tryElationDecoy(ServerPlayer player) {
        PlayerPathData data = PathService.data(player);
        if (!data.isAnchored() || !AeonPath.ELATION.id().equals(data.currentPathId)
                || data.stage().index() < 3 || EventService.isEmissary(player)) {
            return false; // V0.9：令使停用原命途权能（含欢愉替身）
        }
        ExplorationData exploration = PathService.exploration(player);
        long now = player.level().getGameTime();
        if (now - exploration.lastElationSaveTick < 600) {
            return false;
        }
        if (player.getRandom().nextFloat() >= 0.15f) {
            return false;
        }
        exploration.lastElationSaveTick = now;
        tryTeleportRandom(player, 3, 5, 8);
        player.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, 60, 0, false, false));
        player.displayClientMessage(Component.translatable("message.aeonpaths.decoy_triggered"), true);
        player.serverLevel().sendParticles(ParticleTypes.TOTEM_OF_UNDYING,
                player.getX(), player.getY() + 1.2, player.getZ(), 16, 0.5, 0.6, 0.5, 0.2);
        PathService.sync(player);
        return true;
    }

    /** 记忆·意识留存：死亡时留存一半经验。 */
    public static void onPlayerDeath(ServerPlayer player) {
        PlayerPathData data = PathService.data(player);
        if (data.isAnchored() && AeonPath.REMEMBRANCE.id().equals(data.currentPathId)
                && data.stage().index() >= 3 && player.totalExperience > 0) {
            PathService.exploration(player).deathXp = player.totalExperience / 2;
        }
    }

    /** 记忆·意识留存：复活时返还留存的经验。 */
    public static void onPlayerRespawn(ServerPlayer player) {
        ExplorationData exploration = PathService.exploration(player);
        if (exploration.deathXp > 0) {
            int restored = exploration.deathXp;
            exploration.deathXp = 0;
            player.giveExperiencePoints(restored);
            player.sendSystemMessage(Component.translatable("message.aeonpaths.preserve_restored", restored));
            PathService.sync(player);
        }
    }

    // ================= 被动与每秒逻辑 =================

    /** 丰饶之赐的生命上限修正 id（临时修正，每秒同步，不写入存档）。 */
    private static final ResourceLocation ABUNDANCE_HEALTH_ID =
            ResourceLocation.fromNamespaceAndPath("aeonpaths", "abundance_vitality");

    /**
     * 丰饶眷顾（2026-11-26 用户拍板）：「令诸有情，所求皆得」——丰饶行者的生命上限
     * 随共鸣阶段成长：阶段 I +4，之后每升一阶 +2，阶段 V +12（六颗心）。
     * 非丰饶或未锚定时移除；转锚、重置后下一秒即生效。
     */
    private static void syncAbundanceHealth(ServerPlayer player, AeonPath path, int stageIndex) {
        AttributeInstance attr = player.getAttribute(Attributes.MAX_HEALTH);
        if (attr == null) {
            return;
        }
        AttributeModifier existing = attr.getModifier(ABUNDANCE_HEALTH_ID);
        double want = path == AeonPath.ABUNDANCE ? 2.0 + 2.0 * Math.max(1, stageIndex) : 0.0;
        if (want <= 0.0) {
            if (existing != null) {
                attr.removeModifier(ABUNDANCE_HEALTH_ID);
            }
            return;
        }
        if (existing == null || existing.amount() != want) {
            if (existing != null) {
                attr.removeModifier(ABUNDANCE_HEALTH_ID);
            }
            attr.addTransientModifier(new AttributeModifier(ABUNDANCE_HEALTH_ID, want,
                    AttributeModifier.Operation.ADD_VALUE));
        }
    }

    /** 每秒调用一次（PathEvents 转发）：负荷回复、被动显化、记忆快照、资源环境积累。 */
    public static void tickSecond(ServerPlayer player) {
        PlayerPathData data = PathService.data(player);
        if (!data.isAnchored()) {
            syncAbundanceHealth(player, null, 0);
            return;
        }
        AeonPath path = data.currentPath().orElse(null);
        if (path == null) {
            syncAbundanceHealth(player, null, 0);
            return;
        }
        // 丰饶眷顾：生命上限随阶段成长（在令使被动分支之前同步，令使同样保留）
        syncAbundanceHealth(player, path, data.stage().index());
        // TRIAL-REWORK：升阶试炼每秒巡检（生态核查/守护判定等持续型环节）
        com.aeonpaths.service.TrialService.tickSecond(player);
        boolean changed = false;
        long gameTime = player.level().getGameTime();
        int cap = data.stage().loadCap();

        if (data.ability.load < 0) {
            data.ability.load = cap;
            changed = true;
        } else if (data.ability.load < cap) {
            // V0.8：注视余辉期间负荷回复翻倍
            int regen = EventService.isEmpowered(player) ? LOAD_REGEN_PER_SECOND * 2 : LOAD_REGEN_PER_SECOND;
            data.ability.load = Math.min(cap, data.ability.load + regen);
            changed = true;
        }

        // V0.9：令使停用原命途被动与已布装置——改走令使被动，装置休眠，仅伙伴继续结算
        if (EventService.isEmissary(player)) {
            applyEmissaryPassive(player, path, gameTime);
            processCompanions(player, gameTime);
            EventService.tickGaze(player);
            if (changed) {
                PathService.sync(player);
            }
            return;
        }

        switch (path) {
            case ABUNDANCE -> {
                // 丰饶眷顾：基础再生翻倍（每 5 秒恢复 1 点）
                if (player.tickCount % 100 == 0 && player.getHealth() < player.getMaxHealth()) {
                    player.heal(1.0f);
                }
            }
            case HUNT -> {
                player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 30, 0, false, false));
                // 危险预感（阶段 II）：被 12 格内的敌人盯上时警告（10 秒节流）
                if (data.stage().index() >= 2) {
                    ExplorationData exploration = PathService.exploration(player);
                    if (gameTime - exploration.lastWarnTick >= 200
                            && !player.level().getEntitiesOfClass(Monster.class,
                            player.getBoundingBox().inflate(12),
                            m -> m.isAlive() && m.getTarget() == player).isEmpty()) {
                        exploration.lastWarnTick = gameTime;
                        player.displayClientMessage(Component.translatable("message.aeonpaths.danger_sense"), true);
                        player.level().playSound(null, player.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP,
                                SoundSource.PLAYERS, 0.6f, 0.5f);
                        changed = true;
                    }
                }
            }
            case DESTRUCTION -> {
                // 绝境爆发（阶段 III）：生命低于三成且近处有敌时自动爆发（60 秒内置冷却）
                if (data.stage().index() >= 3) {
                    ExplorationData exploration = PathService.exploration(player);
                    if (player.getHealth() < player.getMaxHealth() * 0.3f
                            && gameTime - exploration.lastDesperationTick >= 1200
                            && !player.level().getEntitiesOfClass(Monster.class,
                            player.getBoundingBox().inflate(5), m -> m.isAlive()).isEmpty()) {
                        exploration.lastDesperationTick = gameTime;
                        desperationBlast(player);
                        changed = true;
                    }
                }
            }
            case ELATION -> {
                long slot = gameTime / 20 + (player.getUUID().hashCode() & 0x3FF);
                if (slot % 60 == 0) {
                    List<MobEffectInstance> pool = List.of(
                            new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 200, 0, false, false),
                            new MobEffectInstance(MobEffects.JUMP, 200, 0, false, false),
                            new MobEffectInstance(MobEffects.DIG_SPEED, 200, 0, false, false),
                            new MobEffectInstance(MobEffects.NIGHT_VISION, 240, 0, false, false));
                    player.addEffect(pool.get(player.getRandom().nextInt(pool.size())));
                }
            }
            case NIHILITY -> {
                player.removeEffect(MobEffects.BLINDNESS);
                player.removeEffect(MobEffects.DARKNESS);
                if (player.tickCount % 100 == 0
                        && player.level().getMaxLocalRawBrightness(player.blockPosition()) == 0) {
                    grantResource(player, 1, false);
                }
                // 存在隐匿（阶段 II）：潜行时让附近的敌人逐渐忘记你
                if (data.stage().index() >= 2 && player.isShiftKeyDown()) {
                    for (Monster monster : player.level().getEntitiesOfClass(Monster.class,
                            player.getBoundingBox().inflate(16),
                            m -> m.isAlive() && m.getTarget() == player)) {
                        if (player.getRandom().nextFloat() < 0.5f) {
                            monster.setTarget(null);
                        }
                    }
                }
            }
            case HARMONY -> {
                List<ServerPlayer> allies = allies(player, 12.0);
                if (!allies.isEmpty()) {
                    player.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 30, 0, false, false));
                    for (ServerPlayer ally : allies) {
                        ally.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 30, 0, false, false));
                    }
                    if (player.tickCount % 200 == 0) {
                        grantResource(player, 1, false);
                    }
                }
            }
            case REMEMBRANCE -> {
                PlayerPathData.AbilityState state = data.ability;
                if (gameTime - state.snap1Tick >= 200) {
                    state.snap3Health = state.snap2Health;
                    state.snap3Food = state.snap2Food;
                    state.snap3Tick = state.snap2Tick;
                    state.snap2Health = state.snap1Health;
                    state.snap2Food = state.snap1Food;
                    state.snap2Tick = state.snap1Tick;
                    state.snap1Health = player.getHealth();
                    state.snap1Food = player.getFoodData().getFoodLevel();
                    state.snap1Tick = gameTime;
                    changed = true;
                }
            }
            default -> {
            }
        }
        processCreations(player, data, gameTime);
        EventService.tickGaze(player); // V0.7 星神注视加持/遗物余光
        if (changed) {
            PathService.sync(player);
        }
    }

    /** 出手伤害修正：智识·演算一击（双倍并消耗）与智识·弱点解析（对残血目标增伤 10%）。令使停用。 */
    public static float modifyOutgoingDamage(ServerPlayer player, LivingEntity victim, float amount) {
        PlayerPathData data = PathService.data(player);
        if (!data.isAnchored() || !AeonPath.ERUDITION.id().equals(data.currentPathId)
                || EventService.isEmissary(player)) {
            return amount;
        }
        long now = player.level().getGameTime();
        if (data.ability.strikeUntilTick > 0 && now <= data.ability.strikeUntilTick) {
            data.ability.strikeUntilTick = 0;
            PathService.sync(player);
            return amount * 2.0f;
        }
        if (victim.getHealth() < victim.getMaxHealth() * 0.5f) {
            return amount * 1.1f;
        }
        return amount;
    }

    // ================= 专属资源循环 =================

    /**
     * 发放专属资源。普通行为积累有 1 秒节流，防止靠反复点击刷资源
     * （V0.1 自查记录的试炼刷分问题在资源侧同样适用）；权能/事件奖励可绕过节流。
     */
    public static void grantResource(ServerPlayer player, int amount, boolean bypassThrottle) {
        if (amount <= 0) {
            return;
        }
        PlayerPathData data = PathService.data(player);
        if (!data.isAnchored()) {
            return;
        }
        long now = player.level().getGameTime();
        if (!bypassThrottle && now - data.ability.lastResourceGainTick < 20) {
            return;
        }
        if (data.pathResource >= MAX_RESOURCE) {
            return;
        }
        data.pathResource = Math.min(MAX_RESOURCE, data.pathResource + amount);
        data.ability.lastResourceGainTick = now;
        PathService.sync(player);
    }

    /** 与命途理念一致的日常行为 → 资源 +1（欢愉放烟花 +2），并写入命途行为记录（V0.3 初步版）。 */
    public static void onObjectiveBehavior(ServerPlayer player, ObjectiveType type) {
        PlayerPathData data = PathService.data(player);
        if (!data.isAnchored()) {
            return;
        }
        AeonPath path = data.currentPath().orElse(null);
        if (path == null || path.objective() != type) {
            return;
        }
        int total = PathService.exploration(player).behaviorCounts.merge(type.id(), 1, Integer::sum);
        grantResource(player, path == AeonPath.ELATION ? 2 : 1, false);
        EventService.onBehaviorCounted(player, type, total);
        // 1.12.2 践行折算共鸣：一次性共鸣（锚定 10＋任务 15/25/40/60＋试炼 10）远不够
        // 升阶门槛（100/300/550/800），玩家会卡死在门槛外——理念行为按间隔折算 +1 共鸣。
        // 历史累计按水位一次性补发；卡在门槛时先记账，试炼通过、卡点解除后再补。
        // 虚无的黑暗停留是每秒计数，单独按 60 次（约一分钟）折算，防止挂机速刷。
        ExplorationData exploration = PathService.exploration(player);
        int interval = type == ObjectiveType.DARKNESS_SECONDS
                ? 60 : AeonConfig.BEHAVIOR_RESONANCE_INTERVAL.get();
        int owed = total / interval - exploration.practiceResonancePaid;
        if (owed > 0) {
            int room = QuestService.resonanceCap(player) - data.resonance;
            int grant = Math.min(owed, Math.max(0, room));
            if (grant > 0) {
                exploration.practiceResonancePaid += grant;
                PathService.addResonance(player, grant);
            }
        }
    }

    /** 击杀结算：巡猎讨伐标记目标 +3；毁灭击杀 +1。 */
    public static void onKill(ServerPlayer player, LivingEntity victim) {
        PlayerPathData data = PathService.data(player);
        if (!data.isAnchored() || EventService.isEmissary(player)) {
            return; // V0.9：令使停用原命途的击杀回响类资源渠道
        }
        if (AeonPath.HUNT.id().equals(data.currentPathId)
                && victim.getUUID().toString().equals(data.ability.markedUuid)
                && player.level().getGameTime() <= data.ability.markedUntilTick) {
            data.ability.markedUuid = "";
            data.ability.markedUntilTick = 0;
            grantResource(player, 3, true);
            player.displayClientMessage(Component.translatable("message.aeonpaths.mark_slayer"), true);
            return;
        }
        if (AeonPath.DESTRUCTION.id().equals(data.currentPathId)) {
            grantResource(player, 1, false);
        }
    }

    /** 破坏方块结算：毁灭 +1；丰饶收获成熟作物 +1。 */
    public static void onBreakBlock(ServerPlayer player, BlockState state) {
        PlayerPathData data = PathService.data(player);
        if (!data.isAnchored() || EventService.isEmissary(player)) {
            return; // V0.9：令使停用
        }
        if (AeonPath.DESTRUCTION.id().equals(data.currentPathId)) {
            grantResource(player, 1, false);
        } else if (AeonPath.ABUNDANCE.id().equals(data.currentPathId)
                && state.getBlock() instanceof CropBlock crop && crop.isMaxAge(state)) {
            grantResource(player, 1, false);
        }
    }

    /** 拾取经验：记忆 +1 记忆碎片。 */
    public static void onPickupXp(ServerPlayer player) {
        PlayerPathData data = PathService.data(player);
        if (data.isAnchored() && AeonPath.REMEMBRANCE.id().equals(data.currentPathId)
                && !EventService.isEmissary(player)) {
            grantResource(player, 1, false);
        }
    }

    // ================= 工具 =================

    private static LivingEntity markedTarget(ServerPlayer player, PlayerPathData data) {
        if (data.ability.markedUuid.isEmpty()
                || player.level().getGameTime() > data.ability.markedUntilTick) {
            return null;
        }
        try {
            Entity entity = player.serverLevel().getEntity(UUID.fromString(data.ability.markedUuid));
            if (entity instanceof LivingEntity living && living.isAlive()
                    && living.distanceTo(player) <= 40.0) {
                return living;
            }
        } catch (IllegalArgumentException ignored) {
            // 标记数据损坏时按无标记处理
        }
        return null;
    }

    private static LivingEntity raycastLiving(ServerPlayer player, double range) {
        Vec3 start = player.getEyePosition();
        Vec3 end = start.add(player.getLookAngle().scale(range));
        AABB box = player.getBoundingBox().expandTowards(player.getLookAngle().scale(range)).inflate(1.0);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(player.level(), player, start, end, box,
                e -> e instanceof LivingEntity living && living.isAlive() && e != player);
        return hit != null && hit.getEntity() instanceof LivingEntity living ? living : null;
    }

    private static LivingEntity nearestLiving(ServerPlayer player, double range) {
        LivingEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (LivingEntity entity : player.level().getEntitiesOfClass(LivingEntity.class,
                player.getBoundingBox().inflate(range), e -> e != player && e.isAlive())) {
            double dist = entity.distanceToSqr(player);
            if (dist < bestDist) {
                bestDist = dist;
                best = entity;
            }
        }
        return best;
    }

    private static List<ServerPlayer> allies(ServerPlayer player, double range) {
        return player.level().getEntitiesOfClass(ServerPlayer.class,
                player.getBoundingBox().inflate(range), p -> p != player && p.isAlive());
    }

    private static boolean isOre(BlockState state) {
        return state.is(BlockTags.COAL_ORES) || state.is(BlockTags.IRON_ORES)
                || state.is(BlockTags.GOLD_ORES) || state.is(BlockTags.DIAMOND_ORES)
                || state.is(BlockTags.REDSTONE_ORES) || state.is(BlockTags.LAPIS_ORES)
                || state.is(BlockTags.EMERALD_ORES) || state.is(BlockTags.COPPER_ORES)
                || state.is(Blocks.NETHER_GOLD_ORE) || state.is(Blocks.NETHER_QUARTZ_ORE)
                || state.is(Blocks.ANCIENT_DEBRIS);
    }

    private static void burst(ServerPlayer player, AeonPath path) {
        int color = path.color();
        Vector3f rgb = new Vector3f(((color >> 16) & 0xFF) / 255.0f,
                ((color >> 8) & 0xFF) / 255.0f, (color & 0xFF) / 255.0f);
        player.serverLevel().sendParticles(new DustParticleOptions(rgb, 1.2f),
                player.getX(), player.getY() + 1.2, player.getZ(), 14, 0.5, 0.6, 0.5, 0.05);
        player.level().playSound(null, player.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME,
                SoundSource.PLAYERS, 0.5f, 1.3f);
    }

    static void error(ServerPlayer player, String key, Object... args) {
        player.displayClientMessage(Component.translatable(key, args), true);
    }
}
