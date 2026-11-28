package com.mentalfrostbyte.jello.util.game.player.rotation;

import com.mentalfrostbyte.Client;

import java.io.*;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

   
                                             
   
public class TrainingManager {
                    
    private static final int MAX_SAMPLES = 1000;
    private static final int BATCH_SIZE = 12;
    private Queue<TrainingSample> trainingSamples = new ConcurrentLinkedQueue<>();
    private Thread trainingThread;
    private boolean trainingThreadRunning = false;

                                                  
    private static final String TRAINING_FILE = "jelloai_training.dat";

                                  
    private final NeuralNetwork neuralNetwork;

                                                    
    public TrainingManager(NeuralNetwork sharedNetwork) {
        this.neuralNetwork = sharedNetwork;
    }

    public TrainingManager() {
        this.neuralNetwork = new NeuralNetwork();
    }

       
                                      
       
    public void initialize() {
                                                                           
        deleteTrainingDataFile();
        loadTrainingData();
    }

       
                                                 
       
    private void deleteTrainingDataFile() {
        try {
            File file = new File(Client.getInstance().file, TRAINING_FILE);
            if (file.exists()) {
                boolean deleted = file.delete();
                if (deleted) {
                    Client.logger.info("JelloAI: Deleted old training data file");
                } else {
                    Client.logger.warn("JelloAI: Failed to delete old training data file");
                }
            }
        } catch (Exception e) {
            Client.logger.error("Error deleting JelloAI training data file", e);
        }
    }

       
                            
       
    public void addTrainingSample(float[] inputs, float[] expected, float weight) {
        if (inputs.length != NeuralNetwork.INPUT_SIZE || expected.length != NeuralNetwork.OUTPUT_SIZE) {
            return;
        }

                                    
        synchronized (trainingSamples) {
            if (trainingSamples.size() >= MAX_SAMPLES) {
                trainingSamples.poll();                        
            }
            trainingSamples.add(new TrainingSample(inputs, expected, weight));
        }

                                                              
        if (trainingSamples.size() >= BATCH_SIZE) {
            trainNetwork();
        }
    }

       
                                                    
       
    private void trainNetwork() {
        if (trainingSamples.isEmpty()) return;

                                              
        TrainingSample[] samples = trainingSamples.toArray(new TrainingSample[0]);

                                                          
        for (TrainingSample sample : samples) {
            neuralNetwork.trainNetworkImmediate(
                    sample.getInputs(),
                    sample.getExpectedOutputs(),
                    sample.getWeight()
            );
        }

                                         
        trainingSamples.clear();
    }

       
                                           
       
    public void startTrainingThread() {
        if (trainingThreadRunning) return;

        trainingThreadRunning = true;
        trainingThread = new Thread(() -> {
            while (trainingThreadRunning) {
                try {
                                        
                    trainNetwork();

                                                                  
                    neuralNetwork.saveWeights();
                    saveTrainingData();

                                                         
                    Thread.sleep(30000);                          
                } catch (Exception e) {
                    Client.logger.error("Error in JelloAI training thread", e);
                }
            }
        });

        trainingThread.setDaemon(true);
        trainingThread.start();
    }

       
                               
       
    public void stopTrainingThread() {
        trainingThreadRunning = false;
        if (trainingThread != null) {
            trainingThread.interrupt();
        }
    }

       
                                 
       
    private void saveTrainingData() {
        try {
            File file = new File(Client.getInstance().file, TRAINING_FILE);
            ObjectOutputStream out = new ObjectOutputStream(new FileOutputStream(file));

                                                
            TrainingSample[] samples = trainingSamples.toArray(new TrainingSample[0]);
            out.writeObject(samples);

            out.close();
        } catch (Exception e) {
            Client.logger.error("Error saving JelloAI training data", e);
        }
    }

       
                                   
       
    private void loadTrainingData() {
        try {
            File file = new File(Client.getInstance().file, TRAINING_FILE);
            if (!file.exists()) return;

            ObjectInputStream in = new ObjectInputStream(new FileInputStream(file));

                                            
            TrainingSample[] samples = (TrainingSample[]) in.readObject();
            for (TrainingSample sample : samples) {
                trainingSamples.add(sample);
            }

            in.close();
        } catch (Exception e) {
            Client.logger.error("Error loading JelloAI training data", e);
        }
    }

       
                                       
       
    public static class TrainingSample implements Serializable {
        private static final long serialVersionUID = 1L;

        private float[] inputs;
        private float[] expected;
        private float weight;

        public TrainingSample(float[] inputs, float[] expected, float weight) {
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