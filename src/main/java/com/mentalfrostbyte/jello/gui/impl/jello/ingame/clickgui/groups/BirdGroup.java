package com.mentalfrostbyte.jello.gui.impl.jello.ingame.clickgui.groups;

import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.gui.combined.AnimatedIconPanel;
import com.mentalfrostbyte.jello.util.client.render.Resources;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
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
    private static final float BIRD_W = 40.0F;
    private static final float BIRD_H = 20.0F;
    private static final float HITBOX_INSET_X = 5.0F;
    private static final float HITBOX_INSET_Y = 3.0F;
    // Normalized playfield units per second: a flap rises about 62 pixels.
    private static final float FLAP_SPEED = 1.0F;
    private static final float GRAVITY = 3.2F;
    private static final float MAX_FALL_SPEED = 1.6F;
    private static final double PHYSICS_STEP_SECONDS = 1.0 / 120.0;
    private static final double MAX_FRAME_SECONDS = 0.1;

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
    private long lastFrameNanos;
    private double gameTimeMillis;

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
        this.gameTimeMillis = this.field20837;
        this.lastFrameNanos = System.nanoTime();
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


                this.autoFlyUntil = this.field20837;
                this.field20836 = FLAP_SPEED;
            }
        }
    }

    private void updatePhysics() {
        long frameNanos = System.nanoTime();
        double elapsed = Math.min(MAX_FRAME_SECONDS,
                Math.max(0.0, (frameNanos - this.lastFrameNanos) / 1_000_000_000.0));
        this.lastFrameNanos = frameNanos;
        if (this.dead) {
            return;
        }

        this.method13184(this.field20837);
        while (elapsed > 0.0 && !this.dead) {
            double step = Math.min(PHYSICS_STEP_SECONDS, elapsed);
            if (this.gameTimeMillis < this.autoFlyUntil) {
                step = Math.min(step, (this.autoFlyUntil - this.gameTimeMillis) / 1000.0);
                this.field20835 = 0.5F;
                this.field20836 = 0.0F;
            } else {
                // Integrate displacement as well as velocity, independently of render FPS.
                float nextVelocity = Math.max(-MAX_FALL_SPEED, this.field20836 - GRAVITY * (float) step);
                this.field20835 += (this.field20836 + nextVelocity) * 0.5F * (float) step;
                this.field20836 = nextVelocity;
            }
            this.gameTimeMillis += step * 1000.0;
            this.field20837 = (long) this.gameTimeMillis;
            this.checkCollisions(this.field20837);
            elapsed -= step;
        }
    }

    @Override
    public void draw(float partialTicks) {
        this.updatePhysics();
        long now = this.dead ? this.freezeAt : this.field20837;

        RenderUtil.scissorScreenArea(this);

        for (int var4 = 0; var4 < 3; var4++) {
            RenderUtil.drawImage((float) (this.xA + 288 * var4), (float) this.yA, 288.0F, 512.0F, this.backgrnd);
        }

        int var8 = this.heightA - 112;

        for (Entry<Long, Double> entry : this.field20834.entrySet()) {
            float pipeX = this.getPipeX(entry.getKey(), now);
            float gapCenterY = this.getGapCenterY(entry.getValue());
            RenderUtil.drawImage(
                    pipeX,
                    gapCenterY - PIPE_GAP / 2.0F - 320.0F,
                    (float) PIPE_W,
                    320.0F,
                    this.pipe,
                    ClientColors.LIGHT_GREYISH_BLUE.getColor()
            );
            RenderUtil.drawImage(
                    pipeX,
                    gapCenterY + PIPE_GAP / 2.0F,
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
                this.getBirdX(),
                (float) this.yA + (float) var8 * (1.0F - this.field20835),
                BIRD_W,
                BIRD_H,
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
        super.draw(partialTicks);
    }

    private float getBirdX() {
        return (float) this.xA + PIPE_SPAWN_MS / PIPE_SPEED;
    }

    private float getPipeX(long spawnTime, long now) {
        return Math.round(this.getBirdX() + (float) (spawnTime - now) / PIPE_SPEED);
    }

    private float getGapCenterY(double gapCenter) {
        return this.yA + (int) ((this.heightA - 112) * gapCenter);
    }

    private void checkCollisions(long now) {
        int groundHeight = this.heightA - 112;
        // Ignore transparent sprite edges, while keeping the visible bird unchanged.
        float birdX = Math.round(this.getBirdX()) + HITBOX_INSET_X;
        float birdY = Math.round(this.yA + groundHeight * (1.0F - this.field20835)) + HITBOX_INSET_Y;
        float birdW = BIRD_W - HITBOX_INSET_X * 2.0F;
        float birdH = BIRD_H - HITBOX_INSET_Y * 2.0F;

        if (birdY <= (float) this.yA || birdY + birdH >= (float) this.yA + groundHeight) {
            this.die(now);
            return;
        }

        for (Entry<Long, Double> entry : this.field20834.entrySet()) {
            long spawnTime = entry.getKey();
            float pipeX = this.getPipeX(spawnTime, now);
            if (pipeX >= birdX + birdW || pipeX + PIPE_W <= birdX) {
                if (pipeX + PIPE_W < birdX && !this.scoredPipes.contains(spawnTime)) {
                    this.scoredPipes.add(spawnTime);
                    this.score++;
                }
                continue;
            }

            float gapCenterY = this.getGapCenterY(entry.getValue());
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
