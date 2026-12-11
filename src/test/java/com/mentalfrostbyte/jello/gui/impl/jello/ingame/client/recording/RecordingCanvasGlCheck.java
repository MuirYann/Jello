package com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.recording;

import com.google.gson.JsonObject;
import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.gui.impl.jello.buttons.TextField;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.ClientAppChrome;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.store.StoreLayout;
import com.mentalfrostbyte.jello.util.client.ClientMode;
import com.mentalfrostbyte.jello.util.client.recording.*;
import com.mentalfrostbyte.jello.util.client.render.SigmaFont;
import com.mentalfrostbyte.jello.util.client.render.theme.ColorHelper;
import com.mentalfrostbyte.jello.util.client.render.ui.*;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.MainWindow;
import net.minecraft.client.Minecraft;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.*;
import org.lwjgl.opengl.*;
import sun.misc.Unsafe;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.lang.reflect.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.util.List;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

import static com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.ClientAppChrome.*;

/** Production canvas and controller in a hidden compatibility context; temporary synthetic footage only. */
public final class RecordingCanvasGlCheck {
    private static final Path OUTPUT=Path.of("target","recording-canvas-gl-check");
    private static final int FOOTAGE_COLOR=0x3AAB82;
    private static int assertions;
    private static long window;
    private static Unsafe unsafe;
    private static MainWindow mainWindow;
    private static RecordingService service;
    private static List<RecordingEntry> entries;
    private static final List<String> warnings=new ArrayList<>();
    public static void main(String[] args) throws Exception {
        Files.createDirectories(OUTPUT);GLFWErrorCallback errors=GLFWErrorCallback.createPrint(System.err);errors.set();
        Object previousMc=field(Minecraft.class,"instance").get(null),previousClient=field(Client.class,"instance").get(null);
        try {
            require(GLFW.glfwInit(),"GLFW initializes");GLFW.glfwDefaultWindowHints();GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE,GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR,3);GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR,2);GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE,GLFW.GLFW_OPENGL_COMPAT_PROFILE);
            window=GLFW.glfwCreateWindow(32,32,"Recording isolated GPU validation",0,0);require(window!=0,"hidden GL window");GLFW.glfwMakeContextCurrent(window);GL.createCapabilities();RenderSystem.initRenderThread();
            unsafe=(Unsafe)field(Unsafe.class,"theUnsafe").get(null);Minecraft mc=(Minecraft)unsafe.allocateInstance(Minecraft.class);mainWindow=(MainWindow)unsafe.allocateInstance(MainWindow.class);
            field(MainWindow.class,"handle").setLong(mainWindow,window);field(MainWindow.class,"guiScaleFactor").setDouble(mainWindow,1);field(Minecraft.class,"mainWindow").set(mc,mainWindow);field(Minecraft.class,"instance").set(null,mc);
            Client client=(Client)unsafe.allocateInstance(Client.class);client.clientMode=ClientMode.JELLO;client.config=new JsonObject();client.file=Files.createTempDirectory("sigma-recording-gl-").toFile();field(Client.class,"instance").set(null,client);
            service=(RecordingService)constructor(RecordingService.class,Path.class).newInstance(client.file.toPath().resolve("recordings"));entries=fixtures(service.directory());seedEncoder();
            desktop();rgbVideoPreview();scaled();shortViewport();minimumViewport();captureSettings();encoderPreparing();
            require(UiDrawContext.current()==null,"no leaked drawing context");require(GL11.glGetError()==0,"no final GL errors");
            String report="Production native Recording UI and input: "+assertions+" assertions passed\nWindows: 850x550 @1440x900; 760x400 @800x480 DPI150 scale90%; 760x280 @800x360; 300x200 @340x280\nVerified light panels, blue/white primary controls, unmodified footage pixels, white media labels, clipped window-local editor seek and trim hits, responsive scrolling, confirmations and native library/edit/export interactions.\nOpenGL: "+GL11.glGetString(GL11.GL_VERSION)+"\nRenderer: "+GL11.glGetString(GL11.GL_RENDERER)+"\nSynthetic fixture directory: "+service.directory()+"\n";
            Files.writeString(OUTPUT.resolve("report.txt"),report);System.out.print(report);
        } finally {
            if(service!=null)service.shutdown();field(Client.class,"instance").set(null,previousClient);field(Minecraft.class,"instance").set(null,previousMc);
            if(window!=0){SigmaFont.cleanup();UiShapeRenderer.cleanup();GLFW.glfwDestroyWindow(window);}GLFW.glfwTerminate();GLFW.glfwSetErrorCallback(null);errors.free();
        }
    }
    private static void desktop() throws Exception {
        try(Scene s=new Scene(1440,900,1,1)) {
            s.frame();s.decode();s.frame();s.geometry(850,550);s.palette();s.primary("record");s.capture("recording-native-list.png");
            require(s.state.visible().size()==3,"real store-backed fixtures appear in list");
            require(s.has("delete-"+entries.get(0).id()),"recording cards expose a Delete action");
            s.click("delete-"+entries.get(0).id());require(s.state.dialogTitle.equals("Delete recording?"),"Delete requires explicit confirmation");
            s.canvas.keyPressed(GLFW.GLFW_KEY_ESCAPE);s.frame();require(!s.state.modal(),"Escape cancels permanent deletion");
            s.click("sort");require(s.state.oldestFirst,"sort preserves native library ordering");s.click("sort");
            TextField search=(TextField)s.canvas.method13221("recording-search");search.setText("valley");search.callChangeListeners();s.frame();require(s.state.visible().size()==1,"native search filters real recording names");search.setText("");search.callChangeListeners();s.frame();
            s.click("filter-kills");require(s.state.visible().size()==1,"With kills filter uses actual metadata");
            s.click("filter-all");s.click("rename-"+entries.get(0).id());require(s.state.renameDialog,"Rename opens a native modal");
            TextField name=(TextField)s.canvas.method13221("recording-name");require(name.isFocused(),"rename input gets focus");
            s.canvas.charTypedCodePoint('新');require(name.getText().contains("新"),"native name field accepts Unicode");
            s.rgb(20,20,PANEL,"rename modal uses an opaque light panel",(s.layout.width()-440)/2,(s.layout.height()-244)/2);
            s.canvas.keyPressed(GLFW.GLFW_KEY_ESCAPE);s.frame();require(!s.state.modal(),"Escape cancels rename without changing source");
            s.click("open-"+entries.get(0).id());s.decode();s.frame();s.geometry(850,550);s.palette();
            require(s.state.page==RecordingState.Page.EDITOR,"Preview opens editor in the common compact window");s.media();s.primary("editor-export");s.editorControls();
            s.seek(.3);require(Math.abs(s.state.timeline.playheadMillis()-s.state.selected.durationMillis()*.3)<20,"timeline seeks using window-local mouse coordinates");
            s.trimIn(.1);require(Math.abs(s.state.timeline.inMillis()-s.state.selected.durationMillis()*.1)<20,"In drag uses the same window transform as footage and timeline");s.canvas.keyPressed(GLFW.GLFW_KEY_Z);
            s.click("kill-1200");require(s.state.timeline.playheadMillis()==1200,"kills list seeks to actual source marker");
            s.controller.seek(1000);s.canvas.keyPressed(GLFW.GLFW_KEY_I);require(s.state.timeline.inMillis()==1000,"I sets the source In point");
            s.controller.seek(4000);s.canvas.keyPressed(GLFW.GLFW_KEY_O);require(s.state.timeline.outMillis()==4000,"O sets the source Out point");
            s.controller.seek(2000);s.canvas.keyPressed(GLFW.GLFW_KEY_S);s.controller.seek(2500);s.canvas.keyPressed(GLFW.GLFW_KEY_X);
            require(s.state.timeline.removedRanges().size()==1,"Split followed by Cut removes the current segment");
            s.canvas.keyPressed(GLFW.GLFW_KEY_Z);require(s.state.timeline.removedRanges().isEmpty(),"Undo restores the removed segment");
            s.frame();s.click("speed");require(s.state.menu.equals("speed"),"Speed opens a native dropdown");s.click("speed-item-5");require(s.state.timeline.speed()==2,"Speed menu changes timeline and export speed");
            s.controller.seek(1500);s.decode();s.frame();s.capture("recording-native-editor.png");
            s.click("hide-ui");s.frame();require(s.state.hiddenUi,"Preview hides editing tools");s.geometry(850,550);s.palette();s.media();
            require(!s.has("play")&&!s.has("editor-export")&&s.has("editor-back")&&s.has("enable-ui"),"preview keeps window navigation and explicit Show tools");
            s.click("editor-back");require(s.state.modal(),"discarding modified editor still requires confirmation");s.frame();require(s.hits().size()==2,"confirmation traps background input");s.canvas.keyPressed(GLFW.GLFW_KEY_ESCAPE);s.frame();require(s.state.hiddenUi&&!s.state.modal(),"cancelling discard preserves preview state");
            s.click("enable-ui");require(!s.state.hiddenUi,"Show tools restores timeline");s.click("editor-export");s.frame();require(s.state.page==RecordingState.Page.SETTINGS,"export opens settings in same window");s.geometry(850,550);s.palette();s.primary("export");
            s.click("include-hud");require(!s.state.includeHud,"HUD/GUI toggle changes actual export track");s.capture("recording-native-settings.png");
            s.controller.back();s.frame();require(s.state.page==RecordingState.Page.EDITOR&&!s.state.modal(),"settings Back keeps clip and requires no redundant confirmation");
            s.controller.settings();s.frame();s.exportJob();s.frame();s.decode();s.frame();s.geometry(850,550);s.palette();s.media();s.capture("recording-native-export.png");
            require(s.hit("cancel-export").enabled,"running export offers cancellation");s.click("cancel-export");require(s.state.modal(),"export cancellation requires confirmation");
            s.canvas.keyPressed(GLFW.GLFW_KEY_ESCAPE);require(!s.state.modal(),"Escape cancels cancel-export confirmation");require(GL11.glGetError()==0,"desktop rendering has no GL errors");
        }
    }
    private static void rgbVideoPreview() throws Exception {
        try(Scene s=new Scene(1440,900,1,1)) {
            s.controller.open(entries.get(0));s.frame();s.decode();
            RecordingImages images=(RecordingImages)field(RecordingCanvas.class,"images").get(s.canvas);
            // Use the production video conversion: TYPE_INT_RGB storage has no alpha bits.
            byte[] bgra=new byte[640*360*4];
            for(int offset=0;offset<bgra.length;offset+=4){bgra[offset]=(byte)FOOTAGE_COLOR;bgra[offset+1]=(byte)(FOOTAGE_COLOR>>>8);bgra[offset+2]=(byte)(FOOTAGE_COLOR>>>16);bgra[offset+3]=(byte)255;}
            Class<?> reader=Class.forName("com.mentalfrostbyte.jello.util.client.recording.VideoFrameReader");
            BufferedImage rgb=(BufferedImage)method(reader,"image",byte[].class,int.class,int.class).invoke(null,bgra,640,360);
            require(rgb.getType()==BufferedImage.TYPE_INT_RGB&&!rgb.getColorModel().hasAlpha(),"fixture uses the exact FFmpeg RGB conversion");
            Class<?> keyType=Class.forName(RecordingImages.class.getName()+"$Key");
            Object key=constructor(keyType,String.class,boolean.class,long.class).newInstance(entries.get(0).id(),true,0L);
            Class<?> loadedType=Class.forName(RecordingImages.class.getName()+"$Loaded");
            Object loaded=constructor(loadedType,keyType,BufferedImage.class,boolean.class).newInstance(key,rgb,false);
            field(RecordingImages.class,"pending").set(images,CompletableFuture.completedFuture(loaded));
            s.frame();s.media();s.capture("recording-rgb-video-preview.png");
            // Images with real alpha must retain transparency when using the shared uploader.
            BufferedImage argb=new BufferedImage(2,2,BufferedImage.TYPE_INT_ARGB);argb.setRGB(0,0,0x803AAB82);
            org.newdawn.slick.opengl.Texture texture=com.mentalfrostbyte.jello.util.game.render.SafeTextureUploader.upload("recording-alpha-check",argb,false);
            require(texture!=null,"ARGB upload succeeds");
            try{ByteBuffer rgba=BufferUtils.createByteBuffer(16);GL11.glBindTexture(GL11.GL_TEXTURE_2D,texture.getTextureID());
                GL11.glGetTexImage(GL11.GL_TEXTURE_2D,0,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,rgba);
                require((rgba.get(3)&255)==128,"real ARGB alpha survives upload");}finally{texture.release();}
            int pbo=GL15.glGenBuffers();
            try {
                GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER,pbo);GL15.glBufferData(GL21.GL_PIXEL_UNPACK_BUFFER,64,GL15.GL_STREAM_DRAW);
                texture=com.mentalfrostbyte.jello.util.game.render.SafeTextureUploader.upload("recording-pbo-check",rgb,false);
                require(texture!=null,"RGB footage upload succeeds when a pixel-unpack PBO is bound");
                require(GL11.glGetInteger(GL21.GL_PIXEL_UNPACK_BUFFER_BINDING)==pbo,"texture uploader restores caller PBO binding");
            } finally {if(texture!=null)texture.release();GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER,0);GL15.glDeleteBuffers(pbo);}
            require(GL11.glGetError()==0,"RGB video preview, PBO isolation and ARGB uploads have no GL errors");
        }
    }
    private static void scaled() throws Exception {try(Scene s=new Scene(800,480,1.5,.9F)){
        s.frame();s.geometry(760,400);s.palette();s.click("filter-kills");require(s.state.filter==RecordingState.Filter.KILLS,"DPI150 plus opening scale keeps native hit coordinates correct");
        s.click("open-"+entries.get(0).id());s.frame();s.decode();s.frame();s.geometry(760,400);s.media();s.editorControls();
        s.seek(.4);require(Math.abs(s.state.timeline.playheadMillis()-s.state.selected.durationMillis()*.4)<35,"scaled compact editor seek uses centered window origin");
        s.trimIn(.2);require(Math.abs(s.state.timeline.inMillis()-s.state.selected.durationMillis()*.2)<35,"scaled compact trim drag uses centered window origin");
        s.canvas.keyPressed(GLFW.GLFW_KEY_H);s.frame();require(s.state.hiddenUi,"scaled editor Preview shortcut works");s.geometry(760,400);s.click("editor-back");require(s.state.modal(),"scaled Preview Back keeps discard confirmation");
        s.canvas.keyPressed(GLFW.GLFW_KEY_ESCAPE);s.canvas.keyPressed(GLFW.GLFW_KEY_H);s.controller.settings();s.frame();
        s.scroll(-8);require(s.state.scroll>0,"settings scroll at short viewports");s.capture("recording-native-scaled-settings.png");
        require(GL11.glGetError()==0,"scaled rendering has no GL errors");}}
    private static void shortViewport() throws Exception {try(Scene s=new Scene(800,360,1,1)){
        s.frame();s.geometry(760,280);s.palette();s.scroll(-4);require(s.state.scroll>0,"short library scrolls instead of losing controls to a fallback");
        s.state.scroll=0;s.frame();s.click("open-"+entries.get(0).id());s.frame();s.geometry(760,280);s.scroll(-20);s.frame();s.editorControls();
        s.seek(.45);require(Math.abs(s.state.timeline.playheadMillis()-s.state.selected.durationMillis()*.45)<25,"short editor scroll and seek share clipped geometry");s.capture("recording-native-short-editor.png");
        UiRect timeline=s.rect("timelineRect");s.state.scroll=0;s.frame();long before=s.state.timeline.playheadMillis();s.localClick(timeline.x()+10,60);require(before==s.state.timeline.playheadMillis(),"header clicks cannot seek a timeline outside the content clip");
        s.controller.settings();s.frame();s.scroll(-4);require(s.state.scroll>0,"short export settings remain scrollable");
        s.exportJob();s.frame();s.scroll(-12);require(s.state.scroll>0,"short export progress remains scrollable");s.geometry(760,280);s.capture("recording-native-short-export.png");
        require(GL11.glGetError()==0,"short rendering has no GL errors");}}
    private static void minimumViewport() throws Exception {try(Scene s=new Scene(340,280,1,1)){
        s.frame();s.geometry(300,200);s.palette();require(s.has("filter-all")&&s.has("filter-kills"),"minimum window keeps both library filters");
        s.scroll(-100);require(s.state.scroll>0,"minimum library has clipped scrolling");s.state.scroll=0;s.frame();
        s.controller.open(entries.get(0));s.frame();s.scroll(-5);s.frame();require(s.has("editor-export"),"minimum editor retains accessible export control");s.primary("editor-export");s.capture("recording-native-minimum-editor.png");
        s.controller.settings();s.frame();s.scroll(-100);require(s.has("settings-edit"),"minimum settings retain Continue editing after scrolling");s.click("settings-edit");require(s.state.page==RecordingState.Page.EDITOR&&!s.state.modal(),"Continue editing returns from minimum settings without confirmation");
        s.state.busy=true;s.controller.back();require(s.state.page==RecordingState.Page.LIST&&!s.state.modal(),"unmodified editor returns directly to library");s.state.busy=false;s.frame();s.geometry(300,200);
        s.controller.rename(entries.get(0));s.frame();s.geometry(300,200);s.controlsInside();require(s.hits().size()==2,"minimum rename modal clips and traps controls");s.capture("recording-native-minimum-rename.png");
        require(GL11.glGetError()==0,"minimum rendering has no GL errors");}}
    private static void captureSettings() throws Exception {
        try(Scene s=new Scene(1440,900,1,1)) {
            s.frame();require(s.has("capture-settings"),"capture settings has a fixed header entry");
            UiRect library=s.rect("scrollRect");require(library.height()>300,"capture entry preserves recording library height");
            // Open the UI state directly: this check never probes or launches an external encoder.
            s.state.page=RecordingState.Page.CAPTURE;s.frame();s.geometry(850,550);s.palette();s.primary("capture-back");
            s.click("capture-resolution-2160");require(service.captureOptions().width()==3840&&service.captureOptions().height()==2160,"capture resolution dispatches the real setting");
            s.click("capture-fps-200");require(service.captureOptions().fps()==200,"capture frame rate dispatches the real setting");
            s.click("capture-bitrate-32000");require(service.captureOptions().bitrateKbps()==32000,"Kbps preset reaches persisted capture settings");
            for(H hit:s.hits())if(hit.id.startsWith("capture-bitrate-")&&!hit.id.equals("capture-bitrate-apply")) {
                require(hit.label.contains("Kbps")||hit.label.contains("Auto"),"bitrate presets name standard Kbps explicitly");
                require(ClientAppChrome.width(hit.label,11)+12<=hit.box.width(),"complete Kbps preset labels fit their controls");
            }
            TextField bitrate=(TextField)s.canvas.method13221("recording-bitrate");bitrate.setText("24500");
            s.click("capture-bitrate-apply");require(service.captureOptions().bitrateKbps()==24500,"custom Kbps value preserves sub-Mbps precision");
            for(String invalid:List.of("200001","-1","8.5","","2147483648","8 Mbps")) {
                bitrate.setText(invalid);s.click("capture-bitrate-apply");
                require(service.captureOptions().bitrateKbps()==24500&&s.state.statusError,"invalid Kbps preserves previous value: "+invalid);
                require(s.state.status.contains("Kbps"),"validation names the input unit");
            }
            bitrate.setText("200000");s.click("capture-bitrate-apply");require(service.captureOptions().bitrateKbps()==200000,"maximum Kbps is accepted");
            bitrate.setText("1");s.click("capture-bitrate-apply");require(service.captureOptions().bitrateKbps()==1,"minimum Kbps is accepted");
            bitrate.setText(" Auto ");s.click("capture-bitrate-apply");require(service.captureOptions().bitrateKbps()==0,"Auto text selects automatic quality");
            bitrate.setText("0");s.click("capture-bitrate-apply");require(service.captureOptions().bitrateKbps()==0,"zero selects automatic quality");
            s.scroll(-4);s.click("capture-bind-key");require(s.canvas.isBindingKey(),"Bind shortcut captures the next key");
            s.canvas.keyPressed(GLFW.GLFW_KEY_ESCAPE);require(!s.canvas.isBindingKey()&&s.state.page==RecordingState.Page.CAPTURE,"Escape cancels key capture without leaving Settings");
            s.frame();s.click("capture-bind-key");s.canvas.keyPressed(GLFW.GLFW_KEY_F10);s.frame();
            require(service.preferences().toggleKey()==GLFW.GLFW_KEY_F10,"shortcut capture persists the chosen key");
            s.click("capture-clear-key");require(service.preferences().toggleKey()==-1,"Clear removes the recording shortcut");
            TextField directory=(TextField)s.canvas.method13221("recording-directory");s.click("recording-directory-input");
            s.canvas.charTypedCodePoint('录');require(directory.getText().contains("录"),"save directory accepts Unicode input");
            s.controller.confirm("Settings fixture","Input behind this dialog must stay untouched.","Confirm",()->{});s.frame();
            String draft=directory.getText();s.canvas.charTypedCodePoint('错');require(directory.getText().equals(draft)&&s.hits().size()==2,"settings fields cannot receive input behind a modal");
            s.canvas.keyPressed(GLFW.GLFW_KEY_ESCAPE);s.frame();s.state.busy=true;s.frame();
            require(!s.hit("capture-save-directory").enabled&&!s.hit("capture-bind-key").enabled,"settings controls lock during pending disk operations");s.state.busy=false;s.frame();
            s.capture("recording-native-capture-settings.png");s.click("capture-back");
            require(s.state.page==RecordingState.Page.LIST&&!s.state.modal(),"capture Done returns without an unrelated confirmation");
        }
        try(Scene s=new Scene(340,280,1,1)) {
            s.frame();require(s.rect("scrollRect").height()>=25,"small library retains a useful viewport with capture settings available");
            s.state.page=RecordingState.Page.CAPTURE;s.frame();s.geometry(300,200);s.palette();
            s.scroll(-2);require(s.has("capture-fps-200"),"small capture settings scroll to every frame rate");
            for(H hit:s.hits())if(hit.id.startsWith("capture-fps-"))
                require(hit.box.x()>=s.layout.contentX()&&hit.box.right()<=s.layout.width()-s.layout.padding()+.01,"capture options remain inside content padding");
            s.capture("recording-native-minimum-capture.png");
            s.reveal("capture-save-directory");require(s.has("recording-directory-input")&&s.has("capture-save-directory"),"minimum Settings scroll to directory input and save action");
            UiRect content=s.rect("settingsClip");for(H hit:s.hits())if(hit.id.equals("recording-directory-input"))
                require(hit.box.y()>=content.y()&&hit.box.bottom()<=content.bottom(),"directory input hits use the visible content clip");
            s.click("recording-directory-input");TextField directory=(TextField)s.canvas.method13221("recording-directory");
            require(directory.isFocused(),"minimum Settings can focus the directory field");String draft=directory.getText();
            s.scroll(-100);s.canvas.charTypedCodePoint('错');require(!directory.isFocused()&&directory.getText().equals(draft),"scrolling away releases invisible directory input");
            require(s.has("capture-done"),"minimum Settings retain Done after scrolling to the bottom");
            s.capture("recording-native-minimum-settings-bottom.png");
        }
        require(GL11.glGetError()==0,"capture settings render without GL errors");
    }
    private static void seedEncoder() throws Exception {
        Class<?> type=EncoderCapabilities.class;
        EncoderCapabilities fixture=(EncoderCapabilities)method(type,"unavailable",String.class).invoke(null,"Synthetic GUI fixture encoder");
        @SuppressWarnings("unchecked") Map<String,CompletableFuture<EncoderCapabilities>> detections=(Map<String,CompletableFuture<EncoderCapabilities>>)field(type,"DETECTIONS").get(null);
        String directory=service.directory().toAbsolutePath().normalize().toString();
        String suffix=System.getProperty("sigma.ffmpeg","")+"\n"+System.getenv("SIGMA_FFMPEG");
        detections.put(directory+"\n"+suffix,CompletableFuture.completedFuture(fixture));
        for(String vendor:List.of("",GL11.glGetString(GL11.GL_VENDOR).toLowerCase(Locale.ROOT))) {
            detections.put(directory+"\n"+vendor+"\n"+suffix,CompletableFuture.completedFuture(fixture));
        }
        field(RecordingService.class,"encoder").set(service,CompletableFuture.completedFuture(fixture));
    }
    private static void encoderPreparing() throws Exception {
        Object previous=field(RecordingService.class,"encoder").get(service);
        try(Scene s=new Scene(1440,900,1,1)) {
            field(RecordingService.class,"encoder").set(service,new CompletableFuture<EncoderCapabilities>());
            s.frame();require(!s.hit("record").enabled&&s.hit("record").label.equals("Preparing…"),"Record waits for asynchronous encoder preparation");
            require(s.has("capture-status"),"library shows preparation status before capture starts");
            s.capture("recording-encoder-preparing.png");
        } finally {field(RecordingService.class,"encoder").set(service,previous);}
    }
    private record H(String id,UiRect box,String label,boolean enabled) { }
    private static final class Scene implements AutoCloseable {
        final int width,height,pw,ph;final double dpi;final float scale;final StoreLayout layout;final Node root;
        final RecordingState state=new RecordingState();final RecordingScreen controller;final RecordingCanvas canvas;final int fbo,texture,depth;
        Scene(int w,int h,double dpi,float scale) throws Exception {width=w;height=h;pw=(int)Math.round(w*dpi);ph=(int)Math.round(h*dpi);this.dpi=dpi;this.scale=scale;layout=StoreLayout.fit(w,h);
            for(String n:List.of("width","scaledWidth"))field(MainWindow.class,n).setInt(mainWindow,w);for(String n:List.of("height","scaledHeight"))field(MainWindow.class,n).setInt(mainWindow,h);field(MainWindow.class,"framebufferWidth").setInt(mainWindow,pw);field(MainWindow.class,"framebufferHeight").setInt(mainWindow,ph);
            state.entries=entries;state.user="GPU Fixture";state.version="Synthetic footage";controller=(RecordingScreen)unsafe.allocateInstance(RecordingScreen.class);field(RecordingScreen.class,"state").set(controller,state);field(RecordingScreen.class,"service").set(controller,service);
            root=new Node(w,h);root.method13279(scale,scale);canvas=new RecordingCanvas(root,state,controller,service);field(RecordingScreen.class,"canvas").set(controller,canvas);root.addToList(canvas);canvas.layout(layout,w,h);
            texture=GL11.glGenTextures();GL11.glBindTexture(GL11.GL_TEXTURE_2D,texture);GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,GL11.GL_LINEAR);GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,GL11.GL_LINEAR);GL11.glTexImage2D(GL11.GL_TEXTURE_2D,0,GL11.GL_RGBA8,pw,ph,0,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,(ByteBuffer)null);
            fbo=GL30.glGenFramebuffers();GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER,fbo);GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER,GL30.GL_COLOR_ATTACHMENT0,GL11.GL_TEXTURE_2D,texture,0);depth=GL30.glGenRenderbuffers();GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER,depth);GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER,GL30.GL_DEPTH24_STENCIL8,pw,ph);GL30.glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER,GL30.GL_DEPTH_STENCIL_ATTACHMENT,GL30.GL_RENDERBUFFER,depth);GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0);require(GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER)==GL30.GL_FRAMEBUFFER_COMPLETE,"complete FBO");}
        void frame(){root.updatePanelDimensions(-100,-100);GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER,fbo);GL11.glViewport(0,0,pw,ph);GL20.glUseProgram(0);
            for(int i=0;i<4;i++){GL13.glActiveTexture(GL13.GL_TEXTURE0+i);GL11.glDisable(GL11.GL_TEXTURE_2D);}GL13.glActiveTexture(GL13.GL_TEXTURE0);
            for(int cap:new int[]{GL11.GL_SCISSOR_TEST,GL11.GL_STENCIL_TEST,GL11.GL_BLEND,GL11.GL_ALPHA_TEST,GL11.GL_DEPTH_TEST,GL11.GL_CULL_FACE,GL11.GL_LIGHTING,GL11.GL_DITHER})GL11.glDisable(cap);
            GL11.glColorMask(true,true,true,true);GL11.glDepthMask(true);GL11.glStencilMask(255);GL11.glClearColor(.035F,.055F,.07F,1);GL11.glClear(GL11.GL_COLOR_BUFFER_BIT|GL11.GL_DEPTH_BUFFER_BIT|GL11.GL_STENCIL_BUFFER_BIT);
            GL11.glMatrixMode(GL11.GL_PROJECTION);GL11.glLoadIdentity();GL11.glOrtho(0,width,height,0,-1,1);GL11.glMatrixMode(GL11.GL_MODELVIEW);GL11.glLoadIdentity();GL11.glColor4f(1,1,1,1);GlStateManager.resyncUiState();
            canvas.onFrame();try(UiDrawContext context=UiDrawContext.begin(pw,ph,dpi)){root.render(context,1);}GL11.glFinish();}
        List<H> hits() throws Exception {List<H> result=new ArrayList<>();for(Object hit:(List<?>)field(RecordingCanvas.class,"hits").get(canvas)){Class<?> c=hit.getClass();result.add(new H((String)field(c,"id").get(hit),(UiRect)field(c,"box").get(hit),(String)field(c,"label").get(hit),(boolean)field(c,"enabled").get(hit)));}return result;}
        boolean has(String id) throws Exception {return hits().stream().anyMatch(h->h.id.equals(id));}
        H hit(String id) throws Exception {return hits().stream().filter(h->h.id.equals(id)).findFirst().orElseThrow(()->new AssertionError("Missing native hit "+id+" page="+state.page+" scroll="+state.scroll));}
        UiRect rect(String name) throws Exception {return (UiRect)field(RecordingCanvas.class,name).get(canvas);}
        int[] screen(double x,double y){return new int[]{(int)Math.round(width*(1-scale)/2+scale*(layout.x()+x)),(int)Math.round(height*(1-scale)/2+scale*(layout.y()+y))};}
        void click(String id) throws Exception {H hit=hit(id);require(hit.enabled,"enabled "+id);localClick(hit.box.x()+hit.box.width()/2,hit.box.y()+hit.box.height()/2);}
        void localClick(double x,double y){int[] p=screen(x,y);canvas.updatePanelDimensions(p[0],p[1]);canvas.onClick(p[0],p[1],0);frame();canvas.onClick2(p[0],p[1],0);frame();}
        void scroll(float amount) throws Exception {UiRect clip=rect("scrollRect");int[] p=screen(clip.x()+8,clip.y()+clip.height()/2);canvas.updatePanelDimensions(p[0],p[1]);canvas.onScroll(amount);frame();}
        void reveal(String id) throws Exception {for(int i=0;i<35&&!has(id);i++)scroll(-2);require(has(id),"scroll reveals "+id);}
        void seek(double fraction) throws Exception {UiRect t=rect("timelineRect");localClick(t.x()+t.width()*fraction,t.y()+12);}
        void trimIn(double fraction) throws Exception {UiRect t=rect("timelineRect");double in=t.x()+t.width()*state.timeline.inMillis()/state.selected.durationMillis();int[] a=screen(in,t.y()+12),b=screen(t.x()+t.width()*fraction,t.y()+12);canvas.updatePanelDimensions(a[0],a[1]);canvas.onClick(a[0],a[1],0);canvas.updatePanelDimensions(b[0],b[1]);canvas.onClick2(b[0],b[1],0);frame();}
        void decode() throws Exception {RecordingImages images=(RecordingImages)field(RecordingCanvas.class,"images").get(canvas);for(int i=0;i<4;i++){CompletableFuture<?> pending=(CompletableFuture<?>)field(RecordingImages.class,"pending").get(images);if(pending!=null)pending.get(10,TimeUnit.SECONDS);images.onFrame();frame();}}
        void geometry(int expectedWidth,int expectedHeight) throws Exception {require(layout.width()==expectedWidth&&layout.height()==expectedHeight,"Maps window dimensions "+expectedWidth+" x "+expectedHeight);require(layout.x()==(width-expectedWidth)/2&&layout.y()==(height-expectedHeight)/2,"window centers at every viewport");require(canvas.xA==layout.x()&&canvas.yA==layout.y()&&canvas.widthA==expectedWidth&&canvas.heightA==expectedHeight,"every Recording page stays in common window bounds");controlsInside();}
        void controlsInside() throws Exception {for(H h:hits())require(h.box.x()>=0&&h.box.y()>=0&&h.box.x()+h.box.width()<=layout.width()+.01&&h.box.y()+h.box.height()<=layout.height()+.01,"hit clips to compact window: "+h.id);}
        void editorControls() throws Exception {for(String id:List.of("play","previous-kill","next-kill","speed","kills","hud","editor-export","edit-0","edit-1","edit-2","edit-3","edit-4","edit-5"))require(has(id),"compact editor retains "+id);UiRect t=rect("timelineRect"),clip=rect("scrollRect");require(t.x()>=layout.contentX()&&t.x()+t.width()<=layout.width()-layout.padding()+.01&&t.y()>=clip.y()&&t.y()+t.height()<=clip.y()+clip.height(),"timeline stays inside window content clip");controlsInside();}
        void palette(){rgb(layout.width()-8,Math.min(120,layout.height()/2),PANEL,"white Recording panel");rgb(5,Math.min(120,layout.height()/2),SIDEBAR,"light common sidebar");}
        void primary(String id) throws Exception {UiRect b=hit(id).box;rgb(b.x()+5,b.y()+b.height()/2,ACCENT,"blue primary "+id);require(whitePixels(b)>2,"primary label stays white: "+id);}
        void media() throws Exception {UiRect p=rect("previewRect");require(p!=null&&p.x()>=layout.contentX()&&p.x()+p.width()<=layout.width()-layout.padding()+.01,"footage is contained inside window content");nearRgb(p.x()+p.width()/2,p.y()+p.height()/2,FOOTAGE_COLOR,6,"video pixels keep their source colors");if(state.page==RecordingState.Page.EDITOR)require(whitePixels(new UiRect(p.x()+15,p.y()+12,Math.min(300,p.width()-30),20))>3,"labels over footage remain white");}
        int rgbAt(double x,double y){int[] p=screen(x,y);ByteBuffer b=BufferUtils.createByteBuffer(4);GL11.glReadPixels((int)(p[0]*dpi),ph-1-(int)(p[1]*dpi),1,1,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,b);return (b.get(0)&255)<<16|(b.get(1)&255)<<8|b.get(2)&255;}
        void rgb(double x,double y,int expected,String label){int actual=rgbAt(x,y);require(actual==(expected&0xFFFFFF),label+" expected="+Integer.toHexString(expected&0xFFFFFF)+" actual="+Integer.toHexString(actual));}
        void rgb(double x,double y,int expected,String label,double offsetX,double offsetY){rgb(x+offsetX,y+offsetY,expected,label);}
        void nearRgb(double x,double y,int expected,int tolerance,String label){int actual=rgbAt(x,y);require(Math.abs((actual>>16&255)-(expected>>16&255))<=tolerance&&Math.abs((actual>>8&255)-(expected>>8&255))<=tolerance&&Math.abs((actual&255)-(expected&255))<=tolerance,label+" actual="+Integer.toHexString(actual));}
        int whitePixels(UiRect box){int count=0;for(int y=(int)Math.ceil(box.y())+2;y<box.y()+box.height()-2;y++)for(int x=(int)Math.ceil(box.x())+2;x<box.x()+box.width()-2;x++){int rgb=rgbAt(x,y);if((rgb>>16&255)>235&&(rgb>>8&255)>235&&(rgb&255)>235)count++;}return count;}
        void exportJob() throws Exception {ExportJob job=(ExportJob)constructor(ExportJob.class,long.class).newInstance(300L);field(ExportJob.class,"state").set(job,ExportJob.State.RUNNING);field(ExportJob.class,"framesDone").setLong(job,60);state.job=job;state.page=RecordingState.Page.EXPORTING;state.scroll=0;}
        void capture(String name) throws Exception {ByteBuffer b=BufferUtils.createByteBuffer(pw*ph*4);GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT,1);GL11.glReadPixels(0,0,pw,ph,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,b);BufferedImage image=new BufferedImage(pw,ph,BufferedImage.TYPE_INT_ARGB);for(int y=0;y<ph;y++)for(int x=0;x<pw;x++){int i=((ph-1-y)*pw+x)*4;image.setRGB(x,y,0xff000000|(b.get(i)&255)<<16|(b.get(i+1)&255)<<8|b.get(i+2)&255);}ImageIO.write(image,"png",OUTPUT.resolve(name).toFile());}
        @Override public void close(){canvas.close();GL30.glDeleteFramebuffers(fbo);GL11.glDeleteTextures(texture);GL30.glDeleteRenderbuffers(depth);}
    }
    private static List<RecordingEntry> fixtures(Path path) throws Exception {
        Class<?> storeType=Class.forName("com.mentalfrostbyte.jello.util.client.recording.RecordingStore"),codec=Class.forName("com.mentalfrostbyte.jello.util.client.recording.FrameCodec");
        Consumer<String> report=warnings::add;Object store=constructor(storeType,Path.class,Consumer.class).newInstance(path,report);
        BufferedImage artwork=ImageIO.read(RecordingCanvasGlCheck.class.getResourceAsStream("/assets/minecraft/com/mentalfrostbyte/gui/resources/store/essentials.png"));BufferedImage clean=new BufferedImage(640,360,BufferedImage.TYPE_INT_RGB);Graphics2D g=clean.createGraphics();g.drawImage(artwork,0,0,640,360,null);g.setColor(new Color(FOOTAGE_COLOR));g.fillRect(200,120,240,120);g.dispose();
        BufferedImage hud=new BufferedImage(640,360,BufferedImage.TYPE_INT_RGB);g=hud.createGraphics();g.drawImage(clean,0,0,null);g.setColor(new Color(20,22,26));g.fillRoundRect(12,12,110,32,10,10);g.setColor(Color.WHITE);g.drawString("Synthetic HUD",22,32);g.dispose();
        byte[] cb=(byte[])method(codec,"jpeg",BufferedImage.class,float.class).invoke(null,clean,.86F),hb=(byte[])method(codec,"jpeg",BufferedImage.class,float.class).invoke(null,hud,.86F);
        for(int r=0;r<3;r++){RecordingEntry entry=(RecordingEntry)method(storeType,"create",String.class,long.class,int.class,int.class,int.class).invoke(store,"mc.hypixel.net",1_750_000_000_000L-r*60_000,640,360,30);
            for(int i=0;i<5;i++){Path frame=(Path)method(storeType,"framePath",String.class,int.class).invoke(store,entry.id(),i);method(codec,"write",Path.class,long.class,int.class,int.class,int.class,byte[].class,byte[].class).invoke(null,frame,(long)i*1000,640,360,30,cb,hb);}}
        Object recovered=constructor(storeType,Path.class,Consumer.class).newInstance(path,report);
        @SuppressWarnings("unchecked") List<RecordingEntry> loaded=(List<RecordingEntry>)method(storeType,"list").invoke(recovered);List<RecordingEntry> results=new ArrayList<>();int r=0;
        for(RecordingEntry entry:loaded){String name=r==0?"Skywars · final fight":r==1?"Evening on the server":"Exploring the valley";List<Long> kills=r==0?List.of(1200L,2800L):List.of();
            RecordingEntry named=new RecordingEntry(entry.id(),name,entry.server(),entry.createdAt(),entry.durationMillis(),entry.width(),entry.height(),entry.fps(),entry.frameCount(),kills,Map.of(1200L,"Alex",2800L,"Steve"),true);
            Object refs=method(storeType,"frames",RecordingEntry.class).invoke(recovered,entry);method(storeType,"checkpoint",RecordingEntry.class,boolean.class,List.class,long.class).invoke(recovered,named,true,refs,0L);results.add(named);r++;}
        field(RecordingService.class,"store").set(service,recovered);return List.copyOf(results);
    }
    private static final class Node extends CustomGuiScreen {Node(int w,int h){super(null,"test-root",0,0,w,h,ColorHelper.field27961,null,null);setListening(false);}}
    private static Field field(Class<?> c,String n) throws Exception {Field f=c.getDeclaredField(n);f.setAccessible(true);return f;}
    private static Constructor<?> constructor(Class<?> c,Class<?>... p) throws Exception {Constructor<?> ctor=c.getDeclaredConstructor(p);ctor.setAccessible(true);return ctor;}
    private static Method method(Class<?> c,String n,Class<?>... p) throws Exception {Method m=c.getDeclaredMethod(n,p);m.setAccessible(true);return m;}
    private static void require(boolean condition,String label){assertions++;if(!condition)throw new AssertionError(label);}
}
