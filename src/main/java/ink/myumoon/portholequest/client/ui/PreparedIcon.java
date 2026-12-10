package ink.myumoon.portholequest.client.ui;

import com.google.gson.JsonParser;
import com.sighs.apricityui.element.Item;
import com.sighs.apricityui.element.Texture;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.init.Element;
import dev.ftb.mods.ftblibrary.icon.Color4I;
import dev.ftb.mods.ftblibrary.icon.Icon;
import dev.ftb.mods.ftblibrary.icon.ImageIcon;
import dev.ftb.mods.ftblibrary.icon.ItemIcon;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;

/** A view-owned decoded icon with Minecraft's missing sprite as a fallback. */
public final class PreparedIcon {
    private Icon icon;

    private PreparedIcon(Icon icon) {
        this.icon = icon;
    }

    public static PreparedIcon parse(String json) {
        try {
            return new PreparedIcon(Icon.getIcon(JsonParser.parseString(json)));
        } catch (RuntimeException exception) {
            return new PreparedIcon(null);
        }
    }

    public Element createElement(Document document) {
        if (icon instanceof ItemIcon item) {
            Item element = new Item(document);
            element.setAttribute("interaction", "none");
            element.setIngredientStack(item.getStack());
            return element;
        }
        if (icon instanceof ImageIcon image && image.getClass() == ImageIcon.class
                && image.minU == 0 && image.minV == 0 && image.maxU == 1 && image.maxV == 1
                && image.tileSize == 0 && Color4I.WHITE.equals(image.color)) {
            Element element = new Texture(document);
            element.setAttribute("src", image.texture.toString());
            return element;
        }
        return null;
    }

    public void draw(GuiGraphics graphics, int x, int y, int width, int height) {
        if (icon != null) {
            graphics.pose().pushPose();
            try {
                icon.draw(graphics, x, y, width, height);
                return;
            } catch (RuntimeException exception) {
                icon = null;
            } finally {
                graphics.pose().popPose();
            }
        }
        var sprite = net.minecraft.client.Minecraft.getInstance()
                .getTextureAtlas(net.minecraft.world.inventory.InventoryMenu.BLOCK_ATLAS)
                .apply(MissingTextureAtlasSprite.getLocation());
        graphics.blit(x, y, 0, width, height, sprite);
    }
}
