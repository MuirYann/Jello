package com.mentalfrostbyte.jello.gui.combined;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.gui.base.interfaces.Class7261;
import com.mentalfrostbyte.jello.gui.base.interfaces.IGuiEventListener;
import com.mentalfrostbyte.jello.gui.base.interfaces.IWidthSetter;
import com.mentalfrostbyte.jello.gui.impl.jello.buttons.ScrollableContentPanel;
import com.mentalfrostbyte.jello.gui.impl.jello.buttons.TextField;
import com.mentalfrostbyte.jello.util.client.render.theme.ColorHelper;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.client.render.ui.UiDrawContext;
import com.mentalfrostbyte.jello.util.client.render.ui.UiRect;
import com.mentalfrostbyte.jello.util.client.render.ui.UiTransform;
import com.mentalfrostbyte.jello.util.system.other.GsonUtil;
import org.newdawn.slick.TrueTypeFont;
import com.mojang.blaze3d.platform.GlStateManager;
import org.lwjgl.opengl.GL11;

import java.util.ArrayList;
import java.util.ConcurrentModificationException;
import java.util.List;

public class CustomGuiScreen implements IGuiEventListener {
    private final List<CustomGuiScreen> children = new ArrayList<>();
    private final List<CustomGuiScreen> reorderScratch = new ArrayList<>();
    private boolean childrenOrderDirty = true;
    private final List<IWidthSetter> field20894 = new ArrayList<>();
    private final List<CustomGuiScreen> pendingChildren = new ArrayList<>();
    private final List<CustomGuiScreen> field20918 = new ArrayList<>();
    private final List<Class7914> field20920 = new ArrayList<>();
    private final List<MouseListener> mouseButtonListeners = new ArrayList<>();
    private final List<IRunnable> runnables = new ArrayList<>();
    private final List<KeyPressedListener> keyPressedListeners = new ArrayList<>();
    private final List<CharTypedListener> charTypedListeners = new ArrayList<>();
    public String name;
    public CustomGuiScreen parent;
    public int xA;
    public int yA;
    public int widthA;
    public int heightA;
    public float field20899 = 1.0F;
    public float field20900 = 1.0F;
    public int field20901 = 0;
    public int field20902 = 0;
    public boolean visible;
    public boolean hovered;
    public boolean focused;
    public boolean reAddChildren;
    public boolean field20907;
    public boolean field20908;
    public boolean field20909;
    public boolean listening;
    public boolean saveSize;
    public String text;
    public TrueTypeFont font;
    public ColorHelper textColor;
    private final ArrayList<Runnable> runOnDimensionUpdate = new ArrayList<Runnable>();
    private boolean field20917;
    private CustomGuiScreen focusedChild;
    private int heightO;
    private int widthO;

    public CustomGuiScreen(CustomGuiScreen parent, String name) {
        this(parent, name, 0, 0, 0, 0);
    }

    public CustomGuiScreen(CustomGuiScreen parent, String name, int xA, int yA, int widthA, int heightA) {
        this(parent, name, xA, yA, widthA, heightA, ColorHelper.field27961);
    }

    public CustomGuiScreen(CustomGuiScreen parent, String name, int xA, int yA, int widthA, int heightA, ColorHelper textColor) {
        this(parent, name, xA, yA, widthA, heightA, textColor, null);
    }

    public CustomGuiScreen(CustomGuiScreen parent, String name, int xA, int yA, int widthA, int heightA, ColorHelper textColor, String text) {
        this(parent, name, xA, yA, widthA, heightA, textColor, text, ResourceRegistry.JelloLightFont25);
    }














    public CustomGuiScreen(CustomGuiScreen parent, String name, int xA, int yA, int widthA, int heightA, ColorHelper textColor, String text, TrueTypeFont font) {
        this.name = name;
        this.parent = parent;
        this.xA = xA;
        this.yA = yA;
        this.widthA = widthA;
        this.heightA = heightA;
        this.text = text;
        this.textColor = textColor;
        this.font = font;
        this.visible = true;
        this.hovered = true;
        this.listening = true;
        this.saveSize = false;
    }

    private void reorderChildren() {
        if (!this.childrenOrderDirty) return;
        this.childrenOrderDirty = false;
        this.reorderScratch.clear();
        this.reorderScratch.addAll(this.children);
        for (CustomGuiScreen screen : this.reorderScratch) {
            if (screen.shouldReAddChildren()) {
                this.children.remove(screen);
                this.children.add(screen);
            }

            if (screen.method13293()) {
                this.children.remove(screen);
                this.children.add(0, screen);
            }
        }
    }

    public CustomGuiScreen method13221(String var1) {
        for (CustomGuiScreen var5 : this.children) {
            if (var5.getName().equals(var1)) {
                return var5;
            }
        }

        return null;
    }

    public void runThisOnDimensionUpdate(Runnable that) {
        synchronized (this) {
            if (that != null) {
                this.runOnDimensionUpdate.add(that);
            }
        }
    }












    private void processPendingChildren() {
        for (CustomGuiScreen child : this.field20918) {
            this.children.remove(child);
            this.pendingChildren.remove(child);
            if (this.focusedChild == child) this.focusedChild = null;
        }
        if (!this.field20918.isEmpty() || !this.pendingChildren.isEmpty()) this.childrenOrderDirty = true;
        this.field20918.clear();
        this.children.addAll(this.pendingChildren);
        this.pendingChildren.clear();
        if (this.focusedChild != null && this.children.contains(this.focusedChild)
                && this.children.get(this.children.size() - 1) != this.focusedChild) {
            this.children.remove(this.focusedChild);
            this.children.add(this.focusedChild);
            this.childrenOrderDirty = true;
        }
        this.reorderChildren();
    }

    public void updatePanelDimensions(int mouseX, int mouseY) {
        this.widthO = mouseY;
        this.heightO = mouseX;
        List<Runnable> callbacks;
        synchronized (this) {
            callbacks = this.runOnDimensionUpdate.isEmpty() ? List.of() : new ArrayList<>(this.runOnDimensionUpdate);
            this.runOnDimensionUpdate.clear();
        }
        this.field20917 = true;
        try {
            for (Runnable callback : callbacks) callback.run();
            this.processPendingChildren();
            this.field20908 = this.isVisible() && this.method13229(mouseX, mouseY);
            for (CustomGuiScreen child : this.children) child.updatePanelDimensions(mouseX, mouseY);
            this.field20909 &= this.field20908;
            for (IWidthSetter setter : this.method13260()) {
                if (this.visible) setter.setWidth(this, this.getParent());
            }
        } finally {
            this.field20917 = false;
            this.processPendingChildren();
        }
    }

    public void method13224() {
        UiDrawContext context = UiDrawContext.current();
        if (context != null && context.isRendering(this)) {
            context.setComponentTransform(this.getRenderTransform());
            return;
        }
        GL11.glTranslatef(this.getXA() + this.getWidthA() * 0.5F, this.getYA() + this.getHeightA() * 0.5F, 0);
        GL11.glScalef(this.method13273(), this.method13275(), 1);
        GL11.glTranslatef(-this.getXA() - this.getWidthA() * 0.5F, -this.getYA() - this.getHeightA() * 0.5F, 0);
    }

    public void method13225() {
        UiDrawContext context = UiDrawContext.current();
        if (context != null && context.isRendering(this)) {
            context.setComponentTransform(this.getRenderTransform());
        } else {
            GL11.glTranslatef(this.method13280(), this.method13282(), 0);
        }
    }

    /** Draw a component through its inherited transform, clip and opacity state. */
    public final void render(UiDrawContext context, float opacity) {
        if (!this.isSelfVisible() || !(opacity > 0)) return;
        boolean wasTraversing = this.field20917;
        this.field20917 = true;
        try (UiDrawContext.Scope ignored = context.component(this, opacity)) {
            context.setComponentTransform(this.getRenderTransform());
            // Inherited opacity lives in the context; the legacy parameter now carries
            // only local visual effects, so descendants do not multiply it twice.
            this.draw(1.0F);
        } finally {
            this.field20917 = wasTraversing;
            if (!wasTraversing) this.processPendingChildren();
        }
    }

    /** Compatibility entry for screens with custom child ordering. */
    public final void render(float opacity) {
        UiDrawContext context = UiDrawContext.current();
        if (context != null) render(context, opacity);
        else {
            GL11.glPushMatrix();
            try { draw(opacity); } finally { GL11.glPopMatrix(); }
        }
    }

    protected double getVisualOffsetX() { return this.field20901; }
    protected double getVisualOffsetY() { return this.field20902; }
    protected UiTransform getContentTransform() { return UiTransform.IDENTITY; }

    private UiTransform getRenderTransform() {
        // Legacy draw methods use parent coordinates, whereas hit testing uses local ones.
        return UiTransform.component(this.xA, this.yA, this.widthA, this.heightA,
                this.field20899, this.field20900, this.getVisualOffsetX(), this.getVisualOffsetY())
                .translate(-this.xA, -this.yA);
    }

    public UiTransform getScreenTransform() {
        UiTransform local = UiTransform.component(this.xA, this.yA, this.widthA, this.heightA,
                this.field20899, this.field20900, this.getVisualOffsetX(), this.getVisualOffsetY());
        return this.parent == null ? local : this.parent.getChildrenScreenTransform().multiply(local);
    }

    public UiTransform getChildrenScreenTransform() {
        return this.getScreenTransform().multiply(this.getContentTransform());
    }

    public UiTransform.Point screenToLocal(double x, double y) {
        return this.getScreenTransform().inverse(x, y);
    }

    public void draw(float opacity) {
        this.drawChildren(opacity);
    }

    public final void drawChildren(float opacity) {
        GlStateManager.enableAlphaTest();
        GlStateManager.alphaFunc(GL11.GL_ALWAYS, 0.0F);
        UiDrawContext context = UiDrawContext.current();
        if (context != null) {
            try (UiDrawContext.Scope ignored = context.push()) {
                context.translate(this.getXA(), this.getYA());
                context.apply(this.getContentTransform());
                if (!context.isClippedOut()) {
                    for (CustomGuiScreen child : this.children) child.render(context, opacity);
                }
            }
        } else {
            GL11.glPushMatrix();
            try {
                GL11.glTranslatef(this.getXA(), this.getYA(), 0);
                UiTransform content = this.getContentTransform();
                GL11.glMultMatrixd(new double[]{content.m00(), content.m10(), 0, 0,
                        content.m01(), content.m11(), 0, 0, 0, 0, 1, 0, content.tx(), content.ty(), 0, 1});
                for (CustomGuiScreen child : this.children) {
                    if (child.isSelfVisible()) child.render(opacity);
                }
            } finally {
                GL11.glPopMatrix();
            }
        }
    }

    public boolean method13227() {
        for (CustomGuiScreen var4 : this.getChildren()) {
            if (var4 instanceof TextField && var4.focused) {
                return true;
            }

            if (var4.method13227()) {
                return true;
            }
        }

        return false;
    }

    public void modifierPressed(int var1) {
        for (CustomGuiScreen var5 : this.children) {
            if (var5.isHovered() && var5.isSelfVisible()) {
                var5.modifierPressed(var1);
            }
        }
    }

    public void charTypedCodePoint(int codePoint) {
        if (!Character.isValidCodePoint(codePoint)) return;
        for (CustomGuiScreen child : this.children) {
            boolean focusedBranch = child.isFocused() || child.method13227();
            if ((child.isHovered() || focusedBranch) && child.isSelfVisible()) child.charTypedCodePoint(codePoint);
        }
        for (char unit : Character.toChars(codePoint)) this.callCharTypedListeners(unit);
    }

    @Override
    public void charTyped(char typed) {
        for (CustomGuiScreen var5 : this.children) {
            boolean focusedBranch = var5.isFocused() || var5.method13227();
            if ((var5.isHovered() || focusedBranch) && var5.isSelfVisible()) {
                var5.charTyped(typed);
            }
        }

        this.callCharTypedListeners(typed);
    }

    @Override
    public void keyPressed(int keyCode) {
        for (CustomGuiScreen child : this.children) {
            boolean focusedBranch = child.isFocused() || child.method13227();
            if ((child.isHovered() || focusedBranch) && child.isSelfVisible()) {
                child.keyPressed(keyCode);
            }
        }

        this.callKeyPressedListeners(keyCode);
    }

    @Override
    public boolean onClick(int mouseX, int mouseY, int mouseButton) {
        boolean var6 = false;

        for (int var7 = this.children.size() - 1; var7 >= 0; var7--) {
            CustomGuiScreen var8 = this.children.get(var7);
            boolean var9 = var8.getParent() != null
                    && var8.getParent() instanceof ScrollableContentPanel
                    && var8.getParent().method13114(mouseX, mouseY)
                    && var8.getParent().isSelfVisible()
                    && var8.getParent().isHovered();
            if (var6 || !var8.isHovered() || !var8.isSelfVisible() || !var8.method13114(mouseX, mouseY) && !var9) {
                var8.setFocused(false);
                if (var8 != null) {
                    for (CustomGuiScreen var12 : var8.getChildren()) {
                        var12.setFocused(false);
                    }
                }
            } else {
                var8.onClick(mouseX, mouseY, mouseButton);
                var6 = !var9;
            }
        }

        if (!var6) {
            this.field20909 = this.field20908 = true;
            this.method13242();
            this.method13248(mouseButton);
            return false;
        } else {
            return true;
        }
    }

    @Override
    public void onClick2(int mouseX, int mouseY, int mouseButton) {
        this.field20908 = this.method13114(mouseX, mouseY);

        for (CustomGuiScreen var7 : this.children) {
            if (var7.isHovered() && var7.isSelfVisible()) {
                var7.onClick2(mouseX, mouseY, mouseButton);
            }
        }

        this.onMouseButtonUsed(mouseButton);
        if (this.method13212() && this.method13298()) {
            this.onClick3(mouseX, mouseY, mouseButton);
        }

        this.field20909 = false;
    }

    @Override
    public void onClick3(int mouseX, int mouseY, int mouseButton) {
        this.onClick(mouseButton);
    }

    @Override
    public void onScroll(float scroll) {
        for (CustomGuiScreen var5 : this.children) {
            if (var5.isHovered() && var5.isSelfVisible()) {
                var5.onScroll(scroll);
            }
        }
    }

    public boolean method13114(int mouseX, int mouseY) {
        UiTransform.Point local = this.screenToLocal(mouseX, mouseY);
        return new UiRect(0, 0, this.widthA, this.heightA).contains(local.x(), local.y())
                && this.isWithinAncestorClips(mouseX, mouseY);
    }

    protected boolean isWithinAncestorClips(int mouseX, int mouseY) {
        for (CustomGuiScreen ancestor = this.parent; ancestor != null; ancestor = ancestor.parent) {
            if (ancestor instanceof ScrollableContentPanel panel && panel.isScissor()) {
                UiTransform.Point clipped = ancestor.screenToLocal(mouseX, mouseY);
                if (!new UiRect(0, 0, ancestor.widthA, ancestor.heightA).contains(clipped.x(), clipped.y())) return false;
            }
        }
        return true;
    }

    public boolean method13228(int var1, int var2, boolean var3) {
        boolean var6 = this.method13114(var1, var2);
        if (var6 && this.parent != null) {
            if (var3) {
                for (CustomGuiScreen var8 : this.getChildren()) {
                    if (var8.isSelfVisible() && var8.method13114(var1, var2)) {
                        return false;
                    }
                }
            }

            CustomGuiScreen var11 = this;

            for (CustomGuiScreen var12 = this.getParent(); var12 != null; var12 = var12.getParent()) {
                for (int var9 = var12.findChild(var11) + 1; var9 < var12.getChildren().size(); var9++) {
                    CustomGuiScreen var10 = var12.getChildren().get(var9);
                    if (var10 != var11 && var10.isSelfVisible() && var10.method13114(var1, var2)) {
                        return false;
                    }
                }

                var11 = var12;
            }
        }

        return var6;
    }

    public boolean method13229(int var1, int var2) {
        return this.method13228(var1, var2, true);
    }

    public void addToList(CustomGuiScreen var1) {
        if (var1 != null) {
            for (CustomGuiScreen var5 : this.getChildren()) {
                if (var5.getName().equals(var1.getName())) {
                    System.out.println("Children with duplicate IDs! Child with id \"" + var5.getName() + "\" already exists in view \"" + this.getName() + "\"!");
                    return;
                }
            }

            var1.setParent(this);
            this.childrenOrderDirty = true;
            if (this.field20917) {
                this.pendingChildren.add(var1);
            } else {
                try {
                    this.children.add(var1);
                } catch (ConcurrentModificationException var6) {
                    this.pendingChildren.add(var1);
                }
            }
        }
    }

    public boolean isntQueue(String var1) {
        for (CustomGuiScreen var5 : this.getChildren()) {
            if (var5.getName().equals(var1)) {
                return true;
            }
        }

        return false;
    }

    public void method13232(CustomGuiScreen var1) {
        if (var1 != null) {
            for (CustomGuiScreen var5 : this.getChildren()) {
                if (var5.getName().equals(var1.getName())) {
                    throw new RuntimeException("Children with duplicate IDs!");
                }
            }

            var1.setParent(this);
            this.pendingChildren.add(var1);
        }
    }

    public void showAlert(CustomGuiScreen var1) {
        if (var1 != null) {
            for (CustomGuiScreen var5 : this.getChildren()) {
                if (var5.getName().equals(var1.getName())) {
                    throw new RuntimeException("Children with duplicate IDs!");
                }
            }

            var1.setParent(this);

            try {
                this.children.add(var1);
            } catch (ConcurrentModificationException var6) {
            }
        }
    }

    public void method13234(CustomGuiScreen var1) {
        if (this.field20917) {
            this.field20918.add(var1);
        } else {
            this.removeChildren(var1);
        }
    }

    public void removeChildren(CustomGuiScreen guiIn) {
        this.childrenOrderDirty = true;
        this.children.remove(guiIn);
        if (this.focusedChild != null && this.focusedChild.equals(guiIn)) {
            this.focusedChild = null;
        }

        this.pendingChildren.remove(guiIn);
    }

    public void method13237(CustomGuiScreen var1) {
        for (CustomGuiScreen var5 : this.getChildren()) {
            if (var5.name.equals(var1.name)) {
                this.method13234(var5);
            }
        }
    }

    public void clearChildren() {
        this.children.clear();
    }

    public boolean hasChild(CustomGuiScreen child) {
        return this.children.contains(child);
    }

    public int findChild(CustomGuiScreen child) {
        return this.children.indexOf(child);
    }

    public List<CustomGuiScreen> getChildren() {
        return this.children;
    }

    public void method13242() {
        this.setFocused(true);
        if (this.parent != null) {
            this.parent.focusedChild = this;
            this.parent.childrenOrderDirty = true;
            this.parent.method13242();
        }
    }

    public void method13243() {
        for (CustomGuiScreen var4 : this.parent.getChildren()) {
            if (var4 == this) {
                return;
            }

            var4.method13242();
        }
    }

    public JsonObject toConfigWithExtra(JsonObject config) {
        if (this.isListening()) {
            config.addProperty("id", this.getName());
            config.addProperty("x", this.getXA());
            config.addProperty("y", this.getYA());
            if (this.shouldSaveSize()) {
                config.addProperty("width", this.getWidthA());
                config.addProperty("height", this.getHeightA());
            }

            config.addProperty("index", this.parent == null ? 0 : this.parent.findChild(this));
            return this.toConfig(config);
        } else {
            return config;
        }
    }

    public final JsonObject toConfig(JsonObject base) {
        JsonArray children = new JsonArray();

        for (CustomGuiScreen child : this.children) {
            if (child.isListening()) {
                JsonObject var7 = child.toConfigWithExtra(new JsonObject());
                if (var7.size() > 0) {
                    children.add(var7);
                }
            }
        }

        base.add("children", children);
        return base;
    }

    public void loadConfig(JsonObject config) {
        if (this.isListening()) {
            this.xA = GsonUtil.getIntOrDefault(config, "x", this.xA);
            this.yA = GsonUtil.getIntOrDefault(config, "y", this.yA);
            if (this.shouldSaveSize()) {
                this.widthA = GsonUtil.getIntOrDefault(config, "width", this.widthA);
                this.heightA = GsonUtil.getIntOrDefault(config, "height", this.heightA);
            }

            JsonArray children = GsonUtil.getJSONArrayOrNull(config, "children");
            if (children != null) {
                List<CustomGuiScreen> childrenArray = new ArrayList<>(this.children);

                for (int i = 0; i < children.size(); i++) {
                    JsonObject childJson = null;
                    try {
                        childJson = children.get(i).getAsJsonObject();
                    } catch (JsonParseException e) {
                        throw new RuntimeException(e);
                    }
                    String id = GsonUtil.getStringOrDefault(childJson, "id", null);
                    int index = GsonUtil.getIntOrDefault(childJson, "index", -1);

                    for (CustomGuiScreen child : childrenArray) {
                        if (child.getName().equals(id)) {
                            child.loadConfig(childJson);
                            if (index >= 0) {
                                this.children.remove(child);
                                if (index > this.children.size()) {
                                    this.children.add(child);
                                } else {
                                    this.children.add(index, child);
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Override
    public boolean equals(Object other) {
        if (this != other) {
            if (!(other instanceof CustomGuiScreen to)) {
                return false;
            } else {
                return this.name.equals(to.name) && (this.getParent() == null || this.getParent().equals(to.getParent()));
            }
        } else {
            return true;
        }
    }

    public void method13246(Class7261 var1) {
        var1.method22796(this);
    }

    public final CustomGuiScreen method13247(Class7914 var1) {
        this.field20920.add(var1);
        return this;
    }

    public void method13248(int var1) {
        for (Class7914 var5 : this.field20920) {
            var5.method26544(this, var1);
        }
    }

    public CustomGuiScreen method13249(MouseListener var1) {
        this.mouseButtonListeners.add(var1);
        return this;
    }

    public void onMouseButtonUsed(int mouseButton) {
        for (MouseListener mouse : this.mouseButtonListeners) {
            mouse.mouseButtonUsed(this, mouseButton);
        }
    }

    public CustomGuiScreen onClick(IRunnable runnable) {
        this.runnables.add(runnable);
        return this;
    }

    public void onClick(int mouseButton) {
        for (IRunnable IRunnable : this.runnables) {
            IRunnable.run(this, mouseButton);
        }
    }

    public final void addKeyPressListener(KeyPressedListener listener) {
        this.keyPressedListeners.add(listener);
    }

    public void callKeyPressedListeners(int key) {
        for (KeyPressedListener listener : this.keyPressedListeners) {
            listener.keyPressed(this, key);
        }
    }

    public void callCharTypedListeners(char chr) {
        for (CharTypedListener listener : this.charTypedListeners) {
            listener.charTyped(chr);
        }
    }

    public String getName() {
        return this.name;
    }

    public CustomGuiScreen getParent() {
        return this.parent;
    }

    public void setParent(CustomGuiScreen var1) {
        this.parent = var1;
    }

    public List<IWidthSetter> method13260() {
        return this.field20894;
    }

    public void setSize(IWidthSetter var1) {
        this.field20894.add(var1);
    }

    public int getXA() {
        return this.xA;
    }

    public void setXA(int var1) {
        this.xA = var1;
    }

    public int getYA() {
        return this.yA;
    }

    public void setYA(int var1) {
        this.yA = var1;
    }

    public int getWidthA() {
        return this.widthA;
    }

    public void setWidthA(int var1) {
        this.widthA = var1;
    }

    public int getHeightA() {
        return this.heightA;
    }

    public void setHeightA(int var1) {
        this.heightA = var1;
    }

    public int method13271() {
        return this.parent == null ? this.xA : this.parent.method13271() + this.xA;
    }

    public int method13272() {
        return this.parent == null ? this.yA : this.parent.method13272() + this.yA;
    }

    public float method13273() {
        return this.field20899;
    }

    public float method13275() {
        return this.field20900;
    }

    public void method13277(float var1) {
        this.field20899 = var1;
    }

    public void method13278(float var1) {
        this.field20900 = var1;
    }

    public void method13279(float var1, float var2) {
        this.field20899 = var1;
        this.field20900 = var2;
    }

    public int method13280() {
        return this.field20901;
    }

    public int method13282() {
        return this.field20902;
    }

    public void method13284(int var1) {
        this.field20901 = var1;
    }

    public void drawBackground(int var1) {
        this.field20902 = var1;
    }

    public void draw(int var1, int var2) {
        this.field20901 = var1;
        this.field20902 = var2;
    }






    public boolean isSelfVisible() {
        return this.visible;
    }

    public void setSelfVisible(boolean visible) {
        this.visible = visible;
    }





    public boolean isVisible() {
        return this.parent == null ? this.visible : this.visible && this.parent.isVisible();
    }




    public boolean shouldReAddChildren() {
        return this.reAddChildren;
    }

    public void setReAddChildren(boolean reAddChildren) {
        if (this.reAddChildren != reAddChildren && this.parent != null) this.parent.childrenOrderDirty = true;
        this.reAddChildren = reAddChildren;
    }

    public boolean method13293() {
        return this.field20907;
    }

    public void method13294(boolean var1) {
        if (this.field20907 != var1 && this.parent != null) this.parent.childrenOrderDirty = true;
        this.field20907 = var1;
    }

    public boolean isHovered() {
        return this.hovered;
    }

    public void setHovered(boolean hovered) {
        this.hovered = hovered;
    }

    public boolean isFocused() {
        return this.focused;
    }

    public void setFocused(boolean focused) {
        this.focused = focused;
    }

    public boolean method13298() {
        return this.field20908;
    }

    public boolean method13212() {
        return this.field20909;
    }

    public boolean isListening() {
        return this.listening;
    }

    public void setListening(boolean listening) {
        this.listening = listening;
    }

    public boolean shouldSaveSize() {
        return this.saveSize;
    }

    public String getText() {
        return this.text;
    }

    public void setText(String text) {
        this.text = text;
    }

    public TrueTypeFont getFont() {
        return this.font;
    }

    public void setFont(TrueTypeFont font) {
        this.font = font;
    }

    public ColorHelper getTextColor() {
        return this.textColor;
    }

    public void setTextColor(ColorHelper textColor) {
        this.textColor = textColor;
    }

    public int getHeightO() {
        return this.heightO;
    }

    public int getWidthO() {
        return this.widthO;
    }

    public interface IRunnable {
        void run(CustomGuiScreen parent, int mouseButton);
    }

    public interface CharTypedListener {
        void charTyped(char chr);
    }

    public interface MouseListener {
        void mouseButtonUsed(CustomGuiScreen screen, int mouseButton);
    }

    public interface KeyPressedListener {
        void keyPressed(CustomGuiScreen screen, int key);
    }

    public interface Class7914 {
        void method26544(CustomGuiScreen screen, int var2);
    }
}
