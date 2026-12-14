package com.aeonpaths.command;

import com.aeonpaths.AeonPaths;
import com.aeonpaths.data.PlayerPathData;
import com.aeonpaths.data.TrialData;
import com.aeonpaths.path.AeonPath;
import com.aeonpaths.service.EventService;
import com.aeonpaths.service.PathService;
import com.aeonpaths.service.TrialService;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.Arrays;

/**
 * /aeonpaths 命令。info 与 transfer cancel 面向普通玩家自查；
 * anchor / resonance / reset 为管理员运维命令（权限等级 2），
 * 与普通锚定、转锚流程分离（项目书 2.1 / 2.4）。
 */
public final class AeonCommands {

    private AeonCommands() {
    }

    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("aeonpaths")
                .then(Commands.literal("info")
                        .executes(ctx -> info(ctx.getSource())))
                .then(Commands.literal("transfer")
                        .then(Commands.literal("cancel")
                                .executes(ctx -> cancelTransfer(ctx.getSource()))))
                .then(Commands.literal("anchor")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.argument("path", StringArgumentType.word())
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                                        Arrays.stream(AeonPath.values()).map(AeonPath::id), builder))
                                .executes(ctx -> forceAnchor(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "path")))))
                .then(Commands.literal("resonance")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.literal("add")
                                .then(Commands.argument("amount", IntegerArgumentType.integer(-1000, 1000))
                                        .executes(ctx -> addResonance(ctx.getSource(),
                                                IntegerArgumentType.getInteger(ctx, "amount"))))))
                .then(Commands.literal("resource")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.literal("add")
                                .then(Commands.argument("amount", IntegerArgumentType.integer(-999, 999))
                                        .executes(ctx -> addResource(ctx.getSource(),
                                                IntegerArgumentType.getInteger(ctx, "amount"))))))
                .then(Commands.literal("reset")
                        .requires(source -> source.hasPermission(2))
                        .executes(ctx -> reset(ctx.getSource())))
                .then(Commands.literal("gaze")
                        .requires(source -> source.hasPermission(2))
                        .executes(ctx -> triggerGaze(ctx.getSource())))
                .then(Commands.literal("trial")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.literal("status")
                                .executes(ctx -> trialStatus(ctx.getSource())))
                        .then(Commands.literal("start")
                                .executes(ctx -> trialStart(ctx.getSource())))
                        .then(Commands.literal("step")
                                .executes(ctx -> trialStep(ctx.getSource())))
                        .then(Commands.literal("reset")
                                .executes(ctx -> trialReset(ctx.getSource()))))
                .then(Commands.literal("party")
                        .then(Commands.literal("create")
                                .executes(ctx -> partyCreate(ctx.getSource())))
                        .then(Commands.literal("invite")
                                .then(Commands.argument("player",
                                                net.minecraft.commands.arguments.EntityArgument.player())
                                        .executes(ctx -> partyInvite(ctx.getSource(),
                                                net.minecraft.commands.arguments.EntityArgument
                                                        .getPlayer(ctx, "player")))))
                        .then(Commands.literal("accept")
                                .executes(ctx -> partyAccept(ctx.getSource())))
                        .then(Commands.literal("leave")
                                .executes(ctx -> partyLeave(ctx.getSource())))
                        .then(Commands.literal("info")
                                .executes(ctx -> partyInfo(ctx.getSource())))));
    }

    // ---------- TRIAL-REWORK 第 6 批：试炼队伍命令（全体玩家可用） ----------

    private static int partyCreate(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        boolean already = com.aeonpaths.service.PartyService.partyOf(player.getUUID()) != null;
        com.aeonpaths.service.PartyService.create(player);
        source.sendSuccess(() -> Component.translatable(already
                ? "message.aeonpaths.party_already" : "message.aeonpaths.party_created"), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int partyInvite(CommandSourceStack source, ServerPlayer target)
            throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        String error = com.aeonpaths.service.PartyService.invite(player, target);
        if (error != null) {
            source.sendFailure(Component.translatable(error));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("message.aeonpaths.party_invite_sent",
                target.getGameProfile().getName()), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int partyAccept(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        String error = com.aeonpaths.service.PartyService.accept(player);
        if (error != null) {
            source.sendFailure(Component.translatable(error));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("message.aeonpaths.party_joined"), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int partyLeave(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        com.aeonpaths.service.PartyService.leave(player);
        source.sendSuccess(() -> Component.translatable("message.aeonpaths.party_left"), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int partyInfo(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        String partyId = com.aeonpaths.service.PartyService.partyOf(player.getUUID());
        if (partyId == null) {
            source.sendSuccess(() -> Component.translatable("message.aeonpaths.party_none"), false);
            return Command.SINGLE_SUCCESS;
        }
        java.util.Set<java.util.UUID> members = com.aeonpaths.service.PartyService.members(partyId);
        java.util.List<String> names = new java.util.ArrayList<>();
        for (java.util.UUID memberId : members) {
            ServerPlayer member = player.getServer().getPlayerList().getPlayer(memberId);
            names.add(member != null ? member.getGameProfile().getName()
                    : memberId.toString().substring(0, 8) + "…");
        }
        int max = com.aeonpaths.config.AeonConfig.TRIAL_PARTY_MAX_SIZE.get();
        source.sendSuccess(() -> Component.translatable("message.aeonpaths.party_info",
                members.size(), max, String.join(", ", names)), false);
        return Command.SINGLE_SUCCESS;
    }

    // ---------- TRIAL-REWORK 升阶试炼调试命令（管理员操作，全部写日志） ----------

    private static int trialStatus(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        TrialData trial = PathService.trial(player);
        if (!trial.hasActive()) {
            source.sendSuccess(() -> Component.translatable("command.aeonpaths.trial_none",
                    trial.completedTrials), false);
            return Command.SINGLE_SUCCESS;
        }
        source.sendSuccess(() -> Component.translatable("command.aeonpaths.trial_status",
                trial.activeStage, trial.activeStep, trial.completedMask, trial.stepState), false);
        return Command.SINGLE_SUCCESS;
    }

    private static int trialStart(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        AeonPaths.LOGGER.info("[AeonPaths][admin] {} starts ascension trial via command",
                player.getGameProfile().getName());
        TrialService.startTrial(player);
        return Command.SINGLE_SUCCESS;
    }

    private static int trialStep(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        AeonPaths.LOGGER.info("[AeonPaths][admin] {} force-completes current trial step via command",
                player.getGameProfile().getName());
        if (TrialService.adminCompleteStep(player)) {
            source.sendSuccess(() -> Component.translatable("command.aeonpaths.trial_step_done"), true);
        } else {
            source.sendFailure(Component.translatable("command.aeonpaths.trial_none_active"));
        }
        return Command.SINGLE_SUCCESS;
    }

    private static int trialReset(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        AeonPaths.LOGGER.info("[AeonPaths][admin] {} resets active ascension trial via command",
                player.getGameProfile().getName());
        if (TrialService.adminReset(player)) {
            PathService.sync(player);
            source.sendSuccess(() -> Component.translatable("command.aeonpaths.trial_reset_done"), true);
        } else {
            source.sendFailure(Component.translatable("command.aeonpaths.trial_none_active"));
        }
        return Command.SINGLE_SUCCESS;
    }

    private static int info(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        PlayerPathData data = PathService.data(player);
        if (data.anchorState == PlayerPathData.ANCHOR_UNANCHORED) {
            source.sendSuccess(() -> Component.translatable("command.aeonpaths.info.unanchored"), false);
            return Command.SINGLE_SUCCESS;
        }
        if (data.anchorState == PlayerPathData.ANCHOR_TRIAL) {
            data.trialPath().ifPresent(path -> source.sendSuccess(() -> Component.translatable(
                    "command.aeonpaths.info.trial",
                    Component.translatable(path.nameKey()),
                    Component.translatable(path.objective().translationKey()),
                    data.trialProgress, path.trialCount()), false));
            return Command.SINGLE_SUCCESS;
        }
        data.currentPath().ifPresent(path -> {
            source.sendSuccess(() -> Component.translatable("command.aeonpaths.info.path",
                    Component.translatable(path.nameKey()),
                    Component.translatable(path.aeonKey())), false);
            source.sendSuccess(() -> Component.translatable("command.aeonpaths.info.stage",
                    Component.translatable(data.stage().nameKey()), data.resonance), false);
            source.sendSuccess(() -> Component.translatable("command.aeonpaths.info.resource",
                    Component.translatable(path.resourceKey()), data.pathResource,
                    data.stage().loadCap()), false);
            if (data.isInTransfer()) {
                data.transferTarget().ifPresent(target -> source.sendSuccess(() -> Component.translatable(
                        "command.aeonpaths.info.transfer",
                        Component.translatable(target.nameKey()), data.transferState), false));
            }
            if (!data.history.isEmpty()) {
                source.sendSuccess(() -> Component.translatable(
                        "command.aeonpaths.info.history", data.history.size()), false);
            }
        });
        return Command.SINGLE_SUCCESS;
    }

    private static int cancelTransfer(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        PathService.cancelTransfer(player);
        return Command.SINGLE_SUCCESS;
    }

    private static int forceAnchor(CommandSourceStack source, String pathId) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        AeonPath path = AeonPath.byId(pathId).orElse(null);
        if (path == null) {
            source.sendFailure(Component.translatable("command.aeonpaths.unknown_path", pathId));
            return 0;
        }
        PathService.forceAnchor(player, path);
        source.sendSuccess(() -> Component.translatable("command.aeonpaths.anchored",
                Component.translatable(path.nameKey())), true);
        return Command.SINGLE_SUCCESS;
    }

    private static int addResonance(CommandSourceStack source, int amount) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        // 管理员命令走直通：不受升阶试炼卡点限制，达成阶段同步提升（测试/数据修复用）
        PathService.addResonance(player, amount, true);
        PlayerPathData data = PathService.data(player);
        source.sendSuccess(() -> Component.translatable("command.aeonpaths.resonance",
                data.resonance, Component.translatable(data.stage().nameKey())), true);
        return Command.SINGLE_SUCCESS;
    }

    /** 管理员测试：为自己强制触发一次星神注视（绕过资格与概率）。 */
    private static int triggerGaze(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        PlayerPathData data = PathService.data(player);
        if (!data.isAnchored()) {
            source.sendFailure(Component.translatable("error.aeonpaths.not_anchored"));
            return 0;
        }
        EventService.triggerGaze(player, true);
        source.sendSuccess(() -> Component.translatable("command.aeonpaths.gaze",
                player.getDisplayName()), true);
        return Command.SINGLE_SUCCESS;
    }

    private static int addResource(CommandSourceStack source, int amount) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        PathService.addPathResource(player, amount);
        PlayerPathData data = PathService.data(player);
        source.sendSuccess(() -> Component.translatable("command.aeonpaths.resource",
                data.pathResource), true);
        return Command.SINGLE_SUCCESS;
    }

    private static int reset(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        PathService.resetData(player);
        source.sendSuccess(() -> Component.translatable("command.aeonpaths.reset_done"), true);
        return Command.SINGLE_SUCCESS;
    }
}
