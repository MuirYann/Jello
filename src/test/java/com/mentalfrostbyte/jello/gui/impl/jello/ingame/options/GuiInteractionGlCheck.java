package com.mentalfrostbyte.jello.gui.impl.jello.ingame.options;

import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.gui.base.animations.FrameClock;
import com.mentalfrostbyte.jello.gui.base.elements.impl.Checkbox;
import com.mentalfrostbyte.jello.gui.combined.AnimatedIconPanel;
import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.gui.impl.jello.buttons.ScrollableContentPanel;
import com.mentalfrostbyte.jello.managers.WaypointsManager;
import com.mentalfrostbyte.jello.util.client.render.Resources;
import com.mentalfrostbyte.jello.util.client.render.SigmaFont;
import com.mentalfrostbyte.jello.util.client.render.theme.ColorHelper;
import com.mentalfrostbyte.jello.util.client.render.ui.*;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.util.math.vector.Vector3i;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.*;
import org.lwjgl.opengl.*;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.lang.reflect.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/** Real GUI controls in a hidden GL context. Uses synthetic waypoints and never writes a user map. */
public final class GuiInteractionGlCheck {
    private static final String STORE="com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.store.StoreCanvasGlCheck";
    private static final Path OUTPUT=Path.of("target","ui-interaction-gl-check");
    private static final AtomicLong CLOCK=new AtomicLong();
    private static int assertions;
    private static long window;
    private static Object fixture;
    public static void main(String[] args) throws Exception {
        Files.createDirectories(OUTPUT);GLFWErrorCallback errors=GLFWErrorCallback.createPrint(System.err);errors.set();
        try {
            require(GLFW.glfwInit(),"GLFW initializes");GLFW.glfwDefaultWindowHints();GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE,GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR,3);GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR,2);GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE,GLFW.GLFW_OPENGL_COMPAT_PROFILE);
            window=GLFW.glfwCreateWindow(32,32,"Jello isolated input regression",0,0);require(window!=0,"hidden GL window");
            GLFW.glfwMakeContextCurrent(window);GL.createCapabilities();RenderSystem.initRenderThread();
            field(Class.forName(STORE),"window").setLong(null,window);fixture=construct(Class.forName(STORE+"$Fixture"));
            FrameClock.setTimeSource(CLOCK::get);FrameClock.beginFrame();
            checkbox();draggingAndScroll();
            for(double dpi:new double[]{1,1.5,2})for(float scale:new float[]{.82F,1,1.06F}) {
                trash("Maps",850,550,75,62,dpi,scale);
                trash("ToGo",760,620,34,38,dpi,scale);
            }
            require(UiDrawContext.current()==null,"no leaked UI context");require(GL11.glGetError()==0,"no final GL errors");
            String report="PASSED: "+assertions+" production GUI input/paint assertions\nMaps and ToGo shared sidebar: native 22x26 sprite in 32x32 backing, animated local target and release position; DPI100/150/200 at opening scale82/100/106%.\nChecked/unchecked initialization and rapid reversal; transformed drag anchor; minimum scrollbar thumb half/end mapping; empty and shortened content recovery; per-frame fade consumption.\nOpenGL: "+GL11.glGetString(GL11.GL_VERSION)+"\nRenderer: "+GL11.glGetString(GL11.GL_RENDERER)+"\n";
            Files.writeString(OUTPUT.resolve("report.txt"),report);System.out.print(report);
        } finally {
            FrameClock.resetTimeSource();if(fixture!=null)((AutoCloseable)fixture).close();
            if(window!=0){SigmaFont.cleanup();UiShapeRenderer.cleanup();GLFW.glfwDestroyWindow(window);}GLFW.glfwTerminate();GLFW.glfwSetErrorCallback(null);errors.free();
        }
    }
    private static void checkbox() throws Exception {
        try(Scene s=new Scene(420,300,1,1)) {
            Checkbox box=new Checkbox(s.root,"test-check",80,80,24,24);s.root.addToList(box);int[] calls={0};box.onPress(source->calls[0]++);
            require(!box.method13703()&&box.field21370.calcPercent()==0,"unchecked constructor has no checked flash");
            s.frame(-100,-100);int off=s.pixelLocal(90,90);
            box.method13705(true,true);require(calls[0]==1&&box.method13703(),"setting checked dispatches once");
            s.advance(45);float p=box.field21370.calcPercent();require(p>.45F&&p<.55F,"check animation advances toward selected state");
            box.method13705(false,true);near(p,box.field21370.calcPercent(),.0001,"checkbox reversal is continuous");
            s.advance(70);require(box.field21370.calcPercent()==0&&!box.method13703(),"uncheck returns to empty state");
            box.method13705(true,false);s.advance(100);s.frame(-100,-100);int on=s.pixelLocal(90,90);
            require(on!=off,"checked and unchecked paint differ");require(calls[0]==2,"silent synchronization does not dispatch");
            s.capture("checkbox-selected.png");
        }
    }
    private static void draggingAndScroll() throws Exception {
        try(Scene s=new Scene(1000,760,1.5,.82F)) {
            Node parent=new Node(s.root,"offset-parent",120,90,650,500);parent.method13279(.9F,.86F);s.root.addToList(parent);
            AnimatedIconPanel panel=new AnimatedIconPanel(parent,"drag",40,45,130,50,true);panel.field20886=true;parent.addToList(panel);
            int[] a=point(panel,30,20);panel.updatePanelDimensions(a[0],a[1]);panel.onClick(a[0],a[1],0);panel.updatePanelDimensions(a[0],a[1]);
            var transform=parent.getChildrenScreenTransform();int[] b={(int)Math.round(a[0]+transform.m00()*80),(int)Math.round(a[1]+transform.m11()*55)};
            panel.updatePanelDimensions(b[0],b[1]);near(120,panel.xA,1.1,"drag x follows inverse parent transform");near(100,panel.yA,1.1,"drag y follows inverse parent transform");panel.onClick2(b[0],b[1],0);
            ScrollableContentPanel scroll=new ScrollableContentPanel(parent,"scroll",240,40,200,140);parent.addToList(scroll);scroll.buttonList.method13260().clear();scroll.buttonList.setHeightA(3000);scroll.buttonList.setWidthA(180);
            s.frame(-100,-100);var thumb=scroll.scrollBar.field20796;int travel=scroll.scrollBar.heightA-thumb.heightA;
            require(thumb.heightA==20&&travel>0,"long content uses the minimum thumb");
            a=point(thumb,thumb.widthA/2.0,thumb.heightA/2.0);thumb.onClick(a[0],a[1],0);thumb.updatePanelDimensions(a[0],a[1]);
            int[] halfway=point(scroll.scrollBar,thumb.widthA/2.0,travel/2.0+thumb.heightA/2.0);
            thumb.updatePanelDimensions(halfway[0],halfway[1]);near((3000-140)/2.0,scroll.scrollBar.offset,28,"minimum thumb midpoint maps to half the content travel");
            int[] bottom=point(scroll.scrollBar,thumb.widthA/2.0,travel+thumb.heightA/2.0);thumb.updatePanelDimensions(bottom[0],bottom[1]);
            require(scroll.scrollBar.offset==2860,"thumb bottom reaches the exact final content row");thumb.onClick2(bottom[0],bottom[1],0);
            scroll.buttonList.setHeightA(50);s.frame(-100,-100);require(scroll.scrollBar.offset==0&&scroll.buttonList.yA==0,"shortened content clears stale scroll offset immediately");
            scroll.buttonList.setHeightA(0);s.frame(-100,-100);require(scroll.scrollBar.offset==0&&!scroll.scrollBar.isSelfVisible(),"empty content remains at zero offset with no scrollbar");
            scroll.buttonList.setHeightA(3000);scroll.scrollBar.field20794=0;scroll.scrollBar.field20797.reset();scroll.scrollBar.field20797.start();
            s.advance(100);scroll.updatePanelDimensions(-100,-100);float fade=scroll.scrollBar.field20794;require(fade>0&&fade<=.31F,"scrollbar fade consumes elapsed frame time");
            scroll.updatePanelDimensions(-100,-100);near(fade,scroll.scrollBar.field20794,.0001,"duplicate layout pass does not advance fade twice");
        }
    }
    private static void trash(String name,int width,int height,int x,int y,double dpi,float scale) throws Exception {
        try(Scene s=new Scene(1050,800,dpi,scale)) {
            TestWaypoints saved=new TestWaypoints();Client.getInstance().waypointsManager=saved;
            Node map=new Node(s.root,name,x,y,width,height);s.root.addToList(map);
            WaypointList list=new WaypointList(map,"waypoints",0,65,260,height-65);map.addToList(list);
            s.frame(-100,-100);list.field21211.updateStartTime(1);s.paint();
            require(Resources.trashcanPNG.getImageWidth()==22&&Resources.trashcanPNG.getImageHeight()==26,"native trash sprite is 22 by 26");
            require(Resources.trashcanPNG.getTextureWidth()>22&&Resources.trashcanPNG.getTextureHeight()>26,"sprite has padded backing dimensions");
            UiRect target=WaypointTrashTarget.bounds(260,height-65,1),icon=WaypointTrashTarget.icon(target);
            int[] center=point(list,icon.x()+icon.width()/2,icon.y()+icon.height()/2);
            var local=list.screenToLocal(center[0],center[1]);require(WaypointTrashTarget.contains(260,height-65,1,local.x(),local.y()),name+" visible icon center is inside local drop target");
            int[] solid=point(list,icon.x()+3,icon.y()+9);require(s.darkPixel(solid[0],solid[1]),name+" trash pixels include sidebar y origin at DPI"+dpi+" scale"+scale);
            int[] old=point(list,icon.x()+3,icon.y()+9-65);require(!s.darkPixel(old[0],old[1]),name+" old shifted icon location is empty");
            int[] nativeRight=point(list,icon.x()+20,icon.y()+4);require(s.darkPixel(nativeRight[0],nativeRight[1]),name+" native source crop excludes transparent backing padding");
            if(dpi==1.5&&scale==.82F)s.capture(name.toLowerCase(Locale.ROOT)+"-trash-dpi150-opening82.png");
            // Exercise release-driven deletion through the production list, including a redraw between press/release.
            list.addWaypoint("First",new Vector3i(1,64,1),0xFF55AADD);list.addWaypoint("Second",new Vector3i(2,64,2),0xFF55DDAA);s.frame(-100,-100);
            Waypoint row=(Waypoint)list.buttonList.getChildren().get(1);row.field20886=true;
            int[] press=point(row,row.widthA-30,30);row.onClick(press[0],press[1],0);s.frame(press[0],press[1]);s.frame(press[0],press[1]);
            require(row.method13216(),"waypoint drag starts on the reorder handle");list.field21211.updateStartTime(1);
            s.frame(center[0],center[1]);require(list.field21212,name+" real drop hover matches the drawn icon");require(saved.saves==0,"dragging does not persist order every frame");
            if(dpi==1.5&&scale==.82F)s.capture(name.toLowerCase(Locale.ROOT)+"-trash-dpi150-opening82.png");
            int savesBefore=0;
            if(dpi==1&&scale==1) {
                int[] outside=point(list,target.right()+30,target.y()+20);
                list.onClick2(outside[0],outside[1],0);s.frame(outside[0],outside[1]);
                require(row.field21290.getDirection()==com.mentalfrostbyte.jello.gui.base.animations.Animation.Direction.BACKWARDS,
                        name+" release outside the target cancels a stale highlighted hover");
                // The cancelled row is still sliding back to its slot; aim after it settles.
                for(int i=0;i<36;i++)s.frame(-100,-100);
                press=point(row,row.widthA-30,30);s.frame(press[0],press[1]);row.onClick(press[0],press[1],0);s.frame(press[0],press[1]);s.frame(press[0],press[1]);
                require(row.method13216(),name+" a second drag starts after an outside release");
                list.field21211.updateStartTime(1);s.frame(center[0],center[1]);savesBefore=1;
            }
            list.onClick2(center[0],center[1],0);s.frame(center[0],center[1]);require(row.field21290.getDirection()==com.mentalfrostbyte.jello.gui.base.animations.Animation.Direction.FORWARDS,name+" releasing over icon starts removal");
            require(saved.saves==savesBefore+1,"one drag release saves order once");
            s.advance(220);s.frame(-100,-100);require(!list.buttonList.getChildren().contains(row),name+" dropped waypoint is removed from the list");
            require(saved.values.size()==1&&saved.values.get(0).name.equals("First"),name+" actual saved waypoint list excludes the removed row");
            require(GL11.glGetError()==0,name+" GL has no errors");
        }
    }
    private static final class Scene implements AutoCloseable {
        final int width,height,pw,ph;final double dpi;final Node root;final AutoCloseable target;final int framebuffer;
        Scene(int width,int height,double dpi,float scale) throws Exception {
            this.width=width;this.height=height;this.dpi=dpi;pw=(int)Math.round(width*dpi);ph=(int)Math.round(height*dpi);
            Method dimensions=fixture.getClass().getDeclaredMethod("dimensions",int.class,int.class,int.class,int.class);dimensions.setAccessible(true);dimensions.invoke(fixture,width,height,pw,ph);
            Class<?> type=Class.forName(STORE+"$Target");Method create=type.getDeclaredMethod("create",int.class,int.class);create.setAccessible(true);target=(AutoCloseable)create.invoke(null,pw,ph);framebuffer=field(type,"framebuffer").getInt(target);
            root=new Node(null,"root",0,0,width,height);root.method13279(scale,scale);
        }
        void advance(int millis){for(int left=millis;left>0;){int step=Math.min(25,left);CLOCK.addAndGet(step*1_000_000L);FrameClock.beginFrame();left-=step;}}
        void frame(int x,int y){advance(16);root.updatePanelDimensions(x,y);paint();}
        void paint(){GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER,framebuffer);GL11.glViewport(0,0,pw,ph);GL20.glUseProgram(0);
            for(int i=0;i<4;i++){GL13.glActiveTexture(GL13.GL_TEXTURE0+i);GL11.glDisable(GL11.GL_TEXTURE_2D);}GL13.glActiveTexture(GL13.GL_TEXTURE0);
            for(int cap:new int[]{GL11.GL_SCISSOR_TEST,GL11.GL_STENCIL_TEST,GL11.GL_BLEND,GL11.GL_ALPHA_TEST,GL11.GL_DEPTH_TEST,GL11.GL_CULL_FACE,GL11.GL_LIGHTING,GL11.GL_DITHER})GL11.glDisable(cap);
            GL11.glColorMask(true,true,true,true);GL11.glDepthMask(true);GL11.glStencilMask(255);GL11.glClearColor(1,1,1,1);GL11.glClear(GL11.GL_COLOR_BUFFER_BIT|GL11.GL_DEPTH_BUFFER_BIT|GL11.GL_STENCIL_BUFFER_BIT);
            GL11.glMatrixMode(GL11.GL_PROJECTION);GL11.glLoadIdentity();GL11.glOrtho(0,width,height,0,-1,1);GL11.glMatrixMode(GL11.GL_MODELVIEW);GL11.glLoadIdentity();GL11.glColor4f(1,1,1,1);GlStateManager.resyncUiState();
            try(UiDrawContext context=UiDrawContext.begin(pw,ph,dpi)){root.render(context,1);}GL11.glFinish();
        }
        int pixel(int x,int y){ByteBuffer b=BufferUtils.createByteBuffer(4);GL11.glReadPixels((int)(x*dpi),ph-1-(int)(y*dpi),1,1,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,b);return (b.get(0)&255)<<16|(b.get(1)&255)<<8|b.get(2)&255;}
        int pixelLocal(int x,int y){int[] p=point(root,x,y);return pixel(p[0],p[1]);}
        boolean darkPixel(int x,int y){int value=pixel(x,y);return (value>>16&255)<240||(value>>8&255)<240||(value&255)<240;}
        void capture(String name) throws Exception {ByteBuffer b=BufferUtils.createByteBuffer(pw*ph*4);GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT,1);GL11.glReadPixels(0,0,pw,ph,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,b);BufferedImage image=new BufferedImage(pw,ph,BufferedImage.TYPE_INT_ARGB);for(int y=0;y<ph;y++)for(int x=0;x<pw;x++){int i=((ph-1-y)*pw+x)*4;image.setRGB(x,y,0xff000000|(b.get(i)&255)<<16|(b.get(i+1)&255)<<8|b.get(i+2)&255);}ImageIO.write(image,"png",OUTPUT.resolve(name).toFile());}
        public void close() throws Exception {target.close();}
    }
    private static final class Node extends CustomGuiScreen {Node(CustomGuiScreen parent,String id,int x,int y,int w,int h){super(parent,id,x,y,w,h,ColorHelper.field27961,null,null);setListening(false);}}
    private static final class TestWaypoints extends WaypointsManager {
        final List<Waypoint2> values=new ArrayList<>();int saves;
        @Override public List<Waypoint2> getWaypoints(){return values;}
        @Override public void method29991(){saves++;}
        @Override public void method29993(Waypoint2 waypoint){values.remove(waypoint);}
    }
    private static int[] point(CustomGuiScreen node,double x,double y){var transform=node.getScreenTransform();return new int[]{(int)Math.round(transform.x(x,y)),(int)Math.round(transform.y(x,y))};}
    private static Field field(Class<?> type,String name) throws Exception {Field f=type.getDeclaredField(name);f.setAccessible(true);return f;}
    private static Object construct(Class<?> type) throws Exception {Constructor<?> c=type.getDeclaredConstructor();c.setAccessible(true);return c.newInstance();}
    private static void near(double expected,double actual,double tolerance,String message){require(Math.abs(expected-actual)<=tolerance,message+" expected="+expected+" actual="+actual);}
    private static void require(boolean condition,String message){assertions++;if(!condition)throw new AssertionError(message);}
}
