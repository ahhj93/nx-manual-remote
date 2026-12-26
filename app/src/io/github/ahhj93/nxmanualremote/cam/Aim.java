package io.github.ahhj93.nxmanualremote.cam;

/** Whether there is something to focus on, in a part of the live view. */
public final class Aim {
    /**
     * Below that the camera has little to work with: a plain wall, or the dark. Between the
     * dark and the bright parts of the place, of 255. Up to 32, an NX3000 took 1.4 s or
     * more six times out of six, failed five times, and closed the link the other time. From
     * 115 on it took that long once out of ten. Nothing was seen in between.
     */
    public static final int POOR = 40;

    /** Half the side of the place, for an image that is 100 wide. */
    private static final int HALF = 8;

    private Aim() {
    }

    /**
     * The difference between the bright and the dark parts around x and y, from 0 to 1. The
     * extremes are left out, as the dark is full of noise. pixels: ARGB. photo: left, top,
     * right and bottom of the photo in the image, from 0 to 1, without its black bars. Then
     * the brightness.
     */
    public static int[] look(int[] pixels, int width, int height, float[] photo, float x, float y) {
        int half = Math.max(1, width * HALF / 100);
        int cx = Math.round(x * (width - 1));
        int cy = Math.round(y * (height - 1));
        int[] many = new int[256];
        int count = 0;
        long sum = 0;
        for (int v = Math.max((int) Math.ceil(photo[1] * height), cy - half); v <= Math.min((int) (photo[3] * height) - 1, cy + half); v++) {
            for (int u = Math.max((int) Math.ceil(photo[0] * width), cx - half); u <= Math.min((int) (photo[2] * width) - 1, cx + half); u++) {
                int c = pixels[v * width + u];
                int l = (c >> 16 & 0xFF) * 77 + (c >> 8 & 0xFF) * 151 + (c & 0xFF) * 28 >> 8;
                many[l]++;
                sum += l;
                count++;
            }
        }
        if (count == 0) {
            return new int[] {255, 255};
        }
        return new int[] {level(many, count, 95) - level(many, count, 5), (int) (sum / count)};
    }

    private static int level(int[] many, int count, int percent) {
        int seen = 0;
        int l = -1;
        while (l < 255 && seen * 100L <= (long) count * percent) {
            seen += many[++l];
        }
        return l;
    }
}
