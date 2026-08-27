package com.example.shieldhelper.client;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PostWebBlockPlannerTest {
    @Test
    void axialFightPrefersTheAdjacentPlayerSideCell() {
        BlockPos web = new BlockPos(3, 64, 0);

        List<BlockPos> candidates = PostWebBlockPlanner.candidateCells(
                new Vec3(0.5D, 64.0D, 0.5D),
                new Vec3(4.5D, 64.0D, 0.5D),
                web,
                null,
                null
        );

        assertEquals(new BlockPos(2, 64, 0), candidates.getFirst());
        assertFalse(candidates.contains(new BlockPos(4, 64, 0)));
        assertFalse(candidates.contains(new BlockPos(3, 64, 2)));
        assertFalse(candidates.contains(new BlockPos(3, 64, -2)));
        assertTrue(candidates.stream().allMatch(pos -> pos.getY() == 64));
    }

    @Test
    void diagonalFightRanksTheCellClosestToTheCombatLaneFirst() {
        List<BlockPos> candidates = PostWebBlockPlanner.candidateCells(
                new Vec3(0.5D, 64.0D, 0.5D),
                new Vec3(5.0D, 64.0D, 3.0D),
                new BlockPos(4, 64, 2),
                null,
                null
        );

        assertEquals(new BlockPos(3, 64, 2), candidates.getFirst());
        assertTrue(candidates.indexOf(new BlockPos(3, 64, 2))
                < candidates.indexOf(new BlockPos(4, 64, 1)));
    }

    @Test
    void occupiedPreferredCellFallsBackWithoutPlacingInsideEitherPlayer() {
        BlockPos occupied = new BlockPos(2, 64, 0);
        AABB occupiedBox = new AABB(occupied);

        List<BlockPos> candidates = PostWebBlockPlanner.candidateCells(
                new Vec3(0.5D, 64.0D, 0.5D),
                new Vec3(4.5D, 64.0D, 0.5D),
                new BlockPos(3, 64, 0),
                occupiedBox,
                null
        );

        assertFalse(candidates.contains(occupied));
        assertFalse(candidates.isEmpty());
    }

    @Test
    void invalidOrCoincidentCombatLinesHaveNoCandidates() {
        Vec3 same = new Vec3(1.0D, 64.0D, 1.0D);
        BlockPos web = new BlockPos(1, 64, 1);

        assertTrue(PostWebBlockPlanner.candidateCells(same, same, web, null, null).isEmpty());
        assertTrue(PostWebBlockPlanner.candidateCells(null, same, web, null, null).isEmpty());
    }

    @Test
    void barrierStaysAtTargetFeetWhenTheLatestWebIsUpperBody() {
        List<BlockPos> candidates = PostWebBlockPlanner.candidateCells(
                new Vec3(0.5D, 64.0D, 0.5D),
                new Vec3(4.5D, 64.0D, 0.5D),
                new BlockPos(3, 65, 0),
                null,
                null
        );

        assertFalse(candidates.isEmpty());
        assertTrue(candidates.stream().allMatch(pos -> pos.getY() == 64));
    }
}
