package ink.myumoon.portholequest.client.ui;

import ink.myumoon.portholequest.PortholeQuest;
import ink.myumoon.portholequest.model.QuestFlowchartRouting.Point;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.List;

/** Draws straight runs, elbows and arrowheads from the overlay atlas onto the AUI canvas. */
final class FlowchartEdgeArt {
    private static final ResourceLocation ATLAS = ResourceLocation.fromNamespaceAndPath(
            PortholeQuest.MODID, "textures/gui/overlay/sprite.png");
    private static final int HIGHLIGHT_RGB = 0xd17824;

    private final BufferedImage normal;
    private final BufferedImage highlighted;

    static FlowchartEdgeArt load() {
        try (var source = Minecraft.getInstance().getResourceManager().open(ATLAS)) {
            BufferedImage image = ImageIO.read(source);
            if (image == null || image.getWidth() < 32 || image.getHeight() < 15) {
                throw new IOException("Invalid flowchart sprite atlas");
            }
            return new FlowchartEdgeArt(image);
        } catch (IOException exception) {
            PortholeQuest.LOGGER.warn("Could not load flowchart edge sprites from {}", ATLAS, exception);
            return null;
        }
    }

    private FlowchartEdgeArt(BufferedImage atlas) {
        normal = atlas;
        highlighted = new BufferedImage(atlas.getWidth(), atlas.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < atlas.getHeight(); y++) {
            for (int x = 0; x < atlas.getWidth(); x++) {
                highlighted.setRGB(x, y, (atlas.getRGB(x, y) & 0xff000000) | HIGHLIGHT_RGB);
            }
        }
    }

    void draw(Graphics2D graphics, List<Point> points, int scrollX, int scrollY, boolean highlight) {
        BufferedImage atlas = highlight ? highlighted : normal;
        int lastIndex = points.size() - 1;
        for (int index = 1; index < lastIndex; index++) {
            Point before = points.get(index - 1);
            Point corner = points.get(index);
            Point after = points.get(index + 1);
            straight(graphics, atlas, before.x() - scrollX, before.y() - scrollY, corner.x() - scrollX, corner.y() - scrollY);
            drawElbow(graphics, atlas, before, corner, after, scrollX, scrollY);
        }
        Point before = points.get(lastIndex - 1);
        Point end = points.get(lastIndex);
        drawArrow(graphics, atlas, before.x() - scrollX, before.y() - scrollY, end.x() - scrollX, end.y() - scrollY);
    }

    private static void drawElbow(Graphics2D graphics, BufferedImage atlas, Point before, Point corner, Point after,
                                  int scrollX, int scrollY) {
        boolean left = before.x() < corner.x() || after.x() < corner.x();
        boolean up = before.y() < corner.y() || after.y() < corner.y();
        int atlasX = up ? (left ? 14 : 0) : (left ? 4 : 10);
        int x = corner.x() - scrollX - (left ? 2 : 0);
        int y = corner.y() - scrollY - (up ? 2 : 0);
        blit(graphics, atlas, x, y, 3, 3, atlasX, 12, 3, 3);
    }

    private static void drawArrow(Graphics2D graphics, BufferedImage atlas, int fromX, int fromY, int endX, int endY) {
        if (fromY == endY) {
            boolean right = endX >= fromX;
            int x = right ? endX - 3 : endX;
            straight(graphics, atlas, fromX, fromY, right ? x : x + 2, endY);
            blit(graphics, atlas, x, endY - 2, 3, 5, right ? 11 : 0, 4, 3, 5);
        } else {
            boolean down = endY >= fromY;
            int y = down ? endY - 3 : endY;
            straight(graphics, atlas, fromX, fromY, endX, down ? y : y + 2);
            blit(graphics, atlas, endX - 2, y, 5, 3, down ? 15 : 5, down ? 6 : 4, 5, 3);
        }
    }

    private static void straight(Graphics2D graphics, BufferedImage atlas, int x1, int y1, int x2, int y2) {
        boolean horizontal = y1 == y2;
        blit(graphics, atlas, Math.min(x1, x2), Math.min(y1, y2),
                Math.abs(x2 - x1) + 1, Math.abs(y2 - y1) + 1, horizontal ? 29 : 22, horizontal ? 12 : 13, 1, 1);
    }

    private static void blit(Graphics2D graphics, BufferedImage atlas, int x, int y, int width, int height,
                             int u, int v, int sourceWidth, int sourceHeight) {
        graphics.drawImage(atlas, x, y, x + width, y + height, u, v, u + sourceWidth, v + sourceHeight, null);
    }
}
