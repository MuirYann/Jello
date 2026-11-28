package com.mentalfrostbyte.jello.gui.impl.jello.ingame.panels;

import com.mentalfrostbyte.jello.gui.base.elements.Element;
import com.mentalfrostbyte.jello.gui.base.animations.Animation;
import com.mentalfrostbyte.jello.gui.base.elements.impl.button.types.TextButton;
import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.gui.impl.jello.buttons.TextField;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.options.Waypoint2;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.impl.gui.jello.ToGo;
import com.mentalfrostbyte.jello.module.impl.player.AutoWalk;
import com.mentalfrostbyte.jello.module.impl.render.Breadcrumbs;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.client.render.theme.ColorHelper;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import com.mentalfrostbyte.jello.util.game.world.pathing.ToGoLog;
import com.mentalfrostbyte.jello.util.game.world.pathing.ToGoPath;
import com.mentalfrostbyte.jello.util.game.world.pathing.ToGoPathfinder;
import com.mentalfrostbyte.jello.util.game.world.pathing.ToGoNetherPathfinder;
import com.mentalfrostbyte.Client;
import net.minecraft.client.Minecraft;
import net.minecraft.util.math.BlockPos;
import org.lwjgl.opengl.GL11;
import org.newdawn.slick.TrueTypeFont;

public class ToGoPanel extends Element {
    private static final String[] DIMENSION_NAMES = {"Overworld", "Nether", "End"};
    private static final String[] TRAVEL_NAMES = {"Walk", "Elytra"};
    private static final int MODE_WALK = 0;
    private static final int MODE_ELYTRA = 1;

    private final MapPanel mapPanel;
    private final Animation field36382 = new Animation(260, 260, Animation.Direction.FORWARDS);
    private final ToGoTab[] tabs = new ToGoTab[3];
    private final TextField[] coordinateFields = new TextField[3];
    private final String[] savedCoordinates = new String[3];
    private TextButton logButton;
    private ToGoTravelButton travelButton;
    private ToGoModeMenu modeMenu;
    private boolean bridgeEnabled;
    private boolean blockFlyEnabled;
    private boolean autoMineEnabled = true;
    private int cancelKey = 2;
    private int noBlocksAttempts;
    private int detourAttempts;
    private Waypoint2 selectedWaypoint;
    private java.util.function.Consumer<Waypoint2> waypointEditHandler;

    private int dimension;
    private int travelMode;
    private String status = "Choose a waypoint or enter coordinates";
    private String targetName;
    private ToGoPath route = ToGoPath.empty();
    private String routePlanner = "A*";

    public int targetX;
    public int targetY = 64;
    public int targetZ;
    public boolean hasTarget;

    public ToGoPanel(CustomGuiScreen parent, String id, int x, int y, int width, int height, MapPanel mapPanel) {
        super(parent, id, x, y, width, height, false);
        this.mapPanel = mapPanel;
        this.savedCoordinates[0] = this.playerCoordinates();
        this.savedCoordinates[1] = "";
        this.savedCoordinates[2] = "";

        int innerX = 18;
        int innerWidth = Math.max(220, width - innerX * 2);
        int tabWidth = (innerWidth - 12) / 3;
        for (int i = 0; i < 3; i++) {
            this.addToList(this.tabs[i] = new ToGoTab(
                    this,
                    "dimension" + i,
                    innerX + i * (tabWidth + 6),
                    118,
                    tabWidth,
                    32,
                    DIMENSION_NAMES[i],
                    i
            ));
        }

        int fieldWidth = (innerWidth - 12) / 3;
        for (int i = 0; i < 3; i++) {
            TextField field = new TextField(
                    this,
                    "coord" + i,
                    innerX + i * (fieldWidth + 6),
                    186,
                    fieldWidth,
                    32,
                    TextField.field20741,
                    "",
                    i == 0 ? "X" : i == 1 ? "Y" : "Z",
                    ResourceRegistry.JelloLightFont18
            );
            field.setRoundedThingy(false);
            this.addToList(field);
            this.coordinateFields[i] = field;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.world != null && mc.world.getDimensionKey() == net.minecraft.world.World.THE_NETHER) {
            this.dimension = 1;
        } else if (mc.world != null && mc.world.getDimensionKey() == net.minecraft.world.World.THE_END) {
            this.dimension = 2;
        }
        ToGoNetherPathfinder.reset();
        this.savedCoordinates[this.dimension] = this.playerCoordinates();
        this.applyCoordinates(this.savedCoordinates[this.dimension]);

        TextButton capture = new TextButton(
                this, "capture", innerX, 306, innerWidth / 2 - 3, 28,
                ColorHelper.field27961, "Capture", ResourceRegistry.JelloLightFont18
        );
        capture.onClick((screen, button) -> this.capturePlayerPosition());
        this.addToList(capture);

        TextButton setTarget = new TextButton(
                this, "setTarget", innerX + innerWidth / 2 + 3, 306, innerWidth / 2 - 3, 28,
                ColorHelper.field27961, "Set target", ResourceRegistry.JelloLightFont18
        );
        setTarget.onClick((screen, button) -> this.setTargetFromFields());
        this.addToList(setTarget);

        TextButton walk = new TextButton(
                this, "walk", innerX, 340, innerWidth, 28,
                ColorHelper.field27961, "Walk to target", ResourceRegistry.JelloLightFont18
        );
        walk.onClick((screen, button) -> this.startWalking());
        this.addToList(walk);

        int halfWidth = (innerWidth - 6) / 2;
        TextButton addToGo = new TextButton(
                this, "addToGo", innerX, 374, halfWidth, 28,
                ColorHelper.field27961, "Add waypoint", ResourceRegistry.JelloLightFont18
        );
        addToGo.onClick((screen, button) -> this.addTargetAsWaypoint());
        this.addToList(addToGo);

        TextButton clear = new TextButton(
                this, "clear", innerX + halfWidth + 6, 374, halfWidth, 28,
                ColorHelper.field27961, "Stop / Clear", ResourceRegistry.JelloLightFont18
        );
        clear.onClick((screen, button) -> this.clearTarget());
        this.addToList(clear);

        int logY = height - 56;
        if (height >= 560) {
            this.logButton = new TextButton(
                    this, "logs", innerX, logY, innerWidth, 26,
                    ColorHelper.field27961, "Logs: ON", ResourceRegistry.JelloLightFont18
            );
            this.logButton.onClick((screen, button) -> {
                ToGoLog.toggle();
                this.logButton.setText("Logs: " + (ToGoLog.isEnabled() ? "ON" : "OFF"));
            });
            this.addToList(this.logButton);
        }

        this.syncSettings();
        AutoWalk.setNoBlocksHandler(this::rerouteNoBlocks);
        AutoWalk.setDetourHandler(this::rerouteAroundObstacle);

        this.tabs[this.dimension].setSelected(true);
    }

    private ToGo toGoModule() {
        Module module = Client.getInstance().moduleManager.getModuleByClass(ToGo.class);
        return module instanceof ToGo ? (ToGo) module : null;
    }

    private void syncSettings() {
        ToGo config = this.toGoModule();
        if (config == null) {
            AutoWalk.setCancelKey(this.cancelKey);
            AutoWalk.setAutoMine(this.autoMineEnabled);
            return;
        }
        this.travelMode = config.getTravelMode() == AutoWalk.Mode.ELYTRA ? MODE_ELYTRA : MODE_WALK;
        this.bridgeEnabled = config.isWalkBridgeEnabled();
        this.blockFlyEnabled = config.isWalkBlockFlyEnabled();
        this.autoMineEnabled = config.isAutoMineEnabled();
        this.cancelKey = config.getCancelKeyCode();
        AutoWalk.setCancelKey(this.cancelKey);
        AutoWalk.setAutoMine(this.autoMineEnabled);
        AutoWalk.setElytraMode(config.isLegitElytra(), config.isElytraSilent());
    }

    public void setWaypointEditHandler(java.util.function.Consumer<Waypoint2> handler) {
        this.waypointEditHandler = handler;
    }

    private void editSelectedWaypoint() {
        if (this.selectedWaypoint != null && this.waypointEditHandler != null) {
            this.waypointEditHandler.accept(this.selectedWaypoint);
        }
    }

    private void openModeMenu() {
        if (this.modeMenu != null) {
            this.modeMenu.refresh();
            this.modeMenu.setSelfVisible(!this.modeMenu.isVisible());
        }
    }

    private void selectMode(int index) {
        if (index < 0 || index >= TRAVEL_NAMES.length) {
            return;
        }

        AutoWalk.stopRoute();
        this.travelMode = index;
        this.travelButton.setText("Travel: " + TRAVEL_NAMES[index]);
        this.modeMenu.setSelfVisible(false);
        this.status = "Mode: " + TRAVEL_NAMES[index];
        ToGoLog.info("travel mode " + TRAVEL_NAMES[index]);
    }

    private void toggleBridge() {
        this.bridgeEnabled = !this.bridgeEnabled;
        if (this.bridgeEnabled) {
            this.blockFlyEnabled = false;
        }
        this.modeMenu.refresh();
        this.status = "Bridge: " + (this.bridgeEnabled ? "ON" : "OFF");
        ToGoLog.info("walk bridge " + (this.bridgeEnabled ? "ON" : "OFF"));
    }

    private void toggleBlockFly() {
        this.blockFlyEnabled = !this.blockFlyEnabled;
        if (this.blockFlyEnabled) {
            this.bridgeEnabled = false;
        }
        this.modeMenu.refresh();
        this.status = "BlockFly: " + (this.blockFlyEnabled ? "ON" : "OFF");
        ToGoLog.info("walk BlockFly " + (this.blockFlyEnabled ? "ON" : "OFF"));
    }

    private void toggleAutoMine() {
        this.autoMineEnabled = !this.autoMineEnabled;
        AutoWalk.setAutoMine(this.autoMineEnabled);
        this.modeMenu.refresh();
        this.status = "Auto mine: " + (this.autoMineEnabled ? "ON" : "OFF");
        ToGoLog.info("auto mine " + (this.autoMineEnabled ? "ON" : "OFF"));
    }

    private void cycleCancelKey() {
        if (this.cancelKey == 2) {
            this.cancelKey = 3;
        } else if (this.cancelKey == 3) {
            this.cancelKey = 4;
        } else if (this.cancelKey == 4) {
            this.cancelKey = -1;
        } else {
            this.cancelKey = 2;
        }
        AutoWalk.setCancelKey(this.cancelKey);
        this.modeMenu.refresh();
        this.status = "Cancel key: " + cancelKeyName(this.cancelKey);
    }

    private static String cancelKeyName(int key) {
        if (key == 2) {
            return "Middle";
        }
        if (key == 3) {
            return "Mouse 4";
        }
        if (key == 4) {
            return "Mouse 5";
        }
        return "Off";
    }

    private String playerCoordinates() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return "";
        }
        return Math.round(mc.player.getPosX()) + " " + Math.round(mc.player.getPosY()) + " " + Math.round(mc.player.getPosZ());
    }

    public void selectDimension(int index) {
        if (index < 0 || index > 2 || index == this.dimension) {
            return;
        }

        this.savedCoordinates[this.dimension] = this.coordinatesFromFields();
        this.dimension = index;
        for (int i = 0; i < this.tabs.length; i++) {
            this.tabs[i].setSelected(i == index);
        }
        this.applyCoordinates(this.savedCoordinates[index]);
        this.targetName = null;
        this.status = DIMENSION_NAMES[index] + " coordinates";
    }

    public void setWaypoint(Waypoint2 waypoint) {
        if (waypoint == null) {
            return;
        }
        this.syncSettings();

        this.dimension = this.actualDimension();
        for (int i = 0; i < this.tabs.length; i++) {
            this.tabs[i].setSelected(i == this.dimension);
        }
        this.coordinateFields[0].setText(Integer.toString(waypoint.x));
        this.coordinateFields[1].setText(Integer.toString(Math.round(waypoint.field35893)));
        this.coordinateFields[2].setText(Integer.toString(waypoint.z));
        this.targetX = waypoint.x;
        this.targetY = Math.round(waypoint.field35893);
        this.targetZ = waypoint.z;
        this.targetName = waypoint.name;
        this.selectedWaypoint = new Waypoint2(
                waypoint.name, waypoint.x, Math.round(waypoint.field35893), waypoint.z, waypoint.color);
        this.hasTarget = true;
        this.status = "Waypoint selected: " + waypoint.name;
        this.mapPanel.field20614.method13077(waypoint.x, waypoint.z);
        this.mapPanel.field20614.method13084(this.selectedWaypoint);
        this.planRoute();
        ToGoLog.info("selected waypoint " + waypoint.name + " at "
                + waypoint.x + " " + Math.round(waypoint.field35893) + " " + waypoint.z);
    }

    /**
     * The map only adds waypoints.  Walking is exclusive to the Walk button,
     * so a right-click never starts AutoWalk by itself.
     */
    public void startWalking() {
        Minecraft mc = Minecraft.getInstance();
        this.syncSettings();
        if (mc.player == null) {
            this.status = "No player";
            return;
        }
        if (!this.hasTarget) {
            this.status = "Pick a waypoint, add one on the map, or set coordinates";
            ToGoLog.warn("walk requested without a target");
            return;
        }
        if (this.route.isEmpty()) {
            this.planRoute();
        }
        if (this.route.isEmpty()) {
            this.status = "No route to walk";
            ToGoLog.warn("walk requested without a route");
            return;
        }
        if (this.travelMode == MODE_ELYTRA) {
            AutoWalk.startRoute(this.route, AutoWalk.Mode.ELYTRA);
        } else if (this.blockFlyEnabled) {
            AutoWalk.startRoute(this.route, AutoWalk.Mode.BLOCKFLY);
        } else if (this.bridgeEnabled) {
            AutoWalk.startRoute(this.route, AutoWalk.Mode.BRIDGE);
        } else {
            AutoWalk.startRoute(this.route, AutoWalk.Mode.WALK);
        }
        AutoWalk.setAutoMine(this.autoMineEnabled);
        AutoWalk.setCancelKey(this.cancelKey);
        this.noBlocksAttempts = 0;
        this.detourAttempts = 0;
        Module module = Client.getInstance().moduleManager.getModuleByClass(Breadcrumbs.class);
        if (module instanceof Breadcrumbs) {
            ((Breadcrumbs) module).setToGoRoute(this.route);
            if (!module.isEnabled()) {
                module.setEnabled(true);
            }
        }

        this.status = "Walking: " + this.route.size() + " points";
        ToGoLog.info("walk start -> " + this.targetX + " " + this.targetY + " " + this.targetZ
                + " (" + this.route.size() + " points, " + TRAVEL_NAMES[this.travelMode] + ")");
        mc.displayGuiScreen(null);
    }

    private void rerouteAroundObstacle() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !this.hasTarget) {
            AutoWalk.stopRoute();
            return;
        }
        if (this.detourAttempts++ >= 3) {
            this.status = "Obstacle: staying on route, sidestepping";
            ToGoLog.warn("obstacle detour planner gave up " + this.detourAttempts + " times");
            return;
        }

        BlockPos goal = new BlockPos(this.targetX, this.targetY, this.targetZ);
        ToGoPath detour = ToGoPathfinder.planSolid(mc.player.getPosition(), goal);
        if (detour.isEmpty()) {
            detour = ToGoPathfinder.plan(mc.player.getPosition(), goal, false);
        }
        if (detour.isEmpty()) {
            this.status = "Obstacle: no detour, local sidestep";
            ToGoLog.warn("obstacle detour not found");
            return;
        }

        this.route = detour;
        ToGoPath navRoute = this.blockFlyEnabled
                ? ToGoPathfinder.plan(mc.player.getPosition(), goal, false)
                : detour;
        this.status = "Obstacle detour: " + navRoute.size() + " points";
        ToGoLog.info("obstacle detour " + navRoute.size() + " points");
        AutoWalk.startRoute(navRoute, this.blockFlyEnabled
                ? AutoWalk.Mode.BLOCKFLY
                : this.bridgeEnabled ? AutoWalk.Mode.BRIDGE : AutoWalk.Mode.WALK);
        this.detourAttempts = 0;
        Module module = Client.getInstance().moduleManager.getModuleByClass(Breadcrumbs.class);
        if (module instanceof Breadcrumbs) {
            ((Breadcrumbs) module).setToGoRoute(navRoute);
        }
    }

    private void rerouteNoBlocks() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !this.hasTarget) {
            AutoWalk.stopRoute();
            return;
        }
        if (this.noBlocksAttempts++ >= 2) {
            this.status = "No blocks and no supported detour";
            ToGoLog.warn("no blocks after " + this.noBlocksAttempts + " detours");
            AutoWalk.stopRoute();
            return;
        }

        ToGoPath detour = ToGoPathfinder.planSolid(
                mc.player.getPosition(), new BlockPos(this.targetX, this.targetY, this.targetZ));
        if (detour.isEmpty()) {
            this.status = "No supported detour";
            ToGoLog.warn("supported detour not found");
            AutoWalk.stopRoute();
            return;
        }

        this.route = detour;
        this.status = "Detour: " + detour.size() + " supported points";
        ToGoLog.info("rerouting on supported ground: " + detour.size() + " points");
        AutoWalk.startRoute(detour, AutoWalk.Mode.WALK);
        Module module = Client.getInstance().moduleManager.getModuleByClass(Breadcrumbs.class);
        if (module instanceof Breadcrumbs) {
            ((Breadcrumbs) module).setToGoRoute(detour);
        }
    }

    private int actualDimension() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.world != null && mc.world.getDimensionKey() == net.minecraft.world.World.THE_NETHER) {
            return 1;
        }
        if (mc.world != null && mc.world.getDimensionKey() == net.minecraft.world.World.THE_END) {
            return 2;
        }
        return 0;
    }

    private void planRoute() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.world == null) {
            this.route = ToGoPath.empty();
            return;
        }

        this.status = "Calculating path...";
        boolean nativeNether = this.travelMode == MODE_ELYTRA
                && this.dimension == 1
                && mc.world != null
                && mc.world.getDimensionKey() == net.minecraft.world.World.THE_NETHER
                && ToGoNetherPathfinder.isAvailable();
        this.routePlanner = nativeNether ? "nether native" : "A*";
        this.route = ToGoPathfinder.plan(mc.player.getPosition(),
                new BlockPos(this.targetX, this.targetY, this.targetZ),
                this.travelMode == MODE_ELYTRA);
        if (this.route.isEmpty()) {
            this.status = "No route found";
            ToGoLog.warn("no route " + this.targetX + " " + this.targetY + " " + this.targetZ);
        } else {
            this.status = "Path: " + this.route.size() + " points (" + this.routePlanner + ")"
                    + (this.route.isComplete() ? " complete" : " partial");
            ToGoLog.info("route " + this.route.size() + " points via " + this.routePlanner
                    + (this.route.isComplete() ? " complete" : " partial"));
        }
    }

    public ToGoPath getRoute() {
        return this.route;
    }

    private void capturePlayerPosition() {
        String coordinates = this.playerCoordinates();
        this.applyCoordinates(coordinates);
        this.savedCoordinates[this.dimension] = coordinates;
        this.status = "Captured " + DIMENSION_NAMES[this.dimension] + " position";
    }

    private void setTargetFromFields() {
        try {
            String rawX = this.coordinateFields[0].getText();
            String rawY = this.coordinateFields[1].getText();
            String rawZ = this.coordinateFields[2].getText();
            if (rawX == null || rawZ == null || rawX.trim().isEmpty() || rawZ.trim().isEmpty()) {
                this.status = "X and Z are required";
                return;
            }

            int x = Integer.parseInt(rawX.trim());
            int z = Integer.parseInt(rawZ.trim());
            int y = rawY == null || rawY.trim().isEmpty() ? 64 : Integer.parseInt(rawY.trim());
            this.targetX = x;
            this.targetY = y;
            this.targetZ = z;
            this.targetName = null;
            this.hasTarget = true;
            this.status = "Target set: " + x + " " + y + " " + z;
            this.savedCoordinates[this.dimension] = x + " " + y + " " + z;
            this.mapPanel.field20614.method13077(x, z);
            this.mapPanel.field20614.method13084(null);
            ToGoLog.info("manual target " + x + " " + y + " " + z);
            this.planRoute();
        } catch (NumberFormatException ignored) {
            this.status = "Coordinates must be whole numbers";
        }
    }

    private void clearTarget() {
        AutoWalk.stopRoute();
        Module module = Client.getInstance().moduleManager.getModuleByClass(Breadcrumbs.class);
        if (module instanceof Breadcrumbs) {
            ((Breadcrumbs) module).clearToGoRoute();
        }
        for (TextField field : this.coordinateFields) {
            field.setText("");
        }
        this.targetName = null;
        this.selectedWaypoint = null;
        this.hasTarget = false;
        this.mapPanel.field20614.method13084(null);
        this.route = ToGoPath.empty();
        this.noBlocksAttempts = 0;
        this.status = "Choose a waypoint, add one on the map, or enter coordinates";
        ToGoLog.info("target cleared");
    }

    private void addTargetAsWaypoint() {
        if (!this.hasTarget) {
            this.setTargetFromFields();
            if (!this.hasTarget) {
                return;
            }
        }

        Minecraft mc = Minecraft.getInstance();
        int actualDimension = 0;
        if (mc.world != null && mc.world.getDimensionKey() == net.minecraft.world.World.THE_NETHER) {
            actualDimension = 1;
        } else if (mc.world != null && mc.world.getDimensionKey() == net.minecraft.world.World.THE_END) {
            actualDimension = 2;
        }

        if (this.dimension != actualDimension) {
            this.status = "Open " + DIMENSION_NAMES[this.dimension] + " in-world to add";
            return;
        }

        for (Waypoint2 existing : Client.getInstance().waypointsManager.getWaypoints()) {
            if (existing.x == this.targetX && existing.z == this.targetZ) {
                this.targetName = existing.name;
                this.status = "Waypoint already exists: " + existing.name;
                return;
            }
        }

        String name = "ToGo " + this.targetX + " " + this.targetZ;
        Waypoint2 waypoint = new Waypoint2(name, this.targetX, this.targetY, this.targetZ, 0xFF5FA88F);
        Client.getInstance().waypointsManager.method29990(waypoint);
        this.targetName = name;
        this.selectedWaypoint = waypoint;
        this.status = "Added ToGo: " + name;
    }

    private String coordinatesFromFields() {
        String x = this.coordinateFields[0].getText();
        String y = this.coordinateFields[1].getText();
        String z = this.coordinateFields[2].getText();
        return (x == null ? "" : x) + " " + (y == null ? "" : y) + " " + (z == null ? "" : z);
    }

    private void applyCoordinates(String coordinates) {
        String[] parts = coordinates == null ? new String[0] : coordinates.trim().split("\\s+");
        this.coordinateFields[0].setText(parts.length > 0 ? parts[0] : "");
        this.coordinateFields[1].setText(parts.length > 1 ? parts[1] : "");
        this.coordinateFields[2].setText(parts.length > 2 ? parts[2] : "");
    }

    private String trimmed(String text, TrueTypeFont font, int maxWidth) {
        String result = text == null ? "" : text;
        while (font.getWidth(result) > maxWidth && result.length() > 1) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }

    private void drawLocalizedText(TrueTypeFont font, float x, float y, String text, int color) {
        if (text == null) {
            return;
        }
        boolean unicode = false;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) > 127) {
                unicode = true;
                break;
            }
        }
        if (unicode) {
            RenderUtil.drawHybridString(font, x, y - 4.0F, text, color);
        } else {
            RenderUtil.drawString(font, x, y, text, color);
        }
    }

    @Override
    public void draw(float partialTicks) {
        int x = this.xA;
        int y = this.yA;
        int width = this.widthA;
        int height = this.heightA;
        float slide = (1.0F - this.field36382.calcPercent()) * 42.0F;
        if (slide > 0.5F) {
            GL11.glPushMatrix();
            GL11.glTranslatef(slide, 0.0F, 0.0F);
        }

        RenderUtil.drawRoundedRect((float) (x + 6), (float) (y + 6),
                (float) (x + width - 6), (float) (y + height - 6),
                22.0F, 0.65F);
        RenderUtil.drawRoundedButton((float) x, (float) y, (float) width, (float) height, 14.0F,
                RenderUtil2.applyAlpha(ClientColors.LIGHT_GREYISH_BLUE.getColor(), 0.96F));

        RenderUtil.drawString(ResourceRegistry.JelloMediumFont40,
                (float) (x + 20), (float) (y + 18), "ToGo",
                RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), 0.9F));
        RenderUtil.drawString(ResourceRegistry.JelloLightFont14,
                (float) (x + 22), (float) (y + 62), "Travel routing",
                RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), 0.45F));
        RenderUtil.drawRect2((float) (x + 18), (float) (y + 86), (float) (width - 36), 1.0F,
                RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), 0.12F));

        RenderUtil.drawString(ResourceRegistry.JelloLightFont14,
                (float) (x + 18), (float) (y + 98), "Dimension",
                RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), 0.55F));

        RenderUtil.drawString(ResourceRegistry.JelloLightFont14,
                (float) (x + 18), (float) (y + 166), "Target coordinates",
                RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), 0.55F));

        int fieldWidth = Math.max(1, (width - 48) / 3);
        for (int i = 0; i < 3; i++) {
            RenderUtil.drawRoundedButton((float) (x + 18 + i * (fieldWidth + 6)),
                    (float) (y + 186), (float) fieldWidth, 32.0F, 7.0F, 0xFFE9E6DC);
        }

        RenderUtil.drawString(ResourceRegistry.JelloLightFont14,
                (float) (x + 18), (float) (y + 234), "Route",
                RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), 0.55F));

        this.drawLocalizedText(ResourceRegistry.JelloLightFont12,
                (float) (x + 18), (float) (y + 414),
                this.trimmed(this.status, ResourceRegistry.JelloLightFont12, width - 36),
                RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), 0.55F));

        this.drawLocalizedText(ResourceRegistry.JelloLightFont12,
                (float) (x + 18), (float) (y + 436),
                this.trimmed(this.targetName == null ? "Target: manual coordinates" : "Target: " + this.targetName,
                        ResourceRegistry.JelloLightFont12, width - 36),
                RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), 0.45F));

        if (height >= 520) {
            RenderUtil.drawString(ResourceRegistry.JelloLightFont12,
                    (float) (x + 18), (float) (y + height - 22),
                    this.trimmed("Right-click map: add waypoint  |  Walk: use the button", ResourceRegistry.JelloLightFont12, width - 36),
                    RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), 0.35F));
        }

        super.draw(partialTicks);
        if (slide > 0.5F) {
            GL11.glPopMatrix();
        }
    }

    private class ToGoModeTab extends Element {
        private final int index;
        private boolean selected;

        public ToGoModeTab(CustomGuiScreen parent, String id, int x, int y, int width, int height,
                           String text, int index) {
            super(parent, id, x, y, width, height, ColorHelper.field27961, text, ResourceRegistry.JelloLightFont18, false);
            this.index = index;
            this.onClick((screen, button) -> ToGoPanel.this.selectMode(this.index));
        }

        public void setSelected(boolean selected) {
            this.selected = selected;
        }

        @Override
        public void draw(float partialTicks) {
            int base = this.selected ? 0xFFDCD7C9 : 0xFFF0EEE6;
            RenderUtil.drawRoundedButton((float) this.xA, (float) this.yA,
                    (float) this.widthA, (float) this.heightA, 8.0F, base);
            RenderUtil.drawRect2((float) this.xA, (float) (this.yA + this.heightA - 2),
                    (float) this.widthA, 2.0F,
                    this.selected ? RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), 0.7F) : 0x00000000);
            RenderUtil.drawString(ResourceRegistry.JelloLightFont18,
                    (float) (this.xA + (this.widthA - ResourceRegistry.JelloLightFont18.getWidth(this.getText())) / 2),
                    (float) (this.yA + (this.heightA - ResourceRegistry.JelloLightFont18.getHeight()) / 2),
                    this.getText(),
                    RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), this.selected ? 0.9F : 0.5F));
            super.draw(partialTicks);
        }
    }

    private class ToGoTravelButton extends Element {
        public ToGoTravelButton(CustomGuiScreen parent, String id, int x, int y, int width, int height, String text) {
            super(parent, id, x, y, width, height, ColorHelper.field27961, text,
                    ResourceRegistry.JelloLightFont18, false);
        }

        @Override
        public boolean onClick(int mouseX, int mouseY, int mouseButton) {
            ToGoPanel.this.openModeMenu();
            return true;
        }

        @Override
        public void draw(float partialTicks) {
            RenderUtil.drawRoundedButton((float) this.xA, (float) this.yA,
                    (float) this.widthA, (float) this.heightA, 8.0F, 0xFFF0EEE6);
            RenderUtil.drawRect2((float) this.xA, (float) (this.yA + this.heightA - 2),
                    (float) this.widthA, 2.0F,
                    RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), 0.45F));
            String text = this.getText();
            RenderUtil.drawString(ResourceRegistry.JelloLightFont18,
                    (float) (this.xA + 10), (float) (this.yA + 7), text,
                    RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), 0.75F));
            RenderUtil.drawString(ResourceRegistry.JelloLightFont12,
                    (float) (this.xA + this.widthA - 36), (float) (this.yA + 9), "MENU",
                    RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), 0.4F));
            super.draw(partialTicks);
        }
    }

    private class ToGoModeMenu extends Element {
        private final TextButton bridgeButton;
        private final TextButton blockFlyButton;
        private final TextButton mineButton;
        private final TextButton cancelButton;

        public ToGoModeMenu(CustomGuiScreen parent, String id, int x, int y, int width, int height) {
            super(parent, id, x, y, width, height, false);
            for (int i = 0; i < TRAVEL_NAMES.length; i++) {
                final int index = i;
                TextButton option = new TextButton(
                        this, "modeOption" + i, 6, 18 + i * 24, width - 12, 24,
                        ColorHelper.field27961, TRAVEL_NAMES[i], ResourceRegistry.JelloLightFont14);
                option.onClick((screen, button) -> ToGoPanel.this.selectMode(index));
                this.addToList(option);
            }

            this.addToList(this.bridgeButton = this.option(
                    "bridgeOption", 2, width, () -> ToGoPanel.this.toggleBridge()));
            this.addToList(this.blockFlyButton = this.option(
                    "blockFlyOption", 3, width, () -> ToGoPanel.this.toggleBlockFly()));
            this.addToList(this.mineButton = this.option(
                    "mineOption", 4, width, () -> ToGoPanel.this.toggleAutoMine()));
            this.addToList(this.cancelButton = this.option(
                    "cancelOption", 5, width, () -> ToGoPanel.this.cycleCancelKey()));
            this.refresh();
        }

        private TextButton option(String id, int row, int width, Runnable action) {
            TextButton button = new TextButton(
                    this, id, 6, 18 + row * 24, width - 12, 24,
                    ColorHelper.field27961, "", ResourceRegistry.JelloLightFont12);
            button.onClick((screen, mouseButton) -> {
                action.run();
                this.refresh();
            });
            return button;
        }

        public void refresh() {
            if (this.bridgeButton != null) {
                this.bridgeButton.setText("Walk bridge: " + (ToGoPanel.this.bridgeEnabled ? "ON" : "OFF"));
                this.blockFlyButton.setText("Walk BlockFly: " + (ToGoPanel.this.blockFlyEnabled ? "ON" : "OFF"));
                this.mineButton.setText("Auto mine: " + (ToGoPanel.this.autoMineEnabled ? "ON" : "OFF"));
                this.cancelButton.setText("Cancel key: " + cancelKeyName(ToGoPanel.this.cancelKey));
            }
        }

        @Override
        public void draw(float partialTicks) {
            RenderUtil.drawRoundedButton((float) this.xA, (float) this.yA,
                    (float) this.widthA, (float) this.heightA, 10.0F, 0xFFE5E1D6);
            RenderUtil.drawString(ResourceRegistry.JelloLightFont12,
                    (float) (this.xA + 10), (float) (this.yA + this.heightA - 14), "Walk settings",
                    RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), 0.35F));
            super.draw(partialTicks);
        }
    }

    private class ToGoTab extends Element {
        private final int index;
        private boolean selected;

        public ToGoTab(CustomGuiScreen parent, String id, int x, int y, int width, int height,
                       String text, int index) {
            super(parent, id, x, y, width, height, ColorHelper.field27961, text, ResourceRegistry.JelloLightFont18, false);
            this.index = index;
            this.onClick((screen, button) -> ToGoPanel.this.selectDimension(this.index));
        }

        public void setSelected(boolean selected) {
            this.selected = selected;
        }

        @Override
        public void draw(float partialTicks) {
            int base = this.selected ? 0xFFDCD7C9 : 0xFFF0EEE6;
            RenderUtil.drawRoundedButton((float) this.xA, (float) this.yA,
                    (float) this.widthA, (float) this.heightA, 8.0F, base);
            RenderUtil.drawRect2((float) this.xA, (float) (this.yA + this.heightA - 2),
                    (float) this.widthA, 2.0F,
                    this.selected ? RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), 0.7F) : 0x00000000);
            RenderUtil.drawString(ResourceRegistry.JelloLightFont18,
                    (float) (this.xA + (this.widthA - ResourceRegistry.JelloLightFont18.getWidth(this.getText())) / 2),
                    (float) (this.yA + (this.heightA - ResourceRegistry.JelloLightFont18.getHeight()) / 2),
                    this.getText(),
                    RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), this.selected ? 0.9F : 0.5F));
            super.draw(partialTicks);
        }
    }
}
