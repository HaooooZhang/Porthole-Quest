package ink.myumoon.portholequest.client.ui;

import com.sighs.apricityui.event.MouseEvent;
import com.sighs.apricityui.init.Document;
import com.sighs.apricityui.layout.Position;
import com.sighs.apricityui.render.Base;
import com.sighs.apricityui.render.Mask;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/** A centered AUI document owned by the journal rather than a separate Minecraft screen. */
public final class JournalDialogSurface {
    // Native journal item rendering can add its own depth after the detail page is positioned.
    private static final int BACKDROP_Z = 600;
    static final int NATIVE_MEDIA_Z = BACKDROP_Z + 70;
    static final int SCROLLBAR_Z = BACKDROP_Z + 280;
    public static final int TOOLTIP_Z = BACKDROP_Z + 350;

    private final Document document;
    private int screenWidth;
    private int screenHeight;
    private int left;
    private int top;
    private float scale;

    JournalDialogSurface(String path) {
        document = Document.create(path);
        document.setManuallyRendered(true);
    }

    Document document() { return document; }

    void updateTransform(int width, int height) {
        if (screenWidth != width || screenHeight != height) {
            screenWidth = width;
            screenHeight = height;
            document.applyViewport(false);
        }
        var viewport = document.getViewport();
        scale = viewport.renderScale();
        left = (int) Math.floor((width - viewport.layoutWidth() * scale) / 2);
        top = (int) Math.floor((height - viewport.layoutHeight() * scale) / 2);
        document.setViewportTransform(scale, scale, left, top);
    }

    float scale() { return scale; }

    int x(double x) { return left + (int) Math.round(x * scale); }

    int y(double y) { return top + (int) Math.round(y * scale); }

    void draw(GuiGraphics graphics) {
        var viewport = document.getViewport();
        var pose = graphics.pose();
        pose.pushPose();
        try {
            pose.translate(0, 0, BACKDROP_Z);
            graphics.fill(0, 0, screenWidth, screenHeight, 0x99000000);
            graphics.flush();
            Mask.resetDepth(viewport.layoutWidth(), viewport.layoutHeight());
            Mask.pushSurfaceClip(pose, viewport.layoutWidth(), viewport.layoutHeight(), left, top, scale, scale);
            try {
                pose.translate(left, top, 20);
                pose.scale(scale, scale, 1);
                Mask.pushScissorScale(viewport.scissorScale(), pose);
                try {
                    Base.drawEmbeddedDocument(pose, document, document);
                    Minecraft.getInstance().renderBuffers().bufferSource().endBatch();
                } finally {
                    Mask.popScissorScale();
                }
            } finally {
                Mask.popSurfaceClip();
            }
        } finally {
            pose.popPose();
        }
    }

    void dispatch(MouseEvent event) {
        dispatch(document, event, scale, left, top);
    }

    public static void dispatch(Document document, MouseEvent event, double scale, int left, int top) {
        Position local = document.guiToDocumentPosition(new Position(event.clientX, event.clientY));
        event.clientX = event.pageX = local.x;
        event.clientY = event.pageY = local.y;
        event.movementX /= scale;
        event.movementY /= scale;
        event.deltaX /= scale;
        event.deltaY /= scale;
        event.scrollDelta /= scale;
        // AUI skips coordinate adaptation at unit scale, including the offsets.
        document.setViewportTransform(1, 1, 0, 0);
        try {
            MouseEvent.tiggerEvent(event, document);
        } finally {
            document.setViewportTransform(scale, scale, left, top);
        }
    }

    void close() {
        document.remove();
    }
}
