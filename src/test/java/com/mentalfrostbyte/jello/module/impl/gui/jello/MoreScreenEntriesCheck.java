package com.mentalfrostbyte.jello.module.impl.gui.jello;

import com.google.gson.JsonObject;
import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.gui.impl.jello.KeyManager;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.buttons.keybind.Class6984;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.clickgui.panels.ModListView;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.holders.ClientHolder;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.holders.SpotlightHolder;
import com.mentalfrostbyte.jello.managers.GuiManager;
import com.mentalfrostbyte.jello.managers.ModuleManager;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.util.client.ClientMode;
import com.mentalfrostbyte.jello.util.system.other.ModuleKeyPress;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import sun.misc.Unsafe;
import team.sdhq.eventBus.EventBus;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/** Exercises More launch actions and both binding types without opening a window or user files. */
public final class MoreScreenEntriesCheck {
    private static int assertions;

    public static void main(String[] args) {
        int exit = 0;
        try {
            runChecks();
        } catch (Throwable failure) {
            failure.printStackTrace();
            exit = 1;
        } finally {
            // Minecraft's static executors outlive standalone checks.
            System.exit(exit);
        }
    }

    private static void runChecks() throws Exception {
        RecordingMinecraft minecraft = (RecordingMinecraft) unsafe().allocateInstance(RecordingMinecraft.class);
        minecraft.pending = new ArrayList<>();
        minecraft.opened = new ArrayList<>();
        set(Minecraft.class, null, "instance", minecraft);
        Module.mc = minecraft;

        Client client = Client.getInstance();
        client.clientMode = ClientMode.JELLO;
        client.config = null; // KeyManager must never write the user's configuration during this check.
        client.guiManager = (GuiManager) unsafe().allocateInstance(GuiManager.class);
        ModuleManager manager = new ModuleManager();
        client.moduleManager = manager;
        KeyManager keys = new KeyManager(ClientMode.JELLO);
        set(ModuleManager.class, manager, "keyManager", keys);

        // Exercise real Module.toggle without loading fonts or playing toggle sounds.
        Module silent = new Module(ModuleCategory.GUI, "Silent test sound settings", "test");
        silent.registerSetting(new BooleanSetting("Sound", "test", false));
        manager.getModuleMap().put(ActiveMods.class, silent);
        ClientMenu clientMenu = new ClientMenu();
        Spotlight spotlight = new Spotlight();
        manager.getModuleMap().put(ClientMenu.class, clientMenu);
        manager.getModuleMap().put(Spotlight.class, spotlight);

        check(manager.getModulesByCategory(ModuleCategory.MORE).equals(List.of(clientMenu, spotlight)),
                "both launchers appear as normal More modules");
        for (HolderScreenLauncher launcher : List.of(clientMenu, spotlight)) {
            check(!launcher.isHiddenFromClickGui(), launcher.getName() + " is visible in ClickGUI");
            check(!launcher.shouldNotifyToggle(), launcher.getName() + " is a one-shot action");
            checkLaunch(launcher, launcher == clientMenu ? ClientHolder.class : SpotlightHolder.class, minecraft);
            ModListView.filterQuery = launcher.getName().toLowerCase();
            check(ModListView.matches(launcher), launcher.getName() + " can be found by name");
        }
        ModListView.filterQuery = "more";
        check(ModListView.matches(clientMenu) && ModListView.matches(spotlight), "More category search includes both entries");
        ModListView.filterQuery = "";

        new Class6984(clientMenu).method21598(75);
        new Class6984(spotlight).method21598(76);
        keys.method13726(67, ClientHolder.class);
        keys.method13726(79, SpotlightHolder.class);
        JsonObject saved = new JsonObject();
        keys.getKeybindsJSONObject(saved);
        KeyManager restored = new KeyManager(ClientMode.JELLO);
        restored.method13732(saved);
        set(ModuleManager.class, manager, "keyManager", restored);
        check(new Class6984(clientMenu).method21599() == 75 && new Class6984(spotlight).method21599() == 76,
                "More module bindings survive serialization and reload");
        check(restored.getKeybindFor(ClientHolder.class) == 67 && restored.getKeybindFor(SpotlightHolder.class) == 79,
                "existing holder bindings survive alongside More module bindings");

        for (int key : new int[]{75, 76, 67, 79}) {
            int before = minecraft.opened.size();
            ModuleKeyPress.press(key);
            minecraft.flush();
            Class<? extends Screen> expected = key == 75 || key == 67 ? ClientHolder.class : SpotlightHolder.class;
            check(minecraft.opened.size() == before + 1 && minecraft.currentScreen.getClass() == expected,
                    "binding " + key + " opens the registered holder through the vanilla screen path");
        }

        client.clientMode = ClientMode.CLASSIC;
        check(manager.getModulesByCategory(ModuleCategory.MISC).isEmpty(), "Classic excludes the Jello-only launchers");
        int queued = minecraft.pending.size();
        clientMenu.setState(true);
        spotlight.setState(true);
        check(minecraft.pending.size() == queued && !clientMenu.enabled && !spotlight.enabled,
                "Classic cannot activate the Jello-only More entries");
        EventBus.unregister(keys);
        EventBus.unregister(restored);
        System.out.println("MoreScreenEntriesCheck: " + assertions + " assertions passed");
    }

    private static void checkLaunch(HolderScreenLauncher launcher, Class<? extends Screen> expected,
                                    RecordingMinecraft minecraft) {
        int opened = minecraft.opened.size();
        launcher.toggle();
        check(!launcher.enabled && !launcher.isEnabled(), launcher.getName() + " resets immediately after launch");
        check(minecraft.opened.size() == opened && minecraft.pending.size() == 1,
                launcher.getName() + " schedules holder replacement on the Minecraft executor");
        minecraft.flush();
        Screen first = minecraft.currentScreen;
        check(first.getClass() == expected && first.getTitle().getString().equals(launcher.getName()) && !first.isPauseScreen(),
                launcher.getName() + " opens its named non-pausing holder");
        launcher.toggle();
        minecraft.flush();
        check(minecraft.opened.size() == opened + 2 && minecraft.currentScreen != first,
                launcher.getName() + " can be opened again without becoming stuck enabled");
    }

    private static void set(Class<?> type, Object target, String name, Object value) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static Unsafe unsafe() throws Exception {
        Field field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        return (Unsafe) field.get(null);
    }

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }

    private static final class RecordingMinecraft extends Minecraft {
        List<Runnable> pending;
        List<Screen> opened;

        private RecordingMinecraft() { super(null); }

        @Override public void execute(Runnable task) { pending.add(task); }
        @Override public void displayGuiScreen(Screen screen) { this.currentScreen = screen; opened.add(screen); }

        void flush() {
            List<Runnable> tasks = new ArrayList<>(pending);
            pending.clear();
            tasks.forEach(Runnable::run);
        }
    }
}
