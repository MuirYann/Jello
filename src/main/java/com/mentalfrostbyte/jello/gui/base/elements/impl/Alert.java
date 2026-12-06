package com.mentalfrostbyte.jello.gui.base.elements.impl;

import com.mentalfrostbyte.jello.managers.GuiManager;
import com.mentalfrostbyte.Client;
import com.mentalfrostbyte.jello.gui.base.alerts.AlertComponent;
import com.mentalfrostbyte.jello.gui.base.alerts.ComponentType;
import com.mentalfrostbyte.jello.gui.base.animations.Animation;
import com.mentalfrostbyte.jello.gui.base.elements.Element;
import com.mentalfrostbyte.jello.gui.base.elements.impl.button.Button;
import com.mentalfrostbyte.jello.gui.combined.AnimatedIconPanel;
import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.gui.impl.jello.altmanager.AltManagerScreen;
import com.mentalfrostbyte.jello.gui.impl.jello.buttons.TextField;
import com.mentalfrostbyte.jello.managers.util.account.microsoft.Account;
import com.mentalfrostbyte.jello.util.client.network.microsoft.CookieLoginUtil;
import com.mentalfrostbyte.jello.util.client.network.microsoft.MicrosoftLoginUtil;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.client.render.ui.UiTransform;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.client.render.theme.ColorHelper;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;
import com.mentalfrostbyte.jello.util.system.FileUtil;
import com.mentalfrostbyte.jello.util.system.math.smoothing.QuadraticEasing;
import net.minecraft.client.Minecraft;
import org.newdawn.slick.opengl.Texture;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class Alert extends Element {
    public CustomGuiScreen screen;
    public String alertName;
    public Texture field21281;
    private final Animation field21282 = new Animation(285, 100);
    public boolean field21283;
    public int field21284 = 240;
    public int field21285 = 0;
    private Map<String, String> inputMap;
    private final List<Class9448> field21287 = new ArrayList<>();

    public List<Button> buttons = new ArrayList<>();

    public Alert(CustomGuiScreen screen, String iconName, boolean var3, String name, AlertComponent... var5) {
        super(screen, iconName, 0, 0, GuiManager.getScreenWidth(), GuiManager.getScreenHeight(), false);
        this.field21283 = var3;
        this.alertName = name;
        this.setHovered(false);
        this.setReAddChildren(false);
        this.method13243();
        TextField var8 = null;
        TextField var9 = null;

        for (AlertComponent var13 : var5) {
            this.field21285 = this.field21285 + var13.field44773 + 10;
        }

        this.field21285 -= 10;
        this.addToList(
                this.screen = new CustomGuiScreen(
                        this, "modalContent", (this.widthA - this.field21284) / 2, (this.heightA - this.field21285) / 2, this.field21284, this.field21285
                )
        );
        int var17 = 0;
        int var18 = 0;

        for (AlertComponent component : var5) {
            var17++;
            if (component.componentType != ComponentType.FIRST_LINE) {
                if (component.componentType != ComponentType.SECOND_LINE) {
                    if (component.componentType != ComponentType.BUTTON) {
                        if (component.componentType == ComponentType.HEADER) {
                            this.screen
                                    .addToList(
                                            new Text(
                                                    this.screen,
                                                    "Item" + var17,
                                                    0,
                                                    var18,
                                                    this.field21284,
                                                    component.field44773,
                                                    new ColorHelper(
                                                            ClientColors.DEEP_TEAL.getColor(),
                                                            ClientColors.DEEP_TEAL.getColor(),
                                                            ClientColors.DEEP_TEAL.getColor(),
                                                            ClientColors.DEEP_TEAL.getColor()
                                                    ),
                                                    component.text,
                                                    ResourceRegistry.JelloLightFont36
                                            )
                                    );
                        }
                    } else {
                        Button button;
                        this.screen.addToList(button = new Button(this.screen, "Item" + var17, 0, var18, this.field21284, component.field44773, ColorHelper.field27961, component.text));
                        this.buttons.add(button);
                        button.field20586 = 4;
                        button.onClick((var1x, var2x) -> {
                            switch (button.text) {
                                case "Cookie login" -> {
                                    this.inputMap = this.method13599();
                                    String pasted = this.inputMap.get("Cookie");
                                    if (pasted != null && !pasted.trim().isEmpty()) {
                                        new Thread(() -> {
                                            Account account = Client.getInstance().accountManager.loginWithCookies(pasted);
                                            Minecraft.getInstance().execute(() -> {
                                                if (account == null) {
                                                    Client.getInstance().soundManager.play("error");
                                                } else {
                                                    this.inputMap = this.method13599();
                                                    this.method13603(false);
                                                    if (AltManagerScreen.instance != null) {
                                                        AltManagerScreen.instance.updateAccountList(false);
                                                    }
                                                }
                                            });
                                        }, "Sigma-Cookie-Login").start();
                                        return;
                                    }
                                    File file = FileUtil.getFileFromDialog();
                                    if (file != null) {
                                        try {
                                            CookieLoginUtil.LoginData session = CookieLoginUtil.loginWithCookie(file);
                                            if (session == null) {
                                                Client.getInstance().soundManager.play("error");
                                                this.inputMap = this.method13599();
                                                this.method13603(false);
                                                return;
                                            }

                                            Account account = new Account(session.username, session.playerID, session.token);
                                            Client.getInstance().accountManager.updateAccount(account);

                                            this.inputMap = this.method13599();
                                            this.method13603(false);
                                            AltManagerScreen.instance.updateAccountList(false);
                                        } catch (Exception e) {
                                            Client.getInstance().soundManager.play("error");
                                            this.inputMap = this.method13599();
                                            this.method13603(false);
                                        }
                                    }
                                }
                                case "Web login" -> {
                                    ExecutorService executor = Executors.newSingleThreadExecutor();
                                    MicrosoftLoginUtil.acquireMSAuthCode(executor)
                                            .thenComposeAsync(msAuthCode -> MicrosoftLoginUtil.acquireMSAccessToken(msAuthCode, executor), executor)
                                            .thenComposeAsync(msAccessToken -> MicrosoftLoginUtil.acquireXboxAccessToken(msAccessToken, executor), executor)
                                            .thenComposeAsync(xboxAccessToken -> MicrosoftLoginUtil.acquireXboxXstsToken(xboxAccessToken, executor), executor)
                                            .thenComposeAsync(xboxXstsData -> MicrosoftLoginUtil.acquireMCAccessToken(xboxXstsData.get("Token"), xboxXstsData.get("uhs"), executor), executor)
                                            .thenComposeAsync(mcTokenResponse -> MicrosoftLoginUtil.login(mcTokenResponse.accessToken(), mcTokenResponse.uuid(), executor), executor)
                                            .thenAccept(session -> {
                                                Account account = new Account(session.username, session.playerID, session.token);
                                                Client.getInstance().accountManager.login(account);
                                                Client.getInstance().accountManager.updateAccount(account);
                                                Client.getInstance().accountManager.saveAlts();
                                                Minecraft.getInstance().execute(() -> {
                                                    this.inputMap = this.method13599();
                                                    this.method13603(false);
                                                    if (AltManagerScreen.instance != null) {
                                                        AltManagerScreen.instance.updateAccountList(false);
                                                    }
                                                });
                                            })
                                            .exceptionally(error -> {
                                                error.printStackTrace();
                                                Minecraft.getInstance().execute(() -> {
                                                    Client.getInstance().soundManager.play("error");
                                                    this.inputMap = this.method13599();
                                                    this.method13603(false);
                                                });
                                                return null;
                                            });
                                }
                                case "Token login" -> {
                                    this.inputMap = this.method13599();
                                    String token = this.inputMap.get("Token");
                                    if (token == null || token.trim().isEmpty()) {
                                        token = this.inputMap.get("Email");
                                    }
                                    final String finalToken = token == null ? "" : token.trim();
                                    if (!finalToken.isEmpty()) {
                                        new Thread(() -> {
                                            String clean = finalToken;
                                            boolean refresh = clean.regionMatches(true, 0, "refresh:", 0, 8)
                                                    || clean.startsWith("M.C")
                                                    || clean.startsWith("0.A")
                                                    || clean.length() > 300 && !clean.startsWith("eyJ");
                                            Account account = refresh
                                                    ? Client.getInstance().accountManager.loginWithRefreshToken(clean)
                                                    : Client.getInstance().accountManager.loginWithAccessToken(clean);
                                            if (account == null && !refresh) {
                                                account = Client.getInstance().accountManager.loginWithRefreshToken(clean);
                                            }
                                            if (account != null) {
                                                Minecraft.getInstance().execute(() -> {
                                                    this.method13603(false);
                                                    if (AltManagerScreen.instance != null) {
                                                        AltManagerScreen.instance.updateAccountList(false);
                                                    }
                                                });
                                            } else {
                                                Client.getInstance().soundManager.play("error");
                                            }
                                        }, "Sigma-Token-Login").start();
                                    } else {
                                        Client.getInstance().soundManager.play("error");
                                    }
                                }
                                default -> this.onButtonClick();
                            }
                        });
                    }
                } else {
                    TextField var22;
                    this.screen
                            .addToList(
                                    var22 = new TextField(
                                            this.screen, "Item" + var17, 0, var18, this.field21284, component.field44773, TextField.field20741, "", component.text
                                    )
                            );
                    if (!component.text.contains("Password")) {
                        if (component.text.contains("Email")) {
                            var8 = var22;
                        }
                    } else {
                        var9 = var22;
                        var22.setCensorText(true);
                    }
                }
            } else {
                this.screen
                        .addToList(
                                new Text(
                                        this.screen,
                                        "Item" + var17,
                                        0,
                                        var18,
                                        this.field21284,
                                        component.field44773,
                                        new ColorHelper(
                                                ClientColors.MID_GREY.getColor(), ClientColors.MID_GREY.getColor(), ClientColors.MID_GREY.getColor(), ClientColors.MID_GREY.getColor()
                                        ),
                                        component.text,
                                        ResourceRegistry.JelloLightFont20
                                )
                        );
            }

            var18 += component.field44773 + 10;
        }

        if (var8 != null && var9 != null) {
            TextField var20 = var9;
            var8.addChangeListener(var2x -> {
                String var5x = var2x.getText();
                if (var5x != null && var5x.contains(":")) {
                    String[] var6 = var5x.split(":");
                    if (var6.length <= 2) {
                        if (var6.length > 0) {
                            var2x.setText(var6[0].replace("\n", ""));
                            if (var6.length == 2) {
                                var20.setText(var6[1].replace("\n", ""));
                            }
                        }
                    } else {
                        this.onButtonClick();
                    }
                }
            });
        }
    }

    @Override
    public void setHovered(boolean hovered) {
        if (hovered) {
            for (CustomGuiScreen var5 : this.screen.getChildren()) {
                if (var5 instanceof TextField) {
                    var5.setText("");
                    ((TextField) var5).method13146();
                }
            }
        }

        this.field21282.changeDirection(!hovered ? Animation.Direction.BACKWARDS : Animation.Direction.FORWARDS);
        super.setHovered(hovered);
    }

    private Map<String, String> method13599() {
        HashMap var3 = new HashMap();

        for (CustomGuiScreen var5 : this.screen.getChildren()) {
            AnimatedIconPanel var6 = (AnimatedIconPanel) var5;
            if (var6 instanceof TextField var7) {
				var3.put(var7.getPlaceholder(), var7.getText());
            }
        }

        return var3;
    }

    public Map<String, String> getInputMap() {
        return this.inputMap;
    }

    public void onButtonClick() {
        this.inputMap = this.method13599();
        this.method13603(false);
        this.callUIHandlers();
    }

    @Override
    public void onClick3(int mouseX, int mouseY, int mouseButton) {
        super.onClick3(mouseX, mouseY, mouseButton);
    }

    public float method13602(float var1, float var2) {
        return this.field21282.getDirection() != Animation.Direction.BACKWARDS
                ? (float) (Math.pow(2.0, -10.0F * var1) * Math.sin((double) (var1 - var2 / 4.0F) * (Math.PI * 2) / (double) var2) + 1.0)
                : 0.5F + QuadraticEasing.easeOutQuad(var1, 0.0F, 1.0F, 1.0F) * 0.5F;
    }

    private float animationScale(float progress) {
        return this.method13602(progress, 1.0F);
    }

    @Override
    protected UiTransform getContentTransform() {
        float scale = this.animationScale(this.field21282.calcPercent());
        double centerX = this.getWidthA() * 0.5;
        double centerY = this.getHeightA() * 0.5;
        return UiTransform.IDENTITY
                .translate(centerX, centerY)
                .scale(scale, scale)
                .translate(-centerX, -centerY);
    }

    @Override
    public void draw(float partialTicks) {
        float progress = this.field21282.calcPercent();
        if (progress != 0.0F) {
            int var4 = this.field21284 + 60;
            int var5 = this.field21285 + 60;
            float var7 = !this.isHovered() ? progress : Math.min(progress / 0.25F, 1.0F);
            float var8 = this.animationScale(progress);
            var4 = (int) ((float) var4 * var8);
            var5 = (int) ((float) var5 * var8);
            // Use a stable solid dim layer instead of a framebuffer readback blur.
            // The old blur texture could be captured with the wrong stride/state and
            // produced full-screen scanline bands behind modal dialogs.
            RenderUtil.drawRect(
                    0.0F,
                    0.0F,
                    (float) this.getWidthA(),
                    (float) this.getHeightA(),
                    RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), 0.62F * var7)
            );
            if (var4 > 0) {
                RenderUtil.method11465(
                        (this.widthA - var4) / 2, (this.heightA - var5) / 2, var4, var5, RenderUtil2.applyAlpha(ClientColors.LIGHT_GREYISH_BLUE.getColor(), var7)
                );
            }

            super.draw(var7);
        } else {
            if (this.isFocused()) {
                this.setFocused(false);
                this.setSelfVisible(false);
                this.method13243();
            }
        }
    }

    @Override
    public boolean onClick(int mouseX, int mouseY, int mouseButton) {
        if (!super.onClick(mouseX, mouseY, mouseButton)) {
            int var6 = this.field21284 + 60;
            int var7 = this.field21285 + 60;
            UiTransform.Point local = this.getChildrenScreenTransform().inverse(mouseX, mouseY);
            if (local.x() > (this.widthA - var6) / 2.0
                    && local.x() < (this.widthA + var6) / 2.0
                    && local.y() > (this.heightA - var7) / 2.0
                    && local.y() < (this.heightA + var7) / 2.0) {
                return false;
            } else {
                this.method13603(false);
                return false;
            }
        } else {
            return true;
        }
    }

    public void method13603(boolean var1) {
        if (!var1 && this.field21281 != null) {
            this.field21281.release();
            this.field21281 = null;
        }

        if (this.isHovered() != var1 && !var1) {
            this.method13605();
        }

        this.setHovered(var1);
        if (var1) {
            this.setSelfVisible(true);
        }

        this.setReAddChildren(var1);
    }

    @Override
	protected void finalize() throws Throwable {
        try {
            if (this.field21281 != null) {
                Client.getInstance().addTexture(this.field21281);
            }
        } finally {
            super.finalize();
        }
    }

    public final void method13604(Class9448 var1) {
        this.field21287.add(var1);
    }

    public final void method13605() {
        for (Class9448 var4 : this.field21287) {
            var4.method36327(this);
        }
    }

    public interface Class9448 {
        void method36327(Element var1);
    }
}