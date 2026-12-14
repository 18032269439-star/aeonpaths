package com.aeonpaths.client.screen;

import com.aeonpaths.ability.PathAbility;
import com.aeonpaths.client.UiStyle;
import com.aeonpaths.client.widget.PathButton;
import com.aeonpaths.data.ClientPathCache;
import com.aeonpaths.data.EventData;
import com.aeonpaths.data.ExplorationData;
import com.aeonpaths.data.PlayerPathData;
import com.aeonpaths.data.QuestData;
import com.aeonpaths.data.TrialData;
import com.aeonpaths.network.ModPayloads;
import com.aeonpaths.path.AeonPath;
import com.aeonpaths.path.ObjectiveType;
import com.aeonpaths.path.PathQuest;
import com.aeonpaths.path.PathStage;
import com.aeonpaths.trial.TrialDefinition;
import com.aeonpaths.trial.TrialDefinitions;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 命途档案（1.7.0 星穹风）：顶部徽记 + 共鸣五段条，
 * 下分四页签——概览 / 权能（图标格子）/ 试炼 / 记录。
 * 全部判定与旧版一致，只是换了呈现与布局。
 */
public class PathScreen extends Screen {
    private static final int PANEL_W = 470;
    private static final int PANEL_H = 330;
    private static final int TAB_W = 80;
    private static final int TAB_H = 18;
    /** 权能页签列表行（1.11.0 改列表+详情，不再用卡片格）。 */
    private static final int ROW_H = 25;
    private static final int ROWS_VISIBLE = 7;

    private int tab;
    private int recordsScroll;
    private int abilityScroll;
    private int guideScroll;
    private int selectedAbility;
    private Button trialAbandonButton;
    private boolean trialAbandonArmed;

    public PathScreen() {
        this(0);
    }

    public PathScreen(int tab) {
        super(Component.translatable("gui.aeonpaths.path.title"));
        this.tab = tab;
    }

    /** 设计画布（含面板四周留白）：窗口逻辑尺寸小于它时整体等比缩小（1.10.1）。 */
    private static final int DESIGN_W = PANEL_W + 8;
    private static final int DESIGN_H = PANEL_H + 8;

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

    private int tabX(int i) {
        return panelX() + 20 + i * (TAB_W + 5);
    }

    private int tabY() {
        return panelY() + 74;
    }

    private int contentX() {
        return panelX() + 20;
    }

    private int contentY() {
        return tabY() + TAB_H + 10;
    }

    private int contentW() {
        return PANEL_W - 40;
    }

    @Override
    protected void init() {
        PlayerPathData data = ClientPathCache.current();
        int bottomY = panelY() + PANEL_H - 28;
        if (data != null && data.isAnchored()) {
            AeonPath currentPath = data.currentPath().orElse(null);
            if (tab == 0) {
                int bx = contentX();
                addRenderableWidget(new PathButton(bx, bottomY - 24, 150, 20,
                        Component.translatable("gui.aeonpaths.path.keybinds"),
                        button -> Minecraft.getInstance().setScreen(new KeyBindScreen(this))));
                if (data.transferState == PlayerPathData.TRANSFER_FAREWELL) {
                    addRenderableWidget(new PathButton(bx + 158, bottomY - 24, 150, 20,
                            Component.translatable("gui.aeonpaths.path.farewell_confirm"),
                            button -> {
                                PacketDistributor.sendToServer(ModPayloads.ConfirmFarewellPayload.INSTANCE);
                                onClose();
                            }));
                } else if (!data.isInTransfer()) {
                    addRenderableWidget(new PathButton(bx + 158, bottomY - 24, 150, 20,
                            Component.translatable("gui.aeonpaths.path.seek_other"),
                            button -> Minecraft.getInstance().setScreen(new TransferScreen())));
                }
                if (data.isInTransfer()) {
                    addRenderableWidget(new PathButton(bx, bottomY, 150, 20,
                            Component.translatable("gui.aeonpaths.path.cancel_transfer"),
                            button -> {
                                PacketDistributor.sendToServer(ModPayloads.CancelTransferPayload.INSTANCE);
                                onClose();
                            }));
                }
            }
            if (tab == 2 && currentPath != null) {
                initTrialButtons(data, currentPath, bottomY);
            }
        }
        addRenderableWidget(new PathButton(panelX() + PANEL_W - 116, bottomY, 100, 20,
                Component.translatable("gui.aeonpaths.close"), button -> onClose()));
    }

    /** 试炼页签的操作按钮：与 1.6.0 相同的动作映射（开始/进入/环节动作/抉择/放弃二次确认）。 */
    private void initTrialButtons(PlayerPathData data, AeonPath currentPath, int bottomY) {
        TrialData trialData = ClientPathCache.trial();
        QuestData questData = ClientPathCache.quest();
        if (trialData == null || questData == null || questData.attainedStage >= 5) {
            return;
        }
        int nextStage = questData.attainedStage + 1;
        Optional<TrialDefinition> trialDef = TrialDefinitions.find(currentPath, nextStage);
        if (trialDef.isEmpty() || trialData.isTrialDone(nextStage)) {
            return;
        }
        int bx = contentX();
        int by = bottomY - 24;
        if (!trialData.hasActive()) {
            addRenderableWidget(new PathButton(bx, by, 150, 20,
                    Component.translatable("gui.aeonpaths.path.trial_start"),
                    button -> {
                        PacketDistributor.sendToServer(new ModPayloads.TrialActionPayload("start"));
                        onClose();
                    }));
            return;
        }
        TrialDefinition def = trialDef.get();
        if (trialData.activeStage >= 4 && Minecraft.getInstance().player != null
                && !Minecraft.getInstance().player.level().dimension().location()
                        .toString().equals("aeonpaths:trial")) {
            addRenderableWidget(new PathButton(bx, by, 150, 20,
                    Component.translatable("gui.aeonpaths.path.trial_enter"),
                    button -> {
                        PacketDistributor.sendToServer(new ModPayloads.TrialActionPayload("enter"));
                        onClose();
                    }));
            bx += 158;
        }
        TrialDefinition.TrialStepKind activeKind = def.step(trialData.activeStep).kind();
        boolean choiceStep = activeKind == TrialDefinition.TrialStepKind.CHOICE
                || (activeKind == TrialDefinition.TrialStepKind.REENACT_ANSWER
                        && trialData.stepState.equals("awaiting_answer"));
        String action;
        if (trialData.stepState.equals("awaiting")) {
            action = "trigger";
        } else {
            action = switch (activeKind) {
                case ANCHOR, RULE_DRAW, RULE_DRAW2 -> "confirm";
                case ECOLOGY, DEVICE_SOLVE, TRACK, FRAGMENTS, REACH,
                        DARK_PATH, REENACT, RETRIEVE, HUNT_TARGET,
                        RULE_RUN2, RULE_SHIFT, RULE_RUN3, DEVICE_TIMED,
                        RULE_SHIFT3, DEVICE_FINAL, ECHO_SEQ -> "verify";
                case REENACT_ANSWER -> trialData.stepState.equals("awaiting_answer") ? null : "verify";
                default -> null;
            };
        }
        if (choiceStep) {
            action = null;
            for (String suffix : new String[]{"a", "b"}) {
                String payloadAction = "choice_" + suffix;
                addRenderableWidget(new PathButton(bx, by, 150, 20,
                        Component.translatable("trial_choice.aeonpaths." + def.id() + "." + suffix),
                        button -> {
                            PacketDistributor.sendToServer(
                                    new ModPayloads.TrialActionPayload(payloadAction));
                            onClose();
                        }));
                bx += 158;
            }
        }
        if (action != null) {
            String act = action;
            addRenderableWidget(new PathButton(bx, by, 150, 20,
                    Component.translatable("gui.aeonpaths.path.trial_action_" + act),
                    button -> {
                        PacketDistributor.sendToServer(new ModPayloads.TrialActionPayload(act));
                        onClose();
                    }));
            bx += 158;
        }
        trialAbandonButton = addRenderableWidget(new PathButton(bx, by, 150, 20,
                Component.translatable("gui.aeonpaths.path.trial_abandon"),
                button -> {
                    if (!trialAbandonArmed) {
                        trialAbandonArmed = true;
                        trialAbandonButton.setMessage(Component.translatable(
                                "gui.aeonpaths.path.trial_abandon_confirm"));
                    } else {
                        PacketDistributor.sendToServer(new ModPayloads.TrialActionPayload("abandon"));
                        onClose();
                    }
                }));
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(graphics, mouseX, mouseY, partialTick);
        PlayerPathData bgData = ClientPathCache.current();
        boolean abundance = bgData != null
                && bgData.currentPath().orElse(null) == AeonPath.ABUNDANCE;
        UiStyle.panel(graphics, panelX(), panelY(), PANEL_W, PANEL_H, abundance);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        float s = fitScale();
        int fmx = Math.round(mouseX / s);
        int fmy = Math.round(mouseY / s);
        graphics.pose().pushPose();
        graphics.pose().scale(s, s, 1f);
        try {
            renderContent(graphics, fmx, fmy, partialTick);
        } finally {
            graphics.pose().popPose();
        }
    }

    private void renderContent(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        PlayerPathData data = ClientPathCache.current();
        if (data == null) {
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.aeonpaths.path.none"),
                    vw() / 2, vh() / 2, UiStyle.TEXT_DIM);
            return;
        }
        if (data.anchorState == PlayerPathData.ANCHOR_TRIAL) {
            AeonPath trial = data.trialPath().orElse(null);
            if (trial != null) {
                graphics.blit(UiStyle.emblem(trial), vw() / 2 - 32, panelY() + 60, 0, 0, 64, 64, 64, 64);
                graphics.drawCenteredString(this.font, Component.translatable("gui.aeonpaths.path.trial",
                        Component.translatable(trial.nameKey()),
                        Component.translatable(trial.objective().translationKey()),
                        data.trialProgress, trial.trialCount()),
                        vw() / 2, panelY() + 140, trial.color());
            }
            return;
        }
        AeonPath path = data.currentPath().orElse(null);
        if (path == null) {
            graphics.drawCenteredString(this.font,
                    Component.translatable("gui.aeonpaths.path.none"),
                    this.width / 2, this.height / 2, UiStyle.TEXT_DIM);
            return;
        }

        renderHeader(graphics, data, path);
        renderTabs(graphics, mouseX, mouseY);
        switch (tab) {
            case 1 -> renderAbilities(graphics, data, path, mouseX, mouseY);
            case 2 -> renderTrials(graphics, data, path);
            case 3 -> renderRecords(graphics, data, path);
            case 4 -> renderGuide(graphics, data, path);
            default -> renderOverview(graphics, data, path);
        }
        graphics.drawString(this.font, this.title, panelX() + PANEL_W - 26
                - this.font.width(this.title), panelY() + 12, UiStyle.TEXT_DIM);
    }

    private void renderHeader(GuiGraphics graphics, PlayerPathData data, AeonPath path) {
        int x = panelX() + 22;
        int y = panelY() + 14;
        graphics.blit(UiStyle.emblem(path), x, y, 0, 0, 46, 46, 52, 52);
        int tx = x + 54;
        EventData event = ClientPathCache.event();
        boolean emissary = event != null && event.hasGaze(path.id());
        graphics.drawString(this.font, Component.translatable(path.nameKey()), tx, y + 2, path.color(), true);
        int nameW = this.font.width(Component.translatable(path.nameKey()));
        if (emissary) {
            graphics.blit(UiStyle.smallIcon("emissary_badge"), tx + nameW + 6, y, 0, 0, 12, 12, 12, 12);
            graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.emissary"),
                    tx + nameW + 21, y + 2, UiStyle.GOLD_BRIGHT, true);
        }
        graphics.drawString(this.font, Component.translatable("gui.aeonpaths.anchor.aeon",
                Component.translatable(path.aeonKey())), tx, y + 15, UiStyle.TEXT_DIM);
        graphics.drawString(this.font, Component.translatable(data.stage().nameKey()), tx, y + 28, UiStyle.TEXT);
        graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.resonance",
                data.resonance), tx + 90, y + 28, UiStyle.TEXT);
        graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.resource",
                Component.translatable(path.resourceKey()), data.pathResource), tx + 190, y + 28, UiStyle.TEXT);
        graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.load_current",
                data.effectiveLoad(), data.stage().loadCap()), tx + 300, y + 28, UiStyle.TEXT);
        UiStyle.resonanceBar(graphics, tx, y + 42, 250, 6, data.resonance, path.color());
    }

    private void renderTabs(GuiGraphics graphics, int mouseX, int mouseY) {
        String[] keys = {"gui.aeonpaths.tab.overview", "gui.aeonpaths.tab.abilities",
                "gui.aeonpaths.tab.trials", "gui.aeonpaths.tab.records", "gui.aeonpaths.tab.guide"};
        for (int i = 0; i < keys.length; i++) {
            int x = tabX(i);
            int y = tabY();
            boolean hovered = mouseX >= x && mouseX < x + TAB_W && mouseY >= y && mouseY < y + TAB_H;
            boolean activeTab = i == tab;
            graphics.fill(x, y, x + TAB_W, y + TAB_H, activeTab ? UiStyle.CARD_BG_HOVER : UiStyle.CARD_BG);
            graphics.renderOutline(x, y, TAB_W, TAB_H, activeTab ? UiStyle.GOLD_BRIGHT : hovered ? UiStyle.GOLD : 0xFF3A4568);
            if (activeTab) {
                graphics.fill(x, y + TAB_H - 2, x + TAB_W, y + TAB_H, UiStyle.GOLD_BRIGHT);
            }
            graphics.drawCenteredString(this.font, Component.translatable(keys[i]),
                    x + TAB_W / 2, y + 5, activeTab ? 0xFFFFFFFF : UiStyle.TEXT);
        }
    }

    /** 动态「下一步」提示（1.11.0）：按玩家当前状态算最该做的一件事。 */
    private Component nextStepComponent(PlayerPathData data, AeonPath path) {
        QuestData quest = ClientPathCache.quest();
        if (quest == null) {
            return null;
        }
        if (quest.attainedStage >= 5) {
            return Component.translatable("gui.aeonpaths.path.next_max");
        }
        int nextStage = quest.attainedStage + 1;
        TrialData trialData = ClientPathCache.trial();
        if (trialData != null && trialData.hasActive() && trialData.activeStage == nextStage) {
            return Component.translatable("gui.aeonpaths.path.next_trial_active");
        }
        int need = PathStage.byIndex(nextStage).minDepth();
        if (data.resonance >= need) {
            return Component.translatable("gui.aeonpaths.path.next_trial");
        }
        PathQuest q = PathQuest.at(path, quest.questIndex);
        if (q != null && quest.attainedStage >= q.minStage()) {
            return Component.translatable("gui.aeonpaths.path.next_quest",
                    Component.translatable(q.nameKey()));
        }
        return Component.translatable("gui.aeonpaths.path.next_behavior", need - data.resonance);
    }

    private void renderOverview(GuiGraphics graphics, PlayerPathData data, AeonPath path) {
        int x = contentX();
        int y = contentY();
        QuestData quest = ClientPathCache.quest();
        Component nextStep = nextStepComponent(data, path);
        if (nextStep != null) {
            graphics.drawString(this.font,
                    Component.translatable("gui.aeonpaths.path.next_step", nextStep),
                    x, y, UiStyle.GOLD_BRIGHT);
            y += 15;
        }
        graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.growth"), x, y, UiStyle.GOLD_BRIGHT);
        y += 13;
        if (quest != null) {
            PathQuest currentQuest = PathQuest.at(path, quest.questIndex);
            if (currentQuest == null) {
                graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.quest_all_done"),
                        x, y, 0xFF9BE29B);
            } else if (quest.attainedStage < currentQuest.minStage()) {
                graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.quest_locked",
                        Component.translatable(currentQuest.nameKey()),
                        Component.translatable(PathStage.byIndex(currentQuest.minStage()).nameKey())),
                        x, y, UiStyle.TEXT_DIM);
            } else {
                graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.quest_current",
                        Component.translatable(currentQuest.nameKey()),
                        Component.translatable(currentQuest.objective().translationKey()),
                        quest.questProgress, currentQuest.target(),
                        currentQuest.rewardResonance(),
                        Component.translatable(path.resourceKey()), currentQuest.rewardResource()),
                        x, y, UiStyle.TEXT);
            }
            y += 12;
            if (quest.attainedStage >= 5) {
                graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.stage_max"),
                        x, y, UiStyle.TEXT);
                y += 12;
            }
        }
        EventData eventData = ClientPathCache.event();
        long gameTime = Minecraft.getInstance().level != null ? Minecraft.getInstance().level.getGameTime() : 0;
        if (eventData != null && eventData.gazeBuffUntil > gameTime) {
            graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.gaze_buff",
                    (eventData.gazeBuffUntil - gameTime + 19) / 20), x, y, UiStyle.GOLD_BRIGHT);
            y += 12;
        }
        if (data.isInTransfer()) {
            AeonPath target = data.transferTarget().orElse(null);
            if (target != null) {
                if (data.transferState == PlayerPathData.TRANSFER_FAREWELL) {
                    graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.transfer_farewell",
                            Component.translatable(target.nameKey())), x, y, UiStyle.GOLD_BRIGHT);
                } else {
                    int targetCount = data.transferState == PlayerPathData.TRANSFER_UNDERSTANDING
                            ? target.understandingCount() : target.transferTrialCount();
                    if (eventData != null) {
                        targetCount *= eventData.transferCountMultiplier(data.currentPathId);
                    }
                    graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.transfer",
                            Component.translatable(target.nameKey()),
                            Component.translatable("transfer_phase.aeonpaths." + data.transferState),
                            Component.translatable(target.objective().translationKey()),
                            data.transferProgress, targetCount), x, y, UiStyle.GOLD_BRIGHT);
                }
                y += 12;
            }
        }
        y += 6;
        graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.overview_hint"),
                x, y, UiStyle.TEXT_DIM);
        // 共鸣怎么涨（1.11.0）：把来源逐条摆明，带玩家自己的进度数字
        y += 16;
        graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.resonance_how"),
                x, y, UiStyle.GOLD_BRIGHT);
        y += 12;
        ExplorationData exploration = ClientPathCache.exploration();
        int behaviorCount = exploration != null
                ? exploration.behaviorCounts.getOrDefault(path.objective().id(), 0) : 0;
        graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.resonance_how_behavior",
                Component.translatable(path.objective().translationKey()), behaviorCount),
                x, y, UiStyle.TEXT);
        y += 11;
        if (quest != null) {
            PathQuest currentQuest = PathQuest.at(path, quest.questIndex);
            if (currentQuest != null) {
                graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.resonance_how_quest",
                        currentQuest.rewardResonance(), currentQuest.rewardResource(),
                        Component.translatable(path.resourceKey())), x, y, UiStyle.TEXT);
                y += 11;
            }
            if (quest.attainedStage < 5) {
                int need = PathStage.byIndex(quest.attainedStage + 1).minDepth();
                graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.resonance_how_trial"),
                        x, y, UiStyle.TEXT);
                y += 11;
                graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.resonance_how_next",
                        Math.max(0, need - data.resonance),
                        Component.translatable(PathStage.byIndex(quest.attainedStage + 1).nameKey())),
                        x, y, UiStyle.TEXT_DIM);
            }
        }
    }

    /**
     * 权能页签（1.11.0 改版）：左侧扁平列表（图标+名称+状态，可滚轮滚动），
     * 右侧固定详情区显示悬停/选中权能的完整说明与按键；点击列表行释放权能。
     * 不再用卡片格——用户反馈像卡牌游戏且卡片压住边框。
     */
    private void renderAbilities(GuiGraphics graphics, PlayerPathData data, AeonPath path,
                                 int mouseX, int mouseY) {
        List<PathAbility> abilities = PathAbility.ofPath(path);
        PathStage stage = data.stage();
        long gameTime = Minecraft.getInstance().level != null ? Minecraft.getInstance().level.getGameTime() : 0;
        EventData abilityEvent = ClientPathCache.event();
        boolean emissary = abilityEvent != null && abilityEvent.hasGaze(path.id());
        boolean empowered = abilityEvent != null && abilityEvent.gazeBuffUntil > gameTime;
        int listX = contentX();
        int listW = 214;
        int listY = contentY() + 2;
        int maxScroll = Math.max(0, abilities.size() - ROWS_VISIBLE);
        abilityScroll = Math.max(0, Math.min(abilityScroll, maxScroll));
        if (selectedAbility >= abilities.size()) {
            selectedAbility = 0;
        }
        int detailIndex = selectedAbility;
        for (int vi = 0; vi < Math.min(ROWS_VISIBLE, abilities.size() - abilityScroll); vi++) {
            int i = abilityScroll + vi;
            PathAbility ability = abilities.get(i);
            int ry = listY + vi * ROW_H;
            boolean unlocked = stage.index() >= ability.minStage()
                    && (!ability.emissaryOnly() || emissary);
            boolean transcended = emissary && !ability.emissaryOnly();
            boolean hovered = mouseX >= listX && mouseX < listX + listW
                    && mouseY >= ry && mouseY < ry + ROW_H;
            if (hovered) {
                detailIndex = i;
            }
            if (hovered || i == selectedAbility) {
                graphics.fill(listX, ry, listX + listW, ry + ROW_H - 3,
                        i == selectedAbility ? UiStyle.CARD_BG_HOVER : 0x88131B3D);
            }
            graphics.fill(listX, ry, listX + 2, ry + ROW_H - 3,
                    unlocked && !transcended ? path.color() : 0xFF3A4568);
            graphics.blit(UiStyle.icon(ability), listX + 6, ry + 2, 0, 0, 18, 18, 18, 18);
            if (!unlocked || transcended) {
                graphics.fill(listX + 6, ry + 2, listX + 24, ry + 20, 0xB005070F);
            }
            int nameColor = transcended || !unlocked ? UiStyle.LOCKED : UiStyle.TEXT;
            Component shortState;
            if (ability.isPassive()) {
                shortState = Component.translatable("gui.aeonpaths.ability.passive_short");
            } else if (transcended) {
                shortState = Component.translatable("gui.aeonpaths.ability.transcended");
            } else if (!unlocked) {
                shortState = Component.translatable(PathStage.byIndex(ability.minStage()).nameKey());
            } else {
                long readyAt = data.ability.cooldowns.getOrDefault(ability.id(), 0L);
                shortState = gameTime < readyAt
                        ? Component.translatable("gui.aeonpaths.ability.cooldown_short",
                                (readyAt - gameTime + 19) / 20)
                        : Component.translatable("gui.aeonpaths.ability.ready");
            }
            int sw = this.font.width(shortState);
            // 名称按可用宽度截断，避免与右侧状态文字重叠
            int nameMaxW = Math.max(30, listW - 30 - sw - 14);
            String clippedName = this.font.plainSubstrByWidth(
                    Component.translatable(ability.nameKey()).getString(), nameMaxW);
            graphics.drawString(this.font, clippedName, listX + 30, ry + 7, nameColor);
            graphics.drawString(this.font, shortState, listX + listW - 6 - sw, ry + 7,
                    unlocked && !transcended ? UiStyle.TEXT_DIM : UiStyle.LOCKED);
        }
        if (maxScroll > 0) {
            graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.records_scroll"),
                    listX, listY + ROWS_VISIBLE * ROW_H + 2, UiStyle.TEXT_DIM);
        }
        // 右侧详情区
        if (detailIndex < abilities.size()) {
            PathAbility ability = abilities.get(detailIndex);
            int dx = contentX() + listW + 12;
            int dw = contentW() - listW - 12;
            int dy = listY;
            boolean unlocked = stage.index() >= ability.minStage()
                    && (!ability.emissaryOnly() || emissary);
            graphics.blit(UiStyle.icon(ability), dx, dy, 0, 0, 40, 40, 40, 40);
            if (!unlocked) {
                graphics.fill(dx, dy, dx + 40, dy + 40, 0xB005070F);
            }
            graphics.drawString(this.font, Component.translatable(ability.nameKey()),
                    dx + 48, dy + 4, unlocked ? 0xFFFFFFFF : UiStyle.LOCKED, true);
            // 状态/按键行按详情区宽度截断，不溢出边框
            String stateText = this.font.plainSubstrByWidth(
                    abilityState(ability, data, stage, emissary, empowered, gameTime, path).getString(),
                    dw - 48);
            graphics.drawString(this.font, stateText, dx + 48, dy + 18, UiStyle.TEXT_DIM);
            if (!ability.isPassive()) {
                String keyText = this.font.plainSubstrByWidth(
                        Component.translatable("gui.aeonpaths.path.ability_key",
                                com.aeonpaths.client.AbilityKeyBindings.displayName(
                                        com.aeonpaths.client.AbilityKeyBindings.getKey(ability))).getString(),
                        dw - 48);
                graphics.drawString(this.font, keyText, dx + 48, dy + 30, UiStyle.TEXT_DIM);
            }
            dy += 50;
            graphics.drawWordWrap(this.font, Component.translatable(ability.descKey()),
                    dx, dy, dw, 0xFFDDDDDD);
            if (!ability.isPassive() && unlocked
                    && !(emissary && !ability.emissaryOnly())) {
                dy += this.font.split(Component.translatable(ability.descKey()), dw).size() * 9 + 6;
                graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.ability_cast_hint"),
                        dx, dy, UiStyle.GOLD_BRIGHT);
            }
        }
    }

    private Component abilityState(PathAbility ability, PlayerPathData data, PathStage stage,
                                   boolean emissary, boolean empowered, long gameTime, AeonPath path) {
        boolean unlocked = stage.index() >= ability.minStage()
                && (!ability.emissaryOnly() || emissary);
        if (emissary && !ability.emissaryOnly()) {
            return Component.translatable("gui.aeonpaths.ability.transcended");
        }
        if (ability.emissaryOnly() && !emissary) {
            return Component.translatable("gui.aeonpaths.ability.emissary_locked");
        }
        if (ability.isPassive()) {
            return Component.translatable("gui.aeonpaths.ability.passive");
        }
        if (!unlocked) {
            return Component.translatable("gui.aeonpaths.ability.locked",
                    Component.translatable("stage.aeonpaths." + ability.minStage()));
        }
        long readyAt = data.ability.cooldowns.getOrDefault(ability.id(), 0L);
        if (gameTime < readyAt) {
            return Component.translatable("gui.aeonpaths.ability.cooldown", (readyAt - gameTime + 19) / 20);
        }
        int shownLoad = empowered ? Math.max(1, ability.loadCost() / 2) : ability.loadCost();
        int shownRes = ability.resourceCost() <= 0 ? 0
                : (empowered ? Math.max(1, ability.resourceCost() / 2) : ability.resourceCost());
        return Component.translatable("gui.aeonpaths.ability.cost",
                shownLoad, Component.translatable(path.resourceKey()), shownRes, ability.cooldownSeconds());
    }

    private void renderTrials(GuiGraphics graphics, PlayerPathData data, AeonPath path) {
        int x = contentX();
        int y = contentY();
        QuestData quest = ClientPathCache.quest();
        graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.growth"), x, y, UiStyle.GOLD_BRIGHT);
        y += 13;
        if (quest == null) {
            return;
        }
        if (quest.attainedStage >= 5) {
            graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.stage_max"), x, y, UiStyle.TEXT);
            return;
        }
        int nextStage = quest.attainedStage + 1;
        TrialData trialData = ClientPathCache.trial();
        Optional<TrialDefinition> trialDef = TrialDefinitions.find(path, nextStage);
        if (trialDef.isPresent() && trialData != null) {
            TrialDefinition def = trialDef.get();
            // 试炼介绍与要求（1.11.0）：先讲清这场试炼是什么、门槛多少、过了有什么
            graphics.drawWordWrap(this.font, Component.translatable(def.descKey()),
                    x, y, contentW(), UiStyle.TEXT_DIM);
            y += this.font.split(Component.translatable(def.descKey()), contentW()).size() * 9 + 4;
            int needDepth = PathStage.byIndex(nextStage).minDepth();
            boolean met = data.resonance >= needDepth;
            graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.trial_req",
                    needDepth, data.resonance), x, y, met ? 0xFF9BE29B : 0xFFE08A8A);
            y += 11;
            graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.trial_reward",
                    Component.translatable(PathStage.byIndex(nextStage).nameKey())), x, y, UiStyle.TEXT);
            y += 14;
            if (trialData.isTrialDone(nextStage)) {
                graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.stage_trial_done",
                        Component.translatable(PathStage.byIndex(nextStage).nameKey()),
                        PathStage.byIndex(nextStage).minDepth()), x, y, 0xFF9BE29B);
                y += 11;
            } else if (trialData.hasActive() && trialData.activeStage == nextStage) {
                graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.trial_active",
                        Component.translatable(def.nameKey()),
                        Component.translatable(PathStage.byIndex(nextStage).nameKey())), x, y, path.color());
                y += 11;
                for (int i = 0; i < def.stepCount(); i++) {
                    boolean done = trialData.isStepDone(i);
                    boolean current = i == trialData.activeStep;
                    String mark = done ? "✓" : current ? "▶" : "·";
                    int color = done ? 0xFF9BE29B : current ? 0xFFFFFFFF : 0xFF888888;
                    graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.trial_step",
                            mark, Component.translatable(def.stepNameKey(i))), x + 6, y, color);
                    y += 11;
                    if (current) {
                        graphics.drawWordWrap(this.font, Component.translatable(def.stepObjectiveKey(i)),
                                x + 16, y, contentW() - 16, 0xFFBFD9EA);
                        y += 11;
                    }
                }
            } else {
                graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.trial_available",
                        Component.translatable(def.nameKey()),
                        Component.translatable(PathStage.byIndex(nextStage).nameKey()),
                        PathStage.byIndex(nextStage).minDepth()), x, y, UiStyle.TEXT);
                y += 11;
            }
        } else if (trialData != null && trialData.isTrialDone(nextStage)) {
            graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.stage_trial_done",
                    Component.translatable(PathStage.byIndex(nextStage).nameKey()),
                    PathStage.byIndex(nextStage).minDepth()), x, y, 0xFF9BE29B);
            y += 11;
        } else {
            graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.stage_trial",
                    Component.translatable(PathStage.byIndex(nextStage).nameKey()),
                    Component.translatable(path.objective().translationKey()),
                    quest.trialProgress, path.stageTrialCount(nextStage)), x, y, UiStyle.TEXT);
            y += 11;
        }
        y += 4;
        PathQuest currentQuest = PathQuest.at(path, quest.questIndex);
        if (currentQuest == null) {
            graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.quest_all_done"),
                    x, y, 0xFF9BE29B);
        } else if (quest.attainedStage < currentQuest.minStage()) {
            graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.quest_locked",
                    Component.translatable(currentQuest.nameKey()),
                    Component.translatable(PathStage.byIndex(currentQuest.minStage()).nameKey())),
                    x, y, UiStyle.TEXT_DIM);
        } else {
            graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.quest_current",
                    Component.translatable(currentQuest.nameKey()),
                    Component.translatable(currentQuest.objective().translationKey()),
                    quest.questProgress, currentQuest.target(),
                    currentQuest.rewardResonance(),
                    Component.translatable(path.resourceKey()), currentQuest.rewardResource()),
                    x, y, UiStyle.TEXT);
        }
    }

    /** 记录页签：行为统计 + 注视记录 + 事件 + 历史印记，可滚轮滚动。 */
    private void renderRecords(GuiGraphics graphics, PlayerPathData data, AeonPath path) {
        record Line(Component text, int color) {
        }
        List<Line> lines = new ArrayList<>();
        lines.add(new Line(Component.translatable("gui.aeonpaths.path.behavior"), UiStyle.GOLD_BRIGHT));
        ExplorationData exploration = ClientPathCache.exploration();
        boolean anyBehavior = false;
        if (exploration != null) {
            for (ObjectiveType type : ObjectiveType.values()) {
                int count = exploration.behaviorCounts.getOrDefault(type.id(), 0);
                if (count > 0) {
                    anyBehavior = true;
                    lines.add(new Line(Component.translatable("gui.aeonpaths.path.behavior_entry",
                            Component.translatable(type.translationKey()), count), UiStyle.TEXT));
                }
            }
        }
        if (!anyBehavior) {
            lines.add(new Line(Component.translatable("gui.aeonpaths.path.behavior_none"), UiStyle.TEXT_DIM));
        }
        lines.add(new Line(Component.empty(), 0));
        lines.add(new Line(Component.translatable("gui.aeonpaths.path.events"), UiStyle.GOLD_BRIGHT));
        EventData eventData = ClientPathCache.event();
        if (eventData != null) {
            long gazeMillis = eventData.gazeMillis(path.id());
            if (gazeMillis > 0) {
                lines.add(new Line(Component.translatable("gui.aeonpaths.path.gazed_title"), path.color()));
                lines.add(new Line(Component.translatable("gui.aeonpaths.path.gaze_record",
                        Component.translatable(path.aeonKey()),
                        new java.text.SimpleDateFormat("yyyy-MM-dd").format(new java.util.Date(gazeMillis))),
                        UiStyle.TEXT));
                if (eventData.gazeTrialDone) {
                    lines.add(new Line(Component.translatable("gui.aeonpaths.path.gaze_trial_done"), 0xFF9BE29B));
                } else {
                    lines.add(new Line(Component.translatable("gui.aeonpaths.path.gaze_trial",
                            Component.translatable(path.objective().translationKey()),
                            eventData.gazeTrialProgress, path.stageTrialCount(5) * 2), UiStyle.TEXT));
                }
            } else {
                QuestData quest = ClientPathCache.quest();
                if (quest != null && quest.attainedStage >= 5 && eventData.grandActDone
                        && exploration != null
                        && exploration.behaviorCounts.getOrDefault(path.objective().id(), 0) >= 300) {
                    lines.add(new Line(Component.translatable("gui.aeonpaths.path.gaze_eligible"), 0xFFBFD9EA));
                }
            }
            if (eventData.events.isEmpty()) {
                lines.add(new Line(Component.translatable("gui.aeonpaths.path.events_none"), UiStyle.TEXT_DIM));
            } else {
                for (int i = eventData.events.size() - 1; i >= 0; i--) {
                    String[] parts = eventData.events.get(i).split(";");
                    if (parts.length < 3) {
                        continue;
                    }
                    AeonPath eventPath = AeonPath.byId(parts[1]).orElse(path);
                    long millis;
                    try {
                        millis = Long.parseLong(parts[2]);
                    } catch (NumberFormatException e) {
                        millis = 0;
                    }
                    lines.add(new Line(Component.translatable("gui.aeonpaths.path.event_entry",
                            Component.translatable("event.aeonpaths." + parts[0]),
                            Component.translatable(eventPath.nameKey()),
                            new java.text.SimpleDateFormat("yyyy-MM-dd").format(new java.util.Date(millis))),
                            UiStyle.TEXT));
                }
            }
        }
        if (!data.history.isEmpty()) {
            lines.add(new Line(Component.empty(), 0));
            lines.add(new Line(Component.translatable("gui.aeonpaths.path.history"), UiStyle.GOLD_BRIGHT));
            for (int i = data.history.size() - 1; i >= 0; i--) {
                PlayerPathData.HistoryEntry entry = data.history.get(i);
                AeonPath past = AeonPath.byId(entry.pathId()).orElse(null);
                if (past == null) {
                    continue;
                }
                lines.add(new Line(Component.translatable("gui.aeonpaths.path.history_entry",
                        Component.translatable(past.nameKey()),
                        Component.translatable(PathStage.byIndex(entry.maxStage()).nameKey())),
                        past.color()));
            }
        }
        int maxLines = 15;
        int maxScroll = Math.max(0, lines.size() - maxLines);
        recordsScroll = Math.max(0, Math.min(recordsScroll, maxScroll));
        int x = contentX();
        int y = contentY();
        for (int i = recordsScroll; i < Math.min(lines.size(), recordsScroll + maxLines); i++) {
            Line line = lines.get(i);
            if (!line.text().getString().isEmpty()) {
                graphics.drawString(this.font, line.text(), x, y, line.color());
            }
            y += 11;
        }
        if (maxScroll > 0) {
            graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.records_scroll"),
                    x, panelY() + PANEL_H - 44, UiStyle.TEXT_DIM);
        }
    }

    /** 指南页签（1.11.0）：玩法循环/共鸣/权能/试炼/转锚/注视的完整说明 + 动态下一步，可滚动。 */
    private void renderGuide(GuiGraphics graphics, PlayerPathData data, AeonPath path) {
        record GLine(Component text, int color) {
        }
        List<GLine> lines = new ArrayList<>();
        Component next = nextStepComponent(data, path);
        if (next != null) {
            lines.add(new GLine(Component.translatable("gui.aeonpaths.path.next_step", next),
                    UiStyle.GOLD_BRIGHT));
            lines.add(new GLine(Component.empty(), 0));
        }
        String[][] sections = {
                {"gui.aeonpaths.guide.loop_title", "gui.aeonpaths.guide.loop"},
                {"gui.aeonpaths.guide.resonance_title", "gui.aeonpaths.guide.resonance"},
                {"gui.aeonpaths.guide.abilities_title", "gui.aeonpaths.guide.abilities"},
                {"gui.aeonpaths.guide.trial_title", "gui.aeonpaths.guide.trial"},
                {"gui.aeonpaths.guide.transfer_title", "gui.aeonpaths.guide.transfer"},
                {"gui.aeonpaths.guide.gaze_title", "gui.aeonpaths.guide.gaze"},
        };
        for (String[] section : sections) {
            lines.add(new GLine(Component.translatable(section[0]), UiStyle.GOLD_BRIGHT));
            for (net.minecraft.network.chat.FormattedText line : this.font.getSplitter().splitLines(
                    Component.translatable(section[1]), contentW(), net.minecraft.network.chat.Style.EMPTY)) {
                lines.add(new GLine(Component.literal(line.getString()), UiStyle.TEXT));
            }
            lines.add(new GLine(Component.empty(), 0));
        }
        int maxLines = 16;
        int maxScroll = Math.max(0, lines.size() - maxLines);
        guideScroll = Math.max(0, Math.min(guideScroll, maxScroll));
        int x = contentX();
        int y = contentY();
        for (int i = guideScroll; i < Math.min(lines.size(), guideScroll + maxLines); i++) {
            GLine line = lines.get(i);
            if (!line.text().getString().isEmpty()) {
                graphics.drawString(this.font, line.text(), x, y, line.color());
            }
            y += 11;
        }
        if (maxScroll > 0) {
            graphics.drawString(this.font, Component.translatable("gui.aeonpaths.path.records_scroll"),
                    x, panelY() + PANEL_H - 44, UiStyle.TEXT_DIM);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        mouseX /= fitScale();
        mouseY /= fitScale();
        if (button == 0) {
            PlayerPathData data = ClientPathCache.current();
            if (data != null && data.isAnchored()) {
                for (int i = 0; i < 5; i++) {
                    int x = tabX(i);
                    int y = tabY();
                    if (mouseX >= x && mouseX < x + TAB_W && mouseY >= y && mouseY < y + TAB_H) {
                        if (i != tab) {
                            tab = i;
                            trialAbandonArmed = false;
                            rebuildWidgets();
                        }
                        return true;
                    }
                }
                if (tab == 1) {
                    AeonPath path = data.currentPath().orElse(null);
                    if (path != null && tryCastAt(data, path, mouseX, mouseY)) {
                        return true;
                    }
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private boolean tryCastAt(PlayerPathData data, AeonPath path, double mouseX, double mouseY) {
        List<PathAbility> abilities = PathAbility.ofPath(path);
        EventData abilityEvent = ClientPathCache.event();
        boolean emissary = abilityEvent != null && abilityEvent.hasGaze(path.id());
        int listX = contentX();
        int listW = 214;
        int listY = contentY() + 2;
        for (int vi = 0; vi < Math.min(ROWS_VISIBLE, abilities.size() - abilityScroll); vi++) {
            int i = abilityScroll + vi;
            int ry = listY + vi * ROW_H;
            if (mouseX >= listX && mouseX < listX + listW && mouseY >= ry && mouseY < ry + ROW_H) {
                selectedAbility = i;
                PathAbility ability = abilities.get(i);
                boolean unlocked = data.stage().index() >= ability.minStage()
                        && (!ability.emissaryOnly() || emissary);
                boolean transcended = emissary && !ability.emissaryOnly();
                if (!ability.isPassive() && unlocked && !transcended) {
                    PacketDistributor.sendToServer(new ModPayloads.CastAbilityPayload(ability.id()));
                }
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        return super.mouseReleased(mouseX / fitScale(), mouseY / fitScale(), button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        mouseX /= fitScale();
        mouseY /= fitScale();
        if (tab == 1) {
            abilityScroll -= (int) Math.signum(scrollY);
            if (abilityScroll < 0) {
                abilityScroll = 0;
            }
            return true;
        }
        if (tab == 3) {
            recordsScroll -= (int) Math.signum(scrollY);
            if (recordsScroll < 0) {
                recordsScroll = 0;
            }
            return true;
        }
        if (tab == 4) {
            guideScroll -= (int) Math.signum(scrollY);
            if (guideScroll < 0) {
                guideScroll = 0;
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
