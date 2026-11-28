package com.mentalfrostbyte.jello.util.game.player.rotation;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.util.game.world.EntityRayTraceResult;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.RayTraceResult;

   
                                                 
                                                       
   
public class JelloAI {
    private static final Minecraft mc = Minecraft.getInstance();

                                                     
    private static final NeuralNetwork neuralNetwork = new NeuralNetwork();
    private static final RotationManager rotationManager = new RotationManager();

                                          
    private static final TrainingManager trainingManager = new TrainingManager(neuralNetwork);
    private static final ReinforcementManager reinforcementManager =
            new ReinforcementManager(neuralNetwork, trainingManager);

                                           
    private static JelloAI instance;

                                           
    public static final float HIT_REWARD = 1.0f;
    public static final float MISS_PENALTY = -0.2f;

       
                               
       
    public static void init() {
        instance = new JelloAI();
        rotationManager.initialize();
        neuralNetwork.initialize();
        trainingManager.initialize();
        trainingManager.startTrainingThread();
    }

                                                                        

       
                                       
       
    public static void updateRotations() {
        rotationManager.updateRotations();
    }

       
                      
       
    public static float getCurrentYaw() {
        return rotationManager.getCurrentYaw();
    }

       
                        
       
    public static float getCurrentPitch() {
        return rotationManager.getCurrentPitch();
    }

       
                                                                      
       
    public static void applyServerRotation() {
        if (mc.player == null) return;

                                   
        float originalYaw = mc.player.rotationYaw;
        float originalPitch = mc.player.rotationPitch;

                                                                                           
        float serverYaw = rotationManager.getCurrentYaw();
        float serverPitch = rotationManager.getCurrentPitch();

                                                                    
        float maxYawChange = 30.0f;                            
        float maxPitchChange = 15.0f;                            

        float yawDiff = MathHelper.wrapDegrees(serverYaw - mc.player.prevRotationYaw);
        if (Math.abs(yawDiff) > maxYawChange) {
            serverYaw = mc.player.prevRotationYaw + (maxYawChange * Math.signum(yawDiff));
        }

        float pitchDiff = serverPitch - mc.player.prevRotationPitch;
        if (Math.abs(pitchDiff) > maxPitchChange) {
            serverPitch = mc.player.prevRotationPitch + (maxPitchChange * Math.signum(pitchDiff));
        }

                                  
        mc.player.rotationYaw = serverYaw;
        mc.player.rotationPitch = serverPitch;


    }

                                                                        

       
                                           
       
    public static float[] getRotationsToPosition(double x, double y, double z) {
        if (mc.player == null) return new float[2];

                                                  
        float[] inputs = getPositionInputs(x, y, z);

                                                         
        float[] rotations = neuralNetwork.predict(inputs);
        if (rotations == null || rotations.length < 2) {
            return new float[2];                                     
        }

                                                                                          
        float yawDegrees = MathHelper.wrapDegrees(rotations[0] * 180f);
        float pitchDegrees = MathHelper.clamp(rotations[1] * 90f, -90f, 90f);

        return new float[] {yawDegrees, pitchDegrees};
    }

       
                                                
       
    public static void faceBlock(BlockPos pos) {
        if (pos == null || mc.player == null) return;

                                                  
        float[] inputs = getBlockInputs(pos);

                                                         
        float[] rotations = neuralNetwork.predict(inputs);
        if (rotations == null || rotations.length < 2) {
            return;                             
        }

                                                                                          
        float yawDegrees = MathHelper.wrapDegrees(rotations[0] * 180f);
        float pitchDegrees = MathHelper.clamp(rotations[1] * 90f, -90f, 90f);

                                                   
        float[] idealRotations = calculateIdealBlockRotations(pos);
        float[] expectedOutputs = normalizeRotations(idealRotations[0], idealRotations[1]);

                                  
        trainingManager.addTrainingSample(inputs, expectedOutputs, 1.0f);

                              
        rotationManager.setTargetRotation(yawDegrees, pitchDegrees);
    }

       
                                                  
       
    public static void faceEntity(Entity entity) {
        if (entity == null || mc.player == null) return;

                                                  
        float[] inputs = getEntityInputs(entity);

                                                         
        float[] rotations = neuralNetwork.predict(inputs);
        if (rotations == null || rotations.length < 2) {
            return;                             
        }

                                                                                          
        float yawDegrees = MathHelper.wrapDegrees(rotations[0] * 180f);
        float pitchDegrees = MathHelper.clamp(rotations[1] * 90f, -90f, 90f);

                                                   
        float[] idealRotations = calculateIdealRotations(entity);
        float[] expectedOutputs = normalizeRotations(idealRotations[0], idealRotations[1]);

                                                                     
        trainingManager.addTrainingSample(inputs, expectedOutputs, 1.0f);

                              
        rotationManager.setTargetRotation(yawDegrees, pitchDegrees);
    }

                     
                                
    private static float[] getEntityInputs(Entity entity) {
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

                                                                 
                                                     
        if (inputs.length >= 10) {
            inputs[8] = (float) (mc.player.getMotion().x / 0.3);                                   
            inputs[9] = (float) (mc.player.getMotion().z / 0.3);
        }

        return inputs;
    }

    private static float[] getBlockInputs(BlockPos pos) {
        if (pos == null || mc.player == null) return new float[NeuralNetwork.INPUT_SIZE];

        float[] inputs = new float[NeuralNetwork.INPUT_SIZE];

                            
        double playerX = mc.player.getPosX();
        double playerY = mc.player.getPosY() + mc.player.getEyeHeight();
        double playerZ = mc.player.getPosZ();

        double blockX = pos.getX() + 0.5;
        double blockY = pos.getY() + 0.5;
        double blockZ = pos.getZ() + 0.5;

        double diffX = blockX - playerX;
        double diffY = blockY - playerY;
        double diffZ = blockZ - playerZ;

                           
        inputs[0] = (float) (diffX / 20.0);
        inputs[1] = (float) (diffY / 10.0);
        inputs[2] = (float) (diffZ / 20.0);

                                 
        inputs[3] = 0;
        inputs[4] = 0;
        inputs[5] = 0;

                                         
        inputs[6] = mc.player.rotationYaw / 180.0f;
        inputs[7] = mc.player.rotationPitch / 90.0f;

        return inputs;
    }

    private static float[] getPositionInputs(double targetX, double targetY, double targetZ) {
        if (mc.player == null) return new float[NeuralNetwork.INPUT_SIZE];

        float[] inputs = new float[NeuralNetwork.INPUT_SIZE];

                            
        double playerX = mc.player.getPosX();
        double playerY = mc.player.getPosY() + mc.player.getEyeHeight();
        double playerZ = mc.player.getPosZ();

        double diffX = targetX - playerX;
        double diffY = targetY - playerY;
        double diffZ = targetZ - playerZ;

                           
        inputs[0] = (float) (diffX / 20.0);
        inputs[1] = (float) (diffY / 10.0);
        inputs[2] = (float) (diffZ / 20.0);

                      
        inputs[3] = 0;
        inputs[4] = 0;
        inputs[5] = 0;

                                         
        inputs[6] = mc.player.rotationYaw / 180.0f;
        inputs[7] = mc.player.rotationPitch / 90.0f;

        return inputs;
    }

                                        
    private static float[] calculateIdealRotations(Entity entity) {
        double playerX = mc.player.getPosX();
        double playerY = mc.player.getPosY() + mc.player.getEyeHeight();
        double playerZ = mc.player.getPosZ();

                                                       
        double entityX = entity.getPosX();
        double entityY = entity.getPosY() + entity.getEyeHeight();                               
        double entityZ = entity.getPosZ();

        double diffX = entityX - playerX;
        double diffY = entityY - playerY;
        double diffZ = entityZ - playerZ;

        double dist = Math.sqrt(diffX * diffX + diffZ * diffZ);
        float idealYaw = (float) (Math.atan2(diffZ, diffX) * 180.0D / Math.PI) - 90.0F;
                                                           
        idealYaw = MathHelper.wrapDegrees(idealYaw);
        float idealPitch = (float) -(Math.atan2(diffY, dist) * 180.0D / Math.PI);

        return new float[] {idealYaw, idealPitch};
    }

    private static float[] calculateIdealBlockRotations(BlockPos pos) {
        double playerX = mc.player.getPosX();
        double playerY = mc.player.getPosY() + mc.player.getEyeHeight();
        double playerZ = mc.player.getPosZ();

        double blockX = pos.getX() + 0.5;
        double blockY = pos.getY() + 0.5;
        double blockZ = pos.getZ() + 0.5;

        double diffX = blockX - playerX;
        double diffY = blockY - playerY;
        double diffZ = blockZ - playerZ;

        double dist = Math.sqrt(diffX * diffX + diffZ * diffZ);
        float idealYaw = (float) (Math.atan2(diffZ, diffX) * 180.0D / Math.PI) - 90.0F;
                                                           
        idealYaw = MathHelper.wrapDegrees(idealYaw);
        float idealPitch = (float) -(Math.atan2(diffY, dist) * 180.0D / Math.PI);

        return new float[] {idealYaw, idealPitch};
    }

       
                                                   
       
    public static float[] normalizeRotations(float yaw, float pitch) {
                                                               
        return new float[] {
                yaw / 180.0f,                               
                pitch / 90.0f                             
        };
    }

       
                                           
       
    public static void recordHit(Entity entity, boolean wasMoving) {
        if (instance == null || entity == null || mc.player == null) return;

                                
        float currentYaw = instance.rotationManager.getCurrentYaw();
        float currentPitch = instance.rotationManager.getCurrentPitch();

                                                        
        float[] normalizedRotations = normalizeRotations(currentYaw, currentPitch);

                                               
        instance.reinforcementManager.recordHit(entity, wasMoving, normalizedRotations[0], normalizedRotations[1]);
    }

       
                             
       
    public static void recordMiss(Entity entity) {
        if (instance == null || entity == null || mc.player == null) return;

                                    
        float[] idealRotations = calculateIdealRotations(entity);

                                         
        idealRotations[0] = MathHelper.wrapDegrees(idealRotations[0]);

                                                        
        float[] normalizedRotations = normalizeRotations(idealRotations[0], idealRotations[1]);

                                     
        float[] inputs = getEntityInputs(entity);

                                                            
        float[] expectedOutputs = new float[NeuralNetwork.OUTPUT_SIZE];
        expectedOutputs[0] = normalizedRotations[0];                  
        expectedOutputs[1] = normalizedRotations[1];                    

                                                
        instance.reinforcementManager.recordMiss(entity, inputs, expectedOutputs);
    }

       
                                            
       
    public static void onTick() {
        if (mc.objectMouseOver != null && mc.objectMouseOver.getType() == RayTraceResult.Type.ENTITY) {
            Entity target = ((EntityRayTraceResult)mc.objectMouseOver).getEntity();
            if (target != null) {
                faceEntity(target);
            }
        }

                                            
        rotationManager.updateRotations();
        applyServerRotation();
    }
}