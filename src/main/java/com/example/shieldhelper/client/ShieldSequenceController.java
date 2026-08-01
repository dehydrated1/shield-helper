package com.example.shieldhelper.client;

import com.example.shieldhelper.ShieldHelperMod;
import com.example.shieldhelper.config.ShieldHelperConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;

import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

public final class ShieldSequenceController {
    private static final int MAX_INLINE_TRANSITIONS = 8;
    private static final int WEB_INPUT_TIMEOUT_MILLIS = 1_000;
    private static final double VISIBLE_ROTATION_TOLERANCE_DEGREES = 0.25D;

    private static ShieldSequenceController activeController;

    private final Minecraft minecraft;
    private final MultiPlayerGameMode gameMode;
    private final Runnable ensureHasSentCarriedItem;
    private final WebPlacementPlanner webPlacementPlanner;

    private State state = State.IDLE;
    private long readyAtNanos;
    private boolean syntheticAttack;
    private LocalPlayer sequencePlayer;
    private LivingEntity target;
    private int originalSlot = Inventory.NOT_FOUND_INDEX;
    private Item originalItem;
    private int restoreSlot = Inventory.NOT_FOUND_INDEX;
    private WebPlacementPlanner.Plan webPlan;

    public ShieldSequenceController(Minecraft minecraft, MultiPlayerGameMode gameMode,
                                    Runnable ensureHasSentCarriedItem) {
        this.minecraft = Objects.requireNonNull(minecraft, "minecraft");
        this.gameMode = Objects.requireNonNull(gameMode, "gameMode");
        this.ensureHasSentCarriedItem = Objects.requireNonNull(
                ensureHasSentCarriedItem,
                "ensureHasSentCarriedItem"
        );
        this.webPlacementPlanner = new WebPlacementPlanner(minecraft);
    }

    public boolean handleAttack(Player player, Entity attackedEntity) {
        if (this.syntheticAttack) {
            return false;
        }

        activate();
        if (this.state != State.IDLE) {
            return true;
        }

        ShieldHelperConfig config = ShieldHelperConfig.get();
        if (!canStart(player, attackedEntity, config)) {
            return false;
        }

        LocalPlayer clientPlayer = this.minecraft.player;
        ItemStack mainHandStack = clientPlayer.getMainHandItem();
        boolean holdingSword = mainHandStack.is(ItemTags.SWORDS);
        boolean holdingMace = mainHandStack.getItem() instanceof MaceItem;
        int axeSlot = findItem(clientPlayer, false);
        if ((!holdingSword && !holdingMace) || axeSlot == Inventory.NOT_FOUND_INDEX) {
            return false;
        }

        if (!config.blatantMode && config.missPercentage > 0
                && ThreadLocalRandom.current().nextInt(100) < config.missPercentage) {
            ShieldHelperRuntime.triggerCooldownTicks = Math.max(2, config.attackCooldownTicks);
            return false;
        }

        try {
            startSequence(
                    clientPlayer,
                    (LivingEntity) attackedEntity,
                    clientPlayer.getInventory().getSelectedSlot(),
                    mainHandStack.getItem(),
                    config
            );
        } catch (RuntimeException exception) {
            abortSequence();
            ShieldHelperMod.LOGGER.warn("Shield Helper sequence failed.", exception);
        }
        return true;
    }

    public static void tickActive(Minecraft client) {
        ShieldSequenceController controller = activeController;
        if (controller == null) {
            return;
        }

        if (controller.minecraft != client || client.gameMode != controller.gameMode) {
            controller.abortSequence();
            activeController = null;
            return;
        }

        controller.tick();
    }

    public static void cancelActive() {
        ShieldSequenceController controller = activeController;
        activeController = null;
        if (controller != null) {
            controller.abortSequence();
        }
    }

    private void activate() {
        ShieldSequenceController previous = activeController;
        if (previous != null && previous != this) {
            previous.abortSequence();
        }
        activeController = this;
    }

    private void tick() {
        if (this.state == State.IDLE) {
            return;
        }

        try {
            ShieldHelperConfig config = ShieldHelperConfig.get();
            LocalPlayer player = this.minecraft.player;
            if (!hasBaseContext(player, config)) {
                abortSequence();
                return;
            }

            long now = System.nanoTime();
            if (this.state == State.WAITING_FOR_WEB_INPUT) {
                if (now >= this.readyAtNanos) {
                    abortSequence();
                }
                return;
            }

            if (this.state != State.WAITING_TO_RESTORE) {
                boolean requireShieldBlocking = this.state == State.WAITING_TO_SWAP
                        || this.state == State.WAITING_TO_ATTACK;
                if (!canContinue(player, this.target, requireShieldBlocking, config)) {
                    abortSequence();
                    return;
                }
            }

            advanceReady(now);
        } catch (RuntimeException exception) {
            abortSequence();
            ShieldHelperMod.LOGGER.warn("Shield Helper tick sequence failed.", exception);
        }
    }

    private void startSequence(LocalPlayer player, LivingEntity target, int originalSlot,
                               Item originalItem, ShieldHelperConfig config) {
        this.sequencePlayer = player;
        this.target = target;
        this.originalSlot = originalSlot;
        this.originalItem = originalItem;
        this.restoreSlot = Inventory.NOT_FOUND_INDEX;
        this.webPlan = null;
        transition(State.WAITING_TO_SWAP, delayMillis(config, config.swapDelayMillis), System.nanoTime());
        advanceReady(System.nanoTime());
    }

    private void advanceReady(long now) {
        int transitions = 0;
        while (this.state != State.IDLE && this.state != State.WAITING_FOR_WEB_INPUT
                && now >= this.readyAtNanos) {
            if (++transitions > MAX_INLINE_TRANSITIONS) {
                abortSequence();
                ShieldHelperMod.LOGGER.warn("Shield Helper stopped a non-terminating sequence transition.");
                return;
            }

            switch (this.state) {
                case WAITING_TO_SWAP -> executeSwap(now);
                case WAITING_TO_ATTACK -> executeFirstAttack(now);
                case WAITING_TO_STUN -> executeStunAttack(now);
                case WAITING_TO_WEB -> executeStunWeb(now);
                case WAITING_TO_RESTORE -> executeRestore();
                case IDLE, WAITING_FOR_WEB_INPUT -> {
                    return;
                }
            }
            now = System.nanoTime();
        }
    }

    private void executeSwap(long now) {
        ShieldHelperConfig config = ShieldHelperConfig.get();
        LocalPlayer player = this.minecraft.player;
        int axeSlot = findItem(player, false);
        if (!canContinue(player, this.target, true, config) || !selectSlot(player, axeSlot)) {
            restoreOrStop(config, now);
            return;
        }

        transition(State.WAITING_TO_ATTACK, delayMillis(config, config.firstAttackDelayMillis), now);
    }

    private void executeFirstAttack(long now) {
        ShieldHelperConfig config = ShieldHelperConfig.get();
        LocalPlayer player = this.minecraft.player;
        int axeSlot = findItem(player, false);
        if (!canContinue(player, this.target, true, config) || !selectSlot(player, axeSlot)) {
            restoreOrStop(config, now);
            return;
        }

        attack(player, this.target);
        ShieldHelperRuntime.triggerCooldownTicks = Math.max(0, config.attackCooldownTicks);
        player.swing(InteractionHand.MAIN_HAND);
        if (config.stunning) {
            transition(State.WAITING_TO_STUN, stunDelayMillis(config), now);
        } else {
            restoreOrStop(config, now);
        }
    }

    private void executeStunAttack(long now) {
        ShieldHelperConfig config = ShieldHelperConfig.get();
        LocalPlayer player = this.minecraft.player;
        int secondarySlot = getStunSlot(player, config);
        if (!canContinue(player, this.target, false, config) || !selectSlot(player, secondarySlot)) {
            restoreOrStop(config, now);
            return;
        }

        attack(player, this.target);
        player.swing(InteractionHand.MAIN_HAND);
        this.restoreSlot = secondarySlot;
        if (config.stunWeb) {
            transition(State.WAITING_TO_WEB, delayMillis(config, config.stunWebDelayMillis), now);
        } else {
            restoreOrStop(config, now);
        }
    }

    private void executeStunWeb(long now) {
        ShieldHelperConfig config = ShieldHelperConfig.get();
        LocalPlayer player = this.minecraft.player;
        if (canContinueForWeb(player, this.target, config)) {
            int webSlot = findHotbarCobweb(player);
            WebPlacementPlanner.Plan plan = this.webPlacementPlanner.findBestPlacement(player, this.target);
            if (webSlot != Inventory.NOT_FOUND_INDEX && plan != null
                    && this.webPlacementPlanner.isPlanValid(player, this.target, plan)
                    && selectSlot(player, webSlot)) {
                this.webPlan = plan;
                transition(State.WAITING_FOR_WEB_INPUT, WEB_INPUT_TIMEOUT_MILLIS, now);
                boolean queued = VanillaWebInteraction.begin(
                        this.minecraft,
                        player,
                        this,
                        () -> prepareVanillaWeb(player, this.target, webSlot, plan, config),
                        () -> executeVanillaWeb(player, this.target, webSlot, plan, config),
                        this::abortSequence
                );
                if (queued) {
                    return;
                }
                this.webPlan = null;
            }
        }

        finishAfterWeb(config, now);
    }

    private boolean prepareVanillaWeb(LocalPlayer player, LivingEntity target, int webSlot,
                                      WebPlacementPlanner.Plan plan, ShieldHelperConfig config) {
        LocalPlayer currentPlayer = this.minecraft.player;
        if (this.state != State.WAITING_FOR_WEB_INPUT || this.webPlan != plan
                || currentPlayer != player || !canContinueForWeb(currentPlayer, target, config)
                || !isCobwebInSlot(currentPlayer, webSlot)
                || currentPlayer.getInventory().getSelectedSlot() != webSlot
                || !this.webPlacementPlanner.isPlanValid(currentPlayer, target, plan)) {
            return false;
        }

        RotationMath.Rotation rotation = plan.rotation();
        if (config.blatantMode) {
            SilentRotation.set(rotation.yaw(), rotation.pitch(), this);
        } else {
            SilentRotation.stop(this);
            currentPlayer.setYRot(rotation.yaw());
            currentPlayer.setXRot(rotation.pitch());
        }
        return true;
    }

    private void executeVanillaWeb(LocalPlayer player, LivingEntity target, int webSlot,
                                   WebPlacementPlanner.Plan plan, ShieldHelperConfig config) {
        try {
            LocalPlayer currentPlayer = this.minecraft.player;
            boolean rotationReady = currentPlayer != null && (config.blatantMode
                    ? SilentRotation.active()
                    : RotationMath.isLookingAt(
                            currentPlayer.getYRot(),
                            currentPlayer.getXRot(),
                            plan.rotation(),
                            VISIBLE_ROTATION_TOLERANCE_DEGREES
                    ));
            boolean swing = false;
            if (this.state == State.WAITING_FOR_WEB_INPUT && this.webPlan == plan
                    && currentPlayer == player && rotationReady
                    && currentPlayer.getLastSentInput() != null
                    && currentPlayer.getLastSentInput().shift()
                    && canContinueForWeb(currentPlayer, target, config)
                    && isCobwebInSlot(currentPlayer, webSlot)
                    && currentPlayer.getInventory().getSelectedSlot() == webSlot
                    && this.webPlacementPlanner.isPlanValid(currentPlayer, target, plan)) {
                SilentRotation.Snapshot rotationSnapshot = config.blatantMode
                        ? SilentRotation.apply(currentPlayer)
                        : null;
                try {
                    BlockHitResult actualHit = this.webPlacementPlanner.exactCameraHit(
                            currentPlayer,
                            target,
                            plan
                    );
                    if (actualHit != null) {
                        InteractionResult result = this.gameMode.useItemOn(
                                currentPlayer,
                                InteractionHand.MAIN_HAND,
                                actualHit
                        );
                        swing = result instanceof InteractionResult.Success success
                                && success.swingSource() == InteractionResult.SwingSource.CLIENT;
                    }
                } finally {
                    if (rotationSnapshot != null) {
                        rotationSnapshot.restore(currentPlayer);
                    }
                }
            }

            if (swing) {
                currentPlayer.swing(InteractionHand.MAIN_HAND);
            }
            this.webPlan = null;
            finishAfterWeb(config, System.nanoTime());
            advanceReady(System.nanoTime());
        } catch (RuntimeException exception) {
            abortSequence();
            ShieldHelperMod.LOGGER.warn("Shield Helper vanilla web interaction failed.", exception);
        }
    }

    private void finishAfterWeb(ShieldHelperConfig config, long now) {
        int targetSlot = config.switchBackAfterAttack ? this.originalSlot : this.restoreSlot;
        if (!Inventory.isHotbarSlot(targetSlot)) {
            finishSequence();
            return;
        }

        int restoreDelay = config.switchBackAfterAttack
                ? delayMillis(config, config.switchBackDelayMillis)
                : 0;
        this.restoreSlot = targetSlot;
        transition(State.WAITING_TO_RESTORE, restoreDelay, now);
    }

    private void restoreOrStop(ShieldHelperConfig config, long now) {
        if (!config.switchBackAfterAttack) {
            finishSequence();
            return;
        }

        this.restoreSlot = this.originalSlot;
        transition(
                State.WAITING_TO_RESTORE,
                delayMillis(config, config.switchBackDelayMillis),
                now
        );
    }

    private void executeRestore() {
        LocalPlayer player = this.minecraft.player;
        if (player != null && Inventory.isHotbarSlot(this.restoreSlot)) {
            selectSlot(player, this.restoreSlot);
        }
        finishSequence();
    }

    private void transition(State nextState, int delayMillis, long now) {
        this.state = nextState;
        this.readyAtNanos = deadline(now, delayMillis);
    }

    static long deadline(long now, int delayMillis) {
        return now + TimeUnit.MILLISECONDS.toNanos(Math.max(0, delayMillis));
    }

    private boolean canStart(Player player, Entity attackedEntity, ShieldHelperConfig config) {
        if (!hasBaseContext(this.minecraft.player, config)
                || (!config.blatantMode && ShieldHelperRuntime.triggerCooldownTicks > 0)
                || player != this.minecraft.player
                || !(player instanceof LocalPlayer localPlayer)
                || !(attackedEntity instanceof LivingEntity livingTarget)
                || !isBlocking(livingTarget)
                || !canAttackTarget(localPlayer, livingTarget, config)) {
            return false;
        }

        return config.blatantMode || !config.requireAttackCooldown
                || localPlayer.getAttackStrengthScale(0.0F) * 100.0F
                >= (float) config.minimumAttackStrengthPercent;
    }

    private boolean hasBaseContext(LocalPlayer player, ShieldHelperConfig config) {
        return config.enabled
                && ShieldHelperSafety.isActionAllowed(this.minecraft, config)
                && this.minecraft.screen == null
                && this.minecraft.player != null
                && this.minecraft.level != null
                && this.minecraft.gameMode == this.gameMode
                && player == this.minecraft.player;
    }

    private boolean canContinue(LocalPlayer player, LivingEntity livingTarget,
                                boolean requireShieldBlocking, ShieldHelperConfig config) {
        return hasBaseContext(player, config)
                && livingTarget != null
                && !livingTarget.isRemoved()
                && livingTarget.isAlive()
                && canAttackTarget(player, livingTarget, config)
                && (!requireShieldBlocking || isBlocking(livingTarget));
    }

    private boolean canContinueForWeb(LocalPlayer player, LivingEntity livingTarget,
                                      ShieldHelperConfig config) {
        return canContinue(player, livingTarget, false, config);
    }

    private boolean canAttackTarget(LocalPlayer player, Entity attackedEntity,
                                    ShieldHelperConfig config) {
        return player != null && attackedEntity != null
                && !attackedEntity.isRemoved()
                && attackedEntity.isAlive()
                && attackedEntity.level() == this.minecraft.level
                && this.minecraft.hitResult instanceof EntityHitResult entityHitResult
                && entityHitResult.getEntity() == attackedEntity
                && isWithinEntityReach(player, attackedEntity, config);
    }

    private boolean isWithinEntityReach(LocalPlayer player, Entity attackedEntity,
                                        ShieldHelperConfig config) {
        double maxDistance = Math.min(
                player.entityInteractionRange(),
                config.disableDistanceBlocks
        ) - 0.05D;
        return maxDistance > 0.0D
                && attackedEntity.getBoundingBox().distanceToSqr(player.getEyePosition())
                <= maxDistance * maxDistance;
    }

    private int getStunSlot(LocalPlayer player, ShieldHelperConfig config) {
        if (!config.stunning || player == null) {
            return Inventory.NOT_FOUND_INDEX;
        }

        if (!player.onGround()) {
            int maceSlot = findItem(player, true);
            if (Inventory.isHotbarSlot(maceSlot)) {
                return maceSlot;
            }
        }

        if (config.switchBackAfterAttack && isItemInSlot(player, this.originalSlot, this.originalItem)) {
            return this.originalSlot;
        }

        int axeSlot = findItem(player, false);
        return Inventory.isHotbarSlot(axeSlot) ? axeSlot : Inventory.NOT_FOUND_INDEX;
    }

    private int stunDelayMillis(ShieldHelperConfig config) {
        if (config.blatantMode) {
            return 0;
        }
        int minDelay = Math.min(config.stunningMinDelayMillis, config.stunningMaxDelayMillis);
        int maxDelay = Math.max(config.stunningMinDelayMillis, config.stunningMaxDelayMillis);
        return minDelay == maxDelay
                ? minDelay
                : ThreadLocalRandom.current().nextInt(minDelay, maxDelay + 1);
    }

    private static int delayMillis(ShieldHelperConfig config, int configuredDelayMillis) {
        return config.blatantMode ? 0 : Math.max(0, configuredDelayMillis);
    }

    private static boolean isBlocking(LivingEntity entity) {
        ItemStack blockingItem = entity.getItemBlockingWith();
        return blockingItem != null && blockingItem.is(Items.SHIELD);
    }

    private static int findItem(LocalPlayer player, boolean lookForMace) {
        if (player == null) {
            return Inventory.NOT_FOUND_INDEX;
        }

        for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (lookForMace) {
                if (stack.getItem() instanceof MaceItem) {
                    return slot;
                }
            } else if (stack.is(ItemTags.AXES)) {
                return slot;
            }
        }
        return Inventory.NOT_FOUND_INDEX;
    }

    private static boolean isItemInSlot(LocalPlayer player, int slot, Item expectedItem) {
        return player != null && expectedItem != null && Inventory.isHotbarSlot(slot)
                && player.getInventory().getItem(slot).getItem() == expectedItem;
    }

    private static int findHotbarCobweb(LocalPlayer player) {
        if (player == null) {
            return Inventory.NOT_FOUND_INDEX;
        }

        for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
            if (isCobwebInSlot(player, slot)) {
                return slot;
            }
        }
        return Inventory.NOT_FOUND_INDEX;
    }

    private static boolean isCobwebInSlot(LocalPlayer player, int slot) {
        return player != null && Inventory.isHotbarSlot(slot)
                && player.getInventory().getItem(slot).is(Items.COBWEB);
    }

    private boolean selectSlot(LocalPlayer player, int slot) {
        if (player == null || !Inventory.isHotbarSlot(slot)) {
            return false;
        }
        if (player.getInventory().getSelectedSlot() == slot) {
            return true;
        }

        try {
            player.getInventory().setSelectedSlot(slot);
            this.ensureHasSentCarriedItem.run();
            return player.getInventory().getSelectedSlot() == slot;
        } catch (RuntimeException exception) {
            ShieldHelperMod.LOGGER.warn("Shield Helper failed to switch hotbar slot.", exception);
            return false;
        }
    }

    private void attack(LocalPlayer player, Entity attackedEntity) {
        this.syntheticAttack = true;
        try {
            this.gameMode.attack(player, attackedEntity);
        } finally {
            this.syntheticAttack = false;
        }
    }

    private void abortSequence() {
        LocalPlayer currentPlayer = this.minecraft.player;
        if (this.state != State.IDLE && currentPlayer != null
                && currentPlayer == this.sequencePlayer
                && Inventory.isHotbarSlot(this.originalSlot)) {
            selectSlot(currentPlayer, this.originalSlot);
        }
        finishSequence();
    }

    private void finishSequence() {
        VanillaWebInteraction.stop(this);
        SilentRotation.stop(this);
        this.state = State.IDLE;
        this.readyAtNanos = 0L;
        this.sequencePlayer = null;
        this.target = null;
        this.originalSlot = Inventory.NOT_FOUND_INDEX;
        this.originalItem = null;
        this.restoreSlot = Inventory.NOT_FOUND_INDEX;
        this.webPlan = null;
    }

    enum State {
        IDLE,
        WAITING_TO_SWAP,
        WAITING_TO_ATTACK,
        WAITING_TO_STUN,
        WAITING_TO_WEB,
        WAITING_FOR_WEB_INPUT,
        WAITING_TO_RESTORE
    }
}
