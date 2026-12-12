package com.example.shieldhelper.client;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Guards controller integration that requires a live client to execute. */
final class PendingShieldClickWiringTest {
    @Test
    void onlyAnAlreadyRaisedOrRaisingShieldCanInterceptTheUsersClick() throws IOException {
        String source = controller();
        String start = block(source, "privatebooleancanStart(");
        String intent = block(source, "privatestaticbooleanisUsingShield(");
        String attack = block(source, "publicbooleanhandleAttack(");

        assertTrue(start.contains("!isBlocking(livingTarget)&&!isUsingShield(livingTarget)"));
        assertTrue(intent.contains("entity.isUsingItem()"));
        assertTrue(intent.contains("entity.getUseItem().is(Items.SHIELD)"));
        assertTrue(intent.contains("DataComponents.BLOCKS_ATTACKS"));
        assertBefore(attack, "if(!canStart(", "newPendingShieldClick(");
        assertBefore(attack, "canDisableRaisingShield(", "newPendingShieldClick(");
        assertBefore(attack, "attackRayReachesTarget(", "newPendingShieldClick(");
    }

    @Test
    void pendingInterceptionOwnsTheClickWithoutSendingOrPreparingAnAction() throws IOException {
        String source = controller();
        String attack = block(source, "publicbooleanhandleAttack(");
        String waiting = block(attack, "if(waitingForShield)");

        assertTrue(waiting.contains("this.state=State.WAITING_FOR_SHIELD;"));
        assertTrue(waiting.contains("this.allowNextOuterAttackSwing=false;"));
        assertTrue(waiting.contains("this.suppressNextOuterAttackSwing=true;"));
        assertTrue(waiting.contains("returntrue;"));
        for (String action : new String[]{"startSequence(", "selectSlot(", "SilentRotation.set(",
                "this.gameMode.", "sneakOnDisableRequested=true"}) {
            assertFalse(waiting.contains(action), action + " must wait for actual blocking");
        }
        assertBefore(attack, "if(this.state!=State.IDLE)", "newPendingShieldClick(");
        assertTrue(block(source, "publicstaticbooleanblocksManualUse(")
                .contains("controller.state!=State.IDLE"));
        assertTrue(block(source, "publicstaticbooleanblocksManualAttack(")
                .contains("returnblocksManualUse(client);"));
    }

    @Test
    void repeatClicksRevalidateOldIntentBeforeSuppressionWithoutRenewingItsTimer() throws IOException {
        String attack = block(controller(), "publicbooleanhandleAttack(");

        assertBefore(attack, "!canContinuePendingShieldClick(System.nanoTime(),config)",
                "if(this.state!=State.IDLE)");
        String staleIntent = block(attack, "if(this.state==State.WAITING_FOR_SHIELD");
        assertTrue(staleIntent.contains("finishSequence();"));
        String activeIntent = block(attack, "if(this.state!=State.IDLE)");
        assertTrue(activeIntent.contains("returntrue;"));
        assertFalse(activeIntent.contains("newPendingShieldRaise("));
        assertFalse(staleIntent.contains("newPendingShieldRaise("));
        assertBefore(attack, "if(this.state!=State.IDLE)", "newPendingShieldRaise(");
        assertEquals(1, occurrences(attack, "newPendingShieldRaise("),
                "only a newly accepted click may create a raise deadline");
    }

    @Test
    void pendingValidationRetainsContextWeaponAndTheSameShieldUse() throws IOException {
        String check = block(controller(), "privatebooleancanContinuePendingShieldClick(");

        for (String guard : new String[]{
                "click.player()!=this.minecraft.player",
                "!canStart(click.player(),click.target(),config)",
                "getSelectedSlot()!=click.originalSlot()",
                "ItemStack.isSameItemSameComponents(click.originalStack(),click.player().getMainHandItem())",
                "hasMovementAffectingMainHandModifiers(click.player().getMainHandItem())",
                "!isUsingShield(click.target())",
                "click.target().getUsedItemHand()!=click.shieldHand()",
                "ItemStack.isSameItemSameComponents(click.shieldStack(),click.target().getUseItem())",
                "click.timing().canContinue(now,this.movementTick,click.target().getTicksUsingItem())",
                "findItem(click.player(),false)",
                "Inventory.isHotbarSlot(axeSlot)",
                "canDisableRaisingShield(click.player(),click.target(),",
                "attackRayReachesTarget(click.player(),click.player().getEyePosition(),",
                "attackReach(click.player(),config)"}) {
            assertTrue(check.contains(guard), "Missing pending guard: " + guard);
        }
        assertTrue(check.contains("usesSilentAim(config)?RotationMath.toTarget("),
                "silent aim must validate a fresh target ray while the visible camera stays independent");
    }

    @Test
    void actualBlockingAndDisableEligibilityMustPassBeforePromotion() throws IOException {
        String source = controller();
        String promotion = block(source, "privatevoidadvancePendingShieldClick(");
        String activeStack = block(source, "privatestaticbooleancanDisableTargetShield(");

        assertBefore(promotion, "canContinuePendingShieldClick(now,config)", "isBlocking(click.target())");
        assertBefore(promotion, "isBlocking(click.target())", "canDisableTargetShieldInSlot(");
        assertBefore(promotion, "canDisableTargetShieldInSlot(", "startSequence(");
        assertTrue(block(promotion, "if(!isBlocking(click.target()))").contains("return;"));
        assertTrue(activeStack.contains("target.getItemBlockingWith()"));
        assertFalse(activeStack.contains("getUseItem()"));
        assertTrue(block(source, "privatebooleancanRunAttackStage(")
                .contains("canDisableTargetShieldNow(attacker,target,selectedSlot)"));
    }

    @Test
    void promotedSequenceCannotClaimAnOuterSwingFromTheEarlierClick() throws IOException {
        String source = controller();
        String promotion = block(source, "privatevoidadvancePendingShieldClick(");
        String start = block(source, "privatevoidstartSequence(");

        assertTrue(promotion.contains(
                "startSequence(click.player(),click.target(),click.originalSlot(),"
                        + "click.originalStack().getItem(),config,false);"));
        String inline = block(start, "if(interceptedClick&&(config.prioritizeManualHits"
                + "||usesImmediateFirstAttack(");
        assertTrue(inline.contains("this.firstAttackRunsInsideInterceptedClick=true;"));
        assertTrue(inline.contains("advanceReady(now);"));
        String cameraSeed = block(start, "if(interceptedClick)");
        for (String snapshot : new String[]{"this.lastKnownServerYaw=player.getYRot();",
                "this.lastKnownServerPitch=player.getXRot();",
                "this.lastPublishedEyePosition=player.getEyePosition();"}) {
            assertTrue(cameraSeed.contains(snapshot),
                    "the visible camera may seed a server snapshot only for the actual intercepted click");
            assertEquals(1, occurrences(start, snapshot),
                    "delayed promotion must retain its real published movement snapshot");
        }
    }

    @Test
    void manualHitPriorityNeverCapturesAClickDuringTheShieldRaise() throws IOException {
        String attack = block(controller(), "publicbooleanhandleAttack(");
        String immediateOnly = block(attack,
                "if(config.prioritizeManualHits&&(waitingForShield");

        assertTrue(immediateOnly.contains("returnfalse;"),
                "the original vanilla click must proceed instead of being buffered");
        assertBefore(attack, "if(config.prioritizeManualHits&&(waitingForShield",
                "newPendingShieldClick(");
    }

    @Test
    void promotionRunsOnlyAtThePrePhysicsBoundary() throws IOException {
        String source = controller();
        String prePhysics = block(source, "publicstaticvoidbeforePlayerTick(");
        String tick = block(source, "privatevoidtick()");
        String passive = block(tick, "if(this.state==State.WAITING_FOR_SHIELD)");

        assertTrue(prePhysics.contains("controller.advancePendingShieldClick(now,config);"));
        assertEquals(2, occurrences(source, "advancePendingShieldClick("),
                "the promotion method must have exactly one call site");
        assertTrue(passive.contains("canContinuePendingShieldClick(now,config)"));
        assertTrue(passive.contains("return;"));
        assertFalse(passive.contains("startSequence("));
        assertFalse(passive.contains("advanceReady("));
        assertTrue(block(source, "privatevoidadvanceReady(")
                .contains("this.state!=State.WAITING_FOR_SHIELD"));
    }

    @Test
    void cancellationDropsThePendingClickBeforeAnyRestoreCanBeSent() throws IOException {
        String source = controller();
        String abort = block(source, "privatevoidabortSequence()");
        String waiting = block(abort, "if(this.state==State.WAITING_FOR_SHIELD)");

        assertTrue(waiting.contains("finishSequence();return;"));
        assertBefore(abort, "if(this.state==State.WAITING_FOR_SHIELD)", "shouldRestoreAfterAbort(");
        assertTrue(block(source, "privatevoidfinishSequence()")
                .contains("this.pendingShieldClick=null;"));
        assertTrue(block(source, "publicstaticvoidcancelActive()")
                .contains("controller.abortSequence();"));

        String runtime = source("ShieldHelperRuntime.java");
        assertTrue(block(runtime, "publicstaticvoidcancelPendingSequences()")
                .contains("ShieldSequenceController.cancelActive();"));
        for (String event : new String[]{"JOIN", "DISCONNECT", "AFTER_CLIENT_LEVEL_CHANGE", "CLIENT_STOPPING"}) {
            int hook = runtime.indexOf("." + event + ".register(");
            assertTrue(hook >= 0, "Missing lifecycle hook " + event);
            assertTrue(runtime.substring(hook, runtime.indexOf(';', hook))
                    .contains("cancelPendingSequences()"), event + " must discard pending input");
        }
    }

    @Test
    void automaticSneakStartsOnlyAfterThePendingClickIsPromoted() throws IOException {
        assertFalse(ShieldDisableSneak.isAttackPhase(
                ShieldSequenceController.State.WAITING_FOR_SHIELD, false));
        String source = controller();
        String waiting = block(block(source, "publicbooleanhandleAttack("), "if(waitingForShield)");
        assertFalse(waiting.contains("ShieldDisableSneak.shouldSneak("));
        assertTrue(block(source, "privatevoidstartSequence(")
                .contains("this.sneakOnDisableRequested=ShieldDisableSneak.shouldSneak("));
        assertTrue(block(source, "privatevoidfinishSequence()")
                .contains("this.sneakOnDisableRequested=false;"));
    }

    private static String controller() throws IOException {
        return source("ShieldSequenceController.java");
    }

    private static String source(String name) throws IOException {
        return Files.readString(Path.of("src", "main", "java", "com", "example",
                        "shieldhelper", "client", name))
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

    private static int occurrences(String source, String token) {
        return (source.length() - source.replace(token, "").length()) / token.length();
    }
}
