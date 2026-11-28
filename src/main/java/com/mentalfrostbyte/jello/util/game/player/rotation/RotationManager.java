package com.mentalfrostbyte.jello.util.game.player.rotation;

import net.minecraft.client.Minecraft;
import net.minecraft.util.math.MathHelper;

import java.util.Random;

   
                                        
   
public class RotationManager {
    private static final Minecraft mc = Minecraft.getInstance();
    private static final Random random = new Random();

                              
    private float currentYaw;
    private float currentPitch;

                             
    private float targetYaw;
    private float targetPitch;

                     
    private boolean rotating = false;

                                  
    private long rotationTime = System.currentTimeMillis();

                                               
    private static final float TICK_TIME = 0.05f;                         

                            
    private float lastYawDiff = 0;
    private float lastPitchDiff = 0;

                                                            
    private static final float YAW_PROPORTIONAL_GAIN = 12.0f;
    private static final float PITCH_PROPORTIONAL_GAIN = 10.0f;
    private static final float YAW_FEEDFORWARD_GAIN = 0.8f;                            
    private static final float PITCH_FEEDFORWARD_GAIN = 0.6f;                          
                                                           
    private static final float MAX_YAW_SPEED = 720.0f;                                                   
    private static final float MAX_PITCH_SPEED = 360.0f;                                                 

       
                                 
       
    public void initialize() {
        currentYaw = mc.player != null ? mc.player.rotationYaw : 0;
        currentPitch = mc.player != null ? mc.player.rotationPitch : 0;
        targetYaw = currentYaw;
        targetPitch = currentPitch;
        rotating = false;
        lastYawDiff = 0;
        lastPitchDiff = 0;
    }

       
                                             
       
    public void setTargetRotation(float yaw, float pitch) {
                                                        
        targetYaw = MathHelper.wrapDegrees(yaw);

                                     
        targetPitch = MathHelper.clamp(pitch, -90.0f, 90.0f);

                                                       
                                                                

        rotating = true;
                                                    
    }

       
                                      
       
    public void updateRotations() {
                                                               
                                 

                                                         
        float timeDelta = TICK_TIME;                               

                                                       
        float yawDiff = MathHelper.wrapDegrees(targetYaw - currentYaw);
        float pitchDiff = targetPitch - currentPitch;

                                                          
        float yawAngularVelocity = (yawDiff - lastYawDiff) / timeDelta;
        float pitchAngularVelocity = (pitchDiff - lastPitchDiff) / timeDelta;
        lastYawDiff = yawDiff;
        lastPitchDiff = pitchDiff;

                                                           
        float yawBaseSpeed = Math.abs(yawDiff) * YAW_PROPORTIONAL_GAIN;
        float pitchBaseSpeed = Math.abs(pitchDiff) * PITCH_PROPORTIONAL_GAIN;

                                                                                      
        float yawFeedForward = yawAngularVelocity * YAW_FEEDFORWARD_GAIN;
        float pitchFeedForward = pitchAngularVelocity * PITCH_FEEDFORWARD_GAIN;

                                                                      
        float totalYawSpeed = Math.min(Math.abs(yawBaseSpeed + yawFeedForward), MAX_YAW_SPEED);
        float totalPitchSpeed = Math.min(Math.abs(pitchBaseSpeed + pitchFeedForward), MAX_PITCH_SPEED);

                                                                    
        float yawMove = Math.signum(yawDiff) * totalYawSpeed * timeDelta;
        float pitchMove = Math.signum(pitchDiff) * totalPitchSpeed * timeDelta;

                                                                                                  
        yawMove = MathHelper.clamp(yawMove, -45.0f, 45.0f);
        pitchMove = MathHelper.clamp(pitchMove, -30.0f, 30.0f);

                                                          
        if (Math.abs(yawMove) > Math.abs(yawDiff)) {
            currentYaw = targetYaw;
        } else {
            currentYaw = MathHelper.wrapDegrees(currentYaw + yawMove);
        }

        if (Math.abs(pitchMove) > Math.abs(pitchDiff)) {
            currentPitch = targetPitch;
        } else {
            currentPitch = currentPitch + pitchMove;
        }

                                     
        currentPitch = MathHelper.clamp(currentPitch, -90.0f, 90.0f);

                                                                     
        if (Math.abs(yawDiff) < 0.1f && Math.abs(pitchDiff) < 0.1f) {
            rotating = false;
        }
    }

       
                                                
       
    public void smoothResetRotations(float playerYaw, float playerPitch) {
        setTargetRotation(playerYaw, playerPitch);
    }

       
                      
       
    public float getCurrentYaw() {
        return currentYaw;
    }

       
                        
       
    public float getCurrentPitch() {
        return currentPitch;
    }

       
                                  
       
    public boolean isRotating() {
        return rotating;
    }
}