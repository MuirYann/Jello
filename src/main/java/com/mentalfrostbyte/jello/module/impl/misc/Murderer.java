package com.mentalfrostbyte.jello.module.impl.misc;

import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender2DOffset;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mojang.datafixers.util.Pair;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.EquipmentSlotType;
import net.minecraft.item.ItemStack;
import net.minecraft.item.SwordItem;
import net.minecraft.network.play.server.SEntityEquipmentPacket;
import net.minecraft.network.play.server.SRespawnPacket;
import org.lwjgl.opengl.GL11;
import org.newdawn.slick.TrueTypeFont;
import org.newdawn.slick.opengl.Texture;
import org.newdawn.slick.opengl.TextureLoader;
import team.sdhq.eventBus.annotations.EventTarget;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public class Murderer extends Module {
    public String murdererSkinName = "IBreakerman";
    private Texture murdererSkinHead;
    private boolean initialisedTexture = true;
    private boolean foundMurderer;
    private volatile String requestedSkinUUID;

    public Murderer() {
        super(ModuleCategory.MISC, "Murderer", "Detects murderer in murder mystery minigame on hypixel");
        this.registerSetting(new BooleanSetting("GUI", "Shows a GUI with info on the murderer", true));
        this.registerSetting(new BooleanSetting("Chat Message", "Sends a message with the murderer's name", true));
    }

    @EventTarget
    public void onReceive(EventReceivePacket event) {
        if (!this.isEnabled()) {
            return;
        }

        if (event.packet instanceof SEntityEquipmentPacket equipmentPacket) {
            mc.execute(() -> handleEquipment(equipmentPacket));
        } else if (event.packet instanceof SRespawnPacket) {
            mc.execute(this::clearDetection);
        }
    }

    private void handleEquipment(SEntityEquipmentPacket packet) {
        if (!this.isEnabled() || mc.world == null) {
            return;
        }

        Entity entity = mc.world.getEntityByID(packet.getEntityID());
        if (!(entity instanceof PlayerEntity)) {
            return;
        }

        for (Pair<EquipmentSlotType, ItemStack> pair : packet.func_241790_c_()) {
            if (pair.getSecond() == null || !(pair.getSecond().getItem() instanceof SwordItem)) {
                continue;
            }

            String name = entity.getName().getUnformattedComponentText();
            this.murdererSkinName = name;
            this.foundMurderer = true;
            String uuid = entity.getUniqueID().toString().replace("-", "");
            if (!uuid.equals(this.requestedSkinUUID)) {
                this.requestedSkinUUID = uuid;
                if (this.murdererSkinHead != null) {
                    this.murdererSkinHead.release();
                    this.murdererSkinHead = null;
                }
                this.initialisedTexture = true;
                loadMurdererSkinHead(uuid);
            }
            return;
        }
    }

    private void clearDetection() {
        this.foundMurderer = false;
        this.requestedSkinUUID = null;
        if (this.murdererSkinHead != null) {
            this.murdererSkinHead.release();
            this.murdererSkinHead = null;
        }
    }

    @Override
    public void onDisable() {
        this.clearDetection();
    }

    @EventTarget
    public void onRender(EventRender2DOffset event) {
        if (this.foundMurderer) {
            if (this.getBooleanValueFromSettingName("GUI")) {
                TrueTypeFont var4 = ResourceRegistry.JelloLightFont20;
                int width = Minecraft.getInstance().getMainWindow().getWidth();
                int height = Minecraft.getInstance().getMainWindow().getHeight();
                if (this.initialisedTexture && this.murdererSkinHead != null) {
                    this.initialisedTexture = false;
                }

                if (this.murdererSkinHead != null) {
                    RenderUtil.drawRoundedRect(
                            (float) (width - var4.getWidth(this.murdererSkinName) - 90), (float) (height - 130), (float) (width - 10), (float) (height - 10), 1342177280
                    );
                    RenderUtil.drawImage((float) (width - var4.getWidth(this.murdererSkinName) - 80), (float) (height - 120), 50.0F, 100.0F, this.murdererSkinHead);
                    RenderUtil.drawString(
                            var4, (float) (width - var4.getWidth(this.murdererSkinName) - 20), (float) (height - var4.getHeight(this.murdererSkinName) - 60), this.murdererSkinName, -1
                    );
                }
            }
        }
    }

    public void loadMurdererSkinHead(String playerUUID) {
        if (playerUUID == null || playerUUID.isEmpty()) {
            return;
        }

        Thread worker = new Thread(() -> {
            byte[] imageBytes = null;
            HttpURLConnection connection = null;
            try {
                URL url = new URL("https://crafatar.com/avatars/" + playerUUID + "?size=48");
                connection = (HttpURLConnection) url.openConnection();
                connection.setRequestProperty("User-Agent", "Mozilla/5.0");
                connection.setConnectTimeout(5000);
                connection.setReadTimeout(5000);
                connection.setDoInput(true);
                try (InputStream input = connection.getInputStream()) {
                    BufferedImage image = ImageIO.read(input);
                    if (image != null) {
                        imageBytes = convertBufferedImageToBytes(image);
                    }
                }
            } catch (Exception ignored) {
                // Skin lookup is optional; keep the in-game detection usable when the service is unavailable.
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }

            final byte[] downloaded = imageBytes;
            mc.execute(() -> {
                if (!this.isEnabled() || !playerUUID.equals(this.requestedSkinUUID) || !this.foundMurderer || downloaded == null) {
                    return;
                }
                try (InputStream input = new ByteArrayInputStream(downloaded)) {
                    Texture texture = TextureLoader.getTexture("PNG", input, GL11.GL_NEAREST);
                    if (this.murdererSkinHead != null) {
                        this.murdererSkinHead.release();
                    }
                    this.murdererSkinHead = texture;
                    this.initialisedTexture = true;
                } catch (Exception ignored) {
                    this.murdererSkinHead = null;
                }
            });
        }, "Murderer-Skin-Download");
        worker.setDaemon(true);
        worker.start();
    }

    private byte[] convertBufferedImageToBytes(BufferedImage image) {
        try (java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream()) {
            ImageIO.write(image, "png", baos);
            return baos.toByteArray();
        } catch (Exception e) {
            return new byte[0];
        }
    }
}