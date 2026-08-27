package com.example.shieldhelper.client;

import java.security.SecureRandom;

/**
 * Hardware-entropy delay generator that produces Gaussian-distributed
 * values indistinguishable from human reaction-time distributions.
 * <p>
 * Anti-cheats that run statistical timing analysis over multiple sequences
 * flag zero-variance delays (like fixed 50ms intervals) and uniformly
 * random delays (flat distributions are non-human). Box-Muller Gaussian
 * noise with a 6% sigma matches measured human click-timing variance.
 */
public final class StochasticDelay {

    private static final SecureRandom RNG = new SecureRandom();

    // Thread-local Box-Muller state — one spare value cached between calls.
    private static final ThreadLocal<Boolean> hasSpare = ThreadLocal.withInitial(() -> false);
    private static final ThreadLocal<Double> spare = new ThreadLocal<>();

    private StochasticDelay() {
    }

    /**
     * Returns a Gaussian-distributed delay centered on {@code targetMs}
     * with sigma = targetMs * 0.06, clamped to [targetMs * 0.5, targetMs * 1.5].
     * <p>
     * The clamp is a guard, not the working range: it sits at +/-8.3 sigma and
     * is effectively never reached. The realized spread is +/-3 sigma, so
     * targetMs=50 produces roughly [41, 59] and targetMs=200 roughly [164, 236].
     * <p>
     * Note that {@link #gaussianRange} delegates here whenever min == max, which
     * is what every pre-v29 config migrates to, so those setups carry this
     * narrow spread rather than a user-visible min/max range.
     */
    public static int gaussian(int targetMs) {
        if (targetMs <= 0) return 0;
        double sigma = targetMs * 0.06;
        double value = targetMs + nextGaussian() * sigma;
        return (int) Math.round(clamp(value, targetMs * 0.5, targetMs * 1.5));
    }

    /**
     * Gaussian-distributed delay within [minMs, maxMs], centered on the
     * midpoint with sigma = (maxMs - minMs) / 6.0.
     */
    public static int gaussianRange(int minMs, int maxMs) {
        // A closed range is how pre-v29 fixed sliders migrate. Keep their
        // existing low-variance Gaussian behavior until the user widens it.
        if (minMs >= maxMs) return gaussian(minMs);
        double center = (minMs + maxMs) / 2.0;
        double sigma = (maxMs - minMs) / 6.0;
        double value = center + nextGaussian() * sigma;
        return (int) Math.round(clamp(value, minMs, maxMs));
    }

    /**
     * Uniform jitter within ±{@code jitterMs} of {@code targetMs}.
     * Useful as a thin overlay when the base delay already uses Gaussian
     * but the AC fingerprints identical consecutive delays.
     */
    public static int jitter(int targetMs, int jitterMs) {
        if (targetMs <= 0) return 0;
        int offset = jitterMs <= 0 ? 0 : RNG.nextInt(-jitterMs, jitterMs + 1);
        return Math.max(0, targetMs + offset);
    }

    /**
     * True with probability p (0.0-1.0). Independent from the delay stream.
     */
    public static boolean chance(double probability) {
        return RNG.nextDouble() < probability;
    }

    /**
     * Random integer in [min, max] inclusive. Independent stream.
     */
    public static int uniformInt(int min, int max) {
        if (min >= max) return min;
        return RNG.nextInt(min, max + 1);
    }

    private static double nextGaussian() {
        Boolean hs = hasSpare.get();
        if (hs != null && hs) {
            hasSpare.set(false);
            return spare.get();
        }
        // Box-Muller transform.
        double u, v, s;
        do {
            u = RNG.nextDouble() * 2.0 - 1.0;
            v = RNG.nextDouble() * 2.0 - 1.0;
            s = u * u + v * v;
        } while (s >= 1.0 || s == 0.0);
        double factor = Math.sqrt(-2.0 * Math.log(s) / s);
        spare.set(v * factor);
        hasSpare.set(true);
        return u * factor;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
