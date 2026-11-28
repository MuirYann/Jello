package com.mentalfrostbyte.jello.gui.impl.jello.ingame.panels;

import com.mentalfrostbyte.jello.gui.base.elements.Element;
import com.mentalfrostbyte.jello.gui.base.elements.impl.button.types.TextButton;
import com.mentalfrostbyte.jello.gui.combined.CustomGuiScreen;
import com.mentalfrostbyte.jello.gui.impl.jello.buttons.TextField;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.options.Waypoint2;
import com.mentalfrostbyte.jello.gui.impl.jello.ingame.panels.others.BadgeSelect;
import com.mentalfrostbyte.jello.util.client.render.ResourceRegistry;
import com.mentalfrostbyte.jello.util.client.render.theme.ClientColors;
import com.mentalfrostbyte.jello.util.client.render.theme.ColorHelper;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil;
import com.mentalfrostbyte.jello.util.game.render.RenderUtil2;

import java.util.function.Consumer;

/**
 * Right-click editor for an existing waypoint.  It edits name, X/Z and badge
 * color; Y stays untouched so the waypoint keeps its route height.
 */
public class WaypointPropertiesPanel extends Element {
    private final Waypoint2 original;
    private final Consumer<Waypoint2> saveHandler;
    private final Runnable deleteHandler;
    private final Runnable closeHandler;
    private final TextField nameField;
    private final TextField coordinateField;
    private final BadgeSelect badgeSelect;

    public WaypointPropertiesPanel(CustomGuiScreen parent, String id, int x, int y,
                                   Waypoint2 waypoint,
                                   Consumer<Waypoint2> saveHandler,
                                   Runnable deleteHandler,
                                   Runnable closeHandler) {
        super(parent, id, x - 130, y, 260, 238, ColorHelper.field27961, "", false);
        this.original = waypoint;
        this.saveHandler = saveHandler;
        this.deleteHandler = deleteHandler;
        this.closeHandler = closeHandler;
        this.setListening(false);

        this.addToList(this.nameField = new TextField(
                this, "name", 18, 36, 224, 32, TextField.field20741,
                waypoint.name == null ? "Waypoint" : waypoint.name));
        this.nameField.setRoundedThingy(false);
        this.nameField.setFont(ResourceRegistry.JelloLightFont18);

        this.addToList(this.coordinateField = new TextField(
                this, "coords", 18, 78, 224, 32, TextField.field20741,
                waypoint.x + " " + waypoint.z));
        this.coordinateField.setRoundedThingy(false);
        this.coordinateField.setFont(ResourceRegistry.JelloLightFont18);

        this.addToList(this.badgeSelect = new BadgeSelect(this, "badge", 12, 124, 236));
        this.badgeSelect.field21296 = waypoint.color;

        TextButton save = new TextButton(
                this, "save", 18, 190, 108, 28,
                ColorHelper.field27961, "Save", ResourceRegistry.JelloLightFont18);
        save.onClick((screen, button) -> this.save());
        this.addToList(save);

        TextButton delete = new TextButton(
                this, "delete", 134, 190, 52, 28,
                ColorHelper.field27961, "Delete", ResourceRegistry.JelloLightFont18);
        delete.onClick((screen, button) -> {
            if (this.deleteHandler != null) {
                this.deleteHandler.run();
            }
            this.close();
        });
        this.addToList(delete);

        TextButton cancel = new TextButton(
                this, "cancel", 192, 190, 50, 28,
                ColorHelper.field27961, "Cancel", ResourceRegistry.JelloLightFont18);
        cancel.onClick((screen, button) -> this.close());
        this.addToList(cancel);
    }

    private void save() {
        if (this.saveHandler == null) {
            this.close();
            return;
        }

        String[] parts = this.coordinateField.getText() == null
                ? new String[0]
                : this.coordinateField.getText().trim().split("\\s+");
        if (parts.length < 2) {
            return;
        }

        int x;
        int z;
        try {
            x = Integer.parseInt(parts[0]);
            z = Integer.parseInt(parts[1]);
        } catch (NumberFormatException ignored) {
            return;
        }

        String name = this.nameField.getText();
        if (name == null || name.trim().isEmpty()) {
            name = "Waypoint";
        }

        this.saveHandler.accept(new Waypoint2(name, x, Math.round(this.original.field35893), z,
                this.badgeSelect.field21296));
        this.close();
    }

    private void close() {
        if (this.closeHandler != null) {
            this.closeHandler.run();
        }
    }

    @Override
    public void draw(float partialTicks) {
        RenderUtil.drawRoundedRect((float) (this.xA + 5), (float) (this.yA + 5),
                (float) (this.widthA - 10), (float) (this.heightA - 10), 14.0F, 0.45F);
        RenderUtil.drawRoundedButton((float) this.xA, (float) this.yA,
                (float) this.widthA, (float) this.heightA, 12.0F, 0xFFE9E6DC);
        RenderUtil.drawString(ResourceRegistry.JelloMediumFont25,
                (float) (this.xA + 18), (float) (this.yA + 10), "Waypoint properties",
                RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), 0.85F));
        RenderUtil.drawString(ResourceRegistry.JelloLightFont12,
                (float) (this.xA + 18), (float) (this.yA + 112), "X Z",
                RenderUtil2.applyAlpha(ClientColors.DEEP_TEAL.getColor(), 0.45F));
        super.draw(partialTicks);
    }
}
