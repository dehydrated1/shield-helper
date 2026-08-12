package com.example.shieldhelper.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;

@Environment(EnvType.CLIENT)
public final class LatencyCompensation {
    private static final int SAMPLE_INTERVAL_TICKS = 20;
    private static final double SMOOTHING = 0.25D;
    private static final int MAXIMUM_TRACKED_PING_MILLIS = 2_000;
    private static final int MAXIMUM_CONFIRMATION_MOVEMENTS = 12;
    private static final int MAXIMUM_STABLE_OBSERVATIONS = 4;
    private static final int MAXIMUM_TIMEOUT_MILLIS = 3_000;

    private static Estimate estimate = Estimate.EMPTY;
    private static int ticksUntilSample;

    private LatencyCompensation() {
    }

    public static void tick(Minecraft client) {
        if (client == null || client.player == null || client.getConnection() == null) {
            return;
        }
        if (ticksUntilSample > 0) {
            ticksUntilSample--;
            return;
        }

        ticksUntilSample = SAMPLE_INTERVAL_TICKS - 1;
        int measuredPing = measuredPingMillis(client);
        if (measuredPing >= 0) {
            estimate = update(estimate, measuredPing);
        }
    }

    public static void reset() {
        estimate = Estimate.EMPTY;
        ticksUntilSample = 0;
    }

    public static Snapshot snapshot(Minecraft client) {
        int measuredPing = measuredPingMillis(client);
        Estimate current = estimate;
        if (current.samples() == 0 && measuredPing >= 0) {
            current = update(current, measuredPing);
            estimate = current;
        }
        if (current.samples() == 0) {
            return new Snapshot(0, 0, false);
        }
        return new Snapshot(
                clampToInt(Math.round(current.averageRttMillis()), 0, MAXIMUM_TRACKED_PING_MILLIS),
                clampToInt(Math.round(current.jitterMillis()), 0, MAXIMUM_TRACKED_PING_MILLIS),
                true
        );
    }

    static Estimate update(Estimate previous, int measuredPingMillis) {
        int measured = clampToInt(measuredPingMillis, 0, MAXIMUM_TRACKED_PING_MILLIS);
        if (previous == null || previous.samples() <= 0
                || !Double.isFinite(previous.averageRttMillis())
                || !Double.isFinite(previous.jitterMillis())) {
            return new Estimate(measured, 0.0D, 1);
        }

        double deviation = Math.abs(measured - previous.averageRttMillis());
        double average = previous.averageRttMillis()
                + SMOOTHING * (measured - previous.averageRttMillis());
        double jitter = previous.jitterMillis()
                + SMOOTHING * (deviation - previous.jitterMillis());
        int samples = previous.samples() == Integer.MAX_VALUE
                ? Integer.MAX_VALUE
                : previous.samples() + 1;
        return new Estimate(average, jitter, samples);
    }

    public static Profile profile(int compensatedPingMillis, int jitterMillis,
                                  int predictionLeadCapTicks) {
        int ping = clampToInt(compensatedPingMillis, 0, MAXIMUM_TRACKED_PING_MILLIS);
        int jitter = clampToInt(jitterMillis, 0, MAXIMUM_TRACKED_PING_MILLIS);
        int leadCap = clampToInt(predictionLeadCapTicks, 0, 6);
        if (ping <= 0 || leadCap <= 0) {
            return Profile.DISABLED;
        }

        int effectivePing = clampToInt((long) ping + (long) jitter * 2L,
                0, MAXIMUM_TRACKED_PING_MILLIS);
        int leadTicks = clampToInt(
                divideCeil(Math.max(0, effectivePing - 50), 100),
                0,
                leadCap
        );
        int confirmationMovements = clampToInt(
                divideCeil(effectivePing, 50) + 2,
                3,
                MAXIMUM_CONFIRMATION_MOVEMENTS
        );
        int stableObservations = clampToInt(
                2 + divideCeil(jitter, 50),
                2,
                MAXIMUM_STABLE_OBSERVATIONS
        );
        int timeoutMillis = clampToInt(
                500L + (long) effectivePing * 2L,
                1_000,
                MAXIMUM_TIMEOUT_MILLIS
        );
        return new Profile(
                ping,
                jitter,
                leadTicks,
                confirmationMovements,
                stableObservations,
                timeoutMillis
        );
    }

    private static int measuredPingMillis(Minecraft client) {
        if (client == null) {
            return -1;
        }
        LocalPlayer player = client.player;
        ClientPacketListener connection = client.getConnection();
        if (player == null || connection == null) {
            return -1;
        }
        PlayerInfo playerInfo = connection.getPlayerInfo(player.getUUID());
        return playerInfo == null
                ? -1
                : clampToInt(playerInfo.getLatency(), 0, MAXIMUM_TRACKED_PING_MILLIS);
    }

    private static int divideCeil(int value, int divisor) {
        return value <= 0 ? 0 : (value + divisor - 1) / divisor;
    }

    private static int clampToInt(long value, int minimum, int maximum) {
        return (int) Math.max(minimum, Math.min(maximum, value));
    }

    record Estimate(double averageRttMillis, double jitterMillis, int samples) {
        private static final Estimate EMPTY = new Estimate(0.0D, 0.0D, 0);
    }

    public record Snapshot(int pingMillis, int jitterMillis, boolean available) {
    }

    public record Profile(int pingMillis, int jitterMillis, int leadTicks,
                          int confirmationMovements, int stableObservations,
                          int timeoutMillis) {
        private static final Profile DISABLED = new Profile(0, 0, 0, 3, 2, 1_000);
    }
}
