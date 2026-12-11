package com.mentalfrostbyte.jello.gui.impl.jello.ingame.client;

import com.google.gson.JsonObject;
import com.mentalfrostbyte.jello.gui.base.animations.Animation;
import com.mentalfrostbyte.jello.gui.base.elements.impl.button.Button;
import com.mentalfrostbyte.jello.gui.base.elements.impl.critical.Screen;
import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.gui.impl.jello.buttons.ScrollableContentPanel;
import com.mentalfrostbyte.jello.gui.impl.jello.buttons.TextField;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.chat.ChatLayout;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.holders.ClientHolder;
import com.mentalfrostbyte.jello.managers.GuiManager;
import com.mentalfrostbyte.jello.managers.util.chat.ChatChannel;
import com.mentalfrostbyte.jello.managers.util.chat.ChatMessage;
import com.mentalfrostbyte.jello.managers.util.chat.ChatService;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.client.render.theme.ColorHelper;
import com.mentalfrostbyte.jello.util.client.render.ui.UiScreenLayout;
import com.mentalfrostbyte.jello.util.client.render.ui.UiTransform;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.SimpleSound;
import net.minecraft.util.SoundEvents;
import net.minecraft.util.text.StringTextComponent;
import org.lwjgl.glfw.GLFW;
import org.newdawn.slick.TrueTypeFont;

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Opt-in IRC window. All service calls and component mutations run on the client thread.
 * Settings/contact persistence belongs to ChatService (its small synchronous edits are the
 * only disk operations here); this screen has no file IO or executor to leak on resize/reopen.
 */
public class ClientChatScreen extends Screen {
    private static final int ONLINE = 0xFF379A79;
    private static final int AMBER = 0xFFAF7D35;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault());
    // Pure presentation state only. GuiManager reconstructs screens on DPI/window resize.
    private static final WindowState WINDOW_STATE = new WindowState();

    private final ChatService service = ChatService.getInstance();
    private final Animation opening = new Animation(200, 0);
    private final Animation tipAnimation = new Animation(140, 0);
    private final Map<String, String> drafts = WINDOW_STATE.drafts;
    private final Set<String> collapsedGroups = WINDOW_STATE.collapsedGroups;
    private ChatChannel channel = WINDOW_STATE.channel;
    private String peer = WINDOW_STATE.peer;
    private ChatService.Settings settings;
    private boolean connected;
    private boolean connecting;
    private String transportStatus = "";
    private String transportError = "";
    private long observedRevision = Long.MIN_VALUE;
    private List<ChatService.Friend> friends = List.of();
    private List<String> groups = List.of();
    private Set<String> onlineUsers = Set.of();
    private Set<String> partyMembers = Set.of();
    private List<String> conversations = List.of();
    private List<ChatMessage> visibleMessages = List.of();
    private boolean closed;
    private int layoutWidth = -1;
    private int layoutHeight = -1;
    private int lastMouseX;
    private int lastMouseY;
    private String notice = "Set up your IRC server, then press Connect. ESC returns to Client.";
    private boolean noticeError;
    private String hoveredTip = "";
    private String animatedTip = "";

    private ClientUi.Panel window;
    private ClientUi.Panel sidebar;
    private ClientUi.Panel conversationPanel;
    private ClientUi.Label serverLabel;
    private ClientUi.Label sidebarTitle;
    private ClientUi.Label conversationTitle;
    private ClientUi.Label conversationSubtitle;
    private ClientUi.Label composerHint;
    private ChatButton settingsButton;
    private ChatButton connectionButton;
    private ChatButton backButton;
    private ChatButton worldTab;
    private ChatButton partyTab;
    private ChatButton friendsTab;
    private ChatButton firstSidebarAction;
    private ChatButton secondSidebarAction;
    private ChatButton contactButton;
    private ChatLayout layout;
    private String renderedConversation = "";
    private int transcriptWidth = -1;
    private int transcriptHeight = -1;
    private ChatButton sendButton;
    private ScrollableContentPanel navigation;
    private ScrollableContentPanel transcript;
    private TextField composer;
    private ModalLayer modal;

    public ClientChatScreen() {
        super("ClientChatScreen");
        this.setListening(false);
        this.settings = this.service.settings();
        this.buildWindow();
        this.refreshService(true);
        this.layoutWindow(true);
        this.restoreDraft();
        if (WINDOW_STATE.modal != null) this.showModal(WINDOW_STATE.modal);
        else this.focusOnly(this.composer);
    }

    private void buildWindow() {
        this.window = new ClientUi.Panel(this, "irc-window", 0, 0, 850, 550, 0xFFFFFFFF, 14);
        this.addToList(this.window);
        ClientUi.label(this.window, "irc-title", 20, 18, 90, "Chat", ResourceRegistry.JelloMediumFont25, ClientUi.TEXT);
        this.serverLabel = this.label(this.window, "irc-server-status", 102, 24, 400, 22,
                ResourceRegistry.JelloLightFont14, this::serverSummary, this::connectionColor, false);
        this.settingsButton = this.button(this.window, "irc-settings", "Connection", false, () -> true,
                "Set IRC host, port, TLS, nickname and World / Party channels.", () -> this.openModal(ModalKind.CONNECTION, ""));
        this.connectionButton = this.button(this.window, "irc-connect", () -> this.connected ? "Disconnect" : this.connecting ? "Cancel" : "Connect",
                true, () -> true, () -> false, "Connect explicitly; saving settings never connects automatically.", this::toggleConnection);
        this.backButton = this.button(this.window, "irc-back", "Back", false, () -> true,
                "Return to Client; the IRC connection stays available.", this::returnToClient);

        this.sidebar = new ClientUi.Panel(this.window, "irc-sidebar", 14, 68, 210, 448, ClientUi.SURFACE, 10);
        this.window.addToList(this.sidebar);
        this.worldTab = this.button(this.sidebar, "irc-world", () -> "World", false, () -> true,
                () -> this.channel == ChatChannel.WORLD, "Open the configured World conversation.", () -> this.select(ChatChannel.WORLD, ""));
        this.partyTab = this.button(this.sidebar, "irc-party", () -> "Party", false, () -> true,
                () -> this.channel == ChatChannel.PARTY, "View the actual party channel, members and connection state.", () -> this.select(ChatChannel.PARTY, ""));
        this.friendsTab = this.button(this.sidebar, "irc-friends", () -> "Friends" + this.unreadSuffix(), false, () -> true,
                () -> this.channel == ChatChannel.FRIENDS, "Contacts, collapsible groups and direct messages.", () -> this.select(ChatChannel.FRIENDS, WINDOW_STATE.directPeer));
        this.worldTab.alignLeft = this.partyTab.alignLeft = this.friendsTab.alignLeft = true;
        this.sidebarTitle = this.label(this.sidebar, "irc-sidebar-title", 12, 133, 186, 20,
                ResourceRegistry.JelloLightFont14, this::sidebarHeading, () -> ClientUi.MUTED, false);
        this.navigation = this.scroll(this.sidebar, "irc-navigation");
        this.firstSidebarAction = this.button(this.sidebar, "irc-sidebar-primary", () -> this.channel == ChatChannel.FRIENDS ? "Add friend" : this.channel == ChatChannel.PARTY ? "Join / change" : "New DM",
                false, () -> true, () -> false, "Add a contact, choose a party channel or open a direct message.", () -> {
                    if (this.channel == ChatChannel.FRIENDS) this.openModal(ModalKind.ADD_FRIEND, "");
                    else if (this.channel == ChatChannel.PARTY) this.openModal(ModalKind.PARTY, "");
                    else this.openModal(ModalKind.NEW_MESSAGE, "");
                });
        this.secondSidebarAction = this.button(this.sidebar, "irc-sidebar-secondary", () -> this.channel == ChatChannel.FRIENDS ? "New group" : "Leave",
                false, () -> this.channel == ChatChannel.FRIENDS || !this.settings.partyChannel().isBlank(), () -> false,
                "Create a contact group, or leave and clear the saved party channel.", () -> {
                    if (this.channel == ChatChannel.FRIENDS) this.openModal(ModalKind.NEW_GROUP, "");
                    else this.openModal(ModalKind.LEAVE_PARTY, "");
                });

        this.conversationPanel = new ClientUi.Panel(this.window, "irc-conversation", 238, 68, 598, 448, 0xFFFFFFFF, 10);
        this.window.addToList(this.conversationPanel);
        this.conversationTitle = this.label(this.conversationPanel, "irc-conversation-title", 14, 12, 500, 24,
                ResourceRegistry.JelloMediumFont20, this::conversationHeading, () -> ClientUi.TEXT, false);
        this.conversationSubtitle = this.label(this.conversationPanel, "irc-conversation-subtitle", 14, 39, 500, 20,
                ResourceRegistry.JelloLightFont14, this::conversationSummary, () -> this.connected ? ClientUi.MUTED : this.connectionColor(), false);
        this.contactButton = this.button(this.conversationPanel, "irc-contact", "Contact…", false,
                () -> !this.peer.isBlank(), "View this contact's group, add, move or remove it.", () -> this.openModal(ModalKind.CONTACT, this.peer));
        this.transcript = this.scroll(this.conversationPanel, "irc-transcript");
        this.transcript.scrollStep = 48;
        this.composer = this.field(this.conversationPanel, "irc-composer", "", "Message…", 384, value -> {
            this.drafts.put(this.conversationKey(), value);
            WINDOW_STATE.channel = this.channel;
            WINDOW_STATE.peer = this.peer;
        });
        this.sendButton = this.button(this.conversationPanel, "irc-send", () -> WINDOW_STATE.pendingSends.containsKey(this.conversationKey()) ? "Sending…" : "Send", true,
                this::sendEnabled, () -> false, "Enter sends. Drafts clear only after IRC confirms the write.", this::sendMessage);
        this.composerHint = this.label(this.conversationPanel, "irc-composer-hint", 14, 0, 480, 18,
                ResourceRegistry.JelloLightFont14, this::composerSummary, () -> ClientUi.MUTED, false);
        this.window.addToList(new HintBar(this.window));
    }

    private ChatButton button(CustomGuiScreen parent, String id, String text, boolean primary,
                              BooleanSupplier enabled, String tip, Runnable action) {
        return this.button(parent, id, () -> text, primary, enabled, () -> false, tip, action);
    }

    private ChatButton button(CustomGuiScreen parent, String id, Supplier<String> text, boolean primary,
                              BooleanSupplier enabled, BooleanSupplier selected, String tip, Runnable action) {
        ChatButton button = new ChatButton(parent, id, 0, 0, 100, 30, text, primary, enabled, selected, tip, action);
        parent.addToList(button);
        return button;
    }

    private ClientUi.Label label(CustomGuiScreen parent, String id, int x, int y, int width, int height,
                                 TrueTypeFont font, Supplier<String> text, Supplier<Integer> color, boolean multiline) {
        ClientUi.Label label = new ClientUi.Label(parent, id, x, y, width, height, font, text, color, multiline);
        parent.addToList(label);
        return label;
    }

    private ScrollableContentPanel scroll(CustomGuiScreen parent, String id) {
        ScrollableContentPanel scroll = new ScrollableContentPanel(parent, id, 0, 0, 100, 100) {
            @Override
            public void draw(float opacity) {
                if ("irc-transcript".equals(this.name)) RenderUtil.drawRoundedButton(this.xA, this.yA,
                        this.widthA, this.heightA, 8, RenderUtil2.applyAlpha(0xFFF6F8FC, opacity));
                super.draw(opacity);
            }
        };
        if (!"irc-modal-form".equals(id)) scroll.getButtonList().setSize((content, container) -> { });
        scroll.setListening(false);
        scroll.setScrollable(true);
        scroll.getButtonList().setListening(false);
        scroll.scrollBar.setListening(false);
        parent.addToList(scroll);
        return scroll;
    }

    private TextField field(CustomGuiScreen parent, String id, String initial, String placeholder, int limit,
                            java.util.function.Consumer<String> changed) {
        TextField field = new ChatTextField(parent, id, initial, placeholder);
        field.setListening(false);
        field.addChangeListener(source -> {
            String value = source.getText() == null ? "" : source.getText();
            if (value.length() > limit) {
                int end = limit;
                if (end > 0 && Character.isHighSurrogate(value.charAt(end - 1))) end--;
                value = value.substring(0, end);
                source.setText(value);
            }
            changed.accept(value);
        });
        parent.addToList(field);
        return field;
    }

    private void layoutWindow(boolean force) {
        if (!force && this.widthA == this.layoutWidth && this.heightA == this.layoutHeight) return;
        this.layoutWidth = this.widthA;
        this.layoutHeight = this.heightA;
        this.layout = ChatLayout.fit(this.widthA, this.heightA);
        int width = this.layout.width();
        int height = this.layout.height();
        position(this.window, this.layout.x(), this.layout.y(), width, height);
        this.window.method13279(this.layout.scale(), this.layout.scale());
        int connectWidth = width < 700 ? 78 : 92;
        int settingsWidth = width < 700 ? 94 : 106;
        position(this.backButton, width - 68, 18, 50, 31);
        position(this.settingsButton, width - 76 - settingsWidth, 18, settingsWidth, 31);
        position(this.connectionButton, width - 84 - settingsWidth - connectWidth, 18, connectWidth, 31);
        this.serverLabel.setWidthA(this.connectionButton.getXA() - 114);
        int sideWidth = this.layout.sidebar();
        int bodyHeight = this.layout.bodyHeight();
        position(this.sidebar, 14, this.layout.bodyY(), sideWidth, bodyHeight);
        position(this.conversationPanel, this.layout.conversationX(), this.layout.bodyY(), this.layout.conversationWidth(), bodyHeight);
        position(this.worldTab, 10, 10, sideWidth - 20, 32);
        position(this.partyTab, 10, 49, sideWidth - 20, 32);
        position(this.friendsTab, 10, 88, sideWidth - 20, 32);
        this.sidebarTitle.setWidthA(sideWidth - 24);
        int sideButtonWidth = (sideWidth - 28) / 2;
        position(this.firstSidebarAction, 10, bodyHeight - 41, this.channel == ChatChannel.WORLD ? sideWidth - 20 : sideButtonWidth, 30);
        position(this.secondSidebarAction, 18 + sideButtonWidth, bodyHeight - 41, sideButtonWidth, 30);
        this.secondSidebarAction.setSelfVisible(this.channel != ChatChannel.WORLD);
        position(this.navigation, 6, this.layout.navigationY(), sideWidth - 12, this.layout.navigationHeight());
        this.layoutConversation();
        CustomGuiScreen hint = this.window.method13221("irc-hint");
        if (hint != null) position(hint, 20, height - 25, width - 40, 20);
        this.rebuildNavigation();
        this.rebuildTranscript(false);
        if (this.modal != null) this.modal.layoutModal();
    }

    private void layoutConversation() {
        int width = this.conversationPanel.getWidthA();
        int height = this.conversationPanel.getHeightA();
        boolean direct = this.channel == ChatChannel.FRIENDS && !this.peer.isBlank();
        this.conversationTitle.setWidthA(width - (direct ? 120 : 28));
        this.conversationSubtitle.setWidthA(width - 28);
        this.contactButton.setSelfVisible(direct);
        position(this.contactButton, width - 102, 12, 88, 29);
        position(this.transcript, 8, 66, width - 16, height - 145);
        position(this.composer, 14, height - 65, width - 110, 36);
        this.composer.setPlaceholder(this.canSend() ? "Message…" : "Write a draft…");
        position(this.sendButton, width - 86, height - 65, 72, 36);
        position(this.composerHint, 14, height - 24, width - 28, 18);
    }

    private static void position(CustomGuiScreen component, int x, int y, int width, int height) {
        component.setXA(x);
        component.setYA(y);
        component.setWidthA(Math.max(1, width));
        component.setHeightA(Math.max(1, height));
    }

    private void refreshService(boolean force) {
        if (this.closed) return;
        long revision = this.service.revision();
        boolean nowConnected = this.service.isConnected();
        boolean nowConnecting = this.service.isConnecting();
        String status = this.service.connectionStatus();
        String error = this.service.lastError();
        if (!force && revision == this.observedRevision && this.connected == nowConnected
                && this.connecting == nowConnecting && this.transportStatus.equals(status)
                && this.transportError.equals(error)) return;
        this.observedRevision = revision;
        this.connected = nowConnected;
        this.connecting = nowConnecting;
        this.transportStatus = status == null ? "" : status;
        this.transportError = error == null ? "" : error;
        String previousKey = this.conversationKey();
        this.settings = this.service.settings();
        if (!previousKey.equals(this.conversationKey()) && this.composer != null) {
            this.drafts.put(previousKey, this.composer.getText() == null ? "" : this.composer.getText());
            this.restoreDraft();
        }
        if (this.channel == ChatChannel.FRIENDS && !this.peer.isBlank()) this.service.markRead(ChatChannel.FRIENDS, this.peer);
        this.friends = this.service.friends();
        this.groups = this.service.groups();
        // Presence is IRC evidence only; cached contacts never imply an active session.
        this.onlineUsers = this.connected ? this.service.onlineUsers() : Set.of();
        this.partyMembers = this.connected ? this.service.partyMembers() : Set.of();
        this.conversations = this.service.conversations();
        if (this.navigation != null) {
            this.layoutConversation();
            this.rebuildNavigation();
            this.rebuildTranscript(false);
        }
    }

    private void select(ChatChannel selected, String nick) {
        this.drafts.put(this.conversationKey(), this.composer.getText() == null ? "" : this.composer.getText());
        this.channel = selected;
        this.peer = nick == null ? "" : nick.strip();
        if (selected == ChatChannel.FRIENDS) WINDOW_STATE.directPeer = this.peer;
        WINDOW_STATE.channel = this.channel;
        WINDOW_STATE.peer = this.peer;
        this.restoreDraft();
        this.refreshService(true);
        this.layoutWindow(true);
        this.rebuildTranscript(false);
        this.navigation.setScrollBarOffset(0);
        this.focusOnly(this.composer);
        this.setNotice(selected == ChatChannel.FRIENDS && this.peer.isBlank()
                ? "Choose a friend or use New DM to open a conversation." : "Conversation selected. Enter sends; ESC returns to Client.", false);
    }

    private void restoreDraft() {
        this.composer.setText(this.drafts.getOrDefault(this.conversationKey(), ""));
        this.composer.method13146();
    }

    private String conversationKey() {
        return this.channel.name() + ':' + this.conversationTarget().toLowerCase(Locale.ROOT);
    }

    private String conversationTarget() {
        if (this.channel == ChatChannel.WORLD) return this.settings.worldChannel();
        if (this.channel == ChatChannel.PARTY) return this.settings.partyChannel();
        return this.peer;
    }

    private void rebuildNavigation() {
        if (this.navigation == null) return;
        int offset = this.navigation.getScrollBarOffset();
        CustomGuiScreen content = this.navigation.getButtonList();
        content.clearChildren();
        int width = Math.max(80, this.navigation.getWidthA() - 20);
        int y = 2;
        if (this.channel == ChatChannel.FRIENDS) {
            for (String group : this.groups) {
                List<ChatService.Friend> members = this.friends.stream().filter(friend -> friend.group().equals(group))
                        .sorted(Comparator.comparing((ChatService.Friend friend) -> !this.friendOnline(friend))
                                .thenComparing(ChatService.Friend::nickname, String.CASE_INSENSITIVE_ORDER)).toList();
                long online = members.stream().filter(this::friendOnline).count();
                boolean collapsed = this.collapsedGroups.contains(group);
                String title = (collapsed ? "▸  " : "▾  ") + group + "  " + online + "/" + members.size();
                ChatButton groupButton = this.button(content, "group-" + y, title, false, () -> true,
                        "Click to expand or collapse " + group + ". The count shows online / saved contacts.", () -> {
                            if (!this.collapsedGroups.add(group)) this.collapsedGroups.remove(group);
                            this.rebuildNavigation();
                        });
                position(groupButton, 0, y, width, 29);
                y += 34;
                if (!collapsed) {
                    if (members.isEmpty()) {
                        this.label(content, "empty-group-" + y, 10, y, width - 12, 21,
                                ResourceRegistry.JelloLightFont14, () -> "No contacts in this group", () -> ClientUi.MUTED, false);
                        y += 26;
                    }
                    for (ChatService.Friend friend : members) {
                        final boolean onlineFriend = this.friendOnline(friend);
                        String subtitle = onlineFriend ? "Online · IRC" : "Offline";
                        String titleLine = friend.nickname() + (friend.unread() > 0 ? "  (" + friend.unread() + ")" : "");
                        this.addPersonRow(content, "friend-" + y, y, width, titleLine, subtitle, onlineFriend,
                                () -> this.peer.equalsIgnoreCase(friend.nickname()), () -> this.select(ChatChannel.FRIENDS, friend.nickname()));
                        y += 51;
                    }
                }
            }
            if (this.groups.isEmpty() && this.friends.isEmpty()) {
                y += this.navigationCopy(content, "No saved contacts. Add an IRC nickname or create a group.", y, width);
            }
            this.label(content, "recent-heading", 7, y + 6, width - 10, 24, ResourceRegistry.JelloLightFont14,
                    () -> "Direct messages", () -> ClientUi.MUTED, false);
            y += 34;
            ChatButton direct = this.button(content, "new-direct-message", "+  New DM", false, () -> true,
                    "Open a direct message by IRC nickname, including people outside your contacts.", () -> this.openModal(ModalKind.NEW_MESSAGE, ""));
            position(direct, 0, y, width, 29);
            y += 35;
            for (String nick : this.conversations) {
                int unread = this.service.unread(nick);
                this.addPersonRow(content, "recent-" + y, y, width, nick + (unread > 0 ? "  (" + unread + ")" : ""),
                        this.isOnline(nick) ? "Online · IRC" : "Offline · history", this.isOnline(nick),
                        () -> this.peer.equalsIgnoreCase(nick), () -> this.select(ChatChannel.FRIENDS, nick));
                y += 51;
            }
        } else {
            String target = this.conversationTarget();
            if (!target.isBlank()) {
                ChatButton channelRow = this.button(content, "current-channel", () -> target, false, () -> true, () -> true,
                        "This is the actual configured IRC channel.", () -> this.select(this.channel, ""));
                position(channelRow, 0, y, width, 31);
                y += 39;
            }
            String detail = !this.connected ? this.connecting ? "Connecting to IRC…\nMembers appear after the server confirms them."
                    : "Offline\nConnect to see real IRC members."
                    : target.isBlank() ? this.channel == ChatChannel.PARTY ? "No party channel selected. Use Join / change to choose one."
                    : "No World channel selected. Open Settings to choose one."
                    : "Connected · members reported by IRC";
            y += this.navigationCopy(content, detail, y, width);
            Set<String> people = this.channel == ChatChannel.PARTY ? this.partyMembers : this.onlineUsers;
            if (this.connected && !target.isBlank()) {
                for (String nick : people.stream().sorted(String.CASE_INSENSITIVE_ORDER).toList()) {
                    this.addPersonRow(content, "member-" + y, y, width, nick, "Online · open DM", true,
                            () -> false, () -> this.select(ChatChannel.FRIENDS, nick));
                    y += 51;
                }
                if (people.isEmpty()) y += this.navigationCopy(content, "No members have been reported by IRC yet.", y, width);
            }
        }
        content.setWidthA(width);
        content.setHeightA(Math.max(1, y + 8));
        this.navigation.setScrollBarOffset(Math.max(0, Math.min(offset, y + 8 - this.navigation.getHeightA())));
    }

    private int navigationCopy(CustomGuiScreen parent, String copy, int y, int width) {
        int height = Math.min(130, Math.max(40, wrap(ResourceRegistry.JelloLightFont14, copy, width - 14, 7).size()
                * (ResourceRegistry.JelloLightFont14.getHeight() + 3) + 8));
        this.label(parent, "navigation-copy-" + y, 7, y + 2, width - 14, height,
                ResourceRegistry.JelloLightFont14, () -> copy, () -> ClientUi.MUTED, true);
        return height + 7;
    }

    private void addPersonRow(CustomGuiScreen parent, String id, int y, int width, String title, String subtitle,
                              boolean online, BooleanSupplier selected, Runnable action) {
        PersonRow row = new PersonRow(parent, id, y, width, title, subtitle, online, selected, action);
        parent.addToList(row);
    }

    private void rebuildTranscript(boolean jumpToLatest) {
        if (this.transcript == null) return;
        List<ChatMessage> messages = this.service.messages(this.channel, this.conversationTarget());
        String key = this.conversationKey();
        int width = Math.max(90, this.transcript.getWidthA() - 22);
        boolean conversationChanged = !key.equals(this.renderedConversation);
        boolean sizeChanged = this.transcriptWidth != width || this.transcriptHeight != this.transcript.getHeightA();
        if (!jumpToLatest && !conversationChanged && !sizeChanged && this.visibleMessages.equals(messages)
                && !this.transcript.getButtonList().getChildren().isEmpty()) return;
        CustomGuiScreen content = this.transcript.getButtonList();
        int oldOffset = this.transcript.getScrollBarOffset();
        int oldHeight = this.transcriptHeight > 0 ? this.transcriptHeight : this.transcript.getHeightA();
        boolean atBottom = oldOffset + oldHeight >= content.getHeightA() - 30;
        if (conversationChanged) {
            this.rememberTranscript();
            ScrollPosition saved = WINDOW_STATE.scrollPositions.get(key);
            oldOffset = saved == null ? 0 : saved.offset();
            atBottom = saved == null || saved.latest();
        }
        this.renderedConversation = key;
        this.transcriptWidth = width;
        this.transcriptHeight = this.transcript.getHeightA();
        content.clearChildren();
        this.visibleMessages = messages;
        int y = 4;
        if (messages.isEmpty()) {
            String empty = this.channel == ChatChannel.FRIENDS && this.peer.isBlank()
                    ? "Choose a contact or open New DM.\nYour private conversations appear here."
                    : !this.connected ? "No messages in this conversation.\nSet up IRC and press Connect to start chatting."
                    : this.conversationTarget().isBlank() ? "Choose a channel before sending."
                    : "No messages in this conversation yet.\nMessages are sent through your connected IRC server.";
            this.label(content, "empty-transcript", 12, 16, width - 24, 110, ResourceRegistry.JelloLightFont18,
                    () -> empty, () -> ClientUi.MUTED, true);
            y = 132;
        } else {
            for (ChatMessage message : messages) {
                MessageRow row = new MessageRow(content, message, y, width);
                content.addToList(row);
                y += row.getHeightA() + 10;
            }
        }
        content.setWidthA(width);
        content.setHeightA(y + 4);
        this.transcript.setScrollBarOffset(jumpToLatest || atBottom ? Math.max(0, y + 4 - this.transcript.getHeightA())
                : Math.max(0, Math.min(oldOffset, y + 4 - this.transcript.getHeightA())));
    }

    private void rememberTranscript() {
        if (this.transcript == null || this.renderedConversation.isBlank()) return;
        int offset = this.transcript.getScrollBarOffset();
        int height = this.transcriptHeight > 0 ? this.transcriptHeight : this.transcript.getHeightA();
        boolean latest = offset + height >= this.transcript.getButtonList().getHeightA() - 30;
        WINDOW_STATE.scrollPositions.put(this.renderedConversation, new ScrollPosition(offset, latest));
    }

    private boolean sendEnabled() {
        String text = this.composer == null || this.composer.getText() == null ? "" : this.composer.getText().strip();
        return this.canSend() && !WINDOW_STATE.pendingSends.containsKey(this.conversationKey())
                && !text.isBlank() && text.length() <= 384 && text.indexOf('\r') < 0 && text.indexOf('\n') < 0;
    }

    private void sendMessage() {
        String text = this.composer.getText() == null ? "" : this.composer.getText().strip();
        if (WINDOW_STATE.pendingSends.containsKey(this.conversationKey())) {
            this.setNotice("Waiting for IRC to confirm the previous write. Your draft is kept.", false);
            return;
        }
        if (this.settings.host().isBlank()) {
            this.setNotice("IRC is not configured. Open Settings, save a server, then press Connect. Draft kept.", true);
            return;
        }
        if (!this.connected) {
            this.setNotice(this.connecting ? "IRC is still connecting. Please wait; your draft is kept."
                    : "IRC is offline. Press Connect before sending. Your draft is kept.", true);
            return;
        }
        if (this.conversationTarget().isBlank()) {
            this.setNotice(this.channel == ChatChannel.PARTY ? "Choose a party channel with Join / change first."
                    : this.channel == ChatChannel.FRIENDS ? "Choose a friend or open New DM first." : "Set a World channel in Settings first.", true);
            return;
        }
        if (text.isBlank() || text.length() > 384 || text.indexOf('\r') >= 0 || text.indexOf('\n') >= 0) {
            this.setNotice("Enter a message of 1–384 characters on a single line.", true);
            return;
        }
        try {
            long previousId = this.service.messages(this.channel, this.conversationTarget()).stream().mapToLong(ChatMessage::id).max().orElse(0);
            if (!this.service.send(this.channel, this.conversationTarget(), text)) {
                this.setNotice("Could not send: " + this.service.lastError() + ". Draft kept.", true);
                this.refreshService(true);
                return;
            }
            WINDOW_STATE.pendingSends.put(this.conversationKey(), new PendingSend(this.channel, this.conversationTarget(),
                    text, this.composer.getText(), previousId));
            this.setNotice("Sending through IRC to " + this.conversationTarget() + "… Draft kept until the write succeeds.", false);
            this.refreshService(true);
            this.reconcilePendingSends();
            this.focusOnly(this.composer);
        } catch (IllegalArgumentException | IllegalStateException error) {
            this.setNotice(messageFor(error) + ". Draft kept.", true);
            this.refreshService(true);
        }
    }

    private void reconcilePendingSends() {
        for (Map.Entry<String, PendingSend> entry : List.copyOf(WINDOW_STATE.pendingSends.entrySet())) {
            PendingSend pending = entry.getValue();
            boolean confirmed = this.service.messages(pending.channel(), pending.target()).stream()
                    .anyMatch(message -> message.outgoing() && message.id() > pending.previousId() && message.text().equals(pending.text()));
            if (confirmed) {
                WINDOW_STATE.pendingSends.remove(entry.getKey());
                if (entry.getKey().equals(this.conversationKey()) && pending.draft().equals(this.composer.getText())) {
                    this.composer.setText("");
                    this.drafts.remove(entry.getKey());
                    this.rebuildTranscript(true);
                } else if (pending.draft().equals(this.drafts.get(entry.getKey()))) {
                    this.drafts.remove(entry.getKey());
                }
                this.setNotice("Sent through IRC to " + pending.target() + ".", false);
            } else if (!this.connected && !this.connecting) {
                WINDOW_STATE.pendingSends.remove(entry.getKey());
                this.setNotice("IRC did not complete the send to " + pending.target() + ". Draft kept.", true);
            }
        }
    }

    private void toggleConnection() {
        if (this.connected || this.connecting) {
            this.service.disconnect();
            this.setNotice("Disconnected. Contacts remain saved; messages are not sent while offline.", false);
        } else if (this.settings.host().isBlank()) {
            this.setNotice("Set a server host in Settings, save it, then press Connect.", true);
            this.openModal(ModalKind.CONNECTION, "");
        } else {
            this.service.connect();
            this.setNotice("Connecting to " + this.settings.host() + "…", false);
        }
        this.refreshService(true);
    }

    private boolean canSend() {
        if (!this.connected || this.settings.host().isBlank() || this.conversationTarget().isBlank()) return false;
        return this.channel == ChatChannel.FRIENDS || this.service.joinedChannels().stream()
                .anyMatch(joined -> joined.equalsIgnoreCase(this.conversationTarget()));
    }

    private boolean friendOnline(ChatService.Friend friend) {
        return this.connected && friend.online();
    }

    private boolean isOnline(String nick) {
        return this.connected && this.onlineUsers.stream().anyMatch(user -> user.equalsIgnoreCase(nick));
    }

    private ChatService.Friend selectedFriend() {
        if (this.channel != ChatChannel.FRIENDS || this.peer.isBlank()) return null;
        return this.friends.stream().filter(friend -> friend.nickname().equalsIgnoreCase(this.peer)).findFirst().orElse(null);
    }

    private String unreadSuffix() {
        int unread = this.conversations.stream().mapToInt(this.service::unread).sum();
        return unread == 0 ? "" : " · " + unread;
    }

    private String serverSummary() {
        if (this.settings.host().isBlank()) return "●  Not configured · open Settings, then Connect";
        String state = this.connected ? "Connected" : this.connecting ? "Connecting…" : "Offline";
        String detail = !this.transportError.isBlank() ? this.transportError : this.transportStatus;
        return "●  " + state + "  ·  " + this.settings.nickname() + " @ " + this.settings.host() + ':' + this.settings.port()
                + (this.settings.tls() ? "  TLS" : "") + (detail.isBlank() || detail.equalsIgnoreCase(state) ? "" : "  ·  " + detail);
    }

    private int connectionColor() {
        return this.connected ? ONLINE : this.connecting ? AMBER : !this.transportError.isBlank() ? ClientUi.ERROR : ClientUi.MUTED;
    }

    private String sidebarHeading() {
        if (this.channel == ChatChannel.FRIENDS) return "Contacts · " + this.friends.size();
        if (this.channel == ChatChannel.PARTY) return "Party · " + this.partyMembers.size() + " members";
        return "IRC · " + this.onlineUsers.size() + " users visible";
    }

    private String conversationHeading() {
        if (this.channel == ChatChannel.FRIENDS) return this.peer.isBlank() ? "Direct messages" : this.peer;
        String target = this.conversationTarget();
        return this.channel.displayName() + (target.isBlank() ? " · no channel" : "  " + target);
    }

    private String conversationSummary() {
        if (!this.connected) return this.connecting ? "Connecting… · messages stay as drafts" : "Offline · connect to send and see IRC presence";
        if (this.channel != ChatChannel.FRIENDS && !this.conversationTarget().isBlank() && !this.canSend())
            return "Joining " + this.conversationTarget() + "… · your draft is kept";
        if (this.channel == ChatChannel.PARTY) return this.settings.partyChannel().isBlank() ? "No party channel · use Join / change"
                : this.settings.partyChannel() + " · " + this.partyMembers.size() + " members reported by IRC";
        if (this.channel == ChatChannel.WORLD) return this.settings.worldChannel().isBlank() ? "Set a World channel in Settings"
                : this.settings.worldChannel() + " · connected · IRC users visible in the sidebar";
        if (this.peer.isBlank()) return "Select a contact or use New DM";
        ChatService.Friend contact = this.selectedFriend();
        return (this.isOnline(this.peer) ? "Online · IRC" : "Offline / not visible to IRC")
                + (contact == null ? " · not saved as a contact" : " · " + contact.group());
    }

    private String composerSummary() {
        int length = this.composer == null || this.composer.getText() == null ? 0 : this.composer.getText().length();
        String detail = WINDOW_STATE.pendingSends.containsKey(this.conversationKey()) ? "Sending… · draft kept"
                : this.canSend() ? "Enter to send" : this.connecting ? "Connecting… · draft only" : !this.connected ? "Offline · draft only"
                : this.conversationTarget().isBlank() ? "Select a conversation" : "Joining channel… · draft only";
        return detail + "  ·  " + length + "/384";
    }

    private void setNotice(String message, boolean error) {
        this.notice = message == null ? "" : message;
        this.noticeError = error;
    }

    private void openModal(ModalKind kind, String target) {
        if (this.modal != null) return;
        ModalDraft draft = new ModalDraft(kind, target);
        switch (kind) {
            case CONNECTION -> {
                draft.values.put("host", this.settings.host());
                draft.values.put("port", Integer.toString(this.settings.port()));
                draft.values.put("nickname", this.settings.nickname());
                draft.values.put("world", this.settings.worldChannel());
                draft.values.put("party", this.settings.partyChannel());
                draft.tls = this.settings.tls();
            }
            case PARTY -> draft.values.put("party", this.settings.partyChannel());
            case ADD_FRIEND, NEW_MESSAGE -> {
                draft.values.put("nickname", target);
                draft.values.put("group", this.groups.isEmpty() ? "Friends" : this.groups.get(0));
            }
            case MOVE_FRIEND -> {
                ChatService.Friend friend = this.selectedFriend();
                draft.values.put("group", friend == null ? "Friends" : friend.group());
            }
            case NEW_GROUP -> draft.values.put("group", "");
            default -> { }
        }
        this.showModal(draft);
    }

    private void showModal(ModalDraft draft) {
        this.clearFocus(this.window);
        WINDOW_STATE.modal = draft;
        this.modal = new ModalLayer(draft);
        this.addToList(this.modal);
        this.modal.method13242();
        if (!this.modal.fields.isEmpty()) this.focusOnly(this.modal.fields.get(0));
    }

    private void closeModal() {
        if (this.modal != null) {
            this.modal.setSelfVisible(false);
            this.method13234(this.modal);
            this.modal = null;
        }
        WINDOW_STATE.modal = null;
        this.hoveredTip = "";
        this.focusOnly(this.composer);
    }

    private void submitModal() {
        if (this.modal == null) return;
        ModalDraft draft = this.modal.draft;
        try {
            switch (draft.kind) {
                case CONNECTION -> {
                    String host = draft.value("host");
                    if (!host.isEmpty() && (!host.matches("[A-Za-z0-9._:\\[\\]-]+") || host.length() > 253))
                        throw new IllegalArgumentException("Use a host name or IP address without a URL or spaces.");
                    int port;
                    try { port = Integer.parseInt(draft.value("port")); }
                    catch (NumberFormatException invalid) { throw new IllegalArgumentException("Port must be a number from 1 to 65535."); }
                    if (port < 1 || port > 65535) throw new IllegalArgumentException("Port must be between 1 and 65535.");
                    String nick = draft.value("nickname");
                    requireNickname(nick);
                    String world = validateChannel(draft.value("world"));
                    String party = validateChannel(draft.value("party"));
                    this.service.configure(new ChatService.Settings(host, port, draft.tls, nick, world, party));
                    this.setNotice("Settings saved. IRC is disconnected; press Connect when ready.", false);
                }
                case PARTY -> {
                    String party = validateChannel(draft.value("party"));
                    if (party.isBlank()) throw new IllegalArgumentException("Enter a party channel, or use Leave to clear it.");
                    this.service.setPartyChannel(party);
                    this.setNotice("Party channel saved as " + party + ". Press Connect to join IRC.", false);
                }
                case LEAVE_PARTY -> {
                    this.service.setPartyChannel("");
                    this.setNotice("Party channel cleared. IRC disconnected; press Connect to rejoin World.", false);
                }
                case ADD_FRIEND -> {
                    String nickname = draft.value("nickname");
                    requireNickname(nickname);
                    String group = validateGroup(draft.value("group"));
                    if (this.friends.stream().anyMatch(friend -> friend.nickname().equalsIgnoreCase(nickname)))
                        throw new IllegalArgumentException("That contact already exists. Use Move friend to change its group.");
                    this.service.addFriend(nickname, group);
                    this.setNotice("Saved " + nickname + " in " + group + ". Presence comes from IRC.", false);
                }
                case NEW_GROUP -> {
                    String group = validateGroup(draft.value("group"));
                    if (this.groups.stream().anyMatch(existing -> existing.equalsIgnoreCase(group)))
                        throw new IllegalArgumentException("A group with that name already exists.");
                    this.service.createGroup(group);
                    this.collapsedGroups.remove(group);
                    this.setNotice("Created group " + group + ".", false);
                }
                case MOVE_FRIEND -> {
                    String group = validateGroup(draft.value("group"));
                    this.service.moveFriend(draft.target, group);
                    this.collapsedGroups.remove(group);
                    this.setNotice("Moved " + draft.target + " to " + group + ".", false);
                }
                case DELETE_FRIEND -> {
                    this.service.removeFriend(draft.target);
                    this.setNotice("Removed " + draft.target + " from saved contacts. Conversation history remains in this session.", false);
                }
                case CONTACT -> { }
                case NEW_MESSAGE -> {
                    String nickname = draft.value("nickname");
                    requireNickname(nickname);
                    this.closeModal();
                    this.select(ChatChannel.FRIENDS, nickname);
                    return;
                }
            }
            this.closeModal();
            this.refreshService(true);
            this.layoutWindow(true);
        } catch (IOException error) {
            draft.error = "Could not save: " + messageFor(error);
        } catch (IllegalArgumentException | IllegalStateException error) {
            draft.error = messageFor(error);
        }
    }

    private static void requireNickname(String nickname) {
        if (nickname.isBlank() || nickname.length() > 32
                || !nickname.matches("[A-Za-z_\\[\\]\\\\`^{}|][A-Za-z0-9_\\-\\[\\]\\\\`^{}|]*"))
            throw new IllegalArgumentException("Nickname: 1–32 IRC letters, numbers or symbols; start with a letter or symbol.");
    }

    private static String validateChannel(String input) {
        if (input.isBlank()) return "";
        String value = input.startsWith("#") || input.startsWith("&") ? input : '#' + input;
        if (value.length() < 2 || value.length() > 96 || value.codePoints().anyMatch(c -> c <= 32 || c == 127 || c == ',' || c == ':' || c == 7))
            throw new IllegalArgumentException("Channel names need 1–95 characters after # or &, without spaces, commas or colons.");
        return value;
    }

    private static String validateGroup(String input) {
        if (input.isBlank() || input.length() > 64 || input.codePoints().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Use a group name of 1–64 characters without control characters.");
        return input;
    }

    private static String messageFor(Throwable error) {
        return error.getMessage() == null || error.getMessage().isBlank() ? "Operation failed. Please retry." : error.getMessage();
    }

    private void focusOnly(TextField target) {
        this.clearFocus(this);
        target.method13242();
    }

    private void clearFocus(CustomGuiScreen parent) {
        parent.setFocused(false);
        for (CustomGuiScreen child : parent.getChildren()) this.clearFocus(child);
    }

    private void returnToClient() {
        if (this.closed) return;
        this.closeModal();
        Minecraft.getInstance().displayGuiScreen(new ClientHolder(new StringTextComponent("Client")));
    }

    @Override
    public void keyPressed(int keyCode) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (this.modal != null) this.closeModal();
            else this.returnToClient();
            return;
        }
        if (this.modal != null) {
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) this.submitModal();
            else if (keyCode == GLFW.GLFW_KEY_TAB) this.modal.focusNextField();
            else this.modal.keyPressed(keyCode);
            return;
        }
        if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) && this.composer.isFocused()) {
            this.sendMessage();
            return;
        }
        if (keyCode == GLFW.GLFW_KEY_TAB) {
            this.focusOnly(this.composer);
            return;
        }
        super.keyPressed(keyCode);
    }

    @Override
    public void charTypedCodePoint(int codePoint) {
        if (this.modal != null) this.modal.charTypedCodePoint(codePoint);
        else super.charTypedCodePoint(codePoint);
    }

    @Override
    public void charTyped(char typed) {
        if (this.modal != null) this.modal.charTyped(typed);
        else super.charTyped(typed);
    }

    @Override
    public boolean onClick(int mouseX, int mouseY, int button) {
        return this.modal != null ? this.modal.onClick(mouseX, mouseY, button) : super.onClick(mouseX, mouseY, button);
    }

    @Override
    public void onClick2(int mouseX, int mouseY, int button) {
        if (this.modal != null) this.modal.onClick2(mouseX, mouseY, button);
        else super.onClick2(mouseX, mouseY, button);
    }

    @Override
    public void onScroll(float scroll) {
        if (this.modal != null) {
            if (this.modal.form.method13114(this.lastMouseX, this.lastMouseY)) this.modal.form.onScroll(scroll);
        } else if (this.navigation.method13114(this.lastMouseX, this.lastMouseY)) {
            this.navigation.onScroll(scroll);
        } else if (this.transcript.method13114(this.lastMouseX, this.lastMouseY)) {
            this.transcript.onScroll(scroll);
        }
    }

    @Override
    public void modifierPressed(int keyCode) {
        if (this.modal != null) this.modal.modifierPressed(keyCode);
        else super.modifierPressed(keyCode);
    }

    @Override
    public void updatePanelDimensions(int mouseX, int mouseY) {
        this.lastMouseX = mouseX;
        this.lastMouseY = mouseY;
        super.updatePanelDimensions(mouseX, mouseY);
        this.layoutWindow(false);
    }

    @Override
    public void onFrame() {
        super.onFrame();
        this.layoutWindow(false);
        this.refreshService(false);
        this.reconcilePendingSends();
    }

    /** Ignore legacy GUI/profile hooks; chat state is owned by the service and this window. */
    @Override
    public void loadConfig(JsonObject ignored) {
        this.setWidthA(GuiManager.getScreenWidth());
        this.setHeightA(GuiManager.getScreenHeight());
        this.layoutWindow(true);
    }

    @Override
    protected boolean usesGuiBlur() {
        return true;
    }

    @Override
    public int getFPS() {
        return 60;
    }

    @Override
    public void onShown() {
        this.closed = false;
        this.opening.changeDirection(Animation.Direction.FORWARDS);
        this.opening.updateStartTime(0.0F);
        super.onShown();
        this.refreshService(true);
    }

    @Override
    protected UiTransform getContentTransform() {
        return UiScreenLayout.openingTransform(this.widthA, this.heightA, this.opening.calcPercent());
    }

    @Override
    public void draw(float partialTicks) {
        float progress = this.opening.calcPercent();
        RenderUtil.drawRoundedButton(0, 0, this.widthA, this.heightA, 0,
                RenderUtil2.applyAlpha(0xFF07111D, 0.34F * progress));
        this.hoveredTip = "";
        super.draw(progress);
    }

    @Override
    public void onRemoved() {
        this.rememberTranscript();
        this.drafts.put(this.conversationKey(), this.composer.getText() == null ? "" : this.composer.getText());
        WINDOW_STATE.channel = this.channel;
        WINDOW_STATE.peer = this.peer;
        this.closed = true;
        super.onRemoved();
    }

    private static final class ChatTextField extends TextField {
        private ChatTextField(CustomGuiScreen parent, String id, String initial, String placeholder) {
            super(parent, id, 0, 0, 200, 36,
                    new ColorHelper(ClientUi.ACCENT, ClientUi.ACCENT).setTextColor(ClientUi.TEXT),
                    initial, placeholder, ResourceRegistry.JelloLightFont18);
            this.setRoundedThingy(false);
        }

        @Override
        public void draw(float opacity) {
            RenderUtil.drawRoundedButton(this.xA, this.yA, this.widthA, this.heightA, 7,
                    RenderUtil2.applyAlpha(this.isFocused() ? ClientUi.ACCENT : 0xFFDCE5EF, opacity));
            RenderUtil.drawRoundedButton(this.xA + 1, this.yA + 1, this.widthA - 2, this.heightA - 2, 6,
                    RenderUtil2.applyAlpha(this.isFocused() ? 0xFFFFFFFF : 0xFFF8FAFD, opacity));
            super.draw(opacity);
        }
    }

    private class ChatButton extends Button {
        private final Supplier<String> title;
        private final boolean primary;
        private final BooleanSupplier enabled;
        private final BooleanSupplier selected;
        private final String tip;
        private boolean alignLeft;

        private ChatButton(CustomGuiScreen parent, String id, int x, int y, int width, int height,
                           Supplier<String> title, boolean primary, BooleanSupplier enabled,
                           BooleanSupplier selected, String tip, Runnable action) {
            super(parent, id, x, y, width, height, new ColorHelper(0xFFE3EBF6, 0xFFD6E3F3), "", ResourceRegistry.JelloLightFont18);
            this.title = title;
            this.primary = primary;
            this.enabled = enabled;
            this.selected = selected;
            this.tip = tip;
            this.setListening(false);
            this.field20586 = 7;
            this.onClick((button, mouseButton) -> {
                if (mouseButton != 0 || !this.enabled.getAsBoolean() || ClientChatScreen.this.closed) return;
                Minecraft.getInstance().getSoundHandler().play(SimpleSound.master(SoundEvents.UI_BUTTON_CLICK, 1.0F));
                ClientChatScreen.this.runThisOnDimensionUpdate(() -> {
                    if (!ClientChatScreen.this.closed && this.isVisible()
                            && (ClientChatScreen.this.modal == null || this.isDescendantOf(ClientChatScreen.this.modal))) action.run();
                });
            });
        }

        @Override
        public void draw(float opacity) {
            boolean available = this.enabled.getAsBoolean();
            boolean selected = this.selected.getAsBoolean();
            boolean hot = available && this.method13298();
            float hover = available ? this.field20584 : 0;
            int fill = !available ? 0xFFEDF1F6 : this.primary ? ClientUiMotion.color(ClientUi.ACCENT, 0xFF6B9EE6, hover)
                    : selected ? 0xFFE6F0FF : ClientUiMotion.color(0xFFFFFFFF, 0xFFEFF4FC, hover);
            int border = available && (this.primary || selected) ? fill : 0xFFDCE5F0;
            int ink = !available ? 0xFF8D9AAB : this.primary ? 0xFFFFFFFF : selected ? ClientUi.ACCENT : ClientUi.TEXT;
            RenderUtil.drawRoundedButton(this.xA, this.yA, this.widthA, this.heightA, 7,
                    RenderUtil2.applyAlpha(border, opacity));
            RenderUtil.drawRoundedButton(this.xA + 1, this.yA + 1, this.widthA - 2, this.heightA - 2, 6,
                    RenderUtil2.applyAlpha(fill, opacity));
            this.setFont(this.widthA < 112 ? ResourceRegistry.JelloLightFont14 : ResourceRegistry.JelloLightFont18);
            String text = ClientUi.ellipsize(this.font, this.title.get(), this.widthA - (this.alignLeft ? 26 : 14));
            RenderUtil.drawString(this.font, this.xA + (this.alignLeft ? 13 : (this.widthA - this.font.getWidth(text)) / 2.0F),
                    this.yA + (this.heightA - this.font.getHeight()) / 2.0F, text, RenderUtil2.applyAlpha(ink, opacity));
            if (this.method13298() && (ClientChatScreen.this.modal == null || this.isDescendantOf(ClientChatScreen.this.modal)))
                ClientChatScreen.this.hoveredTip = this.tip;
        }

        private boolean isDescendantOf(CustomGuiScreen ancestor) {
            for (CustomGuiScreen current = this.parent; current != null; current = current.parent)
                if (current == ancestor) return true;
            return false;
        }
    }

    private final class PersonRow extends ChatButton {
        private final String title;
        private final String subtitle;
        private final boolean online;
        private final BooleanSupplier selected;

        private PersonRow(CustomGuiScreen parent, String id, int y, int width, String title, String subtitle,
                          boolean online, BooleanSupplier selected, Runnable action) {
            super(parent, id, 2, y, width - 2, 46, () -> "", false, () -> true, selected,
                    title + " · " + subtitle + " · click to open a direct message", action);
            this.title = title;
            this.subtitle = subtitle;
            this.online = online;
            this.selected = selected;
        }

        @Override
        public void draw(float opacity) {
            super.draw(opacity);
            int color = this.selected.getAsBoolean() ? ClientUi.ACCENT : ClientUi.TEXT;
            RenderUtil.drawRoundedButton(this.xA + 8, this.yA + 16, 6, 6, 3,
                    RenderUtil2.applyAlpha(this.online ? ONLINE : 0xFF9DAAB8, opacity));
            RenderUtil.drawString(ResourceRegistry.JelloLightFont18, this.xA + 22, this.yA + 4,
                    ClientUi.ellipsize(ResourceRegistry.JelloLightFont18, this.title, this.widthA - 29), RenderUtil2.applyAlpha(color, opacity));
            RenderUtil.drawString(ResourceRegistry.JelloLightFont14, this.xA + 22, this.yA + 27,
                    ClientUi.ellipsize(ResourceRegistry.JelloLightFont14, this.subtitle, this.widthA - 29),
                    RenderUtil2.applyAlpha(ClientUi.MUTED, opacity));
        }
    }

    private final class MessageRow extends CustomGuiScreen {
        private final ChatMessage message;
        private final List<String> lines;

        private MessageRow(CustomGuiScreen parent, ChatMessage message, int y, int width) {
            super(parent, "message-" + message.id(), 8, y, width - 16, 60);
            this.message = message;
            if (message.outgoing()) {
                this.widthA = Math.max(110, Math.round(this.widthA * 0.9F));
                this.xA = width - this.widthA - 8;
            }
            this.setListening(false);
            this.setHovered(false);
            this.lines = wrap(ResourceRegistry.JelloLightFont18, message.text(), this.widthA - 24, Integer.MAX_VALUE);
            this.heightA = 35 + this.lines.size() * (ResourceRegistry.JelloLightFont18.getHeight() + 3);
        }

        @Override
        public void draw(float opacity) {
            RenderUtil.drawRoundedButton(this.xA, this.yA, this.widthA, this.heightA, 8,
                    RenderUtil2.applyAlpha(this.message.outgoing() ? 0xFFE3EEFC : 0xFFFFFFFF, opacity));
            String sender = this.message.sender() + (this.message.outgoing() ? " · You" : "");
            String time = TIME.format(Instant.ofEpochMilli(this.message.timestamp()));
            int timeWidth = ResourceRegistry.JelloLightFont14.getWidth(time);
            RenderUtil.drawString(ResourceRegistry.JelloLightFont14, this.xA + 11, this.yA + 8,
                    ClientUi.ellipsize(ResourceRegistry.JelloLightFont14, sender, this.widthA - timeWidth - 35),
                    RenderUtil2.applyAlpha(this.message.outgoing() ? ClientUi.ACCENT : ClientUi.TEXT, opacity));
            RenderUtil.drawString(ResourceRegistry.JelloLightFont14, this.xA + this.widthA - timeWidth - 10, this.yA + 8,
                    time, RenderUtil2.applyAlpha(ClientUi.MUTED, opacity));
            for (int index = 0; index < this.lines.size(); index++) {
                RenderUtil.drawString(ResourceRegistry.JelloLightFont18, this.xA + 11,
                        this.yA + 29 + index * (ResourceRegistry.JelloLightFont18.getHeight() + 3),
                        this.lines.get(index), RenderUtil2.applyAlpha(ClientUi.TEXT, opacity));
            }
        }
    }

    private static List<String> wrap(TrueTypeFont font, String text, int width, int maxLines) {
        List<String> lines = new ArrayList<>();
        String remaining = text == null ? "" : text.replace('\r', ' ');
        while (!remaining.isEmpty() && lines.size() < maxLines) {
            int end = 0;
            int space = -1;
            while (end < remaining.length() && remaining.charAt(end) != '\n') {
                int next = remaining.offsetByCodePoints(end, 1);
                if (font.getWidth(remaining.substring(0, next)) > Math.max(1, width)) break;
                if (remaining.charAt(end) == ' ') space = end;
                end = next;
            }
            if (end == remaining.length()) {
                lines.add(remaining);
                remaining = "";
            } else if (remaining.charAt(end) == '\n') {
                lines.add(remaining.substring(0, end));
                remaining = remaining.substring(end + 1);
            } else {
                if (end == 0) end = remaining.offsetByCodePoints(0, 1);
                else if (space > 0) end = space;
                lines.add(ClientUi.ellipsize(font, remaining.substring(0, end).stripTrailing(), width));
                remaining = remaining.substring(end).stripLeading();
            }
        }
        if (lines.isEmpty()) lines.add("");
        if (!remaining.isEmpty()) {
            int last = lines.size() - 1;
            String line = lines.get(last);
            while (!line.isEmpty() && font.getWidth(line + "…") > width) line = line.substring(0, line.offsetByCodePoints(line.length(), -1));
            lines.set(last, ClientUi.ellipsize(font, line + "…", width));
        }
        return lines;
    }

    private final class HintBar extends CustomGuiScreen {
        private HintBar(CustomGuiScreen parent) {
            super(parent, "irc-hint", 18, 499, 784, 22);
            this.setListening(false);
            this.setHovered(false);
        }

        @Override
        public void draw(float opacity) {
            String text = ClientChatScreen.this.noticeError || ClientChatScreen.this.hoveredTip.isBlank()
                    ? ClientChatScreen.this.notice : ClientChatScreen.this.hoveredTip;
            if (!text.equals(ClientChatScreen.this.animatedTip)) {
                ClientChatScreen.this.animatedTip = text;
                ClientChatScreen.this.tipAnimation.changeDirection(Animation.Direction.FORWARDS);
                ClientChatScreen.this.tipAnimation.updateStartTime(0.0F);
            }
            float progress = ClientChatScreen.this.tipAnimation.calcPercent();
            int color = ClientChatScreen.this.noticeError ? ClientUi.ERROR : ClientUi.MUTED;
            RenderUtil.drawString(ResourceRegistry.JelloLightFont14, this.xA, this.yA + (1.0F - progress) * 3,
                    ClientUi.ellipsize(ResourceRegistry.JelloLightFont14, text, this.widthA),
                    RenderUtil2.applyAlpha(color, opacity * (0.4F + 0.6F * progress)));
        }
    }

    private final class ModalLayer extends CustomGuiScreen {
        private final ModalDraft draft;
        private final Animation animation = new Animation(160, 0);
        private final ClientUi.Panel card;
        private final ScrollableContentPanel form;
        private final List<TextField> fields = new ArrayList<>();
        private final ClientUi.Label errorLabel;
        private final ChatButton cancel;
        private final ChatButton confirm;
        private final List<CustomGuiScreen> stretch = new ArrayList<>();
        private int nextY;

        private ModalLayer(ModalDraft draft) {
            super(ClientChatScreen.this, "irc-modal-" + draft.kind.name().toLowerCase(Locale.ROOT), 0, 0,
                    ClientChatScreen.this.widthA, ClientChatScreen.this.heightA);
            this.draft = draft;
            this.setListening(false);
            this.setReAddChildren(true);
            this.card = new ClientUi.Panel(this, "irc-modal-card", 0, 0, 460, 440, 0xFFFCFDFE, 14);
            this.addToList(this.card);
            ClientUi.label(this.card, "irc-modal-title", 20, 17, 416, this.title(), ResourceRegistry.JelloMediumFont20, ClientUi.TEXT);
            ClientUi.label(this.card, "irc-modal-escape", 20, 47, 416, "ESC closes this dialog · scroll for all fields", ResourceRegistry.JelloLightFont14, ClientUi.MUTED);
            this.form = ClientChatScreen.this.scroll(this.card, "irc-modal-form");
            this.errorLabel = ClientChatScreen.this.label(this.card, "irc-modal-error", 20, 0, 416, 36,
                    ResourceRegistry.JelloLightFont14, () -> this.draft.error, () -> ClientUi.ERROR, true);
            this.cancel = ClientChatScreen.this.button(this.card, "irc-modal-cancel", "Cancel", false, () -> true,
                    "Close without applying these edits.", ClientChatScreen.this::closeModal);
            this.confirm = ClientChatScreen.this.button(this.card, "irc-modal-confirm", this.confirmTitle(), true, () -> true,
                    "Apply this operation. Connection settings never connect automatically.", ClientChatScreen.this::submitModal);
            this.buildForm();
            this.layoutModal();
            this.animation.changeDirection(Animation.Direction.FORWARDS);
            this.animation.updateStartTime(0.0F);
        }

        private String title() {
            return switch (this.draft.kind) {
                case CONNECTION -> "Connection settings";
                case PARTY -> "Join / change party";
                case LEAVE_PARTY -> "Leave party";
                case CONTACT -> this.draft.target;
                case ADD_FRIEND -> "Add friend";
                case NEW_GROUP -> "New group";
                case MOVE_FRIEND -> "Move friend";
                case DELETE_FRIEND -> "Delete friend";
                case NEW_MESSAGE -> "New direct message";
            };
        }

        private String confirmTitle() {
            return switch (this.draft.kind) {
                case CONNECTION -> "Save settings";
                case PARTY -> "Save channel";
                case CONTACT -> "Done";
                case LEAVE_PARTY -> "Leave party";
                case ADD_FRIEND -> "Add friend";
                case NEW_GROUP -> "Create group";
                case MOVE_FRIEND -> "Move friend";
                case DELETE_FRIEND -> "Delete friend";
                case NEW_MESSAGE -> "Open DM";
            };
        }

        private void buildForm() {
            switch (this.draft.kind) {
                case CONNECTION -> {
                    this.copy("Saving disconnects IRC. Press Connect afterwards to connect. A blank host keeps IRC disabled.", 55);
                    this.input("host", "IRC server host", "irc.example.org", 253);
                    this.input("port", "Port (1–65535)", "6697", 5);
                    ChatButton tls = ClientChatScreen.this.button(this.form.getButtonList(), "irc-modal-tls", () -> this.draft.tls ? "✓  TLS enabled" : "TLS disabled",
                            false, () -> true, () -> this.draft.tls, "Enable TLS only when this server and port support it.", () -> {
                                this.draft.tls = !this.draft.tls;
                                this.draft.error = "";
                            });
                    position(tls, 2, this.nextY, 390, 30);
                    this.stretch.add(tls);
                    this.nextY += 40;
                    this.input("nickname", "Nickname", "SigmaUser", 32);
                    this.input("world", "World channel (optional)", "#world", 96);
                    this.input("party", "Party channel (optional)", "#party", 96);
                }
                case PARTY -> {
                    this.copy("Current: " + (ClientChatScreen.this.settings.partyChannel().isBlank() ? "none" : ClientChatScreen.this.settings.partyChannel())
                            + " · " + (ClientChatScreen.this.connected ? ClientChatScreen.this.partyMembers.size() + " IRC members" : ClientChatScreen.this.connecting ? "connecting" : "offline")
                            + "\nSaving a party channel disconnects IRC. Press Connect afterwards to join it.", 82);
                    this.input("party", "Party channel", "#party", 96);
                }
                case CONTACT -> {
                    ChatService.Friend friend = ClientChatScreen.this.selectedFriend();
                    this.copy((ClientChatScreen.this.isOnline(this.draft.target) ? "Online · IRC" : "Offline / not visible to IRC")
                            + "\n" + (friend == null ? "This nickname is not saved as a contact." : "Saved in " + friend.group())
                            + "\nContact changes keep this conversation and its draft.", 76);
                    if (friend == null) this.contactAction("irc-add-contact", "Add friend", ModalKind.ADD_FRIEND);
                    else {
                        this.contactAction("irc-move-contact", "Move friend", ModalKind.MOVE_FRIEND);
                        this.contactAction("irc-delete-contact", "Delete friend", ModalKind.DELETE_FRIEND);
                    }
                }
                case LEAVE_PARTY -> this.copy("Leave " + ClientChatScreen.this.settings.partyChannel()
                        + "? This clears the saved party channel and disconnects IRC. Press Connect afterwards to rejoin World.", 110);
                case ADD_FRIEND -> {
                    this.copy("IRC contacts are saved separately from game friends. Online status comes only from your connected IRC server.", 65);
                    this.input("nickname", "IRC nickname", "Nickname", 32);
                    TextField group = this.input("group", "Group", "Friends", 64);
                    this.groupChoices(group);
                }
                case NEW_GROUP -> {
                    this.copy("Create a contact group. Expand or collapse it in the Friends list.", 49);
                    this.input("group", "Group name", "Group name", 64);
                }
                case MOVE_FRIEND -> {
                    this.copy("Move " + this.draft.target + " to a group. Choose an existing group or type a new name.", 65);
                    TextField group = this.input("group", "Group", "Friends", 64);
                    this.groupChoices(group);
                }
                case DELETE_FRIEND -> this.copy("Remove " + this.draft.target
                        + " from saved IRC contacts? The direct conversation remains available for this session.", 100);
                case NEW_MESSAGE -> {
                    this.copy("Open a private conversation by IRC nickname. Sending still requires a connected server.", 65);
                    this.input("nickname", "IRC nickname", "Nickname", 32);
                }
            }
            // ContentSize derives the scroll extent from real children, including this spacer.
            this.form.getButtonList().addToList(new CustomGuiScreen(this.form.getButtonList(), "form-end", 0, this.nextY + 5, 1, 1));
        }

        private void contactAction(String id, String title, ModalKind kind) {
            ChatButton action = ClientChatScreen.this.button(this.form.getButtonList(), id, title, false,
                    () -> true, title + " · " + this.draft.target, () -> {
                        ClientChatScreen.this.closeModal();
                        ClientChatScreen.this.openModal(kind, this.draft.target);
                    });
            position(action, 2, this.nextY, 390, 34);
            this.stretch.add(action);
            this.nextY += 42;
        }

        private void copy(String text, int height) {
            ClientUi.Label copy = ClientChatScreen.this.label(this.form.getButtonList(), "modal-copy-" + this.nextY,
                    2, this.nextY, 390, height, ResourceRegistry.JelloLightFont14, () -> text, () -> ClientUi.MUTED, true);
            this.stretch.add(copy);
            this.nextY += height + 7;
        }

        private TextField input(String key, String label, String placeholder, int limit) {
            ClientUi.Label caption = ClientChatScreen.this.label(this.form.getButtonList(), "modal-label-" + key,
                    2, this.nextY, 390, 19, ResourceRegistry.JelloLightFont14, () -> label, () -> ClientUi.TEXT, false);
            this.stretch.add(caption);
            this.nextY += 22;
            TextField field = ClientChatScreen.this.field(this.form.getButtonList(), "modal-field-" + key,
                    this.draft.values.getOrDefault(key, ""), placeholder, limit, value -> {
                        this.draft.values.put(key, value);
                        this.draft.error = "";
                    });
            position(field, 2, this.nextY, 390, 32);
            this.stretch.add(field);
            this.fields.add(field);
            this.nextY += 43;
            return field;
        }

        private void groupChoices(TextField group) {
            if (ClientChatScreen.this.groups.isEmpty()) return;
            this.copy("Existing groups · click to choose", 22);
            for (String name : ClientChatScreen.this.groups) {
                ChatButton choice = ClientChatScreen.this.button(this.form.getButtonList(), "modal-group-" + this.nextY, () -> name,
                        false, () -> true, () -> this.draft.value("group").equals(name), "Choose " + name + ".", () -> {
                            group.setText(name);
                            group.callChangeListeners();
                        });
                position(choice, 2, this.nextY, 390, 28);
                this.stretch.add(choice);
                this.nextY += 34;
            }
        }

        private void layoutModal() {
            this.widthA = ClientChatScreen.this.widthA;
            this.heightA = ClientChatScreen.this.heightA;
            int width = 460;
            int preferredHeight = this.draft.kind == ModalKind.CONNECTION ? 490 : Math.max(300, Math.min(450, this.nextY + 176));
            int height = Math.max(300, Math.min(preferredHeight, this.heightA - 48));
            UiScreenLayout.Fit fit = UiScreenLayout.fit(this.widthA, this.heightA, width, height, 0, 0, 0, 0, 14);
            position(this.card, fit.x(), fit.y(), width, height);
            this.card.method13277(fit.scale());
            this.card.method13278(fit.scale());
            position(this.form, 18, 76, width - 36, height - 176);
            position(this.errorLabel, 20, height - 91, width - 40, 37);
            position(this.cancel, 20, height - 46, 104, 31);
            position(this.confirm, width - 174, height - 46, 154, 31);
            for (CustomGuiScreen child : this.stretch) child.setWidthA(this.form.getWidthA() - 25);
        }

        private void focusNextField() {
            if (this.fields.isEmpty()) return;
            int focused = -1;
            for (int index = 0; index < this.fields.size(); index++) if (this.fields.get(index).isFocused()) focused = index;
            TextField next = this.fields.get((focused + 1) % this.fields.size());
            ClientChatScreen.this.focusOnly(next);
            int target = next.getYA();
            int current = this.form.getScrollBarOffset();
            if (target < current || target + next.getHeightA() > current + this.form.getHeightA())
                this.form.setScrollBarOffset(Math.max(0, target - 25));
        }

        @Override
        protected UiTransform getContentTransform() {
            return UiScreenLayout.openingTransform(this.widthA, this.heightA, this.animation.calcPercent());
        }

        @Override
        public void draw(float opacity) {
            RenderUtil.drawRoundedButton(0, 0, this.widthA, this.heightA, 0,
                    RenderUtil2.applyAlpha(0xFF122033, opacity * 0.3F * this.animation.calcPercent()));
            super.draw(opacity);
        }
    }

    private enum ModalKind { CONNECTION, PARTY, LEAVE_PARTY, CONTACT, ADD_FRIEND, NEW_GROUP, MOVE_FRIEND, DELETE_FRIEND, NEW_MESSAGE }

    private static final class ModalDraft {
        private final ModalKind kind;
        private final String target;
        private final Map<String, String> values = new LinkedHashMap<>();
        private boolean tls;
        private String error = "";

        private ModalDraft(ModalKind kind, String target) {
            this.kind = kind;
            this.target = target == null ? "" : target;
        }

        private String value(String key) {
            return this.values.getOrDefault(key, "").strip();
        }
    }

    private record ScrollPosition(int offset, boolean latest) { }

    private record PendingSend(ChatChannel channel, String target, String text, String draft, long previousId) { }

    private static final class WindowState {
        private ChatChannel channel = ChatChannel.WORLD;
        private String peer = "";
        private String directPeer = "";
        private final Map<String, String> drafts = new HashMap<>();
        private final Map<String, ScrollPosition> scrollPositions = new HashMap<>();
        private final Map<String, PendingSend> pendingSends = new HashMap<>();
        private final Set<String> collapsedGroups = new HashSet<>();
        private ModalDraft modal;
    }
}
