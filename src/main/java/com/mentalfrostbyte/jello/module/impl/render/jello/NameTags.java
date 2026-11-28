package com.mentalfrostbyte.jello.module.impl.render.jello;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender2DOffset;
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
import com.mentalfrostbyte.jello.util.client.render.SigmaFont;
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

            this.tagAnchors.clear();

            for (Entity entity : this.entities) {
                float scale = 1.0F;
                if (shouldMagnify) {
                    scale = (float) Math.max(1.0, Math.sqrt(PositionUtil.calculateDistanceSquared(entity) / 30.0));
                }

                this.addTagAnchor(entity, null, scale);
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

                                this.addTagAnchor(entity, this.field24007.get(uuid), scale);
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

    private final List<TagAnchor> tagAnchors = new ArrayList<>();

    private record TagAnchor(Entity entity, String label, float centerX, float centerY, float unit) {
    }

    private void addTagAnchor(Entity entity, String label, float magnify) {
        if (entity == null) {
            return;
        }

        double posX = PositionUtil.getEntityPosition(entity).x;
        double posY = PositionUtil.getEntityPosition(entity).y + (double) entity.getHeight() + 0.15D;
        double posZ = PositionUtil.getEntityPosition(entity).z;

        float[] head = this.projectToGui(posX, posY, posZ);
        float[] below = this.projectToGui(posX, posY - 1.0D, posZ);
        if (head == null || below == null) {
            return;
        }

        float pixelsPerBlock = Math.abs(head[1] - below[1]);
        if (pixelsPerBlock < 1.0F || pixelsPerBlock > 3000.0F) {
            return;
        }

        this.tagAnchors.add(new TagAnchor(entity, label, head[0], head[1], 0.009F * magnify * pixelsPerBlock));
    }

    private float[] projectToGui(double worldX, double worldY, double worldZ) {
        FloatBuffer modelView = BufferUtils.createFloatBuffer(16);
        FloatBuffer projection = BufferUtils.createFloatBuffer(16);
        GL11.glGetFloatv(GL11.GL_MODELVIEW_MATRIX, modelView);
        GL11.glGetFloatv(GL11.GL_PROJECTION_MATRIX, projection);

        float[] m = new float[16];
        float[] p = new float[16];
        modelView.get(m);
        projection.get(p);

        float vx = (float) worldX;
        float vy = (float) worldY;
        float vz = (float) worldZ;

        float mx = m[0] * vx + m[4] * vy + m[8] * vz + m[12];
        float my = m[1] * vx + m[5] * vy + m[9] * vz + m[13];
        float mz = m[2] * vx + m[6] * vy + m[10] * vz + m[14];
        float mw = m[3] * vx + m[7] * vy + m[11] * vz + m[15];

        float cx = p[0] * mx + p[4] * my + p[8] * mz + p[12] * mw;
        float cy = p[1] * mx + p[5] * my + p[9] * mz + p[13] * mw;
        float cz = p[2] * mx + p[6] * my + p[10] * mz + p[14] * mw;
        float cw = p[3] * mx + p[7] * my + p[11] * mz + p[15] * mw;

        if (cw <= 0.0001F) {
            return null;
        }

        float ndcX = cx / cw;
        float ndcY = cy / cw;
        float ndcZ = cz / cw;
        if (ndcZ < -1.0F || ndcZ > 1.0F) {
            return null;
        }

        float scale = (float) mc.getMainWindow().getGuiScaleFactor();
        float width = (float) mc.getFramebuffer().framebufferWidth;
        float height = (float) mc.getFramebuffer().framebufferHeight;
        return new float[]{(ndcX + 1.0F) * 0.5F * width / scale, (1.0F - ndcY) * 0.5F * height / scale};
    }

    @EventTarget
    public void onRender2D(EventRender2DOffset event) {
        if (!this.isEnabled() || mc.player == null || mc.world == null || this.tagAnchors.isEmpty()) {
            return;
        }

        boolean blur = this.getBooleanValueFromSettingName("Blur") && BlurEngine.frameBuff != null;
        NameProtect nameProtect = (NameProtect) Client.getInstance().moduleManager.getModuleByClass(NameProtect.class);
        int accentColor = ClientColors.LIGHT_GREYISH_BLUE.getColor();

        for (TagAnchor anchor : this.tagAnchors) {
            Entity entity = anchor.entity;
            String name = anchor.label != null ? anchor.label : entity.getName().getString().replaceAll("§.", "");
            if (name.isEmpty()) {
                continue;
            }

            if (anchor.label == null && nameProtect != null && nameProtect.isEnabled()
                    && name.equals(mc.getSession().getUsername())) {
                name = nameProtect.getStringSettingValueByName("Username");
            }

            int nameSize = Math.max(6, Math.min(40, Math.round(22.0F * anchor.unit)));
            int healthSize = Math.max(6, Math.round((float) nameSize * 0.55F));
            int padding = Math.max(2, nameSize / 4);

            float health = 0.0F;
            float healthRatio = 0.0F;
            if (entity instanceof LivingEntity living) {
                health = Math.round(living.getHealth() * 10.0F) / 10.0F;
                healthRatio = Math.max(0.0F, Math.min(1.0F, living.getHealth() / Math.max(0.01F, living.getMaxHealth())));
            }

            int boxWidth = Math.max(SigmaFont.width(name, nameSize),
                    SigmaFont.width("Health: 20.0", healthSize)) + padding * 2;
            int boxHeight = nameSize + healthSize + padding * 2 + 4;

            int x = Math.round(anchor.centerX - (float) boxWidth / 2.0F);
            int y = Math.round(anchor.centerY - (float) boxHeight - 4.0F);

            int background = this.backgroundColor;
            if (Client.getInstance().friendManager.isFriendPure(entity)) {
                background = RenderUtil.applyAlpha(-16171506, 0.5F);
            } else if (Client.getInstance().friendManager.isFriend(entity)) {
                background = RenderUtil.applyAlpha(-6750208, 0.5F);
            }

            if (blur) {
                RenderUtil.drawSampledBlur(x, y, boxWidth, boxHeight);
                background = RenderUtil.applyAlpha(background, 0.30F);
            }

            RenderUtil.drawRect2((float) x, (float) y, (float) boxWidth, (float) boxHeight, background);
            RenderUtil.drawRect2((float) x, (float) y, (float) boxWidth, 1.0F, RenderUtil.applyAlpha(0xFFFFFF, 0.10F));
            RenderUtil.drawRect2((float) x, (float) y + (float) boxHeight - 1.0F, (float) boxWidth, 1.0F,
                    RenderUtil.applyAlpha(0xFFFFFF, 0.10F));

            SigmaFont.draw(name, (float) (x + padding), (float) (y + padding), nameSize, accentColor);

            int healthColor = healthRatio > 0.5F ? 0xFF57D98B : healthRatio > 0.25F ? 0xFFF2C14E : 0xFFE05A5A;
            int barTop = y + boxHeight - 3;
            RenderUtil.drawRect2((float) x, (float) barTop, (float) boxWidth, 2.0F, RenderUtil.applyAlpha(0x000000, 0.35F));
            RenderUtil.drawRect2((float) x, (float) barTop, (float) boxWidth * healthRatio, 2.0F,
                    RenderUtil.applyAlpha(healthColor, 0.95F));
            SigmaFont.draw("Health: " + health, (float) (x + padding), (float) (y + padding + nameSize),
                    healthSize, RenderUtil.applyAlpha(accentColor, 0.72F));
        }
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

