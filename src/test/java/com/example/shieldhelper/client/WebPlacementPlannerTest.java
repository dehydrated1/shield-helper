package com.example.shieldhelper.client;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class WebPlacementPlannerTest {
    @Test
    void acceptsPlacementsNearThePlayerTargetLine() {
        Vec3 player = new Vec3(0.0D, 0.0D, 0.0D);
        Vec3 target = new Vec3(4.0D, 0.0D, 0.0D);

        assertTrue(WebPlacementPlanner.isBetween(player, target, new BlockPos(1, 0, 0)));
        assertTrue(WebPlacementPlanner.isBetween(player, target, new BlockPos(4, 0, 0)));
    }

    @Test
    void rejectsPlacementsFarOffLineOrBehindThePlayer() {
        Vec3 player = new Vec3(0.0D, 0.0D, 0.0D);
        Vec3 target = new Vec3(4.0D, 0.0D, 0.0D);

        assertFalse(WebPlacementPlanner.isBetween(player, target, new BlockPos(1, 0, 3)));
        assertFalse(WebPlacementPlanner.isBetween(player, target, new BlockPos(-3, 0, 0)));
        assertFalse(WebPlacementPlanner.isBetween(player, player, new BlockPos(0, 0, 0)));
    }
}
