package net.minecraft.client.gui;

import com.google.common.collect.Lists;
import com.google.common.collect.Queues;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRenderChat;
import com.mentalfrostbyte.jello.managers.GuiManager;
import com.mentalfrostbyte.jello.module.impl.gui.jello.Chat;
import com.mentalfrostbyte.jello.managers.util.chat.ChatChannel;
import com.mentalfrostbyte.jello.managers.util.chat.ChatMessage;
import com.mentalfrostbyte.jello.managers.util.chat.ChatService;
import com.mentalfrostbyte.jello.util.client.chat.ChatFilterBar;
import com.mentalfrostbyte.jello.util.client.chat.ChatFilterState;
import com.mentalfrostbyte.jello.util.game.render.BlurEngine;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mojang.blaze3d.matrix.MatrixStack;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.MainWindow;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.ChatScreen;
import net.minecraft.entity.player.ChatVisibility;
import net.minecraft.util.IReorderingProcessor;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.StringTextComponent;
import net.minecraft.util.text.Style;
import net.minecraft.util.text.TranslationTextComponent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import team.sdhq.eventBus.EventBus;

import javax.annotation.Nullable;
import java.util.Deque;
import java.util.List;

public class NewChatGui extends AbstractGui {
    private static final Logger LOGGER = LogManager.getLogger();
    private final Minecraft mc;
    private final List<String> sentMessages = Lists.newArrayList();
    private final List<ChatLine<ITextComponent>> chatLines = Lists.newArrayList();
    private final List<ChatLine<IReorderingProcessor>> drawnChatLines = Lists.newArrayList();
    private final Deque<ITextComponent> queuedMessages = Queues.newArrayDeque();
    private int scrollPos;
    private boolean isScrolled;
    private long field_238490_l_ = 0L;
    private int lastChatWidth = 0;
    private final ChatFilterState chatFilterState = new ChatFilterState();
    private int nextServiceLineId = Integer.MIN_VALUE;

    /** Blurred block of the chat, in framebuffer pixels, as measured on the previous frame. */
    private static int blurBlockX = 0;
    private static int blurBlockY = 0;
    private static int blurBlockWidth = 0;
    private static int blurBlockHeight = 0;
    private static boolean hasBlurBlock = false;

    public NewChatGui(Minecraft mcIn) {
        this.mc = mcIn;
    }

    public void synchronizeFilterState() {
        Chat chatModule = Chat.getInstance();
        this.setGuiChatEnabled(chatModule != null && chatModule.isEnabled());
    }

    public void setGuiChatEnabled(boolean enabled) {
        boolean changed = this.chatFilterState.isGuiEnabled() != enabled;
        this.chatFilterState.setGuiEnabled(enabled);
        if (changed) {
            this.refreshChat();
        }
    }

    public boolean isGuiChatEnabled() {
        return this.chatFilterState.isGuiEnabled();
    }

    public boolean handleFilterBarClick(double mouseX, double mouseY, int button, FontRenderer font, int screenHeight) {
        this.synchronizeFilterState();
        if (!this.chatFilterState.isGuiEnabled()) {
            return false;
        }
        boolean changed = ChatFilterBar.handleClick(this.chatFilterState, mouseX, mouseY, button,
                font, 4, screenHeight - 14, 1.0F);
        if (changed) {
            this.refreshChat();
        }
        return changed;
    }

    public void renderFilterBar(MatrixStack matrix, FontRenderer font, int mouseX, int mouseY, int screenHeight) {
        this.synchronizeFilterState();
        if (!this.chatFilterState.isGuiEnabled()) {
            return;
        }
        Chat chatModule = Chat.getInstance();
        boolean blur = chatModule != null && chatModule.shouldBlur() && BlurEngine.frameBuff != null;
        ChatFilterBar.render(matrix, font, this.chatFilterState, mouseX, mouseY, 4, screenHeight - 14, blur);
    }

    @Nullable
    public String getFilterBarTooltip(FontRenderer font, int mouseX, int mouseY, int screenHeight) {
        this.synchronizeFilterState();
        if (!this.chatFilterState.isGuiEnabled()) {
            return null;
        }
        ChatChannel hovered = ChatFilterBar.hoveredChannel(font, mouseX, mouseY, 4, screenHeight - 14);
        return hovered == null ? null : ChatFilterBar.tooltip(this.chatFilterState, hovered);
    }

    private void drainHudMessages() {
        ChatService service = ChatService.getInstance();
        if (service == null) {
            return;
        }
        for (ChatMessage message : service.drainHudMessages()) {
            if (message == null || message.channel() == null) {
                continue;
            }
            String sender = message.outgoing() ? "You" : message.sender();
            String text = message.text() == null ? "" : message.text();
            StringBuilder line = new StringBuilder("\u00a78[\u00a7b")
                    .append(message.channel().displayName()).append("\u00a78]\u00a7r ");
            if (sender != null && !sender.isBlank()) {
                line.append(sender).append(": ");
            }
            line.append(text);
            this.addChatMessage(new StringTextComponent(line.toString()), this.nextServiceLineId++, message.channel());
        }
    }

    public void func_238492_a_(MatrixStack matrix, int currentTick) {
        this.synchronizeFilterState();
        this.drainHudMessages();
        int chatWidth = this.getChatWidth();

        if (this.lastChatWidth != chatWidth) {
            this.lastChatWidth = chatWidth;
            this.refreshChat();
        }

        if (!this.isChatHidden()) {
            this.clearExpiredChatLines();
            int maxVisibleLines = this.getLineCount();
            int totalChatLines = this.drawnChatLines.size();

            if (totalChatLines > 0) {
                boolean isChatOpen = this.getChatOpen();
                double chatScale = this.getScale();

                int scaledChatWidth = MathHelper.ceil((double) this.getChatWidth() / chatScale);

                RenderSystem.pushMatrix();
                RenderSystem.translatef(2.0F, 8.0F, 0.0F);
                RenderSystem.scaled(chatScale, chatScale, 1.0D);

                Chat chatModule = Chat.getInstance();
                boolean blurChat = chatModule != null && chatModule.shouldBlur() && BlurEngine.frameBuff != null;
                float chatZoom = (float) chatScale;
                float dpiScale = GuiManager.scaleFactor > 0.0F ? GuiManager.scaleFactor : 1.0F;
                int blurLeft = Integer.MAX_VALUE;
                int blurTop = Integer.MAX_VALUE;
                int blurRight = Integer.MIN_VALUE;
                int blurBottom = Integer.MIN_VALUE;

                if (blurChat && hasBlurBlock) {
                    // The 3D pass runs before the chat exists, so it blurs the block measured on the
                    // previous frame, expanded by more than the shader radius. Everything the lines
                    // sample below therefore comes from real blurred pixels.
                    int margin = 80;
                    int x = Math.max(0, (int) Math.floor((blurBlockX - margin) / dpiScale));
                    int y = Math.max(0, (int) Math.floor((blurBlockY - margin) / dpiScale));
                    int right = (int) Math.ceil((blurBlockX + blurBlockWidth + margin) / dpiScale);
                    int bottom = (int) Math.ceil((blurBlockY + blurBlockHeight + margin) / dpiScale);
                    BlurEngine.drawBlur(x, y, Math.max(1, right - x), Math.max(1, bottom - y));
                    BlurEngine.frameBuff.bindFramebufferTexture();
                    RenderSystem.enableBlend();
                    RenderSystem.color4f(1.0F, 1.0F, 1.0F, 1.0F);
                }

                double chatOpacity = this.mc.gameSettings.chatOpacity * (double) 0.9F + (double) 0.1F;
                double backgroundOpacity = this.mc.gameSettings.accessibilityTextBackgroundOpacity;
                double lineHeight = 9.0D * (this.mc.gameSettings.chatLineSpacing + 1.0D);
                double textOffset = -8.0D * (this.mc.gameSettings.chatLineSpacing + 1.0D) + 4.0D * this.mc.gameSettings.chatLineSpacing;
                int renderedLines = 0;

                for (int lineIndex = 0; lineIndex + this.scrollPos < this.drawnChatLines.size() && lineIndex < maxVisibleLines; ++lineIndex) {
                    ChatLine<IReorderingProcessor> chatline = this.drawnChatLines.get(lineIndex + this.scrollPos);

                    if (chatline != null) {
                        int age = currentTick - chatline.getUpdatedCounter();

                        if (age < 200 || isChatOpen) {
                            double lineOpacity = isChatOpen ? 1.0D : getLineBrightness(age);
                            int textAlpha = (int) (255.0D * lineOpacity * chatOpacity);
                            int backgroundAlpha = (int) (255.0D * lineOpacity * backgroundOpacity);
                            ++renderedLines;

                            if (textAlpha > 3) {
                                double yOffset = (double) (-lineIndex) * lineHeight;

                                EventRenderChat eventRenderChat = new EventRenderChat();
                                EventBus.call(eventRenderChat);

                                yOffset += eventRenderChat.getYOffset();

                                if (blurChat) {
                                    // Sample the full-screen blurred frame with the very same matrix
                                    // the line is drawn with: the rectangle is projected to pixels and
                                    // used as the texture region, so it always hugs the text.
                                    float[] cornerA = RenderUtil.projectToPixels(-2.0F, (float) (yOffset - lineHeight));
                                    float[] cornerB = RenderUtil.projectToPixels(
                                            (float) (scaledChatWidth + 4), (float) yOffset);
                                    if (cornerA == null || cornerB == null) {
                                        continue;
                                    }
                                    int pixelX = (int) Math.floor(Math.min(cornerA[0], cornerB[0]));
                                    int pixelY = (int) Math.floor(Math.min(cornerA[1], cornerB[1]));
                                    int pixelWidth = Math.max(1, (int) Math.ceil(Math.max(cornerA[0], cornerB[0])) - pixelX);
                                    int pixelHeight = Math.max(1, (int) Math.ceil(Math.max(cornerA[1], cornerB[1])) - pixelY);
                                    blurLeft = Math.min(blurLeft, pixelX);
                                    blurTop = Math.min(blurTop, pixelY);
                                    blurRight = Math.max(blurRight, pixelX + pixelWidth);
                                    blurBottom = Math.max(blurBottom, pixelY + pixelHeight);
                                    int left = -2;
                                    int top = (int) Math.floor(yOffset - lineHeight);
                                    int width = Math.max(1, (int) Math.ceil(scaledChatWidth + 4) - left);
                                    int height = Math.max(1, (int) Math.ceil(lineHeight));

                                    int fbHeight = this.mc.getMainWindow().getFramebufferHeight();
                                    RenderSystem.color4f(1.0F, 1.0F, 1.0F, 1.0F);
                                    RenderSystem.enableBlend();
                                    RenderSystem.defaultBlendFunc();
                                    // blit() samples the currently bound texture, so bind the blurred
                                    // framebuffer right before drawing the quad.
                                    BlurEngine.frameBuff.bindFramebufferTexture();
                                    // Framebuffer textures have their origin at the bottom, blit expects
                                    // top-left, so the V coordinate is flipped here.
                                    AbstractGui.blit(
                                            matrix,
                                            left,
                                            top,
                                            width,
                                            height,
                                            (float) pixelX,
                                            (float) (fbHeight - (pixelY + pixelHeight)),
                                            pixelWidth,
                                            pixelHeight,
                                            this.mc.getMainWindow().getFramebufferWidth(),
                                            fbHeight
                                    );
                                }

                                matrix.push();
                                matrix.translate(0.0D, 0.0D, 50.0D);

                                if (this.mc.gameSettings.ofChatBackground == 5) {
                                    scaledChatWidth = this.mc.fontRenderer.getStringWidth(chatline.getLineString()) - 2;
                                }

                                if (this.mc.gameSettings.ofChatBackground != 3) {
                                    if (blurChat) {
                                        int tintAlpha = chatModule.keepVanillaBackground()
                                                ? backgroundAlpha
                                                : chatModule.getTintAlpha((float) lineOpacity);
                                        if (tintAlpha > 0) {
                                            fill(matrix, -2, (int) (yOffset - lineHeight), scaledChatWidth + 4, (int) yOffset,
                                                    tintAlpha << 24);
                                        }
                                    } else {
                                        fill(matrix, -2, (int) (yOffset - lineHeight), scaledChatWidth + 4, (int) yOffset,
                                                backgroundAlpha << 24);
                                    }
                                }

                                RenderSystem.enableBlend();
                                matrix.translate(0.0D, 0.0D, 50.0D);

                                /*
                                   +20 would make the text go down, so do -20
                                 */
                                if (!this.mc.gameSettings.ofChatShadow) {
                                    this.mc.fontRenderer.func_238422_b_(matrix, chatline.getLineString(), 0.0F, (float) ((int) (yOffset + textOffset)), 16777215 + (textAlpha << 24));
                                } else {
                                    this.mc.fontRenderer.func_238407_a_(matrix, chatline.getLineString(), 0.0F, (float) ((int) (yOffset + textOffset)), 16777215 + (textAlpha << 24));
                                }

                                RenderSystem.disableAlphaTest();
                                RenderSystem.disableBlend();
                                matrix.pop();
                            }
                        }
                    }
                }

                if (!this.queuedMessages.isEmpty()) {
                    int queueAlpha = (int) (128.0D * chatOpacity);
                    int queueBackgroundAlpha = (int) (255.0D * backgroundOpacity);
                    matrix.push();
                    matrix.translate(0.0D, 0.0D, 50.0D);
                    fill(matrix, -2, 0, scaledChatWidth + 4, 9, queueBackgroundAlpha << 24);
                    RenderSystem.enableBlend();
                    matrix.translate(0.0D, 0.0D, 50.0D);
                    this.mc.fontRenderer.drawText(matrix, new TranslationTextComponent("chat.queue", this.queuedMessages.size()), 0.0F, 1.0F, 16777215 + (queueAlpha << 24));
                    matrix.pop();
                    RenderSystem.disableAlphaTest();
                    RenderSystem.disableBlend();
                }

                if (isChatOpen) {
                    int scrollbarHeight = 9;
                    RenderSystem.translatef(-3.0F, 0.0F, 0.0F);
                    int totalScrollHeight = totalChatLines * scrollbarHeight + totalChatLines;
                    int visibleScrollHeight = renderedLines * scrollbarHeight + renderedLines;
                    int scrollBarTop = this.scrollPos * visibleScrollHeight / totalChatLines;
                    int scrollBarHeight = visibleScrollHeight * visibleScrollHeight / totalScrollHeight;

                    if (totalScrollHeight != visibleScrollHeight) {
                        int scrollbarBaseColor = scrollBarTop > 0 ? 170 : 96;
                        int scrollbarBackgroundAlpha = this.isScrolled ? 13382451 : 3355562;
                        fill(matrix, 0, -scrollBarTop, 2, -scrollBarTop - scrollBarHeight, scrollbarBackgroundAlpha + (scrollbarBaseColor << 24));
                        fill(matrix, 2, -scrollBarTop, 1, -scrollBarTop - scrollBarHeight, 13421772 + (scrollbarBaseColor << 24));
                    }
                }

                if (blurChat && blurLeft != Integer.MAX_VALUE) {
                    blurBlockX = blurLeft;
                    blurBlockY = blurTop;
                    blurBlockWidth = blurRight - blurLeft;
                    blurBlockHeight = blurBottom - blurTop;
                    hasBlurBlock = true;
                }

                RenderSystem.popMatrix();
            }
        }
    }

    private boolean isChatHidden() {
        return this.mc.gameSettings.chatVisibility == ChatVisibility.HIDDEN;
    }

    private static double getLineBrightness(int counterIn) {
        double d0 = (double) counterIn / 200.0D;
        d0 = 1.0D - d0;
        d0 = d0 * 10.0D;
        d0 = MathHelper.clamp(d0, 0.0D, 1.0D);
        return d0 * d0;
    }

    /**
     * Clears the chat.
     *
     * @param clearSentMsgHistory Whether or not to clear the user's sent message history
     */
    public void clearChatMessages(boolean clearSentMsgHistory) {
        this.queuedMessages.clear();
        this.drawnChatLines.clear();
        this.chatLines.clear();

        if (clearSentMsgHistory) {
            this.sentMessages.clear();
        }
    }

    public void printChatMessage(ITextComponent chatComponent) {
        this.printChatMessageWithOptionalDeletion(chatComponent, 0);
    }

    /**
     * prints the ChatComponent to Chat. If the ID is not 0, deletes an existing Chat Line of that ID from the GUI
     */
    public void printChatMessageWithOptionalDeletion(ITextComponent chatComponent, int chatLineId) {
        this.func_238493_a_(chatComponent, chatLineId, this.mc.ingameGUI.getTicks(), false, ChatChannel.VANILLA);
        LOGGER.info("[CHAT] {}", (Object) chatComponent.getString().replaceAll("\r", "\\\\r").replaceAll("\n", "\\\\n"));
    }

    public void addChatMessage(ITextComponent chatComponent, int chatLineId, ChatChannel channel) {
        this.func_238493_a_(chatComponent, chatLineId, this.mc.ingameGUI.getTicks(), false, channel);
    }

    private void func_238493_a_(ITextComponent component, int lineId, int updateCounter, boolean rebuilding,
                                 ChatChannel channel) {
        if (!rebuilding && lineId != 0) {
            this.deleteChatLine(lineId);
        }

        ChatChannel safeChannel = channel == null ? ChatChannel.VANILLA : channel;
        if (!rebuilding) {
            this.chatLines.add(0, new ChatLine<>(updateCounter, component, lineId, safeChannel));
            int channelLines = 0;
            for (int index = 0; index < this.chatLines.size(); ++index) {
                if (this.chatLines.get(index).getChannel() == safeChannel && ++channelLines > 100) {
                    this.chatLines.remove(index--);
                }
            }
            while (this.chatLines.size() > 500) {
                this.chatLines.remove(this.chatLines.size() - 1);
            }
        }

        if (!this.chatFilterState.displays(safeChannel)) {
            return;
        }

        int width = MathHelper.floor((double) this.getChatWidth() / this.getScale());
        List<IReorderingProcessor> wrapped = RenderComponentsUtil.func_238505_a_(component, width, this.mc.fontRenderer);
        boolean chatOpen = this.getChatOpen();

        for (IReorderingProcessor processor : wrapped) {
            if (chatOpen && this.scrollPos > 0) {
                this.isScrolled = true;
                this.addScrollPos(1.0D);
            }
            this.drawnChatLines.add(0, new ChatLine<>(updateCounter, processor, lineId, safeChannel));
        }

        while (this.drawnChatLines.size() > 100) {
            this.drawnChatLines.remove(this.drawnChatLines.size() - 1);
        }
    }

    public void refreshChat() {
        this.drawnChatLines.clear();
        this.resetScroll();

        for (int i = this.chatLines.size() - 1; i >= 0; --i) {
            ChatLine<ITextComponent> chatline = this.chatLines.get(i);
            this.func_238493_a_(chatline.getLineString(), chatline.getChatLineID(), chatline.getUpdatedCounter(),
                    true, chatline.getChannel());
        }
    }

    public List<String> getSentMessages() {
        return this.sentMessages;
    }

    /**
     * Adds this string to the list of sent messages, for recall using the up/down arrow keys
     */
    public void addToSentMessages(String message) {
        if (this.sentMessages.isEmpty() || !this.sentMessages.get(this.sentMessages.size() - 1).equals(message)) {
            this.sentMessages.add(message);
        }
    }

    /**
     * Resets the chat scroll (executed when the GUI is closed, among others)
     */
    public void resetScroll() {
        this.scrollPos = 0;
        this.isScrolled = false;
    }

    public void addScrollPos(double posInc) {
        this.scrollPos = (int) ((double) this.scrollPos + posInc);
        int i = this.drawnChatLines.size();

        if (this.scrollPos > i - this.getLineCount()) {
            this.scrollPos = i - this.getLineCount();
        }

        if (this.scrollPos <= 0) {
            this.scrollPos = 0;
            this.isScrolled = false;
        }
    }

    public boolean func_238491_a_(double p_238491_1_, double p_238491_3_) {
        if (this.getChatOpen() && !this.mc.gameSettings.hideGUI && !this.isChatHidden() && !this.queuedMessages.isEmpty()) {
            double d0 = p_238491_1_ - 2.0D;
            double d1 = (double) this.mc.getMainWindow().getScaledHeight() - p_238491_3_ - 40.0D;

            if (d0 <= (double) MathHelper.floor((double) this.getChatWidth() / this.getScale()) && d1 < 0.0D && d1 > (double) MathHelper.floor(-9.0D * this.getScale())) {
                this.printChatMessage(this.queuedMessages.remove());
                this.field_238490_l_ = System.currentTimeMillis();
                return true;
            } else {
                return false;
            }
        } else {
            return false;
        }
    }

    @Nullable
    public Style func_238494_b_(double p_238494_1_, double p_238494_3_) {
        if (this.getChatOpen() && !this.mc.gameSettings.hideGUI && !this.isChatHidden()) {
            double d0 = p_238494_1_ - 2.0D;
            double d1 = (double) this.mc.getMainWindow().getScaledHeight() - p_238494_3_ - 40.0D;
            d0 = (double) MathHelper.floor(d0 / this.getScale());
            d1 = (double) MathHelper.floor(d1 / (this.getScale() * (this.mc.gameSettings.chatLineSpacing + 1.0D)));

            if (!(d0 < 0.0D) && !(d1 < 0.0D)) {
                int i = Math.min(this.getLineCount(), this.drawnChatLines.size());

                if (d0 <= (double) MathHelper.floor((double) this.getChatWidth() / this.getScale()) && d1 < (double) (9 * i + i)) {
                    int j = (int) (d1 / 9.0D + (double) this.scrollPos);

                    if (j >= 0 && j < this.drawnChatLines.size()) {
                        ChatLine<IReorderingProcessor> chatline = this.drawnChatLines.get(j);
                        return this.mc.fontRenderer.getCharacterManager().func_243239_a(chatline.getLineString(), (int) d0);
                    }
                }

                return null;
            } else {
                return null;
            }
        } else {
            return null;
        }
    }

    /**
     * Returns true if the chat GUI is open
     */
    private boolean getChatOpen() {
        return this.mc.currentScreen instanceof ChatScreen;
    }

    /**
     * finds and deletes a Chat line by ID
     */
    public void deleteChatLine(int id) {
        this.drawnChatLines.removeIf((p_lambda$deleteChatLine$0_1_) ->
        {
            return p_lambda$deleteChatLine$0_1_.getChatLineID() == id;
        });
        this.chatLines.removeIf((p_lambda$deleteChatLine$1_1_) ->
        {
            return p_lambda$deleteChatLine$1_1_.getChatLineID() == id;
        });
    }

    public int getChatWidth() {
        int i = calculateChatboxWidth(this.mc.gameSettings.chatWidth);
        MainWindow mainwindow = Minecraft.getInstance().getMainWindow();
        int j = (int) ((double) (mainwindow.getFramebufferWidth() - 3) / mainwindow.getGuiScaleFactor());
        return MathHelper.clamp(i, 0, j);
    }

    public int getChatHeight() {
        return calculateChatboxHeight((this.getChatOpen() ? this.mc.gameSettings.chatHeightFocused : this.mc.gameSettings.chatHeightUnfocused) / (this.mc.gameSettings.chatLineSpacing + 1.0D));
    }

    public double getScale() {
        return this.mc.gameSettings.chatScale;
    }

    public static int calculateChatboxWidth(double p_194814_0_) {
        int i = 320;
        int j = 40;
        return MathHelper.floor(p_194814_0_ * 280.0D + 40.0D);
    }

    public static int calculateChatboxHeight(double p_194816_0_) {
        int i = 180;
        int j = 20;
        return MathHelper.floor(p_194816_0_ * 160.0D + 20.0D);
    }

    public int getLineCount() {
        return this.getChatHeight() / 9;
    }

    private long func_238497_j_() {
        return (long) (this.mc.gameSettings.chatDelay * 1000.0D);
    }

    private void clearExpiredChatLines() {
        if (!this.queuedMessages.isEmpty()) {
            long i = System.currentTimeMillis();

            if (i - this.field_238490_l_ >= this.func_238497_j_()) {
                this.printChatMessage(this.queuedMessages.remove());
                this.field_238490_l_ = i;
            }
        }
    }

    public void func_238495_b_(ITextComponent p_238495_1_) {
        if (this.mc.gameSettings.chatDelay <= 0.0D) {
            this.printChatMessage(p_238495_1_);
        } else {
            long i = System.currentTimeMillis();

            if (i - this.field_238490_l_ >= this.func_238497_j_()) {
                this.printChatMessage(p_238495_1_);
                this.field_238490_l_ = i;
            } else {
                this.queuedMessages.add(p_238495_1_);
            }
        }
    }
}
