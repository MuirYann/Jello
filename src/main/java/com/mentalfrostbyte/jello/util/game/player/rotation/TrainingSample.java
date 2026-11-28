package com.mentalfrostbyte.jello.util.game.player.rotation;

import java.io.Serializable;

   
                                                             
   
public class TrainingSample implements Serializable {
                                                 
    private static final long serialVersionUID = 1L;

    private float[] inputs;
    private float[] expectedOutputs;
    private float weight;

       
                                   
      
                                                            
                                                        
                                                                                   
       
    public TrainingSample(float[] inputs, float[] expectedOutputs, float weight) {
        this.inputs = inputs;
        this.expectedOutputs = expectedOutputs;
        this.weight = weight;
    }

       
                                                              
      
                                                            
                                                        
       
    public TrainingSample(float[] inputs, float[] expectedOutputs) {
        this(inputs, expectedOutputs, 1.0f);
    }

       
                           
       
    public float[] getInputs() {
        return inputs;
    }

       
                                     
       
    public float[] getExpectedOutputs() {
        return expectedOutputs;
    }

       
                                               
       
    public float getWeight() {
        return weight;
    }

       
                                               
       
    public void setWeight(float weight) {
        this.weight = weight;
    }
}