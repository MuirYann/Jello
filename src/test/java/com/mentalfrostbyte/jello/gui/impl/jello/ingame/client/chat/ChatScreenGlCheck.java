package com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.chat;

import com.mentalfrostbyte.jello.gui.base.animations.Animation;
import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.gui.impl.jello.buttons.ScrollableContentPanel;
import com.mentalfrostbyte.jello.gui.impl.jello.buttons.TextField;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.ClientChatScreen;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.ClientUi;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.store.StoreLayout;
import com.mentalfrostbyte.jello.managers.util.chat.ChatChannel;
import com.mentalfrostbyte.jello.managers.util.chat.ChatService;
import com.mentalfrostbyte.jello.util.client.render.SigmaFont;
import com.mentalfrostbyte.jello.util.client.render.ui.UiDrawContext;
import com.mentalfrostbyte.jello.util.client.render.ui.UiRect;
import com.mentalfrostbyte.jello.util.client.render.ui.UiShapeRenderer;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.ISound;
import net.minecraft.client.audio.SoundHandler;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.opengl.*;
import sun.misc.Unsafe;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Actual ClientChatScreen drawing/input with its real service and a loopback IRC server.
 * Reuses StoreCanvasGlCheck's Minecraft/FBO fixtures and ChatServiceCheck's IRC fixture
 * through reflection because those existing fixtures are intentionally private.
 * Run as a standalone JVM with both existing check classes on the classpath.
 */
public final class ChatScreenGlCheck {
    private static final Path OUTPUT = Path.of("target", "chat-screen-gl-check");
    private static final ChatService SERVICE = ChatService.getInstance();
    private static final String STORE_CHECK = "com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.store.StoreCanvasGlCheck";
    private static final String SERVICE_CHECK = "com.mentalfrostbyte.jello.managers.util.chat.ChatServiceCheck";
    private static final Unsafe UNSAFE = unsafe();
    private static int assertions;
    private static long window;
    private static Object fixture;

    private ChatScreenGlCheck() { }

    public static void main(String[] args) throws Exception {
        Files.createDirectories(OUTPUT);
        GLFWErrorCallback errors = GLFWErrorCallback.createPrint(System.err);
        errors.set();
        try {
            require(GLFW.glfwInit(), "GLFW initializes");
            GLFW.glfwDefaultWindowHints();
            GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 2);
            GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_COMPAT_PROFILE);
            window = GLFW.glfwCreateWindow(32, 32, "Chat isolated production UI check", 0, 0);
            require(window != 0, "hidden compatibility context");
            GLFW.glfwMakeContextCurrent(window);
            GL.createCapabilities();
            RenderSystem.initRenderThread();
            field(Class.forName(STORE_CHECK), "window").setLong(null, window);
            fixture = construct(Class.forName(STORE_CHECK + "$Fixture"));
            Class.forName("net.minecraft.util.registry.Registry");
            field(Minecraft.class, "soundHandler").set(Minecraft.getInstance(), UNSAFE.allocateInstance(SilentSoundHandler.class));
            SERVICE.initialize(Files.createTempDirectory(OUTPUT, "irc-fixture-"), List.of("Alice", "Bob"), "JelloUser");
            SERVICE.configure(new ChatService.Settings("", 6697, true, "JelloUser", "#world", "#party"));
            SERVICE.createGroup("Team");
            SERVICE.moveFriend("Alice", "Team");
            for (int index = 0; index < 9; index++) SERVICE.addFriend("Friend" + index, "Friends");
            offline();
            live();
            scaled();
            require(UiDrawContext.current() == null, "no leaked UI drawing context");
            require(GL11.glGetError() == GL11.GL_NO_ERROR, "no final GPU errors");
            String report = "PASSED: " + assertions + " actual Chat UI GPU/input assertions\nOpenGL: "
                    + GL11.glGetString(GL11.GL_VERSION) + "\nRenderer: " + GL11.glGetString(GL11.GL_RENDERER)
                    + "\nFixtures: existing Store GPU + existing ChatService loopback; temporary chat data only\n";
            Files.writeString(OUTPUT.resolve("report.txt"), report);
            System.out.print(report);
        } finally {
            SERVICE.shutdown();
            if (fixture != null) ((AutoCloseable) fixture).close();
            if (window != 0) {
                SigmaFont.cleanup();
                UiShapeRenderer.cleanup();
                GLFW.glfwDestroyWindow(window);
            }
            GLFW.glfwTerminate();
            GLFW.glfwSetErrorCallback(null);
            errors.free();
        }
    }

    private static void offline() throws Exception {
        try (Scene s = new Scene(1024, 768, 1, 1)) {
            s.frame();
            CustomGuiScreen panel = s.node("irc-window"), transcript = s.node("irc-transcript");
            require(panel.widthA == 850 && panel.heightA == 550, "Chat uses the desktop Maps/Store bounds");
            require(transcript.heightA >= 300, "desktop transcript has at least 300 logical pixels");
            require(s.composer().yA >= transcript.yA + transcript.heightA + 10, "composer is fixed below the transcript");
            require(s.composer().isFocused(), "opening focuses the editable draft");
            require(!s.sendEnabled(), "unconfigured / empty Send is disabled");
            s.rgb(panel, 430, 57, 0xFFFFFFFF, "opaque white Chat window");
            s.rgb(s.node("irc-sidebar"), 4, 125, ClientUi.SURFACE, "light sidebar uses shared Jello surface");
            s.rgb(transcript, 6, 20, 0xFFF6F8FC, "transcript has a separate light reading surface");
            s.rgb(s.composer(), 0, 18, ClientUi.ACCENT, "focused composer has a blue border");
            s.type("World draft 界🌍");
            String worldDraft = s.composer().getText();
            require(worldDraft.contains("界🌍"), "actual focused field accepts Unicode code points");
            s.click("irc-send");
            require(s.composer().getText().equals(worldDraft), "clicking disabled Send keeps the draft");
            require(SERVICE.messages(ChatChannel.WORLD, null).isEmpty(), "disabled Send produces no fake outgoing history");
            s.screen.keyPressed(GLFW.GLFW_KEY_TAB);
            s.screen.keyPressed(GLFW.GLFW_KEY_ENTER);
            require(s.composer().getText().equals(worldDraft), "offline Enter keeps the draft");
            require(((String) value(s.screen, "notice")).contains("not configured"), "offline Enter explains how to configure IRC");
            s.click("irc-party");
            s.type("Party draft");
            s.click("irc-world");
            require(s.composer().getText().equals(worldDraft), "switching conversations restores the separate World draft");
            s.click("irc-party");
            require(s.composer().getText().equals("Party draft"), "Party has its own retained draft");
            s.click("irc-world");
            s.capture("chat-desktop-offline.png");
            s.click("irc-settings");
            require(s.node("modal-field-host").isFocused(), "Connection dialog focuses its host field");
            s.type("irc.example.org");
            for (int index = 0; index < 4; index++) s.screen.keyPressed(GLFW.GLFW_KEY_TAB);
            require(s.node("modal-field-party").isFocused(), "Tab reaches all connection fields");
            require(((ScrollableContentPanel) s.node("irc-modal-form")).getScrollBarOffset() > 0, "Tab scrolls an offscreen connection field into view");
            s.capture("chat-desktop-connection.png");
            s.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE);
            require(s.composer().isFocused() && s.composer().getText().equals(worldDraft), "closing settings restores composer focus and draft");
        }
    }

    private static void live() throws Exception {
        Object server = construct(Class.forName(SERVICE_CHECK + "$Fixture"));
        try (AutoCloseable ignored = (AutoCloseable) server; Scene s = new Scene(1024, 768, 1, 1)) {
            invoke(server, "connect", new Class<?>[]{ChatService.class, String.class, String.class, String.class}, SERVICE, "JelloUser", "#world", "#party");
            s.frame();
            s.replace("before JOIN");
            require(!s.sendEnabled(), "registered IRC still disables channel sending until JOIN is confirmed");
            send(server, ":JelloUser!u@h JOIN :#world");
            send(server, ":JelloUser!u@h JOIN :#party");
            send(server, ":fixture 353 JelloUser = #world :JelloUser Alice Bob");
            send(server, ":fixture 366 JelloUser #world :End of NAMES");
            send(server, ":fixture 353 JelloUser = #party :JelloUser Alice");
            send(server, ":fixture 366 JelloUser #party :End of NAMES");
            for (int index = 0; index < 22; index++) send(server, ":Alice!u@h PRIVMSG #world :World message " + index + " from the loopback IRC fixture.");
            send(server, ":Alice!u@h PRIVMSG #world :" + "W".repeat(384));
            send(server, ":Alice!u@h PRIVMSG #party :A real Party message from the loopback fixture.");
            send(server, ":Visitor!u@h PRIVMSG JelloUser :A direct message from someone outside saved contacts.");
            invoke(server, "barrier");
            s.frame();
            require(s.sendEnabled(), "confirmed JOIN enables a nonempty channel draft");
            require(invoke(s.screen, "unreadSuffix").equals(" · 1"), "unknown DM contributes to the Friends unread count");
            ScrollableContentPanel transcript = (ScrollableContentPanel) s.node("irc-transcript");
            CustomGuiScreen longRow = transcript.getButtonList().getChildren().stream()
                    .filter(row -> row.getClass().getSimpleName().equals("MessageRow"))
                    .filter(row -> { try { return ((com.mentalfrostbyte.jello.managers.util.chat.ChatMessage) value(row, "message")).text().equals("W".repeat(384)); }
                        catch (Exception failure) { throw new IllegalStateException(failure); } }).findFirst().orElseThrow();
            List<?> lines = (List<?>) value(longRow, "lines");
            require(lines.size() > 8 && lines.stream().mapToInt(line -> line.toString().length()).sum() == 384,
                    "production message layout keeps every character beyond eight wrapped lines");
            s.click("irc-party");
            require(SERVICE.messages(ChatChannel.PARTY, null).size() == 1, "Party retains its real IRC conversation");
            s.capture("chat-desktop-party.png");
            s.click("irc-world");
            s.pointer(transcript, transcript.widthA / 2.0, transcript.heightA / 2.0);
            s.screen.onScroll(4);
            s.frame();
            int readingOffset = transcript.getScrollBarOffset();
            require(readingOffset < transcript.getButtonList().heightA - transcript.heightA - 50, "actual wheel input scrolls back into history");
            send(server, ":Alice!u@h PRIVMSG #world :A new message while you are reading history.");
            invoke(server, "barrier");
            s.frame();
            require(transcript.getScrollBarOffset() == readingOffset, "new messages preserve the reader's historical scroll position");
            int composerY = s.composer().yA;
            s.click("irc-party");
            s.click("irc-world");
            require(transcript.getScrollBarOffset() == readingOffset, "returning to World restores its reading position");
            require(s.composer().yA == composerY, "message and navigation scrolling do not move the fixed composer");
            CustomGuiScreen alice = person(s.node("irc-navigation"), "Alice");
            require(alice != null, "real IRC roster exposes a direct-message navigation row");
            s.click(alice);
            require(value(s.screen, "channel") == ChatChannel.FRIENDS && value(s.screen, "peer").equals("Alice"), "roster pointer click opens the actual Alice DM");
            require(s.node("irc-contact").isSelfVisible(), "DM exposes a compact contact action");
            require(transcript.heightA >= 300, "contact management does not reduce the DM reading area");
            s.type("Hello from the Chat UI");
            s.screen.keyPressed(GLFW.GLFW_KEY_ENTER);
            require(invoke(server, "read").equals("PRIVMSG Alice :Hello from the Chat UI"), "focused Enter writes exactly one real IRC PRIVMSG");
            await(() -> SERVICE.messages(ChatChannel.FRIENDS, "Alice").stream().anyMatch(message -> message.outgoing() && message.text().equals("Hello from the Chat UI")));
            s.frame();
            require(s.composer().getText().isEmpty(), "confirmed real write clears its matching draft");
            require(!s.sendEnabled(), "empty composer disables Send after confirmation");
            s.type("Keep this private draft");
            s.click("irc-contact");
            require(s.node("irc-move-contact") != null && s.node("irc-delete-contact") != null, "contact sheet retains Move and Delete actions");
            s.click("irc-move-contact");
            require(s.node("modal-field-group").isFocused(), "Move friend keeps the real editable group field");
            ((TextField) s.node("modal-field-group")).method13148();
            s.type("Raid");
            s.screen.keyPressed(GLFW.GLFW_KEY_ENTER);
            s.frame();
            require(SERVICE.friends().stream().anyMatch(friend -> friend.nickname().equals("Alice") && friend.group().equals("Raid")),
                    "Move friend saves the chosen group through the real service");
            s.click("irc-contact");
            s.click("irc-delete-contact");
            s.screen.keyPressed(GLFW.GLFW_KEY_ENTER);
            s.frame();
            require(SERVICE.friends().stream().noneMatch(friend -> friend.nickname().equals("Alice")), "Delete friend removes only the saved contact");
            require(!SERVICE.messages(ChatChannel.FRIENDS, "Alice").isEmpty(), "deleting a friend keeps the actual conversation history");
            s.click("irc-contact");
            s.click("irc-add-contact");
            s.screen.keyPressed(GLFW.GLFW_KEY_ENTER);
            s.frame();
            require(SERVICE.friends().stream().anyMatch(friend -> friend.nickname().equals("Alice")), "Contact sheet can save a previously unsaved DM nickname");
            s.click("irc-sidebar-secondary");
            require(s.node("modal-field-group").isFocused(), "New group focuses its native name field");
            s.type("Guild");
            s.screen.keyPressed(GLFW.GLFW_KEY_ENTER);
            s.frame();
            require(SERVICE.groups().contains("Guild"), "New group saves a real group through the native dialog");
            require(s.composer().getText().equals("Keep this private draft"), "contact management preserves the message draft");
            s.frame();
            s.capture("chat-desktop-direct.png");
            ScrollableContentPanel navigation = (ScrollableContentPanel) s.node("irc-navigation");
            CustomGuiScreen group = navigation.getButtonList().getChildren().stream().filter(child -> child.name.startsWith("group-")).findFirst().orElseThrow();
            int before = navigation.getButtonList().heightA;
            s.click(group);
            require(navigation.getButtonList().heightA < before, "real group click collapses the contact group");
            s.click("irc-world");
            require(s.composer().getText().equals("before JOIN"), "sending a DM leaves the World draft intact");
            s.pointer(transcript, transcript.widthA / 2.0, transcript.heightA / 2.0);
            s.screen.onScroll(-100);
            s.frame();
            s.capture("chat-desktop-world.png");
            require(GL11.glGetError() == GL11.GL_NO_ERROR, "live screen and dialogs draw without GPU errors");
        }
        SERVICE.disconnect();
    }

    private static void scaled() throws Exception {
        try (Scene s = new Scene(640, 360, 1.5, .25F)) {
            s.frame();
            CustomGuiScreen panel = s.node("irc-window");
            ScrollableContentPanel restored = (ScrollableContentPanel) s.node("irc-transcript");
            require(restored.getScrollBarOffset() + restored.heightA >= restored.getButtonList().heightA - 1,
                    "a conversation at latest stays at latest after the screen is rebuilt at a smaller size");
            UiRect bounds = panel.getScreenTransform().bounds(new UiRect(0, 0, panel.widthA, panel.heightA));
            StoreLayout envelope = StoreLayout.fit(640, 360);
            require(bounds.width() <= envelope.width() + 1 && bounds.height() <= envelope.height() + 1, "small-screen logical controls scale inside Maps/Store bounds");
            require(bounds.x() >= 0 && bounds.y() >= 0 && bounds.right() <= 640 && bounds.bottom() <= 360, "scaled opening remains visible inside the small viewport");
            s.click("irc-party");
            require(value(s.screen, "channel") == ChatChannel.PARTY, "DPI 150% and opening zoom preserve the actual Party hit target");
            require(s.composer().getText().equals("Party draft"), "screen reconstruction preserves the Party draft");
            require(s.node("irc-transcript").heightA >= 140, "small view retains a useful logical transcript");
            s.click("irc-settings");
            require(s.node("modal-field-host").isFocused(), "scaled Connection target opens and focuses the real dialog");
            s.capture("chat-small-scaled-connection.png");
            s.screen.keyPressed(GLFW.GLFW_KEY_ESCAPE);
            s.frame();
            s.capture("chat-small-scaled.png");
            require(GL11.glGetError() == GL11.GL_NO_ERROR, "small-screen DPI/animation drawing has no GPU error");
        }
    }

    private static final class Scene implements AutoCloseable {
        final int width, height, pixelWidth, pixelHeight;
        final double dpi;
        final float progress;
        final ClientChatScreen screen;
        final AutoCloseable target;
        final int framebuffer;
        int pointerX = -100, pointerY = -100;

        Scene(int width, int height, double dpi, float progress) throws Exception {
            this.width = width;
            this.height = height;
            this.dpi = dpi;
            this.progress = progress;
            pixelWidth = (int) Math.round(width * dpi);
            pixelHeight = (int) Math.round(height * dpi);
            invoke(fixture, "dimensions", new Class<?>[]{int.class, int.class, int.class, int.class}, width, height, pixelWidth, pixelHeight);
            Class<?> targetType = Class.forName(STORE_CHECK + "$Target");
            Method create = method(targetType, "create", int.class, int.class);
            target = (AutoCloseable) create.invoke(null, pixelWidth, pixelHeight);
            framebuffer = field(targetType, "framebuffer").getInt(target);
            screen = new ClientChatScreen();
            frame();
        }

        void frame() throws Exception {
            ((Animation) value(screen, "opening")).updateStartTime(progress);
            Object modal = value(screen, "modal");
            if (modal != null) ((Animation) value(modal, "animation")).updateStartTime(1);
            screen.updatePanelDimensions(pointerX, pointerY);
            screen.onFrame();
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
            GL11.glViewport(0, 0, pixelWidth, pixelHeight);
            GL20.glUseProgram(0);
            for (int index = 0; index < 4; index++) {
                GL13.glActiveTexture(GL13.GL_TEXTURE0 + index);
                GL11.glDisable(GL11.GL_TEXTURE_2D);
            }
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            for (int capability : new int[]{GL11.GL_SCISSOR_TEST, GL11.GL_STENCIL_TEST, GL11.GL_BLEND, GL11.GL_ALPHA_TEST,
                    GL11.GL_DEPTH_TEST, GL11.GL_CULL_FACE, GL11.GL_LIGHTING, GL11.GL_DITHER}) GL11.glDisable(capability);
            GL11.glColorMask(true, true, true, true);
            GL11.glDepthMask(true);
            GL11.glStencilMask(255);
            GL11.glClearColor(.08F, .12F, .18F, 1);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_STENCIL_BUFFER_BIT);
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glLoadIdentity();
            GL11.glOrtho(0, width, height, 0, -1, 1);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glLoadIdentity();
            GL11.glColor4f(1, 1, 1, 1);
            GlStateManager.resyncUiState();
            try (UiDrawContext context = UiDrawContext.begin(pixelWidth, pixelHeight, dpi)) { screen.render(context, 1); }
            GL11.glFinish();
        }

        CustomGuiScreen node(String id) { return find(screen, id); }
        TextField composer() { return (TextField) node("irc-composer"); }
        boolean sendEnabled() throws Exception { return (boolean) invoke(screen, "sendEnabled"); }
        void type(String text) { text.codePoints().forEach(screen::charTypedCodePoint); }
        void replace(String text) { composer().method13148(); type(text); }
        void pointer(CustomGuiScreen node, double x, double y) {
            var transform = node.getScreenTransform();
            pointerX = (int) Math.round(transform.x(x, y));
            pointerY = (int) Math.round(transform.y(x, y));
            screen.updatePanelDimensions(pointerX, pointerY);
        }
        void click(String id) throws Exception { click(node(id)); }
        void click(CustomGuiScreen node) throws Exception {
            require(node != null && node.isVisible(), "visible real click target");
            pointer(node, node.widthA / 2.0, node.heightA / 2.0);
            require(node.method13114(pointerX, pointerY), "pointer is inside transformed and clipped target " + node.name);
            screen.onClick(pointerX, pointerY, 0);
            frame();
            screen.onClick2(pointerX, pointerY, 0);
            frame();
        }
        void rgb(CustomGuiScreen node, double x, double y, int expected, String label) {
            var transform = node.getScreenTransform();
            int px = (int) Math.floor(transform.x(x, y) * dpi), py = pixelHeight - 1 - (int) Math.floor(transform.y(x, y) * dpi);
            ByteBuffer pixel = BufferUtils.createByteBuffer(4);
            GL11.glReadPixels(px, py, 1, 1, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixel);
            int red = pixel.get(0) & 255, green = pixel.get(1) & 255, blue = pixel.get(2) & 255;
            require(Math.abs(red - (expected >> 16 & 255)) <= 2 && Math.abs(green - (expected >> 8 & 255)) <= 2
                    && Math.abs(blue - (expected & 255)) <= 2 && (pixel.get(3) & 255) > 250,
                    label + " actual=" + Integer.toHexString(red << 16 | green << 8 | blue));
        }
        void capture(String name) throws Exception {
            ByteBuffer pixels = BufferUtils.createByteBuffer(pixelWidth * pixelHeight * 4);
            GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
            GL11.glReadPixels(0, 0, pixelWidth, pixelHeight, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
            BufferedImage image = new BufferedImage(pixelWidth, pixelHeight, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < pixelHeight; y++) for (int x = 0; x < pixelWidth; x++) {
                int index = ((pixelHeight - 1 - y) * pixelWidth + x) * 4;
                image.setRGB(x, y, (pixels.get(index + 3) & 255) << 24 | (pixels.get(index) & 255) << 16
                        | (pixels.get(index + 1) & 255) << 8 | pixels.get(index + 2) & 255);
            }
            require(ImageIO.write(image, "png", OUTPUT.resolve(name).toFile()), "PNG capture " + name);
        }
        @Override public void close() throws Exception { screen.onRemoved(); target.close(); }
    }

    private static CustomGuiScreen find(CustomGuiScreen parent, String id) {
        if (parent.name.equals(id) && parent.isSelfVisible()) return parent;
        for (CustomGuiScreen child : parent.getChildren()) {
            if (!child.isSelfVisible()) continue;
            CustomGuiScreen found = find(child, id);
            if (found != null) return found;
        }
        return null;
    }
    private static CustomGuiScreen person(CustomGuiScreen parent, String title) throws Exception {
        if (parent.getClass().getSimpleName().equals("PersonRow") && value(parent, "title").equals(title)) return parent;
        for (CustomGuiScreen child : parent.getChildren()) {
            CustomGuiScreen found = person(child, title);
            if (found != null) return found;
        }
        return null;
    }
    private static void send(Object server, String line) throws Exception { invoke(server, "send", new Class<?>[]{String.class}, line); }
    private static void await(BooleanSupplier condition) throws Exception {
        method(Class.forName(SERVICE_CHECK), "waitFor", BooleanSupplier.class, String.class).invoke(null, condition, "Chat UI outgoing confirmation");
    }
    private static Object construct(Class<?> type) throws Exception { Constructor<?> constructor = type.getDeclaredConstructor(); constructor.setAccessible(true); return constructor.newInstance(); }
    private static Object value(Object object, String name) throws Exception { return field(object.getClass(), name).get(object); }
    private static Object invoke(Object object, String name) throws Exception { return invoke(object, name, new Class<?>[0]); }
    private static Object invoke(Object object, String name, Class<?>[] parameters, Object... arguments) throws Exception { return method(object.getClass(), name, parameters).invoke(object, arguments); }
    private static Method method(Class<?> type, String name, Class<?>... parameters) throws Exception { Method method = type.getDeclaredMethod(name, parameters); method.setAccessible(true); return method; }
    private static Field field(Class<?> type, String name) throws Exception { Field field = type.getDeclaredField(name); field.setAccessible(true); return field; }
    private static Unsafe unsafe() { try { return (Unsafe) field(Unsafe.class, "theUnsafe").get(null); } catch (Exception failure) { throw new ExceptionInInitializerError(failure); } }
    private static void require(boolean condition, String message) { assertions++; if (!condition) throw new AssertionError(message); }
    private static final class SilentSoundHandler extends SoundHandler {
        private SilentSoundHandler() { super(null, null); }
        @Override public void play(ISound sound) { }
    }
}
