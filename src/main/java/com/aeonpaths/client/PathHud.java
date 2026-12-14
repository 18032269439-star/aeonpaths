package com.aeonpaths.client;

import com.aeonpaths.client.UiStyle;
import com.aeonpaths.data.ClientPathCache;
import com.aeonpaths.data.PlayerPathData;
import com.aeonpaths.path.AeonPath;
import com.aeonpaths.path.PathStage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

/** 左上角命途状态：当前命途、阶段与共鸣；试炼/转锚期间显示目标进度。 */
public final class PathHud {

    private PathHud() {
    }

    /** 丰饶时在徽记外加一圈金环（取自丰饶小部件图的圆环区域）。 */
    private static void drawEmblem(GuiGraphics graphics, AeonPath path, int x, int y) {
        if (path == AeonPath.ABUNDANCE) {
            graphics.blit(UiStyle.ABUNDANCE_HUD, x - 3, y - 3, 28, 28, 2.0F, 2.0F, 44, 44, 128, 128);
        }
        graphics.blit(UiStyle.emblem(path), x, y, 0, 0, 22, 22, 22, 22);
    }

    /** 丰饶专属贴图长条：空条与满条上下成对，按比例截取满条（小部件图 y48 空条 / y60 满条）。 */
    private static void texturedBar(GuiGraphics graphics, int x, int y, int w, double fraction) {
        double f = Math.max(0.0, Math.min(1.0, fraction));
        graphics.blit(UiStyle.ABUNDANCE_HUD, x, y, w, 6, 0.0F, 48.0F, 104, 12, 128, 128);
        int fw = (int) Math.round(w * f);
        if (fw > 0) {
            graphics.blit(UiStyle.ABUNDANCE_HUD, x, y, fw, 6, 0.0F, 60.0F,
                    Math.max(1, (int) Math.round(104 * f)), 12, 128, 128);
        }
    }

    public static void render(GuiGraphics graphics) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.options.hideGui) {
            return;
        }
        PlayerPathData data = ClientPathCache.current();
        if (data == null) {
            return;
        }
        Font font = minecraft.font;
        int x = 8;
        int y = 8;

        if (data.anchorState == PlayerPathData.ANCHOR_TRIAL) {
            data.trialPath().ifPresent(path -> {
                drawEmblem(graphics, path, x, y);
                graphics.drawString(font, Component.translatable("hud.aeonpaths.trial",
                        Component.translatable(path.nameKey())), x + 26, y, path.color(), true);
                graphics.drawString(font, Component.translatable("hud.aeonpaths.objective",
                        Component.translatable(path.objective().translationKey()),
                        data.trialProgress, path.trialCount()), x + 26, y + 11, 0xFFE8E8E8, true);
            });
            return;
        }

        if (!data.isAnchored()) {
            return;
        }
        AeonPath path = data.currentPath().orElse(null);
        if (path == null) {
            return;
        }
        boolean abundance = path == AeonPath.ABUNDANCE;
        graphics.fill(x - 2, y - 2, x + 148, y + 50, abundance ? 0x800B1F17 : 0x80101736);
        drawEmblem(graphics, path, x, y);
        graphics.drawString(font, Component.translatable(path.nameKey()), x + 26, y, path.color(), true);
        graphics.drawString(font, Component.translatable("hud.aeonpaths.resonance",
                Component.translatable(data.stage().nameKey()), data.resonance), x + 26, y + 11, 0xFFE8E8E8, true);

        // 阶段内共鸣进度条
        PathStage stage = data.stage();
        double fraction;
        if (stage == PathStage.V) {
            fraction = 1.0;
        } else {
            PathStage next = PathStage.byIndex(stage.index() + 1);
            fraction = (double) (data.resonance - stage.minDepth()) / (next.minDepth() - stage.minDepth());
        }
        int barWidth = 100;
        if (abundance) {
            texturedBar(graphics, x, y + 22, barWidth, fraction);
        } else {
            graphics.fill(x, y + 23, x + barWidth, y + 27, 0xAA222222);
            graphics.fill(x, y + 23, x + (int) (barWidth * Math.max(0.0, Math.min(1.0, fraction))), y + 27, path.color());
        }

        // 权能负荷与专属资源（V0.2）
        int load = data.effectiveLoad();
        int loadCap = stage.loadCap();
        graphics.drawString(font, Component.translatable("hud.aeonpaths.load_resource",
                load, loadCap, Component.translatable(path.resourceKey()), data.pathResource),
                x, y + 31, 0xFFBFD9EA, true);
        double loadFraction = loadCap <= 0 ? 0 : (double) load / loadCap;
        if (abundance) {
            texturedBar(graphics, x, y + 41, barWidth, loadFraction);
        } else {
            graphics.fill(x, y + 43, x + barWidth, y + 46, 0xAA222222);
            graphics.fill(x, y + 43, x + (int) (barWidth * Math.max(0.0, Math.min(1.0, loadFraction))), y + 46, 0xFF7FB2F0);
        }

        // TRIAL-REWORK：升阶试炼进行中时显示当前环节
        com.aeonpaths.data.TrialData hudTrial = ClientPathCache.trial();
        if (hudTrial != null && hudTrial.hasActive()) {
            com.aeonpaths.trial.TrialDefinitions.find(path, hudTrial.activeStage).ifPresent(def -> {
                graphics.drawString(font, Component.translatable("hud.aeonpaths.trial_active",
                        Component.translatable(def.nameKey())), x, y + 51, 0xFFF5C86B, true);
                graphics.drawString(font, Component.translatable("hud.aeonpaths.trial_step",
                        hudTrial.activeStep + 1, def.stepCount(),
                        Component.translatable(def.stepNameKey(hudTrial.activeStep))),
                        x, y + 62, 0xFFE8E8E8, true);
            });
        }

        if (data.isInTransfer()) {
            data.transferTarget().ifPresent(target -> {
                int targetCount = data.transferState == PlayerPathData.TRANSFER_UNDERSTANDING
                        ? target.understandingCount() : target.transferTrialCount();
                com.aeonpaths.data.EventData hudEvent = ClientPathCache.event();
                if (hudEvent != null) {
                    targetCount *= hudEvent.transferCountMultiplier(data.currentPathId); // V0.9 令使 ×3
                }
                graphics.drawString(font, Component.translatable("hud.aeonpaths.transfer",
                        Component.translatable(target.nameKey()),
                        Component.translatable("transfer_phase.aeonpaths." + data.transferState)),
                        x, y + 51, 0xFFF5C86B, true);
                if (data.transferState != PlayerPathData.TRANSFER_FAREWELL) {
                    graphics.drawString(font, Component.translatable("hud.aeonpaths.objective",
                            Component.translatable(target.objective().translationKey()),
                            data.transferProgress, targetCount), x, y + 62, 0xFFE8E8E8, true);
                }
            });
        }
    }
}
