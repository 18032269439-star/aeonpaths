package com.aeonpaths.client.screen;

import com.aeonpaths.client.UiStyle;
import com.aeonpaths.client.widget.PathButton;
import com.aeonpaths.data.ClientPathCache;
import com.aeonpaths.data.PlayerPathData;
import com.aeonpaths.network.ModPayloads;
import com.aeonpaths.path.AeonPath;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

/**
 * 转锚界面（1.7.0 星穹风）：候选命途以徽记卡片展示，
 * 下方对照当前/目标、转锚流程与保留/封存说明。确认只代表提出转锚意愿。
 * 1.10.1：与锚定界面一样按设计尺寸排版、窗口不足时整体等比缩小（fitScale）。
 */
public class TransferScreen extends Screen {
    private static final int PANEL_W = 500;
    private static final int PANEL_H = 336;
    private static final int CARD_W = 106;
    private static final int CARD_H = 96;
    private static final int CARD_GAP = 10;
    private static final int DESIGN_W = PANEL_W + 8;
    private static final int DESIGN_H = PANEL_H + 8;

    private final List<AeonPath> candidates = new ArrayList<>();
    private AeonPath selected;

    public TransferScreen() {
        super(Component.translatable("gui.aeonpaths.transfer.title"));
        PlayerPathData data = ClientPathCache.current();
        String currentId = data != null ? data.currentPathId : "";
        for (AeonPath path : AeonPath.values()) {
            if (!path.id().equals(currentId)) {
                candidates.add(path);
            }
        }
        selected = candidates.isEmpty() ? AeonPath.ABUNDANCE : candidates.get(0);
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
                Component.translatable("gui.aeonpaths.back"),
                button -> Minecraft.getInstance().setScreen(new PathScreen())));
        addRenderableWidget(new PathButton(cx + 10, by, 120, 20,
                Component.translatable("gui.aeonpaths.transfer.confirm"), button -> {
                    PacketDistributor.sendToServer(new ModPayloads.StartTransferPayload(selected.id()));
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

            for (int i = 0; i < candidates.size(); i++) {
                AeonPath path = candidates.get(i);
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

            PlayerPathData data = ClientPathCache.current();
            int dx = panelX() + 26;
            int dw = PANEL_W - 52;
            int dy = cardY(4) + CARD_H + 10;
            if (data != null) {
                int currentY = dy;
                data.currentPath().ifPresent(current -> graphics.drawString(this.font,
                        Component.translatable("gui.aeonpaths.transfer.current",
                                Component.translatable(current.nameKey())), dx, currentY, current.color()));
            }
            graphics.drawString(this.font, Component.translatable("gui.aeonpaths.transfer.target",
                    Component.translatable(selected.nameKey())), dx + 170, dy, selected.color());
            dy += 13;
            int understandingNeeded = selected.understandingCount();
            com.aeonpaths.data.EventData transferEvent = ClientPathCache.event();
            if (transferEvent != null && data != null) {
                understandingNeeded *= transferEvent.transferCountMultiplier(data.currentPathId);
            }
            graphics.drawString(this.font, Component.translatable("gui.aeonpaths.transfer.understanding",
                    Component.translatable(selected.objective().translationKey()),
                    understandingNeeded), dx, dy, UiStyle.TEXT);
            dy += 12;
            graphics.drawWordWrap(this.font, Component.translatable("gui.aeonpaths.transfer.process"),
                    dx, dy, dw, UiStyle.TEXT_DIM);
            dy += 12;
            graphics.drawWordWrap(this.font, Component.translatable("gui.aeonpaths.transfer.keeps"),
                    dx, dy, dw / 2 - 4, 0xFF8FD48F);
            graphics.drawWordWrap(this.font, Component.translatable("gui.aeonpaths.transfer.seals"),
                    dx + dw / 2 + 4, dy, dw / 2 - 4, 0xFFE08A8A);
        } finally {
            graphics.pose().popPose();
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        mouseX /= fitScale();
        mouseY /= fitScale();
        if (button == 0) {
            for (int i = 0; i < candidates.size(); i++) {
                int x = cardX(i);
                int y = cardY(i);
                if (mouseX >= x && mouseX < x + CARD_W && mouseY >= y && mouseY < y + CARD_H) {
                    selected = candidates.get(i);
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
