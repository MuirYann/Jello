package com.mentalfrostbyte.jello.gui.base.interfaces;

   
                                             
   
public interface IGuiEventListener {

       
                                        
      
                                                 
       
    void charTyped(char typed);

       
                                    
      
                                                    
       
    void keyPressed(int keyCode);

       
                                             
      
                                                         
                                                         
                                                                   
                                                              
       
   boolean onClick(int mouseX, int mouseY, int mouseButton);

   void onClick2(int mouseX, int mouseY, int mouseButton);

   void onClick3(int mouseX, int mouseY, int mouseButton);

       
                                           
      
                                              
       
   void onScroll(float scroll);
}
