package com.mentalfrostbyte.jello.util.game.player.rotation;

import com.mentalfrostbyte.Client;

import java.io.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

   
                                            
   
public class NeuralNetwork {
    private static final Random random = new Random();

                                
    public static final int INPUT_SIZE = 8;
    public static final int HIDDEN_SIZE = 16;
    public static final int OUTPUT_SIZE = 2;

                             
    private float[][] weightsInputToHidden = new float[INPUT_SIZE][HIDDEN_SIZE];
    private float[][] weightsHiddenToOutput = new float[HIDDEN_SIZE][OUTPUT_SIZE];

             
    private float[] hiddenBiases = new float[HIDDEN_SIZE];
    private float[] outputBiases = new float[OUTPUT_SIZE];

                          
    private static final float LEARNING_RATE = 0.03f;                         
    private static final float MOMENTUM = 0.7f;

                                             
    private float[][] prevDeltaInputHidden = new float[INPUT_SIZE][HIDDEN_SIZE];
    private float[][] prevDeltaHiddenOutput = new float[HIDDEN_SIZE][OUTPUT_SIZE];

                     
    private List<TrainingSample> batchSamples = new ArrayList<>();
    private static final int BATCH_SIZE = 12;
    private static final int EPOCHS_PER_BATCH = 15;

                                                       
    private static final String WEIGHTS_FILE = "jelloai_weights.dat";

                                     
    private int trainingCounter = 0;
    private static final int SAVE_INTERVAL = 50;

                                      
    private boolean initialized = false;

       
                                    
       
    public void initialize() {
                                       
        if (!loadWeights()) {
                                                              
            initializeRandomWeights();
        }
        initialized = true;
    }

       
                                                  
       
    private void initializeRandomWeights() {
        for (int i = 0; i < INPUT_SIZE; i++) {
            for (int j = 0; j < HIDDEN_SIZE; j++) {
                weightsInputToHidden[i][j] = (random.nextFloat() - 0.5f) * 0.1f;
                prevDeltaInputHidden[i][j] = 0;
            }
        }

        for (int i = 0; i < HIDDEN_SIZE; i++) {
            hiddenBiases[i] = (random.nextFloat() - 0.5f) * 0.1f;

            for (int j = 0; j < OUTPUT_SIZE; j++) {
                weightsHiddenToOutput[i][j] = (random.nextFloat() - 0.5f) * 0.1f;
                prevDeltaHiddenOutput[i][j] = 0;
            }
        }

        for (int i = 0; i < OUTPUT_SIZE; i++) {
            outputBiases[i] = (random.nextFloat() - 0.5f) * 0.1f;
        }
    }

       
                                      
       
    public boolean isInitialized() {
        return initialized;
    }

                                                      
    private int sampleCount = 0;
    private static final int CONFIDENCE_THRESHOLD = 100;                                      

       
                                          
       
    public float getConfidence() {
        if (!initialized) return 0.0f;

                                                                
        return Math.min(1.0f, (float)sampleCount / CONFIDENCE_THRESHOLD);
    }

       
                                
       
    public void addToBatch(float[] inputs, float[] expected, float weight) {
        if (batchSamples.size() >= BATCH_SIZE) {
            trainBatch();
        }

        batchSamples.add(new TrainingSample(inputs, expected, weight));
    }

       
                                 
       
    public void trainBatch() {
        if (batchSamples.isEmpty()) return;

        float totalError = 0;

                                                 
        for (int epoch = 0; epoch < EPOCHS_PER_BATCH; epoch++) {
                                                
            Collections.shuffle(batchSamples);

            for (TrainingSample sample : batchSamples) {
                totalError += trainNetworkImmediate(
                        sample.inputs, sample.expected, sample.weight);
            }
        }

                            
        Client.logger.info("JelloAI: Batch training completed, average error: " +
                (totalError / (batchSamples.size() * EPOCHS_PER_BATCH)));

                                     
        batchSamples.clear();
    }

       
                                                              
       
    public float trainNetworkImmediate(float[] inputs, float[] expectedOutputs, float weight) {
                                                              
        sampleCount++;

                                                                     
        boolean pushAway = weight < 0;
        float absWeight = Math.abs(weight);

                       
        float[] hiddenOutputs = new float[HIDDEN_SIZE];
        for (int i = 0; i < HIDDEN_SIZE; i++) {
            float sum = hiddenBiases[i];
            for (int j = 0; j < INPUT_SIZE; j++) {
                sum += inputs[j] * weightsInputToHidden[j][i];
            }
            hiddenOutputs[i] = sigmoid(sum);
        }

        float[] outputs = new float[OUTPUT_SIZE];
        for (int i = 0; i < OUTPUT_SIZE; i++) {
            float sum = outputBiases[i];
            for (int j = 0; j < HIDDEN_SIZE; j++) {
                sum += hiddenOutputs[j] * weightsHiddenToOutput[j][i];
            }
            outputs[i] = tanh(sum);                   
        }

                                                  
        Client.logger.info("JelloAI Training - Expected: [" +
                expectedOutputs[0] + ", " + expectedOutputs[1] + "], Predicted: [" +
                outputs[0] + ", " + outputs[1] + "], Weight: " + weight);

                          
        float totalError = 0;
        float[] outputErrors = new float[OUTPUT_SIZE];

        for (int i = 0; i < OUTPUT_SIZE; i++) {
            float error = expectedOutputs[i] - outputs[i];

                                                                           
            if (pushAway) {
                error = -error;
            }

            outputErrors[i] = error * tanhDerivative(outputs[i]) * absWeight;
            totalError += error * error;
        }

                             
        float[] hiddenErrors = new float[HIDDEN_SIZE];
        for (int i = 0; i < HIDDEN_SIZE; i++) {
            float error = 0;
            for (int j = 0; j < OUTPUT_SIZE; j++) {
                error += outputErrors[j] * weightsHiddenToOutput[i][j];
            }
            hiddenErrors[i] = error * sigmoidDerivative(hiddenOutputs[i]);
        }

                                                  
                                   
        for (int i = 0; i < HIDDEN_SIZE; i++) {
            for (int j = 0; j < OUTPUT_SIZE; j++) {
                float delta = LEARNING_RATE * outputErrors[j] * hiddenOutputs[i] + MOMENTUM * prevDeltaHiddenOutput[i][j];
                weightsHiddenToOutput[i][j] += delta;
                prevDeltaHiddenOutput[i][j] = delta;
            }
        }

                        
        for (int i = 0; i < OUTPUT_SIZE; i++) {
            outputBiases[i] += LEARNING_RATE * outputErrors[i];
        }

                                  
        for (int i = 0; i < INPUT_SIZE; i++) {
            for (int j = 0; j < HIDDEN_SIZE; j++) {
                float delta = LEARNING_RATE * hiddenErrors[j] * inputs[i] + MOMENTUM * prevDeltaInputHidden[i][j];
                weightsInputToHidden[i][j] += delta;
                prevDeltaInputHidden[i][j] = delta;
            }
        }

                        
        for (int i = 0; i < HIDDEN_SIZE; i++) {
            hiddenBiases[i] += LEARNING_RATE * hiddenErrors[i];
        }

                                         
        trainingCounter++;
        if (trainingCounter >= SAVE_INTERVAL) {
            saveWeights();
            trainingCounter = 0;
        }

        return totalError;
    }

       
                                          
       
    public void saveWeights() {
        try {
            File file = new File(Client.getInstance().file, WEIGHTS_FILE);
            DataOutputStream out = new DataOutputStream(new FileOutputStream(file));

                                           
            for (int i = 0; i < INPUT_SIZE; i++) {
                for (int j = 0; j < HIDDEN_SIZE; j++) {
                    out.writeFloat(weightsInputToHidden[i][j]);
                }
            }

                                 
            for (int i = 0; i < HIDDEN_SIZE; i++) {
                out.writeFloat(hiddenBiases[i]);
            }

                                            
            for (int i = 0; i < HIDDEN_SIZE; i++) {
                for (int j = 0; j < OUTPUT_SIZE; j++) {
                    out.writeFloat(weightsHiddenToOutput[i][j]);
                }
            }

                                 
            for (int i = 0; i < OUTPUT_SIZE; i++) {
                out.writeFloat(outputBiases[i]);
            }

            out.close();
            Client.logger.info("JelloAI: Saved neural network weights");
        } catch (Exception e) {
            Client.logger.error("Error saving JelloAI weights", e);
        }
    }

       
                                            
       
    private boolean loadWeights() {
        try {
            File file = new File(Client.getInstance().file, WEIGHTS_FILE);
            if (!file.exists()) return false;

            DataInputStream in = new DataInputStream(new FileInputStream(file));

                                           
            for (int i = 0; i < INPUT_SIZE; i++) {
                for (int j = 0; j < HIDDEN_SIZE; j++) {
                    weightsInputToHidden[i][j] = in.readFloat();
                }
            }

                                 
            for (int i = 0; i < HIDDEN_SIZE; i++) {
                hiddenBiases[i] = in.readFloat();
            }

                                            
            for (int i = 0; i < HIDDEN_SIZE; i++) {
                for (int j = 0; j < OUTPUT_SIZE; j++) {
                    weightsHiddenToOutput[i][j] = in.readFloat();
                }
            }

                                 
            for (int i = 0; i < OUTPUT_SIZE; i++) {
                outputBiases[i] = in.readFloat();
            }

            in.close();
            Client.logger.info("JelloAI: Loaded neural network weights");
            return true;
        } catch (Exception e) {
            Client.logger.error("Error loading JelloAI weights", e);
            return false;
        }
    }

                     
    private float sigmoid(float x) {
        return (float) (1.0 / (1.0 + Math.exp(-x)));
    }

    private float sigmoidDerivative(float x) {
        return x * (1 - x);
    }

                                                               
    private float tanh(float x) {
        return (float) Math.tanh(x);
    }

                                             
    private float tanhDerivative(float x) {
        return 1 - x * x;
    }

    private void shuffleArray(Object[] array) {
        for (int i = array.length - 1; i > 0; i--) {
            int index = random.nextInt(i + 1);
            Object temp = array[index];
            array[index] = array[i];
            array[i] = temp;
        }
    }

       
                                                                           
       
    public void trainNetwork(TrainingSample[] samples) {
        if (samples.length == 0) return;

                                                             
        sampleCount += samples.length;

                                              
        shuffleArray(samples);

                                    
        for (int epoch = 0; epoch < 3; epoch++) {
            for (TrainingSample sample : samples) {
                float[] inputs = sample.getInputs();
                float[] expectedOutputs = sample.getExpectedOutputs();
                float weight = sample.getWeight();

                                                                    
                trainNetworkImmediate(inputs, expectedOutputs, weight);
            }
        }

                                            
        saveWeights();
    }

       
                                       
       
    public float[] predict(float[] inputs) {
        if (!initialized) {
            return new float[OUTPUT_SIZE];                                   
        }

                       
        float[] hiddenOutputs = new float[HIDDEN_SIZE];
        for (int i = 0; i < HIDDEN_SIZE; i++) {
            float sum = hiddenBiases[i];
            for (int j = 0; j < INPUT_SIZE; j++) {
                sum += inputs[j] * weightsInputToHidden[j][i];
            }
            hiddenOutputs[i] = sigmoid(sum);
        }

                       
        float[] outputs = new float[OUTPUT_SIZE];
        for (int i = 0; i < OUTPUT_SIZE; i++) {
            float sum = outputBiases[i];
            for (int j = 0; j < HIDDEN_SIZE; j++) {
                sum += hiddenOutputs[j] * weightsHiddenToOutput[j][i];
            }
            outputs[i] = tanh(sum);                         
        }

        return outputs;
    }

       
                                             
       
    private static class TrainingSample {
        float[] inputs;
        float[] expected;
        float weight;

        TrainingSample(float[] inputs, float[] expected, float weight) {
            this.inputs = inputs;
            this.expected = expected;
            this.weight = weight;
        }

        public float[] getInputs() {
            return inputs;
        }

        public float[] getExpectedOutputs() {
            return expected;
        }

        public float getWeight() {
            return weight;
        }
    }
}