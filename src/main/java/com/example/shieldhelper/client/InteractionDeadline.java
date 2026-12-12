package com.example.shieldhelper.client;

/** Distinguishes expiring interaction windows from not-before transition times. */
final class InteractionDeadline {
    private InteractionDeadline() {
    }

    static boolean expired(ShieldSequenceController.State state, long now, long deadline) {
        if (state == null) {
            return false;
        }

        return switch (state) {
            case WAITING_FOR_ATTACK_INPUT,
                    WAITING_FOR_WEB_INPUT,
                    WAITING_FOR_POST_WEB_BLOCK_INPUT,
                    WAITING_FOR_SECOND_WEB_AFTER_MOVEMENT,
                    WAITING_TO_BEGIN_WEB_AFTER_MOVEMENT,
                    WAITING_TO_BEGIN_POST_WEB_BLOCK_AFTER_MOVEMENT -> now >= deadline;
            default -> false;
        };
    }
}
