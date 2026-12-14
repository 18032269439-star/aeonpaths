package com.aeonpaths.client.screen;

import com.aeonpaths.client.UiStyle;
import com.aeonpaths.client.widget.PathButton;
import com.aeonpaths.network.ModPayloads;
import com.aeonpaths.path.AeonPath;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 初次锚定界面（1.7.0 星穹风）：八大命途以徽记卡片并列展示，
 * 选中后在下方详情区看理念、本源机制与长期影响；确认后进入初始共鸣试炼。
 * 1.10.1：界面按设计尺寸排版，窗口逻辑尺寸不足时整体等比缩小（fitScale），
 * 小屏/大 GUI 缩放下不再溢出；鼠标坐标同步换算，点选位置与画面一致。
 */
public class AnchorScreen extends Screen {
    private static final int PANEL_W = 500;
    private static final int PANEL_H = 336;
    private static final int CARD_W = 106;
    private static final int CARD_H = 96;
    private static final int CARD_GAP = 10;
    /** 设计画布（含面板四周留白）：窗口逻辑尺寸小于它时整体缩小。 */
    private static final int DESIGN_W = PANEL_W + 8;
    private static final int DESIGN_H = PANEL_H + 8;

    private AeonPath selected = AeonPath.ABUNDANCE;

    public AnchorScreen() {
        super(Component.translatable("gui.aeonpaths.anchor.title"));
    }

    private float fitScale() {
        return Math.min(1f, Math.min(this.width / (float) DESIGN_W, this.height / (float) DESIGN_H));
    }

    private int vw() {
        return Math.round(this.width / fitScale());
    }

    private int vh() {
        return Math.round(this.height / fitScale());
    }

    private int panelX() {
        return (vw() - PANEL_W) / 2;
    }

    private int panelY() {
        return Math.max(4, (vh() - PANEL_H) / 2);
    }

    private int cardX(int i) {
        int total = 4 * CARD_W + 3 * CARD_GAP;
        return panelX() + (PANEL_W - total) / 2 + (i % 4) * (CARD_W + CARD_GAP);
    }

    private int cardY(int i) {
        return panelY() + 34 + (i / 4) * (CARD_H + CARD_GAP);
    }

    @Override
    protected void init() {
        int cx = vw() / 2;
        int by = panelY() + PANEL_H - 30;
        addRenderableWidget(new PathButton(cx - 130, by, 120, 20,
                Component.translatable("gui.aeonpaths.anchor.later"), button -> onClose()));
        addRenderableWidget(new PathButton(cx + 10, by, 120, 20,
                Component.translatable("gui.aeonpaths.anchor.confirm"), button -> {
                    PacketDistributor.sendToServer(new ModPayloads.ChoosePathPayload(selected.id()));
                    onClose();
                }));
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        UiStyle.panel(graphics, panelX(), panelY(), PANEL_W, PANEL_H);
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
            graphics.drawCenteredString(this.font, this.title, vw() / 2, panelY() + 12,
                    UiStyle.GOLD_BRIGHT);

            AeonPath[] paths = AeonPath.values();
            for (int i = 0; i < paths.length; i++) {
                AeonPath path = paths[i];
                int x = cardX(i);
                int y = cardY(i);
                boolean hovered = fmx >= x && fmx < x + CARD_W && fmy >= y && fmy < y + CARD_H;
                UiStyle.card(graphics, x, y, CARD_W, CARD_H, hovered, path == selected, path.color());
                graphics.blit(UiStyle.emblem(path), x + (CARD_W - 52) / 2, y + 8, 0, 0, 52, 52, 52, 52);
                graphics.drawCenteredString(this.font, Component.translatable(path.nameKey()),
                        x + CARD_W / 2, y + 64, path == selected ? path.color() : UiStyle.TEXT);
                graphics.drawCenteredString(this.font, Component.translatable(path.aeonKey()),
                        x + CARD_W / 2, y + 78, UiStyle.TEXT_DIM);
            }

            int dx = panelX() + 26;
            int dw = PANEL_W - 52;
            int dy = cardY(4) + CARD_H + 12;
            graphics.drawString(this.font, Component.translatable(selected.nameKey()), dx, dy, selected.color(), true);
            graphics.drawString(this.font, Component.translatable("gui.aeonpaths.anchor.resource",
                    Component.translatable(selected.resourceKey())), dx + 60, dy, UiStyle.TEXT);
            graphics.drawString(this.font, Component.translatable("gui.aeonpaths.anchor.trial",
                    Component.translatable(selected.objective().translationKey()),
                    selected.trialCount()), dx + 190, dy, UiStyle.TEXT);
            dy += 13;
            graphics.drawWordWrap(this.font, Component.translatable(selected.descKey()), dx, dy, dw, 0xFFDDDDDD);
            dy += 26;
            graphics.drawWordWrap(this.font, Component.translatable("gui.aeonpaths.anchor.warning"),
                    dx, dy, dw, UiStyle.TEXT_DIM);
        } finally {
            graphics.pose().popPose();
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        mouseX /= fitScale();
        mouseY /= fitScale();
        if (button == 0) {
            AeonPath[] paths = AeonPath.values();
            for (int i = 0; i < paths.length; i++) {
                int x = cardX(i);
                int y = cardY(i);
                if (mouseX >= x && mouseX < x + CARD_W && mouseY >= y && mouseY < y + CARD_H) {
                    selected = paths[i];
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        return super.mouseReleased(mouseX / fitScale(), mouseY / fitScale(), button);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
