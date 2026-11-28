package com.mentalfrostbyte.jello.module.impl.render.jello;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRenderNameTag;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.player.Blink;
import com.mentalfrostbyte.jello.module.impl.render.Freecam;
import com.mentalfrostbyte.jello.module.impl.render.NameProtect;
import com.mentalfrostbyte.jello.module.impl.render.jello.esp.util.Class8781;
import com.mentalfrostbyte.jello.module.impl.render.jello.nametags.FurnaceTracker;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.client.render.Resources;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.game.player.PlayerUtil;
import com.mentalfrostbyte.jello.util.game.player.combat.CombatUtil;
import com.mentalfrostbyte.jello.util.game.render.BlurEngine;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.world.PositionUtil;
import com.mentalfrostbyte.jello.util.game.world.blocks.BlockUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.block.FurnaceBlock;
import net.minecraft.client.gui.screen.inventory.FurnaceScreen;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.passive.TameableEntity;
import net.minecraft.entity.passive.horse.HorseEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.container.ContainerType;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.CClickWindowPacket;
import net.minecraft.network.play.client.CPlayerTryUseItemOnBlockPacket;
import net.minecraft.network.play.server.SOpenWindowPacket;
import net.minecraft.network.play.server.SSetSlotPacket;
import net.minecraft.network.play.server.SWindowPropertyPacket;
import net.minecraft.util.math.BlockPos;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.newdawn.slick.TrueTypeFont;
import org.newdawn.slick.opengl.Texture;
import team.sdhq.eventBus.annotations.EventTarget;

import java.awt.*;
import java.nio.FloatBuffer;
import java.util.List;
import java.util.*;
import java.util.Map.Entry;

public class NameTags extends Module {
    public static final HashMap<String, Texture> field24003 = new HashMap<>();

    static {
        field24003.put("Tomygaims", Resources.tomyPNG);
        field24003.put("Andro24", Resources.androPNG);
        field24003.put("Gretorm", Resources.lpPNG);
        field24003.put("Flyinqq", Resources.codyPNG);
        field24003.put("cxbot", Resources.cxPNG);
    }

    public int backgroundColor = RenderUtil.applyAlpha(RenderUtil
            .method17690(ClientColors.LIGHT_GREYISH_BLUE.getColor(), ClientColors.DEEP_TEAL.getColor(), 75.0F), 0.5F);
    public final HashMap<BlockPos, FurnaceTracker> furnaceTrackers = new HashMap<>();
    public BlockPos currentBlockPos;
    public final List<Entity> entities = new ArrayList<>();
    public boolean trackFurnaces = false;
    public final HashMap<UUID, String> field24007 = new HashMap<>();

    public NameTags() {
        super(ModuleCategory.RENDER, "NameTags", "Render better name tags");
        this.registerSetting(new BooleanSetting("Magnify", "Scales nametags to keep them readable", true));
        this.registerSetting(new BooleanSetting("Furnaces", "Shows furnaces info once open", true));
        this.registerSetting(new BooleanSetting("Mob Owners", "Shows mob owners", true));
        this.registerSetting(new BooleanSetting("Blur", "Blur the world behind the name tag", true));
        this.setAvailableOnClassic(false);
    }

    @EventTarget
    public void onTick(EventUpdate event) {
        if (this.isEnabled()) {
            this.trackFurnaces = this.getBooleanValueFromSettingName("Furnaces");
            if (!this.trackFurnaces) {
                this.furnaceTrackers.clear();
            } else {
                Iterator<Entry<BlockPos, FurnaceTracker>> iterator = this.furnaceTrackers.entrySet().iterator();
                while (iterator.hasNext()) {
                    Entry<BlockPos, FurnaceTracker> entry = iterator.next();


                    if (!(mc.world.getBlockState(entry.getKey()).getBlock() instanceof FurnaceBlock)) {
                        iterator.remove();
                    }


                    entry.getValue().updateSmelting();
                }
            }

            this.entities.clear();

            for (Entity var7 : BlockUtil.sortPlayers(CombatUtil.getAllPlayersInWorld())) {
                if (var7 != mc.player
                        && var7 != Freecam.player
                        && var7 != Blink.clientPlayerEntity
                        && !var7.isInvisible()
                        && !Client.getInstance().botManager.isBot(var7)) {
                    this.entities.add(var7);
                }
            }
        }
    }

    @EventTarget
    public void onSendPacket(EventSendPacket event) {
        if (this.isEnabled()) {
            if (event.packet instanceof CPlayerTryUseItemOnBlockPacket var4) {
                if (mc.world.getBlockState(var4.func_218794_c().getPos()).getBlock() instanceof FurnaceBlock) {
                    this.currentBlockPos = var4.func_218794_c().getPos();
                }
            }

            if (event.packet instanceof CClickWindowPacket clickWindowPacket) {
                FurnaceTracker var5 = this.getFurnaceTrackerByWindowId(clickWindowPacket.getWindowId());
                if (var5 == null) {
                    return;
                }

                if (mc.currentScreen instanceof FurnaceScreen furnace) {
                    var5.inputStack = furnace.getContainer().getSlot(0).getStack();
                    var5.fuelStack = new ItemStack(furnace.getContainer().getSlot(1).getStack().getItem());
                    var5.fuelStack.count = furnace.getContainer().getSlot(1).getStack().count;
                    var5.outputStack = furnace.getContainer().getSlot(2).getStack();
                }
            }
        }
    }

    @EventTarget
    public void onReceivePacket(EventReceivePacket event) {
        if (this.isEnabled()) {
            if (event.packet instanceof SOpenWindowPacket sOpenWindowPacket) {
                if (sOpenWindowPacket.getContainerType() != ContainerType.FURNACE) {
                    return;
                }

                this.furnaceTrackers.put(this.currentBlockPos, new FurnaceTracker(sOpenWindowPacket.getWindowId()));
            }

            if (event.packet instanceof SSetSlotPacket sSetSlotPacket) {
                FurnaceTracker var5 = this.getFurnaceTrackerByWindowId(sSetSlotPacket.getWindowId());
                if (var5 == null) {
                    return;
                }

                if (sSetSlotPacket.getSlot() == 0) {
                    var5.inputStack = new ItemStack(sSetSlotPacket.getStack().getItem());
                    var5.inputStack.count = sSetSlotPacket.getStack().count;
                } else if (sSetSlotPacket.getSlot() == 1) {
                    var5.fuelStack = new ItemStack(sSetSlotPacket.getStack().getItem());
                    var5.fuelStack.count = sSetSlotPacket.getStack().count;
                } else if (sSetSlotPacket.getSlot() == 2) {
                    var5.outputStack = new ItemStack(sSetSlotPacket.getStack().getItem());
                    var5.outputStack.count = sSetSlotPacket.getStack().count;
                }
            }

            if (event.packet instanceof SWindowPropertyPacket sWindowPropertyPacket) {
                FurnaceTracker var8 = this.getFurnaceTrackerByWindowId(sWindowPropertyPacket.getWindowId());
                if (var8 == null) {
                    return;
                }

                switch (sWindowPropertyPacket.getProperty()) {
                    case 0:
                        var8.smeltDelay = sWindowPropertyPacket.getValue();
                        break;
                    case 1:
                        var8.cooldown = sWindowPropertyPacket.getValue();
                        break;
                    case 2:
                        var8.smeltTime = (float) sWindowPropertyPacket.getValue();
                        break;
                    case 3:
                        var8.smeltProgress = (float) sWindowPropertyPacket.getValue();
                }
            }
        }
    }

    public FurnaceTracker getFurnaceTrackerByWindowId(int windowId) {
        for (Entry<BlockPos, FurnaceTracker> entry : this.furnaceTrackers.entrySet()) {
            if (entry.getValue().windowId == windowId) {
                return entry.getValue();
            }
        }
        return null;
    }

    @EventTarget
    public void on3D(EventRender3D event) {
        if (this.isEnabled()) {
            RenderSystem.glMultiTexCoord2f(33986, 240.0F, 240.0F);
            boolean shouldMagnify = this.getBooleanValueFromSettingName("Magnify");

            for (Entity entity : this.entities) {
                float scale = 1.0F;
                if (shouldMagnify) {
                    scale = (float) Math.max(1.0, Math.sqrt(PositionUtil.calculateDistanceSquared(entity) / 30.0));
                }

                this.drawNametag(
                        PositionUtil.getEntityPosition(entity).x,
                        PositionUtil.getEntityPosition(entity).y + (double) entity.getHeight(),
                        PositionUtil.getEntityPosition(entity).z,
                        entity,
                        scale,
                        null);
                entity.getDataManager().set(Entity.CUSTOM_NAME_VISIBLE, false);
            }

            for (Entry<BlockPos, FurnaceTracker> entry : this.furnaceTrackers.entrySet()) {
                float scale = 1.0F;
                if (shouldMagnify) {
                    scale = (float) Math.max(0.8F,
                            Math.sqrt(PositionUtil.calculateDistanceSquared(entry.getKey()) / 30.0));
                }

                this.drawFurnaceNametag(entry.getKey(), entry.getValue(), scale);
            }

            if (this.getBooleanValueFromSettingName("Mob Owners")) {
                for (Entity entity : mc.world.getAllEntities()) {
                    if (entity instanceof TameableEntity || entity instanceof HorseEntity) {
                        UUID uuid = (entity instanceof TameableEntity)
                                ? ((TameableEntity) entity).getOwnerId()
                                : ((HorseEntity) entity).getOwnerUniqueId();
                        if (uuid != null) {
                            if (!this.field24007.containsKey(uuid)) {
                                this.field24007.put(uuid, null);

                                new Thread(() -> {
                                    try {
                                        List<String> var4x = PlayerUtil.getMobOwners(uuid.toString());
                                        if (var4x == null || var4x.isEmpty()) {
                                            return;
                                        }
                                        this.field24007.put(uuid, var4x.get(var4x.size() - 1));
                                    } catch (Exception ignored) {
                                    }
                                }).start();
                            }

                            if (this.field24007.get(uuid) != null) {
                                float scale = 1.0F;
                                if (this.getBooleanValueFromSettingName("Magnify")) {
                                    scale = (float) Math.max(1.0,
                                            Math.sqrt(PositionUtil.calculateDistanceSquared(entity) / 30.0));
                                }

                                this.drawNametag(
                                        PositionUtil.getEntityPosition(entity).x,
                                        PositionUtil.getEntityPosition(entity).y + (double) entity.getHeight(),
                                        PositionUtil.getEntityPosition(entity).z,
                                        entity,
                                        scale,
                                        this.field24007.get(uuid));
                                entity.getDataManager().set(Entity.CUSTOM_NAME_VISIBLE, false);
                            }
                        }
                    }
                }
            }

            GL11.glDisable(2896);
            RenderSystem.glMultiTexCoord2f(33986, 240.0F, 240.0F);
            mc.getTextureManager().bindTexture(TextureManager.RESOURCE_LOCATION_EMPTY);
        }
    }

    public void drawFurnaceNametag(BlockPos furnacePos, FurnaceTracker furnace, float partialTicks) {
        TrueTypeFont font = ResourceRegistry.JelloLightFont25;

        float renderX = (float) ((double) furnacePos.getX() - mc.gameRenderer.getActiveRenderInfo().getPos().getX() + 0.5);
        float renderY = (float) ((double) furnacePos.getY() - mc.gameRenderer.getActiveRenderInfo().getPos().getY() + 1.0);
        float renderZ = (float) ((double) furnacePos.getZ() - mc.gameRenderer.getActiveRenderInfo().getPos().getZ() + 0.5);

        GL11.glBlendFunc(770, 771);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glEnable(GL11.GL_LINE_SMOOTH);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDepthMask(false);

        float smeltingProgress = Math.min(furnace.smeltTime / furnace.smeltProgress, 1.0F);
        float cooldownProgress = Math.min((float) furnace.smeltDelay / (float) furnace.cooldown, 1.0F);
        int padding = 14;
        GL11.glPushMatrix();
        GL11.glAlphaFunc(GL11.GL_GREATER, 0.0F);
        GL11.glTranslated(renderX, renderY + 0.6F - 0.33333334F * (1.0F - partialTicks), renderZ);
        GL11.glRotatef(mc.gameRenderer.getActiveRenderInfo().getYaw(), 0.0F, -1.0F, 0.0F);
        GL11.glRotatef(mc.gameRenderer.getActiveRenderInfo().getPitch(), 1.0F, 0.0F, 0.0F);
        GL11.glPushMatrix();

        float scale = 0.008F;
        GL11.glScalef(-scale * partialTicks, -scale * partialTicks, -scale * partialTicks);

        int nameplateWidth;
        ItemStack outputItem = furnace.refreshOutput();
        if (outputItem != null) {
            nameplateWidth = Math.max(ResourceRegistry.JelloLightFont20.getWidth(outputItem.getDisplayName().getString()), 50);
        } else {
            nameplateWidth = 37;
        }

        int boxWidth = 51 + nameplateWidth + padding * 2;
        int boxHeight = 85 + padding * 2;

        GL11.glTranslated(-boxWidth / 2, -boxHeight / 2, 0.0);

        RenderUtil.drawRect(0.0F, 0.0F, (float) boxWidth, (float) boxHeight, this.backgroundColor);
        RenderUtil.drawRoundedRect(0.0F, 0.0F, (float) boxWidth, (float) boxHeight, 20.0F, 0.5F);

        RenderUtil.drawString(font, padding, (float) (padding - 5), "Furnace", ClientColors.LIGHT_GREYISH_BLUE.getColor());
        if (outputItem == null) {
            RenderUtil.drawString(
                    ResourceRegistry.JelloLightFont20, (float) (padding + 15), (float) (padding + 40), "Empty",
                    RenderUtil.applyAlpha(ClientColors.LIGHT_GREYISH_BLUE.getColor(), 0.6F));
        }

        ItemStack itemStack = furnace.refreshOutput();
        if (itemStack != null) {
            RenderUtil.drawItem(itemStack, padding, padding + 27, 45, 45);
            RenderUtil.drawString(ResourceRegistry.JelloLightFont20, (float) (padding + 51), 40.0F,
                    itemStack.getDisplayName().getString(), ClientColors.LIGHT_GREYISH_BLUE.getColor());
            RenderUtil.drawString(ResourceRegistry.JelloLightFont14, (float) (padding + 51), 62.0F,
                    "Count: " + itemStack.count, ClientColors.LIGHT_GREYISH_BLUE.getColor());
        }

        RenderUtil.drawRect(0.0F, (float) boxHeight - 12.0F, Math.min((float) boxWidth * cooldownProgress, (float) boxWidth),
                (float) boxHeight - 6.0F, RenderUtil.applyAlpha(-106750, 0.3F));
        RenderUtil.drawRect(
                0.0F, (float) boxHeight - 6.0F, Math.min((float) boxWidth * smeltingProgress, (float) boxWidth), (float) boxHeight,
                RenderUtil.applyAlpha(ClientColors.LIGHT_GREYISH_BLUE.getColor(), 0.75F));
        GL11.glPopMatrix();
        GL11.glPopMatrix();
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_DEPTH_TEST);
        GL11.glEnable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_LINE_SMOOTH);
        GL11.glDepthMask(true);
        GL11.glDisable(GL11.GL_BLEND);
    }

    public void drawNametag(double x, double y, double z, Entity var7, float var8, String var9) {
        TrueTypeFont var12 = ResourceRegistry.JelloLightFont25;
        String var13 = var9 == null ? var7.getName().getString().replaceAll("§.", "") : var9;
        if (Client.getInstance().moduleManager.getModuleByClass(NameProtect.class).isEnabled()
                && var13.equals(mc.getSession().getUsername())) {
            var13 = Client.getInstance().moduleManager.getModuleByClass(NameProtect.class)
                    .getStringSettingValueByName("Username");
        }

        if (var13.length() == 0) {
            return;
        }

        float var14 = (float) (x - mc.gameRenderer.getActiveRenderInfo().getPos().getX());
        float var15 = (float) (y - mc.gameRenderer.getActiveRenderInfo().getPos().getY());
        float var16 = (float) (z - mc.gameRenderer.getActiveRenderInfo().getPos().getZ());
        GL11.glBlendFunc(770, 771);
        GL11.glEnable(3042);
        GL11.glEnable(2848);
        GL11.glDisable(2929);
        GL11.glDisable(2896);
        GL11.glDepthMask(false);
        String var17 = (float) Math.round(((LivingEntity) var7).getHealth() * 10.0F) / 10.0F + "";
        float var18 = Math.min(((LivingEntity) var7).getHealth() / ((LivingEntity) var7).getMaxHealth(), 1.0F);


        GL11.glPushMatrix();
        GL11.glAlphaFunc(519, 0.0F);
        GL11.glTranslated(var14, var15 + 0.6F - 0.33333334F * (1.0F - var8), var16);
        GL11.glRotatef(mc.gameRenderer.getActiveRenderInfo().getYaw(), 0.0F, -1.0F, 0.0F);
        GL11.glRotatef(mc.gameRenderer.getActiveRenderInfo().getPitch(), 1.0F, 0.0F, 0.0F);
        GL11.glScalef(-0.009F * var8, -0.009F * var8, -0.009F * var8);


        int var19 = this.backgroundColor;
        if (!Client.getInstance().friendManager.isFriendPure(var7)) {
            if (Client.getInstance().friendManager.isFriend(var7)) {
                var19 = RenderUtil.applyAlpha(-6750208, 0.5F);
            }
        } else {
            var19 = RenderUtil.applyAlpha(-16171506, 0.5F);
        }

        int var20 = RenderUtil
                .applyAlpha(!(var7 instanceof PlayerEntity) ? ClientColors.LIGHT_GREYISH_BLUE.getColor()
                        : new Color(Class8781.method31663((PlayerEntity) var7)).getRGB(), 0.5F);
        boolean blurActive = this.getBooleanValueFromSettingName("Blur") && BlurEngine.frameBuff != null;
        int var21 = var12.getWidth(var13) / 2;
        boolean special = field24003.containsKey(var13);
        if (this.getBooleanValueFromSettingName("Blur")) {
            float blurLeft = (float) (-var21 - 10) + 9.0F - (special ? 31.0F : 0.0F);
            float blurWidth = (float) (var21 * 2 + 20) - 18.0F + (special ? 58.0F : 0.0F);
            this.drawBackdrop(blurLeft, -16.0F, blurWidth, (float) (var12.getHeight() + 9), 0.92F);
        }
        if (!special) {
            RenderUtil.drawRoundedRect((float) (-var21 - 10), -25.0F, (float) (var21 * 2 + 20),
                    (float) (var12.getHeight() + 27), 20.0F, blurActive ? 0.28F : 0.5F);
        } else {
            int var22 = Color.getHSBColor((float) (System.currentTimeMillis() % 10000L) / 10000.0F, 0.5F, 1.0F)
                    .getRGB();

            RenderUtil.drawImage(
                    (float) (-var21 - 10 - 31),
                    -25.0F, (float) (var12.getHeight() + 27),
                    (float) (var12.getHeight() + 27),
                    field24003.get(var13),
                    RenderUtil.applyAlpha(var22, 0.7f)
            );

            RenderUtil.drawImage((float) (-var21 - 10 - 31 + var12.getHeight() + 27), -25.0F, 14.0F,
                    (float) (var12.getHeight() + 27), Resources.shadowRightPNG,
                    RenderUtil.applyAlpha(ClientColors.LIGHT_GREYISH_BLUE.getColor(), 0.6F));

            RenderUtil.drawRoundedRect((float) (-var21 - 10 - 31), -25.0F, (float) (var21 * 2 + 20 + 31 + 27),
                    (float) (var12.getHeight() + 27), 20.0F, 0.5F);
            GL11.glTranslatef(27.0F, 0.0F, 0.0F);
        }

        if (blurActive) {
            var19 = RenderUtil.applyAlpha(var19, 0.32F);
        }

        RenderUtil.drawRect((float) (-var21 - 10), -25.0F, (float) (var21 + 10), (float) (var12.getHeight() + 2),
                var19);
        RenderUtil.drawRect((float) (-var21 - 10),
                (float) (var12.getHeight() - 1) - (float) ((LivingEntity) var7).hurtTime / 3.0F,
                Math.min((float) (var21 * 2 + 20) * (var18 - 0.5F), (float) (var21 + 10)),
                (float) (var12.getHeight() + 2), var20);


        GL11.glTranslated(-var12.getWidth(var13) / 2, 0.0, 0.0);
        int var26 = ResourceRegistry.JelloLightFont14.getWidth("Health: 20.0");
        String var23 = "Health: ";
        int var24 = var12.getWidth(var13);
        if (var26 > var24) {
            var23 = "H: ";
        }

        RenderUtil.drawString(var12, 0.0F, -20.0F, var13, ClientColors.LIGHT_GREYISH_BLUE.getColor());
        RenderUtil.drawString(ResourceRegistry.JelloLightFont14, 0.0F, 10.0F, var23 + var17,
                ClientColors.LIGHT_GREYISH_BLUE.getColor());


        GL11.glPopMatrix();


        GL11.glEnable(2929);
        GL11.glEnable(2896);
        GL11.glDisable(2848);
        GL11.glDepthMask(true);
        GL11.glDisable(3042);
    }


    private void drawBackdrop(float left, float top, float width, float height, float alpha) {
        if (!Client.getInstance().guiManager.getHqIngameBlur()) {
            Client.getInstance().guiManager.setHqIngameBlur(true);
        }
        if (BlurEngine.frameBuff == null) {
            return;
        }

        float[] cornerA = this.project(left, top);
        float[] cornerB = this.project(left + width, top + height);
        int frameWidth = mc.getFramebuffer().framebufferWidth;
        int frameHeight = mc.getFramebuffer().framebufferHeight;

        float pixelLeft = Math.max(0.0F, Math.min(cornerA[0], cornerB[0]));
        float pixelRight = Math.min((float) frameWidth, Math.max(cornerA[0], cornerB[0]));
        float pixelTop = Math.max(0.0F, Math.min(cornerA[1], cornerB[1]));
        float pixelBottom = Math.min((float) frameHeight, Math.max(cornerA[1], cornerB[1]));
        if (pixelRight - pixelLeft < 2.0F || pixelBottom - pixelTop < 2.0F) {
            return;
        }

        float guiScale = Math.max(1.0F, RenderUtil.getGuiScaleFactor());
        int scaledX = (int) (pixelLeft / guiScale);
        int scaledY = (int) (pixelTop / guiScale);
        int scaledWidth = (int) ((pixelRight - pixelLeft) / guiScale);
        int scaledHeight = (int) ((pixelBottom - pixelTop) / guiScale);
        BlurEngine.drawBlur(scaledX, scaledY, scaledWidth, scaledHeight);

        int pixelWidth = (int) (pixelRight - pixelLeft);
        int pixelHeight = (int) (pixelBottom - pixelTop);

        if (!BlurEngine.isCoveredPixels((int) pixelLeft, (int) pixelTop, pixelWidth, pixelHeight)) {
            BlurEngine.blurNow((int) pixelLeft, (int) pixelTop, pixelWidth, pixelHeight);
        }

        float nx0 = 2.0F * pixelLeft / (float) frameWidth - 1.0F;
        float nx1 = 2.0F * pixelRight / (float) frameWidth - 1.0F;
        float ny0 = 1.0F - 2.0F * pixelTop / (float) frameHeight;
        float ny1 = 1.0F - 2.0F * pixelBottom / (float) frameHeight;
        float u0 = pixelLeft / (float) frameWidth;
        float u1 = pixelRight / (float) frameWidth;
        float v0 = 1.0F - pixelTop / (float) frameHeight;
        float v1 = 1.0F - pixelBottom / (float) frameHeight;

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glDisable(GL11.GL_BLEND);
        RenderSystem.enableTexture();
        RenderSystem.color4f(1.0F, 1.0F, 1.0F, 1.0F);
        BlurEngine.frameBuff.bindFramebufferTexture();

        GL11.glBegin(GL11.GL_QUADS);
        GL11.glTexCoord2f(u0, v0);
        GL11.glVertex3f(nx0, ny0, 0.0F);
        GL11.glTexCoord2f(u1, v0);
        GL11.glVertex3f(nx1, ny0, 0.0F);
        GL11.glTexCoord2f(u1, v1);
        GL11.glVertex3f(nx1, ny1, 0.0F);
        GL11.glTexCoord2f(u0, v1);
        GL11.glVertex3f(nx0, ny1, 0.0F);
        GL11.glEnd();

        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPopMatrix();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPopMatrix();
        GL11.glPopAttrib();
        GL11.glEnable(GL11.GL_BLEND);
        RenderSystem.enableTexture();
        RenderSystem.color4f(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private float[] project(float x, float y) {
        FloatBuffer modelView = BufferUtils.createFloatBuffer(16);
        FloatBuffer projection = BufferUtils.createFloatBuffer(16);
        GL11.glGetFloatv(GL11.GL_MODELVIEW_MATRIX, modelView);
        GL11.glGetFloatv(GL11.GL_PROJECTION_MATRIX, projection);

        float mv0 = modelView.get(0), mv1 = modelView.get(1), mv2 = modelView.get(2), mv3 = modelView.get(3);
        float mv4 = modelView.get(4), mv5 = modelView.get(5), mv6 = modelView.get(6), mv7 = modelView.get(7);
        float mv12 = modelView.get(12), mv13 = modelView.get(13), mv14 = modelView.get(14), mv15 = modelView.get(15);

        float viewX = mv0 * x + mv4 * y + mv12;
        float viewY = mv1 * x + mv5 * y + mv13;
        float viewZ = mv2 * x + mv6 * y + mv14;
        float viewW = mv3 * x + mv7 * y + mv15;

        float clipX = projection.get(0) * viewX + projection.get(4) * viewY + projection.get(8) * viewZ + projection.get(12) * viewW;
        float clipY = projection.get(1) * viewX + projection.get(5) * viewY + projection.get(9) * viewZ + projection.get(13) * viewW;
        float clipW = projection.get(3) * viewX + projection.get(7) * viewY + projection.get(11) * viewZ + projection.get(15) * viewW;
        if (clipW == 0.0F) {
            clipW = 1.0F;
        }

        int frameWidth = mc.getFramebuffer().framebufferWidth;
        int frameHeight = mc.getFramebuffer().framebufferHeight;
        float ndcX = clipX / clipW;
        float ndcY = clipY / clipW;
        return new float[]{(ndcX + 1.0F) * 0.5F * (float) frameWidth, (1.0F - ndcY) * 0.5F * (float) frameHeight};
    }

    public static int[] waypointLabelSize(String text) {
        TrueTypeFont font = ResourceRegistry.JelloLightFont20;
        return new int[]{font.getWidth(text) + 16, font.getHeight() + 10};
    }

    public static void drawWaypointLabel(String text, int x, int y, int accent) {
        int[] size = waypointLabelSize(text);
        int width = size[0];
        int height = size[1];

        RenderUtil.drawRoundedRect((float) x, (float) y, (float) width, (float) height, 6.0F, 0.45F);
        RenderUtil.drawRect2((float) x, (float) y, (float) width, (float) height, 0xA614141F);
        RenderUtil.drawRect2((float) x, (float) y, (float) width, 1.0F,
                RenderUtil.applyAlpha(accent, 0.62F));
        RenderUtil.drawString(ResourceRegistry.JelloLightFont20, (float) x + 8.0F, (float) y + 4.0F,
                text, ClientColors.LIGHT_GREYISH_BLUE.getColor());
    }

    @EventTarget
    public void method16934(EventRenderNameTag event) {
        if (this.isEnabled()
                && event.getEntity() instanceof PlayerEntity) {
            event.cancelled = true;
        }
    }
}

