package com.aeonpaths.client.widget;

import com.aeonpaths.client.UiStyle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** 星穹风按钮：深蓝底 + 金边，悬停时边框与文字提亮，禁用时整体压暗。 */
public class PathButton extends Button {

    public PathButton(int x, int y, int width, int height, Component message, OnPress onPress) {
        super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
    }

    @Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        boolean hovered = isHoveredOrFocused();
        int bg = !active ? 0xFF0B0F22 : hovered ? UiStyle.CARD_BG_HOVER : UiStyle.CARD_BG;
        graphics.fill(getX(), getY(), getX() + width, getY() + height, bg);
        graphics.renderOutline(getX(), getY(), width, height,
                !active ? 0xFF3A4568 : hovered ? UiStyle.GOLD_BRIGHT : UiStyle.GOLD);
        int color = !active ? UiStyle.LOCKED : hovered ? 0xFFFFFFFF : UiStyle.TEXT;
        graphics.drawCenteredString(Minecraft.getInstance().font,
                getMessage(), getX() + width / 2, getY() + (height - 8) / 2, color);
    }
}
