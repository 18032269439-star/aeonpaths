package com.aeonpaths.event;

import com.aeonpaths.ability.AbilityService;
import com.aeonpaths.data.PlayerPathData;
import com.aeonpaths.path.ObjectiveType;
import com.aeonpaths.service.PathService;
import com.aeonpaths.service.TrialService;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.entity.player.PlayerXpEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * 服务端行为检测：把玩家的日常行为翻译成命途理念行为进度，
 * 并在登录/重生/换维度时把命途档案同步给客户端。
 */
public final class PathEvents {

    private PathEvents() {
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PathService.sync(player);
            PlayerPathData data = PathService.data(player);
            if (data.anchorState == PlayerPathData.ANCHOR_UNANCHORED) {
                player.sendSystemMessage(Component.translatable("message.aeonpaths.welcome"));
            }
        }
    }

    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            AbilityService.onPlayerRespawn(player);
            PathService.sync(player);
        }
    }

    @SubscribeEvent
    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PathService.sync(player);
        }
    }

    /** 毁灭：破坏方块。 */
    @SubscribeEvent
    public static void onBreakBlock(BlockEvent.BreakEvent event) {
        if (event.getPlayer() instanceof ServerPlayer player) {
            // TRIAL-REWORK：试炼结构判定优先（被拦截的破坏不计理念行为）
            if (TrialService.onBlockBreak(player, event.getPos(), event.getState())) {
                event.setCanceled(true);
                return;
            }
            PathService.addObjectiveProgress(player, ObjectiveType.BREAK_BLOCKS, 1);
            AbilityService.onObjectiveBehavior(player, ObjectiveType.BREAK_BLOCKS);
            AbilityService.onBreakBlock(player, event.getState());
        }
    }

    /** 巡猎：击杀生物。 */
    @SubscribeEvent
    public static void onKill(LivingDeathEvent event) {
        if (event.getSource().getEntity() instanceof ServerPlayer player && event.getEntity() != player) {
            PathService.addObjectiveProgress(player, ObjectiveType.KILL_MOBS, 1);
            AbilityService.onObjectiveBehavior(player, ObjectiveType.KILL_MOBS);
            AbilityService.onKill(player, event.getEntity());
            TrialService.onEntityKilled(player, event.getEntity());
        }
    }

    /** 智识：演算一击与弱点解析的伤害修正。 */
    @SubscribeEvent
    public static void onDamage(LivingDamageEvent.Pre event) {
        ServerPlayer attacker = event.getSource().getEntity() instanceof ServerPlayer sp ? sp : null;
        TrialService.onEntityDamaged(attacker, event.getEntity());
        if (event.getSource().getEntity() instanceof ServerPlayer player && event.getEntity() != player) {
            event.setNewDamage(AbilityService.modifyOutgoingDamage(player, event.getEntity(), event.getNewDamage()));
        }
    }

    /** 欢愉·荒诞替身：玩家受击时概率抵消本次伤害。 */
    @SubscribeEvent
    public static void onPlayerDamage(LivingDamageEvent.Pre event) {
        if (event.getEntity() instanceof ServerPlayer player
                && AbilityService.tryElationDecoy(player)) {
            event.setNewDamage(0.0f);
        }
    }

    /** 记忆·意识留存：玩家死亡时留存一半经验。 */
    @SubscribeEvent
    public static void onPlayerDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            AbilityService.onPlayerDeath(player);
            TrialService.onPlayerDeath(player);
        }
    }

    /** 丰饶·生命果实：吃下带命途标记的果实时触发额外效果。 */
    @SubscribeEvent
    public static void onItemUseFinish(net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent.Finish event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            AbilityService.onItemConsumed(player, event.getItem());
        }
    }

    /** 记忆：拾取经验积累记忆碎片。 */
    @SubscribeEvent
    public static void onPickupXp(PlayerXpEvent.PickupXp event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            AbilityService.onPickupXp(player);
        }
    }

    /** 智识：合成物品。 */
    @SubscribeEvent
    public static void onCraft(PlayerEvent.ItemCraftedEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PathService.addObjectiveProgress(player, ObjectiveType.CRAFT_ITEMS,
                    Math.max(1, event.getCrafting().getCount()));
            AbilityService.onObjectiveBehavior(player, ObjectiveType.CRAFT_ITEMS);
        }
    }

    /** 记忆：翻阅书架、讲台、附魔台。（丰饶的种植判定在 onBlockPlace，见下。） */
    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }
        if (event.getEntity() instanceof ServerPlayer player) {
            TrialService.onBlockInteract(player, event.getPos(),
                    event.getLevel().getBlockState(event.getPos()));
            Block block = event.getLevel().getBlockState(event.getPos()).getBlock();
            if (block == Blocks.LECTERN || block == Blocks.BOOKSHELF || block == Blocks.ENCHANTING_TABLE) {
                PathService.addObjectiveProgress(player, ObjectiveType.READ_BOOKS, 1);
                AbilityService.onObjectiveBehavior(player, ObjectiveType.READ_BOOKS);
            }
        }
    }

    /** 欢愉：燃放烟花。 */
    @SubscribeEvent
    public static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }
        if (event.getEntity() instanceof ServerPlayer player) {
            TrialService.onUseItem(player, event.getItemStack());
            if (event.getItemStack().is(Items.FIREWORK_ROCKET)) {
                PathService.addObjectiveProgress(player, ObjectiveType.USE_FIREWORKS, 1);
                AbilityService.onObjectiveBehavior(player, ObjectiveType.USE_FIREWORKS);
            }
        }
    }

    /** 同谐：喂食动物。 */
    @SubscribeEvent
    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) {
            return;
        }
        if (event.getEntity() instanceof ServerPlayer player) {
            TrialService.onEntityInteract(player, event.getTarget());
            if (event.getTarget() instanceof Animal
                    && event.getItemStack().has(DataComponents.FOOD)) {
                PathService.addObjectiveProgress(player, ObjectiveType.FEED_ANIMALS, 1);
                AbilityService.onObjectiveBehavior(player, ObjectiveType.FEED_ANIMALS);
            }
        }
    }

    /** TRIAL-REWORK：拾取试炼物品（线索/残片/存在证明）。 */
    @SubscribeEvent
    public static void onItemPickup(
            net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent.Post event) {
        if (event.getPlayer() instanceof ServerPlayer player) {
            TrialService.onPickup(player, event.getItemEntity());
        }
    }

    /** TRIAL-REWORK：跳跃（欢愉「不许跳跃」规则判定）。 */
    @SubscribeEvent
    public static void onLivingJump(
            net.neoforged.neoforge.event.entity.living.LivingEvent.LivingJumpEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            TrialService.onJump(player);
        }
    }

    /** 虚无：在完全黑暗中停留（每秒计一次）；同时驱动权能的每秒逻辑（负荷回复/被动/快照）。 */
    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            // 世界干涉的分批执行按 tick 推进（每 tick 至多 64 块）
            com.aeonpaths.ability.InterferenceService.processActiveOp(player);
            if (player.tickCount % 20 == 0) {
                if (player.level().getMaxLocalRawBrightness(player.blockPosition()) == 0) {
                    PathService.addObjectiveProgress(player, ObjectiveType.DARKNESS_SECONDS, 1);
                    AbilityService.onObjectiveBehavior(player, ObjectiveType.DARKNESS_SECONDS);
                }
                AbilityService.tickSecond(player);
                com.aeonpaths.ability.InterferenceService.processDomains(player);
            }
        }
    }

    /**
     * 丰饶：种植——真正把植物种下去才算（1.12.1 修复）。
     * 旧判定只认手里拿的物品（种子类＋树苗类），胡萝卜、土豆、竹子、甘蔗这类
     * 「本体直接下地」的种法永远不计数；且对着石头空点右键也会误计。
     * 改按实际放下的方块判定：种下去的是作物/树苗/农用植物才 +1，一次种植只计一次。
     */
    @SubscribeEvent
    public static void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.getEntity() instanceof ServerPlayer player
                && isPlantBlock(event.getPlacedBlock())) {
            PathService.addObjectiveProgress(player, ObjectiveType.PLANT_SEEDS, 1);
            AbilityService.onObjectiveBehavior(player, ObjectiveType.PLANT_SEEDS);
        }
    }

    private static boolean isPlantBlock(net.minecraft.world.level.block.state.BlockState state) {
        Block block = state.getBlock();
        return block instanceof net.minecraft.world.level.block.CropBlock
                || block instanceof net.minecraft.world.level.block.SaplingBlock
                || state.is(net.minecraft.tags.BlockTags.SAPLINGS)
                || block == Blocks.NETHER_WART
                || block == Blocks.COCOA
                || block == Blocks.BAMBOO
                || block == Blocks.BAMBOO_SAPLING
                || block == Blocks.SUGAR_CANE
                || block == Blocks.KELP
                || block == Blocks.KELP_PLANT
                || block == Blocks.SWEET_BERRY_BUSH
                || block == Blocks.CAVE_VINES
                || block == Blocks.CAVE_VINES_PLANT
                || block == Blocks.RED_MUSHROOM
                || block == Blocks.BROWN_MUSHROOM
                || block == Blocks.CRIMSON_FUNGUS
                || block == Blocks.WARPED_FUNGUS
                || block == Blocks.SEAGRASS
                || block == Blocks.TALL_SEAGRASS;
    }
}
