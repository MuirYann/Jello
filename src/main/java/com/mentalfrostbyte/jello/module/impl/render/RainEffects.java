package com.mentalfrostbyte.jello.module.impl.render;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender2DOffset;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ColorSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.module.impl.render.rain.RainBlockWatcher;
import com.mentalfrostbyte.jello.module.impl.render.rain.WetReflectionRenderer;
import com.mentalfrostbyte.jello.module.impl.render.rain.RainGeometry;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.block.BlockState;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.vector.Vector3d;
import net.minecraft.world.World;
import net.minecraft.world.gen.Heightmap;
import org.lwjgl.opengl.GL11;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.HighestPriority;
import team.sdhq.eventBus.annotations.priority.HigherPriority;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Adds configurable rain streaks, screen-space ground reflections, rain-impact
 * ripples, and screen-space water drops using the legacy-compatible GL path.
 */
public class RainEffects extends Module {
    private static final int MAX_DROPS = 64;
    private static final int MAX_RIPPLES = 72;
    private static final int CLIENT_RAIN_DROPS = 640;
    // Scan nearby columns first without stalling a frame at large view distances.
    // Block edits retain their separate immediate invalidation path.
    private static final int MAX_GROUND_SCAN_COLUMNS_PER_TICK = 1024;
    private static final int MAX_INSTANT_COLUMNS_PER_PASS = 4096;
    private static final float TWO_PI = (float) (Math.PI * 2.0F);

    private final ClientRainDrop[] clientRain = new ClientRainDrop[CLIENT_RAIN_DROPS];
    private final ColorSetting rainColor;
    private final WetReflectionRenderer wetReflectionRenderer = new WetReflectionRenderer();
    private final Long2ObjectOpenHashMap<List<GroundSurface>> groundSurfaces = new Long2ObjectOpenHashMap<>();
    private final Long2IntOpenHashMap groundScanTicks = new Long2IntOpenHashMap();
    private final Long2IntOpenHashMap groundHeights = new Long2IntOpenHashMap();
    private final Long2IntOpenHashMap particleHeights = new Long2IntOpenHashMap();
    private final Map<Integer, List<GroundSurface>> groundRows = new HashMap<>();
    private final Set<Integer> dirtyRows = new HashSet<>();
    /** Columns invalidated by block edits since the last pass; consumed before anything is drawn. */
    private final LongSet pendingColumns = new LongOpenHashSet();
    private int particleHeightTick = Integer.MIN_VALUE;
    private ClientWorld particleWorld;
    private final List<GroundRipple> ripples = new ArrayList<>(MAX_RIPPLES);
    private final Random random = new Random(0x5241494EL);
    private ArrayDeque<BlockPos> scanQueue = new ArrayDeque<>();
    private ClientWorld scannedWorld;
    private BlockPos scanCenter;
    private int scannedRange = -1;
    private int lastScanTick;
    private int lastPlayerRippleTick = Integer.MIN_VALUE / 2;
    private double lastPlayerX;
    private double lastPlayerZ;
    private boolean hasLastPlayerPosition;
    private boolean lastPlayerOnGround;
    private long lastFrameNanos;
    private float wetness;

    public RainEffects() {
        super(ModuleCategory.RENDER, "Rain Effects", "Adds rain, wet ground, ripples and water drops on the HUD");
        this.registerSetting(new BooleanSetting("Rain Scene", "Show rain even when the world is clear", true));
        this.registerSetting(new BooleanSetting("Client Rain", "Render lightweight client-side rain streaks", true));
        this.registerSetting(new NumberSetting<>("Intensity", "Rain and HUD wetness strength", 0.62F, 0.15F, 1.0F, 0.05F));
        this.registerSetting(new NumberSetting<>("Particle Intensity", "Number of visible client rain streaks", 0.5F, 0.0F, 1.0F, 0.05F));
        this.registerSetting(new NumberSetting<>("Particle Speed", "Fall speed multiplier for client rain", 1.0F, 0.25F, 2.5F, 0.05F));
        this.registerSetting(this.rainColor = new ColorSetting("Rain Color", "Color of client rain streaks and glow", 0xFFB8D7F0));
        this.registerSetting(new NumberSetting<>("Glow", "Additive halo strength on rain streaks", 0.55F, 0.0F, 1.5F, 0.05F));
        this.registerSetting(new BooleanSetting("HUD Wetness", "Show water droplets on HUD panels with backgrounds", true));
        this.registerSetting(new NumberSetting<>("HUD Drops", "Number of visible water droplets", 40.0F, 12.0F, MAX_DROPS, 1.0F));
        this.registerSetting(new BooleanSetting("Ground Film", "Render shader-like puddle reflections on wet surfaces", true));
        this.registerSetting(new BooleanSetting("Rain Ripples", "Show expanding rings where rain hits the ground", true));
        this.registerSetting(new BooleanSetting("Player Waves", "Send ripples across wet ground when landing or walking", true));
        this.registerSetting(new BooleanSetting("Hand Wetness", "Apply subtle wet highlights to held items", true));
        this.registerSetting(new NumberSetting<>("Distance", "Maximum distance for wet ground effects", (float) RainGeometry.DEFAULT_DISTANCE, (float) RainGeometry.MIN_DISTANCE, (float) RainGeometry.MAX_DISTANCE, 1.0F));
        this.registerSetting(new NumberSetting<>("Ground Opacity", "Strength of the wet surface reflection", 0.45F, 0.1F, 1.0F, 0.05F));
        this.registerSetting(new NumberSetting<>("Puddle Coverage", "Amount of ground covered by reflective puddles", 0.35F, 0.0F, 1.0F, 0.05F));
        for (int i = 0; i < this.clientRain.length; i++) {
            this.clientRain[i] = new ClientRainDrop(this.random.nextFloat() * TWO_PI,
                    this.random.nextFloat() * 2.0F - 1.0F,
                    this.random.nextFloat() * 2.0F - 1.0F,
                    0.55F + this.random.nextFloat() * 0.85F,
                    0.55F + this.random.nextFloat() * 0.65F);
        }
    }

    /** True only while the Rain Scene option should force precipitation. */
    public static boolean isRainSceneActive(World world) {
        if (world == null || !World.OVERWORLD.equals(world.getDimensionKey())) {
            return false;
        }
        RainEffects effects = getModule();
        return effects != null && effects.isEnabled() && effects.getBooleanValueFromSettingName("Rain Scene");
    }

    /** True when vanilla weather billboards should be replaced with client streaks. */
    public static boolean isClientRainActive(World world) {
        if (world == null || !World.OVERWORLD.equals(world.getDimensionKey())) {
            return false;
        }
        RainEffects effects = getModule();
        // Secondary views skip EventRender3D and must retain native precipitation.
        return effects != null && effects.isEnabled() && !Client.dontRenderHand
                && effects.getBooleanValueFromSettingName("Client Rain");
    }

    /** The late rain pass needs world depth after Fabulous transparency has composited its color. */
    public static boolean shouldPreserveSceneDepth(World world) {
        if (world == null || !World.OVERWORLD.equals(world.getDimensionKey()) || Client.dontRenderHand) {
            return false;
        }
        RainEffects effects = getModule();
        return effects != null && effects.isEnabled()
                && (effects.getBooleanValueFromSettingName("Client Rain")
                || effects.getBooleanValueFromSettingName("Ground Film")
                || effects.getBooleanValueFromSettingName("Rain Ripples")
                || effects.getBooleanValueFromSettingName("Player Waves"));
    }

    /** Returns the client rain particle multiplier, leaving vanilla rain untouched when this module is inactive. */
    public static float getClientRainParticleIntensity(World world) {
        if (world == null || !World.OVERWORLD.equals(world.getDimensionKey())) {
            return 1.0F;
        }
        RainEffects effects = getModule();
        if (effects == null || !effects.isEnabled() || !effects.getBooleanValueFromSettingName("Client Rain")) {
            return 1.0F;
        }
        return Math.max(0.0F, Math.min(1.0F, effects.getNumberValueBySettingName("Particle Intensity")));
    }

    /**
     * Returns the strength the native world renderer should use. Keeping the
     * override at the renderer boundary avoids mutating server weather state.
     */
    public static float getRenderRainStrength(World world, float original) {
        if (!isRainSceneActive(world)) {
            return original;
        }

        RainEffects effects = getModule();
        float configured = effects == null ? 0.62F : effects.getNumberValueBySettingName("Intensity");
        return Math.max(original, Math.max(0.0F, Math.min(1.0F, configured)));
    }

    public static float getWetness(World world) {
        RainEffects effects = getModule();
        if (world == null || effects == null || !effects.isEnabled()
                || !effects.getBooleanValueFromSettingName("HUD Wetness")) {
            return 0.0F;
        }
        return Math.max(0.0F, Math.min(1.0F, effects.wetness));
    }

    public static int getHudDropCount(World world) {
        RainEffects effects = getModule();
        if (world == null || effects == null || !effects.isEnabled()
                || !effects.getBooleanValueFromSettingName("HUD Wetness")) {
            return 0;
        }
        return Math.max(0, Math.min(MAX_DROPS,
                Math.round(effects.getNumberValueBySettingName("HUD Drops"))));
    }

    /** Handheld water is a local client effect and never changes item data. */
    public static float getHandWetness(World world) {
        RainEffects effects = getModule();
        if (world == null || effects == null || !effects.isEnabled()
                || !effects.getBooleanValueFromSettingName("Hand Wetness")
                || mc.player == null || mc.player.world != world) {
            return 0.0F;
        }
        BlockPos exposure = mc.player.getPosition().up();
        if (!world.canSeeSky(exposure)) {
            return 0.0F;
        }
        float rain = getRenderRainStrength(world, world.getRainStrength(1.0F));
        return Math.max(0.0F, Math.min(1.0F, rain));
    }

    private static boolean isPlayerExposedToRain(World world) {
        if (world == null || mc.player == null || mc.player.world != world
                || !world.canSeeSky(mc.player.getPosition().up())) {
            return false;
        }
        return isRainSceneActive(world) || world.isRaining();
    }

    private static RainEffects getModule() {
        Client client = Client.getInstance();
        return client == null || client.moduleManager == null
                ? null
                : (RainEffects) client.moduleManager.getModuleByClass(RainEffects.class);
    }

    @Override
    public void onEnable() {
        RainBlockWatcher.setTracking(true);
    }

    @Override
    public void onDisable() {
        this.wetness = 0.0F;
        this.lastFrameNanos = 0L;
        this.scannedWorld = null;
        this.scanCenter = null;
        this.scanQueue.clear();
        this.groundSurfaces.clear();
        this.groundScanTicks.clear();
        this.groundHeights.clear();
        this.groundRows.clear();
        this.dirtyRows.clear();
        this.particleHeights.clear();
        this.particleWorld = null;
        this.ripples.clear();
        this.pendingColumns.clear();
        RainBlockWatcher.setTracking(false);
        this.wetReflectionRenderer.close();
        this.lastPlayerRippleTick = Integer.MIN_VALUE / 2;
        this.hasLastPlayerPosition = false;
        this.lastPlayerOnGround = false;
    }

    @EventTarget
    public void onUpdate(EventUpdate event) {
        if (!this.isEnabled() || mc.player == null || mc.world == null
                || !World.OVERWORLD.equals(mc.world.getDimensionKey())) {
            this.clearGroundState();
            return;
        }

        boolean film = this.getBooleanValueFromSettingName("Ground Film");
        boolean rainRipples = this.getBooleanValueFromSettingName("Rain Ripples");
        boolean playerWaves = this.getBooleanValueFromSettingName("Player Waves");
        if (!film && !rainRipples && !playerWaves) {
            this.clearGroundState();
            return;
        }

        ClientWorld world = mc.world;
        if (this.scannedWorld != null && this.scannedWorld != world
                || this.particleWorld != null && this.particleWorld != world) {
            this.clearGroundState();
        }
        this.drainBlockChanges();
        int tick = mc.player.ticksExisted;
        float rain = getRenderRainStrength(world, world.getRainStrength(1.0F));
        if (rain <= 0.01F) {
            this.pendingColumns.clear();
            this.lastPlayerX = mc.player.getPosX();
            this.lastPlayerZ = mc.player.getPosZ();
            this.lastPlayerOnGround = mc.player.onGround;
            this.hasLastPlayerPosition = true;
            return;
        }

        int range = RainGeometry.distance(this.getNumberValueBySettingName("Distance"));
        BlockPos center = mc.player.getPosition();
        int moveThreshold = Math.max(2, Math.min(8, range / 4));
        boolean movedFar = this.scanCenter == null
                || Math.abs(center.getX() - this.scanCenter.getX()) >= moveThreshold
                || Math.abs(center.getZ() - this.scanCenter.getZ()) >= moveThreshold;
        boolean refresh = this.scannedWorld != world || this.scanCenter == null || range != this.scannedRange
                || Math.abs(center.getY() - this.scanCenter.getY()) >= 4
                || movedFar || this.scanQueue.isEmpty() && tick - this.lastScanTick >= RainGeometry.REFRESH_TICKS;
        if (refresh) {
            this.startGroundScan(world, center, range, tick);
        }
        this.processGroundScan(world, isRainSceneActive(world), MAX_GROUND_SCAN_COLUMNS_PER_TICK, tick);
        this.refreshPendingColumns(world, isRainSceneActive(world));

        this.ripples.removeIf(ripple -> tick - ripple.startTick >= ripple.duration || tick < ripple.startTick);
        if (rainRipples && !this.groundSurfaces.isEmpty()
                && this.random.nextFloat() < Math.min(0.95F, rain * 0.72F)) {
            this.spawnRainRipple(tick, rain);
        }
        this.updatePlayerRipple(tick, rain, playerWaves);
    }

    private void clearGroundState() {
        this.scannedWorld = null;
        this.scanCenter = null;
        this.scanQueue.clear();
        this.groundSurfaces.clear();
        this.groundScanTicks.clear();
        this.groundHeights.clear();
        this.groundRows.clear();
        this.dirtyRows.clear();
        this.pendingColumns.clear();
        RainBlockWatcher.clear();
        this.particleHeights.clear();
        this.particleWorld = null;
        this.ripples.clear();
        this.hasLastPlayerPosition = false;
        this.lastPlayerOnGround = false;
        this.lastPlayerRippleTick = Integer.MIN_VALUE / 2;
    }

    @EventTarget
    @HigherPriority
    public void onRenderClientRain(EventRender3D event) {
        if (!this.isEnabled() || !this.getBooleanValueFromSettingName("Client Rain")
                || mc.player == null || mc.world == null || !World.OVERWORLD.equals(mc.world.getDimensionKey())) {
            return;
        }
        float rain = getRenderRainStrength(mc.world, mc.world.getRainStrength(mc.getRenderPartialTicks()));
        if (rain <= 0.01F) {
            return;
        }

        Vector3d camera = mc.gameRenderer.getActiveRenderInfo().getPos();
        double time = mc.player.ticksExisted + mc.getRenderPartialTicks();
        double distance = RainGeometry.distance(this.getNumberValueBySettingName("Distance"));
        boolean depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT
                | GL11.GL_LIGHTING_BIT | GL11.GL_LINE_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        try {
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthMask(false);
            float density = this.getNumberValueBySettingName("Particle Intensity");
            float speed = Math.max(0.25F, Math.min(2.5F, this.getNumberValueBySettingName("Particle Speed")));
            float glow = Math.max(0.0F, Math.min(1.5F, this.getNumberValueBySettingName("Glow")));
            int activeDrops = Math.max(0, Math.min(this.clientRain.length,
                    Math.round(this.clientRain.length * Math.max(0.0F, Math.min(1.0F, density)))));
            if (activeDrops == 0) {
                return;
            }
            this.prepareClientRain(camera, time, distance, rain, activeDrops, speed);
            int argb = this.rainColor.getCurrentValue();
            float red = ((argb >> 16) & 255) / 255.0F;
            float green = ((argb >> 8) & 255) / 255.0F;
            float blue = (argb & 255) / 255.0F;

            GL11.glEnable(GL11.GL_LINE_SMOOTH);
            if (glow > 0.001F) {
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                GL11.glLineWidth(3.0F);
                this.drawClientRainBatch(camera, time, distance, rain, activeDrops, speed,
                        red, green, blue, glow * 0.20F);
            }
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glLineWidth(1.1F);
            this.drawClientRainBatch(camera, time, distance, rain, activeDrops, speed,
                    red, green, blue, 0.48F);
        } finally {
            GL11.glPopAttrib();
            com.mojang.blaze3d.systems.RenderSystem.depthMask(depthMask);
        }
    }

    private void prepareClientRain(Vector3d camera, double time, double distance, float rain, int count, float speed) {
        float partialTicks = mc.getRenderPartialTicks();
        double playerX = mc.player.lastTickPosX + (mc.player.getPosX() - mc.player.lastTickPosX) * partialTicks;
        double playerY = mc.player.lastTickPosY + (mc.player.getPosY() - mc.player.lastTickPosY) * partialTicks;
        double playerZ = mc.player.lastTickPosZ + (mc.player.getPosZ() - mc.player.lastTickPosZ) * partialTicks;
        if (this.particleWorld != mc.world || this.particleHeightTick != mc.player.ticksExisted) {
            this.particleHeights.clear();
            this.particleWorld = mc.world;
            this.particleHeightTick = mc.player.ticksExisted;
        }
        double inverseFadeDistance = 1.0D / (distance * distance * 1.35D);
        for (int i = 0; i < count; i++) {
            ClientRainDrop drop = this.clientRain[i];
            double offsetX = drop.x * distance, offsetZ = drop.z * distance;
            double x = playerX + offsetX, z = playerZ + offsetZ;
            double y = playerY + 10.0D - (time * drop.speed * speed + drop.phase) % 18.0D;
            int cellX = (int) Math.floor(x), cellZ = (int) Math.floor(z);
            int height = this.particleHeights.computeIfAbsent(columnKey(cellX, cellZ),
                    key -> rainHeight(mc.world, cellX, cellZ));
            int endX = (int) Math.floor(x + drop.drift), endZ = (int) Math.floor(z + drop.drift);
            if (endX != cellX || endZ != cellZ) {
                height = Math.max(height, this.particleHeights.computeIfAbsent(columnKey(endX, endZ),
                        key -> rainHeight(mc.world, endX, endZ)));
            }
            drop.visibleLength = RainGeometry.visibleStreak(y, drop.length, height);
            drop.renderX = x - camera.x;
            drop.renderY = y - camera.y;
            drop.renderZ = z - camera.z;
            drop.alpha = (float) (rain * Math.max(0.0D, 1.0D
                    - (offsetX * offsetX + offsetZ * offsetZ) * inverseFadeDistance));
        }
    }

    private void drawClientRainBatch(Vector3d camera, double time, double distance, float rain, int count,
                                     float speed, float red, float green, float blue, float alphaScale) {
        GL11.glBegin(GL11.GL_LINES);
        for (int i = 0; i < count; i++) {
            ClientRainDrop drop = this.clientRain[i];
            if (drop.visibleLength <= 0.001D) continue;
            float alpha = drop.alpha * alphaScale;
            GL11.glColor4f(red, green, blue, alpha);
            GL11.glVertex3d(drop.renderX, drop.renderY, drop.renderZ);
            GL11.glColor4f(red, green, blue, alpha * 0.18F);
            GL11.glVertex3d(drop.renderX + drop.drift * drop.visibleLength,
                    drop.renderY - drop.length * drop.visibleLength,
                    drop.renderZ + drop.drift * drop.visibleLength);
        }
        GL11.glEnd();
    }

    @EventTarget
    @HighestPriority
    public void onRenderGround(EventRender3D event) {
        if (!this.isEnabled() || mc.player == null || mc.world == null) {
            return;
        }
        // Block edits are applied here, after the world has drawn and before the wet pass captures
        // its snapshot: a placed block is covered (or revealed) by the film in the same frame.
        this.drainBlockChanges();
        if (this.scannedWorld == mc.world) {
            this.refreshPendingColumns(mc.world, isRainSceneActive(mc.world));
        }
        if (this.scannedWorld != mc.world) {
            return;
        }

        boolean film = this.getBooleanValueFromSettingName("Ground Film");
        boolean rainRipples = this.getBooleanValueFromSettingName("Rain Ripples");
        boolean playerWaves = this.getBooleanValueFromSettingName("Player Waves");
        boolean renderRipples = rainRipples || playerWaves;
        if ((!film || this.groundSurfaces.isEmpty()) && (!renderRipples || this.ripples.isEmpty())) {
            return;
        }

        float rain = getRenderRainStrength(mc.world, mc.world.getRainStrength(mc.getRenderPartialTicks()));
        if (rain <= 0.01F) {
            return;
        }

        Vector3d camera = mc.gameRenderer.getActiveRenderInfo().getPos();
        float range = RainGeometry.distance(this.getNumberValueBySettingName("Distance"));
        float opacity = this.getNumberValueBySettingName("Ground Opacity");
        float coverage = Math.max(0.0F, Math.min(1.0F, this.getNumberValueBySettingName("Puddle Coverage")));
        int tick = mc.player.ticksExisted;
        float partialTicks = mc.getRenderPartialTicks();
        boolean depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT
                | GL11.GL_LIGHTING_BIT | GL11.GL_LINE_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_POLYGON_BIT);
        try {
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glEnable(GL11.GL_DEPTH_TEST);
            GL11.glDepthFunc(GL11.GL_LEQUAL);
            GL11.glDepthMask(false);
            GL11.glEnable(GL11.GL_LINE_SMOOTH);
            GL11.glShadeModel(GL11.GL_SMOOTH);

            if (film && coverage > 0.0F && opacity > 0.0F) {
                boolean reflected = this.wetReflectionRenderer.begin(opacity * rain,
                        (tick + partialTicks) * 0.035F, camera.x, camera.z, coverage);
                if (reflected) {
                    try {
                        for (List<GroundSurface> row : this.groundRows.values()) {
                            for (GroundSurface surface : row) {
                                if (!RainGeometry.intersectsRange(surface.x0, surface.z0, surface.x1, surface.z1,
                                        camera.x, camera.z, range)) continue;
                                this.reflectionVertex(surface.x0, surface.y, surface.z0, surface.a00, camera, range);
                                this.reflectionVertex(surface.x0, surface.y, surface.z1, surface.a01, camera, range);
                                this.reflectionVertex(surface.x1, surface.y, surface.z1, surface.a11, camera, range);
                                this.reflectionVertex(surface.x1, surface.y, surface.z0, surface.a10, camera, range);
                            }
                        }
                    } finally {
                        this.wetReflectionRenderer.end();
                    }
                } else {
                    GL11.glBegin(GL11.GL_QUADS);
                    for (List<GroundSurface> row : this.groundRows.values()) {
                        for (GroundSurface surface : row) {
                            if (!RainGeometry.intersectsRange(surface.x0, surface.z0, surface.x1, surface.z1,
                                    camera.x, camera.z, range)) continue;
                            this.drawWetSurface(surface, camera, rain, opacity * coverage, range);
                        }
                    }
                    GL11.glEnd();
                }
            }

            if (renderRipples) {
                for (GroundRipple ripple : this.ripples) {
                    this.drawGroundRipple(ripple, camera, tick, partialTicks, rain);
                }
            }
        } finally {
            GL11.glPopAttrib();
            com.mojang.blaze3d.systems.RenderSystem.depthMask(depthMask);
        }
    }

    @EventTarget
    public void onRenderHud(EventRender2DOffset event) {
        if (!this.isEnabled() || mc.player == null || mc.world == null
                || !this.getBooleanValueFromSettingName("HUD Wetness")) {
            this.lastFrameNanos = System.nanoTime();
            return;
        }

        long now = System.nanoTime();
        float delta = this.lastFrameNanos == 0L ? 0.0F
                : Math.min(0.05F, Math.max(0.0F, (now - this.lastFrameNanos) / 1_000_000_000.0F));
        this.lastFrameNanos = now;

        float rain = isPlayerExposedToRain(mc.world)
                ? getRenderRainStrength(mc.world, mc.world.getRainStrength(1.0F)) : 0.0F;
        float target = Math.max(0.0F, Math.min(1.0F, rain));
        float blend = 1.0F - (float) Math.exp(-delta * 2.8F);
        this.wetness += (target - this.wetness) * blend;
        if (this.wetness < 0.008F) {
            this.wetness = 0.0F;
        }
    }

    private void reflectionVertex(double x, double y, double z, float exposure, Vector3d camera, float range) {
        this.wetReflectionRenderer.vertex(x - camera.x, y - camera.y, z - camera.z,
                exposure * RainGeometry.distanceFade(x, z, camera.x, camera.z, range));
    }

    private void startGroundScan(ClientWorld world, BlockPos center, int range, int tick) {
        if (this.scannedWorld != world) this.clearGroundState();
        this.scannedWorld = world;
        this.scanCenter = center.toImmutable();
        this.scannedRange = range;
        this.lastScanTick = tick;
        int keepRange = range + 8;
        this.groundSurfaces.keySet().removeIf((long key) -> {
            int x = (int) (key >> 32), z = (int) key;
            boolean remove = Math.abs(x - center.getX()) > keepRange || Math.abs(z - center.getZ()) > keepRange;
            if (remove) this.dirtyRows.add(z);
            return remove;
        });
        this.groundScanTicks.keySet().removeIf((long key) -> Math.abs((int) (key >> 32) - center.getX()) > keepRange
                || Math.abs((int) key - center.getZ()) > keepRange);
        this.scanQueue.clear();
        ArrayDeque<BlockPos> refresh = new ArrayDeque<>();
        int radius = range + 1; // Include the sheltered half of the feathered edge.
        for (int ring = 0; ring <= radius; ring++) {
            for (int dz = -ring; dz <= ring; dz++) {
                for (int dx = -ring; dx <= ring; dx += (Math.abs(dz) == ring || ring == 0) ? 1 : ring * 2) {
                    if (dx * dx + dz * dz > radius * radius) continue;
                    int x = center.getX() + dx, z = center.getZ() + dz;
                    long key = columnKey(x, z);
                    int previous = this.groundScanTicks.get(key);
                    if (!this.groundScanTicks.containsKey(key)) {
                        this.scanQueue.addLast(new BlockPos(x, center.getY(), z));
                    } else if (tick < previous || tick - previous >= RainGeometry.REFRESH_TICKS) {
                        refresh.addLast(new BlockPos(x, center.getY(), z));
                    }
                }
            }
        }
        this.scanQueue.addAll(refresh);
    }

    private void processGroundScan(ClientWorld world, boolean forcedRain, int maxColumns, int tick) {
        this.groundHeights.clear();
        int processed = 0;
        while (processed < maxColumns && !this.scanQueue.isEmpty()) {
            BlockPos column = this.scanQueue.removeFirst();
            int x = column.getX(), z = column.getZ();
            List<GroundSurface> surfaces = this.scanGroundColumn(world, x, z, forcedRain);
            long key = columnKey(x, z);
            List<GroundSurface> old = surfaces.isEmpty() ? this.groundSurfaces.remove(key)
                    : this.groundSurfaces.put(key, surfaces);
            if (old != null || !surfaces.isEmpty()) this.dirtyRows.add(z);
            this.groundScanTicks.put(key, tick);
            processed++;
        }
        this.rebuildDirtyRows();
    }

    /**
     * Moves watcher output into the per-frame column set and drops every height cache derived from
     * the old blocks. Called once per tick and once per render frame; both are cheap when idle.
     */
    private void drainBlockChanges() {
        long[] changed = RainBlockWatcher.drain();
        if (changed.length == 0) {
            return;
        }
        for (long key : changed) {
            this.pendingColumns.add(key);
        }
        this.groundHeights.clear();
        this.particleHeights.clear();
        this.particleHeightTick = Integer.MIN_VALUE;
    }

    /**
     * Re-scans edited columns without a time budget or queue position, inside the frame that draws
     * the film. Block edits therefore never wait for a tick, the refresh interval or the
     * incremental sweep, and the merged ground rows are rebuilt before any vertex is emitted.
     */
    private void refreshPendingColumns(ClientWorld world, boolean forcedRain) {
        if (this.pendingColumns.isEmpty() || this.scannedWorld != world
                || this.scanCenter == null || this.scannedRange < 0) {
            return;
        }
        int keepRange = this.scannedRange + 8;
        int centerX = this.scanCenter.getX();
        int centerZ = this.scanCenter.getZ();
        int tick = mc.player == null ? this.lastScanTick : mc.player.ticksExisted;
        int processed = 0;
        LongIterator iterator = this.pendingColumns.iterator();
        while (iterator.hasNext() && processed < MAX_INSTANT_COLUMNS_PER_PASS) {
            long key = iterator.nextLong();
            int x = (int) (key >> 32);
            int z = (int) key;
            if (Math.abs(x - centerX) > keepRange || Math.abs(z - centerZ) > keepRange) {
                iterator.remove();
                continue;
            }
            List<GroundSurface> surfaces = this.scanGroundColumn(world, x, z, forcedRain);
            List<GroundSurface> previous = surfaces.isEmpty()
                    ? this.groundSurfaces.remove(key)
                    : this.groundSurfaces.put(key, surfaces);
            if (previous != null || !surfaces.isEmpty()) {
                this.dirtyRows.add(z);
            }
            this.groundScanTicks.put(key, tick);
            iterator.remove();
            processed++;
        }
        if (processed > 0) {
            this.rebuildDirtyRows();
        }
    }

    private static int rainHeight(ClientWorld world, int x, int z) {
        return world.chunkExists(x >> 4, z >> 4)
                ? world.getHeight(Heightmap.Type.MOTION_BLOCKING, x, z) : Integer.MAX_VALUE;
    }

    private int groundHeight(ClientWorld world, int x, int z) {
        return this.groundHeights.computeIfAbsent(columnKey(x, z), key -> rainHeight(world, x, z));
    }

    private float surfaceExposure(ClientWorld world, double x, double z, int ceiling) {
        int x0 = (int) Math.floor(x - 0.5D), z0 = (int) Math.floor(z - 0.5D);
        return RainGeometry.exposure(x - 0.5D - x0, z - 0.5D - z0, ceiling,
                this.groundHeight(world, x0, z0), this.groundHeight(world, x0 + 1, z0),
                this.groundHeight(world, x0, z0 + 1), this.groundHeight(world, x0 + 1, z0 + 1));
    }

    private List<GroundSurface> scanGroundColumn(ClientWorld world, int x, int z, boolean forcedRain) {
        if (!world.chunkExists(x >> 4, z >> 4)) return List.of();
        int top = this.groundHeight(world, x, z);
        int minY = com.mentalfrostbyte.jello.util.game.world.WorldHeightHelper.getMinY();
        if (top <= minY || top == Integer.MAX_VALUE) return List.of();
        BlockPos pos = new BlockPos(x, top - 1, z);
        if (!forcedRain) {
            net.minecraft.world.biome.Biome biome = world.getBiome(pos);
            if (biome.getPrecipitation() != net.minecraft.world.biome.Biome.RainType.RAIN
                    || biome.getTemperature(pos) < 0.15F) return List.of();
        }
        List<GroundSurface> surfaces = new ArrayList<>(2);
        this.addGroundSurfaces(world, pos, surfaces);
        // Only a one-column fringe under an eave: never scan entire buildings/caves downwards.
        int fringeTop = top;
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) {
                if (dx != 0 || dz != 0) fringeTop = Math.min(fringeTop, this.groundHeight(world, x + dx, z + dz));
            }
        }
        if (fringeTop > minY && fringeTop < top - 1) {
            this.addGroundSurfaces(world, new BlockPos(x, fringeTop - 1, z), surfaces);
        }
        return surfaces;
    }

    private void addGroundSurfaces(ClientWorld world, BlockPos pos, List<GroundSurface> surfaces) {
        BlockState state = world.getBlockState(pos);
        if (state.isAir() || state.isIn(BlockTags.LEAVES) || !state.getFluidState().isEmpty()) return;
        if (state.hasOpaqueCollisionShape(world, pos)) {
            this.addGroundSurface(world, pos, 0, 1, 0, 1, 1, surfaces);
            return;
        }
        for (AxisAlignedBB box : state.getCollisionShape(world, pos).toBoundingBoxList()) {
            double area = (box.maxX - box.minX) * (box.maxZ - box.minZ);
            if (area >= 0.14D && box.maxY >= 0.25D && box.maxY <= 1.001D) {
                this.addGroundSurface(world, pos, box.minX, box.maxX, box.minZ, box.maxZ, box.maxY, surfaces);
                if (surfaces.size() >= 8) break;
            }
        }
    }

    private void addGroundSurface(ClientWorld world, BlockPos pos, double minX, double maxX,
                                   double minZ, double maxZ, double height, List<GroundSurface> surfaces) {
        double x0 = pos.getX() + minX, x1 = pos.getX() + maxX;
        double z0 = pos.getZ() + minZ, z1 = pos.getZ() + maxZ;
        int ceiling = pos.getY() + 1;
        float a00 = this.surfaceExposure(world, x0, z0, ceiling);
        float a01 = this.surfaceExposure(world, x0, z1, ceiling);
        float a11 = this.surfaceExposure(world, x1, z1, ceiling);
        float a10 = this.surfaceExposure(world, x1, z0, ceiling);
        if (a00 + a01 + a11 + a10 > 0.001F) surfaces.add(new GroundSurface(x0, pos.getY() + height + 0.004D,
                z0, x1, z1, a00, a01, a11, a10));
    }

    private void rebuildDirtyRows() {
        for (int z : this.dirtyRows) {
            List<GroundSurface> row = new ArrayList<>();
            GroundSurface pending = null;
            int radius = this.scannedRange + 8;
            for (int x = this.scanCenter.getX() - radius; x <= this.scanCenter.getX() + radius; x++) {
                List<GroundSurface> column = this.groundSurfaces.get(columnKey(x, z));
                if (column == null) continue;
                for (GroundSurface surface : column) {
                    if (pending != null && pending.canMerge(surface)) pending = pending.merge(surface);
                    else {
                        if (pending != null) row.add(pending);
                        pending = surface;
                    }
                }
            }
            if (pending != null) row.add(pending);
            if (row.isEmpty()) this.groundRows.remove(z);
            else this.groundRows.put(z, row);
        }
        this.dirtyRows.clear();
    }

    private static long columnKey(int x, int z) {
        return ((long) x << 32) ^ (z & 0xFFFFFFFFL);
    }

    private void spawnRainRipple(int tick, float rainStrength) {
        GroundSurface surface = null;
        BlockPos center = mc.player.getPosition();
        int range = RainGeometry.distance(this.getNumberValueBySettingName("Distance"));
        for (int attempt = 0; attempt < 8 && surface == null; attempt++) {
            int dx = this.random.nextInt(range * 2 + 1) - range;
            int dz = this.random.nextInt(range * 2 + 1) - range;
            if (dx * dx + dz * dz > range * range) {
                continue;
            }
            List<GroundSurface> column = this.groundSurfaces.get(columnKey(center.getX() + dx, center.getZ() + dz));
            if (column != null && !column.isEmpty()) {
                surface = column.get(this.random.nextInt(column.size()));
            }
        }
        if (surface == null) {
            return;
        }
        double x = surface.x0 + this.random.nextDouble() * (surface.x1 - surface.x0);
        double z = surface.z0 + this.random.nextDouble() * (surface.z1 - surface.z0);
        if (this.ripples.size() >= MAX_RIPPLES) {
            this.ripples.remove(0);
        }
        this.ripples.add(new GroundRipple(x, surface.y, z, tick,
                28 + this.random.nextInt(21), 0.22F + this.random.nextFloat() * 0.48F,
                Math.min(1.0F, rainStrength) * (0.42F + this.random.nextFloat() * 0.45F),
                this.random.nextInt(10_000)));
    }

    private void updatePlayerRipple(int tick, float rain, boolean enabled) {
        double x = mc.player.getPosX();
        double z = mc.player.getPosZ();
        double y = mc.player.getPosY();
        boolean grounded = mc.player.onGround;
        double dx = this.hasLastPlayerPosition ? x - this.lastPlayerX : 0.0D;
        double dz = this.hasLastPlayerPosition ? z - this.lastPlayerZ : 0.0D;
        boolean landed = this.hasLastPlayerPosition && grounded && !this.lastPlayerOnGround;
        boolean walking = grounded && dx * dx + dz * dz > 0.0064D;

        if (enabled && rain > 0.03F && grounded && (landed || walking)
                && tick - this.lastPlayerRippleTick >= (landed ? 8 : 10)) {
            GroundSurface surface = this.findSurfaceAt(x, y, z);
            if (surface != null) {
                if (this.ripples.size() >= MAX_RIPPLES) {
                    this.ripples.remove(0);
                }
                float strength = rain * (landed ? 0.95F : 0.58F);
                this.ripples.add(new GroundRipple(x, surface.y, z, tick,
                        landed ? 42 : 34, landed ? 0.82F : 0.55F, strength,
                        this.random.nextInt(10_000)));
                this.lastPlayerRippleTick = tick;
            }
        }

        this.lastPlayerX = x;
        this.lastPlayerZ = z;
        this.lastPlayerOnGround = grounded;
        this.hasLastPlayerPosition = true;
    }

    private GroundSurface findSurfaceAt(double x, double y, double z) {
        GroundSurface best = null;
        double bestVerticalGap = 0.9D;
        int cellX = (int) Math.floor(x);
        int cellZ = (int) Math.floor(z);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                List<GroundSurface> column = this.groundSurfaces.get(columnKey(cellX + dx, cellZ + dz));
                if (column == null) continue;
                for (GroundSurface surface : column) {
                    if (x < surface.x0 - 0.08D || x > surface.x1 + 0.08D
                            || z < surface.z0 - 0.08D || z > surface.z1 + 0.08D) {
                        continue;
                    }
                    double gap = Math.abs(surface.y - y);
                    if (gap < bestVerticalGap) {
                        bestVerticalGap = gap;
                        best = surface;
                    }
                }
            }
        }
        return best;
    }

    private void drawWetSurface(GroundSurface surface, Vector3d camera, float rain, float opacity, float range) {
        float alpha = opacity * rain * 0.06F;
        this.filmVertex(surface.x0, surface.y, surface.z0, surface.a00 * alpha, camera, range);
        this.filmVertex(surface.x0, surface.y, surface.z1, surface.a01 * alpha, camera, range);
        this.filmVertex(surface.x1, surface.y, surface.z1, surface.a11 * alpha, camera, range);
        this.filmVertex(surface.x1, surface.y, surface.z0, surface.a10 * alpha, camera, range);
    }

    private void filmVertex(double x, double y, double z, float alpha, Vector3d camera, float range) {
        GL11.glColor4f(0.43F, 0.56F, 0.64F, alpha * RainGeometry.distanceFade(x, z, camera.x, camera.z, range));
        GL11.glVertex3d(x - camera.x, y - camera.y, z - camera.z);
    }

    private void drawGroundRipple(GroundRipple ripple, Vector3d camera, int tick, float partialTicks, float rain) {
        float progress = (tick - ripple.startTick + partialTicks) / ripple.duration;
        if (progress <= 0.0F || progress >= 1.0F) {
            return;
        }

        float radius = ripple.radius * (0.12F + 0.88F * progress);
        float fade = (1.0F - progress) * (1.0F - progress);
        float alpha = ripple.strength * rain * fade * 0.34F;
        float x = (float) (ripple.x - camera.x);
        float y = (float) (ripple.y - camera.y + 0.009D);
        float z = (float) (ripple.z - camera.z);
        float wobble = 0.025F * (float) Math.sin(progress * 8.0F + ripple.seed);

        GL11.glLineWidth(1.15F);
        this.drawRippleRing(x, y, z, radius, alpha, ripple.seed, wobble);
        if (progress > 0.12F) {
            this.drawRippleRing(x, y + 0.0004F, z, radius * 0.68F, alpha * 0.58F,
                    ripple.seed + 7, -wobble * 0.7F);
        }
    }

    private void drawRippleRing(float x, float y, float z, float radius, float alpha, int seed, float wobble) {
        GL11.glBegin(GL11.GL_LINE_STRIP);
        for (int i = 0; i <= 36; i++) {
            float angle = TWO_PI * i / 36.0F;
            float uneven = 1.0F + wobble * (float) Math.sin(angle * 5.0F + seed);
            float glint = 0.65F + 0.35F * (float) Math.sin(angle * 2.0F + seed * 0.01F);
            GL11.glColor4f(0.67F + glint * 0.22F, 0.83F + glint * 0.15F, 0.96F, alpha * (0.45F + glint * 0.55F));
            GL11.glVertex3f(x + (float) Math.cos(angle) * radius * uneven, y,
                    z + (float) Math.sin(angle) * radius * uneven);
        }
        GL11.glEnd();
    }


    private record GroundSurface(double x0, double y, double z0, double x1, double z1,
                                 float a00, float a01, float a11, float a10) {
        private boolean fullyExposed() { return a00 == 1 && a01 == 1 && a11 == 1 && a10 == 1; }
        private boolean canMerge(GroundSurface next) {
            return fullyExposed() && next.fullyExposed() && y == next.y && z0 == next.z0 && z1 == next.z1
                    && x1 == next.x0 && next.x1 - x0 <= RainGeometry.MAX_STRIP_LENGTH;
        }
        private GroundSurface merge(GroundSurface next) {
            return new GroundSurface(x0, y, z0, next.x1, z1, a00, a01, next.a11, next.a10);
        }
    }

    private record GroundRipple(double x, double y, double z, int startTick, int duration, float radius,
                                float strength, int seed) {
    }

    private static final class ClientRainDrop {
        private final float phase;
        private final float x;
        private final float z;
        private final float speed;
        private final float length;
        private final float drift;
        private double renderX, renderY, renderZ, visibleLength;
        private float alpha;

        private ClientRainDrop(float phase, float x, float z, float speed, float length) {
            this.phase = phase;
            this.x = x;
            this.z = z;
            this.speed = speed;
            this.length = length;
            this.drift = (float) Math.sin(phase) * 0.035F;
        }
    }

}
