package com.example.shieldhelper.client;

import com.example.shieldhelper.config.ShieldHelperConfig;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Adds crouch intent to a fresh vanilla input poll without owning the user's key. */
final class ShieldDisableSneak {
    static final double SMART_MIN_DISTANCE_BLOCKS = 2.5D;

    private ShieldDisableSneak() {
    }

    static boolean shouldSneak(String mode, boolean groundedMovement,
                                double horizontalDistanceBlocks) {
        if (ShieldHelperConfig.SNEAK_DISABLE_ALWAYS.equals(mode)) {
            return true;
        }
        return ShieldHelperConfig.SNEAK_DISABLE_SMART.equals(mode)
                && groundedMovement
                && Double.isFinite(horizontalDistanceBlocks)
                && horizontalDistanceBlocks >= SMART_MIN_DISTANCE_BLOCKS;
    }

    static double horizontalDistanceToHitbox(Vec3 playerPosition, AABB targetBox) {
        if (playerPosition == null || targetBox == null
                || !Double.isFinite(playerPosition.x) || !Double.isFinite(playerPosition.y)
                || !Double.isFinite(playerPosition.z)
                || !Double.isFinite(targetBox.minX) || !Double.isFinite(targetBox.minY)
                || !Double.isFinite(targetBox.minZ) || !Double.isFinite(targetBox.maxX)
                || !Double.isFinite(targetBox.maxY) || !Double.isFinite(targetBox.maxZ)) {
            return Double.NaN;
        }
        // Measure separation on the ground plane. Crouching changes eye height,
        // and differently sized targets should not change the distance rule.
        double xGap = Math.max(0.0D, Math.max(
                targetBox.minX - playerPosition.x, playerPosition.x - targetBox.maxX));
        double zGap = Math.max(0.0D, Math.max(
                targetBox.minZ - playerPosition.z, playerPosition.z - targetBox.maxZ));
        return Math.hypot(xGap, zGap);
    }

    static Input apply(Input input, boolean automaticSneak) {
        if (!automaticSneak || input == null || input.shift()) {
            return input;
        }
        return new Input(
                input.forward(), input.backward(), input.left(), input.right(),
                input.jump(), true, input.sprint()
        );
    }

    static boolean isReady(boolean enabled, Input currentInput, Input lastSentInput) {
        // A fresh local shift flag alone does not prove that vanilla has sent it.
        // Existing manual sneak can already satisfy this on the intercepted click.
        return !enabled || currentInput != null && currentInput.shift()
                && lastSentInput != null && lastSentInput.shift();
    }

    static boolean isAttackPhase(ShieldSequenceController.State state,
                                 boolean attackAwaitingMovementReset) {
        if (state == null || state == ShieldSequenceController.State.IDLE) {
            return false;
        }
        // The final attack still owns its upcoming movement even after it has
        // transitioned to web preparation or hotbar restoration.
        return attackAwaitingMovementReset || switch (state) {
            case WAITING_TO_RELEASE_USE, WAITING_TO_SWAP, WAITING_TO_ATTACK,
                 WAITING_TO_STUN, WAITING_FOR_ATTACK_INPUT -> true;
            default -> false;
        };
    }
}
