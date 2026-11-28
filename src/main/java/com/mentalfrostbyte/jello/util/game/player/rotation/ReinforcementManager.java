package com.mentalfrostbyte.jello.util.game.player.rotation;

import com.mentalfrostbyte.Client;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;

import java.util.HashMap;
import java.util.Map;

   
                                            
   
public class ReinforcementManager {
    private static final Minecraft mc = Minecraft.getInstance();

                    
    private static final float HIT_REWARD = 1.0f;
    private static final float MOVING_HIT_REWARD = 1.5f;
    private static final float MISS_PENALTY = -0.2f;

                      
    private Map<Entity, Long> lastHitTimes = new HashMap<>();
    private Map<Entity, Float> entityRewards = new HashMap<>();

                                     
    private final NeuralNetwork neuralNetwork;
    private final TrainingManager trainingManager;

                                                     
    public ReinforcementManager(NeuralNetwork sharedNetwork, TrainingManager sharedTrainer) {
        this.neuralNetwork = sharedNetwork;
        this.trainingManager = sharedTrainer;
    }

    public ReinforcementManager() {
        this.neuralNetwork = new NeuralNetwork();
        this.trainingManager = new TrainingManager();
    }

       
                                           
       
    public void recordHit(Entity entity, boolean wasMoving, float currentYaw, float currentPitch) {
        if (entity == null || mc.player == null) return;

                                                              
        float reward = wasMoving ? MOVING_HIT_REWARD : HIT_REWARD;

                                    
        lastHitTimes.put(entity, System.currentTimeMillis());

                               
        entityRewards.put(entity, entityRewards.getOrDefault(entity, 0f) + reward);

                                                         
        float[] inputs = getEntityInputs(entity);

                                                                  
                                           
                                                              
                                                               
        float[] normalizedOutputs = JelloAI.normalizeRotations(currentYaw, currentPitch);

                                                                 
        for (int i = 0; i < 3; i++) {                                                  
            trainingManager.addTrainingSample(inputs, normalizedOutputs, reward);
        }

                                                  
        neuralNetwork.trainNetworkImmediate(inputs, normalizedOutputs, reward);

        Client.logger.info("JelloAI: Recorded hit on " + entity.getName().getString() +
                " with reward " + reward + " (Total: " + entityRewards.get(entity) + ")");
    }

       
                             
       
    public void recordMiss(Entity entity, float[] inputs, float[] idealOutputs) {
        if (entity == null || mc.player == null) return;

                                                                                   
                                                   
        float penalty = MISS_PENALTY;                                                 

                                                                               
        trainingManager.addTrainingSample(inputs, idealOutputs, penalty);

                                                                 
                                                                              

                                     
        Client.logger.info("JelloAI: Recorded miss with penalty " + penalty);
    }

       
                                              
       
    private float[] getEntityInputs(Entity entity) {
        if (entity == null || mc.player == null) return new float[NeuralNetwork.INPUT_SIZE];

        float[] inputs = new float[NeuralNetwork.INPUT_SIZE];

                            
        double playerX = mc.player.getPosX();
        double playerY = mc.player.getPosY() + mc.player.getEyeHeight();
        double playerZ = mc.player.getPosZ();

        double entityX = entity.getPosX();
                                                                              
        double entityY = entity.getPosY() + entity.getEyeHeight();
        double entityZ = entity.getPosZ();

        double diffX = entityX - playerX;
        double diffY = entityY - playerY;
        double diffZ = entityZ - playerZ;

                           
        inputs[0] = (float) (diffX / 20.0);
        inputs[1] = (float) (diffY / 10.0);
        inputs[2] = (float) (diffZ / 20.0);

                                       
        inputs[3] = (float) (entity.getMotion().x / 2.0);
        inputs[4] = (float) (entity.getMotion().y / 2.0);
        inputs[5] = (float) (entity.getMotion().z / 2.0);

                                         
        inputs[6] = mc.player.rotationYaw / 180.0f;
        inputs[7] = mc.player.rotationPitch / 90.0f;

        return inputs;
    }
}