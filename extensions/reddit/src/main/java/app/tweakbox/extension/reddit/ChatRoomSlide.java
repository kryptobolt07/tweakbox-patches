package app.tweakbox.extension.reddit;

/** Reddit NavStack's horizontal Compose spring, sampled in pixels for the search overlay. */
final class ChatRoomSlide {
    // Critical damping, unit mass, stiffness 400. Compose's IntOffset visibility threshold is 1 px.
    private static final double FREQUENCY = 20.0;

    private ChatRoomSlide() {}

    static float remaining(float millis) {
        double t = millis * FREQUENCY / 1000;
        return (float) ((1 + t) * Math.exp(-t));
    }

    static int duration(int width) {
        int low = 0, high = 2000;
        while (high - low > 1) {
            int mid = (low + high) / 2;
            if (width * remaining(mid) > 1) low = mid;
            else high = mid;
        }
        return high;
    }
}
