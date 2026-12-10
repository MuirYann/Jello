package com.mentalfrostbyte.jello.gui.impl.jello.ingame.client;

import com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.store.StoreLayout;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.client.render.text.FontSpec;
import com.mentalfrostbyte.jello.util.client.render.text.TextLayout;
import com.mentalfrostbyte.jello.util.client.render.text.TextLayouts;
import com.mentalfrostbyte.jello.util.client.render.text.TextRenderer;
import com.mentalfrostbyte.jello.util.client.render.ui.UiDrawContext;
import com.mentalfrostbyte.jello.util.client.render.ui.UiPrimitives;
import com.mentalfrostbyte.jello.util.client.render.ui.UiRect;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;

import java.io.InputStream;
import java.awt.Font;
import java.util.function.BiConsumer;

/** The light Jello app window. Geometry, type measurement and pointer regions use logical pixels. */
public final class ClientAppChrome {
    public static final int PANEL=0xFFFEFEFE, SIDEBAR=0xFFF3F6FA, RAISED=0xFFF5F8FC,
            FIELD=0xFFEBF0F7, HOVER=0xFFE1EBF8, TEXT=0xFF293C50, MUTED=0xFF64788F,
            QUIET=0xFF75869A, ACCENT=0xFF508CDE, ACCENT_HOVER=0xFF3979CD,
            TINT=0xFFE4EEFC, INK=0xFFFFFFFF, BORDER=0xFFDCE5EF, DANGER=0xFFBE4E60;
    public enum Section { CONTENT, CHAT, SCRIPTS, RECORDING }
    private ClientAppChrome() { }

    public static void window(StoreLayout layout) {
        UiPrimitives.shadow(0,0,layout.width(),layout.height(),14,18,0,0x350C2440);
        rect(0,0,layout.width(),layout.height(),14,PANEL);
        UiPrimitives.stroke(.5F,.5F,layout.width()-1,layout.height()-1,14,1,BORDER);
    }

    public static void sidebar(StoreLayout layout, Section selected, String user, String version,
                               double mouseX, double mouseY, BiConsumer<UiRect,Section> register) {
        int sw=layout.sidebar(),height=layout.height();
        rect(1,1,sw-1,height-2,13,SIDEBAR);rect(sw-14,1,14,height-2,0,SIDEBAR);
        rect(sw,16,1,height-32,0,BORDER);
        if(layout.iconSidebar()) RenderUtil.drawString(ResourceRegistry.JelloMediumFont25,22,25,"J",ACCENT);
        else {
            RenderUtil.drawString(ResourceRegistry.JelloMediumFont40,22,21,"Jello",TEXT);
            text("Client",24,70,14,MUTED);
        }
        String[] names={"Content","Chat","Scripts","Recording"};
        String[] icons={"search","chat","code","record"};
        for(int i=0;i<Section.values().length;i++) {
            Section section=Section.values()[i];float row=36;
            float y=(height<440?94:119)+i*44;
            UiRect box=new UiRect(10,y,sw-20,row);boolean hot=box.contains(mouseX,mouseY);
            boolean active=section==selected;
            if(active||hot)rect(10,y,sw-20,row,7,active?TINT:HOVER);
            if(active)rect(10,y+10,3,row-20,1.5F,ACCENT);
            int color=active?ACCENT:hot?TEXT:MUTED;
            icon(icons[i],layout.iconSidebar()?24:22,y+(row-16)/2,16,color);
            if(!layout.iconSidebar())text(names[i],48,y+(row-height(16))/2,16,color);
            register.accept(box,section);
        }
        if(height<330)return;
        float accountY=height-60;
        rect(16,accountY-16,sw-32,1,0,BORDER);
        rect(layout.iconSidebar()?18:20,accountY,28,28,14,TINT);
        icon("user",layout.iconSidebar()?25:27,accountY+7,14,ACCENT);
        if(!layout.iconSidebar()) {
            text(fit(user,14,sw-65),58,accountY-1,14,TEXT);
            text(fit(version,9,sw-65),58,accountY+19,9,QUIET);
        }
    }

    /** Small legacy size tokens are lifted to legible Jello body/caption sizes. */
    private static int fontSize(int size) { return size<10?12:size<=12?14:size; }
    private static final class Fonts {
        private static final FontSpec LIGHT=loadLight();
        private static FontSpec loadLight() {
            try(InputStream input=ClientAppChrome.class.getResourceAsStream(
                    "/assets/minecraft/com/mentalfrostbyte/gui/resources/font/helvetica-neue-light.ttf")) {
                if(input!=null)return FontSpec.of(Font.createFont(Font.TRUETYPE_FONT,input));
            } catch(Exception ignored) { }
            return FontSpec.of(new Font(Font.SANS_SERIF,Font.PLAIN,14));
        }
    }
    public static TextLayout layoutText(String value,int size) {
        return TextLayouts.layout(Fonts.LIGHT.withSize(fontSize(size)),value==null?"":value);
    }
    public static int width(String value,int size) { return Math.round(layoutText(value,size).getAdvance()); }
    public static int height(int size) { return Math.round(layoutText("",size).getHeight()); }
    public static int lineHeight(int size) { return Math.round(layoutText("",size).getLineHeight()); }
    public static void rect(float x,float y,float w,float h,float r,int color) {
        if(w>0&&h>0&&(color>>>24)!=0)UiPrimitives.roundedRect(x,y,w,h,r,color);
    }
    public static void text(String value,float x,float y,int size,int color) { TextRenderer.draw(layoutText(value,size),x,y,color); }
    public static void centered(String value,float x,float y,float w,float h,int size,int color) {
        text(value,x+(w-width(value,size))/2,y+(h-height(size))/2,size,color);
    }
    public static String fit(String value,int size,int width) {
        if(value==null||width<=0)return "";
        if(width(value,size)<=width)return value;
        if(width("…",size)>width)return "";
        String result=value;while(!result.isEmpty()&&width(result+"…",size)>width)
            result=result.substring(0,result.offsetByCodePoints(result.length(),-1));return result+"…";
    }
    public static void line(float x1,float y1,float x2,float y2,float thickness,int color) {
        float length=(float)Math.hypot(x2-x1,y2-y1);if(length<.01F)return;
        try(UiDrawContext.Scope ignored=UiDrawContext.current().push()) {
            UiDrawContext.current().translate(x1,y1);UiDrawContext.current().rotate(Math.atan2(y2-y1,x2-x1));
            rect(0,-thickness/2,length,thickness,thickness/2,color);
        }
    }
    public static void icon(String name,float x,float y,float size,int color) {
        switch(name) {
            case "search" -> {UiPrimitives.stroke(x+1,y+1,size*.61F,size*.61F,size*.31F,1.3F,color);line(x+size*.62F,y+size*.62F,x+size*.96F,y+size*.96F,1.4F,color);}
            case "back","left" -> {line(x+3,y+size/2,x+size-2,y+size/2,1.4F,color);line(x+3,y+size/2,x+8,y+3,1.4F,color);line(x+3,y+size/2,x+8,y+size-3,1.4F,color);}
            case "close" -> {line(x+3,y+3,x+size-3,y+size-3,1.4F,color);line(x+3,y+size-3,x+size-3,y+3,1.4F,color);}
            case "chat" -> {UiPrimitives.stroke(x,y,size,size*.72F,3,1.2F,color);line(x+size*.3F,y+size*.72F,x+size*.2F,y+size,1.2F,color);}
            case "code" -> {line(x+5,y+2,x+1,y+size/2,1.2F,color);line(x+1,y+size/2,x+5,y+size-2,1.2F,color);line(x+size-5,y+2,x+size-1,y+size/2,1.2F,color);line(x+size-1,y+size/2,x+size-5,y+size-2,1.2F,color);}
            case "record" -> {UiPrimitives.stroke(x,y,size,size,4,1.2F,color);rect(x+size*.35F,y+size*.35F,size*.3F,size*.3F,2,color);}
            case "user" -> {rect(x+size*.3F,y,size*.4F,size*.4F,size*.2F,color);rect(x+size*.12F,y+size*.54F,size*.76F,size*.42F,size*.2F,color);}
            case "settings" -> {
                UiPrimitives.stroke(x+size*.2F,y+size*.2F,size*.6F,size*.6F,size*.3F,1.2F,color);
                UiPrimitives.stroke(x+size*.39F,y+size*.39F,size*.22F,size*.22F,size*.11F,1.1F,color);
                for(int i=0;i<8;i++) {
                    double angle=i*Math.PI/4;
                    line(x+size*(.5F+.3F*(float)Math.cos(angle)),y+size*(.5F+.3F*(float)Math.sin(angle)),
                            x+size*(.5F+.46F*(float)Math.cos(angle)),y+size*(.5F+.46F*(float)Math.sin(angle)),1.4F,color);
                }
            }
            case "play" -> {line(x+4,y+2,x+size-3,y+size/2,1.7F,color);line(x+size-3,y+size/2,x+4,y+size-2,1.7F,color);line(x+4,y+size-2,x+4,y+2,1.7F,color);}
            case "pause" -> {rect(x+4,y+3,3,size-6,1,color);rect(x+size-7,y+3,3,size-6,1,color);}
            case "kill" -> {line(x+2,y+2,x+size-2,y+size-2,1.5F,color);line(x+size-2,y+2,x+2,y+size-2,1.5F,color);line(x+1,y+size-5,x+5,y+size-1,1.5F,color);}
            default -> {UiPrimitives.stroke(x,y,size,size,3,1.2F,color);}
        }
    }
}
