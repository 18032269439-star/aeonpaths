package com.aeonpaths.data;

import com.aeonpaths.AeonPaths;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

public class ModAttachments {
    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS =
            DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, AeonPaths.MODID);

    /** 玩家命途档案：序列化进玩家存档，死亡时保留（copyOnDeath）。 */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<PlayerPathData>> PLAYER_PATH =
            ATTACHMENTS.register("player_path", () -> AttachmentType
                    .builder(() -> new PlayerPathData())
                    .serialize(PlayerPathData.CODEC)
                    .copyOnDeath()
                    .build());

    /** V0.3 探索与生存数据：行为记录、记忆锚点、被动节流、待返还经验。 */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<ExplorationData>> PLAYER_EXPLORATION =
            ATTACHMENTS.register("player_exploration", () -> AttachmentType
                    .builder(() -> new ExplorationData())
                    .serialize(ExplorationData.CODEC)
                    .copyOnDeath()
                    .build());

    /** V0.4 创造系统数据：虚无容器/记忆造物/经验银行/装置/临时伙伴。仅服务端使用，不下发客户端。 */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<CreationData>> PLAYER_CREATION =
            ATTACHMENTS.register("player_creation", () -> AttachmentType
                    .builder(() -> new CreationData())
                    .serialize(CreationData.CODEC)
                    .copyOnDeath()
                    .build());

    /** V0.5 世界干涉数据：预览/执行队列/撤销存档/历史快照/领域。仅服务端使用。 */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<InterferenceData>> PLAYER_INTERFERENCE =
            ATTACHMENTS.register("player_interference", () -> AttachmentType
                    .builder(() -> new InterferenceData())
                    .serialize(InterferenceData.CODEC)
                    .copyOnDeath()
                    .build());

    /** V0.6 任务与成长数据：升阶试炼与命途任务链。随同步包下发客户端展示。 */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<QuestData>> PLAYER_QUEST =
            ATTACHMENTS.register("player_quest", () -> AttachmentType
                    .builder(() -> new QuestData())
                    .serialize(QuestData.CODEC)
                    .copyOnDeath()
                    .build());

    /** V0.7 星神与事件数据：注视记录、事件日志、注视资格与加持状态。随同步包下发展示。 */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<EventData>> PLAYER_EVENT =
            ATTACHMENTS.register("player_event", () -> AttachmentType
                    .builder(() -> new EventData())
                    .serialize(EventData.CODEC)
                    .copyOnDeath()
                    .build());

    /** TRIAL-REWORK 升阶试炼数据：修行试炼本程状态、检查点与历史完成记录。随同步包下发展示。 */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<TrialData>> PLAYER_TRIAL =
            ATTACHMENTS.register("player_trial", () -> AttachmentType
                    .builder(() -> new TrialData())
                    .serialize(TrialData.CODEC)
                    .copyOnDeath()
                    .build());
}
