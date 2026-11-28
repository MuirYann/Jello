package com.mentalfrostbyte.jello.util.client.render.theme;

import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import com.mentalfrostbyte.jello.util.client.render.FontSizeAdjust;

   
                                                                     
                                                                                        
   
public class ColorHelper {
      
                                                                    
      
   public static final ColorHelper field27961 = new ColorHelper(-12871171);
      
                                  
      
   public int primaryColor;
      
                                                                                
      
   public int secondaryColor;
      
                                                                           
      
   public int tertiaryColor;
      
                                                                             
      
   public int textColor;
      
                                                                                
      
   public FontSizeAdjust field27966;
      
                                                                                     
      
   public FontSizeAdjust field27967;

      
                                                                             
                                                                                             
     
                                                       
      
   public ColorHelper(int color) {
      this(color, RenderUtil2.shiftTowardsBlack(color, 0.05F));
   }

      
                                                                          
                                                                                            
     
                                       
                                           
      
   public ColorHelper(int primary, int secondary) {
      this(primary, secondary, ClientColors.DEEP_TEAL.getColor());
   }

      
                                                                            
                                                                         
     
                                       
                                           
                                         
      
   public ColorHelper(int primary, int secondary, int tertiary) {
      this(primary, secondary, tertiary, ClientColors.LIGHT_GREYISH_BLUE.getColor());
   }

      
                                                                                  
                                                                                                        
     
                                       
                                           
                                         
                                 
      
   public ColorHelper(int primary, int secondary, int tertiary, int text) {
      this(primary, secondary, tertiary, text, FontSizeAdjust.NEGATE_AND_DIVIDE_BY_2, FontSizeAdjust.NEGATE_AND_DIVIDE_BY_2);
   }

      
                                                                                           
     
                                       
                                           
                                         
                                 
                                               
                                                
      
   public ColorHelper(int primary, int secondary, int tertiary, int text, FontSizeAdjust var5, FontSizeAdjust var6) {
      this.primaryColor = primary;
      this.secondaryColor = secondary;
      this.tertiaryColor = tertiary;
      this.textColor = text;
      this.field27966 = var5;
      this.field27967 = var6;
   }

      
                                                                                 
     
                                                   
      
   public ColorHelper(ColorHelper var1) {
      this(var1.primaryColor, var1.secondaryColor, var1.tertiaryColor, var1.textColor, var1.field27966, var1.field27967);
   }

      
                                         
     
                                  
      
   public int getSecondaryColor() {
      return ClientColors.resolve(this.secondaryColor);
   }

      
                                         
     
                                          
                                                     
      
   public ColorHelper setSecondaryColor(int var1) {
      this.secondaryColor = var1;
      return this;
   }

      
                                       
     
                                
      
   public int getPrimaryColor() {
      return ClientColors.resolve(this.primaryColor);
   }

      
                                       
     
                                           
                                                     
      
   public ColorHelper setPrimaryColor(int primary) {
      this.primaryColor = primary;
      return this;
   }

      
                                        
     
                                 
      
   public int getTertiary() {
      return ClientColors.resolve(this.tertiaryColor);
   }

      
                                        
     
                                             
                                                     
      
   public ColorHelper setTertiary(int tertiary) {
      this.tertiaryColor = tertiary;
      return this;
   }

      
                          
     
                             
      
   public int getTextColor() {
      return ClientColors.resolve(this.textColor);
   }

      
                          
     
                                      
                                                     
      
   public ColorHelper setTextColor(int color) {
      this.textColor = color;
      return this;
   }

      
                                        
     
                                           
      
   public FontSizeAdjust method19411() {
      return this.field27966;
   }

      
                                        
     
                                             
                                                     
      
   public ColorHelper method19412(FontSizeAdjust var1) {
      this.field27966 = var1;
      return this;
   }

      
                                         
     
                                            
      
   public FontSizeAdjust method19413() {
      return this.field27967;
   }

      
                                         
     
                                             
                                                     
      
   public ColorHelper method19414(FontSizeAdjust var1) {
      this.field27967 = var1;
      return this;
   }

      
                                                                                            
     
                                               
      
   @SuppressWarnings("all")
   @Override
   public ColorHelper clone() {
      return new ColorHelper(this.primaryColor, this.secondaryColor, this.tertiaryColor, this.textColor, this.field27966, this.field27967);
   }
}