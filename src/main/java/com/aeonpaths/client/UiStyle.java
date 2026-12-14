package com.aeonpaths.client;

import com.aeonpaths.AeonPaths;
import com.aeonpaths.ability.PathAbility;
import com.aeonpaths.path.AeonPath;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/**
 * UI 视觉规范（1.7.0 星穹铁道风）：深蓝星空底、金边、命途色。
 * 面板/进度条/贴图路径的统一出处，各界面共用。
 */
public final class UiStyle {
    public static final int GOLD = 0xFFC9A227;
    public static final int GOLD_BRIGHT = 0xFFF5C86B;
    public static final int GOLD_DIM = 0xFF7A6420;
    public static final int PANEL_BG = 0xF20A0E20;
    public static final int PANEL_INNER = 0xFF101736;
    public static final int CARD_BG = 0xFF131B3D;
    public static final int CARD_BG_HOVER = 0xFF1B2650;
    public static final int TEXT = 0xFFE8E8E8;
    public static final int TEXT_DIM = 0xFF9AA3B8;
    public static final int LOCKED = 0xFF666E80;

    /** 丰饶专属边框图（1.10.0）：深绿厚涂面板 + 金边 + 四角绿宝石，九宫格拉伸。 */
    public static final ResourceLocation ABUNDANCE_FRAME =
            ResourceLocation.fromNamespaceAndPath(AeonPaths.MODID,
                    "textures/gui/screen/abundance_frame.png");
    /** 丰饶专属状态栏部件图（1.10.0）：金环 (2,2,44,44)、空条 y48、满条 y60（各 104x12）。 */
    public static final ResourceLocation ABUNDANCE_HUD =
            ResourceLocation.fromNamespaceAndPath(AeonPaths.MODID,
                    "textures/gui/hud/abundance_hud_widgets.png");

    private UiStyle() {
    }

    public static ResourceLocation emblem(AeonPath path) {
        return ResourceLocation.fromNamespaceAndPath(AeonPaths.MODID,
                "textures/gui/emblem/" + path.id() + ".png");
    }

    public static ResourceLocation icon(PathAbility ability) {
        return ResourceLocation.fromNamespaceAndPath(AeonPaths.MODID,
                "textures/gui/icon/" + ability.id() + ".png");
    }

    public static ResourceLocation smallIcon(String name) {
        return ResourceLocation.fromNamespaceAndPath(AeonPaths.MODID,
                "textures/gui/icon/" + name + ".png");
    }

    /** 深蓝面板 + 双层金边。 */
    public static void panel(GuiGraphics graphics, int x, int y, int w, int h) {
        graphics.fill(x, y, x + w, y + h, PANEL_BG);
        graphics.renderOutline(x, y, w, h, GOLD);
        graphics.renderOutline(x + 2, y + 2, w - 4, h - 4, GOLD_DIM);
    }

    /** 面板：丰饶时用专属边框图（九宫格，角 44），否则走通用面板。 */
    public static void panel(GuiGraphics graphics, int x, int y, int w, int h, boolean abundance) {
        if (abundance) {
            draw9Slice(graphics, ABUNDANCE_FRAME, x, y, w, h, 44, 256, 256);
        } else {
            panel(graphics, x, y, w, h);
        }
    }

    /** 九宫格贴图：四角不拉伸，边与中心拉伸。 */
    public static void draw9Slice(GuiGraphics g, ResourceLocation tex, int x, int y, int w, int h,
                                  int border, int texW, int texH) {
        int cw = Math.max(0, w - border * 2);
        int ch = Math.max(0, h - border * 2);
        int tcw = texW - border * 2;
        int tch = texH - border * 2;
        g.blit(tex, x, y, border, border, 0, 0, border, border, texW, texH);
        g.blit(tex, x + w - border, y, border, border, texW - border, 0, border, border, texW, texH);
        g.blit(tex, x, y + h - border, border, border, 0, texH - border, border, border, texW, texH);
        g.blit(tex, x + w - border, y + h - border, border, border,
                texW - border, texH - border, border, border, texW, texH);
        if (cw > 0) {
            g.blit(tex, x + border, y, cw, border, border, 0, tcw, border, texW, texH);
            g.blit(tex, x + border, y + h - border, cw, border, border, texH - border, tcw, border, texW, texH);
        }
        if (ch > 0) {
            g.blit(tex, x, y + border, border, ch, 0, border, border, tch, texW, texH);
            g.blit(tex, x + w - border, y + border, border, ch, texW - border, border, border, tch, texW, texH);
        }
        if (cw > 0 && ch > 0) {
            g.blit(tex, x + border, y + border, cw, ch, border, border, tcw, tch, texW, texH);
        }
    }

    /** 卡片底（命途卡/图标格共用），selected 时金边、否则暗边。 */
    public static void card(GuiGraphics graphics, int x, int y, int w, int h,
                            boolean hovered, boolean selected, int accentColor) {
        graphics.fill(x, y, x + w, y + h, hovered || selected ? CARD_BG_HOVER : CARD_BG);
        graphics.renderOutline(x, y, w, h, selected ? GOLD_BRIGHT : hovered ? GOLD : 0xFF3A4568);
        if (selected) {
            graphics.fill(x, y, x + w, y + 2, accentColor);
        }
    }

    /** 普通进度条：暗槽 + 命途色填充 + 细金边。 */
    public static void bar(GuiGraphics graphics, int x, int y, int w, int h,
                           double fraction, int color) {
        graphics.fill(x, y, x + w, y + h, 0xFF05070F);
        int fill = (int) (w * Math.max(0.0, Math.min(1.0, fraction)));
        if (fill > 0) {
            graphics.fill(x, y, x + fill, y + h, color);
        }
        graphics.renderOutline(x, y, w, h, GOLD_DIM);
    }

    /** 共鸣五段条：0–100 / 100–300 / 300–550 / 550–800 / 800–1000，逐段填充。 */
    public static void resonanceBar(GuiGraphics graphics, int x, int y, int w, int h,
                                    int resonance, int color) {
        int[] bounds = {0, 100, 300, 550, 800, 1000};
        int gap = 3;
        int segW = (w - gap * 4) / 5;
        for (int i = 0; i < 5; i++) {
            int sx = x + i * (segW + gap);
            int sw = i == 4 ? x + w - sx : segW;
            double f = (double) (resonance - bounds[i]) / (bounds[i + 1] - bounds[i]);
            graphics.fill(sx, y, sx + sw, y + h, 0xFF05070F);
            int fill = (int) (sw * Math.max(0.0, Math.min(1.0, f)));
            if (fill > 0) {
                graphics.fill(sx, y, sx + fill, y + h, color);
            }
            graphics.renderOutline(sx, y, sw, h, GOLD_DIM);
        }
    }
}
