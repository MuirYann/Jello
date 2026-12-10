package com.mentalfrostbyte.jello.gui.impl.jello.ingame;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.gui.base.animations.Animation;
import com.mentalfrostbyte.jello.gui.base.elements.impl.button.Button;
import com.mentalfrostbyte.jello.gui.base.elements.impl.critical.Screen;
import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.gui.impl.jello.buttons.ScrollableContentPanel;
import com.mentalfrostbyte.jello.gui.impl.jello.buttons.TextField;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.ClientUi;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.holders.ChatHolder;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.holders.ClickGuiHolder;
import com.mentalfrostbyte.jello.managers.ProfileManager;
import com.mentalfrostbyte.jello.managers.NotificationManager;
import com.mentalfrostbyte.jello.managers.util.profile.OnlineConfigRepository;
import com.mentalfrostbyte.jello.managers.util.profile.OnlineConfigRepository.Entry;
import com.mentalfrostbyte.jello.managers.util.profile.Profile;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.client.render.theme.ColorHelper;
import com.mentalfrostbyte.jello.util.client.render.ui.UiScreenLayout;
import com.mentalfrostbyte.jello.util.client.render.ui.UiTransform;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;
import net.minecraft.util.text.StringTextComponent;
import org.lwjgl.glfw.GLFW;
import org.newdawn.slick.TrueTypeFont;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/** Full-screen settings and profile UI. Network work is isolated from the render/input thread. */
public class ClientScreen extends Screen {
    private enum Page { CHAT, CONFIG, SCRIPTS, RECORDING }

    private static final Minecraft MC = Minecraft.getInstance();
    private static final int SIDEBAR_WIDTH = 168;
    private static final int MARGIN = 22;
    private static final Pattern WINDOWS_RESERVED = Pattern.compile("(?i)(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(?:\\..*)?");

    private final Animation openingAnimation = new Animation(220, 0);
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "sigma-client-config-ui");
        thread.setDaemon(true);
        return thread;
    });
    private final OnlineConfigRepository onlineRepository = new OnlineConfigRepository();

    private volatile boolean closed;
    private boolean busy;
    private CompletableFuture<?> pendingTask;
    private Runnable pendingSuccess;
    private java.util.function.Consumer<Throwable> pendingFailure;

    private Page page = Page.CONFIG;
    private int layoutWidth = -1;
    private int layoutHeight = -1;
    private ClientUi.Panel mainPanel;
    private ClientUi.Panel sidebarPanel;
    private ClientUi.Label brandLabel;
    private ClientUi.Label clientTitleLabel;
    private CustomGuiScreen contentRoot;
    private ClientUi.Label statusLabel;
    private ClientUi.Label sidebarVersionLabel;
    private Button backButton;
    private NavButton chatButton;
    private NavButton configButton;
    private NavButton scriptsButton;
    private NavButton recordingButton;

    private TextField configNameField;
    private Button saveCurrentButton;
    private Button saveAsButton;
    private Button openFolderButton;
    private Button refreshOnlineButton;
    private ClientUi.Panel localPanel;
    private ClientUi.Panel onlinePanel;
    private ScrollableContentPanel localList;
    private ScrollableContentPanel onlineList;
    private ClientUi.Label localCountLabel;
    private ClientUi.Label onlineCountLabel;

    private List<Entry> onlineEntries = List.of();
    private boolean onlineLoaded;
    private boolean onlineLoadFailed;
    private boolean staleLocalList;
    private String status = "Loading online configurations…";
    private boolean statusError;

    public ClientScreen() {
        super("ClientScreen");
        this.setListening(false); // Client UI state is never serialized into module profiles.
        this.buildShell();
        this.layoutShell(true);
        this.refreshOnlineConfigs(false);
    }

    private void buildShell() {
        int width = this.getWidthA();
        int height = this.getHeightA();
        int cardWidth = Math.max(1, width - MARGIN * 2);
        int cardHeight = Math.max(1, height - MARGIN * 2);
        this.mainPanel = new ClientUi.Panel(this, "client-main-panel", MARGIN, MARGIN,
                cardWidth, cardHeight, 0xFFFCFDFE, 18);
        this.addToList(this.mainPanel);
        this.sidebarPanel = new ClientUi.Panel(this.mainPanel, "client-sidebar", 0, 0,
                SIDEBAR_WIDTH, cardHeight, 0xFFF2F5FA, 16);
        this.mainPanel.addToList(this.sidebarPanel);

        this.brandLabel = new ClientUi.Label(this.sidebarPanel, "client-brand", 12, 24, SIDEBAR_WIDTH - 24, 28,
                ResourceRegistry.JelloMediumFont20, () -> "SIGMA", () -> ClientUi.ACCENT, false);
        this.clientTitleLabel = new ClientUi.Label(this.sidebarPanel, "client-title", 12, 52, SIDEBAR_WIDTH - 24, 28,
                ResourceRegistry.JelloLightFont20, () -> "Client", () -> ClientUi.TEXT, false);
        this.sidebarPanel.addToList(this.brandLabel);
        this.sidebarPanel.addToList(this.clientTitleLabel);

        this.chatButton = new NavButton(this.sidebarPanel, "nav-chat", 12, 104, SIDEBAR_WIDTH - 24,
                42, "Chat", () -> this.page == Page.CHAT, () -> this.switchPage(Page.CHAT));
        this.configButton = new NavButton(this.sidebarPanel, "nav-config", 12, 152, SIDEBAR_WIDTH - 24,
                42, "Config", () -> this.page == Page.CONFIG, () -> this.switchPage(Page.CONFIG));
        this.scriptsButton = new NavButton(this.sidebarPanel, "nav-scripts", 12, 200, SIDEBAR_WIDTH - 24,
                42, "Scripts", () -> this.page == Page.SCRIPTS, () -> this.switchPage(Page.SCRIPTS));
        this.recordingButton = new NavButton(this.sidebarPanel, "nav-recording", 12, 248, SIDEBAR_WIDTH - 24,
                42, "Recording", () -> this.page == Page.RECORDING, () -> this.switchPage(Page.RECORDING));
        this.sidebarPanel.addToList(this.chatButton);
        this.sidebarPanel.addToList(this.configButton);
        this.sidebarPanel.addToList(this.scriptsButton);
        this.sidebarPanel.addToList(this.recordingButton);

        this.sidebarVersionLabel = new ClientUi.Label(this.sidebarPanel, "client-version", 20,
                Math.max(270, cardHeight - 35), SIDEBAR_WIDTH - 40, 20, ResourceRegistry.JelloLightFont14,
                () -> "Sigma CN", () -> ClientUi.MUTED, false);
        this.sidebarPanel.addToList(this.sidebarVersionLabel);
        this.contentRoot = new CustomGuiScreen(this.mainPanel, "client-content", SIDEBAR_WIDTH, 0,
                Math.max(1, cardWidth - SIDEBAR_WIDTH), cardHeight);
        this.contentRoot.setListening(false);
        this.mainPanel.addToList(this.contentRoot);
        this.backButton = new Button(this.contentRoot, "client-back", 0, 0, 92, 34,
                new ColorHelper(0xFFE7EDF5, 0xFFDDE6F1).setTextColor(ClientUi.TEXT),
                "‹  Back", ResourceRegistry.JelloLightFont18);
        this.backButton.field20586 = 7;
        this.backButton.setListening(false);
        this.backButton.setReAddChildren(true);
        this.backButton.onClick((button, mouseButton) -> {
            if (mouseButton == 0) this.runThisOnDimensionUpdate(this::returnToClickGui);
        });
        this.contentRoot.addToList(this.backButton);
        this.statusLabel = new ClientUi.Label(this.contentRoot, "client-status", 105, 0, 280, 36,
                ResourceRegistry.JelloLightFont14, () -> this.status,
                () -> this.statusError ? ClientUi.ERROR : ClientUi.MUTED, false);
        this.statusLabel.setReAddChildren(true);
        this.contentRoot.addToList(this.statusLabel);
        this.buildPages();
    }

    private void buildPages() {
        int pageY = 48;
        this.buildConfigPage(pageY);
        this.buildChatPage();
        this.buildInfoPage(Page.SCRIPTS, "page-scripts", "Scripts",
                "Scripts are not available yet.");
        this.buildInfoPage(Page.RECORDING, "page-recording", "Recording",
                "Recording is awaiting its concept design.");
    }

    private void buildConfigPage(int pageY) {
        this.pageConfig = new CustomGuiScreen(this.contentRoot, "page-config", 0, 0,
                this.contentRoot.getWidthA(), this.contentRoot.getHeightA());
        this.pageConfig.setListening(false);
        this.contentRoot.addToList(this.pageConfig);
        this.configPageScroll = new ScrollableContentPanel(this.pageConfig, "config-page-scroll", 0, 42,
                this.pageConfig.getWidthA(), Math.max(1, this.pageConfig.getHeightA() - 42));
        this.configPageScroll.setScrollable(true);
        this.configPageScroll.setListening(false);
        this.pageConfig.addToList(this.configPageScroll);
        this.configContent = this.configPageScroll.getButtonList();
        this.configContent.setListening(false);
        this.addToPageLabel("config-heading", 0, pageY, "Configurations", ResourceRegistry.JelloMediumFont25, ClientUi.TEXT);
        this.addToPageLabel("config-subtitle", 0, pageY + 32, "Manage local profiles and browse the online catalogue.",
                ResourceRegistry.JelloLightFont18, ClientUi.MUTED);

        this.saveCurrentButton = this.makeAction("config-save-current", "Save current", false,
                () -> !this.busy, this::saveCurrent);
        this.openFolderButton = this.makeAction("config-open-folder", "Open folder", false,
                () -> !this.busy, this::openConfigDirectory);
        this.refreshOnlineButton = this.makeAction("config-refresh-online", "Refresh online", false,
                () -> !this.busy, () -> this.refreshOnlineConfigs(true));
        this.configNameField = new TextField(this.configContent, "config-save-name", 0, 0, 180, 38,
                TextField.field20741, "", "New config name", ResourceRegistry.JelloLightFont18);
        this.configNameField.setListening(false);
        this.configNameField.addChangeListener(field -> {
            String name = field.getText() == null ? "" : field.getText();
            if (name.isBlank()) {
                this.setStatus("Enter a name to save a separate local profile.", false);
            } else if (!isValidConfigName(name)) {
                this.setStatus("Use 1–64 characters; avoid path symbols and reserved names.", true);
            } else if (this.isLocalNameTaken(name)) {
                this.setStatus("A local profile with this name already exists.", true);
            } else {
                this.setStatus("Ready to save a separate profile; the current one stays active.", false);
            }
        });
        this.saveAsButton = this.makeAction("config-save-as", "Save as", true,
                () -> !this.busy && isValidConfigName(this.configNameField.getText())
                        && !this.isLocalNameTaken(this.configNameField.getText()), this::saveAs);
        this.configContent.addToList(this.configNameField);
        this.addAction(this.saveCurrentButton);
        this.addAction(this.openFolderButton);
        this.addAction(this.refreshOnlineButton);
        this.addAction(this.saveAsButton);

        this.localPanel = new ClientUi.Panel(this.configContent, "local-card", 0, 0, 260, 190, ClientUi.SURFACE, 12);
        this.onlinePanel = new ClientUi.Panel(this.configContent, "online-card", 270, 0, 260, 190, ClientUi.SURFACE, 12);
        this.configContent.addToList(this.localPanel);
        this.configContent.addToList(this.onlinePanel);
        ClientUi.label(this.localPanel, "local-heading", 14, 12, 190, "Local", ResourceRegistry.JelloMediumFont20, ClientUi.TEXT);
        this.localCountLabel = new ClientUi.Label(this.localPanel, "local-count", 14, 37, 230, 18,
                ResourceRegistry.JelloLightFont14, this::localCount, () -> ClientUi.MUTED, false);
        this.localPanel.addToList(this.localCountLabel);
        ClientUi.label(this.onlinePanel, "online-heading", 14, 12, 220, "Online  ·  Tenyze/Sigma-CN / Config",
                ResourceRegistry.JelloMediumFont20, ClientUi.TEXT);
        this.onlineCountLabel = new ClientUi.Label(this.onlinePanel, "online-count", 14, 37, 230, 18,
                ResourceRegistry.JelloLightFont14, this::onlineCount, () -> ClientUi.MUTED, false);
        this.onlinePanel.addToList(this.onlineCountLabel);
        this.localList = new ScrollableContentPanel(this.localPanel, "local-list", 8, 62, 244, 120);
        this.localList.setScrollable(true);
        this.localList.setListening(false);
        this.localPanel.addToList(this.localList);
        this.onlineList = new ScrollableContentPanel(this.onlinePanel, "online-list", 8, 62, 244, 120);
        this.onlineList.setScrollable(true);
        this.onlineList.setListening(false);
        this.onlinePanel.addToList(this.onlineList);
        this.rebuildLocalList();
        this.rebuildOnlineList();
    }

    private void buildChatPage() {
        ScrollableContentPanel guide = new ScrollableContentPanel(this.contentRoot, "page-chat", 0, 52, 400, 220) {
            @Override
            public void updatePanelDimensions(int mouseX, int mouseY) {
                this.setWidthA(Math.max(1, ClientScreen.this.contentRoot.getWidthA() - 14));
                this.setHeightA(Math.max(1, ClientScreen.this.contentRoot.getHeightA() - 64));
                for (CustomGuiScreen child : this.getButtonList().getChildren()) {
                    child.setWidthA(Math.max(1, this.getWidthA() - 22));
                }
                super.updatePanelDimensions(mouseX, mouseY);
            }
        };
        guide.setListening(false);
        guide.setScrollable(true);
        guide.setSelfVisible(false);
        guide.getButtonList().setListening(false);
        guide.scrollBar.setListening(false);
        CustomGuiScreen content = guide.getButtonList();
        guide.addToList(new ClientUi.ActionButton(content, "chat-open-ui", 0, 0, 218, 38,
                () -> "Open Chat UI", true, () -> !this.closed,
                () -> this.runThisOnDimensionUpdate(this::openChat)));
        ClientUi.label(content, "chat-guide-heading", 0, 55, 370, "Chat",
                ResourceRegistry.JelloMediumFont25, ClientUi.TEXT);
        content.addToList(new ClientUi.Label(content, "chat-guide-copy", 0, 96, 370, 180,
                ResourceRegistry.JelloLightFont18,
                () -> "Open the independent chat window for World, Party and private IRC conversations. "
                        + "Use Settings to save your server, port, TLS, nickname and channels, then press Connect. "
                        + "Friends and groups are managed inside the window; presence comes from IRC.",
                () -> ClientUi.MUTED, true));
        this.chatPage = guide;
        this.contentRoot.addToList(guide);
    }

    private void buildInfoPage(Page page, String id, String title, String copy) {
        CustomGuiScreen pagePanel = new CustomGuiScreen(this.contentRoot, id, 0, 52, 400, 160);
        pagePanel.setListening(false);
        pagePanel.setSelfVisible(false);
        ClientUi.label(pagePanel, id + "-heading", 0, 0, 440, title,
                ResourceRegistry.JelloMediumFont25, ClientUi.TEXT);
        ClientUi.paragraph(pagePanel, id + "-copy", 0, 42, 440, copy, ClientUi.MUTED);
        this.contentRoot.addToList(pagePanel);
        if (page == Page.CHAT) this.chatPage = pagePanel;
        if (page == Page.SCRIPTS) this.scriptsPage = pagePanel;
        if (page == Page.RECORDING) this.recordingPage = pagePanel;
    }

    private CustomGuiScreen chatPage;
    private CustomGuiScreen scriptsPage;
    private CustomGuiScreen recordingPage;

    private void addToPageLabel(String id, int x, int y, String text, TrueTypeFont font, int color) {
        ClientUi.label(this.configContent, id, x, y, Math.max(1, this.pageConfig.getWidthA() - x - 18), text, font, color);
    }

    private Button makeAction(String id, String label, boolean primary, BooleanSupplier enabled, Runnable action) {
        return new ClientUi.ActionButton(this.configContent, id, 0, 0, 100, 36,
                () -> label, primary, enabled, () -> this.runThisOnDimensionUpdate(action));
    }

    private void addAction(Button button) {
        this.configContent.addToList(button);
    }

    private String localCount() {
        return Client.getInstance().moduleManager.getConfigurationManager().getAllConfigs().size() + " saved profiles";
    }

    private String onlineCount() {
        if (this.onlineLoadFailed) return "Catalogue unavailable · retry";
        if (!this.onlineLoaded) return this.busy ? "Loading catalogue…" : "Refresh to browse the catalogue";
        if (this.onlineEntries.isEmpty()) return "No online configurations yet";
        return this.onlineEntries.size() + " online configurations";
    }

    private void layoutShell(boolean force) {
        int width = this.getWidthA();
        int height = this.getHeightA();
        if (!force && width == this.layoutWidth && height == this.layoutHeight) return;
        this.layoutWidth = width;
        this.layoutHeight = height;
        int cardWidth = Math.max(1, width - MARGIN * 2);
        int cardHeight = Math.max(1, height - MARGIN * 2);
        int sidebarWidth = width < 400 ? Math.max(84, Math.min(100, cardWidth - 170))
                : width < 560 ? Math.min(116, Math.max(92, cardWidth - 200))
                : width < 720 ? 132 : SIDEBAR_WIDTH;
        this.mainPanel.setWidthA(cardWidth);
        this.mainPanel.setHeightA(cardHeight);
        this.sidebarPanel.setWidthA(sidebarWidth);
        this.sidebarPanel.setHeightA(cardHeight);
        int innerWidth = Math.max(1, cardWidth - sidebarWidth - 28);
        int innerHeight = cardHeight;
        this.contentRoot.setXA(sidebarWidth + 18);
        this.contentRoot.setWidthA(innerWidth);
        this.contentRoot.setHeightA(innerHeight);
        this.pageConfig.setWidthA(innerWidth);
        this.pageConfig.setHeightA(innerHeight);
        position(this.chatButton, 12, 0, Math.max(1, sidebarWidth - 24), 32);
        position(this.configButton, 12, 0, Math.max(1, sidebarWidth - 24), 32);
        position(this.scriptsButton, 12, 0, Math.max(1, sidebarWidth - 24), 32);
        position(this.recordingButton, 12, 0, Math.max(1, sidebarWidth - 24), 32);
        int navTop;
        int navHeight;
        int navGap;
        if (cardHeight < 245) {
            navTop = 72;
            navHeight = 28;
            navGap = 4;
        } else if (cardHeight < 300) {
            navTop = 78;
            navHeight = 30;
            navGap = 6;
        } else {
            navTop = 104;
            navHeight = 42;
            navGap = 6;
        }
        position(this.chatButton, 12, navTop, Math.max(1, sidebarWidth - 24), navHeight);
        position(this.configButton, 12, navTop + navHeight + navGap, Math.max(1, sidebarWidth - 24), navHeight);
        position(this.scriptsButton, 12, navTop + 2 * (navHeight + navGap), Math.max(1, sidebarWidth - 24), navHeight);
        position(this.recordingButton, 12, navTop + 3 * (navHeight + navGap), Math.max(1, sidebarWidth - 24), navHeight);
        this.brandLabel.setXA(12);
        this.brandLabel.setWidthA(Math.max(1, sidebarWidth - 24));
        this.clientTitleLabel.setXA(12);
        this.clientTitleLabel.setWidthA(Math.max(1, sidebarWidth - 24));
        this.sidebarVersionLabel.setXA(12);
        this.sidebarVersionLabel.setYA(Math.max(210, cardHeight - 28));
        this.sidebarVersionLabel.setWidthA(Math.max(1, sidebarWidth - 24));
        this.sidebarVersionLabel.setSelfVisible(cardHeight >= 270 && sidebarWidth >= 100);
        this.statusLabel.setXA(Math.min(108, Math.max(100, innerWidth - 170)));
        this.statusLabel.setWidthA(Math.max(1, innerWidth - this.statusLabel.getXA() - 10));
        this.configPageScroll.setXA(0);
        this.configPageScroll.setYA(42);
        this.configPageScroll.setWidthA(innerWidth);
        this.configPageScroll.setHeightA(Math.max(1, innerHeight - 42));
        this.configContent.setWidthA(innerWidth);
        this.layoutConfigPage(innerWidth, innerHeight);
        this.layoutInfoPage(this.chatPage, innerWidth);
        this.layoutInfoPage(this.scriptsPage, innerWidth);
        this.layoutInfoPage(this.recordingPage, innerWidth);
        this.rebuildLocalList();
        this.rebuildOnlineList();
    }

    private void layoutConfigPage(int innerWidth, int innerHeight) {
        boolean narrow = innerWidth < 680;
        int actionY = 58;
        int fieldY = actionY + 40;
        int cardsY = fieldY + 44;
        if (narrow) {
            int gap = 5;
            int buttonWidth = Math.max(38, (innerWidth - gap * 2) / 3);
            position(this.saveCurrentButton, 0, actionY, buttonWidth, 32);
            position(this.openFolderButton, buttonWidth + gap, actionY, buttonWidth, 32);
            position(this.refreshOnlineButton, (buttonWidth + gap) * 2, actionY, buttonWidth, 32);
            int saveWidth = Math.min(72, Math.max(58, innerWidth / 3));
            this.configNameField.setXA(0);
            this.configNameField.setYA(fieldY);
            this.configNameField.setWidthA(Math.max(1, innerWidth - saveWidth - 8));
            position(this.saveAsButton, innerWidth - saveWidth, fieldY, saveWidth, 36);
        } else {
            int gap = 9;
            int firstWidth = Math.max(92, (innerWidth - 230) / 3);
            position(this.saveCurrentButton, 0, actionY, firstWidth, 34);
            position(this.openFolderButton, firstWidth + gap, actionY, firstWidth, 34);
            position(this.refreshOnlineButton, (firstWidth + gap) * 2, actionY,
                    Math.max(100, innerWidth - (firstWidth + gap) * 2), 34);
            this.configNameField.setXA(0);
            this.configNameField.setYA(fieldY);
            this.configNameField.setWidthA(Math.max(1, innerWidth - 116));
            position(this.saveAsButton, innerWidth - 104, fieldY, 100, 36);
        }

        int bodyY = cardsY;
        int viewportHeight = Math.max(1, this.configPageScroll.getHeightA());
        int gap = 10;
        boolean stacked = innerWidth < 590;
        int bodyHeight = Math.max(160, viewportHeight - bodyY - 12);
        int firstHeight = stacked ? Math.max(150, (bodyHeight - gap) / 2) : bodyHeight;
        int secondHeight = stacked ? Math.max(150, bodyHeight - firstHeight - gap) : bodyHeight;
        int columnWidth = stacked ? innerWidth : Math.max(1, (innerWidth - gap) / 2);
        position(this.localPanel, 0, bodyY, columnWidth, firstHeight);
        position(this.onlinePanel, stacked ? 0 : columnWidth + gap, stacked ? bodyY + firstHeight + gap : bodyY,
                stacked ? innerWidth : columnWidth, secondHeight);
        int localPanelWidth = this.localPanel.getWidthA();
        int localPanelHeight = this.localPanel.getHeightA();
        int onlinePanelWidth = this.onlinePanel.getWidthA();
        int onlinePanelHeight = this.onlinePanel.getHeightA();
        this.localCountLabel.setWidthA(Math.max(1, localPanelWidth - 28));
        this.onlineCountLabel.setWidthA(Math.max(1, onlinePanelWidth - 28));
        position(this.localList, 8, 62, Math.max(1, localPanelWidth - 16), Math.max(48, localPanelHeight - 70));
        position(this.onlineList, 8, 62, Math.max(1, onlinePanelWidth - 16), Math.max(48, onlinePanelHeight - 70));
        int contentHeight = bodyY + (stacked ? firstHeight + gap + secondHeight : bodyHeight) + 14;
        this.configContent.setHeightA(Math.max(viewportHeight, contentHeight));
    }

    private void layoutInfoPage(CustomGuiScreen pagePanel, int innerWidth) {
        if (pagePanel == null) return;
        pagePanel.setWidthA(Math.max(1, innerWidth - 14));
        CustomGuiScreen copy = pagePanel.method13221(pagePanel.getName() + "-copy");
        if (copy != null) {
            copy.setWidthA(Math.max(1, innerWidth - 26));
            copy.setHeightA(Math.max(copy.getHeightA(), 160));
        }
    }

    private static void position(CustomGuiScreen component, int x, int y, int width, int height) {
        component.setXA(x);
        component.setYA(y);
        component.setWidthA(Math.max(1, width));
        component.setHeightA(Math.max(1, height));
    }

    private void switchPage(Page next) {
        this.page = next;
        this.pageConfig.setSelfVisible(next == Page.CONFIG);
        this.chatPage.setSelfVisible(next == Page.CHAT);
        this.scriptsPage.setSelfVisible(next == Page.SCRIPTS);
        this.recordingPage.setSelfVisible(next == Page.RECORDING);
        this.chatButton.setSelected(next == Page.CHAT);
        this.configButton.setSelected(next == Page.CONFIG);
        this.scriptsButton.setSelected(next == Page.SCRIPTS);
        this.recordingButton.setSelected(next == Page.RECORDING);
    }

    private CustomGuiScreen pageConfig;
    private ScrollableContentPanel configPageScroll;
    private CustomGuiScreen configContent;

    private void openChat() {
        if (!this.closed) MC.displayGuiScreen(new ChatHolder(new StringTextComponent("Chat")));
    }

    private void returnToClickGui() {
        if (this.closed) return;
        MC.displayGuiScreen(new ClickGuiHolder(new StringTextComponent("Click GUI")));
    }

    private void setStatus(String message, boolean error) {
        this.status = message == null ? "" : message;
        this.statusError = error;
    }

    private boolean isActive() {
        return !this.closed && Client.getInstance().guiManager != null
                && Client.getInstance().guiManager.getScreen() == this;
    }

    private void submitIo(String loadingMessage, Callable<?> task, Runnable onSuccess,
                          java.util.function.Consumer<Throwable> onFailure) {
        if (this.busy || this.closed) return;
        this.busy = true;
        this.setStatus(loadingMessage, false);
        this.pendingSuccess = onSuccess;
        this.pendingFailure = onFailure;
        this.pendingTask = CompletableFuture.supplyAsync(() -> {
            try {
                return task.call();
            } catch (Exception exception) {
                throw new CompletionException(exception);
            }
        }, this.ioExecutor);
    }

    @Override
    public void onFrame() {
        super.onFrame();
        this.layoutShell(false);
        if (this.pendingTask != null && this.pendingTask.isDone()) {
            CompletableFuture<?> completed = this.pendingTask;
            this.pendingTask = null;
            Runnable success = this.pendingSuccess;
            java.util.function.Consumer<Throwable> failure = this.pendingFailure;
            this.pendingSuccess = null;
            this.pendingFailure = null;
            this.busy = false;
            if (!this.isActive()) return;
            try {
                this.lastResult = completed.join();
                if (success != null) success.run();
            } catch (Throwable error) {
                Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
                if (failure != null) failure.accept(cause);
                else this.setStatus(messageFor(cause), true);
            }
        }
    }

    private static String messageFor(Throwable error) {
        String message = error == null ? null : error.getMessage();
        return message == null || message.isBlank() ? "Operation failed. Please retry." : message;
    }

    private void refreshOnlineConfigs(boolean userInitiated) {
        if (this.busy) {
            if (userInitiated) this.setStatus("Another operation is still running.", true);
            return;
        }
        this.onlineLoadFailed = false;
        this.onlineLoaded = false;
        this.rebuildOnlineList();
        this.submitIo("Refreshing online configurations…", this.onlineRepository::listConfigs, () -> {
            Object result = this.lastResult;
            @SuppressWarnings("unchecked") List<Entry> entries = result instanceof List<?> ? (List<Entry>) result : List.of();
            this.onlineEntries = List.copyOf(entries);
            this.onlineLoaded = true;
            this.onlineLoadFailed = false;
            this.rebuildOnlineList();
            if (entries.isEmpty()) {
                this.setStatus("No online configurations yet. You can open the repository page.", false);
            } else {
                this.setStatus("Online catalogue refreshed.", false);
            }
        }, error -> {
            this.onlineLoadFailed = true;
            this.onlineLoaded = false;
            this.rebuildOnlineList();
            this.setStatus("Online catalogue unavailable: " + messageFor(error), true);
        });
    }

    private volatile Object lastResult;

    private void rebuildLocalList() {
        if (this.localList == null) return;
        this.localList.getButtonList().getChildren().clear();
        List<Profile> configs = Client.getInstance().moduleManager.getConfigurationManager().getAllConfigs();
        Profile current = Client.getInstance().moduleManager.getConfigurationManager().getCurrentConfig();
        int width = Math.max(48, this.localList.getWidthA() - 24);
        int y = 4;
        for (Profile profile : List.copyOf(configs)) {
            if (profile == null) continue;
            String name = profile.profileName == null ? "Unnamed profile" : profile.profileName;
            boolean isCurrent = profile == current;
            String title = (isCurrent ? "✓  " : "   ") + name + (isCurrent ? "  ·  Current" : "  ·  Load");
            Button row = new ClientUi.ActionButton(this.localList.getButtonList(), "local-profile-" + y,
                    0, y, width, 38, () -> title, isCurrent, () -> !this.busy && !isCurrent,
                    () -> this.runThisOnDimensionUpdate(() -> this.loadLocalProfile(profile)));
            this.localList.addToList(row);
            y += 43;
        }
        this.localList.setScrollBarOffset(0);
        if (configs.isEmpty()) {
            this.localList.addToList(new ClientUi.Label(this.localList.getButtonList(), "local-empty", 5, 7,
                    Math.max(1, width - 10), 38, ResourceRegistry.JelloLightFont14,
                    () -> "No local profiles were found.", () -> ClientUi.MUTED, false));
        }
    }

    private void rebuildOnlineList() {
        if (this.onlineList == null) return;
        this.onlineList.getButtonList().getChildren().clear();
        int width = Math.max(48, this.onlineList.getWidthA() - 24);
        int y = 4;
        if (!this.onlineLoaded) {
            String empty = this.onlineLoadFailed ? "Catalogue unavailable. Use Refresh online to retry."
                    : this.busy ? "Loading online catalogue…" : "No catalogue loaded. Use Refresh online.";
            ClientUi.paragraph(this.onlineList.getButtonList(), "online-empty", 5, 8,
                    Math.max(1, width - 12), empty, ClientUi.MUTED);
        } else if (this.onlineEntries.isEmpty()) {
            ClientUi.paragraph(this.onlineList.getButtonList(), "online-empty", 5, 7,
                    Math.max(1, width - 12), "No online configurations yet. Open the repository page to view the Config folder.", ClientUi.MUTED);
            Button repoButton = new ClientUi.ActionButton(this.onlineList.getButtonList(), "online-repository", 5, 50,
                    Math.max(1, width - 12), 34, () -> "Open repository page", false,
                    () -> true, () -> this.runThisOnDimensionUpdate(() -> Util.getOSType().openLink(OnlineConfigRepository.DIRECTORY_URL)));
            this.onlineList.addToList(repoButton);
        } else {
            for (Entry entry : this.onlineEntries) {
                String title = "↓  " + entry.name() + "  ·  Download";
                Button row = new ClientUi.ActionButton(this.onlineList.getButtonList(), "online-entry-" + y,
                        0, y, width, 38, () -> title, true, () -> !this.busy,
                        () -> this.runThisOnDimensionUpdate(() -> this.downloadConfig(entry)));
                this.onlineList.addToList(row);
                y += 43;
            }
        }
        this.onlineList.setScrollBarOffset(0);
    }

    private void loadLocalProfile(Profile profile) {
        if (this.closed || this.busy) return;
        try {
            Client.getInstance().moduleManager.getConfigurationManager().loadConfig(profile);
            this.setStatus("Loaded “" + profile.profileName + "”.", false);
            this.rebuildLocalList();
        } catch (Exception exception) {
            this.setStatus("Could not load profile: " + messageFor(exception), true);
        }
    }

    private void notifyConfig(java.util.function.Consumer<NotificationManager> notification) {
        NotificationManager manager = Client.getInstance().notificationManager;
        if (manager != null) notification.accept(manager);
    }

    private void saveCurrent() {
        if (this.busy || this.closed) return;
        Profile current = Client.getInstance().moduleManager.getConfigurationManager().getCurrentConfig();
        String name = current == null ? null : current.profileName;
        try {
            Client.getInstance().moduleManager.getConfigurationManager().saveCurrent();
            this.rebuildLocalList();
            this.setStatus("Current profile saved.", false);
            this.notifyConfig(notifications -> notifications.notifyConfigSaved(name));
        } catch (Exception exception) {
            this.setStatus("Could not save current profile: " + messageFor(exception), true);
            this.notifyConfig(notifications -> notifications.notifyConfigSaveFailed(name, messageFor(exception)));
        }
    }

    private void saveAs() {
        if (this.busy || this.closed) return;
        String name = this.configNameField.getText() == null ? "" : this.configNameField.getText();
        if (!isValidConfigName(name)) {
            this.setStatus("Enter a valid profile name before saving.", true);
            this.notifyConfig(notifications -> notifications.notifyConfigSaveFailed(name, "Enter a valid profile name."));
            return;
        }
        if (this.isLocalNameTaken(name)) {
            this.setStatus("A local profile with this name already exists.", true);
            this.notifyConfig(notifications -> notifications.notifyConfigSaveFailed(name, "A local profile with this name already exists."));
            return;
        }
        try {
            Profile saved = Client.getInstance().moduleManager.getConfigurationManager().saveCurrentAs(name);
            this.configNameField.setText("");
            this.configNameField.callChangeListeners();
            this.rebuildLocalList();
            this.setStatus("Saved “" + saved.profileName + "” as a separate profile. It was not loaded.", false);
            this.notifyConfig(notifications -> notifications.notifyConfigSaved(saved.profileName));
        } catch (Exception exception) {
            this.setStatus("Could not save profile: " + messageFor(exception), true);
            this.notifyConfig(notifications -> notifications.notifyConfigSaveFailed(name, messageFor(exception)));
        }
    }

    private boolean isLocalNameTaken(String candidate) {
        if (candidate == null) return false;
        for (Profile profile : Client.getInstance().moduleManager.getConfigurationManager().getAllConfigs()) {
            if (profile != null && profile.profileName != null && profile.profileName.equalsIgnoreCase(candidate)) return true;
        }
        return false;
    }

    private static boolean isValidConfigName(String candidate) {
        try {
            ProfileManager.validateConfigName(candidate);
            return true;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private void openConfigDirectory() {
        if (this.busy) return;
        File directory = Client.getInstance().moduleManager.getConfigurationManager().getConfigDirectory();
        this.submitIo("Opening the local configuration folder…", () -> {
            if (!directory.exists() && !directory.mkdirs() && !directory.isDirectory()) {
                throw new IOException("Could not create the configuration folder.");
            }
            Util.getOSType().openFile(directory);
            return Boolean.TRUE;
        }, () -> this.setStatus("Opened the local configuration folder.", false),
                error -> this.setStatus("Could not open the configuration folder: " + messageFor(error), true));
    }

    private void downloadConfig(Entry entry) {
        if (this.busy || this.closed || entry == null) return;
        this.submitIo("Downloading “" + entry.name() + "”…", () -> this.onlineRepository.download(entry), () -> {
            Object result = this.lastResult;
            String json = result instanceof String ? (String) result : "";
            try {
                Profile imported = Client.getInstance().moduleManager.getConfigurationManager().importConfig(entry.name(), json);
                this.rebuildLocalList();
                this.setStatus("Downloaded “" + imported.profileName + "” to local profiles. Not loaded.", false);
                this.notifyConfig(notifications -> notifications.notifyConfigDownloaded(imported.profileName));
            } catch (Exception exception) {
                this.setStatus("Could not import downloaded profile: " + messageFor(exception), true);
                this.notifyConfig(notifications -> notifications.notifyConfigDownloadFailed(entry.name(), messageFor(exception)));
            }
        }, error -> {
            this.setStatus("Download failed: " + messageFor(error), true);
            this.notifyConfig(notifications -> notifications.notifyConfigDownloadFailed(entry.name(), messageFor(error)));
        });
    }

    @Override
    public void updatePanelDimensions(int mouseX, int mouseY) {
        super.updatePanelDimensions(mouseX, mouseY);
        this.layoutShell(false);
    }

    @Override
    public void keyPressed(int keyCode) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (this.method13227()) {
                super.keyPressed(keyCode);
                return;
            }
            this.returnToClickGui();
            return;
        }
        super.keyPressed(keyCode);
    }

    @Override
    protected boolean usesGuiBlur() {
        return true;
    }

    @Override
    public void onShown() {
        this.openingAnimation.changeDirection(Animation.Direction.FORWARDS);
        this.openingAnimation.updateStartTime(0.0F);
        super.onShown();
    }

    @Override
    protected UiTransform getContentTransform() {
        return UiScreenLayout.openingTransform(this.widthA, this.heightA, this.openingAnimation.calcPercent());
    }

    @Override
    public void draw(float partialTicks) {
        float progress = this.openingAnimation.calcPercent();
        this.drawContentLayer(() -> RenderUtil.drawRoundedButton(0, 0, this.widthA, this.heightA, 0,
                RenderUtil2.applyAlpha(0xFF07111D, 0.42F * progress)));
        super.draw(progress);
    }

    @Override
    public void onRemoved() {
        this.closed = true;
        this.ioExecutor.shutdownNow();
        if (this.pendingTask != null) this.pendingTask.cancel(true);
        this.pendingTask = null;
        this.pendingSuccess = null;
        this.pendingFailure = null;
        super.onRemoved();
    }

    private class NavButton extends Button {
        private final Supplier<Boolean> selected;
        private final Runnable action;
        private final String fullTitle;

        private NavButton(CustomGuiScreen parent, String id, int x, int y, int width, int height,
                          String title, Supplier<Boolean> selected, Runnable action) {
            super(parent, id, x, y, width, height,
                    new ColorHelper(0x00000000, 0x00000000).setTextColor(ClientUi.MUTED),
                    title, ResourceRegistry.JelloLightFont18);
            this.selected = selected;
            this.action = action;
            this.fullTitle = title;
            this.setListening(false);
            this.field20586 = 8;
            this.onClick((button, mouseButton) -> {
                if (mouseButton == 0) ClientScreen.this.runThisOnDimensionUpdate(this.action);
            });
        }

        private void setSelected(boolean selected) {
            this.textColor.setPrimaryColor(selected ? 0xFFE4EEFC : 0x00000000);
            this.textColor.setSecondaryColor(selected ? 0xFFDDE9FA : 0x00000000);
            this.textColor.setTextColor(selected ? ClientUi.ACCENT : ClientUi.TEXT);
        }

        @Override
        public void draw(float opacity) {
            this.setSelected(this.selected.get());
            this.setText(ClientUi.ellipsize(this.font, this.fullTitle, Math.max(1, this.widthA - 18)));
            super.draw(opacity);
        }
    }
}
