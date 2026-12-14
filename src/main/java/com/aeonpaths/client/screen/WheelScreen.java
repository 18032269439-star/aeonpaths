package com.aeonpaths.client.screen;

import com.aeonpaths.AeonPaths;
import com.aeonpaths.ability.PathAbility;
import com.aeonpaths.client.AbilityKeyBindings;
import com.aeonpaths.client.AeonPathsClient;
import com.aeonpaths.client.UiStyle;
import com.aeonpaths.data.ClientPathCache;
import com.aeonpaths.data.PlayerPathData;
import com.aeonpaths.path.AeonPath;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * 权能轮盘（1.11.0）：呼出键打开（默认 X，可在权能按键设置页改，可绑鼠标侧键），
 * 当前命途的主动权能以图标环绕排布，鼠标移到哪个上面中心就显示哪个的说明，
 * 点击释放并关闭；点空白处或按 Esc 关闭。原有的逐项按键绑定照常可用。
 */
public class WheelScreen extends Screen {
    private static final ResourceLocation DISC = ResourceLocation.fromNamespaceAndPath(
            AeonPaths.MODID, "textures/gui/wheel_disc.png");
    private static final int ICON = 32;

    private final List<PathAbility> actives;
    private final AeonPath path;
    private int hovered = -1;

    public WheelScreen() {
        super(Component.translatable("gui.aeonpaths.wheel.title"));
        PlayerPathData data = ClientPathCache.current();
        this.path = data != null ? data.currentPath().orElse(null) : null;
        this.actives = path == null ? List.of()
                : PathAbility.ofPath(path).stream().filter(a -> !a.isPassive()).toList();
    }

    private int radius() {
        return Math.max(56, Math.min(96, Math.min(this.width, this.height) / 2 - 34));
    }

    private int iconX(int i) {
        double ang = -Math.PI / 2 + i * (Math.PI * 2 / Math.max(1, actives.size()));
        return this.width / 2 + (int) Math.round(Math.cos(ang) * radius()) - ICON / 2;
    }

    private int iconY(int i) {
        double ang = -Math.PI / 2 + i * (Math.PI * 2 / Math.max(1, actives.size()));
        return this.height / 2 + (int) Math.round(Math.sin(ang) * radius()) - ICON / 2;
    }

    private boolean castable(PathAbility ability) {
        PlayerPathData data = ClientPathCache.current();
        if (data == null || path == null) {
            return false;
        }
        boolean emissary = com.aeonpaths.data.ClientPathCache.event() != null
                && com.aeonpaths.data.ClientPathCache.event().hasGaze(path.id());
        return data.stage().index() >= ability.minStage()
                && (!ability.emissaryOnly() || emissary)
                && !(emissary && !ability.emissaryOnly());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (path == null || actives.isEmpty()) {
            onClose();
            return;
        }
        super.render(graphics, mouseX, mouseY, partialTick);
        int cx = this.width / 2;
        int cy = this.height / 2;
        int r = radius();
        graphics.blit(DISC, cx - r - 14, cy - r - 14, 0, 0, (r + 14) * 2, (r + 14) * 2, 240, 240);

        hovered = -1;
        for (int i = 0; i < actives.size(); i++) {
            PathAbility ability = actives.get(i);
            int x = iconX(i);
            int y = iconY(i);
            boolean hov = mouseX >= x - 3 && mouseX < x + ICON + 3
                    && mouseY >= y - 3 && mouseY < y + ICON + 3;
            if (hov) {
                hovered = i;
            }
            boolean ok = castable(ability);
            if (hov) {
                graphics.renderOutline(x - 3, y - 3, ICON + 6, ICON + 6, UiStyle.GOLD_BRIGHT);
            }
            graphics.blit(UiStyle.icon(ability), x, y, 0, 0, ICON, ICON, ICON, ICON);
            if (!ok) {
                graphics.fill(x, y, x + ICON, y + ICON, 0xB005070F);
            }
        }

        if (hovered >= 0) {
            PathAbility ability = actives.get(hovered);
            graphics.drawCenteredString(this.font, Component.translatable(ability.nameKey()),
                    cx, cy - 16, castable(ability) ? 0xFFFFFFFF : UiStyle.LOCKED);
            PlayerPathData data = ClientPathCache.current();
            long gameTime = Minecraft.getInstance().level != null
                    ? Minecraft.getInstance().level.getGameTime() : 0;
            long readyAt = data != null ? data.ability.cooldowns.getOrDefault(ability.id(), 0L) : 0;
            Component state;
            if (!castable(ability)) {
                state = Component.translatable("gui.aeonpaths.ability.locked",
                        Component.translatable("stage.aeonpaths." + ability.minStage()));
            } else if (gameTime < readyAt) {
                state = Component.translatable("gui.aeonpaths.ability.cooldown_short",
                        (readyAt - gameTime + 19) / 20);
            } else {
                state = Component.translatable("gui.aeonpaths.ability.cost",
                        ability.loadCost(), Component.translatable(path.resourceKey()),
                        ability.resourceCost(), ability.cooldownSeconds());
            }
            graphics.drawCenteredString(this.font, state, cx, cy - 4, UiStyle.TEXT_DIM);
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.aeonpaths.wheel.cast_hint"), cx, cy + 8, UiStyle.GOLD_BRIGHT);
        } else {
            graphics.drawCenteredString(this.font, this.title, cx, cy - 10, UiStyle.GOLD_BRIGHT);
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.aeonpaths.wheel.hint"), cx, cy + 2, UiStyle.TEXT_DIM);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        // 轮盘呼出键绑了鼠标键时，再按同一键关闭轮盘（与键盘键的 keyPressed 对称；
        // 否则侧键只能打开轮盘、关不掉，只能按 Esc 或左键点空白处）。
        int wheel = AbilityKeyBindings.wheelKey();
        if (AbilityKeyBindings.isMouse(wheel) && button == AbilityKeyBindings.mouseButton(wheel)) {
            onClose();
            return true;
        }
        if (button == 0 && hovered >= 0 && hovered < actives.size()) {
            PathAbility ability = actives.get(hovered);
            if (castable(ability)) {
                AeonPathsClient.castAbility(ability);
            }
            onClose();
            return true;
        }
        if (button == 0) {
            onClose();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        int wheel = AbilityKeyBindings.wheelKey();
        if (!AbilityKeyBindings.isMouse(wheel) && wheel == keyCode) {
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
