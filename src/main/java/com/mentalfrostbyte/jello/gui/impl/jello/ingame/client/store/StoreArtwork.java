package com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.store;

import com.mentalfrostbyte.jello.util.client.render.ui.UiDrawContext;
import com.mojang.blaze3d.platform.GlStateManager;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.newdawn.slick.opengl.Texture;
import org.newdawn.slick.opengl.TextureImpl;
import org.newdawn.slick.opengl.TextureLoader;

import java.io.InputStream;

/** Owned cover textures and rounded textured geometry; no framebuffer stencil or blur dependency. */
public final class StoreArtwork implements AutoCloseable {
    private final Texture[] textures = new Texture[3];
    private final boolean[] attempted = new boolean[3];
    private static final String[] NAMES = {"essentials", "forest", "dusk"};

    private Texture texture(int index) {
        index = Math.floorMod(index, 3);
        if (!attempted[index]) {
            attempted[index] = true;
            String path = "/assets/minecraft/com/mentalfrostbyte/gui/resources/store/" + NAMES[index] + ".png";
            try (InputStream input = StoreArtwork.class.getResourceAsStream(path)) {
                if (input != null) textures[index] = TextureLoader.getTexture("PNG", input);
            } catch (Exception unavailable) {
                com.mentalfrostbyte.Client.logger.warn("Could not load store cover {}", path, unavailable);
            }
        }
        return textures[index];
    }

    public void draw(int index, float x, float y, float width, float height, float radius, float opacity) {
        if (width <= 0 || height <= 0) return;
        Texture texture = texture(index);
        drawTexture(texture,x,y,width,height,radius,opacity);
    }

    /** Shared texture renderer used by footage previews as well as catalogue covers. */
    public static void drawTexture(Texture texture,float x,float y,float width,float height,float radius,float opacity) {
        if (texture == null || width <= 0 || height <= 0) return;
        int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int unit = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        int matrix = GL11.glGetInteger(GL11.GL_MATRIX_MODE);
        TextureImpl.unbind();
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glMatrixMode(GL11.GL_TEXTURE); GL11.glPushMatrix(); GL11.glLoadIdentity();
        try {
            GL20.glUseProgram(0);
            int units = Math.max(1, GL11.glGetInteger(GL13.GL_MAX_TEXTURE_UNITS));
            for (int i=1;i<units;i++) { GL13.glActiveTexture(GL13.GL_TEXTURE0+i); GL11.glDisable(GL11.GL_TEXTURE_2D); }
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glEnable(GL11.GL_TEXTURE_2D); GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture.getTextureID());
            GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL11.GL_TEXTURE_ENV_MODE, GL11.GL_MODULATE);
            GL11.glDisable(GL11.GL_ALPHA_TEST); GL11.glDisable(GL11.GL_DEPTH_TEST); GL11.glDepthMask(false);
            GL11.glDisable(GL11.GL_CULL_FACE); GL11.glEnable(GL11.GL_BLEND);
            GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glColor4f(1,1,1,UiDrawContext.applyOpacity(Math.max(0,Math.min(1,opacity))));
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            float imageRatio=texture.getImageWidth()/(float)texture.getImageHeight();
            float targetRatio=width/height;
            float sourceW=texture.getImageWidth(),sourceH=texture.getImageHeight();
            if(targetRatio>imageRatio)sourceH=sourceW/targetRatio; else sourceW=sourceH*targetRatio;
            float sourceX=(texture.getImageWidth()-sourceW)*.5F,sourceY=(texture.getImageHeight()-sourceH)*.5F;
            float r=Math.min(radius,Math.min(width,height)*.5F);
            GL11.glBegin(GL11.GL_TRIANGLE_FAN);
            vertex(x+width*.5F,y+height*.5F,x,y,width,height,sourceX,sourceY,sourceW,sourceH,texture);
            // Four quarter circles, clockwise; the closing first point seals the fan.
            for(int corner=0;corner<4;corner++) {
                float centerX=x+(corner==0||corner==3?r:width-r);
                float centerY=y+(corner<2?r:height-r);
                for(int step=0;step<=8;step++) {
                    double angle=Math.toRadians(180+corner*90+step*90.0/8);
                    vertex(centerX+(float)Math.cos(angle)*r,centerY+(float)Math.sin(angle)*r,
                            x,y,width,height,sourceX,sourceY,sourceW,sourceH,texture);
                }
            }
            vertex(x,y+r,x,y,width,height,sourceX,sourceY,sourceW,sourceH,texture);
            GL11.glEnd();
        } finally {
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL11.glMatrixMode(GL11.GL_TEXTURE);GL11.glPopMatrix();
            GL11.glPopAttrib();GL13.glActiveTexture(unit);GL11.glMatrixMode(matrix);GL20.glUseProgram(program);
            GlStateManager.resyncUiState();TextureImpl.unbind();
        }
    }

    private static void vertex(float vx,float vy,float x,float y,float width,float height,
                               float sx,float sy,float sw,float sh,Texture texture) {
        GL11.glTexCoord2f((sx+(vx-x)/width*sw)/texture.getTextureWidth(),(sy+(vy-y)/height*sh)/texture.getTextureHeight());
        GL11.glVertex2f(vx,vy);
    }

    @Override public void close() {
        for(int i=0;i<textures.length;i++)if(textures[i]!=null){textures[i].release();textures[i]=null;attempted[i]=false;}
    }
}
