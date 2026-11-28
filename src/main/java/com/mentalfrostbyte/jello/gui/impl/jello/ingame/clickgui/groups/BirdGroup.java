package com.mentalfrostbyte.jello.gui.impl.jello.ingame.clickgui.groups;

import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.gui.combined.AnimatedIconPanel;
import com.mentalfrostbyte.jello.util.client.render.Resources;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import net.minecraft.client.Minecraft;
import org.newdawn.slick.opengl.Texture;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Map.Entry;
import java.util.Set;
import java.util.TreeMap;

public class BirdGroup extends AnimatedIconPanel {
    private static final long PIPE_SPAWN_MS = 2200L;
    private static final long AUTO_FLY_MS = 500L;
    private static final float PIPE_SPEED = 12.0F;
    private static final int PIPE_W = 52;
    private static final int PIPE_GAP = 100;

    public Texture backgrnd;
    public Texture foregrnd;
    public Texture pipe;
    public Texture pipe2;
    public Texture bird;
    public TreeMap<Long, Double> field20834 = new TreeMap<Long, Double>();
    public float field20835 = 0.5F;
    public float field20836 = 0.0F;
    public long field20837 = System.currentTimeMillis();

    private final Set<Long> scoredPipes = new HashSet<>();
    private int score;
    private boolean dead;
    private long freezeAt;
    private long autoFlyUntil;

    public BirdGroup(CustomGuiScreen var1, String var2, int var3, int var4, int var5, int var6, int var7) {
        super(var1, var2, var3, var4, 700, 512, false);
        this.backgrnd = Resources.loadTexture("com/mentalfrostbyte/gui/resources/games/bg.png");
        this.foregrnd = Resources.loadTexture("com/mentalfrostbyte/gui/resources/games/fg.png");
        this.pipe = Resources.loadTexture("com/mentalfrostbyte/gui/resources/games/pipe.png");
        this.pipe2 = Resources.loadTexture("com/mentalfrostbyte/gui/resources/games/pipe2.png");
        this.bird = Resources.loadTexture("com/mentalfrostbyte/gui/resources/games/bird.png");
        this.method13183();
    }

    private void method13183() {
        this.field20834.clear();
        this.scoredPipes.clear();
        this.score = 0;
        this.field20835 = 0.5F;
        this.field20836 = 0.0F;
        this.dead = false;
        this.freezeAt = 0L;
        this.field20837 = System.currentTimeMillis();
        this.autoFlyUntil = this.field20837 + AUTO_FLY_MS;
    }

    private void method13184(long now) {
        if (this.field20834.isEmpty()) {
            this.field20834.put(now + PIPE_SPAWN_MS * 2, 0.25 + Math.random() * 0.5);
        }

        for (long var5 = this.field20834.lastKey(); var5 < now + PIPE_SPAWN_MS * 2; var5 = this.field20834.lastKey()) {
            this.field20834.put(var5 + PIPE_SPAWN_MS, 0.25 + Math.random() * 0.5);
        }

        Iterator<Entry<Long, Double>> iterator = this.field20834.entrySet().iterator();
        while (iterator.hasNext()) {
            Entry<Long, Double> entry = iterator.next();
            if (entry.getKey() < now - PIPE_SPAWN_MS * 2) {
                iterator.remove();
                this.scoredPipes.remove(entry.getKey());
            }
        }
    }

    @Override
    public void keyPressed(int keyCode) {
        super.keyPressed(keyCode);
        if (keyCode == 32) {
            if (this.dead) {
                this.method13183();
            } else {
                                                                                                 
                                                                            
                this.autoFlyUntil = System.currentTimeMillis();
                this.field20836 = 0.032F;
            }
        }
    }

    @Override
    public void draw(float partialTicks) {
        long now = this.dead ? this.freezeAt : System.currentTimeMillis();
        if (!this.dead) {
            this.method13184(now);

            float var16 = 60.0F / (float) Minecraft.getFps();
            float gravity = 0.026F * var16;
            if (now < this.autoFlyUntil) {
                                                                                                
                this.field20835 = 0.5F;
                this.field20836 = 0.0F;
            } else {
                this.field20835 = Math.max(Math.min(1.0F, this.field20835 + this.field20836 - gravity), 0.0F);
                this.field20836 = Math.max(-gravity, this.field20836 * 0.965F);
            }

            this.checkCollisions(now);
        }

        RenderUtil.scissorScreenArea(this);

        for (int var4 = 0; var4 < 3; var4++) {
            RenderUtil.drawImage((float) (this.xA + 288 * var4), (float) this.yA, 288.0F, 512.0F, this.backgrnd);
        }

        float var6 = 100;
        float var7 = PIPE_SPAWN_MS;
        int var8 = this.heightA - 112;

        for (Entry<Long, Double> entry : this.field20834.entrySet()) {
            long spawnTime = entry.getKey();
            double gapCenter = entry.getValue();
            float var12 = (float) (spawnTime - now) / PIPE_SPEED;
            float var13 = var7 / PIPE_SPEED;
            RenderUtil.drawImage(
                    (float) this.xA + var13 + var12,
                    this.yA - 320 + (int) ((double) var8 * gapCenter) - var6 / 2,
                    (float) PIPE_W,
                    320.0F,
                    this.pipe,
                    ClientColors.LIGHT_GREYISH_BLUE.getColor()
            );
            RenderUtil.drawImage(
                    (float) this.xA + var13 + var12,
                    this.yA + (int) ((double) var8 * gapCenter) + var6 / 2,
                    (float) PIPE_W,
                    320.0F,
                    this.pipe2,
                    ClientColors.LIGHT_GREYISH_BLUE.getColor()
            );
        }

        float var18 = (float) (now % 3400L) / 3400.0F;

        for (int var19 = 0; var19 < 4; var19++) {
            RenderUtil.drawImage((float) (this.xA + 288 * var19) - 288.0F * var18, (float) (this.yA + var8), 288.0F, 112.0F, this.foregrnd);
        }

        float birdFrameWidth = this.bird.getImageWidth() / 3.0F;
        float birdFrameHeight = this.bird.getImageHeight();
        int birdFrame = (int) ((now / 140L) % 3L);
        RenderUtil.drawImage(
                (float) this.xA + 2200.0F / PIPE_SPEED,
                (float) this.yA + (float) var8 * (1.0F - this.field20835),
                40,
                20,
                this.bird,
                ClientColors.LIGHT_GREYISH_BLUE.getColor(),
                birdFrameWidth * (float) birdFrame,
                0.0F,
                birdFrameWidth,
                birdFrameHeight,
                false
        );

        if (this.dead) {
            RenderUtil.drawRoundedRect(
                    (float) (this.xA + 140), (float) (this.yA + 180),
                    (float) (this.xA + 560), (float) (this.yA + 330),
                    RenderUtil2.applyAlpha(0xCC14141F, 1.0F)
            );
            String title = "Game Over";
            String hint = "Score " + this.score + "   |   Space to restart";
            RenderUtil.drawString(
                    ResourceRegistry.JelloMediumFont40,
                    (float) (this.xA + 350 - ResourceRegistry.JelloMediumFont40.getWidth(title) / 2),
                    (float) (this.yA + 215),
                    title, ClientColors.LIGHT_GREYISH_BLUE.getColor()
            );
            RenderUtil.drawString(
                    ResourceRegistry.JelloLightFont20,
                    (float) (this.xA + 350 - ResourceRegistry.JelloLightFont20.getWidth(hint) / 2),
                    (float) (this.yA + 270),
                    hint, RenderUtil2.applyAlpha(ClientColors.LIGHT_GREYISH_BLUE.getColor(), 0.75F)
            );
        }

        RenderUtil.restoreScissor();
        this.field20837 = now;
        super.draw(partialTicks);
    }

    private void checkCollisions(long now) {
        int groundHeight = this.heightA - 112;
        float birdX = (float) this.xA + 2200.0F / PIPE_SPEED;
        float birdY = (float) this.yA + (float) groundHeight * (1.0F - this.field20835);
        float birdW = 40.0F;
        float birdH = 20.0F;

        if (birdY <= (float) this.yA + 2.0F || birdY + birdH >= (float) this.yA + groundHeight) {
            this.die(now);
            return;
        }

        for (Entry<Long, Double> entry : this.field20834.entrySet()) {
            long spawnTime = entry.getKey();
            float pipeX = (float) this.xA + 2200.0F / PIPE_SPEED + (float) (spawnTime - now) / PIPE_SPEED;
            if (pipeX >= birdX + birdW || pipeX + PIPE_W <= birdX) {
                if (pipeX + PIPE_W < birdX && !this.scoredPipes.contains(spawnTime)) {
                    this.scoredPipes.add(spawnTime);
                    this.score++;
                }
                continue;
            }

            float gapCenterY = (float) this.yA + (float) groundHeight * entry.getValue().floatValue();
            float gapTop = gapCenterY - PIPE_GAP / 2.0F;
            float gapBottom = gapCenterY + PIPE_GAP / 2.0F;
            if (birdY < gapTop || birdY + birdH > gapBottom) {
                this.die(now);
                return;
            }
        }
    }

    private void die(long now) {
        if (!this.dead) {
            this.dead = true;
            this.freezeAt = now;
            this.field20836 = 0.0F;
        }
    }

    public int method13179() {
        return this.score;
    }
}
