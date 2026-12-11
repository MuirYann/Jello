package com.mentalfrostbyte.jello.gui.combined.impl;

import com.google.gson.JsonObject;
import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.gui.base.elements.impl.image.types.FadedImage;
import com.mentalfrostbyte.jello.gui.impl.jello.mainmenu.JelloMainMenu;
import com.mentalfrostbyte.jello.managers.GuiManager;
import com.mentalfrostbyte.jello.util.client.ClientMode;
import com.mentalfrostbyte.jello.util.client.render.ui.UiDrawContext;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.MainWindow;
import net.minecraft.client.Minecraft;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.opengl.*;
import org.newdawn.slick.opengl.Texture;
import org.newdawn.slick.util.BufferedImageUtil;
import sun.misc.Unsafe;

import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;

/** Production loading blur and selector clipping, drawn in a hidden GPU context. */
public final class MenuBlurGlCheck {
    private static final int WIDTH = 960;
    private static final int HEIGHT = 540;
    private static int assertions;
    private static MainWindow mainWindow;

    public static void main(String[] args) throws Exception {
        GLFWErrorCallback errors = GLFWErrorCallback.createPrint(System.err);
        errors.set();
        long window = 0;
        int fbo = 0, color = 0;
        Texture transparent = null;
        try {
            check(GLFW.glfwInit(), "GLFW initializes");
            GLFW.glfwDefaultWindowHints();
            GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 2);
            GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_COMPAT_PROFILE);
            window = GLFW.glfwCreateWindow(16, 16, "Main menu blur regression", 0, 0);
            check(window != 0, "hidden compatibility context");
            GLFW.glfwMakeContextCurrent(window);
            GL.createCapabilities();
            RenderSystem.initRenderThread();
            Unsafe unsafe = (Unsafe) field(Unsafe.class, "theUnsafe").get(null);
            Minecraft minecraft = (Minecraft) unsafe.allocateInstance(Minecraft.class);
            mainWindow = (MainWindow) unsafe.allocateInstance(MainWindow.class);
            field(Minecraft.class, "mainWindow").set(minecraft, mainWindow);
            field(Minecraft.class, "instance").set(null, minecraft);
            Client client = (Client) unsafe.allocateInstance(Client.class);
            client.clientMode = ClientMode.INDETERMINATE;
            client.config = new JsonObject();
            field(Client.class, "instance").set(null, client);
            for (String name : new String[]{"width", "scaledWidth"}) field(MainWindow.class, name).setInt(mainWindow, WIDTH);
            for (String name : new String[]{"height", "scaledHeight"}) field(MainWindow.class, name).setInt(mainWindow, HEIGHT);
            field(MainWindow.class, "guiScaleFactor").setDouble(mainWindow, 1);
            new LoadingScreen(minecraft, null, null, false);
            check(LoadingScreen.background != LoadingScreen.back, "blur texture is distinct from the sharp scene");
            check(LoadingScreen.background.getImageWidth() == LoadingScreen.back.getImageWidth()/4,
                    "preblur keeps the reference quarter-resolution width");
            check(LoadingScreen.background.getImageHeight() == LoadingScreen.back.getImageHeight()/4,
                    "preblur keeps the reference quarter-resolution height");
            check(textureVariation(LoadingScreen.background) < textureVariation(LoadingScreen.back) * 0.6,
                    "generated background has measurably lower detail than the sharp scene");
            Texture cached = LoadingScreen.background;
            new LoadingScreen(minecraft, null, null, true);
            check(LoadingScreen.background == cached, "resource reload reuses the owned menu blur");
            JelloMainMenu menu = new JelloMainMenu(null, "test-menu", 0, 0, WIDTH, HEIGHT);
            Object copyright = field(JelloMainMenu.class, "copyright").get(menu);
            check(!field(copyright.getClass(), "shadow").getBoolean(copyright), "Sigma PROD copyright is shadow-free");
            transparent = BufferedImageUtil.getTexture("transparent selector overlay", new BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB));
            fbo = GL30.glGenFramebuffers();
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
            color = GL11.glGenTextures();
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, color);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, WIDTH*2, HEIGHT*2, 0,
                    GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer)null);
            GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, color, 0);
            check(GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) == GL30.GL_FRAMEBUFFER_COMPLETE, "complete test framebuffer");
            GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0);
            for (float scale : new float[]{1, 1.5F, 2}) {
                for (float pointer : new float[]{0, WIDTH/2F, WIDTH}) checkButtons(scale, pointer, transparent);
            }
            check(GL11.glGetError() == GL11.GL_NO_ERROR, "no final OpenGL errors");
            System.out.println("MenuBlurGlCheck: " + assertions + " assertions passed");
        } finally {
            if (window != 0) {
                if (transparent != null) transparent.release();
                if (fbo != 0) GL30.glDeleteFramebuffers(fbo);
                if (color != 0) GL11.glDeleteTextures(color);
                GLFW.glfwDestroyWindow(window);
            }
            GLFW.glfwTerminate();
            GLFW.glfwSetErrorCallback(null);
            errors.free();
        }
    }
    private static double textureVariation(Texture texture) {
        texture.bind();
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
        ByteBuffer pixels = BufferUtils.createByteBuffer(texture.getTextureWidth()*texture.getTextureHeight()*4);
        GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        double change = 0;
        int count = 0;
        for (int y=1; y<texture.getImageHeight()-1; y++) for (int x=1; x<texture.getImageWidth()-1; x++) {
            int p=(y*texture.getTextureWidth()+x)*4;
            for (int c=0;c<3;c++) {
                change += Math.abs((pixels.get(p+c)&255)-(pixels.get(p-4+c)&255));
                change += Math.abs((pixels.get(p+c)&255)-(pixels.get(p-texture.getTextureWidth()*4+c)&255));
                count += 2;
            }
        }
        return change/count;
    }
    private static void checkButtons(float scale, float pointer, Texture overlay) throws Exception {
        int width=Math.round(WIDTH*scale), height=Math.round(HEIGHT*scale);
        field(MainWindow.class, "framebufferWidth").setInt(mainWindow, width);
        field(MainWindow.class, "framebufferHeight").setInt(mainWindow, height);
        GuiManager.scaleFactor=scale;
        GL11.glViewport(0, 0, width, height);
        GL11.glMatrixMode(GL11.GL_PROJECTION); GL11.glLoadIdentity(); GL11.glOrtho(0, WIDTH, HEIGHT, 0, -1, 1);
        GL11.glMatrixMode(GL11.GL_MODELVIEW); GL11.glLoadIdentity();
        GL11.glDisable(GL11.GL_DEPTH_TEST); GL11.glDisable(GL11.GL_CULL_FACE); GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL11.glClearColor(0, 0, 0, 1); GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
        SwitchScreen.field21070=pointer;
        SwitchScreen.field21071=pointer*HEIGHT/WIDTH;
        float bx=-40*pointer/WIDTH, by=-40*SwitchScreen.field21071/HEIGHT;
        try (UiDrawContext context=UiDrawContext.begin(width,height,scale)) {
            RenderUtil.drawImage(bx,by,WIDTH+40,HEIGHT+40,LoadingScreen.background);
        }
        int[][] bounds={{211,237,537,93},{211,339,264,61},{484,339,264,61}};
        int[] reference=new int[bounds.length];
        for(int i=0;i<bounds.length;i++) reference[i]=pixel(bounds[i][0]+bounds[i][2]/2,bounds[i][1]+bounds[i][3]/2,scale,height);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
        try (UiDrawContext context=UiDrawContext.begin(width,height,scale)) {
            for(int[] b:bounds) new FadedImage(null,"selector",b[0],b[1],b[2],b[3],overlay).render(context,1);
            check(!GL11.glIsEnabled(GL11.GL_SCISSOR_TEST),"button restores clipping at scale "+scale);
        }
        for(int i=0;i<bounds.length;i++) {
            int[] b=bounds[i];
            check(pixel(b[0]+b[2]/2,b[1]+b[3]/2,scale,height)==reference[i],"selector blur follows the scene parallax at scale "+scale);
            check(pixel(b[0]-2,b[1]+b[3]/2,scale,height)==0,"selector blur does not bleed beyond its left edge");
        }
        check(pixel(480,335,scale,height)==0,"gap between selector rows stays clear");
    }
    private static int pixel(int x,int y,float scale,int height) {
        ByteBuffer pixel=BufferUtils.createByteBuffer(4);
        GL11.glReadPixels(Math.round(x*scale),height-1-Math.round(y*scale),1,1,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixel);
        return (pixel.get(0)&255)<<16 | (pixel.get(1)&255)<<8 | pixel.get(2)&255;
    }
    private static Field field(Class<?> type,String name) throws Exception {Field f=type.getDeclaredField(name);f.setAccessible(true);return f;}
    private static void check(boolean condition,String description) {assertions++;if(!condition)throw new AssertionError(description);}
}
