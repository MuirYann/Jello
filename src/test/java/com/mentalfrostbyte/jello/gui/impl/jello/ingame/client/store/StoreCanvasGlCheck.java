package com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.store;

import com.google.gson.JsonObject;
import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.gui.impl.jello.buttons.TextField;
import com.mentalfrostbyte.jello.managers.util.profile.Profile;
import com.mentalfrostbyte.jello.util.client.ClientMode;
import com.mentalfrostbyte.jello.util.client.render.SigmaFont;
import com.mentalfrostbyte.jello.util.client.render.theme.ColorHelper;
import com.mentalfrostbyte.jello.util.client.render.ui.UiDrawContext;
import com.mentalfrostbyte.jello.util.client.render.ui.UiRect;
import com.mentalfrostbyte.jello.util.client.render.ui.UiShapeRenderer;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.MainWindow;
import net.minecraft.client.Minecraft;
import org.lwjgl.BufferUtils;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import sun.misc.Unsafe;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Real production StoreCanvas, resources, font rendering, clipping and input in a hidden GPU context.
 * Synthetic catalogue/actions only: no game constructor, server, user config, network or profile application.
 * Run in its own JVM because legacy rendering utilities cache the Minecraft singleton.
 */
public final class StoreCanvasGlCheck {
    private static final Path OUTPUT = Path.of("target", "store-canvas-gl-check");
    private static final List<String> failures = new ArrayList<>();
    private static final List<String> notes = new ArrayList<>();
    private static int assertions;
    private static long window;
    private static Fixture fixture;

    private StoreCanvasGlCheck() { }

    public static void main(String[] args) throws Exception {
        GLFWErrorCallback errors = GLFWErrorCallback.createPrint(System.err);
        errors.set();
        try {
            require(GLFW.glfwInit(), "GLFW initializes");
            GLFW.glfwDefaultWindowHints();
            GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, 3);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, 2);
            GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_COMPAT_PROFILE);
            window = GLFW.glfwCreateWindow(32, 32, "Jello content store isolated GPU check", 0, 0);
            require(window != 0, "hidden compatibility GL window");
            GLFW.glfwMakeContextCurrent(window);
            GL.createCapabilities();
            RenderSystem.initRenderThread();
            Files.createDirectories(OUTPUT);
            notes.add("OpenGL: " + GL11.glGetString(GL11.GL_VERSION));
            notes.add("Renderer: " + GL11.glGetString(GL11.GL_RENDERER));
            try (Fixture installed = new Fixture()) {
                fixture = installed;
                run("standard native drawing and interaction", StoreCanvasGlCheck::standard);
                run("scaled native drawing and pointer hit", StoreCanvasGlCheck::scaled);
                run("short viewport scroll and clipped input", StoreCanvasGlCheck::shortViewport);
                run("short viewport publish", StoreCanvasGlCheck::shortPublish);
                check(UiDrawContext.current() == null, "no leaked UI context");
                check(GL11.glGetError() == GL11.GL_NO_ERROR, "no final GPU error");
            }
            String report = String.join("\n", notes) + "\nAssertions: " + assertions + "\nFailures: " + failures.size()
                    + "\n" + String.join("\n", failures) + "\n";
            Files.writeString(OUTPUT.resolve("report.txt"), report);
            System.out.print(report);
            if (!failures.isEmpty()) throw new AssertionError("StoreCanvas GPU check failed; see " + OUTPUT.resolve("report.txt"));
            System.out.println("PASSED: " + assertions + " production store GPU/input assertions");
        } finally {
            if (window != 0) {
                GLFW.glfwMakeContextCurrent(window);
                SigmaFont.cleanup();
                UiShapeRenderer.cleanup();
                GLFW.glfwDestroyWindow(window);
            }
            GLFW.glfwTerminate();
            GLFW.glfwSetErrorCallback(null);
            errors.free();
        }
    }

    private static void standard() throws Exception {
        try (Scene s = new Scene(1600, 1200, 1, 1)) {
            s.frame();
            check(s.layout.width() == 850 && s.layout.height() == 550, "Client shares Maps 850x550 window");
            check(s.layout.contentWidth() == 654 && s.layout.heroHeight() == 220, "feature card leaves room in compact Client");
            check(com.mentalfrostbyte.jello.gui.impl.jello.ingame.client.ClientAppChrome.layoutText("Jello",14)
                    .getFont().primary().getPSName().toLowerCase(java.util.Locale.ROOT).contains("helvetica"),
                    "Client text uses the bundled Jello Helvetica family");
            check(s.hits().stream().noneMatch(h -> h.label.equals("Combat") || h.label.equals("Render")), "sidebar has no module functionality sections");
            s.rgb(s.layout.contentX() + 450, 160, 254, 254, 254, "main panel is an opaque flat surface");
            s.rgb(10, 450, 243, 246, 250, "sidebar is a distinct opaque flat surface");
            check(s.distinctArtwork() > 12, "actual GPU Hero contains textured artwork, not an empty surface");
            s.capture("store-native-full.png");

            // Hold the pointer down, redraw a complete intervening frame, then release.
            s.click("Local");
            check(s.state.tab == StoreCatalog.Tab.LOCAL, "Tab click survives a full redraw between press and release");
            check(s.state.results().size() == 4, "Local only contains installed synthetic entries");
            s.click("Store");
            s.click("Featured");
            check(s.state.filter == StoreCatalog.Filter.FEATURED && s.state.results().size() == 3, "single filter changes actual results");
            s.click("All");
            check(s.state.home(), "All filter returns to discovery page");
            s.click("Next featured item");
            check(s.state.heroIndex == 1, "Hero next click survives intervening frame");
            s.canvas.keyPressed(GLFW.GLFW_KEY_RIGHT);
            check(s.state.heroIndex == 2, "Hero keyboard next updates selected slide");
            s.frame();
            s.click("Previous featured item");
            check(s.state.heroIndex == 1, "Hero previous click updates selected slide");
            s.click("Details  ›");
            check(s.state.modal == StoreState.Modal.DETAILS && s.state.detail() != null, "details opens the actual selected Hero item");
            check(s.hits().stream().noneMatch(h -> h.label.equals("Local")), "details blocks background navigation hit regions");
            s.capture("store-native-details.png");
            s.click(s.state.detail().installed() ? "Apply" : "Install");
            check(s.actions.activations == 1 && s.actions.activated == s.state.detail(), "details activation dispatches the selected item exactly once");
            s.canvas.keyPressed(GLFW.GLFW_KEY_ESCAPE);
            check(s.state.modal == StoreState.Modal.NONE && s.actions.backs == 0, "Escape closes details before leaving store");
            s.frame();
            s.click("Apply visuals: include HUD, theme and rendering settings");
            check(!s.state.applyVisuals && s.actions.visualChanges == 1, "visuals switch dispatches its new value");
            s.click("Next Top 10");
            check(s.state.topOffset > 0 && s.state.trendingOffset == 0, "Top 10 scroll position is independent from Trending");
            s.pointerAt(s.layout.contentX()+50,s.layout.feedY()+40);s.canvas.onScroll(-3);s.frame();s.frame();
            s.click("Next Trending now");
            check(s.state.trendingOffset > 0, "Trending rail advances independently");
            s.frame();
            int cardHits = 0;
            for (Hit h : s.hits()) if (h.label.contains(" — ")) {
                cardHits++;
                check(h.rect.x() >= s.layout.contentX() && h.rect.right() <= s.layout.contentX() + s.layout.contentWidth(), "horizontal cards cannot hit beyond visible rail bounds");
                check(h.rect.y() >= s.layout.feedY() && h.rect.bottom() <= s.layout.feedY() + s.layout.feedHeight(), "card hit regions are intersected with the feed viewport");
            }
            check(cardHits >= 5, "visible shelves expose clipped card hit regions in the compact window");
            float topY = s.layout.feedY() + s.layout.heroHeight() + 20 + 60 - s.state.scroll;
            s.rgb(s.layout.contentX() + s.layout.contentWidth() + 9, topY, 254, 254, 254, "GPU rail artwork is clipped before main right padding");

            // Pointer cancellation matters for accidental drags between adjacent controls.
            Hit local = s.hit("Local"), create = s.hit("Create");
            s.press(local);
            s.frame();
            s.release(create);
            check(s.state.tab == StoreCatalog.Tab.STORE, "press on one Tab and release on another cancels activation");
            s.canvas.keyPressed(GLFW.GLFW_KEY_SLASH);
            s.frame();
            for (int code : "Forest".codePoints().toArray()) s.canvas.charTypedCodePoint(code);
            s.frame();
            check(s.state.query.equals("Forest") && s.state.results().size() == 1, "native search field accepts typing and filters results");
            s.canvas.keyPressed(GLFW.GLFW_KEY_ESCAPE);
            s.frame();
            check(s.state.query.isEmpty() && s.state.home(), "Escape clears focused search before leaving");
            s.click("Popular");
            check(s.state.menu.equals("sort"), "sort dropdown opens its native menu");
            s.click("Name");
            check(s.state.sort == StoreCatalog.Sort.NAME && s.state.menu.isEmpty(), "sort selection updates results and closes native menu");
            s.click("Category");
            s.click("Themes");
            check(s.state.category.equals("Themes") && s.state.results().stream().allMatch(item -> item.category().equals("Themes")), "native Category selection filters actual entries");
            s.click("Chat");
            check(s.actions.chats == 1, "Chat navigation calls the existing screen owner");
            check(GL11.glGetError() == GL11.GL_NO_ERROR, "standard native drawing generates no GL error");
        }
    }

    private static void scaled() throws Exception {
        try (Scene s = new Scene(1280, 960, 1.5, .82F)) {
            s.frame();
            Hit local = s.hit("Local");
            int[] point = s.screen(local.rect.x() + local.rect.width() / 2, local.rect.y() + local.rect.height() / 2);
            var inverse = s.canvas.screenToLocal(point[0], point[1]);
            check(Math.abs(inverse.x() - local.rect.x() - local.rect.width()/2) < 1.2, "logical mouse inverse matches centered parent animation scale");
            s.click("Local");
            check(s.state.tab == StoreCatalog.Tab.LOCAL, "DPI 150% plus parent scale preserves native Tab hit");
            s.click("Create");
            check(s.state.tab == StoreCatalog.Tab.CREATE, "scaled Create Tab switches view");
            s.pointerAt(s.layout.contentX()+50,s.layout.feedY()+30);s.canvas.onScroll(-5);s.frame();s.frame();
            TextField name = (TextField) s.canvas.method13221("store-create-name");
            s.clickAt(name.xA + name.widthA/2.0, name.yA + name.heightA/2.0);
            for (int code : "GPU Collection".codePoints().toArray()) s.canvas.charTypedCodePoint(code);
            s.frame();
            check(s.canvas.collectionName().equals("GPU Collection"), "scaled collection field accepts real native text input");
            s.click("Save collection");
            check(s.actions.saved.equals("GPU Collection"), "scaled Create submit dispatches collection name");
            s.capture("store-native-scaled-create.png");
            check(GL11.glGetError() == GL11.GL_NO_ERROR, "DPI/animation drawing generates no GL error");
        }
    }

    private static void shortViewport() throws Exception {
        try (Scene s = new Scene(800, 480, 1.5, 1)) {
            s.frame();
            s.click("Create");
            check(s.state.tab == StoreCatalog.Tab.CREATE, "short viewport can enter Create");
            s.frame();
            check(s.hits().stream().noneMatch(h -> h.label.equals("Save collection")), "offscreen Create action is absent from native hit regions");
            TextField hiddenName = (TextField) s.canvas.method13221("store-create-name");
            check(hiddenName.yA >= s.layout.feedY()+s.layout.feedHeight(), "short Create input starts below the visible feed");
            s.clickAt(hiddenName.xA+10,hiddenName.yA+hiddenName.heightA/2.0);
            check(!hiddenName.isFocused(), "a real input outside the clipped feed cannot receive focus");
            s.pointerAt(s.layout.contentX() + 50, s.layout.feedY() + 30);
            s.canvas.onScroll(-12);
            s.frame();s.frame();
            check(s.state.scroll > 0, "short Create viewport has usable vertical scrolling");
            s.capture("store-native-short-create.png");
            TextField name = (TextField) s.canvas.method13221("store-create-name");
            if (name.yA + name.heightA < s.layout.feedY()) {
                s.clickAt(name.xA + Math.min(20, name.widthA/2.0), name.yA + name.heightA/2.0);
                check(!name.isFocused(), "fully clipped Create input cannot receive a pointer focus above the feed");
            } else {
                notes.add("Short Create input retained in feed at final scroll; explicit clipping probe not applicable.");
            }
            name.setFocused(true);name.setText("Retained draft");s.canvas.onScroll(100);s.frame();s.canvas.charTypedCodePoint('X');
            check(!name.isFocused()&&name.getText().equals("Retained draft"),"scrolling Create input fully out of view releases keyboard focus");
            check(s.hits().stream().filter(h -> h.label.equals("Save collection")).allMatch(h -> h.rect.y() >= s.layout.feedY()), "scrolled Create action remains clipped to feed");
            s.state.tab = StoreCatalog.Tab.STORE;s.state.resetBrowse();s.canvas.syncSearch();
            s.frame();
            s.pointerAt(s.layout.contentX() + 50, s.layout.feedY() + 30);
            s.canvas.onScroll(-20);s.frame();s.frame();
            check(s.state.scroll > 0, "short discovery page scrolls its content");
            s.rgb(s.layout.contentX() + s.layout.contentWidth() - 5, s.layout.feedY() - 8, 254, 254, 254, "scrolled GPU feed cannot cover the fixed control strip");
            s.capture("store-native-short-scrolled.png");
        }
    }

    private static void shortPublish() throws Exception {
        try (Scene s = new Scene(800, 360, 1, 1)) {
            s.frame();
            s.click("+  Publish");
            check(s.state.modal == StoreState.Modal.PUBLISH, "short viewport can open Publish");
            Hit export = s.hit("Export only"), submit = s.hit("Export & submit  ↗"), source = s.hit("Daily Driver  ▾");
            check(export.rect.bottom() <= s.layout.height() && submit.rect.bottom() <= s.layout.height(), "short publish actions stay within the window");
            check(source.rect.bottom() <= export.rect.y(), "short publish source and action hit boxes do not overlap");
            s.capture("store-native-short-publish.png");
            s.click("Export only");
            check(s.actions.exports == 1 && !s.actions.submit, "short publish export dispatches without submitting");
            s.canvas.keyPressed(GLFW.GLFW_KEY_ESCAPE);s.frame();
            check(s.state.modal == StoreState.Modal.NONE, "short publish Escape restores normal view");
        }
    }

    private static final class Scene implements AutoCloseable {
        final int logicalWidth, logicalHeight, pixelWidth, pixelHeight;
        final double dpi;
        final float parentScale;
        final StoreState state = new StoreState();
        final FakeActions actions = new FakeActions(state);
        final Node root;
        final StoreCanvas canvas;
        final StoreLayout layout;
        final Target target;
        int pointerX=-500, pointerY=-500;

        Scene(int width, int height, double dpi, float parentScale) throws Exception {
            this.logicalWidth=width;this.logicalHeight=height;this.dpi=dpi;this.parentScale=parentScale;
            pixelWidth=(int)Math.round(width*dpi);pixelHeight=(int)Math.round(height*dpi);
            fixture.dimensions(width,height,pixelWidth,pixelHeight);
            target=Target.create(pixelWidth,pixelHeight);
            state.items=synthetic();state.user="GPU Fixture";state.version="5.1.0 · synthetic data";
            state.heroChangedAt=0;state.catalogueLoaded=true;
            root=new Node(width,height);root.method13279(parentScale,parentScale);
            canvas=new StoreCanvas(root,state,actions);root.addToList(canvas);
            layout=StoreLayout.fit(width,height);canvas.layout(layout);
        }
        void frame() {
            root.updatePanelDimensions(pointerX,pointerY);
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER,target.framebuffer);
            GL11.glViewport(0,0,pixelWidth,pixelHeight);GL20.glUseProgram(0);
            for(int i=0;i<Math.min(4,GL11.glGetInteger(GL13.GL_MAX_TEXTURE_UNITS));i++){GL13.glActiveTexture(GL13.GL_TEXTURE0+i);GL11.glDisable(GL11.GL_TEXTURE_2D);}
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            int[] disabled={GL11.GL_SCISSOR_TEST,GL11.GL_STENCIL_TEST,GL11.GL_BLEND,GL11.GL_ALPHA_TEST,GL11.GL_DEPTH_TEST,GL11.GL_CULL_FACE,GL11.GL_LIGHTING,GL11.GL_DITHER};
            for(int capability:disabled)GL11.glDisable(capability);
            GL11.glColorMask(true,true,true,true);GL11.glDepthMask(true);GL11.glStencilMask(255);
            GL11.glClearColor(.035F,.055F,.07F,1);GL11.glClear(GL11.GL_COLOR_BUFFER_BIT|GL11.GL_DEPTH_BUFFER_BIT|GL11.GL_STENCIL_BUFFER_BIT);
            GL11.glMatrixMode(GL11.GL_PROJECTION);GL11.glLoadIdentity();GL11.glOrtho(0,logicalWidth,logicalHeight,0,-1,1);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);GL11.glLoadIdentity();GL11.glColor4f(1,1,1,1);GlStateManager.resyncUiState();
            try(UiDrawContext context=UiDrawContext.begin(pixelWidth,pixelHeight,dpi)){root.render(context,1);}
            GL11.glFinish();
        }
        int[] screen(double x,double y){return new int[]{(int)Math.round(logicalWidth*(1-parentScale)/2.0+parentScale*(layout.x()+x)),(int)Math.round(logicalHeight*(1-parentScale)/2.0+parentScale*(layout.y()+y))};}
        void pointerAt(double x,double y){int[] p=screen(x,y);pointerX=p[0];pointerY=p[1];canvas.updatePanelDimensions(pointerX,pointerY);}
        List<Hit> hits() throws Exception {
            List<?> actual=(List<?>)field(StoreCanvas.class,"hits").get(canvas);
            List<Hit> copy=new ArrayList<>();
            for(Object hit:actual){Class<?> type=hit.getClass();copy.add(new Hit((UiRect)field(type,"rect").get(hit),(String)field(type,"label").get(hit),(boolean)field(type,"enabled").get(hit)));}
            return copy;
        }
        Hit hit(String label) throws Exception {return hits().stream().filter(h->h.label.equals(label)).findFirst().orElseThrow(()->new AssertionError("Missing native hit: "+label+"; page="+state.page+" tab="+state.tab+" modal="+state.modal));}
        void click(String label) throws Exception {Hit h=hit(label);require(h.enabled,"test target is enabled: "+label);press(h);frame();release(h);frame();}
        void press(Hit h){pointerAt(h.rect.x()+h.rect.width()/2,h.rect.y()+h.rect.height()/2);canvas.onClick(pointerX,pointerY,0);}
        void release(Hit h){pointerAt(h.rect.x()+h.rect.width()/2,h.rect.y()+h.rect.height()/2);canvas.onClick2(pointerX,pointerY,0);}
        void clickAt(double x,double y){pointerAt(x,y);canvas.onClick(pointerX,pointerY,0);frame();canvas.onClick2(pointerX,pointerY,0);frame();}
        void rgb(double x,double y,int red,int green,int blue,String message){int[] pos=screen(x,y);int value=pixel((int)Math.floor(pos[0]*dpi),(int)Math.floor(pos[1]*dpi));check(Math.abs((value>>16&255)-red)<=2&&Math.abs((value>>8&255)-green)<=2&&Math.abs((value&255)-blue)<=2&&(value>>>24)>250,message+" (ARGB="+Integer.toHexString(value)+")");}
        int pixel(int x,int y){ByteBuffer p=BufferUtils.createByteBuffer(4);GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT,1);GL11.glReadPixels(x,pixelHeight-y-1,1,1,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,p);return (p.get(3)&255)<<24|(p.get(0)&255)<<16|(p.get(1)&255)<<8|p.get(2)&255;}
        int distinctArtwork(){java.util.Set<Integer> colors=new java.util.HashSet<>();
            for(int y=12;y<layout.heroHeight()-12;y+=13)for(int x=layout.contentWidth()/2;x<layout.contentWidth()-20;x+=19){int[] p=screen(layout.contentX()+x,layout.feedY()+y);colors.add(pixel((int)(p[0]*dpi),(int)(p[1]*dpi)));}return colors.size();}
        void capture(String name) throws Exception {
            ByteBuffer pixels=BufferUtils.createByteBuffer(pixelWidth*pixelHeight*4);GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT,1);GL11.glReadPixels(0,0,pixelWidth,pixelHeight,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,pixels);
            BufferedImage image=new BufferedImage(pixelWidth,pixelHeight,BufferedImage.TYPE_INT_ARGB);
            for(int y=0;y<pixelHeight;y++)for(int x=0;x<pixelWidth;x++){int index=((pixelHeight-1-y)*pixelWidth+x)*4;image.setRGB(x,y,(pixels.get(index+3)&255)<<24|(pixels.get(index)&255)<<16|(pixels.get(index+1)&255)<<8|pixels.get(index+2)&255);}
            require(ImageIO.write(image,"png",OUTPUT.resolve(name).toFile()),"PNG writer");notes.add("GPU readback: "+OUTPUT.resolve(name).toAbsolutePath());
        }
        @Override public void close(){canvas.close();target.close();}
    }

    private record Hit(UiRect rect,String label,boolean enabled) { }
    private static final class Node extends CustomGuiScreen {
        Node(int width,int height){super(null,"fixture-root",0,0,width,height,ColorHelper.field27961,null,null);setListening(false);}
    }
    private static List<StoreCatalog.Item> synthetic(){
        List<StoreCatalog.Item> items=new ArrayList<>();String[] names={"Jello Essentials","Forest Studio","After Hours","Daily Driver","Minimal HUD","Motion Kit","Precision","Atelier","Wayfinder","Clear View","Terrain","Focus"};
        for(int i=0;i<names.length;i++){
            Profile local=i%3==0?new Profile(i==3?"Daily Driver":names[i],new JsonObject()):null;
            items.add(new StoreCatalog.Item("fixture:"+i,names[i],i%2==0?"Jello Team":"GPU Author","Synthetic catalogue fixture. The production native canvas draws this entry without reading a saved configuration.",i%2==0?"Configs":"Themes",28400-i*1700,1000+i,i<3,i%2==0,i%3,local,null));
        }
        // Stable first installed option makes source cycling/export assertions deterministic.
        var daily=items.remove(3);items.add(0,daily);
        return List.copyOf(items);
    }
    private static final class FakeActions implements StoreCanvas.Actions {
        final StoreState state;int activations,backs,chats,visualChanges,exports;StoreCatalog.Item activated;String saved="";boolean submit;
        FakeActions(StoreState state){this.state=state;}
        public void back(){backs++;}public void closeWindow(){backs++;}public void openChat(){chats++;}public void openRecording(){}public void refresh(){}public void openFolder(){}
        public void activate(StoreCatalog.Item item){activations++;activated=item;}public void saveCurrent(){}public void saveAs(String name){saved=name;}
        public void export(StoreCatalog.Item item,boolean submit){exports++;this.submit=submit;}
        public void setVisuals(boolean value){visualChanges++;state.applyVisuals=value;}
    }
    private record Target(int framebuffer,int texture,int depthStencil) implements AutoCloseable {
        static Target create(int width,int height){int texture=GL11.glGenTextures();GL11.glBindTexture(GL11.GL_TEXTURE_2D,texture);GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MIN_FILTER,GL11.GL_LINEAR);GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_MAG_FILTER,GL11.GL_LINEAR);GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_S,GL12.GL_CLAMP_TO_EDGE);GL11.glTexParameteri(GL11.GL_TEXTURE_2D,GL11.GL_TEXTURE_WRAP_T,GL12.GL_CLAMP_TO_EDGE);GL11.glTexImage2D(GL11.GL_TEXTURE_2D,0,GL11.GL_RGBA8,width,height,0,GL11.GL_RGBA,GL11.GL_UNSIGNED_BYTE,(ByteBuffer)null);
            int fbo=GL30.glGenFramebuffers();GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER,fbo);GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER,GL30.GL_COLOR_ATTACHMENT0,GL11.GL_TEXTURE_2D,texture,0);
            int depth=GL30.glGenRenderbuffers();GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER,depth);GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER,GL30.GL_DEPTH24_STENCIL8,width,height);GL30.glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER,GL30.GL_DEPTH_STENCIL_ATTACHMENT,GL30.GL_RENDERBUFFER,depth);GL11.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0);require(GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER)==GL30.GL_FRAMEBUFFER_COMPLETE,"complete fixture FBO");return new Target(fbo,texture,depth);}
        public void close(){GL30.glDeleteFramebuffers(framebuffer);GL11.glDeleteTextures(texture);GL30.glDeleteRenderbuffers(depthStencil);}
    }
    private static final class Fixture implements AutoCloseable {
        final Field minecraftSingleton,clientSingleton;final Object previousMinecraft,previousClient;final MainWindow mainWindow;
        Fixture() throws Exception {
            Unsafe unsafe=(Unsafe)field(Unsafe.class,"theUnsafe").get(null);
            minecraftSingleton=field(Minecraft.class,"instance");previousMinecraft=minecraftSingleton.get(null);
            Minecraft minecraft=(Minecraft)unsafe.allocateInstance(Minecraft.class);mainWindow=(MainWindow)unsafe.allocateInstance(MainWindow.class);
            field(MainWindow.class,"handle").setLong(mainWindow,window);field(MainWindow.class,"guiScaleFactor").setDouble(mainWindow,1);
            field(Minecraft.class,"mainWindow").set(minecraft,mainWindow);minecraftSingleton.set(null,minecraft);
            clientSingleton=field(Client.class,"instance");previousClient=clientSingleton.get(null);Client client=(Client)unsafe.allocateInstance(Client.class);client.clientMode=ClientMode.JELLO;client.config=new JsonObject();clientSingleton.set(null,client);
        }
        void dimensions(int width,int height,int pixelWidth,int pixelHeight) throws Exception {
            for(String name:new String[]{"width","scaledWidth"})field(MainWindow.class,name).setInt(mainWindow,width);
            for(String name:new String[]{"height","scaledHeight"})field(MainWindow.class,name).setInt(mainWindow,height);
            field(MainWindow.class,"framebufferWidth").setInt(mainWindow,pixelWidth);field(MainWindow.class,"framebufferHeight").setInt(mainWindow,pixelHeight);
        }
        public void close() throws Exception {clientSingleton.set(null,previousClient);minecraftSingleton.set(null,previousMinecraft);}
    }
    private static Field field(Class<?> type,String name) throws Exception {Field field=type.getDeclaredField(name);field.setAccessible(true);return field;}
    private static void run(String label,Checked action){try{action.run();notes.add("Completed: "+label);}catch(Throwable error){failures.add(label+": "+error);error.printStackTrace(System.err);}}
    private static void check(boolean condition,String message){assertions++;if(!condition)failures.add(message);}
    private static void require(boolean condition,String message){assertions++;if(!condition)throw new AssertionError(message);}
    private interface Checked {void run() throws Exception;}
}
