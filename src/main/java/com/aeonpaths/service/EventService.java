package com.aeonpaths.service;

import com.aeonpaths.AeonPaths;
import com.aeonpaths.ability.AbilityService;
import com.aeonpaths.config.AeonConfig;
import com.aeonpaths.data.EventData;
import com.aeonpaths.data.PlayerPathData;
import com.aeonpaths.path.AeonPath;
import com.aeonpaths.path.ObjectiveType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import org.joml.Vector3f;

import java.util.List;
import java.util.Set;

/**
 * V0.7 星神与事件（项目书第八章）：
 * 星神注视极其稀有，不是普通升级奖励，也不可通过重复刷普通任务获得。
 *
 * 资格（全部满足才只是「有资格」，不保证获得）：
 * - 达成阶段五·概念触及（即已通过全部升阶试炼）；
 * - 本命途理念行为的终身记录 ≥ 300 次（长期命途行为记录）；
 * - 本程完成过宏大世界事件：单次干涉变更 ≥512 个方块，或在阶段五展开过领域；
 * - 本命途尚未获得过注视（每条命途至多一次）。
 *
 * 触发通道（均为低概率判定，概率可在配置中调整）：
 * - 宏大干涉通道：资格达成后，每次完成 ≥512 块的干涉操作时判定一次（默认 5%）；
 * - 每日通道：资格达成后，每个游戏日第一次做理念行为时判定一次（默认 1%）。
 *
 * 注视表现与后续：全服播报、标题异象（落雷/粒子/音效）、一小时注视加持、
 * 专属遗物（随身携带时提供微弱命途余光；完成后续试炼后增强）、注视记录入档，
 * 以及一条后续专属试炼（完成后遗物增强并发放奖励）。玩家仍是行者，不获得星神级力量。
 *
 * 此外还有低烈度的「命途回响」（阶段三起、理念行为小概率、10 分钟节流）与
 * 行为里程碑事件，与晋升/任务链完成/宏大干涉一起记入事件日志，在档案中展示。
 */
public final class EventService {

    /** 注视资格所需的理念行为终身次数。 */
    public static final int GAZE_BEHAVIOR_REQUIREMENT = 300;
    /** 宏大干涉的方块变更门槛。 */
    public static final int GRAND_BLOCK_THRESHOLD = 512;
    /** 注视加持时长（游戏刻，1 小时）。 */
    public static final long GAZE_BUFF_TICKS = 72000;
    private static final Set<Integer> MILESTONES = Set.of(100, 300, 500, 1000, 2000);

    private EventService() {
    }

    // ================= 事件记录 =================

    public static void recordEvent(ServerPlayer player, String kind) {
        PlayerPathData data = PathService.data(player);
        EventData event = PathService.event(player);
        event.events.add(kind + ";" + data.currentPathId + ";" + System.currentTimeMillis());
        while (event.events.size() > 50) {
            event.events.remove(0);
        }
    }

    // ================= 注视资格与触发 =================

    public static boolean isGazeEligible(ServerPlayer player) {
        PlayerPathData data = PathService.data(player);
        AeonPath path = data.currentPath().orElse(null);
        if (path == null || !data.isAnchored()) {
            return false;
        }
        EventData event = PathService.event(player);
        if (event.hasGaze(path.id())) {
            return false;
        }
        if (PathService.quest(player).attainedStage < 5) {
            return false;
        }
        int behavior = PathService.exploration(player).behaviorCounts
                .getOrDefault(path.objective().id(), 0);
        return behavior >= GAZE_BEHAVIOR_REQUIREMENT && event.grandActDone;
    }

    /**
     * 瞥视概率（2026-11-26 用户拍板）：药师有求必应——丰饶命途的瞥视概率按配置倍率
     * 放大（gazeAbundanceMultiplier，默认 ×3），资格门槛不变，结果不超过 100%。
     */
    private static double gazeChance(AeonPath path, double base) {
        double chance = path == AeonPath.ABUNDANCE
                ? base * AeonConfig.GAZE_ABUNDANCE_MULTIPLIER.get() : base;
        return Math.min(1.0, chance);
    }

    /** 干涉引擎在操作完成时调用：≥512 块记为宏大事件，并进行注视判定。 */
    public static void onInterferenceComplete(ServerPlayer player, int changedBlocks) {
        if (changedBlocks < GRAND_BLOCK_THRESHOLD) {
            return;
        }
        EventData event = PathService.event(player);
        event.grandActDone = true;
        recordEvent(player, "grand");
        AeonPaths.LOGGER.info("[AeonPaths] {} completed a grand interference ({} blocks)",
                player.getGameProfile().getName(), changedBlocks);
        AeonPath gazePath = PathService.data(player).currentPath().orElse(null);
        if (isGazeEligible(player)
                && player.getRandom().nextDouble() < gazeChance(gazePath, AeonConfig.GAZE_GRAND_CHANCE.get())) {
            triggerGaze(player, false);
            return;
        }
        PathService.sync(player);
    }

    /** 阶段五展开领域同样算完成过宏大世界事件（只记资格，不记录事件、不判定）。 */
    public static void markGrandAct(ServerPlayer player) {
        PathService.event(player).grandActDone = true;
    }

    /** 每日通道：每个游戏日第一次理念行为时判定（由 QuestService 的行为推进调用）。 */
    public static void tryDailyGazeRoll(ServerPlayer player, ObjectiveType type) {
        PlayerPathData data = PathService.data(player);
        AeonPath path = data.currentPath().orElse(null);
        if (path == null || path.objective() != type) {
            return;
        }
        EventData event = PathService.event(player);
        long day = player.level().getGameTime() / 24000L;
        if (event.lastDayRoll == day) {
            return;
        }
        event.lastDayRoll = day;
        if (isGazeEligible(player)
                && player.getRandom().nextDouble() < gazeChance(path, AeonConfig.GAZE_DAY_CHANCE.get())) {
            triggerGaze(player, false);
        }
    }

    /** V0.8：是否为当前命途的令使（获得过本命途的星神注视）。注视不会因转锚收回：回到曾被注视的命途即恢复令使身份。 */
    public static boolean isEmissary(ServerPlayer player) {
        PlayerPathData data = PathService.data(player);
        AeonPath path = data.currentPath().orElse(null);
        return path != null && PathService.event(player).hasGaze(path.id());
    }

    /** V0.8：是否处于注视余辉（注视后一小时的全面加持窗口）。 */
    public static boolean isEmpowered(ServerPlayer player) {
        return isEmissary(player)
                && player.level().getGameTime() < PathService.event(player).gazeBuffUntil;
    }

    /** 触发注视（自然触发或管理员测试）。已获得过本命途注视时只刷新加持，不重复发遗物。 */
    public static void triggerGaze(ServerPlayer player, boolean forced) {
        PlayerPathData data = PathService.data(player);
        AeonPath path = data.currentPath().orElse(null);
        if (path == null) {
            return;
        }
        EventData event = PathService.event(player);
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        boolean already = event.hasGaze(path.id());
        if (!already) {
            event.gazeRecords.add(path.id() + ";" + System.currentTimeMillis());
        }
        event.gazeBuffUntil = now + GAZE_BUFF_TICKS;

        // 环境异象：落雷、粒子环、雷声与信标鸣响
        LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level);
        if (bolt != null) {
            bolt.moveTo(player.getX() + 2.5, player.getY(), player.getZ());
            bolt.setVisualOnly(true);
            level.addFreshEntity(bolt);
        }
        level.playSound(null, player.blockPosition(), SoundEvents.LIGHTNING_BOLT_THUNDER,
                SoundSource.WEATHER, 1.2f, 0.9f);
        level.playSound(null, player.blockPosition(), SoundEvents.BEACON_ACTIVATE,
                SoundSource.PLAYERS, 0.8f, 1.0f);
        int color = path.color();
        DustParticleOptions dust = new DustParticleOptions(new Vector3f(
                ((color >> 16) & 0xFF) / 255.0f, ((color >> 8) & 0xFF) / 255.0f, (color & 0xFF) / 255.0f), 1.6f);
        for (int i = 0; i < 40; i++) {
            double angle = Math.PI * 2 * i / 40.0;
            level.sendParticles(dust, player.getX() + Math.cos(angle) * 3, player.getY() + 1.5,
                    player.getZ() + Math.sin(angle) * 3, 2, 0, 0.6, 0, 0.05);
        }
        level.sendParticles(ParticleTypes.END_ROD, player.getX(), player.getY() + 2.5, player.getZ(),
                40, 1.2, 1.2, 1.2, 0.08);

        // 标题异象与全服播报
        player.connection.send(new ClientboundSetTitlesAnimationPacket(10, 80, 20));
        player.connection.send(new ClientboundSetTitleTextPacket(
                Component.translatable("title.aeonpaths.gaze", Component.translatable(path.aeonKey()))));
        player.connection.send(new ClientboundSetSubtitleTextPacket(
                Component.translatable("subtitle.aeonpaths.gaze")));
        if (player.getServer() != null) {
            player.getServer().getPlayerList().broadcastSystemMessage(
                    Component.translatable("message.aeonpaths.gaze_broadcast",
                            player.getDisplayName(), Component.translatable(path.aeonKey())), false);
        }
        player.sendSystemMessage(Component.translatable("message.aeonpaths.gaze_received",
                Component.translatable(path.aeonKey())));

        if (!already) {
            giveRelic(player, path);
            player.sendSystemMessage(Component.translatable("message.aeonpaths.gaze_relic",
                    Component.translatable(relicNameKey(path))));
            player.sendSystemMessage(Component.translatable("message.aeonpaths.gaze_trial_started",
                    Component.translatable(path.objective().translationKey()), gazeTrialTarget(path)));
            // V0.8：获得注视即升阶为本命途的令使，解锁令使权能
            player.sendSystemMessage(Component.translatable("message.aeonpaths.emissary_ascend",
                    Component.translatable(path.nameKey())));
            PathService.playLevelUp(player);
        }
        player.sendSystemMessage(Component.translatable("message.aeonpaths.emissary_empowered"));
        recordEvent(player, "gaze");
        AeonPaths.LOGGER.info("[AeonPaths] AEON GAZE: {} received the gaze of {} ({}){}",
                player.getGameProfile().getName(), path.id(), path.aeonKey(), forced ? " [admin-forced]" : "");
        PathService.sync(player);
    }

    // ================= 注视遗物 =================

    public static String relicNameKey(AeonPath path) {
        return "item.aeonpaths.relic." + path.id();
    }

    private static Item relicBase(AeonPath path) {
        return switch (path) {
            case ABUNDANCE -> Items.TOTEM_OF_UNDYING;
            case HUNT -> Items.BOW;
            case DESTRUCTION -> Items.BLAZE_ROD;
            case ELATION -> Items.AMETHYST_SHARD;
            case NIHILITY -> Items.ECHO_SHARD;
            case REMEMBRANCE -> Items.BOOK;
            case ERUDITION -> Items.SPYGLASS;
            case HARMONY -> Items.HEART_OF_THE_SEA;
        };
    }

    private static void giveRelic(ServerPlayer player, AeonPath path) {
        ItemStack stack = new ItemStack(relicBase(path));
        stack.set(DataComponents.CUSTOM_NAME, Component.translatable(relicNameKey(path)));
        stack.set(DataComponents.LORE, new ItemLore(List.of(
                Component.translatable("item.aeonpaths.relic_lore"))));
        stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        CompoundTag tag = new CompoundTag();
        tag.putString("aeon_gaze_relic", path.id());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false);
        }
    }

    private static boolean hasRelic(ServerPlayer player, String pathId) {
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            CustomData custom = stack.get(DataComponents.CUSTOM_DATA);
            if (custom != null && pathId.equals(custom.copyTag().getString("aeon_gaze_relic"))) {
                return true;
            }
        }
        return false;
    }

    /** V0.9：令使告别旧命途时，星神收回其注视遗物（从背包中移除）。返回是否确实收回了一件。 */
    public static boolean consumeRelic(ServerPlayer player, AeonPath path) {
        boolean consumed = false;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            CustomData custom = stack.get(DataComponents.CUSTOM_DATA);
            if (custom != null && path.id().equals(custom.copyTag().getString("aeon_gaze_relic"))) {
                player.getInventory().setItem(i, ItemStack.EMPTY);
                consumed = true;
            }
        }
        return consumed;
    }

    // ================= 注视后续试炼 =================

    public static int gazeTrialTarget(AeonPath path) {
        return path.stageTrialCount(5) * 2;
    }

    /** 理念行为推进注视后续试炼（由 QuestService 的行为推进调用）。 */
    public static void progressGazeTrial(ServerPlayer player, ObjectiveType type, int amount) {
        PlayerPathData data = PathService.data(player);
        AeonPath path = data.currentPath().orElse(null);
        if (path == null || path.objective() != type) {
            return;
        }
        EventData event = PathService.event(player);
        if (!event.hasGaze(path.id()) || event.gazeTrialDone) {
            return;
        }
        int target = gazeTrialTarget(path);
        event.gazeTrialProgress = Math.min(target, event.gazeTrialProgress + amount);
        if (event.gazeTrialProgress >= target) {
            event.gazeTrialDone = true;
            player.sendSystemMessage(Component.translatable("message.aeonpaths.gaze_trial_complete"));
            PathService.playLevelUp(player);
            recordEvent(player, "gaze_trial");
            PathService.addResonance(player, 100);
            PathService.addPathResource(player, 100);
        } else {
            player.displayClientMessage(Component.translatable("message.aeonpaths.gaze_trial_progress",
                    Component.translatable(type.translationKey()), event.gazeTrialProgress, target), true);
        }
        PathService.sync(player);
    }

    // ================= 回响与里程碑 =================

    /** 命途回响：阶段三起，理念行为小概率触发（10 分钟节流）。 */
    public static void tryEcho(ServerPlayer player, ObjectiveType type) {
        PlayerPathData data = PathService.data(player);
        AeonPath path = data.currentPath().orElse(null);
        if (path == null || path.objective() != type || data.stage().index() < 3) {
            return;
        }
        EventData event = PathService.event(player);
        long now = player.level().getGameTime();
        if (now - event.lastEchoTick < 12000) {
            return;
        }
        if (player.getRandom().nextDouble() >= AeonConfig.ECHO_CHANCE.get()) {
            return;
        }
        event.lastEchoTick = now;
        PathService.addPathResource(player, 5);
        player.sendSystemMessage(Component.translatable("message.aeonpaths.echo",
                Component.translatable(path.nameKey()), Component.translatable(path.resourceKey())));
        recordEvent(player, "echo");
        PathService.sync(player);
    }

    /** 理念行为终身里程碑（由 AbilityService 在行为计数后调用）。 */
    public static void onBehaviorCounted(ServerPlayer player, ObjectiveType type, int total) {
        if (!MILESTONES.contains(total)) {
            return;
        }
        PlayerPathData data = PathService.data(player);
        AeonPath path = data.currentPath().orElse(null);
        if (path == null) {
            return;
        }
        player.sendSystemMessage(Component.translatable("message.aeonpaths.behavior_milestone",
                Component.translatable(type.translationKey()), total));
        recordEvent(player, "milestone");
        PathService.addPathResource(player, 10);
        PathService.addResonance(player, 5); // 1.12.2：里程碑同时给少量共鸣，补成长断档
        PathService.sync(player);
    }

    // ================= 注视加持与遗物余光（每秒结算） =================

    public static void tickGaze(ServerPlayer player) {
        PlayerPathData data = PathService.data(player);
        AeonPath path = data.currentPath().orElse(null);
        if (path == null || !data.isAnchored()) {
            return;
        }
        EventData event = PathService.event(player);
        long now = player.level().getGameTime();
        if (now < event.gazeBuffUntil) {
            for (MobEffectInstance effect : buffEffects(path)) {
                player.addEffect(new MobEffectInstance(effect));
            }
            AbilityService.grantResource(player, 1, true);
            return;
        }
        if (event.hasGaze(path.id()) && hasRelic(player, path.id())) {
            int amp = event.gazeTrialDone && relicAmpUpgradable(path) ? 1 : 0;
            player.addEffect(new MobEffectInstance(relicEffect(path), 70, amp, false, false));
        }
    }

    private static List<MobEffectInstance> buffEffects(AeonPath path) {
        return switch (path) {
            case ABUNDANCE -> List.of(
                    new MobEffectInstance(MobEffects.REGENERATION, 70, 1, false, false),
                    new MobEffectInstance(MobEffects.ABSORPTION, 70, 0, false, false));
            case HUNT -> List.of(
                    new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 70, 1, false, false),
                    new MobEffectInstance(MobEffects.DAMAGE_BOOST, 70, 0, false, false));
            case DESTRUCTION -> List.of(
                    new MobEffectInstance(MobEffects.DAMAGE_BOOST, 70, 1, false, false),
                    new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 70, 0, false, false));
            case ELATION -> List.of(
                    new MobEffectInstance(MobEffects.LUCK, 70, 0, false, false),
                    new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 70, 0, false, false),
                    new MobEffectInstance(MobEffects.JUMP, 70, 1, false, false));
            case NIHILITY -> List.of(
                    new MobEffectInstance(MobEffects.INVISIBILITY, 70, 0, false, false),
                    new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 70, 0, false, false));
            case REMEMBRANCE -> List.of(
                    new MobEffectInstance(MobEffects.NIGHT_VISION, 240, 0, false, false),
                    new MobEffectInstance(MobEffects.DIG_SPEED, 70, 0, false, false));
            case ERUDITION -> List.of(
                    new MobEffectInstance(MobEffects.DIG_SPEED, 70, 1, false, false),
                    new MobEffectInstance(MobEffects.LUCK, 70, 0, false, false));
            case HARMONY -> List.of(
                    new MobEffectInstance(MobEffects.REGENERATION, 70, 0, false, false),
                    new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 70, 0, false, false),
                    new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 70, 0, false, false));
        };
    }

    private static net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> relicEffect(AeonPath path) {
        return switch (path) {
            case ABUNDANCE, HARMONY -> MobEffects.REGENERATION;
            case HUNT -> MobEffects.MOVEMENT_SPEED;
            case DESTRUCTION -> MobEffects.DAMAGE_BOOST;
            case ELATION -> MobEffects.LUCK;
            case NIHILITY, REMEMBRANCE -> MobEffects.NIGHT_VISION;
            case ERUDITION -> MobEffects.DIG_SPEED;
        };
    }

    private static boolean relicAmpUpgradable(AeonPath path) {
        return switch (path) {
            case ABUNDANCE, HARMONY, HUNT, DESTRUCTION, ELATION -> true;
            case NIHILITY, REMEMBRANCE, ERUDITION -> false;
        };
    }
}
