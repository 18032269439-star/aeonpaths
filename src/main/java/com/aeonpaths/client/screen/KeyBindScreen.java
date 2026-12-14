package com.aeonpaths.client.screen;

import com.aeonpaths.ability.PathAbility;
import com.aeonpaths.client.AbilityKeyBindings;
import com.aeonpaths.client.UiStyle;
import com.aeonpaths.client.widget.PathButton;
import com.aeonpaths.data.ClientPathCache;
import com.aeonpaths.data.PlayerPathData;
import com.aeonpaths.path.AeonPath;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

/**
 * 权能按键设置页：只列出玩家「当前命途」的主动权能（其他命途的不出现），
 * 每项可单独改键或清除。绑定存 AbilityKeyBindings，按权能 id 保存、换命途不丢。
 * 被动权能自动生效，不需要按键，因此不在此列出。
 * 1.11.0：第一行是「权能轮盘呼出键」；改键时支持鼠标侧键（点任意鼠标键即绑定）。
 * 1.10.1：窗口逻辑尺寸不足时整体等比缩小（fitScale）。
 */
public class KeyBindScreen extends Screen {
    private static final int ROW_START_Y = 70;
    private static final int ROW_HEIGHT = 24;
    /** 设计画布：宽固定 448，高按行数算；窗口不足时整体等比缩小（1.10.1）。 */
    private static final int DESIGN_W = 448;

    /** 一行绑定：id 是存档键（权能 id 或轮盘的特殊 id），label 是行首显示名。 */
    private record Row(String id, Component label, PathAbility ability) {
    }

    private final Screen parent;
    private List<Row> rows = List.of();
    private String capturingId;

    private int designH = 320;

    public KeyBindScreen(Screen parent) {
        super(Component.translatable("gui.aeonpaths.keys.title"));
        this.parent = parent;
    }

    private float fitScale() {
        return Math.min(1f, Math.min(this.width / (float) DESIGN_W, this.height / (float) designH));
    }

    private int vw() {
        return Math.round(this.width / fitScale());
    }

    private int vh() {
        return Math.round(this.height / fitScale());
    }

    private AeonPath currentPath() {
        PlayerPathData data = ClientPathCache.current();
        if (data == null || !data.isAnchored()) {
            return null;
        }
        return data.currentPath().orElse(null);
    }

    @Override
    protected void init() {
        AeonPath path = currentPath();
        List<Row> built = new ArrayList<>();
        if (path != null) {
            built.add(new Row(AbilityKeyBindings.WHEEL_ID,
                    Component.translatable("gui.aeonpaths.keys.wheel"), null));
            for (PathAbility ability : PathAbility.ofPath(path)) {
                if (!ability.isPassive()) {
                    built.add(new Row(ability.id(),
                            Component.translatable(ability.nameKey()), ability));
                }
            }
        }
        rows = built;
        designH = ROW_START_Y + rows.size() * ROW_HEIGHT + 64;
        int centerX = vw() / 2;
        int y = ROW_START_Y;
        for (Row row : rows) {
            int current = row.ability() != null
                    ? AbilityKeyBindings.getKey(row.ability())
                    : AbilityKeyBindings.wheelKey();
            Component keyLabel = row.id().equals(capturingId)
                    ? Component.translatable("gui.aeonpaths.keys.press")
                    : AbilityKeyBindings.displayName(current);
            String id = row.id();
            addRenderableWidget(new PathButton(centerX - 20, y, 110, 20, keyLabel, button -> {
                capturingId = id;
                rebuildWidgets();
            }));
            addRenderableWidget(new PathButton(centerX + 96, y, 44, 20,
                    Component.translatable("gui.aeonpaths.keys.clear"), button -> {
                        AbilityKeyBindings.setKeyById(id, GLFW.GLFW_KEY_UNKNOWN);
                        if (id.equals(capturingId)) {
                            capturingId = null;
                        }
                        rebuildWidgets();
                    }));
            y += ROW_HEIGHT;
        }
        addRenderableWidget(new PathButton(centerX - 60, vh() - 32, 120, 20,
                Component.translatable("gui.aeonpaths.back"), button -> onClose()));
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (capturingId != null) {
            // Esc 清除绑定；其他键设为新绑定
            AbilityKeyBindings.setKeyById(capturingId,
                    keyCode == GLFW.GLFW_KEY_ESCAPE ? GLFW.GLFW_KEY_UNKNOWN : keyCode);
            capturingId = null;
            rebuildWidgets();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (capturingId != null) {
            // 改键状态下点任意鼠标键（含侧键）即绑定到该键
            AbilityKeyBindings.setKeyById(capturingId, AbilityKeyBindings.encodeMouse(button));
            capturingId = null;
            rebuildWidgets();
            return true;
        }
        return super.mouseClicked(mouseX / fitScale(), mouseY / fitScale(), button);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        return super.mouseReleased(mouseX / fitScale(), mouseY / fitScale(), button);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        UiStyle.panel(graphics, (vw() - 440) / 2, 6, 440, vh() - 12);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        float s = fitScale();
        int fmx = Math.round(mouseX / s);
        int fmy = Math.round(mouseY / s);
        graphics.pose().pushPose();
        graphics.pose().scale(s, s, 1f);
        try {
            super.render(graphics, fmx, fmy, partialTick);
            graphics.drawCenteredString(this.font, this.title, vw() / 2, 16, UiStyle.GOLD_BRIGHT);
            AeonPath path = currentPath();
            if (path == null) {
                graphics.drawCenteredString(this.font,
                        Component.translatable("gui.aeonpaths.keys.unanchored"),
                        vw() / 2, 40, 0xFFFFAA00);
            } else {
                graphics.drawCenteredString(this.font,
                        Component.translatable("gui.aeonpaths.keys.path", Component.translatable(path.nameKey())),
                        vw() / 2, 40, 0xFFE8E8E8);
                int centerX = vw() / 2;
                int y = ROW_START_Y;
                for (Row row : rows) {
                    if (row.ability() != null) {
                        graphics.blit(UiStyle.icon(row.ability()), centerX - 196, y + 2, 0, 0, 16, 16, 16, 16);
                        graphics.drawString(this.font, row.label(), centerX - 176, y + 6, 0xFFFFFFFF);
                    } else {
                        graphics.drawString(this.font, row.label(), centerX - 196, y + 6, UiStyle.GOLD_BRIGHT);
                    }
                    y += ROW_HEIGHT;
                }
            }
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.aeonpaths.keys.hint"),
                    vw() / 2, vh() - 52, 0xFF999999);
        } finally {
            graphics.pose().popPose();
        }
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
