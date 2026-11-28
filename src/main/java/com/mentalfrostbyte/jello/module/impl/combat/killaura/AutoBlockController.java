package com.mentalfrostbyte.jello.module.impl.combat.killaura;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.util.game.player.rotation.util.RotationHelper;
import com.mentalfrostbyte.jello.util.game.player.combat.CombatUtil;
import com.mentalfrostbyte.jello.util.game.player.tracker.PacketOrderTracker;
import com.mentalfrostbyte.jello.module.Module;
import com.mentalfrostbyte.jello.module.impl.combat.Teams;
import com.mentalfrostbyte.jello.module.impl.combat.killaura.sorters.*;
import com.mentalfrostbyte.jello.module.impl.player.Blink;
import com.mentalfrostbyte.jello.util.game.world.EntityUtil;
import com.mentalfrostbyte.jello.util.game.player.constructor.Rotation;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.ArmorStandEntity;
import net.minecraft.entity.merchant.villager.VillagerEntity;
import net.minecraft.entity.monster.MonsterEntity;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.SwordItem;
import net.minecraft.network.play.client.CPlayerPacket;
import net.minecraft.network.play.client.CUseEntityPacket;
import net.minecraft.util.Hand;
import net.minecraft.util.math.EntityRayTraceResult;

import java.util.*;

public class AutoBlockController {
       
                                                                                               
                                                                                                 
                                                    
       
    private ClickDelayCalculator clickDelayCalculator;
    private final Module parent;
    public Minecraft mc = Minecraft.getInstance();
    public boolean blocking;
    private int fullBlockTicks;

       
                                                                                                     
       
    private boolean pendingRelease;

       
                                                                                                     
                                                                                     
       
    private boolean serverBlocking;

       
                                                                                                    
                                        
       
    private boolean holdReBlock;

    public AutoBlockController(Module parent) {
        this.parent = parent;
        this.initializeClickDelayCalculator();
    }

    public boolean isBlocking() {
        return this.blocking;
    }

    public boolean isFullBlockMode() {
        return false;
    }

       
                                                                 
      
                                                                                               
                                                                                               
                                                                                                 
       
    public void tickFullAutoBlock() {
        if (this.mc.player == null || this.mc.getConnection() == null) {
            return;
        }

        if (!this.isHoldingSword()) {
            this.releaseFullBlock();
            return;
        }

                                                                                            
                                                      
        this.fullBlockTicks++;

        CombatUtil.blockMainHand();
        this.serverBlocking = true;
        this.pendingRelease = false;
        this.holdReBlock = false;
        this.setBlockingState(true);
    }

       
                                                                                        
                                                                                             
                                                                                      
       
    public void releaseFullBlock() {
        if (this.mc.getConnection() != null && this.serverBlocking) {
            CombatUtil.unblock();
        }

        this.serverBlocking = false;
        this.pendingRelease = false;
        this.holdReBlock = false;
        this.fullBlockTicks = 0;
        this.setBlockingState(false);
    }

    public void setBlockingState(boolean blocking) {
        this.blocking = blocking;
    }

    public void performAutoBlock(Entity var1, float var2, float var3) {
        if (this.parent.getBooleanValueFromSettingName("Interact autoblock")) {
            EntityRayTraceResult var6 = EntityUtil.method17714(
                    !this.parent.getBooleanValueFromSettingName("Raytrace") ? var1 : null, var2, var3, var0 -> true,
					this.parent.getNumberValueBySettingName("Range"));
            if (var6 != null) {
                this.mc
                        .getConnection()
                        .sendPacket(new CUseEntityPacket(var6.getEntity(), Hand.MAIN_HAND, var6.getHitVec(),
                                this.mc.player.isSneaking()));
                this.mc.getConnection().sendPacket(
                        new CUseEntityPacket(var6.getEntity(), Hand.MAIN_HAND, this.mc.player.isSneaking()));
            }
        }

          
                                                                                                    
                                                                                                
                                                                                                   
                                                             
           
        PacketOrderTracker tracker = Client.getInstance().packetOrderTracker;
        if (tracker != null && !tracker.isUseItemOrderValid()) {
            return;
        }

        CombatUtil.block();
        this.serverBlocking = true;
        this.setBlockingState(true);
    }

    public void stopAutoBlock() {
        this.setBlockingState(false);

                                                                                             
        if (this.serverBlocking) {
            this.pendingRelease = true;
        }
    }

       
                                                   
      
                                                                                                       
                                                                                                     
                                                                                                      
                                                                                                   
                                                                    
      
                                                      
       
    public boolean prepareForAttack() {
        if (this.isFullBlockMode()) {
                                                                        
            return true;
        }

        PacketOrderTracker tracker = Client.getInstance().packetOrderTracker;
        if (tracker == null) {
            return true;
        }

        if (!this.isServerUsingItem(tracker)) {
            if (!tracker.isIdle() && !this.closePacketOrderInterval(tracker)) {
                return false;
            }

            return true;
        }

        if (!tracker.isIdle()) {
            if (!this.closePacketOrderInterval(tracker)) {
                return false;
            }
        }

                                                                                                 
                                                                                                      
                                                                                                   
                                                   
        if (!this.serverBlocking && !this.isHoldingSword() && this.isClientUsingItem()) {
            return false;
        }

        this.sendRelease();
        return this.closePacketOrderInterval(tracker);
    }

       
                                                                                                    
                                                                                                   
       
    private boolean isClientUsingItem() {
        return this.mc.player != null && this.mc.player.isHandActive();
    }

    private boolean isHoldingSword() {
        return this.mc.player != null && this.mc.player.getHeldItemMainhand().getItem() instanceof SwordItem;
    }

    private boolean closePacketOrderInterval(PacketOrderTracker tracker) {
        if (tracker.isMovementStalled()) {
            if (this.sendBoundaryPacket()) {
                tracker.resetFromBoundary();
                return true;
            }

            return false;
        }

        return tracker.isIdle();
    }

    private boolean sendBoundaryPacket() {
        if (this.mc.player == null || this.mc.getConnection() == null) {
            return false;
        }

        this.mc.getConnection().sendPacket(new CPlayerPacket.PositionPacket(
                this.mc.player.getPosX(), this.mc.player.getPosY(), this.mc.player.getPosZ(), this.mc.player.onGround));
        return true;
    }



    private boolean closePacketOrderInterval() {
        if (this.mc.player == null || this.mc.getConnection() == null) {
            return false;
        }

        this.mc.getConnection().sendPacket(new CPlayerPacket(this.mc.player.isOnGround()));
        return true;
    }



       
                                                                                                   
                                                                                           
      
                                                    
       
    private boolean sendRelease() {
        this.pendingRelease = false;

        if (!this.isServerUsingItem()) {
            return false;
        }

        this.serverBlocking = false;
        CombatUtil.unblock();
        this.setBlockingState(true);
        this.holdReBlock = true;
        return true;
    }

       
                                                                                                  
                                                                                                  
                                                                   
       
    private boolean isServerUsingItem() {
        PacketOrderTracker tracker = Client.getInstance().packetOrderTracker;
        return this.isServerUsingItem(tracker);
    }

    private boolean isServerUsingItem(PacketOrderTracker tracker) {
        return this.serverBlocking || (tracker != null && tracker.isUsingItem());
    }

       
                                                                                                   
                                                                     
      
                                                                                                       
                                                                                                 
                                                                                                      
                                                                                                      
                                                                                  
      
                                                                             
       
    public void tickPacketOrder(boolean hasTarget) {
        if (!this.parent.isEnabled()) {
            this.resetPacketOrderState();
            return;
        }

                                                                                              
                                                                                                  
                                                       
        if (this.isFullBlockMode()) {
            this.pendingRelease = false;
            this.holdReBlock = false;
            return;
        }

        PacketOrderTracker tracker = Client.getInstance().packetOrderTracker;
        if (tracker == null) {
            return;
        }

        if (this.pendingRelease) {
            if (tracker.isIdle()) {
                if (this.sendRelease()) {
                    this.closePacketOrderInterval(tracker);
                }
            } else {
                this.closePacketOrderInterval(tracker);
            }

            return;
        }

                                                                                             
        if (this.holdReBlock && tracker.canSendUseItemPacket() && !tracker.isUseItemOrderValid()) {
            this.closePacketOrderInterval(tracker);
        }

        if (this.holdReBlock && tracker.canSendUseItemPacket() && tracker.isUseItemOrderValid()) {
            this.holdReBlock = false;
            this.setBlockingState(false);
        }
    }

       
                                                                            
       
    public void resetPacketOrderState() {
        this.pendingRelease = false;
        this.serverBlocking = false;
        this.holdReBlock = false;
    }

    public boolean canAutoBlock() {
        String settingValue = this.parent.getStringSettingValueByName("Autoblock Mode");
        return settingValue != null && !settingValue.equals("None")
                && Objects.requireNonNull(this.mc.player).getHeldItemMainhand().getItem() instanceof SwordItem
                && !this.isBlocking();
    }

    public void initializeClickDelayCalculator() {
        double minCPS = this.parent.getNumberValueBySettingName("Min CPS");
        double maxCPS = this.parent.getNumberValueBySettingName("Max CPS");
        this.clickDelayCalculator = new ClickDelayCalculator(minCPS, maxCPS);
    }

    public float getCpsTiming(int var1) {
        long delayMs = clickDelayCalculator.getClickDelay();
        return (float) (delayMs / 50.0);
    }

    public boolean shouldAttack(int var1) {
        int var4 = (int) this.getCpsTiming(0) - var1;
        boolean var5 = this.parent.getStringSettingValueByName("Attack Mode").equals("Pre");
        if (!var5) {
            var4++;
        }

        if (this.mc.player.getCooldownPeriod() > 1.26F && this.parent.getBooleanValueFromSettingName("Cooldown")) {
            int var11 = !var5 ? 1 : 2;
            float var12 = this.mc.player.getCooldownPeriod() - (float) this.mc.player.ticksSinceLastSwing
                    - (float) var11;
            return var12 <= 0.0F && var12 > -1.0F;
        } else if (var4 != 2) {
            if (var4 < 2) {
                float var6 = this.getCpsTiming(0);
                float var7 = this.getCpsTiming(1);
                float var8 = this.getCpsTiming(1);
                int var9 = (int) (var7 + var6 - (float) ((int) var6));
                if (var4 + var9 == 2) {
                    return true;
                }

                if (var4 + var9 == 1) {
                    float var10 = var6 + var7 + var8 - (float) ((int) var6 + (int) var7 + (int) var8);
                    return var10 < 1.0F;
                }
            }

            return false;
        } else {
            return true;
        }
    }

    public boolean hasReachedCpsTiming(int var1) {
        long delayMs = clickDelayCalculator.getClickDelay();
        float delayTicks = (float) (delayMs / 50.0);
        return var1 >= (int) delayTicks;
    }

    public void updateCpsTimings() {
        double minCPS = this.parent.getNumberValueBySettingName("Min CPS");
        double maxCPS = this.parent.getNumberValueBySettingName("Max CPS");
        clickDelayCalculator.setMinMax(minCPS, maxCPS);
    }

    public List<TimedEntity> getPotentialTargets(float range) {
        ArrayList var4 = new ArrayList();

        for (Entity ent : EntityUtil.getEntitesInWorld(__ -> true)) {
            var4.add(new TimedEntity(ent));
        }

        Iterator iterator = var4.iterator();

        while (iterator.hasNext()) {
            TimedEntity targetData = (TimedEntity)iterator.next();
            Entity entity = targetData.getEntity();
            if (entity == this.mc.player || entity == Blink.clientPlayerEntity) {
                iterator.remove();
            } else if (mc.player.getDistance(entity) > range) {
                iterator.remove();
            } else if (Client.getInstance().friendManager.isFriendPure(entity)) {
                iterator.remove();
            } else if (!(entity instanceof LivingEntity)) {
                iterator.remove();
            } else if (entity instanceof ArmorStandEntity) {
                iterator.remove();
            } else if (((LivingEntity)entity).getHealth() == 0.0F) {
                iterator.remove();
            } else if (!this.mc.player.canAttack((LivingEntity)entity)) {
                iterator.remove();
            } else if (!this.parent.getBooleanValueFromSettingName("Players") && entity instanceof PlayerEntity) {
                iterator.remove();
            } else if (entity instanceof PlayerEntity && Client.getInstance().botManager.isBot(entity)) {
                iterator.remove();
            } else if (!this.parent.getBooleanValueFromSettingName("Invisible") && entity.isInvisible()) {
                iterator.remove();
            } else if (!this.parent.getBooleanValueFromSettingName("Animals") && (entity instanceof AnimalEntity || entity instanceof VillagerEntity)) {
                iterator.remove();
            } else if (!this.parent.getBooleanValueFromSettingName("Monsters") && entity instanceof MonsterEntity) {
                iterator.remove();
            } else if (this.mc.player.getRidingEntity() != null && this.mc.player.getRidingEntity().equals(entity)) {
                iterator.remove();
            } else if (entity.isInvulnerable()) {
                iterator.remove();
            } else if (!(entity instanceof PlayerEntity) || !CombatUtil.arePlayersOnSameTeam((PlayerEntity)entity) || !Client.getInstance().moduleManager.getModuleByClass(Teams.class).isEnabled()) {

                if (!this.parent.getBooleanValueFromSettingName("Through walls")) {
                    Rotation var28 = RotationHelper.getRotations(entity, true);
                    if (var28 == null) {
                        iterator.remove();
                    }
                }

            } else {
                iterator.remove();
            }
        }

        Collections.sort(var4, new FriendSorter2(this));
        return var4;
    }


    public List<TimedEntity> sortTargets(List<TimedEntity> timedEntities) {
        switch (this.parent.getStringSettingValueByName("Sort Mode")) {
            case "Range":
                timedEntities.sort(new RangeSorter(this));
                break;
            case "Health":
                timedEntities.sort(new HealthSorter(this));
                break;
            case "Angle":
                timedEntities.sort(new AngleSorter(this));
                break;
            case "Prev Range":
                timedEntities.sort(new PrevRangeSorter(this));
                break;
            case "Armor":
                timedEntities.sort(new ArmorSorter(this));
        }

        timedEntities.sort(new FriendSorter(this));
        return timedEntities;
    }
}
