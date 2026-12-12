package com.example.shieldhelper.client;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Integration guards for click ownership and live-client action callbacks. */
final class ManualHitPriorityWiringTest {
    @Test
    void aFreshClickPreemptsOldWorkBeforeTestingWhetherItCanDisable() throws IOException {
        String attack = block(controller(), "publicbooleanhandleAttack(");

        assertBefore(attack, "interruptForManualInput(this.minecraft.player,false)", "if(!canStart(");
        String conflict = block(attack, "if(config.prioritizeManualHits&&this.state!=State.IDLE");
        assertTrue(conflict.contains("this.suppressNextOuterAttackSwing=true;"));
        assertTrue(conflict.contains("returntrue;"));
        assertFalse(conflict.contains("startSequence("),
                "a same-movement conflict is dropped, never replayed as a delayed attack");
    }

    @Test
    void initialShieldReleaseAndDelayWaitsFallThroughToTheOriginalClick() throws IOException {
        String attack = block(controller(), "publicbooleanhandleAttack(");
        String immediateOnly = block(attack,
                "if(config.prioritizeManualHits&&(waitingForShield");

        assertTrue(attack.contains("ManualHitPriority.canDisableImmediately("
                + "clientPlayer.isUsingItem(),"
                + "config.superBlatantMode,"
                + "config.swapMaxDelayMillis,config.firstAttackMaxDelayMillis)"));
        assertTrue(immediateOnly.contains("returnfalse;"));
        assertBefore(attack, "if(config.prioritizeManualHits&&(waitingForShield", "startSequence(");
    }

    @Test
    void aReadyRegularModeDisableUsesTheOriginalClickWithoutAnAimQueue() throws IOException {
        String source = controller();
        String start = block(source, "privatevoidstartSequence(");
        String inline = block(start, "if(interceptedClick&&(config.prioritizeManualHits"
                + "||usesImmediateFirstAttack(");
        assertTrue(inline.contains("this.firstAttackRunsInsideInterceptedClick=true;"));
        assertTrue(inline.contains("advanceReady(now);"));

        String first = block(source, "privatevoidexecuteFirstAttack(");
        assertTrue(first.contains("if(this.firstAttackRunsInsideInterceptedClick"
                + "||usesImmediateFirstAttack("));
        String aimed = block(source, "privatebooleanbeginAimedAttack(");
        String noFirstWait = block(aimed,
                "if(config.prioritizeManualHits&&stage==AttackStage.FIRST)");
        assertTrue(noFirstWait.contains("returnfalse;"));
        assertBefore(aimed, "if(config.prioritizeManualHits&&stage==AttackStage.FIRST)",
                "VanillaWebInteraction.begin(");
    }

    @Test
    void optionalSneakPreparationCannotHoldTheOriginalHit() throws IOException {
        String start = block(controller(), "privatevoidstartSequence(");
        String skipUnreadySneak = block(start,
                "if(config.prioritizeManualHits&&!isShieldDisableSneakReady(player,config))");

        assertTrue(skipUnreadySneak.contains("this.sneakOnDisableRequested=false;"));
        assertBefore(start, "if(config.prioritizeManualHits&&!isShieldDisableSneakReady(",
                "advanceReady(now);");
    }

    @Test
    void anUnsentDisableRestoresItsWeaponBeforeTheOriginalClickContinues() throws IOException {
        String source = controller();
        String attack = block(source, "publicbooleanhandleAttack(");
        String unsent = block(attack,
                "if(config.prioritizeManualHits&&!this.attackAwaitingMovementReset");
        assertTrue(attack.contains("!this.attackPacketSentThisAction"
                + "&&interruptForManualInput(clientPlayer,true)"));
        assertTrue(unsent.contains("returnfalse;"));

        String interrupt = block(source, "privatebooleaninterruptForManualInput(");
        assertTrue(interrupt.contains("rollbackUnsentAttack||ShieldHelperConfig.get().switchBackAfterAttack"));
        assertTrue(interrupt.contains("isItemInSlot(player,this.originalSlot,this.originalItem)"
                + "?this.originalSlot:Inventory.NOT_FOUND_INDEX"));
        assertBefore(interrupt, "VanillaWebInteraction.stop(this);", "selectSlot(player,manualRestoreSlot)");
        assertBefore(interrupt, "clearAttackAim();", "selectSlot(player,manualRestoreSlot)");
        assertTrue(interrupt.endsWith("finishSequence();returntrue;"));
    }

    @Test
    void preemptionRespectsSentActionsAndTheUsersOwnHotbarSelection() throws IOException {
        String interrupt = block(controller(), "privatebooleaninterruptForManualInput(");

        assertTrue(interrupt.contains("getSelectedSlot()==this.lastAutomaticSlot"));
        assertTrue(interrupt.contains("ManualHitPriority.atSafeBoundary("
                + "this.attackAwaitingMovementReset,this.inAfterMovementPacketPhase,"
                + "this.lastUseMovementTick,this.movementTick)"));
        String deferred = block(interrupt, "if(!safeBoundary)");
        assertTrue(deferred.contains("this.abortRestorePending=true;"));
        assertTrue(deferred.contains("this.restoreSlot=manualRestoreSlot;"));
        assertTrue(deferred.contains("transitionAfterMovement(State.WAITING_TO_RESTORE,0,System.nanoTime());"));
        assertTrue(deferred.contains("returnfalse;"));
        assertFalse(deferred.contains("selectSlot("));
        assertBefore(interrupt, "VanillaWebInteraction.stop(this);", "if(!safeBoundary)");
    }

    @Test
    void scrollingDuringDeferredManualCleanupCannotBeOverwrittenByRestore() throws IOException {
        String source = controller();
        String restore = block(source, "privatevoidexecuteRestore()");
        String newerIntent = block(restore, "if(this.manualInputRestorePending&&player!=null");

        assertTrue(restore.contains("getSelectedSlot()!=this.lastAutomaticSlot"
                + "||!isItemInSlot(player,this.restoreSlot,this.originalItem)"));
        assertTrue(newerIntent.contains("this.restoreSlot=Inventory.NOT_FOUND_INDEX;"));
        assertBefore(restore, "if(this.manualInputRestorePending&&player!=null",
                "selectSlot(player,this.restoreSlot);");
        assertTrue(block(source, "privatebooleaninterruptForManualInput(")
                .contains("this.manualInputRestorePending=true;"));
        assertTrue(block(source, "privatevoidfinishSequence()")
                .contains("this.manualInputRestorePending=false;"));
    }

    @Test
    void onlyTheObservedMatchingPlacementPacketMarksTheUseMovement() throws IOException {
        String outbound = block(controller(), "publicstaticvoidonOutboundUseItemOn(");

        assertBefore(outbound, "if(!matchesActivePlacementPacket(",
                "controller.lastUseMovementTick=controller.movementTick;");
        String mismatch = block(outbound, "if(!matchesActivePlacementPacket(");
        assertTrue(mismatch.contains("return;"));
        assertBefore(outbound, "controller.webPacketSentThisAction=true;",
                "controller.lastUseMovementTick=controller.movementTick;");
    }

    @Test
    void manualUseAndMiningAlsoInterruptFollowUpsInsteadOfWaitingForThem() throws IOException {
        String source = controller();
        String use = block(source, "publicstaticbooleanblocksManualUse(");

        assertTrue(use.contains("ShieldHelperConfig.get().prioritizeManualHits"));
        assertTrue(use.contains("return!controller.interruptForManualInput(client.player,false);"));
        assertTrue(block(source, "publicstaticbooleanblocksManualAttack(")
                .contains("returnblocksManualUse(client);"));
    }

    @Test
    void expiredActionsAreCancelledBeforeThePrePhysicsCallbackCanRun() throws IOException {
        String source = controller();
        String head = block(source, "publicstaticvoidbeforePlayerTick(");
        String expired = block(head, "if(controller.interactionExpired(now))");

        assertTrue(expired.contains("controller.finishExpiredInteractionBeforePhysics(now);return;"));
        assertBefore(head, "if(controller.interactionExpired(now))",
                "VanillaWebInteraction.executeReadyActionBeforePhysics(player);");
        assertTrue(block(source, "privatebooleaninteractionExpired(")
                .contains("InteractionDeadline.expired(this.state,now,this.readyAtNanos)"));
    }

    @Test
    void preparationAndSynchronizationRecheckExpiryIncludingAfterClientStalls() throws IOException {
        String source = controller();
        for (String method : new String[]{
                "privatebooleanprepareAimedAttack(",
                "privatebooleanisAimedAttackSynchronized(",
                "privatebooleanpreparePlacementRotation(",
                "privatebooleanisVanillaWebSynchronized(",
                "privatebooleanisPostWebBlockSynchronized("}) {
            assertTrue(block(source, method).contains("interactionExpired(System.nanoTime())"), method);
        }
        assertBefore(block(source, "privatevoidexecuteAimedAttack("),
                "isAimedAttackSynchronized(player,target,config)", "attack(player,target)");
        assertBefore(block(source, "privatevoidexecuteVanillaWeb("),
                "isVanillaWebSynchronized(currentPlayer,target,config)", "performBlockPlacement(");
        assertBefore(block(source, "privatevoidexecutePostWebBlock("),
                "isPostWebBlockSynchronized(currentPlayer,target,config)", "performBlockPlacement(");
        String attack = block(source, "privatebooleanattack(");
        assertTrue(block(attack, "if(interactionExpired(System.nanoTime()))")
                .contains("abortSequence();returnfalse;"));
        assertBefore(attack, "if(interactionExpired(System.nanoTime()))", "this.gameMode.attack(");
        String placement = block(source, "privateInteractionResultperformBlockPlacement(");
        assertTrue(block(placement, "if(interactionExpired(System.nanoTime()))")
                .contains("returnInteractionResult.PASS;"));
        assertBefore(placement, "if(interactionExpired(System.nanoTime()))", "this.gameMode.useItemOn(");
    }

    @Test
    void stunAndWebRetryBudgetsCannotGrowIntoSecondsUnderPriority() throws IOException {
        String source = controller();
        String finishAttack = block(source, "privatevoidfinishAttackStage(");
        assertTrue(finishAttack.contains("this.priorityStunDeadlineNanos="
                + "deadline(now,ManualHitPriority.STUN_WINDOW_MILLIS);"));
        String aimed = block(source, "privatebooleanbeginAimedAttack(");
        String stun = block(aimed, "if(config.prioritizeManualHits&&stage==AttackStage.STUN)");
        assertTrue(stun.contains("this.readyAtNanos=Math.min(this.readyAtNanos,this.priorityStunDeadlineNanos);"));
        String expiry = block(source, "privatebooleaninteractionExpired(");
        assertTrue(expiry.contains("isStunPending()"));
        String pendingStun = block(source, "privatebooleanisStunPending()");
        assertTrue(pendingStun.contains("this.state==State.WAITING_TO_STUN"));
        assertTrue(pendingStun.contains("this.state==State.WAITING_FOR_ATTACK_INPUT&&this.attackStage==AttackStage.STUN"));
        assertTrue(expiry.contains("now>=this.priorityStunDeadlineNanos"));
        String expired = block(source, "privatevoidfinishExpiredInteractionBeforePhysics(");
        assertBefore(expired, "ManualHitPriority.canPreserveWebAfterMissedStun(", "beginStunWeb(");
        assertFalse(expired.contains("executeStunAttack("),
                "a grace window for web preparation must never replay the missed stun");
        String web = block(source, "privateintwebInputTimeoutMillis()");
        assertTrue(block(web, "if(ShieldHelperConfig.get().prioritizeManualHits)")
                .contains("returnManualHitPriority.WEB_RETRY_MILLIS;"));
    }

    private static String controller() throws IOException {
        return Files.readString(Path.of("src", "main", "java", "com", "example",
                        "shieldhelper", "client", "ShieldSequenceController.java"))
                .replaceAll("(?s)/\\*.*?\\*/", "")
                .replaceAll("(?m)//[^\\r\\n]*", "")
                .replaceAll("\\s+", "");
    }

    private static String block(String source, String marker) {
        int markerStart = source.indexOf(marker);
        assertTrue(markerStart >= 0, "Missing method or branch: " + marker);
        int start = source.indexOf('{', markerStart);
        assertTrue(start >= 0, "Missing body: " + marker);
        int depth = 1;
        for (int end = start + 1; end < source.length(); end++) {
            char current = source.charAt(end);
            if (current == '{') {
                depth++;
            } else if (current == '}' && --depth == 0) {
                return source.substring(start + 1, end);
            }
        }
        throw new AssertionError("Unclosed body: " + marker);
    }

    private static void assertBefore(String source, String first, String second) {
        int firstIndex = source.indexOf(first);
        int secondIndex = source.indexOf(second);
        assertTrue(firstIndex >= 0 && secondIndex > firstIndex,
                first + " must precede " + second);
    }
}
