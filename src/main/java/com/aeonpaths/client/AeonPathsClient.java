package com.aeonpaths.client;

import com.aeonpaths.AeonPaths;
import com.aeonpaths.ability.PathAbility;
import com.aeonpaths.client.model.SproutModel;
import com.aeonpaths.client.renderer.SproutRenderer;
import com.aeonpaths.client.screen.AnchorScreen;
import com.aeonpaths.client.screen.PathScreen;
import com.aeonpaths.client.screen.WheelScreen;
import com.aeonpaths.data.ClientPathCache;
import com.aeonpaths.data.PlayerPathData;
import com.aeonpaths.entity.ModEntities;
import com.aeonpaths.network.ModPayloads;
import com.aeonpaths.path.AeonPath;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

/**
 * 客户端入口：命途界面快捷键（V）、未锚定玩家首次登录自动引导、左上角命途 HUD。
 */
@Mod(value = AeonPaths.MODID, dist = Dist.CLIENT)
public class AeonPathsClient {
    public static final KeyMapping OPEN_PATH_KEY = new KeyMapping(
            "key.aeonpaths.open_path", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_V, "key.category.aeonpaths");

    private static boolean anchorPromptShown;

    public AeonPathsClient(IEventBus modBus, ModContainer modContainer) {
        modBus.addListener(this::registerKeys);
        modBus.addListener(this::registerGuiLayers);
        modBus.addListener(this::registerEntityRenderers);
        modBus.addListener(this::registerLayerDefinitions);
        NeoForge.EVENT_BUS.register(ClientEvents.class);
        AbilityKeyBindings.load();
    }

    private void registerKeys(RegisterKeyMappingsEvent event) {
        // 只注册与命途无关的「打开命途界面」键。权能按键不进游戏控制页
        // （控制页无法按当前命途过滤），改由 AbilityKeyBindings + 权能按键设置页管理。
        event.register(OPEN_PATH_KEY);
    }

    private void registerGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAboveAll(
                ResourceLocation.fromNamespaceAndPath(AeonPaths.MODID, "path_hud"),
                (graphics, deltaTracker) -> PathHud.render(graphics));
    }

    private void registerLayerDefinitions(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(SproutModel.LAYER, SproutModel::createBodyLayer);
    }

    private void registerEntityRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(ModEntities.SPROUT.get(), SproutRenderer::new);
    }

    /** 发送指定权能的释放意图；只对当前命途的权能生效，服务端还会再验一次。 */
    public static void castAbility(PathAbility ability) {
        PlayerPathData data = ClientPathCache.current();
        if (data == null || !data.isAnchored()) {
            return;
        }
        if (!ability.path().id().equals(data.currentPathId)) {
            return;
        }
        PacketDistributor.sendToServer(new ModPayloads.CastAbilityPayload(ability.id()));
    }

    static void openAppropriateScreen() {
        PlayerPathData data = ClientPathCache.current();
        if (data == null) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (data.anchorState == PlayerPathData.ANCHOR_UNANCHORED) {
            minecraft.setScreen(new AnchorScreen());
        } else {
            minecraft.setScreen(new PathScreen());
        }
    }

    public static final class ClientEvents {
        private ClientEvents() {
        }

        @SubscribeEvent
        public static void onClientTick(ClientTickEvent.Post event) {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player == null) {
                return;
            }
            while (OPEN_PATH_KEY.consumeClick()) {
                if (minecraft.screen == null) {
                    openAppropriateScreen();
                }
            }
            // 首次进入世界且未锚定：自动弹出命途选择（每次登录会话只弹一次，之后可按 V 重开）
            if (minecraft.screen == null && !anchorPromptShown && ClientPathCache.hasData()) {
                PlayerPathData data = ClientPathCache.current();
                if (data != null && data.anchorState == PlayerPathData.ANCHOR_UNANCHORED) {
                    anchorPromptShown = true;
                    minecraft.setScreen(new AnchorScreen());
                }
            }
        }

        /** 权能按键触发：只认当前命途的主动权能，绑定来自 AbilityKeyBindings。 */
        @SubscribeEvent
        public static void onKeyInput(InputEvent.Key event) {
            if (event.getAction() != GLFW.GLFW_PRESS) {
                return;
            }
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player == null || minecraft.screen != null) {
                return;
            }
            PlayerPathData data = ClientPathCache.current();
            if (data == null || !data.isAnchored()) {
                return;
            }
            if (AbilityKeyBindings.wheelKey() == event.getKey()) {
                minecraft.setScreen(new WheelScreen());
                return;
            }
            AeonPath path = data.currentPath().orElse(null);
            if (path == null) {
                return;
            }
            for (PathAbility ability : PathAbility.ofPath(path)) {
                if (!ability.isPassive() && AbilityKeyBindings.getKey(ability) == event.getKey()) {
                    castAbility(ability);
                }
            }
        }

        /** 鼠标侧键触发（1.11.0）：绑定里存了鼠标键的权能与轮盘呼出键也认鼠标。 */
        @SubscribeEvent
        public static void onMouseButton(InputEvent.MouseButton.Post event) {
            if (event.getAction() != GLFW.GLFW_PRESS) {
                return;
            }
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player == null || minecraft.screen != null) {
                return;
            }
            PlayerPathData data = ClientPathCache.current();
            if (data == null || !data.isAnchored()) {
                return;
            }
            int code = AbilityKeyBindings.encodeMouse(event.getButton());
            if (AbilityKeyBindings.wheelKey() == code) {
                minecraft.setScreen(new WheelScreen());
                return;
            }
            AeonPath path = data.currentPath().orElse(null);
            if (path == null) {
                return;
            }
            for (PathAbility ability : PathAbility.ofPath(path)) {
                if (!ability.isPassive() && AbilityKeyBindings.getKey(ability) == code) {
                    castAbility(ability);
                }
            }
        }

        @SubscribeEvent
        public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
            ClientPathCache.clear();
            anchorPromptShown = false;
        }
    }
}
