package ink.myumoon.portholequest.model;

import java.util.Random;

public final class ListWindowCheck {
    public static void main(String[] args) {
        Random random = new Random(1234);
        for (int size : new int[]{0, 1, 13, 50, 500, 2000}) {
            int[] heights = new int[size];
            int[] top = new int[size + 1];
            for (int i = 0; i < size; i++) {
                heights[i] = 11 * (1 + random.nextInt(4)) + (i % 9 == 0 ? 5 : 0);
                top[i + 1] = top[i] + heights[i];
            }
            ListWindow window = new ListWindow(heights);
            for (int step = 0; step < 3000; step++) {
                double scroll = switch (step % 5) {
                    case 0 -> top[random.nextInt(size + 1)];
                    case 1 -> -1;
                    case 2 -> top[size] + 100;
                    default -> random.nextDouble() * top[size];
                };
                int view = 1 + random.nextInt(250);
                double y = Math.max(0, Math.min(scroll, Math.max(0, top[size] - view)));
                window.move(scroll, view);
                if (window.above() != top[window.first()] || window.below() != top[size] - top[window.end()]
                        || window.above() > y || top[window.end()] < Math.min(top[size], y + view)
                        || window.end() - window.first() > 41 || window.move(scroll, view)) {
                    throw new AssertionError("Invalid window for " + size + " rows at " + scroll);
                }
            }
        }
    }
}
