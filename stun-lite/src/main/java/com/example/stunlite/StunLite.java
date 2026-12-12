package com.example.stunlite;

import com.example.stunlite.mixin.GameModeAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** One in-flight click, no target scanning, rotations, or packet fabrication. */
public final class StunLite {
    private static final Logger LOGGER = LoggerFactory.getLogger("stun-lite");
    private static Pending pending;

    private StunLite() {
    }

    public static void onAttack(Minecraft client, MultiPlayerGameMode gameMode,
                                Player player, Entity target) {
        StunDiagnostics.StartOutcome outcome;
        try {
            outcome = prepareAttack(client, gameMode, player, target);
        } catch (RuntimeException exception) {
            outcome = StunDiagnostics.StartOutcome.VALIDATION_THREW;
            LOGGER.warn("Stun Lite skipped a disable it could not validate.", exception);
        }
        // Every physical click reaches vanilla exactly once. Vanilla synchronizes
        // the selected slot here and Minecraft.startAttack supplies its swing.
        try {
            gameMode.attack(player, target);
        } catch (RuntimeException exception) {
            if (pending != null) {
                pending.followUpAllowed = false;
                noteCancellation(pending, StunDiagnostics.Outcome.FIRST_ATTACK_THREW);
            }
            throw exception;
        } finally {
            // Capture only after the physical attack was invoked. Output is
            // deferred to a later idle tick RETURN, even for a rejected start.
            recordStartDiagnostic(outcome);
        }
    }

    private static StunDiagnostics.StartOutcome prepareAttack(Minecraft client, MultiPlayerGameMode gameMode,
                                                              Player player, Entity target) {
        // Keep the original gate order and vanilla fallback. A rejected start
        // must not consume the physical click or create any delayed action.
        if (!StunLiteControls.canAttack()) {
            return StunDiagnostics.StartOutcome.CONTROL_NOT_READY;
        }
        if (pending != null) {
            return StunDiagnostics.StartOutcome.PREVIOUS_SEQUENCE_PENDING;
        }
        if (!(player instanceof LocalPlayer local)) {
            return StunDiagnostics.StartOutcome.ATTACKER_NOT_LOCAL;
        }
        if (!(target instanceof Player victim)) {
            return StunDiagnostics.StartOutcome.TARGET_NOT_PLAYER;
        }
        if (!usable(client, local)) {
            return StunDiagnostics.StartOutcome.INPUT_OR_PLAYER_UNUSABLE;
        }
        if (gameMode != client.gameMode) {
            return StunDiagnostics.StartOutcome.GAME_MODE_CHANGED;
        }
        ItemStack original = local.getMainHandItem();
        if (!StunEligibility.startingWeapon(original)) {
            return original.is(ItemTags.AXES) ? StunDiagnostics.StartOutcome.STARTING_WITH_AXE
                    : StunDiagnostics.StartOutcome.STARTING_WEAPON_UNSUPPORTED;
        }
        boolean foundAxe = false;
        for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
            ItemStack axe = local.getInventory().getItem(slot);
            if (!axe.is(ItemTags.AXES)) {
                continue;
            }
            foundAxe = true;
            if (!StunEligibility.canDisable(local, victim, axe)) {
                continue;
            }
            double reach = StunEligibility.reach(local, original, axe);
            if (!StunEligibility.clearRay(local, victim, local.getEyePosition(),
                    local.getYRot(), local.getXRot(), reach)) {
                return StunDiagnostics.StartOutcome.RAY_OR_REACH_FAILED;
            }
            Pending next = new Pending(local, gameMode, victim,
                    local.getInventory().getSelectedSlot(), original.getItem(), slot,
                    original.copy(), axe.copy(), StunLiteConfig.get());
            local.getInventory().setSelectedSlot(slot);
            pending = next;
            next.firstHitNanos = System.nanoTime();
            return StunDiagnostics.StartOutcome.STARTED;
        }
        return foundAxe ? StunDiagnostics.StartOutcome.NO_AXE_CAN_DISABLE : StunDiagnostics.StartOutcome.NO_AXE;
    }

    /** Observation before vanilla can reject an air/block/cooldown attack. */
    public static void recordAttackInput(Minecraft client) {
        try {
            if (StunLiteConfig.get().debugSecondHit) {
                StunDiagnostics.InputHit hit = client.hitResult == null ? StunDiagnostics.InputHit.NONE
                        : switch (client.hitResult.getType()) {
                            case ENTITY -> StunDiagnostics.InputHit.ENTITY;
                            case BLOCK -> StunDiagnostics.InputHit.BLOCK;
                            case MISS -> StunDiagnostics.InputHit.MISS;
                        };
                StunDebugStatus.input(hit.name());
                StunDiagnostics.input(true, hit);
            }
        } catch (RuntimeException ignored) {
            // An observer cannot cancel or replace a physical click.
            StunDebugStatus.failure("input-debug");
        }
    }

    private static void recordStartDiagnostic(StunDiagnostics.StartOutcome outcome) {
        try {
            boolean enabled = StunLiteConfig.get().debugSecondHit;
            if (enabled) {
                StunDebugStatus.start(outcome.name());
            }
            StunDiagnostics.start(enabled, outcome);
        } catch (RuntimeException ignored) {
            // Neither diagnostics nor a config read may affect vanilla attacks.
            StunDebugStatus.failure("start-debug");
        }
    }

    public static void onManualInput(Minecraft client) {
        Pending current = pending;
        if (current == null) {
            return;
        }
        current.followUpAllowed = false;
        noteCancellation(current, StunDiagnostics.Outcome.MANUAL_INPUT);
        if (!sameContext(client, current)) {
            pending = null;
            recordDiagnostic(current, StunDiagnostics.Outcome.CONTEXT_CHANGED, System.nanoTime());
        } else if (current.swapBack.hasTickEnded()) {
            // A configured hold never delays a new physical click or use.
            // Before the first tick-end, defer to a following input tick instead.
            cancelPending(client);
        }
    }

    public static void onClientTick(Minecraft client) {
        // Controls cancels an owned slot before changing compatibility ownership.
        StunLiteControls.tick(client);
        Pending current = pending;
        if (current == null) {
            return;
        }
        if (!canHold(client, current)) {
            noteCancellation(current, StunDiagnostics.Outcome.STATE_CHANGED);
            cancelPending(client);
            return;
        }
        StunSwapBackTiming.Boundary boundary = current.swapBack.onTickStart();
        if (boundary == StunSwapBackTiming.Boundary.INTERRUPTED) {
            // An interrupted attack or input phase only restores; never replay it.
            noteCancellation(current, StunDiagnostics.Outcome.INTERRUPTED_TICK);
            cancelPending(client);
            return;
        }
        if (boundary == StunSwapBackTiming.Boundary.FINISH) {
            tryEarlyFollowUp(client, current);
        }
        // Conflicting input or an unmet target leaves the normal input-first
        // path intact. A restore-only axe hold still waits for that path too.
    }

    private static void tryEarlyFollowUp(Minecraft client, Pending current) {
        if (!current.doubleClick || !StunLiteConfig.get().doubleClick
                || !StunEarlyInput.isClear(client)
                || !StunTiming.canFollowUp(current.swapBack.hasTickEnded(), current.followUpAllowed,
                current.firstHitNanos, System.nanoTime(), current.secondHitDelayMillis)
                || !earlyTargetReady(current)) {
            // In particular, do not defer a too-early target here: it may become
            // due by handleKeybinds RETURN in this very same tick.
            return;
        }
        pending = null;
        finishStun(client, current);
    }

    private static boolean earlyTargetReady(Pending current) {
        try {
            LocalPlayer player = current.player;
            ItemStack original = player.getInventory().getItem(current.originalSlot);
            ItemStack held = player.getMainHandItem();
            if (original.getItem() != current.originalItem
                    || !StunEligibility.safeToSwap(original) || !StunEligibility.safeToSwap(held)
                    || !StunEligibility.canCheckBeforeRestore(original, held)
                    || !StunEligibility.targetAllowed(player, current.target)) {
                return false;
            }
            if (!(player.raycastHitResult(1.0F, player) instanceof EntityHitResult hit)
                    || hit.getEntity() != current.target) {
                return false;
            }
            double reach = StunEligibility.reach(player, current.originalStack, current.axeStack);
            return StunEligibility.clearRay(player, current.target, player.getEyePosition(),
                    player.getYRot(), player.getXRot(), reach);
        } catch (RuntimeException ignored) {
            // This is only an optional early opportunity. Never consume the
            // pending hit or restore the slot until its preflight succeeds.
            return false;
        }
    }

    public static void onContinueAttack(Minecraft client, boolean attacking) {
        Pending current = pending;
        if (attacking && current != null && current.swapBack.hasTickEnded()
                && client.hitResult != null && client.hitResult.getType() == HitResult.Type.BLOCK) {
            // Held mining has no new startAttack call. Restore before vanilla
            // starts digging, but do not cancel holds while aiming at an entity.
            onManualInput(client);
        }
    }

    public static void afterManualInputs(Minecraft client) {
        Pending current = pending;
        if (current == null || !current.swapBack.isDueAfterInputs()) {
            return;
        }
        if (!canHold(client, current)) {
            noteCancellation(current, StunDiagnostics.Outcome.STATE_CHANGED);
            cancelPending(client);
            return;
        }
        if (current.doubleClick) {
            boolean enabled = StunLiteConfig.get().doubleClick;
            StunTiming.Decision decision = StunTiming.decide(enabled,
                    current.firstHitNanos, System.nanoTime(), current.secondHitDelayMillis);
            if (decision == StunTiming.Decision.WAIT) {
                if (current.debug != null) {
                    current.debug.deferredInputs++;
                }
                if (!current.swapBack.deferUntilNextInputPhase()) {
                    noteCancellation(current, StunDiagnostics.Outcome.INTERRUPTED_TICK);
                    cancelPending(client);
                }
                return;
            }
            if (decision == StunTiming.Decision.SKIP) {
                noteCancellation(current, enabled ? StunDiagnostics.Outcome.DEADLINE
                        : StunDiagnostics.Outcome.DISABLED);
                cancelPending(client);
                return;
            }
        }
        pending = null;
        finishStun(client, current);
    }

    public static void afterClientTickEnd(Minecraft client) {
        Pending current = pending;
        if (current != null) {
            // Observation only. Tick END does not open a new action phase:
            // neither normal completion nor cancellation may send a slot here.
            // The next input tick performs restoration or restore-only cleanup.
            current.swapBack.onTickEnd();
        }
    }

    /** Logging only, after tick work and only when no hit is awaiting dispatch. */
    public static void flushDiagnostics() {
        if (pending == null) {
            try {
                StunLiteConfig config = StunLiteConfig.get();
                StunDiagnostics.observeState(config.debugSecondHit, StunLiteControls.isAvailable(),
                        StunLiteControls.isEnabled(), StunLiteControls.canAttack(),
                        config.doubleClick, config.secondHitDelayMillis);
                StunDiagnostics.flush();
            } catch (RuntimeException ignored) {
                // Read-only runtime markers and logging must not break a tick.
                StunDebugStatus.failure("tick-debug");
            }
        }
    }

    /** Restore-only cleanup, called at safe tick boundaries or after a completed tick. */
    public static void cancelPending(Minecraft client) {
        Pending current = pending;
        pending = null;
        if (current != null && sameContext(client, current)) {
            restore(current);
        }
        if (current != null) {
            recordDiagnostic(current, StunDiagnostics.Outcome.CANCELLED, System.nanoTime());
        }
    }

    private static boolean canHold(Minecraft client, Pending current) {
        return sameContext(client, current) && StunLiteControls.canAttack()
                && current.followUpAllowed && usable(client, current.player)
                && current.player.getInventory().getSelectedSlot() == current.axeSlot
                && current.player.getMainHandItem().getItem() == current.axeStack.getItem();
    }

    private static void finishStun(Minecraft client, Pending current) {
        if (!sameContext(client, current)) {
            recordDiagnostic(current, StunDiagnostics.Outcome.CONTEXT_CHANGED, System.nanoTime());
            return;
        }
        if (!restore(current)) {
            recordDiagnostic(current, StunDiagnostics.Outcome.RESTORE_FAILED, System.nanoTime());
            return;
        }
        LocalPlayer player = current.player;
        StunDiagnostics.Outcome failure = StunDiagnostics.Outcome.VALIDATION_THREW;
        try {
            double reach = StunEligibility.reach(player, current.originalStack, current.axeStack);
            if (!current.doubleClick || !StunLiteConfig.get().doubleClick) {
                recordDiagnostic(current, StunDiagnostics.Outcome.DISABLED, System.nanoTime());
                return;
            }
            if (!StunLiteControls.canAttack() || !usable(client, player)) {
                recordDiagnostic(current, StunDiagnostics.Outcome.STATE_CHANGED, System.nanoTime());
                return;
            }
            sampleAttackCharge(current, player);
            if (player.cannotAttackWithItem(player.getMainHandItem(), 0)) {
                recordDiagnostic(current, StunDiagnostics.Outcome.MINIMUM_CHARGE, System.nanoTime());
                return;
            }
            if (!StunEligibility.targetAllowed(player, current.target)) {
                recordDiagnostic(current, StunDiagnostics.Outcome.TARGET_INVALID, System.nanoTime());
                return;
            }
            // Minecraft.hitResult predates this tick's movement. Read vanilla's
            // current pick without changing its stored pick.
            if (!(player.raycastHitResult(1.0F, player) instanceof EntityHitResult hit)
                    || hit.getEntity() != current.target) {
                recordDiagnostic(current, StunDiagnostics.Outcome.CROSSHAIR_CHANGED, System.nanoTime());
                return;
            }
            if (!StunEligibility.clearRay(player, current.target, player.getEyePosition(),
                    player.getYRot(), player.getXRot(), reach)) {
                recordDiagnostic(current, StunDiagnostics.Outcome.RAY_OR_REACH_FAILED, System.nanoTime());
                return;
            }
            failure = StunDiagnostics.Outcome.ATTACK_CALL_THREW;
            long checkedNanos = System.nanoTime();
            if (StunTiming.canFollowUp(current.swapBack.hasTickEnded(), current.followUpAllowed,
                    current.firstHitNanos, checkedNanos, current.secondHitDelayMillis)) {
                // No retry, re-aim, or replay if the visible target moved away.
                current.gameMode.attack(player, current.target);
                failure = StunDiagnostics.Outcome.ATTACK_RETURNED_SWING_THREW;
                player.swing(InteractionHand.MAIN_HAND);
                recordDiagnostic(current, StunDiagnostics.Outcome.ATTACK_CALL_RETURNED, checkedNanos);
            } else {
                recordDiagnostic(current, StunDiagnostics.Outcome.DEADLINE, checkedNanos);
            }
        } catch (RuntimeException exception) {
            recordDiagnostic(current, failure, System.nanoTime());
            LOGGER.warn(failure == StunDiagnostics.Outcome.ATTACK_RETURNED_SWING_THREW
                    ? "Stun Lite's attack call returned, but its follow-up swing failed."
                    : "Stun Lite could not complete its follow-up; server damage is unknown.", exception);
        }
    }

    private static void noteCancellation(Pending current, StunDiagnostics.Outcome reason) {
        if (current.debug != null) {
            current.debug.noteCancellation(reason);
        }
    }

    private static void sampleAttackCharge(Pending current, LocalPlayer player) {
        if (current.debug != null) {
            try {
                // Same partial tick used by vanilla's attack calculation, before
                // attack resets it. This is a client estimate, not server state.
                current.debug.attackCharge = player.getAttackStrengthScale(0.5F);
            } catch (RuntimeException ignored) {
                // Leave charge unavailable; sampling cannot cancel a real hit.
            }
        }
    }

    private static void recordDiagnostic(Pending current, StunDiagnostics.Outcome outcome, long nowNanos) {
        if (current.debug != null) {
            StunDiagnostics.complete(current.debug, outcome, nowNanos - current.firstHitNanos);
        }
    }

    private static boolean restore(Pending current) {
        LocalPlayer player = current.player;
        if (player.getInventory().getSelectedSlot() != current.axeSlot
                || player.getInventory().getItem(current.originalSlot).getItem() != current.originalItem
                || !StunEligibility.safeToSwap(player.getInventory().getItem(current.originalSlot))) {
            return false; // Never undo a manual scroll or equip a replaced item.
        }
        try {
            player.getInventory().setSelectedSlot(current.originalSlot);
            ((GameModeAccessor) current.gameMode).stunlite$syncSelectedSlot();
            return true;
        } catch (RuntimeException exception) {
            LOGGER.warn("Stun Lite could not restore the original slot.", exception);
            return false;
        }
    }

    private static boolean usable(Minecraft client, LocalPlayer player) {
        return client.player == player && client.level == player.level() && client.gameMode != null
                && client.screen == null && client.getOverlay() == null && client.getCameraEntity() == player
                && player.connection.hasClientLoaded() && player.isAlive() && !player.isSpectator()
                && !player.isPassenger() && !player.isUsingItem() && !client.gameMode.isDestroying();
    }

    private static boolean sameContext(Minecraft client, Pending current) {
        return client.player == current.player && client.gameMode == current.gameMode
                && client.level == current.level && current.player.level() == current.level
                && current.player.connection.hasClientLoaded();
    }

    private static final class Pending {
        final LocalPlayer player;
        final MultiPlayerGameMode gameMode;
        final Level level;
        final Player target;
        final int originalSlot;
        final Item originalItem;
        final int axeSlot;
        final ItemStack originalStack;
        final ItemStack axeStack;
        final StunSwapBackTiming swapBack;
        final boolean doubleClick;
        final int secondHitDelayMillis;
        final StunDiagnostics.Trace debug;
        long firstHitNanos;
        boolean followUpAllowed = true;

        Pending(LocalPlayer player, MultiPlayerGameMode gameMode, Player target, int originalSlot,
                Item originalItem, int axeSlot, ItemStack originalStack, ItemStack axeStack,
                StunLiteConfig config) {
            this.player = player;
            this.gameMode = gameMode;
            this.level = player.level();
            this.target = target;
            this.originalSlot = originalSlot;
            this.originalItem = originalItem;
            this.axeSlot = axeSlot;
            this.originalStack = originalStack;
            this.axeStack = axeStack;
            this.doubleClick = config.doubleClick;
            this.secondHitDelayMillis = Math.clamp(config.secondHitDelayMillis, 0,
                    StunLiteConfig.MAX_SECOND_HIT_DELAY_MILLIS);
            // With the extra hit enabled, its target controls the real restore.
            // A separate multi-tick axe hold must not consume its entire window.
            this.swapBack = new StunSwapBackTiming(this.doubleClick ? 0 : config.swapBackDelayTicks);
            this.debug = StunDiagnostics.begin(config.debugSecondHit && this.doubleClick, this.secondHitDelayMillis);
        }
    }
}
