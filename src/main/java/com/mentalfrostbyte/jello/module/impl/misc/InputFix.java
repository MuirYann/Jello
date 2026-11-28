package com.mentalfrostbyte.jello.module.impl.misc;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.WinDef.HWND;
import net.minecraft.client.Minecraft;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.glfw.GLFW;

public class InputFix extends Module {
    private static final Logger LOGGER = LogManager.getLogger("InputFix");
    private static final int REAPPLY_INTERVAL = 40;

    private static InputFix instance;

    private boolean ready;
    private boolean failed;
    private int ticker;

    public InputFix() {
        super(ModuleCategory.MISC, "InputFix", "Restores the Windows IME so you can type Chinese in game");
        instance = this;
    }

    public static InputFix getInstance() {
        if (instance != null) {
            return instance;
        }

        Client client = Client.getInstance();
        if (client == null || client.moduleManager == null) {
            return null;
        }

        Module module = client.moduleManager.getModuleByClass(InputFix.class);
        if (module instanceof InputFix inputFix) {
            instance = inputFix;
        }

        return instance;
    }

    public static void tick() {
        InputFix inputFix = getInstance();
        if (inputFix == null || inputFix.failed) {
            return;
        }

        if (++inputFix.ticker < REAPPLY_INTERVAL) {
            return;
        }

        inputFix.ticker = 0;
        inputFix.apply();
    }

    public void apply() {
        if (failed) {
            return;
        }

        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || mc.getMainWindow() == null) {
                return;
            }

            long handle = org.lwjgl.glfw.GLFWNativeWin32.glfwGetWin32Window(mc.getMainWindow().getHandle());
            if (handle == 0L) {
                return;
            }

            HWND hwnd = new HWND(Pointer.createConstant(handle));
            Pointer imc = Imm32.INSTANCE.ImmGetContext(hwnd);

            if (imc == null) {
                imc = Imm32.INSTANCE.ImmCreateContext();
                if (imc == null) {
                    return;
                }
                Imm32.INSTANCE.ImmAssociateContext(hwnd, imc);
            }

            ready = true;
        } catch (Throwable throwable) {
            failed = true;
            LOGGER.warn("IME hook unavailable: " + throwable);
        }
    }

    public boolean isReady() {
        return ready;
    }

    public interface Imm32 extends Library {
        Imm32 INSTANCE = Native.loadLibrary("imm32", Imm32.class);

        Pointer ImmGetContext(HWND hwnd);

        Pointer ImmCreateContext();

        Pointer ImmAssociateContext(HWND hwnd, Pointer himc);

        boolean ImmReleaseContext(HWND hwnd, Pointer himc);
    }
}
