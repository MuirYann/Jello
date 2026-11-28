package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.event.impl.game.network.EventReceivePacket;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender2DOffset;
import com.mentalfrostbyte.jello.event.impl.game.render.EventRender3D;
import com.mentalfrostbyte.jello.event.impl.game.world.EventLoadWorld;

import com.mentalfrostbyte.jello.event.impl.player.EventUpdate;
import com.mentalfrostbyte.jello.event.impl.player.action.EventStopUseItem;
import com.mentalfrostbyte.jello.event.impl.player.action.EventUseItem;
import com.mentalfrostbyte.jello.event.impl.player.movement.EventMotion;
import com.mentalfrostbyte.jello.gui.base.animations.Animation;
import com.mentalfrostbyte.jello.managers.util.notifs.Notification;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.data.ModuleCategory;
import com.mentalfrostbyte.jello.module.impl.combat.killaura.*;
import com.mentalfrostbyte.jello.module.impl.movement.BlockFly;
import com.mentalfrostbyte.jello.module.settings.impl.BooleanSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ColorSetting;
import com.mentalfrostbyte.jello.module.settings.impl.ModeSetting;
import com.mentalfrostbyte.jello.module.settings.impl.NumberSetting;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.game.player.rotation.HumanRotationController;
import com.mentalfrostbyte.jello.util.game.player.rotation.JelloAI;
import com.mentalfrostbyte.jello.util.game.player.rotation.RotationCore;
import com.mentalfrostbyte.jello.util.game.player.rotation.util.RotationUtils;
import com.mentalfrostbyte.jello.util.game.player.MovementUtil;
import com.mentalfrostbyte.jello.util.game.player.constructor.Rotation;
import com.mentalfrostbyte.jello.util.game.world.EntityUtil;
import de.florianmichael.viamcp.fixes.AttackOrder;
import net.minecraft.entity.Entity;
import net.minecraft.item.SwordItem;
import net.minecraft.network.play.server.SEntityStatusPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.vector.Vector3d;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.HighestPriority;

import java.util.*;
import java.util.Map.Entry;
import java.util.concurrent.ThreadLocalRandom;

@SuppressWarnings({"unused", "cast"})
public class KillAura extends Module {
    public static boolean isActive = false;
    public static Entity targetEntity;
    public static TimedEntity targetData;
    private Rotation rotation = new Rotation(0.0F, 0.0F);
    public static int attackCooldown;
    private final ModeSetting rotationMode;
    public HashMap<Entity, Animation> entityAnimation = new HashMap<>();
    public static AutoBlockController autoBlockController;
    private int attackTimer;
    private int animationTimer;
    private float eventUpdateYaw, eventUpdatePitch;
    private int attackDelay;
    private int blockDelay;
    private int animationProgress;
    private int currentSlot;
    private int blockCooldown;

    private List<TimedEntity> targets;

    private Rotation currentRotation;
    private Rotation lastRotation;

    private double yawDifference;
    private float targetYaw;
    private float targetPitch;
    private float smoothYaw;

    private boolean isBlocking;

                                      
    private Entity lastAttackEntity = null;
    private long lastAttackTime = 0;
    private boolean lastAttackWasMoving = false;

                                                                     
    private HumanRotationController humanRotationController;

                                                                                               
    private boolean isReturning = false;

    public KillAura() {
        super(ModuleCategory.COMBAT, "KillAura", "Automatically attacks entities");
        this.registerSetting(new ModeSetting("Mode", "Mode", 0, "Single", "Switch", "Multi", "Multi2"));
        ModeSetting autoblockMode = new ModeSetting("Autoblock Mode", "Autoblock Mode", 0,
                "None", "NCP", "Basic1", "Basic2", "Basic3", "Vanilla");
        this.registerSetting(autoblockMode);
        this.registerSetting(new ModeSetting("Sort Mode", "Sort Mode", 0, "Range", "Health", "Angle", "Armor", "Prev Range"));
        this.registerSetting(this.rotationMode = new ModeSetting("Rotation Mode",
                "The way you will look at entities",
                0,
                "NCP",
                "AAC", "Smooth",
                "LockView", "Test",
                "Test2", "Human",
                "JelloAI", "None")
        );
        this.registerSetting(new NumberSetting<>("Range", "Range value", 4.0F, 3.0F, 8.0F, 0.01F));
        this.registerSetting(
                new NumberSetting<>("Min CPS", "Min CPS value", 8.0F, 1.0F, 20.0F, 1.0F).addObserver(var1 -> autoBlockController.initializeClickDelayCalculator())
        );
        this.registerSetting(
                new NumberSetting<>("Max CPS", "Max CPS value", 8.0F, 1.0F, 20.0F, 1.0F).addObserver(var1 -> autoBlockController.initializeClickDelayCalculator())
        );
        this.registerSetting(new NumberSetting<>("Fail Rate", "Chance to miss attacks (%)", 0.0F, 0.0F, 100.0F, 1.0F));
        this.registerSetting(new BooleanSetting("Interact autoblock", "Send interact packet when blocking", true));
        this.registerSetting(new BooleanSetting("Players", "Hit players", true));
        this.registerSetting(new BooleanSetting("Animals", "Hit animals", false));
        this.registerSetting(new BooleanSetting("Monsters", "Hit monsters", false));
        this.registerSetting(new BooleanSetting("Invisible", "Hit invisible entites", true));
        this.registerSetting(new BooleanSetting("Raytrace", "Helps the aura become more legit", true));
        this.registerSetting(new BooleanSetting("Only attack when aimed",
                "Wait for the rotation to reach the target before swinging",
                true));
        this.registerSetting(new NumberSetting<>("Aim tolerance",
                "How far (deg) the rotation may still travel when the attack goes out",
                12.0F, 1.0F, 45.0F, 0.5F));
        this.registerSetting(new BooleanSetting("Cooldown", "Use attack cooldown (1.9+)", false));
        this.registerSetting(new BooleanSetting("No swing", "Hit without swinging", false));
        this.registerSetting(new BooleanSetting("Disable on death", "Disable on death", true));
        this.registerSetting(new BooleanSetting("Through walls", "Target entities through walls", true));
        this.registerSetting(new BooleanSetting("Silent", "Silent rotations", true));
        this.registerSetting(new BooleanSetting("ESP", "ESP on targets", true));
        this.registerSetting(new ColorSetting("ESP Color", "The render color", ClientColors.LIGHT_GREYISH_BLUE.getColor()));
    }

    public static Rotation getCurrentRotation(KillAura var0) {
        return var0.currentRotation;
    }

    public static List<TimedEntity> getTargets(KillAura var0) {
        return var0.targets;
    }

    public static int getAttackDelay(KillAura var0) {
        return var0.attackDelay;
    }

    public static void setAttackDelya(KillAura var0, int var1) {
        var0.attackDelay = var1;
    }


    @Override
    public void initialize() {
        this.targets = new ArrayList<TimedEntity>();
        autoBlockController = new AutoBlockController(this);
        humanRotationController = new HumanRotationController();
        super.initialize();
    }

    @Override
    public void onEnable() {
        this.targets = new ArrayList<TimedEntity>();
        targetEntity = null;
        targetData = null;
        this.attackTimer = (int) autoBlockController.getCpsTiming(0);
        this.animationTimer = 0;
        this.attackDelay = 0;
        attackCooldown = 0;
        this.lastRotation = new Rotation(mc.player.lastReportedYaw, mc.player.lastReportedPitch);
        this.currentRotation = new Rotation(mc.player.rotationYaw, mc.player.rotationPitch);
        rotation = new Rotation(mc.player.rotationYaw, mc.player.rotationPitch);
        this.targetPitch = -1.0F;
        humanRotationController.setCurrentRotation(this.currentRotation);
        humanRotationController.reset();
        autoBlockController.resetPacketOrderState();
        autoBlockController
                .setBlockingState(mc.player.getHeldItem(Hand.MAIN_HAND).getItem() instanceof SwordItem && mc.gameSettings.keyBindUseItem.isKeyDown());
        this.isBlocking = false;
        this.currentSlot = -1;
        this.entityAnimation.clear();

                                                      
        if (rotationMode.currentValue.equals("JelloAI")) {
            JelloAI.init();
        }

        super.onEnable();
    }

    @Override
    public void onDisable() {
        targetEntity = null;
        targetData = null;
        this.targets = null;
        isActive = false;

                                                                                                  
        if (autoBlockController != null) {
            autoBlockController.releaseFullBlock();
            autoBlockController.resetPacketOrderState();
        }

                                                            
        if (rotationMode.currentValue.equals("JelloAI")) {
            JelloAI.updateRotations();
        }

                                          
        if (humanRotationController != null) {
            humanRotationController.reset();
        }
        isReturning = false;

        super.onDisable();
    }

    @EventTarget
    public void onWorldLoadd(EventLoadWorld var1) {
        if (this.isEnabled() && this.getBooleanValueFromSettingName("Disable on death")) {
            Client.getInstance().notificationManager.send(new Notification("Aura", "Aura disabled due to respawn"));
            this.toggle();
        }
    }

    @EventTarget
    public void onTick2(EventUpdate var1) {
        if (this.isEnabled()) {
            if (this.targetPitch != -1.0F) {
                this.targetPitch++;
            }

            if (this.getBooleanValueFromSettingName("Disable on death")) {
                if (!mc.player.isAlive()) {
                    this.toggle();
                    Client.getInstance().notificationManager
                            .send(new Notification("Aura", "Aura disabled due to death"));
                }
            }
        }
    }

    @EventTarget
    public void onStopUseItem(EventStopUseItem var1) {
        if (Client.getInstance().moduleManager.getModuleByClass(BlockFly.class).enabled)
            return;

        if (this.isEnabled()) {
            if (!this.getStringSettingValueByName("Autoblock Mode").equals("None") && !this.getStringSettingValueByName("Autoblock Mode").equals("Vanilla")
                    && (mc.player.getHeldItemMainhand().getItem() instanceof SwordItem || this.blockDelay != mc.player.inventory.currentItem)
                    && targetEntity != null) {
                var1.cancelled = true;
            } else if (mc.player.getHeldItemMainhand().getItem() instanceof SwordItem) {
                this.animationProgress = 2;
            }
        }
    }

    @EventTarget
    @HighestPriority
    public void onTick(EventUpdate var1) {
        if (Client.getInstance().moduleManager.getModuleByClass(BlockFly.class).enabled)
            return;

        if (mc.player != null) {
            if (this.animationProgress > 0) {
                this.animationProgress--;
            }

            if (targetEntity != null && autoBlockController.isBlocking() && MovementUtil.isMoving() && this.getStringSettingValueByName("Autoblock Mode").equals("NCP")) {
                autoBlockController.stopAutoBlock();
            }

            if (autoBlockController.isBlocking()
                    && (!(mc.player.getHeldItemMainhand().getItem() instanceof SwordItem)
                    || targetEntity == null && !autoBlockController.isFullBlockMode())) {
                if (autoBlockController.isFullBlockMode()) {
                    autoBlockController.releaseFullBlock();
                } else {
                    autoBlockController.setBlockingState(false);
                }
            }

            if (this.currentSlot >= 0) {
                if (this.currentSlot == 0 && !autoBlockController.isFullBlockMode()) {
                    autoBlockController.stopAutoBlock();
                    autoBlockController.setBlockingState(true);
                }

                this.currentSlot--;
            }

            this.updateTargetSelection();

            if (this.targets != null && !this.targets.isEmpty()) {
                this.attackTimer++;
                      
                                                                                                                                                         
                                                                                                                 
                                                                                                                                                                                    
                     

                       

                this.updateRotation();

                if (rotationMode.currentValue.equals("JelloAI") && targetEntity != null) {
                    JelloAI.faceEntity(targetEntity);

                    float[] rawRot = { JelloAI.getCurrentYaw(), JelloAI.getCurrentPitch() };
                    float[] oldRots = { mc.player.lastReportedYaw, mc.player.lastReportedPitch };
                    float[] gcdFixed = RotationUtils.gcdFix(rawRot, oldRots);

                    this.currentRotation.yaw = gcdFixed[0];
                    this.currentRotation.pitch = gcdFixed[1];

                    RotationCore.currentYaw = this.currentRotation.yaw;
                    RotationCore.currentPitch = this.currentRotation.pitch;
                } else if (eventUpdateYaw - mc.player.rotationYaw != 0.0F && (rotationMode.currentValue.equals("Test1") || rotationMode.currentValue.equals("Test")) && mc.player.ticksExisted % 50 == 0) {
                    this.currentRotation.yaw = eventUpdateYaw;
                    this.currentRotation.pitch = eventUpdatePitch;
                }

                                                                          
                if (!rotationMode.currentValue.equals("JelloAI")) {
                    float[] limitedRotation = new float[]{currentRotation.yaw, currentRotation.pitch};
                    float[] oldRots = {mc.player.lastReportedYaw, mc.player.lastReportedPitch};

                                                                                          
                    float[] gcdFixed = RotationUtils.gcdFix(limitedRotation, oldRots);
                    currentRotation.yaw = gcdFixed[0];
                    currentRotation.pitch = gcdFixed[1];

                    RotationCore.currentYaw = currentRotation.yaw;
                    RotationCore.currentPitch = currentRotation.pitch;
                }

                if (rotationMode.currentValue.equals("JelloAI")) {
                    JelloAI.updateRotations();
                }

                mc.gameRenderer.getMouseOver(1.0F);

                attack();

                if (attackCooldown > 0) {
                    attackCooldown--;
                }
            } else {
                if (isReturning) {
                    float targetYawDiff = RotationUtils.wrapAngleDifference(this.currentRotation.yaw, mc.player.rotationYaw);
                    float targetPitchDiff = mc.player.rotationPitch - this.currentRotation.pitch;

                    if (Math.abs(targetYawDiff) < 0.15F && Math.abs(targetPitchDiff) < 0.15F) {
                        this.currentRotation.yaw = mc.player.rotationYaw;
                        this.currentRotation.pitch = mc.player.rotationPitch;
                        rotation.yaw = this.currentRotation.yaw;
                        rotation.pitch = this.currentRotation.pitch;
                        RotationCore.currentYaw = this.currentRotation.yaw;
                        RotationCore.currentPitch = this.currentRotation.pitch;
                        isReturning = false;
                    }

                }
            }

                                                                                         
            autoBlockController.tickPacketOrder(targetEntity != null);
        }
    }


    @EventTarget
    @HighestPriority
    public void method16821(EventMotion event) {
        if (Client.getInstance().moduleManager.getModuleByClass(BlockFly.class).enabled)
            return;

        boolean hasTargets = this.targets != null && !this.targets.isEmpty();

                                                                                                
                                                                                  
        if (this.isEnabled() && event.isPre() && autoBlockController.isFullBlockMode()
                && mc.player != null
                && mc.player.getHeldItemMainhand().getItem() instanceof SwordItem) {
            autoBlockController.tickFullAutoBlock();
        }

        if (this.isEnabled() && (hasTargets || isReturning)) {
            if (this.getBooleanValueFromSettingName("Silent")) {
                if (rotationMode.currentValue.equals("JelloAI") && hasTargets) {
                    try {
                        event.setYaw(JelloAI.getCurrentYaw());
                        event.setPitch(JelloAI.getCurrentPitch());
                    } catch (Exception e) {
                        Client.logger.error("Error setting rotation values", e);
                    }
                } else {
                    try {
                        event.setYaw(this.currentRotation.yaw);
                        event.setPitch(this.currentRotation.pitch);
                    } catch (Exception e) {
                        Client.logger.error("Error setting rotation values", e);
                    }
                }
            }

            if (!event.isPre()) {
                if (hasTargets) {
                    this.blockDelay = mc.player.inventory.currentItem;
                }
            } else {
                if (targetEntity != null && autoBlockController.canAutoBlock() && this.currentRotation != null) {
                    autoBlockController.performAutoBlock(targetEntity, this.currentRotation.yaw, this.currentRotation.pitch);
                }
                eventUpdateYaw = event.getYaw();
                eventUpdatePitch = event.getPitch();

                if (hasTargets || isReturning) {
                    event.setYaw(RotationCore.currentYaw);
                    event.setPitch(RotationCore.currentPitch);
                }
            }
        }
    }

    @EventTarget
    public void method16822(EventRender2DOffset var1) {
        if (Client.getInstance().moduleManager.getModuleByClass(BlockFly.class).enabled)
            return;

        if (targetData != null && !this.getBooleanValueFromSettingName("Silent") && !this.rotationMode.currentValue.equals("None")) {
            float var4 = MathHelper.wrapAngleTo180_float(this.lastRotation.yaw + (this.currentRotation.yaw - this.lastRotation.yaw) * mc.getRenderPartialTicks());
            float var5 = MathHelper.wrapAngleTo180_float(this.lastRotation.pitch + (this.currentRotation.pitch - this.lastRotation.pitch) * mc.getRenderPartialTicks());
            mc.player.rotationYaw = var4;
            mc.player.rotationPitch = var5;
        }
    }

    @EventTarget
    @HighestPriority
    public void meth2od10(EventUseItem event) {
        if (targetEntity != null) {
            if (mc.objectMouseOver != null) {
                if (mc.objectMouseOver.getType() == RayTraceResult.Type.ENTITY) {
                    if (mc.player.getHeldItemMainhand() != null &&
                            mc.player.getHeldItemMainhand().getItem() instanceof SwordItem) {

                        if (getStringSettingValueByName("Autoblock Mode").equals("Vanilla")) {
                            event.useItem = true;
                        }
                    }
                }
            }
        }
    }

    @EventTarget
    public void method16823(EventRender3D var1) {
        if (Client.getInstance().moduleManager.getModuleByClass(BlockFly.class).enabled)
            return;

        if (this.targets != null) {
            Iterator<Entry<Entity, Animation>> var4 = this.entityAnimation.entrySet().iterator();

            while (var4.hasNext()) {
                Entry<Entity, Animation> var5 = var4.next();

                var5.getValue().changeDirection(Animation.Direction.BACKWARDS);
                if (var5.getValue().calcPercent() == 0.0F) {
                    var4.remove();
                }
            }

            for (TimedEntity var10 : this.targets) {
                if (var10 != null) {
                    if (!this.entityAnimation.containsKey(var10.getEntity())) {
                        this.entityAnimation.put(var10.getEntity(), new Animation(250, 250));
                    } else {
                        this.entityAnimation.get(var10.getEntity()).changeDirection(Animation.Direction.FORWARDS);
                    }
                }
            }

            for (Entry<Entity, Animation> var11 : this.entityAnimation.entrySet()) {
                AuraESP auraESP = new AuraESP(this);
                auraESP.renderEsp(var11.getKey());
            }
        }
    }

    public boolean isAutoblockActive() {
        return targetEntity != null
                && mc.player.getHeldItemMainhand() != null
                && mc.player.getHeldItemMainhand().getItem() instanceof SwordItem
                && !this.getStringSettingValueByName("Autoblock Mode").equals("None") && !this.getStringSettingValueByName("Autoblock Mode").equals("Vanilla");
    }

    @Override
    public boolean isEnabled2() {
        return this.isEnabled() && this.isAutoblockActive();
    }


    private Entity getClosestTargetInBlockRange(List<TimedEntity> var1) {
        return !var1.isEmpty() && var1.get(0).getEntity().getDistance(mc.player) <= this.getNumberValueBySettingName("Range")
                ? var1.get(0).getEntity()
                : null;
    }

    private void updateTargetSelection() {
        float rangeF = this.getNumberValueBySettingName("Range");
        String mode = this.getStringSettingValueByName("Mode");
        List<TimedEntity> targetList = autoBlockController.sortTargets(
                autoBlockController.getPotentialTargets(rangeF));
        if (this.currentRotation == null) {
            this.onEnable();
        }

        if (targetList != null && !targetList.isEmpty() && !mc.gameSettings.keyBindAttack.isPressed()) {
            targetEntity = this.getClosestTargetInBlockRange(targetList);

            if (targetList.isEmpty()) {
                targetData = null;
                this.targets.clear();
                this.attackTimer = (int) autoBlockController.getCpsTiming(0);
                this.animationTimer = 0;
                isActive = false;
                if (this.getBooleanValueFromSettingName("Silent")) {
                    isReturning = true;
                } else {
                    this.currentRotation.yaw = mc.player.rotationYaw;
                    this.currentRotation.pitch = mc.player.rotationPitch;
                    rotation.yaw = this.currentRotation.yaw;
                    rotation.pitch = this.currentRotation.pitch;
                }
                this.targetPitch = -1.0F;
                this.yawDifference = Math.random();
                this.currentSlot = -1;
            } else {
                isReturning = false;
                if (this.targetPitch == -1.0F) {
                    float var7 = RotationUtils.getRotationsToPosition(RotationUtils.getEntityPosition(targetList.get(0).getEntity())).yaw;
                    float var8 = Math.abs(RotationUtils.getAngleDifference(var7, rotation.yaw));
                    this.targetYaw = var8 * 1.95F / 50.0F;
                    this.targetPitch++;
                    this.yawDifference = Math.random();
                }

                this.targets = targetList;
                float var12 = RotationUtils.getRotationsToPosition(RotationUtils.getEntityPosition(this.targets.get(0).getEntity())).yaw;
                if (!this.targets.isEmpty() & !mode.equals("Switch")) {
                    if (targetData != null && targetData.getEntity() != this.targets.get(0).getEntity()) {
                        float var13 = Math.abs(RotationUtils.getAngleDifference(var12, rotation.yaw));
                        this.targetYaw = var13 * 1.95F / 50.0F;
                        this.yawDifference = Math.random();
                    }

                    targetData = this.targets.get(0);
                }

                if (!mode.equals("Switch")) {
                    if (!mode.equals("Multi2")) {
                        if (mode.equals("Single")
                                && !this.targets.isEmpty()
                                && (targetData == null || targetData.getEntity() != this.targets.get(0).getEntity())) {
                            targetData = this.targets.get(0);
                        }
                    } else {
                        if (this.attackDelay >= this.targets.size()) {
                            this.attackDelay = 0;
                        }

                        targetData = this.targets.get(this.attackDelay);
                    }
                } else if ((
                        targetData == null
                                || targetData.getTimer() == null
                                || targetData.isExpired()
                                || !this.targets.contains(targetData)
                                || mc.player.getDistance(targetData.getEntity()) > rangeF
                )
                        && !this.targets.isEmpty()) {
                    if (this.attackDelay + 1 < this.targets.size()) {
                        if (targetData != null && !Client.getInstance().friendManager.isFriend(this.targets.get(this.attackDelay).getEntity())) {
                            this.attackDelay++;
                        }
                    } else {
                        this.attackDelay = 0;
                    }

                    Vector3d var14 = RotationUtils.getEntityPosition(this.targets.get(this.attackDelay).getEntity());
                    float var9 = Math.abs(RotationUtils.getAngleDifference(RotationUtils.getRotationsToPosition(var14).yaw, rotation.yaw));
                    this.targetYaw = var9 * 1.95F / 50.0F;
                    this.yawDifference = Math.random();
                    targetData = new TimedEntity(
                            this.targets.get(this.attackDelay).getEntity(), new ExpirationTimer(!this.rotationMode.currentValue.equals("NCP") ? 500L : 270L)
                    );
                }

                if (this.attackDelay >= this.targets.size()) {
                    this.attackDelay = 0;
                }

                if (!mode.equals("Multi")) {
                    this.targets.clear();
                    this.targets.add(targetData);
                }
            }
        } else {
            targetData = null;
            targetEntity = null;
            if (this.targets != null) {
                this.targets.clear();
            }

            this.attackTimer = (int) autoBlockController.getCpsTiming(0);
            this.animationTimer = 0;
            isActive = false;
            if (this.getBooleanValueFromSettingName("Silent")) {
                isReturning = true;
            } else {
                this.currentRotation.yaw = mc.player.rotationYaw;
                this.currentRotation.pitch = mc.player.rotationPitch;
                rotation.yaw = this.currentRotation.yaw;
                rotation.pitch = this.currentRotation.pitch;
            }
            this.targetPitch = -1.0F;
            this.yawDifference = Math.random();
            this.currentSlot = -1;
        }
    }

    private void updateRotation() {
        Entity entity = targetData.getEntity();

                                                                              
        if (humanRotationController != null && entity != null) {
            humanRotationController.setCurrentRotation(this.currentRotation);
            this.currentRotation = humanRotationController.updateRotation(
                entity, 
                rotationMode.currentValue, 
                this.getBooleanValueFromSettingName("Through walls")
            );
        }
    }

       
                                                                                             
                                                                                        
                                                                                             
       
    private boolean isRotationOnTarget() {
        if (!this.getBooleanValueFromSettingName("Only attack when aimed")) {
            return true;
        }

        if (this.humanRotationController == null || this.rotationMode.currentValue.equals("JelloAI")) {
            return true;
        }

        float tolerance = this.getNumberValueBySettingName("Aim tolerance");

        return this.humanRotationController.isAimSettled(tolerance, tolerance);
    }

    private void attack() {
        boolean useCooldown = this.getBooleanValueFromSettingName("Cooldown");
        boolean ready = useCooldown ? mc.player.getCooledAttackStrength(0.0F) >= 1.0F : this.attackTimer >= autoBlockController.getCpsTiming(0);

        if (ready) {
            if (targetData != null && targetData.getEntity() != null) {
                Entity entity = targetData.getEntity();
                if (entity.getDistance(mc.player) <= this.getNumberValueBySettingName("Range")) {
                    boolean canAttack = true;
                    if (this.getBooleanValueFromSettingName("Raytrace")) {
                        canAttack = EntityUtil.method17714(entity, this.currentRotation.yaw,
                                this.currentRotation.pitch, candidate -> true,
                                this.getNumberValueBySettingName("Range")) != null;
                    }

                    if (canAttack && !this.isRotationOnTarget()) {
                                                                                                  
                        return;
                    }

                    if (canAttack) {
                                          
                        float failRate = this.getNumberValueBySettingName("Fail Rate");
                        boolean shouldFail = failRate > 0 && ThreadLocalRandom.current().nextFloat() * 100 < failRate;

                        if (!shouldFail) {
                              
                                                                                                   
                                                                                                  
                                                                                                     
                                                                                                      
                                                                                                   
                               
                            if (!autoBlockController.prepareForAttack()) {
                                return;
                            }
                            if (!this.getBooleanValueFromSettingName("No swing")) {
                                AttackOrder.sendFixedAttack(mc.player, entity, Hand.MAIN_HAND);
                            }

                                                                                                    
                                                                                                 
                                                                                             
                            if (autoBlockController.isFullBlockMode()) {
                                autoBlockController.tickFullAutoBlock();
                            }
                                                                
                            if (rotationMode.currentValue.equals("JelloAI")) {
                                boolean wasMoving = MovementUtil.isMoving();
                                lastAttackEntity = entity;
                                lastAttackTime = System.currentTimeMillis();
                                lastAttackWasMoving = wasMoving;
                            }

                                                           
                            this.attackTimer = 0;
                            autoBlockController.updateCpsTimings();
                            isActive = true;

                            if (this.getStringSettingValueByName("Mode").equals("Multi2")) {
                                this.attackDelay++;
                            }
                        } else {
                                                             
                            this.attackTimer = 0;
                            autoBlockController.updateCpsTimings();
                            if (rotationMode.currentValue.equals("JelloAI")) {
                                JelloAI.recordMiss(entity);
                            }
                        }
                    } else if (rotationMode.currentValue.equals("JelloAI")) {
                                                  
                        JelloAI.recordMiss(entity);
                    }
                }
            }
        }
    }

    @EventTarget
    public void onReceivePacket(EventReceivePacket event) {
                                                    
        if (rotationMode.currentValue.equals("JelloAI") && lastAttackEntity != null &&
                System.currentTimeMillis() - lastAttackTime < 500) {

            if (event.packet instanceof SEntityStatusPacket packet) {
                                                                               
                if (packet.getOpCode() == 2) {
                    Entity hitEntity = packet.getEntity(mc.world);

                                                                             
                    if (hitEntity != null && hitEntity.equals(lastAttackEntity)) {
                        JelloAI.recordHit(hitEntity, lastAttackWasMoving);
                        lastAttackEntity = null;                                       
                    }
                }
            }
        }
    }
}
