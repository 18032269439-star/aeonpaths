package com.aeonpaths.network;

import com.aeonpaths.AeonPaths;
import com.aeonpaths.ability.AbilityService;
import com.aeonpaths.data.ClientPathCache;
import com.aeonpaths.service.PathService;
import com.aeonpaths.service.TrialService;
import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * 网络协议。所有关键状态以服务端为准：客户端只发送“意图”
 * （选命途、开始转锚、确认告别、放弃转锚），服务端验证后修改数据并回同步。
 */
public final class ModPayloads {

    /** 服务端 -> 客户端：完整命途档案快照 + 探索/任务/事件/试炼数据快照（NBT）。 */
    public record SyncPathDataPayload(CompoundTag data, CompoundTag exploration, CompoundTag quest,
                                      CompoundTag event, CompoundTag trial) implements CustomPacketPayload {
        public static final Type<SyncPathDataPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(AeonPaths.MODID, "sync_path_data"));
        public static final StreamCodec<ByteBuf, SyncPathDataPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.COMPOUND_TAG, SyncPathDataPayload::data,
                ByteBufCodecs.COMPOUND_TAG, SyncPathDataPayload::exploration,
                ByteBufCodecs.COMPOUND_TAG, SyncPathDataPayload::quest,
                ByteBufCodecs.COMPOUND_TAG, SyncPathDataPayload::event,
                ByteBufCodecs.COMPOUND_TAG, SyncPathDataPayload::trial,
                SyncPathDataPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** 客户端 -> 服务端：未锚定玩家选定命途，开始初始共鸣试炼。 */
    public record ChoosePathPayload(String pathId) implements CustomPacketPayload {
        public static final Type<ChoosePathPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(AeonPaths.MODID, "choose_path"));
        public static final StreamCodec<ByteBuf, ChoosePathPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, ChoosePathPayload::pathId, ChoosePathPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** 客户端 -> 服务端：提出转锚意愿，进入目标命途的理解阶段。 */
    public record StartTransferPayload(String pathId) implements CustomPacketPayload {
        public static final Type<StartTransferPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(AeonPaths.MODID, "start_transfer"));
        public static final StreamCodec<ByteBuf, StartTransferPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, StartTransferPayload::pathId, StartTransferPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** 客户端 -> 服务端：告别阶段最终确认，执行重新锚定。 */
    public record ConfirmFarewellPayload() implements CustomPacketPayload {
        public static final ConfirmFarewellPayload INSTANCE = new ConfirmFarewellPayload();
        public static final Type<ConfirmFarewellPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(AeonPaths.MODID, "confirm_farewell"));
        public static final StreamCodec<ByteBuf, ConfirmFarewellPayload> STREAM_CODEC = StreamCodec.unit(INSTANCE);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** 客户端 -> 服务端：放弃正在进行的转锚，保留当前命途。 */
    public record CancelTransferPayload() implements CustomPacketPayload {
        public static final CancelTransferPayload INSTANCE = new CancelTransferPayload();
        public static final Type<CancelTransferPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(AeonPaths.MODID, "cancel_transfer"));
        public static final StreamCodec<ByteBuf, CancelTransferPayload> STREAM_CODEC = StreamCodec.unit(INSTANCE);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** 客户端 -> 服务端：升阶试炼操作意图（start/abandon/confirm/verify/trigger，服务端验证全部状态）。 */
    public record TrialActionPayload(String action) implements CustomPacketPayload {
        public static final Type<TrialActionPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(AeonPaths.MODID, "trial_action"));
        public static final StreamCodec<ByteBuf, TrialActionPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, TrialActionPayload::action, TrialActionPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** 客户端 -> 服务端：请求释放一项权能（服务端做全部验证）。 */
    public record CastAbilityPayload(String abilityId) implements CustomPacketPayload {
        public static final Type<CastAbilityPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(AeonPaths.MODID, "cast_ability"));
        public static final StreamCodec<ByteBuf, CastAbilityPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, CastAbilityPayload::abilityId, CastAbilityPayload::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private ModPayloads() {
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToClient(SyncPathDataPayload.TYPE, SyncPathDataPayload.STREAM_CODEC,
                (payload, context) -> ClientPathCache.update(payload.data(), payload.exploration(),
                        payload.quest(), payload.event(), payload.trial()));
        registrar.playToServer(ChoosePathPayload.TYPE, ChoosePathPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) {
                        PathService.choosePath(player, payload.pathId());
                    }
                }));
        registrar.playToServer(StartTransferPayload.TYPE, StartTransferPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) {
                        PathService.startTransfer(player, payload.pathId());
                    }
                }));
        registrar.playToServer(ConfirmFarewellPayload.TYPE, ConfirmFarewellPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) {
                        PathService.confirmFarewell(player);
                    }
                }));
        registrar.playToServer(CancelTransferPayload.TYPE, CancelTransferPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) {
                        PathService.cancelTransfer(player);
                    }
                }));
        registrar.playToServer(CastAbilityPayload.TYPE, CastAbilityPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) {
                        AbilityService.cast(player, payload.abilityId());
                    }
                }));
        registrar.playToServer(TrialActionPayload.TYPE, TrialActionPayload.STREAM_CODEC,
                (payload, context) -> context.enqueueWork(() -> {
                    if (context.player() instanceof ServerPlayer player) {
                        TrialService.handleAction(player, payload.action());
                    }
                }));
    }
}
