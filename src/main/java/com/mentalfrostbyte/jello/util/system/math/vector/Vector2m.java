package com.mentalfrostbyte.jello.util.system.math.vector;

   
                                                              
   
public class Vector2m {
      
                                     
      
   public final double x;

      
                                     
      
   public final double y;

      
                                                                     
     
                               
                               
      
   public Vector2m(double x, double y) {
      this.x = x;
      this.y = y;
   }

      
                                                                     
     
                               
                               
      
   public Vector2m(int x, int y) {
      this.x = x;
      this.y = y;
   }

      
                                                                     
     
                               
                               
      
   public Vector2m(float x, float y) {
      this.x = x;
      this.y = y;
   }

      
                                                            
     
                                        
      
   public Vector2m(Vector2m from) {
      this.x = from.x;
      this.y = from.y;
   }

      
                                                          
      
   public Vector2m() {
      this.x = 0.0;
      this.y = 0.0;
   }

      
                                              
     
                              
      
   public double getX() {
      return this.x;
   }

      
                                                    
     
                                      
      
   public int roundX() {
      return (int)Math.round(this.x);
   }

      
                                                                                                   
     
                                   
                                                              
      
   public Vector2m withX(double x) {
      return new Vector2m(x, this.y);
   }

      
                                                                                                   
     
                                   
                                                              
      
   public Vector2m withX(int x) {
      return new Vector2m(x, this.y);
   }

      
                                              
     
                              
      
   public double getY() {
      return this.y;
   }

      
                                                    
     
                                      
      
   public int roundY() {
      return (int)Math.round(this.y);
   }

      
                                                                                         
     
                                   
                                                            
      
   public Vector2m withY(double y) {
      return new Vector2m(this.x, y);
   }

      
                                                                                         
     
                                   
                                                            
      
   public Vector2m withY(int y) {
      return new Vector2m(this.x, y);
   }

      
                                                                          
     
                                 
                                                             
      
   public Vector2m add(Vector2m of) {
      return new Vector2m(this.x + of.x, this.y + of.y);
   }

      
                                                                                   
     
                                      
                                      
                                                                  
      
   public Vector2m add(double x, double y) {
      return new Vector2m(this.x + x, this.y + y);
   }

      
                                                                                   
     
                                      
                                      
                                                                  
      
   public Vector2m add(int x, int y) {
      return new Vector2m(this.x + (double)x, this.y + (double)y);
   }

      
                                                                           
     
                                         
                                                                  
      
   public Vector2m addAll(Vector2m... vectorsIn) {
      double x = this.x;
      double y = this.y;

      for (Vector2m vec : vectorsIn) {
         x += vec.x;
         y += vec.y;
      }

      return new Vector2m(x, y);
   }

      
                                                                             
     
                                       
                                                                         
      
   public Vector2m subtract(Vector2m vec) {
      return new Vector2m(this.x - vec.x, this.y - vec.y);
   }

      
                                                                                          
     
                                           
                                           
                                                                              
      
   public Vector2m subtract(double x, double y) {
      return new Vector2m(this.x - x, this.y - y);
   }

      
                                                                                          
     
                                           
                                           
                                                                              
      
   public Vector2m subtract(int x, int y) {
      return new Vector2m(this.x - (double)x, this.y - (double)y);
   }

      
                                                                              
     
                                              
                                                                          
      
   public Vector2m subtractAll(Vector2m... vectorsIn) {
      double x = this.x;
      double y = this.y;

      for (Vector2m vec : vectorsIn) {
         x -= vec.x;
         y -= vec.y;
      }

      return new Vector2m(x, y);
   }

      
                                                                            
     
                                          
                                                                 
      
   public Vector2m multiply(Vector2m vec) {
      return new Vector2m(this.x * vec.x, this.y * vec.y);
   }

      
                                                                                         
     
                                              
                                              
                                                                      
      
   public Vector2m multiply(double x, double y) {
      return new Vector2m(this.x * x, this.y * y);
   }

      
                                                                                         
     
                                              
                                              
                                                                      
      
   public Vector2m multiply(int x, int y) {
      return new Vector2m(this.x * (double)x, this.y * (double)y);
   }

      
                                                                             
     
                                                 
                                                                  
      
   public Vector2m multiplyAll(Vector2m... vectorsIn) {
      double x = this.x;
      double y = this.y;

      for (Vector2m vec : vectorsIn) {
         x *= vec.x;
         y *= vec.y;
      }

      return new Vector2m(x, y);
   }

      
                                                                        
     
                                                
                               
      
   public Vector2m scale(double scalar) {
      return new Vector2m(this.x * scalar, this.y * scalar);
   }

      
                                                                            
     
                                                   
                                                       
      
   public Vector2m multiply(float scalar) {
      return new Vector2m(this.x * (double)scalar, this.y * (double)scalar);
   }

      
                                                                            
     
                                                   
                                                       
      
   public Vector2m multiply(int scalar) {
      return new Vector2m(this.x * (double)scalar, this.y * (double)scalar);
   }

      
                                                                         
     
                                             
                                                                  
      
   public Vector2m divide(Vector2m vectorIn) {
      return new Vector2m(this.x / vectorIn.x, this.y / vectorIn.y);
   }

      
                                                                                      
     
                                            
                                            
                                                                       
      
   public Vector2m divide(double x, double y) {
      return new Vector2m(this.x / x, this.y / y);
   }

      
                                                                                      
     
                                            
                                            
                                                                       
      
   public Vector2m divide(int x, int y) {
      return new Vector2m(this.x / (double)x, this.y / (double)y);
   }

      
                                                                         
     
                                                 
                                                        
      
   public Vector2m divide(int scalar) {
      return new Vector2m(this.x / (double)scalar, this.y / (double)scalar);
   }

      
                                                                         
     
                                                 
                                                        
      
   public Vector2m divide(double scalar) {
      return new Vector2m(this.x / scalar, this.y / scalar);
   }

      
                                                                         
     
                                                 
                                                        
      
   public Vector2m divide(float scalar) {
      return new Vector2m(this.x / (double)scalar, this.y / (double)scalar);
   }

      
                                           
     
                                          
      
   public double magnitude() {
      return Math.sqrt(this.x * this.x + this.y * this.y);
   }

      
                                                   
     
                                                  

      
                                                   
     
                                                           
                                                                
                                                                
                                                                 
                                                                 
                                                               
      
   public Vector2m rotateAroundPoint(double angleDegrees, double centerX, double centerZ, double offsetX, double offsetZ) {
      angleDegrees = Math.toRadians(angleDegrees);
      double centeredX = this.x - centerX;
      double centeredZ = this.y - centerZ;
      double rotatedX = centeredX * Math.cos(angleDegrees) - centeredZ * Math.sin(angleDegrees);
      double rotatedY = centeredX * Math.sin(angleDegrees) + centeredZ * Math.cos(angleDegrees);
      return new Vector2m(rotatedX + centerX + offsetX, rotatedY + centerZ + offsetZ);
   }
      
                                              
                                                                                            
      
   public boolean isProportionalTo(Vector2m vectorIn) {
      if (this.x == 0.0 && this.y == 0.0) {
         return true;
      } else {
         double x = vectorIn.x;
         double y = vectorIn.y;
         if (x == 0.0 && y == 0.0) {
            return true;
         } else if (this.x == 0.0 == (x == 0.0)) {
            if (this.y == 0.0 == (y == 0.0)) {
               double var8 = x / this.x;
               if (Double.isNaN(var8)) {
                  double var10 = y / this.y;
                  if (Double.isNaN(var10)) {
                     throw new RuntimeException("This should not happen");
                  } else {
                     return vectorIn.equals(this.scale(var10));
                  }
               } else {
                  return vectorIn.equals(this.scale(var8));
               }
            } else {
               return false;
            }
         } else {
            return false;
         }
      }
   }

      
                                                           
      
   public Class8829 toClass8829() {
      return new Class8829(this);
   }

      
                                                                                         
      
   public Vector3m toVec3() {
      return new Vector3m(this.x, 0.0, this.y);
   }

      
                                                       
                                                          
      
   public Vector3m toVec3(double y) {
      return new Vector3m(this.x, y, this.y);
   }

      
                                        
                                          
      
   @Override
   public boolean equals(Object to) {
      if (!(to instanceof Vector2m other)) {
         return false;
      } else {
		  return other.x == this.x && other.y == this.y;
      }
   }

      
                                          
      
   @Override
   public int hashCode() {
      return new Double(this.x).hashCode() >> 13 ^ new Double(this.y).hashCode();
   }

      
                                               
      
   @Override
   public String toString() {
      return "(" + this.x + ", " + this.y + ")";
   }

      
                               
                                
                                                                  
      
   public static Vector2m min(Vector2m a, Vector2m b) {
      return new Vector2m(Math.min(a.x, b.x), Math.min(a.y, b.y));
   }

      
                               
                                
                                                                  
      
   public static Vector2m max(Vector2m a, Vector2m b) {
      return new Vector2m(Math.max(a.x, b.x), Math.max(a.y, b.y));
   }

   public static class Class8829 extends Vector2m {

      public Class8829(Vector2m var1) {
         super(var1);
      }

      @Override
      public boolean equals(Object to) {
         if (!(to instanceof Vector2m var4)) {
            return false;
         } else {
			 return (int)var4.x == (int)this.x && (int)var4.y == (int)this.y;
         }
      }

      @Override
      public int hashCode() {
         return Integer.valueOf((int)this.x).hashCode() >> 13 ^ Integer.valueOf((int)this.y).hashCode();
      }

      @Override
      public Class8829 toClass8829() {
         return this;
      }
   }
}
