package ink.myumoon.portholequest.model;

/** Row offsets in document pixels. The final offset is the exclusive content end. */
public final class ListWindow {
    private static final int BUFFER = 8;
    private final int[] offsets;
    private int first, end;

    public ListWindow(int[] heights) {
        offsets = new int[heights.length + 1];
        for (int i = 0; i < heights.length; i++) {
            if (heights[i] <= 0) throw new IllegalArgumentException("Nonpositive row height");
            offsets[i + 1] = Math.addExact(offsets[i], heights[i]);
        }
    }

    public int first() { return first; }
    public int end() { return end; }
    public int above() { return offsets[first]; }
    public int below() { return total() - offsets[end]; }
    public int total() { return offsets[offsets.length - 1]; }

    public boolean move(double scroll, double viewport) {
        int size = offsets.length - 1;
        double top = Math.max(0, Math.min(scroll, Math.max(0, total() - viewport)));
        int start = boundary(top, true) - 1;
        int stop = boundary(top + viewport, false);
        if ((first == 0 || start >= first + 2) && (end == size || stop <= end - 2)) return false;
        first = Math.max(0, start - BUFFER);
        end = Math.min(size, stop + BUFFER);
        return true;
    }

    private int boundary(double y, boolean strict) {
        int low = 0, high = offsets.length - 1;
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (offsets[mid] < y || (strict && offsets[mid] == y)) low = mid + 1;
            else high = mid;
        }
        return low;
    }
}
