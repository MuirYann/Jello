package com.mentalfrostbyte.jello.gui.base.elements.impl.maps;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.gui.base.elements.Element;
import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.options.Waypoint2;
import com.mentalfrostbyte.jello.gui.base.interfaces.Class9693;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.client.render.Resources;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.vector.Vector3i;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.List;

public class MapFrame extends Element {
    public Zoom field20647;
    public ChunkPos chunkPos;
    public int field20649 = 8;
    public float field20650 = 0.0F;
    public float field20651 = 0.0F;
    public int field20652;
    public int field20653;
    public Chunk field20654;
    public int field20655;
    public float field20656;
    public float field20657;
    public ChunkPos field20658;
    private final List<Class8041> field20659 = new ArrayList<>();
    private final List<Class9693> field20660 = new ArrayList<>();
    private int field20661 = -1;
    private int field20662 = Integer.MIN_VALUE;
    private int field20663 = Integer.MIN_VALUE;
    private long field20664;
    private long field20665;
    private long field20667;
    private float displayChunkX;
    private float displayChunkZ;
    private boolean field20668;
    private long field20669;
    public Waypoint2 field20666;

    public MapFrame(CustomGuiScreen var1, String var2, int var3, int var4, int var5, int var6) {
        super(var1, var2, var3, var4, var5, var6, false);
        int var9 = 90;
        int var10 = 40;
        int var11 = var5 - var10 - 10;
        int var12 = var6 - var9 - 10;
        this.addToList(this.field20647 = new Zoom(this, "zoom", var11, var12, var10, var9));
        this.chunkPos = Minecraft.getInstance().world.getChunk(Minecraft.getInstance().player.getPosition()).getPos();
        this.displayChunkX = this.chunkPos.x + 0.5F;
        this.displayChunkZ = this.chunkPos.z + 0.5F;
        this.field20651 = -0.5F;
        this.field20650 = -0.5F;
        this.setListening(false);
    }

    public void method13076(boolean var1) {
        this.field20649 = Math.max(3, Math.min(33, !var1 ? this.field20649 + 1 : this.field20649 - 1));
        this.method13083();
    }

    @Override
    public void updatePanelDimensions(int newHeight, int newWidth) {
        super.updatePanelDimensions(newHeight, newWidth);
        if (this.field20909) {
            int var5 = newHeight - this.field20652;
            int var6 = newWidth - this.field20653;
            float var7 = ((float) this.field20649 - 1.0F) / (float) this.field20649;
            float var8 = (float) this.widthA / ((float) this.field20649 * 2.0F * var7);
            this.field20651 += (float) var5 / var8;
            this.field20650 += (float) var6 / var8;
            this.displayChunkX = (float) this.chunkPos.x - this.field20651;
            this.displayChunkZ = (float) this.chunkPos.z - this.field20650;
        }

        this.field20652 = newHeight;
        this.field20653 = newWidth;
    }

    public void method13077(int var1, int var2) {
        this.field20662 = var1 / 16;
        this.field20663 = var2 / 16;
        long now = System.currentTimeMillis();
        this.field20664 = now;
        this.field20665 = now;
        this.field20669 = now;
        this.field20668 = Math.abs(this.field20662 + 0.5F - this.displayChunkX) > 3.5F
                || Math.abs(this.field20663 + 0.5F - this.displayChunkZ) > 3.5F;
        this.field20647.field20687 = true;
    }

    public void method13084(Waypoint2 waypoint) {
        this.field20666 = waypoint;
    }

    private void method13085() {
        if (this.field20662 == Integer.MIN_VALUE || this.field20663 == Integer.MIN_VALUE) {
            return;
        }

        long now = System.currentTimeMillis();
        long elapsed = Math.max(1L, Math.min(40L, now - this.field20669));
        this.field20669 = now;

        float targetX = (float) this.field20662 + 0.5F;
        float targetZ = (float) this.field20663 + 0.5F;
        float dx = targetX - this.displayChunkX;
        float dz = targetZ - this.displayChunkZ;

        if (Math.abs(dx) < 0.04F && Math.abs(dz) < 0.04F) {
            this.displayChunkX = targetX;
            this.displayChunkZ = targetZ;
            this.field20662 = Integer.MIN_VALUE;
            this.field20663 = Integer.MIN_VALUE;
            this.field20668 = false;
            this.chunkPos = new ChunkPos((int) Math.floor(this.displayChunkX),
                    (int) Math.floor(this.displayChunkZ));
            this.field20651 = (float) this.chunkPos.x - this.displayChunkX;
            this.field20650 = (float) this.chunkPos.z - this.displayChunkZ;
            this.field20647.field20687 = true;
            return;
        }

        // Exponential ease with a per-frame distance cap keeps the map moving
        // every frame instead of jumping a sixth of the remaining distance.
        float ease = 1.0F - (float) Math.pow(0.35D, (double) elapsed / 260.0D);
        float stepX = Math.max(-0.9F, Math.min(0.9F, dx * ease));
        float stepZ = Math.max(-0.9F, Math.min(0.9F, dz * ease));
        this.displayChunkX += stepX;
        this.displayChunkZ += stepZ;

        int chunkX = (int) Math.floor(this.displayChunkX);
        int chunkZ = (int) Math.floor(this.displayChunkZ);
        if (chunkX != this.chunkPos.x || chunkZ != this.chunkPos.z) {
            this.chunkPos = new ChunkPos(chunkX, chunkZ);
            this.field20647.field20687 = true;
            this.field20664 = now;
        }
        this.field20651 = (float) this.chunkPos.x - this.displayChunkX;
        this.field20650 = (float) this.chunkPos.z - this.displayChunkZ;

        if (now - this.field20665 >= 90L) {
            this.field20665 = now;
            this.field20647.field20687 = true;
        }
    }

    @Override
    public boolean onClick(int mouseX, int mouseY, int mouseButton) {
        if (this.method13298() && mouseButton == 1) {
            int var6 = Math.max(this.widthA, this.heightA);
            float var7 = (float) (this.widthA - var6) / 2.0F;
            float var8 = (float) (this.heightA - var6) / 2.0F;
            float var9 = (float) mouseX - ((float) this.method13271() + var8 + (float) (var6 / 2));
            float var10 = (float) (Minecraft.getInstance().getMainWindow().getHeight() - mouseY) - ((float) this.method13272() + var7 + (float) (var6 / 2));
            float var11 = (float) var6 / ((float) (this.field20649 - 1) * 2.0F);
            float var12 = (float) (this.chunkPos.x * 16) - this.field20651 * 16.0F;
            float var13 = (float) (this.chunkPos.z * 16) - this.field20650 * 16.0F;
            float var14 = var12 + var9 / var11 * 16.0F;
            float var15 = var13 - var10 / var11 * 16.0F;
            this.method13081(mouseX, mouseY, new Vector3i(Math.round(var14), 0, Math.round(var15)));
            return false;
        } else {
            this.method13083();
            return super.onClick(mouseX, mouseY, mouseButton);
        }
    }

    @Override
    public void onScroll(float scroll) {
        super.onScroll(scroll);
        if (this.method13298()) {
            this.field20649 = Math.round(Math.max(3.0F, Math.min(33.0F, (float) this.field20649 + scroll / 10.0F)));
            this.method13083();
        }
    }

    @Override
    public void draw(float partialTicks) {
        Minecraft var4 = Minecraft.getInstance();
        this.method13085();
        ChunkPos var5 = new ChunkPos(this.chunkPos.x, this.chunkPos.z);
        var5.x = (int) ((double) var5.x - Math.floor(this.field20651));
        var5.z = (int) ((double) var5.z - Math.floor(this.field20650));
        if (partialTicks != 1.0F) {
            this.field20647.field20687 = true;
        }

        int revision = Client.getInstance().waypointsManager.method30008();
        long nowMs = System.currentTimeMillis();
        boolean geometryChanged = this.field20654 == null
                || this.field20649 != this.field20655
                || !this.field20658.equals(var5);
        if (geometryChanged || (this.field20661 != revision && nowMs - this.field20667 >= 180L)) {
            this.field20654 = Client.getInstance().waypointsManager.method30003(var5, this.field20649 * 2);
            this.field20661 = revision;
            this.field20667 = nowMs;
            this.field20664 = nowMs;
        }

        if (this.field20654 == null || this.field20649 != this.field20655 || this.field20651 != this.field20657 || this.field20650 != this.field20656) {
            this.field20647.field20687 = true;
        }

        int var6 = Math.max(this.widthA, this.heightA);
        int var7 = (this.widthA - var6) / 2;
        int var8 = (this.heightA - var6) / 2;
        float var9 = (float) this.field20649 / ((float) this.field20649 - 1.0F);
        float var10 = (float) var6 / ((float) this.field20649 * 2.0F);
        double var11 = ((double) this.field20650 - Math.floor(this.field20650)) * (double) var10;
        double var13 = ((double) this.field20651 - Math.floor(this.field20651)) * (double) var10;
        TextureManager textureManager = var4.getTextureManager();
        textureManager.bindTexture(TextureManager.RESOURCE_LOCATION_EMPTY);
        RenderUtil.startScissor(this.xA, this.yA, this.xA + this.widthA, this.yA + this.heightA, true);
        GL11.glPushMatrix();
        GL11.glTranslatef((float) (this.xA + this.widthA / 2), (float) (this.yA + this.heightA / 2), 0.0F);
        GL11.glScalef(var9, var9, 0.0F);
        GL11.glRotatef(-90.0F, 0.0F, 0.0F, 1.0F);
        GL11.glTranslatef((float) (-this.xA - this.widthA / 2), (float) (-this.yA - this.heightA / 2), 0.0F);
        GL11.glTranslated(-var11, var13, 0.0);
        RenderUtil.method11453(
                (float) (this.xA + var7),
                (float) (this.yA + var8),
                (float) var6,
                (float) var6,
                this.field20654.field30546,
                -1,
                0.0F,
                0.0F,
                (float) this.field20654.field30544,
                (float) this.field20654.field30545,
                true,
                false
        );
        GL11.glPopMatrix();

        for (Waypoint2 var16 : Client.getInstance().waypointsManager.getWaypoints()) {
            float var17 = (float) (this.chunkPos.x * 16) - this.field20651 * 16.0F;
            float var18 = (float) (this.chunkPos.z * 16) - this.field20650 * 16.0F;
            float var19 = (float) var16.x - var17 + 1.0F;
            float var20 = (float) var16.z - var18 + 1.0F;
            float var21 = (float) var6 / ((float) (this.field20649 - 1) * 2.0F);
            boolean selected = this.field20666 != null
                    && this.field20666.x == var16.x
                    && this.field20666.z == var16.z;
            float pinW = selected ? 50.0F : 42.0F;
            float pinH = selected ? 70.0F : 60.0F;
            RenderUtil.drawImage(
                    (float) (this.xA + Math.round(var19 * var21 / 16.0F) + this.widthA / 2 - pinW / 2.0F),
                    (float) (this.yA + Math.round(var20 * var21 / 16.0F) + this.heightA / 2 - pinH + 8.0F),
                    pinW,
                    pinH,
                    Resources.waypointPNG,
                    var16.color
            );
        }

        if (var4.player != null) {
            float playerX = (float) var4.player.getPosX();
            float playerZ = (float) var4.player.getPosZ();
            float mapX = (float) (this.chunkPos.x * 16) - this.field20651 * 16.0F;
            float mapZ = (float) (this.chunkPos.z * 16) - this.field20650 * 16.0F;
            float markerScale = (float) var6 / ((float) (this.field20649 - 1) * 2.0F);
            float px = this.xA + (playerX - mapX + 1.0F) * markerScale / 16.0F + this.widthA / 2.0F;
            float py = this.yA + (playerZ - mapZ + 1.0F) * markerScale / 16.0F + this.heightA / 2.0F;
            RenderUtil.drawCircle(px, py, 7.0F, RenderUtil2.applyAlpha(0xFFFFFFFF, 0.9F));
            RenderUtil.drawCircle(px, py, 4.0F, 0xFF1E2830);
        }

        long now = System.currentTimeMillis();
        if (this.field20668 && (this.field20662 != Integer.MIN_VALUE || now - this.field20664 < 500L)) {
            float centerX = this.xA + this.widthA / 2.0F;
            float centerY = this.yA + this.heightA / 2.0F;
            for (int i = 0; i < 8; i++) {
                double angle = Math.toRadians((now % 900L) / 900.0D * 360.0D + i * 45.0D);
                float px = centerX + (float) Math.cos(angle) * 18.0F;
                float py = centerY + (float) Math.sin(angle) * 18.0F;
                RenderUtil.drawCircle(px, py, 3.0F,
                        RenderUtil2.applyAlpha(0xFF8AB2FF, 0.18F + 0.1F * i));
            }
        }

        RenderUtil.restoreScissor();
        int var22 = Math.round((float) (this.chunkPos.x * 16) - this.field20651 * 16.0F);
        int var23 = Math.round((float) (this.chunkPos.z * 16) - this.field20650 * 16.0F);
        String var24 = var22 + "  " + var23;
        RenderUtil.drawString(
                ResourceRegistry.JelloLightFont14,
                (float) (this.xA - ResourceRegistry.JelloLightFont14.getWidth(var24) - 23),
                (float) (this.yA + 35),
                var24,
                RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), 0.4F)
        );
        this.field20656 = this.field20650;
        this.field20657 = this.field20651;
        this.field20655 = this.field20649;
        this.field20658 = var5;
        super.draw(partialTicks);
    }

    public final void method13080(Class8041 var1) {
        this.field20659.add(var1);
    }

    public final void method13081(int var1, int var2, Vector3i var3) {
        for (Class8041 var7 : this.field20659) {
            var7.method27609(this, var1, var2, var3);
        }
    }

    public final void method13082(Class9693 var1) {
        this.field20660.add(var1);
    }

    public final void method13083() {
        for (Class9693 var4 : this.field20660) {
            var4.method37947(this);
        }
    }

    public interface Class8041 {
        void method27609(MapFrame var1, int var2, int var3, Vector3i var4);
    }
}
