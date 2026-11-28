package com.mentalfrostbyte.jello.module.impl.gui.jello;

import com.mentalfrostbyte.jello.event.impl.game.render.EventRender2DOffset;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRenderGUI;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.impl.gui.jello.ActiveMods;
import com.mentalfrostbyte.jello.util.game.render.BlurEngine;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mojang.blaze3d.matrix.MatrixStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.AbstractGui;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.scoreboard.Score;
import net.minecraft.scoreboard.ScoreObjective;
import net.minecraft.scoreboard.ScorePlayerTeam;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.StringTextComponent;
import net.minecraft.util.text.TextFormatting;
import team.sdhq.eventBus.annotations.EventTarget;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

   
                                                                                             
                                                                   
   
public class ScoreboardHUD extends Module {
    private int blurX;
    private int blurY;
    private int blurW;
    private int blurH;
    private boolean hasLayout;

    public ScoreboardHUD() {
        super(ModuleCategory.GUI, "Scoreboard", "Vanilla scoreboard with blurred background");
        this.registerSetting(new BooleanSetting("Blur", "Blur the world behind the scoreboard", true));
        this.registerSetting(new BooleanSetting("Hide Title", "Hide the objective title", false));
        this.registerSetting(new BooleanSetting("Hide Number", "Hide score values", false));
    }

    @EventTarget
    public void onRenderGui(EventRenderGUI event) {
        if (this.isEnabled() && event.pre && Minecraft.getInstance().world != null) {
            event.cancelled = true;
        }
    }

    @EventTarget
    public void onRender3D(EventRender3D event) {
        if (!this.shouldRender() || !this.getBooleanValueFromSettingName("Blur")) {
            return;
        }

        this.layout();
        if (this.hasLayout) {
            BlurEngine.drawBlur(this.blurX, this.blurY, this.blurW, this.blurH);
        }
    }

    @EventTarget
    public void onRender2D(EventRender2DOffset event) {
        if (!this.shouldRender()) {
            return;
        }

        this.layout();
        if (!this.hasLayout) {
            return;
        }

        boolean blur = this.getBooleanValueFromSettingName("Blur") && BlurEngine.frameBuff != null;
        if (blur) {
            RenderUtil.drawSampledBlur(this.blurX, this.blurY, this.blurW, this.blurH);
        }

        Minecraft mc = Minecraft.getInstance();
        FontRenderer font = mc.fontRenderer;
        MatrixStack matrices = new MatrixStack();
        Scoreboard scoreboard = mc.world.getScoreboard();
        ScoreObjective objective = scoreboard.getObjectiveInDisplaySlot(1);
        List<Score> scores = this.collectScores(scoreboard, objective);
        boolean hideTitle = this.getBooleanValueFromSettingName("Hide Title");
        boolean hideNumber = this.getBooleanValueFromSettingName("Hide Number");

        int titleWidth = font.getStringPropertyWidth(objective.getDisplayName());
        int width = hideTitle ? 0 : titleWidth;
        int colonWidth = font.getStringWidth(": ");

        List<ITextComponent> names = new ArrayList<>();
        for (Score score : scores) {
            ScorePlayerTeam team = scoreboard.getPlayersTeam(score.getPlayerName());
            ITextComponent name = ScorePlayerTeam.func_237500_a_(team, new StringTextComponent(score.getPlayerName()));
            names.add(name);
            int lineWidth = font.getStringPropertyWidth(name) + colonWidth;
            if (!hideNumber) {
                lineWidth += font.getStringWidth(Integer.toString(score.getScorePoints()));
            }
            width = Math.max(width, lineWidth);
        }

        int lineCount = scores.size();
        int totalHeight = lineCount * 9;
        int bottom = mc.getMainWindow().getScaledHeight() / 2 + totalHeight / 3;
        int left = mc.getMainWindow().getScaledWidth() - width - 3;
        int right = mc.getMainWindow().getScaledWidth() - 1;
        int backgroundAlpha = mc.gameSettings.getTextBackgroundColor(0.3F);
        int titleAlpha = mc.gameSettings.getTextBackgroundColor(0.4F);

        float guiScale = (float) mc.getMainWindow().getGuiScaleFactor();
        matrices.scale(guiScale, guiScale, 1.0F);
                                                                                             
        if (ActiveMods.getCurrentScoreboardOffset() != 0) {
            matrices.translate(0.0F, (float) ActiveMods.getCurrentScoreboardOffset(), 0.0F);
        }

        int lineIndex = 0;
        for (Score score : scores) {
            lineIndex++;
            ITextComponent name = names.get(lineIndex - 1);
            int lineY = bottom - lineIndex * 9;
            AbstractGui.fill(matrices, left - 2, lineY, right, lineY + 9, backgroundAlpha);
            font.drawString(matrices, name.getString(), (float) left, (float) lineY, -1);

            if (!hideNumber) {
                String value = TextFormatting.RED + "" + score.getScorePoints();
                font.drawString(matrices, value,
                        (float) (right - font.getStringWidth(value)), (float) lineY, -1);
            }

            if (lineIndex == lineCount && !hideTitle) {
                AbstractGui.fill(matrices, left - 2, lineY - 10, right, lineY, titleAlpha);
                AbstractGui.fill(matrices, left - 2, lineY - 1, right, lineY, backgroundAlpha);
                font.func_243248_b(matrices, objective.getDisplayName(),
                        (float) (left + width / 2 - titleWidth / 2), (float) (lineY - 9), -1);
            }
        }
    }

    private List<Score> collectScores(Scoreboard scoreboard, ScoreObjective objective) {
        Collection<Score> all = scoreboard.getSortedScores(objective);
        List<Score> visible = new ArrayList<>();
        for (Score score : all) {
            if (score.getPlayerName() != null && !score.getPlayerName().startsWith("#")) {
                visible.add(score);
            }
        }
        if (visible.size() > 15) {
            return new ArrayList<>(visible.subList(visible.size() - 15, visible.size()));
        }
        return visible;
    }

    private boolean shouldRender() {
        Minecraft mc = Minecraft.getInstance();
        return this.isEnabled() && mc.player != null && mc.world != null && !mc.gameSettings.hideGUI
                && mc.world.getScoreboard().getObjectiveInDisplaySlot(1) != null;
    }

    private void layout() {
        Minecraft mc = Minecraft.getInstance();
        Scoreboard scoreboard = mc.world.getScoreboard();
        ScoreObjective objective = scoreboard.getObjectiveInDisplaySlot(1);
        FontRenderer font = mc.fontRenderer;
        List<Score> scores = this.collectScores(scoreboard, objective);
        boolean hideTitle = this.getBooleanValueFromSettingName("Hide Title");
        boolean hideNumber = this.getBooleanValueFromSettingName("Hide Number");

        int width = hideTitle ? 0 : font.getStringPropertyWidth(objective.getDisplayName());
        for (Score score : scores) {
            ScorePlayerTeam team = scoreboard.getPlayersTeam(score.getPlayerName());
            ITextComponent name = ScorePlayerTeam.func_237500_a_(team, new StringTextComponent(score.getPlayerName()));
            int lineWidth = font.getStringPropertyWidth(name) + font.getStringWidth(": ");
            if (!hideNumber) {
                lineWidth += font.getStringWidth(Integer.toString(score.getScorePoints()));
            }
            width = Math.max(width, lineWidth);
        }

        int lineCount = scores.size();
        int totalHeight = lineCount * 9;
        int bottom = mc.getMainWindow().getScaledHeight() / 2 + totalHeight / 3;
        int left = mc.getMainWindow().getScaledWidth() - width - 3;
        int right = mc.getMainWindow().getScaledWidth() - 1;
        int top = bottom - lineCount * 9 - (hideTitle ? 0 : 10);

        this.blurX = this.toWindowX(left - 2);
        this.blurY = this.toWindowY(Math.max(0, top - 1)) + this.toWindowOffset(ActiveMods.getCurrentScoreboardOffset());
        this.blurW = Math.max(1, this.toWindowX(right) - this.blurX);
        this.blurH = Math.max(1, this.toWindowY(bottom) - this.toWindowY(Math.max(0, top - 1)));
        this.hasLayout = true;
    }

    private int toWindowX(int guiX) {
        Minecraft mc = Minecraft.getInstance();
        return (int) ((float) guiX * mc.getMainWindow().getGuiScaleFactor()
                / Math.max(1.0F, com.mentalfrostbyte.jello.managers.GuiManager.scaleFactor));
    }

    private int toWindowY(int guiY) {
        Minecraft mc = Minecraft.getInstance();
        return (int) ((float) guiY * mc.getMainWindow().getGuiScaleFactor()
                / Math.max(1.0F, com.mentalfrostbyte.jello.managers.GuiManager.scaleFactor));
    }

    private int toWindowOffset(int guiOffset) {
        Minecraft mc = Minecraft.getInstance();
        return (int) ((float) guiOffset * mc.getMainWindow().getGuiScaleFactor()
                / Math.max(1.0F, com.mentalfrostbyte.jello.managers.GuiManager.scaleFactor));
    }
}
