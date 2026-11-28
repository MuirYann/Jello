package com.mentalfrostbyte.jello.util.game.player.tracker;

import com.mentalfrostbyte.jello.event.impl.game.network.EventSendPacket;
import com.mentalfrostbyte.jello.util.game.MinecraftUtil;
import net.minecraft.network.IPacket;
import net.minecraft.network.play.client.CInputPacket;
import net.minecraft.network.play.client.CMoveVehiclePacket;
import net.minecraft.network.play.client.CPickItemPacket;
import net.minecraft.network.play.client.CPlayerDiggingPacket;
import net.minecraft.network.play.client.CPlayerPacket;
import net.minecraft.network.play.client.CPlayerTryUseItemOnBlockPacket;
import net.minecraft.network.play.client.CPlayerTryUseItemPacket;
import net.minecraft.network.play.client.CUseEntityPacket;
import team.sdhq.eventBus.EventBus;
import team.sdhq.eventBus.annotations.EventTarget;
import team.sdhq.eventBus.annotations.priority.LowestPriority;

   
                                                                                              
                                                                                                   
                     
  
                                                                                                  
                                                                      
       
                                                                             
                                                                               
                                                                         
        
  
                                                                                           
                                                                                                     
                                                                             
  
                                                                                                    
                                                                                                   
                                                                                                      
                                
   
public class PacketOrderTracker implements MinecraftUtil {
    private boolean attacking;
    private boolean interacting;
    private boolean rightClicking;
    private boolean picking;
    private boolean releasing;
    private boolean digging;
    private boolean usedItem;

       
                                                                                                       
                                                                                                       
                                                                  
       
    private boolean usingItem;

    private long lastMovementPacketTime;

    public void init() {
        EventBus.register(this);
    }

    @EventTarget
    @LowestPriority
    public void onSendPacket(EventSendPacket event) {
        if (mc.player == null || mc.world == null) {
            this.reset();
            this.usingItem = false;
            return;
        }

        if (event.cancelled) {
            return;
        }

        IPacket<?> packet = event.packet;

                                                             
        if (packet instanceof CPlayerPacket
                || packet instanceof CInputPacket
                || packet instanceof CMoveVehiclePacket) {
            this.lastMovementPacketTime = System.currentTimeMillis();
            this.reset();
            return;
        }

        if (packet instanceof CUseEntityPacket use) {
            if (use.getAction() == CUseEntityPacket.Action.ATTACK) {
                this.attacking = true;
            } else {
                this.interacting = true;
                this.rightClicking = true;
            }
        } else if (packet instanceof CPlayerDiggingPacket dig) {
            switch (dig.getAction()) {
                case RELEASE_USE_ITEM -> {
                    this.releasing = true;
                    this.usingItem = false;
                }
                case START_DESTROY_BLOCK, ABORT_DESTROY_BLOCK, STOP_DESTROY_BLOCK -> this.digging = true;
                default -> { }
            }
        } else if (packet instanceof CPlayerTryUseItemPacket
                || packet instanceof CPlayerTryUseItemOnBlockPacket) {
            this.rightClicking = true;
            this.usedItem = true;
            this.usingItem = true;
        } else if (packet instanceof CPickItemPacket) {
            this.picking = true;
        }
    }

    public void resetFromBoundary() {
        this.reset();
    }

    private void reset() {
        this.attacking = false;
        this.interacting = false;
        this.rightClicking = false;
        this.picking = false;
        this.releasing = false;
        this.digging = false;
        this.usedItem = false;
    }

    public boolean isMovementStalled() {
        return System.currentTimeMillis() - this.lastMovementPacketTime > 60L;
    }

       
                                                                            
       
    public boolean canSendUseItemPacket() {
        return !this.releasing && !this.digging;
    }

       
                                                                                                    
                                                                    
       
    public boolean isIdle() {
        return !this.attacking && !this.rightClicking && !this.picking && !this.releasing && !this.digging;
    }

       
                                                                                 
      
                                                                                                    
                                                                                                   
                                                                                                     
                                
       
    public boolean isUseItemOrderValid() {
        return !this.attacking || this.interacting;
    }

    public boolean hasUsedItemThisInterval() {
        return this.usedItem;
    }

       
                                                                                                
      
                                                                                                    
                                                                                                      
                                                                                
       
    public boolean isUsingItem() {
        return this.usingItem;
    }
}
