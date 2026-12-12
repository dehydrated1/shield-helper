package com.example.shieldhelper.client;

import com.example.shieldhelper.ShieldHelperMod;
import com.example.shieldhelper.config.ShieldHelperConfig;
import com.example.shieldhelper.mixin.ClientInputAccessor;
import com.example.shieldhelper.mixin.BlockStatePredictionHandlerAccessor;
import com.example.shieldhelper.mixin.ClientLevelPredictionAccessor;
import com.example.shieldhelper.mixin.LocalPlayerPacketStateAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.multiplayer.prediction.BlockStatePredictionHandler;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundSwingPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.component.AttackRange;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.item.component.BlocksAttacks;
import net.minecraft.world.item.component.Weapon;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

public final class ShieldSequenceController {
    private static final int MAX_INLINE_TRANSITIONS = 8;
    private static final int RELEASE_SETTLE_MOVEMENT_TICKS = 1;
    private static final int WEB_USE_SETTLE_MOVEMENT_TICKS = 2;
    private static final int WEB_INPUT_TIMEOUT_MILLIS = 1_000;
    private static final int ATTACK_INPUT_TIMEOUT_MILLIS = 1_000;
    private static final int MINIMUM_SECOND_WEB_START_ATTEMPTS = 2;
    private static final double WEB_ROTATION_TOLERANCE_DEGREES = 0.75D;
    private static final float MAX_WEB_YAW_STEP_DEGREES = 30.0F;
    private static final float MAX_WEB_PITCH_STEP_DEGREES = 20.0F;
    private static final double MAX_PREDICTED_LOCAL_HORIZONTAL_MOVEMENT = 0.8D;
    private static final double MAX_PREDICTED_LOCAL_VERTICAL_MOVEMENT = 0.8D;
    private static final Set<String> MOVEMENT_AFFECTING_ATTRIBUTE_PATHS = Set.of(
            "explosion_knockback_resistance",
            "flying_speed",
            "gravity",
            "jump_strength",
            "knockback_resistance",
            "movement_efficiency",
            "movement_speed",
            "scale",
            "sneaking_speed",
            "step_height",
            "water_movement_efficiency"
    );
    private static final Set<String> KNOWN_NON_MOVEMENT_ATTRIBUTE_PATHS = Set.of(
            "armor",
            "armor_toughness",
            "attack_damage",
            "attack_knockback",
            "attack_speed",
            "block_break_speed",
            "block_interaction_range",
            "burning_time",
            "entity_interaction_range",
            "fall_damage_multiplier",
            "follow_range",
            "luck",
            "max_absorption",
            "max_health",
            "mining_efficiency",
            "oxygen_bonus",
            "safe_fall_distance",
            "spawn_reinforcements_chance",
            "submerged_mining_speed",
            "sweeping_damage_ratio",
            "tempt_range",
            "waypoint_receive_range",
            "waypoint_transmit_range"
    );
    private static final ThreadLocal<ServerboundMovePlayerPacket> VANILLA_MOVEMENT_PACKET =
            new ThreadLocal<>();

    private static ShieldSequenceController activeController;

    private final Minecraft minecraft;
    private final MultiPlayerGameMode gameMode;
    private final Runnable ensureHasSentCarriedItem;
    private final WebPlacementPlanner webPlacementPlanner;
    private final PostWebBlockPlanner postWebBlockPlanner;

    private State state = State.IDLE;
    private PendingShieldClick pendingShieldClick;
    private long readyAtNanos;
    private long movementTick;
    private long readyAfterMovementTick;
    private boolean syntheticAttack;
    private boolean suppressNextOuterAttackSwing;
    private boolean allowNextOuterAttackSwing;
    private boolean attackAwaitingMovementReset;
    private boolean firstAttackRunsInsideInterceptedClick;
    private int lastAutomaticSlot = Inventory.NOT_FOUND_INDEX;
    private long lastUseMovementTick = Long.MIN_VALUE;
    private long priorityStunDeadlineNanos;
    private boolean manualInputRestorePending;
    private AttackStage attackStage;
    private int attackSlot = Inventory.NOT_FOUND_INDEX;
    private RotationMath.Rotation attackSentRotation;
    private boolean attackRotationReady;
    private Vec3 previousPublishedEyePosition;
    private Vec3 lastPublishedEyePosition;
    private Input fastStunOriginalInput;
    private Vec2 fastStunOriginalMoveVector;
    private boolean sneakOnDisableRequested;
    private float lastKnownServerYaw;
    private float lastKnownServerPitch;
    private boolean serverRotationKnown;
    private double lastPublishedYawStep = Double.NaN;
    private LocalPlayer sequencePlayer;
    private LivingEntity target;
    private int originalSlot = Inventory.NOT_FOUND_INDEX;
    private Item originalItem;
    private AttackRange attackTickStartRange;
    private long firstAttackStartMovementTick;
    private int restoreSlot = Inventory.NOT_FOUND_INDEX;
    private int webSlot = Inventory.NOT_FOUND_INDEX;
    private WebPlacementPlanner.Plan webPlan;
    private RotationMath.Rotation webSentRotation;
    private WebPlacementPlanner.Plan lastSentWebPlan;
    private double lastSentWebYawStep = Double.NaN;
    private double preparedWebYawStep;
    private boolean webRotationReady;
    private boolean webReplanUsed;
    private boolean webUseAwaitingMovementReset;
    private boolean doubleWebRequested;
    private boolean smartDoubleWebRequested;
    private boolean postWebBlockRequested;
    private int minimumWebReserve;
    private int webAttempt;
    private int secondWebStartAttempts;
    private boolean firstWebInteractionSent;
    private int smartWebObservationMovements;
    private int smartWebConsecutiveObservations;
    private boolean latencyCompensationEnabled;
    private LatencyCompensation.Profile latencyProfile = LatencyCompensation.profile(0, 0, 0);
    private boolean webPacketSentThisAction;
    private boolean attackPacketSentThisAction;
    private boolean attackSwingSentThisAction;
    private long movementInvalidationGeneration;
    private boolean unexpectedMovementInvalidationPending;
    private boolean abortRestorePending;
    private int webPacketSequenceThisAction = -1;
    private int firstWebPredictionSequence = -1;
    private boolean firstWebPredictionAcknowledged;
    private boolean firstWebServerConfirmed;
    private boolean inAfterMovementPacketPhase;
    private BlockPos webTrackedTargetFeet;
    private BlockPos firstWebAttemptPos;
    private BlockPos recoveryExcludedWebPos;
    private BlockPos lastSuccessfulWebPos;
    private BlockPos postWebBlockAnchor;
    private long webNotBeforeNanos;
    private long webSlotReadyAfterMovementTick;

    public ShieldSequenceController(Minecraft minecraft, MultiPlayerGameMode gameMode,
                                    Runnable ensureHasSentCarriedItem) {
        this.minecraft = Objects.requireNonNull(minecraft, "minecraft");
        this.gameMode = Objects.requireNonNull(gameMode, "gameMode");
        this.ensureHasSentCarriedItem = Objects.requireNonNull(
                ensureHasSentCarriedItem,
                "ensureHasSentCarriedItem"
        );
        this.webPlacementPlanner = new WebPlacementPlanner(minecraft);
        this.postWebBlockPlanner = new PostWebBlockPlanner(minecraft, this.webPlacementPlanner);
    }

    public boolean handleAttack(Player player, Entity attackedEntity) {
        if (this.syntheticAttack) {
            return false;
        }
        if (ShieldHelperStunLiteBridge.isRequested()) {
            // Stun Lite owns automation, but physical clicks remain vanilla
            // while an earlier full-mod action finishes its safe cleanup.
            return false;
        }

        activate();
        ShieldHelperConfig config = ShieldHelperConfig.get();
        if (config.prioritizeManualHits && this.state != State.IDLE
                && !interruptForManualInput(this.minecraft.player, false)) {
            // A sent action still owns its movement. Drop this conflicting click
            // instead of replaying it later or sending a reordered slot/action.
            this.suppressNextOuterAttackSwing = true;
            this.allowNextOuterAttackSwing = false;
            return true;
        }
        if (this.state == State.WAITING_FOR_SHIELD
                && (this.pendingShieldClick == null
                || this.pendingShieldClick.player() != player
                || this.pendingShieldClick.target() != attackedEntity
                || !canContinuePendingShieldClick(System.nanoTime(), config))) {
            // A new clicked target replaces the old intent; repeated clicks on
            // the same target must not extend the original raise window. Expire
            // stale intent before suppression so it cannot swallow a fresh click.
            finishSequence();
        }
        if (this.state != State.IDLE) {
            // Minecraft.startAttack swings even when its nested gameMode.attack
            // invocation is cancelled. Do not let a second user click inject a
            // standalone animation into an active generated sequence.
            this.suppressNextOuterAttackSwing = true;
            this.allowNextOuterAttackSwing = false;
            return true;
        }

        if (!canStart(player, attackedEntity, config)) {
            return false;
        }

        LocalPlayer clientPlayer = this.minecraft.player;
        ItemStack mainHandStack = clientPlayer.getMainHandItem();
        if (hasMovementAffectingMainHandModifiers(mainHandStack)) {
            return false;
        }
        boolean holdingSword = mainHandStack.is(ItemTags.SWORDS);
        boolean holdingMace = mainHandStack.getItem() instanceof MaceItem;
        int axeSlot = findItem(clientPlayer, false);
        if ((!holdingSword && !holdingMace) || axeSlot == Inventory.NOT_FOUND_INDEX) {
            return false;
        }
        LivingEntity target = (LivingEntity) attackedEntity;
        boolean waitingForShield = !isBlocking(target);
        if (config.prioritizeManualHits && (waitingForShield
                || !ManualHitPriority.canDisableImmediately(
                clientPlayer.isUsingItem(),
                config.superBlatantMode,
                config.swapMaxDelayMillis, config.firstAttackMaxDelayMillis))) {
            // Keep this exact original vanilla click rather than waiting for a
            // shield raise, item-use release, or configured initial delay.
            return false;
        }
        ItemStack axeStack = clientPlayer.getInventory().getItem(axeSlot);
        if (!(waitingForShield
                ? canDisableRaisingShield(clientPlayer, target, axeStack)
                : canDisableTargetShield(clientPlayer, target, axeStack))) {
            return false;
        }
        if (!attackRayReachesTarget(
                clientPlayer,
                clientPlayer.getEyePosition(),
                target.getBoundingBox(),
                new RotationMath.Rotation(clientPlayer.getYRot(), clientPlayer.getXRot()),
                attackReach(clientPlayer, config)
        )) {
            // Vanilla's cached EntityHitResult can become stale between the render
            // pick and this click. Consume both that entity packet and startAttack's
            // unconditional outer swing when a block outline is now in front.
            this.allowNextOuterAttackSwing = false;
            this.suppressNextOuterAttackSwing = true;
            return true;
        }

        if (!usesSilentAim(config) && config.missPercentage > 0
                && ThreadLocalRandom.current().nextInt(100) < config.missPercentage) {
            ShieldHelperRuntime.triggerCooldownTicks = Math.max(2, config.attackCooldownTicks);
            return false;
        }

        try {
            if (waitingForShield) {
                this.pendingShieldClick = new PendingShieldClick(
                        clientPlayer, target, clientPlayer.getInventory().getSelectedSlot(),
                        mainHandStack.copy(), target.getUsedItemHand(), target.getUseItem().copy(),
                        new PendingShieldRaise(System.nanoTime(), this.movementTick,
                                target.getTicksUsingItem())
                );
                // No swap, crouch, rotation, or attack until the shield can block.
                this.serverRotationKnown = false;
                this.previousPublishedEyePosition = null;
                this.lastPublishedEyePosition = null;
                this.state = State.WAITING_FOR_SHIELD;
                this.allowNextOuterAttackSwing = false;
                this.suppressNextOuterAttackSwing = true;
                return true;
            }
            startSequence(
                    clientPlayer,
                    target,
                    clientPlayer.getInventory().getSelectedSlot(),
                    mainHandStack.getItem(),
                    config,
                    true
            );
            if (config.prioritizeManualHits && !this.attackAwaitingMovementReset
                    && !this.attackPacketSentThisAction
                    && interruptForManualInput(clientPlayer, true)) {
                // If validation failed after swapping, restore the original
                // weapon before letting this same vanilla click proceed.
                return false;
            }
            // Inline aggressive mode sends the real attack from inside the
            // intercepted click, so the outer vanilla swing belongs to it. Every
            // deferred path must suppress that trigger-only swing and send the
            // paired swing alongside the eventual attack instead.
            this.allowNextOuterAttackSwing = this.attackAwaitingMovementReset;
            this.suppressNextOuterAttackSwing = !this.allowNextOuterAttackSwing;
        } catch (RuntimeException exception) {
            sendMissingAttackSwing(clientPlayer, exception);
            abortSequence();
            this.allowNextOuterAttackSwing = false;
            this.suppressNextOuterAttackSwing = true;
            ShieldHelperMod.LOGGER.warn("Shield Helper sequence failed.", exception);
        }
        return true;
    }

    private boolean interruptForManualInput(LocalPlayer player, boolean rollbackUnsentAttack) {
        if (this.state == State.IDLE) {
            return true;
        }
        if (this.state == State.WAITING_FOR_SHIELD) {
            finishSequence();
            return true;
        }
        if (player == null || player != this.sequencePlayer || !hasLiveAbortRestoreContext(player)) {
            abortSequence();
            return this.state == State.IDLE;
        }
        // A user's own hotbar change takes precedence over our stored restore.
        boolean stillOwnsSlot = player.getInventory().getSelectedSlot() == this.lastAutomaticSlot;
        boolean safeBoundary = ManualHitPriority.atSafeBoundary(
                this.attackAwaitingMovementReset, this.inAfterMovementPacketPhase,
                this.lastUseMovementTick, this.movementTick);
        if (this.abortRestorePending || this.unexpectedMovementInvalidationPending) {
            if (!stillOwnsSlot) {
                this.restoreSlot = Inventory.NOT_FOUND_INDEX;
            }
            if (safeBoundary && transitionReady(false, System.nanoTime(), this.readyAtNanos,
                    this.movementTick, this.readyAfterMovementTick)) {
                executeRestore();
            }
            return this.state == State.IDLE;
        }

        int manualRestoreSlot = stillOwnsSlot
                && (rollbackUnsentAttack || ShieldHelperConfig.get().switchBackAfterAttack)
                && isItemInSlot(player, this.originalSlot, this.originalItem)
                ? this.originalSlot : Inventory.NOT_FOUND_INDEX;
        this.manualInputRestorePending = true;
        this.movementInvalidationGeneration++;
        VanillaWebInteraction.stop(this);
        clearAttackAim();
        this.webPlan = null;
        this.webRotationReady = false;
        this.doubleWebRequested = false;
        this.postWebBlockRequested = false;
        this.sneakOnDisableRequested = false;
        if (!safeBoundary) {
            this.abortRestorePending = true;
            this.restoreSlot = manualRestoreSlot;
            transitionAfterMovement(State.WAITING_TO_RESTORE, 0, System.nanoTime());
            return false;
        }
        // The sticky web flag also guards cancellation paths; the sent-use tick
        // proves whether an actual placement's movement has completed.
        this.webUseAwaitingMovementReset = false;
        if (Inventory.isHotbarSlot(manualRestoreSlot) && !selectSlot(player, manualRestoreSlot)) {
            abortSequence();
            return false;
        }
        finishSequence();
        return true;
    }

    private boolean interactionExpired(long now) {
        return InteractionDeadline.expired(this.state, now, this.readyAtNanos)
                || ShieldHelperConfig.get().prioritizeManualHits
                && isStunPending()
                && now >= this.priorityStunDeadlineNanos;
    }

    private boolean isStunPending() {
        return this.state == State.WAITING_TO_STUN
                || this.state == State.WAITING_FOR_ATTACK_INPUT && this.attackStage == AttackStage.STUN;
    }

    private void finishExpiredInteractionBeforePhysics(long now) {
        ShieldHelperConfig config = ShieldHelperConfig.get();
        if (!config.prioritizeManualHits || !isStunPending()
                || this.attackAwaitingMovementReset
                || !ManualHitPriority.canPreserveWebAfterMissedStun(now, this.priorityStunDeadlineNanos)) {
            abortSequence();
            return;
        }
        // Missing the 50ms extra-click window must not replay that hit later, or
        // suppress webbing altogether just because the next tick arrived late.
        // The first hit's movement is complete; begin ordinary web preparation.
        VanillaWebInteraction.stop(this);
        clearAttackAim();
        SilentRotation.stop(this);
        LocalPlayer player = this.minecraft.player;
        if (config.stunWeb && canContinueForWeb(player, this.target, config)) {
            this.restoreSlot = getStunSlot(player, config);
            this.webAttempt = 1;
            if (beginStunWeb(player, config, now)) {
                return;
            }
        }
        restoreOrStop(config, now);
    }

    public static boolean consumeSuppressedOuterAttackSwing(Minecraft client) {
        if (ShieldHelperStunLiteBridge.isRequested()) {
            // Never consume another mod's or the user's paired vanilla swing.
            return false;
        }
        ShieldSequenceController controller = activeController;
        if (controller == null || controller.minecraft != client
                || !shouldSuppressOuterAttackSwing(
                controller.state != State.IDLE,
                controller.allowNextOuterAttackSwing,
                controller.suppressNextOuterAttackSwing
        )) {
            if (controller != null && controller.minecraft == client
                    && controller.allowNextOuterAttackSwing) {
                controller.allowNextOuterAttackSwing = false;
            }
            return false;
        }
        controller.allowNextOuterAttackSwing = false;
        controller.suppressNextOuterAttackSwing = false;
        return true;
    }

    static boolean shouldSuppressOuterAttackSwing(boolean sequenceActive,
                                                  boolean allowNextSwing,
                                                  boolean suppressNextSwing) {
        return !allowNextSwing && (suppressNextSwing || sequenceActive);
    }

    public static void tickActive(Minecraft client) {
        ShieldSequenceController controller = activeController;
        if (controller == null) {
            return;
        }

        if (controller.minecraft != client || client.gameMode != controller.gameMode) {
            activeController = null;
            // This controller will not receive LocalPlayer's RETURN cleanup once
            // detached, so make abort cleanup immediate instead of deferring it.
            controller.abortSequence();
            return;
        }

        controller.tick();
    }

    public static void afterPlayerMovement(LocalPlayer player) {
        ShieldSequenceController controller = activeController;
        if (controller == null || controller.minecraft.player != player) {
            VanillaWebInteraction.afterMovementPacket(player);
            return;
        }

        controller.inAfterMovementPacketPhase = true;
        try {
            controller.captureServerRotation(player);
            controller.attackAwaitingMovementReset = false;
            if (ShieldHelperStunLiteBridge.isRequested()) {
                // Movement still releases cleanup gates, but cannot arm a new
                // stun, web, or barrier after the handoff request.
                return;
            }
            if (controller.state == State.WAITING_TO_STUN
                    && usesSilentAim(ShieldHelperConfig.get())) {
                controller.armFastStunRotation();
            }
            if (controller.state == State.WAITING_TO_BEGIN_WEB_AFTER_MOVEMENT) {
                controller.beginWebAfterStunMovement(player);
            }
            if (controller.state == State.WAITING_FOR_SECOND_WEB_AFTER_MOVEMENT) {
                controller.beginSecondWebAfterMovement(player);
            }
            if (controller.state == State.WAITING_TO_BEGIN_POST_WEB_BLOCK_AFTER_MOVEMENT) {
                controller.beginPostWebBlockAfterMovement(player);
            }
            VanillaWebInteraction.afterMovementPacket(player);
        } catch (RuntimeException exception) {
            controller.abortSequence();
            ShieldHelperMod.LOGGER.warn(
                    "Shield Helper failed during the post-movement phase.",
                    exception
            );
        } finally {
            controller.inAfterMovementPacketPhase = false;
        }
    }

    public static void prepareShieldDisableSneak(LocalPlayer player) {
        if (ShieldHelperStunLiteBridge.isRequested()) {
            return;
        }
        ShieldSequenceController controller = activeController;
        ShieldHelperConfig config = ShieldHelperConfig.get();
        if (controller == null || !controller.sneakOnDisableRequested
                || ShieldHelperConfig.SNEAK_DISABLE_OFF.equals(config.sneakOnDisableMode)
                || player == null
                || controller.sequencePlayer != player || player.input == null
                || player.connection == null || !player.connection.hasClientLoaded()
                || controller.abortRestorePending || controller.unexpectedMovementInvalidationPending
                || !ShieldDisableSneak.isAttackPhase(
                        controller.state, controller.attackAwaitingMovementReset)
                || !controller.canContinue(player, controller.target, config)) {
            return;
        }

        // This runs after the keyboard poll and before aim/movement correction.
        // Both correction paths preserve shift, and vanilla owns pose, slowdown,
        // and input publication. The next fresh poll releases only our override.
        player.input.keyPresses = ShieldDisableSneak.apply(player.input.keyPresses, true);
    }

    private boolean isShieldDisableSneakReady(LocalPlayer player,
                                              ShieldHelperConfig config) {
        return ShieldDisableSneak.isReady(
                this.sneakOnDisableRequested
                        && !ShieldHelperConfig.SNEAK_DISABLE_OFF.equals(config.sneakOnDisableMode),
                player != null && player.input != null ? player.input.keyPresses : null,
                player != null ? player.getLastSentInput() : null
        );
    }

    public static void prepareFastStunMovement(LocalPlayer player) {
        if (ShieldHelperStunLiteBridge.isRequested()) {
            return;
        }
        ShieldSequenceController controller = activeController;
        if (controller != null && controller.minecraft.player == player) {
            controller.prepareFastStunMovementInternal(player);
        }
    }

    public static void restoreFastStunMovement(LocalPlayer player) {
        ShieldSequenceController controller = activeController;
        if (controller != null && controller.minecraft.player == player) {
            controller.restoreFastStunMovementInternal(player);
        }
    }

    public static void beforePlayerTick(LocalPlayer player) {
        ShieldSequenceController controller = activeController;
        if (controller == null || controller.minecraft.player != player) {
            return;
        }
        try {
            if (ShieldHelperStunLiteBridge.isRequested()) {
                yieldForStunLite();
                return;
            }
            long now = System.nanoTime();
            if (shouldRunUnexpectedMovementRestore(
                    controller.unexpectedMovementInvalidationPending,
                    controller.state,
                    now,
                    controller.readyAtNanos,
                    controller.movementTick,
                    controller.readyAfterMovementTick
            )) {
                // Cleanup must not depend on the feature still being enabled or
                // on the combat target remaining valid. The unexpected movement
                // gate has already waited through its required tick boundaries;
                // restoring here is pre-physics and cannot become a post-flying
                // carried-item packet.
                if (controller.minecraft.gameMode == controller.gameMode) {
                    controller.executeRestore();
                } else {
                    controller.unexpectedMovementInvalidationPending = false;
                    controller.finishSequence();
                }
                return;
            }
            if (controller.abortRestorePending) {
                if (!controller.hasLiveAbortRestoreContext(player)) {
                    controller.abortRestorePending = false;
                    controller.finishSequence();
                } else if (transitionReady(
                        false,
                        now,
                        controller.readyAtNanos,
                        controller.movementTick,
                        controller.readyAfterMovementTick
                )) {
                    // An abort that happened after movement (or while an action
                    // still owned its next movement) must restore from a later
                    // pre-physics boundary, never from the abort callback itself.
                    controller.executeRestore();
                }
                return;
            }
            ShieldHelperConfig config = ShieldHelperConfig.get();
            if (controller.interactionExpired(now)) {
                controller.finishExpiredInteractionBeforePhysics(now);
                return;
            }
            if (controller.state == State.WAITING_FOR_SHIELD) {
                controller.advancePendingShieldClick(now, config);
                if (controller.state == State.WAITING_FOR_SHIELD
                        || controller.state == State.IDLE) {
                    return;
                }
                // Promotion owns no outer Minecraft.startAttack swing. Continue
                // through the ordinary pre-physics dispatch in this same tick.
                now = System.nanoTime();
            }
            if (controller.state == State.WAITING_TO_RELEASE_USE
                    && transitionReadyForUpcomingMovement(
                    false,
                    now,
                    controller.readyAtNanos,
                    controller.movementTick,
                    controller.readyAfterMovementTick
            )) {
                long releaseMovementTick = controller.movementTick;
                controller.executeReleaseUse(now);
                // executeReleaseUse creates a one-movement gate relative to the
                // completed counter. Because this dispatch is at HEAD, push that
                // gate past the movement that is about to clear the release.
                controller.readyAfterMovementTick = deferPastUpcomingMovement(
                        releaseMovementTick,
                        controller.readyAfterMovementTick
                );
            } else if (controller.state == State.WAITING_TO_SWAP
                    && transitionReadyForUpcomingMovement(
                    false,
                    now,
                    controller.readyAtNanos,
                    controller.movementTick,
                    controller.readyAfterMovementTick
            )) {
                // The required release-clearing movement is already complete at
                // this HEAD boundary. Swap now so regular aim can publish during
                // this tick instead of missing the input/preparation hook.
                controller.executeSwap(now);
                now = System.nanoTime();
                if (shouldRunFirstAttackBeforePhysics(
                        controller.state,
                        controller.firstAttackRunsInsideInterceptedClick
                ) && transitionReady(
                        false,
                        now,
                        controller.readyAtNanos,
                        controller.movementTick,
                        controller.readyAfterMovementTick
                )) {
                    controller.executeFirstAttack(now);
                }
            } else if (shouldRunFirstAttackBeforePhysics(
                    controller.state,
                    controller.firstAttackRunsInsideInterceptedClick
            ) && transitionReady(
                    false,
                    now,
                    controller.readyAtNanos,
                    controller.movementTick,
                    controller.readyAfterMovementTick
            )) {
                // Aggressive attacks run here so their slowdown belongs to this
                // movement. Regular attacks only stage their synchronized aim,
                // allowing that aim to publish in this same tick.
                controller.executeFirstAttack(now);
            } else if (controller.state == State.WAITING_TO_STUN
                    && transitionReadyForUpcomingMovement(
                    true,
                    now,
                    controller.readyAtNanos,
                    controller.movementTick,
                    controller.readyAfterMovementTick
            )) {
                controller.executeStunAttack(now);
                if (!controller.attackAwaitingMovementReset
                        && controller.state != State.WAITING_TO_STUN
                        && controller.state != State.WAITING_FOR_ATTACK_INPUT) {
                    // A failed/cancelled fast stun has no upcoming action that
                    // owns this aim. Clear it before aiStep so a stale silent yaw
                    // is never applied without matching movement correction.
                    SilentRotation.stop(controller);
                }
            } else if (controller.state == State.WAITING_FOR_ATTACK_INPUT
                    || isPlacementInputState(controller.state)) {
                // Every generated interaction runs before local physics. Entity
                // attacks then apply their 0.6 slowdown to the same movement Grim
                // receives, while block placement ray checks use the exact eye
                // position already published to the server on the prior tick.
                RotationMath.Rotation completedWebRotation =
                        isPlacementInputState(controller.state)
                                ? controller.webSentRotation
                                : null;
                RotationMath.Rotation completedAttackRotation =
                        controller.state == State.WAITING_FOR_ATTACK_INPUT
                                ? controller.attackSentRotation
                                : null;
                if (controller.state == State.WAITING_FOR_ATTACK_INPUT) {
                    controller.captureAttackTickStartRange(player);
                }
                VanillaWebInteraction.executeReadyActionBeforePhysics(player);
                if (controller.attackAwaitingMovementReset
                        && controller.state == State.WAITING_TO_STUN) {
                    // VanillaWebInteraction clears the completed aim owner. A
                    // staged first hit still needs to publish target aim during
                    // its slowdown movement so the next-tick stun can stay fast.
                    controller.primeFastStunRotation(player, ShieldHelperConfig.get());
                } else if (completedAttackRotation != null
                        && controller.attackAwaitingMovementReset
                        && usesSilentAim(config)) {
                    // A completed staged attack is queued against the following
                    // movement just like a placement. Hold its published look for
                    // the slowdown movement so a visible snap-back cannot become
                    // an AimModulo/queued-ray mismatch.
                    SilentRotation.set(
                            completedAttackRotation.yaw(),
                            completedAttackRotation.pitch(),
                            controller
                    );
                }
                if (completedWebRotation != null
                        && controller.webUseAwaitingMovementReset
                        && usesSilentAim(config)) {
                    // Grim queues the placement until this tick's movement. Keep
                    // the exact published placement look and corrected strafe for
                    // that movement; snapping back here makes the queued ray use
                    // the visible camera instead of the face we actually clicked.
                    SilentRotation.set(
                            completedWebRotation.yaw(),
                            completedWebRotation.pitch(),
                            controller
                    );
                }
            }
        } catch (RuntimeException exception) {
            controller.sendMissingAttackSwing(player, exception);
            controller.abortSequence();
            ShieldHelperMod.LOGGER.warn("Shield Helper pre-physics attack failed.", exception);
        }
    }

    public static void cancelActive() {
        ShieldSequenceController controller = activeController;
        activeController = null;
        if (controller != null) {
            controller.abortSequence();
        }
    }

    /** Called only from a pre-physics client-thread boundary by the owner bridge. */
    public static boolean yieldForStunLite() {
        ShieldSequenceController controller = activeController;
        if (controller == null) {
            return !SilentRotation.active() && !VanillaWebInteraction.hasPendingInteraction();
        }
        if (!controller.interruptForManualInput(controller.minecraft.player, true)) {
            return false;
        }
        // finishSequence deliberately leaves prepared movement ownership for
        // LocalPlayer.tick RETURN. Do not clear or restore it from this poll.
        return readyForStunLiteHandoff(
                controller.state,
                controller.abortRestorePending,
                controller.unexpectedMovementInvalidationPending,
                controller.attackAwaitingMovementReset,
                controller.webUseAwaitingMovementReset,
                controller.inAfterMovementPacketPhase,
                controller.fastStunOriginalInput != null
                        || controller.fastStunOriginalMoveVector != null,
                SilentRotation.active(),
                VanillaWebInteraction.hasPendingInteraction()
        );
    }

    static boolean readyForStunLiteHandoff(State state,
                                           boolean abortRestorePending,
                                           boolean unexpectedMovementRestorePending,
                                           boolean attackAwaitingMovement,
                                           boolean webAwaitingMovement,
                                           boolean afterMovement,
                                           boolean preparedInput,
                                           boolean silentRotation,
                                           boolean pendingInteraction) {
        return state == State.IDLE
                && !abortRestorePending && !unexpectedMovementRestorePending
                && !attackAwaitingMovement && !webAwaitingMovement && !afterMovement
                && !preparedInput && !silentRotation && !pendingInteraction;
    }

    public static boolean blocksManualUse(Minecraft client) {
        if (ShieldHelperStunLiteBridge.isRequested()) {
            return false;
        }
        ShieldSequenceController controller = activeController;
        if (controller != null && controller.minecraft == client
                && ShieldHelperConfig.get().prioritizeManualHits
                && controller.state != State.IDLE) {
            return !controller.interruptForManualInput(client.player, false);
        }
        return controller != null
                && controller.minecraft == client
                && controller.state != State.IDLE;
    }

    public static boolean blocksManualAttack(Minecraft client) {
        return blocksManualUse(client);
    }

    public static void beforeUseItemOnPrediction(LocalPlayer player,
                                                  InteractionHand hand,
                                                  BlockHitResult hitResult) {
        PredictedSupportTracker.captureBeforePrediction(player, hand, hitResult);
    }

    public static void onPredictedBlockStateRetained(
            LocalPlayer player,
            BlockStatePredictionHandler predictionHandler,
            int sequence,
            BlockPos position
    ) {
        PredictedSupportTracker.captureRetainedPosition(
                player,
                predictionHandler,
                sequence,
                position
        );
    }

    public static void onPredictionStarted(
            LocalPlayer player,
            BlockStatePredictionHandler predictionHandler,
            int sequence
    ) {
        PredictedSupportTracker.markPredictionStarted(
                player,
                predictionHandler,
                sequence
        );
    }

    public static void onOutboundPacket(Connection sourceConnection, Packet<?> packet) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (sourceConnection == null || player == null || player.connection == null
                || player.connection.getConnection() != sourceConnection) {
            return;
        }
        if (packet instanceof ServerboundMovePlayerPacket movementPacket) {
            boolean expectedVanillaMovement =
                    VANILLA_MOVEMENT_PACKET.get() == movementPacket;
            if (expectedVanillaMovement) {
                // One sendPosition call owns at most one flying packet. Consume
                // the identity immediately so even re-sending the same object is
                // classified as unexpected on its second Connection callback.
                VANILLA_MOVEMENT_PACKET.remove();
            }
            onOutboundMovement(movementPacket);
            ShieldSequenceController controller = activeController;
            if (controller != null && shouldInvalidateForUnexpectedMovement(
                    expectedVanillaMovement,
                    controller.sequencePlayer == player,
                    controller.state
            )) {
                controller.deferRestoreAfterUnexpectedMovement();
            }
        }
        if (packet instanceof ServerboundUseItemOnPacket useItemOnPacket) {
            onOutboundUseItemOn(
                    useItemOnPacket.getSequence(),
                    useItemOnPacket.getHand(),
                    useItemOnPacket.getHitResult()
            );
        }
        if (packet instanceof ServerboundAttackPacket) {
            onOutboundEntityAttack();
        }
        if (packet instanceof ServerboundSwingPacket swingPacket
                && swingPacket.getHand() == InteractionHand.MAIN_HAND) {
            onOutboundMainHandSwing();
        }
    }

    public static void onOutboundUseItemOn(int sequence, InteractionHand hand,
                                           BlockHitResult hitResult) {
        PredictedSupportTracker.onPlacement(
                Minecraft.getInstance().player,
                sequence,
                hitResult
        );
        PlacementRotationTracker.onBlockPlacement(Minecraft.getInstance().player);
        ShieldSequenceController controller = activeController;
        if (controller == null || !isPlacementInputState(controller.state)
                || controller.webPlan == null || !controller.webUseAwaitingMovementReset) {
            return;
        }
        if (!matchesActivePlacementPacket(hand, hitResult, controller.webPlan)) {
            controller.deferRestoreAfterUnexpectedMovement();
            return;
        }
        controller.webPacketSentThisAction = true;
        controller.lastUseMovementTick = controller.movementTick;
        controller.webPacketSequenceThisAction = sequence;
    }

    private static void onOutboundEntityAttack() {
        ShieldSequenceController controller = activeController;
        if (controller != null && controller.syntheticAttack) {
            controller.attackPacketSentThisAction = true;
        }
    }

    private static void onOutboundMainHandSwing() {
        ShieldSequenceController controller = activeController;
        if (controller != null && controller.attackPacketSentThisAction) {
            controller.attackSwingSentThisAction = true;
        }
    }

    public static void onOutboundMovement(ServerboundMovePlayerPacket packet) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || packet == null) {
            return;
        }
        LocalPlayerPacketStateAccessor packetState = (LocalPlayerPacketStateAccessor) player;
        PlacementRotationTracker.onMovement(
                player,
                packet,
                packetState.shieldhelper$getLastSentYaw(),
                packetState.shieldhelper$getLastSentPitch()
        );
    }

    public static void beginVanillaMovementSend(Packet<?> packet) {
        if (packet instanceof ServerboundMovePlayerPacket movementPacket) {
            VANILLA_MOVEMENT_PACKET.set(movementPacket);
        }
    }

    public static void endVanillaMovementSend(Packet<?> packet) {
        if (VANILLA_MOVEMENT_PACKET.get() == packet) {
            VANILLA_MOVEMENT_PACKET.remove();
        }
    }

    static boolean shouldInvalidateForUnexpectedMovement(boolean vanillaMovementSend,
                                                         boolean matchingSequencePlayer,
                                                         State state) {
        return !vanillaMovementSend && matchingSequencePlayer
                && state != null && state != State.IDLE;
    }

    static boolean shouldRunUnexpectedMovementRestore(boolean invalidationPending,
                                                       State state,
                                                       long now,
                                                       long readyAtNanos,
                                                       long movementTick,
                                                       long readyAfterMovementTick) {
        return invalidationPending && state == State.WAITING_TO_RESTORE
                && transitionReady(
                false,
                now,
                readyAtNanos,
                movementTick,
                readyAfterMovementTick
        );
    }

    static boolean shouldRefreshUnexpectedMovementGate(boolean invalidationPending,
                                                       boolean passenger) {
        return !invalidationPending || !passenger;
    }

    public static void onBlockChangedAck(int sequence) {
        PredictedSupportTracker.acknowledge(Minecraft.getInstance().player, sequence);
        ShieldSequenceController controller = activeController;
        if (controller == null || !controller.latencyCompensationEnabled
                || controller.webAttempt != 2
                || controller.state != State.WAITING_FOR_SECOND_WEB_AFTER_MOVEMENT
                || !acknowledgesPrediction(sequence, controller.firstWebPredictionSequence)) {
            return;
        }
        controller.firstWebPredictionAcknowledged = true;
        controller.firstWebServerConfirmed = controller.minecraft.level != null
                && controller.firstWebAttemptPos != null
                && controller.minecraft.level.getBlockState(controller.firstWebAttemptPos)
                .is(Blocks.COBWEB);
    }

    private void activate() {
        ShieldSequenceController previous = activeController;
        if (previous != null && previous != this) {
            // Detach first so the replaced controller cannot defer input/rotation
            // cleanup to a RETURN hook that will now belong to this controller.
            activeController = null;
            previous.abortSequence();
        }
        activeController = this;
    }

    private void tick() {
        this.movementTick++;
        if (this.state == State.IDLE) {
            return;
        }

        if (this.abortRestorePending) {
            // beforePlayerTick owns deferred abort cleanup. Do not re-enter the
            // ordinary target/config validation and continually re-arm its gate.
            if (!hasLiveAbortRestoreContext(this.minecraft.player)) {
                this.abortRestorePending = false;
                finishSequence();
            }
            return;
        }

        if (ShieldHelperStunLiteBridge.isRequested()) {
            // Pre-physics owner polling performs cleanup; this post-physics
            // dispatcher must not start actions or restore a slot here.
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
            if (interactionExpired(now)) {
                abortSequence();
                return;
            }
            if (this.state == State.WAITING_FOR_SHIELD) {
                if (!canContinuePendingShieldClick(now, config)) {
                    finishSequence();
                }
                // Only HEAD may promote this click, before input and physics.
                return;
            }
            if (this.state == State.WAITING_TO_BEGIN_WEB_AFTER_MOVEMENT) {
                // A pre-physics stun hit remains here until its movement/input
                // phase has carried the vanilla attack slowdown. The post-send
                // hook performs the web handoff later in this same client tick.
                if (!this.attackAwaitingMovementReset) {
                    abortSequence();
                }
                return;
            }
            if (this.state == State.WAITING_FOR_SECOND_WEB_AFTER_MOVEMENT) {
                if (now >= this.readyAtNanos
                        || !canContinueForWeb(player, this.target, config)) {
                    abortSequence();
                }
                // The first use has already been ordered before movement. Smart
                // mode may keep this passive state for one newer target sample.
                return;
            }
            if (this.state == State.WAITING_TO_BEGIN_POST_WEB_BLOCK_AFTER_MOVEMENT) {
                if (now >= this.readyAtNanos
                        || !canContinueForWeb(player, this.target, config)) {
                    abortSequence();
                }
                return;
            }
            if (this.state == State.WAITING_FOR_ATTACK_INPUT) {
                if (now >= this.readyAtNanos
                        || !canContinue(player, this.target, config)) {
                    abortSequence();
                }
                return;
            }
            if (isPlacementInputState(this.state)) {
                if (now >= this.readyAtNanos) {
                    abortSequence();
                    return;
                }
                if (!canContinueForWeb(player, this.target, config)) {
                    abortSequence();
                    return;
                }
                if (this.movementTick >= this.webSlotReadyAfterMovementTick
                        && player.getInventory().getSelectedSlot() != this.webSlot) {
                    boolean validItem = this.state == State.WAITING_FOR_WEB_INPUT
                            ? isCobwebInSlot(player, this.webSlot)
                            : isPostWebBlockInSlot(player, this.webSlot, this.webPlan);
                    if (!validItem || !selectSlot(player, this.webSlot)) {
                        if (this.state == State.WAITING_FOR_WEB_INPUT) {
                            finishWebWithoutPlacement(config, now);
                        } else {
                            VanillaWebInteraction.stop(this);
                            this.webPlan = null;
                            finishAfterPostWebBlock(config, now, 1);
                        }
                        return;
                    }
                    // Invalidate readiness so use cannot occur until the next
                    // client tick boundary has published the selected slot.
                    VanillaWebInteraction.invalidateReady(this);
                }
                return;
            }

            if (waitsForAttackMovementBeforeRestore(
                    this.state,
                    this.attackAwaitingMovementReset
            )) {
                // A HEAD-phase attack must be followed by its movement/tick-end
                // before any restore slot packet. tickActive runs after physics
                // but before sendPosition, so movementTick alone is insufficient.
                return;
            }

            if (this.state != State.WAITING_TO_RESTORE) {
                if (!canContinue(player, this.target, config)) {
                    abortSequence();
                    return;
                }
            }

            advanceReady(now);
        } catch (RuntimeException exception) {
            sendMissingAttackSwing(this.minecraft.player, exception);
            abortSequence();
            ShieldHelperMod.LOGGER.warn("Shield Helper tick sequence failed.", exception);
        }
    }

    private boolean canContinuePendingShieldClick(long now, ShieldHelperConfig config) {
        PendingShieldClick click = this.pendingShieldClick;
        if (click == null || click.player() != this.minecraft.player
                || !canStart(click.player(), click.target(), config)
                || click.player().getInventory().getSelectedSlot() != click.originalSlot()
                || !ItemStack.isSameItemSameComponents(
                click.originalStack(), click.player().getMainHandItem())
                || hasMovementAffectingMainHandModifiers(click.player().getMainHandItem())
                || !isUsingShield(click.target())
                || click.target().getUsedItemHand() != click.shieldHand()
                || !ItemStack.isSameItemSameComponents(click.shieldStack(), click.target().getUseItem())
                || !click.timing().canContinue(now, this.movementTick,
                click.target().getTicksUsingItem())) {
            return false;
        }
        int axeSlot = findItem(click.player(), false);
        if (!Inventory.isHotbarSlot(axeSlot)
                || !canDisableRaisingShield(click.player(), click.target(),
                click.player().getInventory().getItem(axeSlot))) {
            return false;
        }
        RotationMath.Rotation rotation = usesSilentAim(config)
                ? RotationMath.toTarget(click.player().getEyePosition(),
                click.target().getBoundingBox().getCenter())
                : new RotationMath.Rotation(click.player().getYRot(), click.player().getXRot());
        return attackRayReachesTarget(click.player(), click.player().getEyePosition(),
                click.target().getBoundingBox(), rotation, attackReach(click.player(), config));
    }

    private void advancePendingShieldClick(long now, ShieldHelperConfig config) {
        if (!canContinuePendingShieldClick(now, config)) {
            finishSequence();
            return;
        }
        PendingShieldClick click = this.pendingShieldClick;
        if (!isBlocking(click.target())) {
            return;
        }
        if (!canDisableTargetShieldInSlot(click.player(), click.target(),
                findItem(click.player(), false))) {
            finishSequence();
            return;
        }
        this.pendingShieldClick = null;
        startSequence(click.player(), click.target(), click.originalSlot(),
                click.originalStack().getItem(), config, false);
    }

    private void startSequence(LocalPlayer player, LivingEntity target, int originalSlot,
                               Item originalItem, ShieldHelperConfig config,
                               boolean interceptedClick) {
        this.sequencePlayer = player;
        this.target = target;
        // Decide once for the accepted disable, before any inline first hit.
        // Holding this through both attacks avoids a threshold crossing adding
        // a new sneak handshake or changing eye height between the two clicks.
        this.sneakOnDisableRequested = ShieldDisableSneak.shouldSneak(
                config.sneakOnDisableMode,
                player.onGround() && !player.isInWater() && !player.isInLava()
                        && !player.isSwimming() && !player.isFallFlying()
                        && !player.getAbilities().flying,
                ShieldDisableSneak.horizontalDistanceToHitbox(
                        player.position(), target.getBoundingBox())
        );
        if (config.prioritizeManualHits && !isShieldDisableSneakReady(player, config)) {
            // Optional crouch preparation must not capture the original hit.
            this.sneakOnDisableRequested = false;
        }
        this.lastAutomaticSlot = Inventory.NOT_FOUND_INDEX;
        this.lastUseMovementTick = Long.MIN_VALUE;
        this.priorityStunDeadlineNanos = 0L;
        this.originalSlot = originalSlot;
        this.originalItem = originalItem;
        captureAttackTickStartRange(player);
        this.firstAttackStartMovementTick = this.movementTick;
        this.restoreSlot = Inventory.NOT_FOUND_INDEX;
        this.webSlot = Inventory.NOT_FOUND_INDEX;
        this.webPlan = null;
        this.webSentRotation = null;
        // Geometry is scoped to Web 1 -> Web 2. Cross-sequence/manual placement
        // yaw history lives in PlacementRotationTracker because Grim retains it
        // independently of this combat sequence.
        this.lastSentWebPlan = null;
        this.lastSentWebYawStep = Double.NaN;
        this.preparedWebYawStep = 0.0D;
        this.webRotationReady = false;
        this.webReplanUsed = false;
        this.webUseAwaitingMovementReset = false;
        this.attackStage = null;
        this.attackSlot = Inventory.NOT_FOUND_INDEX;
        this.attackSentRotation = null;
        this.attackRotationReady = false;
        this.fastStunOriginalInput = null;
        this.fastStunOriginalMoveVector = null;
        // The controller is dormant between sequences, so its cached rotation
        // can be older than vanilla's most recently published look. Every handled
        // click already resolved this target from the current camera; seed the new
        // sequence from that target-valid look and publish it on the next movement.
        if (interceptedClick) {
            this.previousPublishedEyePosition = null;
            this.lastKnownServerYaw = player.getYRot();
            this.lastKnownServerPitch = player.getXRot();
            this.lastPublishedEyePosition = player.getEyePosition();
            this.serverRotationKnown = true;
        }
        // Buffered clicks instead keep the actual movement snapshots collected
        // while waiting; today's camera is not proof of a published server look.
        this.doubleWebRequested = config.stunWeb && config.isDoubleStunWebEnabled();
        this.smartDoubleWebRequested = this.doubleWebRequested && config.isSmartDoubleWeb();
        this.postWebBlockRequested = this.doubleWebRequested && config.isPostWebBlockEnabled();
        this.minimumWebReserve = config.minimumWebReserve;
        this.webAttempt = 0;
        this.secondWebStartAttempts = 0;
        this.firstWebInteractionSent = false;
        this.smartWebObservationMovements = 0;
        this.smartWebConsecutiveObservations = 0;
        this.latencyCompensationEnabled = config.isPingCompensationEnabled();
        if (this.latencyCompensationEnabled) {
            LatencyCompensation.Snapshot latency = LatencyCompensation.snapshot(this.minecraft);
            int measuredPing = latency.available() ? latency.pingMillis() : 0;
            int compensatedPing = config.compensationPingMillis(measuredPing);
            int compensatedJitter = !config.isManualPingCompensation() && latency.available()
                    ? latency.jitterMillis()
                    : 0;
            this.latencyProfile = LatencyCompensation.profile(
                    compensatedPing,
                    compensatedJitter,
                    config.predictionLeadCapTicks
            );
        } else {
            this.latencyProfile = LatencyCompensation.profile(0, 0, 0);
        }
        this.webPacketSentThisAction = false;
        this.webPacketSequenceThisAction = -1;
        this.attackPacketSentThisAction = false;
        this.attackSwingSentThisAction = false;
        this.unexpectedMovementInvalidationPending = false;
        this.firstWebPredictionSequence = -1;
        this.firstWebPredictionAcknowledged = false;
        this.firstWebServerConfirmed = false;
        this.attackAwaitingMovementReset = false;
        this.firstAttackRunsInsideInterceptedClick = false;
        this.webTrackedTargetFeet = null;
        this.firstWebAttemptPos = null;
        this.recoveryExcludedWebPos = null;
        this.lastSuccessfulWebPos = null;
        this.postWebBlockAnchor = null;
        this.webNotBeforeNanos = 0L;
        this.webSlotReadyAfterMovementTick = 0L;
        long now = System.nanoTime();
        if (player.isUsingItem()) {
            // Release at the next pre-physics boundary, then let its unslowed
            // movement/tick-end close before changing slots.
            transitionAfterMovement(State.WAITING_TO_RELEASE_USE, 0, now);
        } else {
            transition(
                    State.WAITING_TO_SWAP,
                    delayRange(config, config.swapMinDelayMillis, config.swapMaxDelayMillis),
                    now
            );
            if (interceptedClick
                    && (config.prioritizeManualHits
                    || usesImmediateFirstAttack(config.blatantMode, config.superBlatantMode))) {
                // The intercepted click runs before the player's movement send in the
                // normal client loop. Let zero-delay aggressive modes dispatch the
                // first hit here instead of losing it to a later strict aim check.
                long inlineMovementTick = this.movementTick;
                this.firstAttackRunsInsideInterceptedClick = true;
                try {
                    advanceReady(now);
                } finally {
                    this.firstAttackRunsInsideInterceptedClick = false;
                }
                this.readyAfterMovementTick = deferPastUpcomingMovement(
                        inlineMovementTick,
                        this.readyAfterMovementTick
                );
            }
        }
    }

    private void advanceReady(long now) {
        int transitions = 0;
        while (this.state != State.IDLE && this.state != State.WAITING_FOR_ATTACK_INPUT
                && this.state != State.WAITING_FOR_SHIELD
                && this.state != State.WAITING_TO_RELEASE_USE
                && this.state != State.WAITING_TO_STUN
                && !isPlacementInputState(this.state)
                && this.state != State.WAITING_FOR_SECOND_WEB_AFTER_MOVEMENT
                && this.state != State.WAITING_TO_BEGIN_POST_WEB_BLOCK_AFTER_MOVEMENT
                && !shouldRunImmediateFirstAttackBeforePhysics(
                        this.state,
                        usesImmediateFirstAttack(
                                ShieldHelperConfig.get().blatantMode,
                                ShieldHelperConfig.get().superBlatantMode
                        ),
                        this.firstAttackRunsInsideInterceptedClick
                )
                && transitionIsReady(now)) {
            if (++transitions > MAX_INLINE_TRANSITIONS) {
                abortSequence();
                ShieldHelperMod.LOGGER.warn("Shield Helper stopped a non-terminating sequence transition.");
                return;
            }

            switch (this.state) {
                case WAITING_TO_SWAP -> executeSwap(now);
                case WAITING_TO_ATTACK -> executeFirstAttack(now);
                case WAITING_TO_STUN -> executeStunAttack(now);
                case WAITING_TO_RESTORE -> executeRestore();
                // WAITING_TO_RELEASE_USE is dispatched pre-physics from
                // beforePlayerTick and is excluded by the loop guard above.
                case IDLE, WAITING_FOR_SHIELD, WAITING_TO_RELEASE_USE, WAITING_FOR_ATTACK_INPUT,
                      WAITING_FOR_WEB_INPUT,
                      WAITING_TO_BEGIN_WEB_AFTER_MOVEMENT,
                      WAITING_FOR_SECOND_WEB_AFTER_MOVEMENT,
                      WAITING_TO_BEGIN_POST_WEB_BLOCK_AFTER_MOVEMENT,
                      WAITING_FOR_POST_WEB_BLOCK_INPUT -> {
                    return;
                }
            }
            now = System.nanoTime();
        }
    }

    private void executeReleaseUse(long now) {
        ShieldHelperConfig config = ShieldHelperConfig.get();
        LocalPlayer player = this.minecraft.player;
        int axeSlot = findItem(player, false);
        if (!canContinue(player, this.target, config)
                || !canDisableTargetShieldInSlot(player, this.target, axeSlot)) {
            abortSequence();
            return;
        }

        RotationMath.Rotation releaseRotation = usesSilentAim(config)
                ? RotationMath.toTarget(
                player.getEyePosition(),
                this.target.getBoundingBox().getCenter()
        )
                : new RotationMath.Rotation(player.getYRot(), player.getXRot());
        if (!attackRayReachesTarget(
                player,
                player.getEyePosition(),
                this.target.getBoundingBox(),
                releaseRotation,
                attackReach(player, config)
        )) {
            abortSequence();
            return;
        }

        // Minecraft can clear its local use flag before this deferred step while
        // the server still considers the shield/item active. Revalidate first so
        // a target that moved behind its shield, stopped blocking, or became
        // otherwise invalid cannot make us emit an orphaned release packet.
        long generation = this.movementInvalidationGeneration;
        this.gameMode.releaseUsingItem(player);
        if (!actionContinuationAllowed(generation)) {
            return;
        }
        // The modern client tick-end packet closes this release tick even while
        // stationary; do not manufacture a zero-distance position.

        transitionAfterMovementTicks(
                State.WAITING_TO_SWAP,
                delayRange(
                        config,
                        config.swapMinDelayMillis,
                        config.swapMaxDelayMillis
                ),
                now,
                RELEASE_SETTLE_MOVEMENT_TICKS
        );
    }

    private void executeSwap(long now) {
        ShieldHelperConfig config = ShieldHelperConfig.get();
        LocalPlayer player = this.minecraft.player;
        int axeSlot = findItem(player, false);
        if (!canContinue(player, this.target, config)
                || !canDisableTargetShieldInSlot(player, this.target, axeSlot)
                || !selectSlot(player, axeSlot)
                || !canContinue(player, this.target, config)
                || !canDisableTargetShieldNow(player, this.target, axeSlot)) {
            restoreOrStop(config, now);
            return;
        }

        transition(
                State.WAITING_TO_ATTACK,
                delayRange(
                        config,
                        config.firstAttackMinDelayMillis,
                        config.firstAttackMaxDelayMillis
                ),
                now
        );
    }

    private void executeFirstAttack(long now) {
        ShieldHelperConfig config = ShieldHelperConfig.get();
        LocalPlayer player = this.minecraft.player;
        if (refreshesFirstAttackTickStartRange(
                this.firstAttackStartMovementTick,
                this.movementTick
        )) {
            captureAttackTickStartRange(player);
        }
        int axeSlot = findItem(player, false);
        if (!canContinue(player, this.target, config)
                || !canDisableTargetShieldInSlot(player, this.target, axeSlot)
                || !selectSlot(player, axeSlot)
                || !canContinue(player, this.target, config)
                || !canDisableTargetShieldNow(player, this.target, axeSlot)) {
            restoreOrStop(config, now);
            return;
        }

        if (this.firstAttackRunsInsideInterceptedClick
                || usesImmediateFirstAttack(config.blatantMode, config.superBlatantMode)) {
            // The intercepted vanilla call already resolved an entity under the
            // crosshair. Aggressive modes prioritize making that axe hit happen now;
            // staging it through another aim handshake can swallow the click when
            // either player moves before the later synchronization tick.
            boolean interceptedInline = this.firstAttackRunsInsideInterceptedClick;
            RotationMath.Rotation publishedRotation = this.serverRotationKnown
                    ? new RotationMath.Rotation(
                    this.lastKnownServerYaw,
                    this.lastKnownServerPitch
            )
                    : null;
            boolean publishedRayReady = publishedRotation != null
                    && this.lastPublishedEyePosition != null
                    && attackRayReachesTarget(
                    player,
                    this.lastPublishedEyePosition,
                    this.target.getBoundingBox(),
                    publishedRotation,
                    attackReach(player, config)
            );
            if (!isShieldDisableSneakReady(player, config)
                    || !canSendImmediateFirstAttack(interceptedInline, publishedRayReady)) {
                // Auto-sneak needs one ordinary input publication before hitting.
                // Stage the aim during that same tick; entering the pending state
                // also prevents advanceReady from retrying this step inline.
                // Once the original click has been deferred, range alone is not
                // enough: Grim evaluates the entity id against the published ray.
                // Stage a normal sensitivity-quantized aim rather than blind-hit.
                if (!beginAimedAttack(player, config, AttackStage.FIRST, axeSlot, now)) {
                    restoreOrStop(config, now);
                }
                return;
            }

            boolean holdPublishedRotation = holdsPublishedRotationForImmediateFirst(
                    usesSilentAim(config),
                    interceptedInline
            );
            if (holdPublishedRotation) {
                // This attack will be checked against the following movement.
                // A delayed aggressive hit no longer belongs to the original
                // click's live camera, so keep the exact ray validated above.
                SilentRotation.set(
                        publishedRotation.yaw(),
                        publishedRotation.pitch(),
                        this
                );
            }
            Vec3 immediateEyePosition = interceptedInline
                    ? player.getEyePosition()
                    : this.lastPublishedEyePosition;
            RotationMath.Rotation immediateRotation = interceptedInline
                    ? new RotationMath.Rotation(player.getYRot(), player.getXRot())
                    : publishedRotation;
            if (!attackRayReachesTarget(
                    player,
                    immediateEyePosition,
                    this.target.getBoundingBox(),
                    immediateRotation,
                    attackReach(player, config)
            )) {
                restoreOrStop(config, now);
                return;
            }
            if (!attack(player, this.target)) {
                return;
            }
            if (shouldSendImmediateFirstSwing(this.firstAttackRunsInsideInterceptedClick)) {
                // A released-use path can defer this branch beyond the original
                // Minecraft.startAttack call, so it must provide its own swing.
                if (!sendAttackSwing(player)) {
                    return;
                }
            }
            // Inline, Minecraft.startAttack supplies the normal swing after the
            // intercepted gameMode.attack returns; duplicating it would send two.
            finishAttackStage(AttackStage.FIRST, axeSlot, config, now);
            if (holdPublishedRotation) {
                // finishAttackStage can transition directly to restore when stun
                // is disabled. The queued first hit still owns this rotation until
                // its movement boundary in either state.
                SilentRotation.set(
                        publishedRotation.yaw(),
                        publishedRotation.pitch(),
                        this
                );
            } else {
                primeFastStunRotation(player, config);
            }
            return;
        }

        if (!beginAimedAttack(player, config, AttackStage.FIRST, axeSlot, now)) {
            restoreOrStop(config, now);
        }
    }

    private void executeStunAttack(long now) {
        if (interactionExpired(now)) {
            abortSequence();
            return;
        }
        ShieldHelperConfig config = ShieldHelperConfig.get();
        LocalPlayer player = this.minecraft.player;
        captureAttackTickStartRange(player);
        int secondarySlot = getStunSlot(player, config);
        RotationMath.Rotation publishedRotation = new RotationMath.Rotation(
                this.lastKnownServerYaw,
                this.lastKnownServerPitch
        );
        if (!canContinue(player, this.target, config) || !selectSlot(player, secondarySlot)
                || !canContinue(player, this.target, config)) {
            restoreOrStop(config, now);
            return;
        }

        RotationMath.Rotation visibleRotation = new RotationMath.Rotation(
                player.getYRot(),
                player.getXRot()
        );
        double reach = attackReach(player, config);
        boolean silentAim = usesSilentAim(config);

        boolean fastRotationReady = isShieldDisableSneakReady(player, config)
                && this.serverRotationKnown
                && this.lastPublishedEyePosition != null
                && attackRayReachesTarget(
                player,
                this.lastPublishedEyePosition,
                this.target.getBoundingBox(),
                publishedRotation,
                reach
        )
                && currentVisibleAttackRayIsSafe(
                silentAim,
                this.lastPublishedEyePosition,
                this.target.getBoundingBox(),
                visibleRotation,
                reach
        )
                && (silentAim || attackRayReachesTarget(
                player,
                this.lastPublishedEyePosition,
                this.target.getBoundingBox(),
                visibleRotation,
                reach
        ));
        if (!fastRotationReady) {
            // A moving target can leave the one-tick fast ray. Preserve the web
            // sequence by falling back to the normal published-aim handshake
            // instead of silently restoring without ever sending the stun hit.
            if (!beginAimedAttack(player, config, AttackStage.STUN, secondarySlot, now)) {
                restoreOrStop(config, now);
            }
            return;
        }

        // The first hit already published a target-valid rotation. Reuse it on
        // the next client tick instead of starting another three-tick aiming
        // handshake, keeping the extra stun click within one 50 ms tick.
        if (!attack(player, this.target) || !sendAttackSwing(player)) {
            return;
        }
        finishAttackStage(AttackStage.STUN, secondarySlot, config, now);
    }

    private boolean beginAimedAttack(LocalPlayer player, ShieldHelperConfig config,
                                     AttackStage stage, int selectedSlot, long now) {
        if (config.prioritizeManualHits && stage == AttackStage.FIRST) {
            return false;
        }
        if (!canContinue(player, this.target, config)
                || !Inventory.isHotbarSlot(selectedSlot)
                || player.getInventory().getSelectedSlot() != selectedSlot
                || !canRunAttackStage(player, this.target, stage, selectedSlot)) {
            return false;
        }

        this.attackStage = stage;
        this.attackSlot = selectedSlot;
        this.attackSentRotation = null;
        this.attackRotationReady = false;
        transition(State.WAITING_FOR_ATTACK_INPUT, ATTACK_INPUT_TIMEOUT_MILLIS, now);
        if (config.prioritizeManualHits && stage == AttackStage.STUN) {
            this.readyAtNanos = Math.min(this.readyAtNanos, this.priorityStunDeadlineNanos);
        }
        boolean queued = VanillaWebInteraction.begin(
                this.minecraft,
                player,
                this,
                () -> prepareAimedAttack(player, this.target, config),
                () -> isAimedAttackSynchronized(player, this.target, config),
                () -> isAimedAttackSynchronized(player, this.target, config),
                () -> executeAimedAttack(player, this.target, config),
                this::handleAttackCancellation
        );
        if (!queued) {
            clearAttackAim();
        }
        return queued;
    }

    private boolean prepareAimedAttack(LocalPlayer player, LivingEntity target,
                                       ShieldHelperConfig config) {
        if (interactionExpired(System.nanoTime())
                || this.state != State.WAITING_FOR_ATTACK_INPUT
                || this.attackStage == null
                || !canContinue(player, target, config)
                || player != this.minecraft.player
                || player.getInventory().getSelectedSlot() != this.attackSlot
                || !canRunAttackStage(player, target, this.attackStage, this.attackSlot)) {
            return false;
        }

        double reach = attackReach(player, config);
        if (VanillaWebInteraction.actionReady(this) && this.attackSentRotation != null) {
            if (rotationIntersectsTarget(
                    player.getEyePosition(),
                    target.getBoundingBox(),
                    this.attackSentRotation,
                    reach
            )) {
                if (!attackRayReachesTarget(
                        player,
                        this.lastPublishedEyePosition,
                        target.getBoundingBox(),
                        this.attackSentRotation,
                        reach
                )) {
                    return false;
                }
                if (usesSilentAim(config)) {
                    SilentRotation.set(
                            this.attackSentRotation.yaw(),
                            this.attackSentRotation.pitch(),
                            this
                    );
                }
                this.attackRotationReady = true;
                return true;
            }
            VanillaWebInteraction.invalidateReady(this);
        }

        RotationMath.Rotation desired = RotationMath.toTarget(
                player.getEyePosition(),
                target.getBoundingBox().getCenter()
        );
        if (desired == null) {
            return false;
        }

        boolean silentAim = usesSilentAim(config);
        RotationMath.Rotation nextRotation;
        if (silentAim) {
            nextRotation = RotationMath.stepToward(
                    this.lastKnownServerYaw,
                    this.lastKnownServerPitch,
                    desired,
                    this.minecraft.options.sensitivity().get(),
                    config.superBlatantMode ? 180.0F : MAX_WEB_YAW_STEP_DEGREES,
                    config.superBlatantMode ? 180.0F : MAX_WEB_PITCH_STEP_DEGREES
            );
            if (nextRotation == null) {
                return false;
            }
            SilentRotation.set(nextRotation.yaw(), nextRotation.pitch(), this);
        } else {
            // A previous fast-stun owner must never leak into Regular mode's
            // fallback movement. Its visible look and raw input are the look the
            // server must receive before this staged attack.
            SilentRotation.stop(this);
            nextRotation = new RotationMath.Rotation(player.getYRot(), player.getXRot());
        }

        this.attackSentRotation = nextRotation;
        this.attackRotationReady = rotationIntersectsTarget(
                player.getEyePosition(),
                target.getBoundingBox(),
                nextRotation,
                reach
        );
        if (this.attackRotationReady && !attackRayReachesTarget(
                player,
                player.getEyePosition(),
                target.getBoundingBox(),
                nextRotation,
                reach
        )) {
            return false;
        }
        // Legit mode never moves the user's camera. If their own ray has left
        // the target, stop instead of sending an entity-id-only attack.
        return silentAim || this.attackRotationReady;
    }

    private boolean isAimedAttackSynchronized(LocalPlayer player, LivingEntity target,
                                              ShieldHelperConfig config) {
        if (interactionExpired(System.nanoTime())
                || this.state != State.WAITING_FOR_ATTACK_INPUT
                || this.attackStage == null || !this.attackRotationReady
                || this.attackSentRotation == null
                || this.lastPublishedEyePosition == null
                || !isShieldDisableSneakReady(player, config)
                || player != this.minecraft.player
                || !canContinue(player, target, config)
                || player.getInventory().getSelectedSlot() != this.attackSlot
                || !canRunAttackStage(player, target, this.attackStage, this.attackSlot)) {
            return false;
        }
        if (!this.serverRotationKnown
                || usesSilentAim(config) && !SilentRotation.ownedBy(this)) {
            return false;
        }
        RotationMath.Rotation publishedRotation = new RotationMath.Rotation(
                this.lastKnownServerYaw,
                this.lastKnownServerPitch
        );
        if (!RotationMath.isLookingAt(
                publishedRotation.yaw(),
                publishedRotation.pitch(),
                this.attackSentRotation,
                WEB_ROTATION_TOLERANCE_DEGREES
        )) {
            return false;
        }
        double reach = attackReach(player, config);
        RotationMath.Rotation visibleRotation = new RotationMath.Rotation(
                player.getYRot(),
                player.getXRot()
        );
        boolean silentAim = usesSilentAim(config);
        return attackRayReachesTarget(
                player,
                this.lastPublishedEyePosition,
                target.getBoundingBox(),
                publishedRotation,
                reach
        ) && currentVisibleAttackRayIsSafe(
                silentAim,
                this.lastPublishedEyePosition,
                target.getBoundingBox(),
                visibleRotation,
                reach
        ) && (silentAim || attackRayReachesTarget(
                player,
                this.lastPublishedEyePosition,
                target.getBoundingBox(),
                visibleRotation,
                reach
        ));
    }

    private void executeAimedAttack(LocalPlayer player, LivingEntity target,
                                    ShieldHelperConfig config) {
        if (!isAimedAttackSynchronized(player, target, config)) {
            handleAttackCancellation();
            return;
        }

        try {
            AttackStage completedStage = this.attackStage;
            int completedSlot = this.attackSlot;
            if (!attack(player, target) || !sendAttackSwing(player)) {
                return;
            }
            clearAttackAim();

            long now = System.nanoTime();
            finishAttackStage(completedStage, completedSlot, config, now);
        } catch (RuntimeException exception) {
            // VanillaWebInteraction owns this callback and catches its failure
            // internally, so repair a packet-sent-but-not-swung attack here
            // before that outer boundary cancels the staged action.
            sendMissingAttackSwing(player, exception);
            throw exception;
        }
    }

    private void finishAttackStage(AttackStage completedStage, int completedSlot,
                                   ShieldHelperConfig config, long now) {
        if (this.unexpectedMovementInvalidationPending) {
            return;
        }
        if (completedStage == AttackStage.FIRST) {
            ShieldHelperRuntime.triggerCooldownTicks = Math.max(0, config.attackCooldownTicks);
            if (config.stunning) {
                this.priorityStunDeadlineNanos = deadline(now, ManualHitPriority.STUN_WINDOW_MILLIS);
                transitionAfterMovement(
                        State.WAITING_TO_STUN,
                        stunDoubleClickDelay(config),
                        now
                );
            } else {
                restoreOrStop(config, now);
            }
            return;
        }

        this.restoreSlot = completedSlot;
        if (config.stunWeb) {
            this.webAttempt = 1;
            transition(
                    State.WAITING_TO_BEGIN_WEB_AFTER_MOVEMENT,
                    webInputTimeoutMillis(),
                    now
            );
        } else {
            restoreOrStop(config, now);
        }
    }

    private void handleAttackCancellation() {
        clearAttackAim();
        ShieldHelperConfig config = ShieldHelperConfig.get();
        if (this.state == State.WAITING_FOR_ATTACK_INPUT) {
            restoreOrStop(config, System.nanoTime());
        } else {
            abortSequence();
        }
    }

    private void clearAttackAim() {
        this.attackStage = null;
        this.attackSlot = Inventory.NOT_FOUND_INDEX;
        this.attackSentRotation = null;
        this.attackRotationReady = false;
    }

    private void beginWebAfterStunMovement(LocalPlayer player) {
        if (this.state != State.WAITING_TO_BEGIN_WEB_AFTER_MOVEMENT) {
            return;
        }
        ShieldHelperConfig config = ShieldHelperConfig.get();
        long now = System.nanoTime();
        if (interactionExpired(now)) {
            abortSequence();
            return;
        }
        if (canContinueForWeb(player, this.target, config)
                && (beginStunWeb(player, config, now)
                || scheduleSecondWeb(player, config, now, null))) {
            return;
        }
        restoreOrStop(config, now);
    }

    private boolean beginStunWeb(LocalPlayer player, ShieldHelperConfig config, long now) {
        if (!primeStunWeb(player, config, now)) {
            return false;
        }

        int webDelay = delayRange(
                config,
                config.stunWebMinDelayMillis,
                config.stunWebMaxDelayMillis
        );
        this.webNotBeforeNanos = deadline(now, webDelay);
        transition(State.WAITING_FOR_WEB_INPUT, webInputTimeoutMillis() + webDelay, now);
        return true;
    }

    private boolean primeStunWeb(LocalPlayer player, ShieldHelperConfig config, long now) {
        if (!canContinueForWeb(player, this.target, config)) {
            return false;
        }

        int candidateWebSlot = findHotbarCobweb(player);
        WebPlacementPlanner.Plan candidatePlan = findWebPlacement(
                player,
                this.target,
                config,
                this.webAttempt == 2 ? this.recoveryExcludedWebPos : null,
                this.webAttempt == 2
        );
        if (!isCobwebInSlot(player, candidateWebSlot) || candidatePlan == null
                || !this.webPlacementPlanner.isPlanValid(
                player,
                this.target,
                candidatePlan,
                latencyLeadTicks()
        )) {
            return false;
        }

        this.webSlot = candidateWebSlot;
        this.webPlan = candidatePlan;
        this.webSentRotation = null;
        this.preparedWebYawStep = 0.0D;
        this.webRotationReady = false;
        this.webReplanUsed = false;
        this.webTrackedTargetFeet = targetFeetBlock(this.target);
        this.webSlotReadyAfterMovementTick = this.movementTick + 1L;

        boolean queued = VanillaWebInteraction.begin(
                this.minecraft,
                player,
                this,
                () -> prepareVanillaWeb(player, this.target, config),
                () -> isVanillaWebSynchronized(player, this.target, config),
                () -> isVanillaWebEligible(player, this.target, config),
                () -> executeVanillaWeb(player, this.target, config),
                this::handleWebCancellation
        );
        if (!queued) {
            this.webPlan = null;
            this.webSlot = Inventory.NOT_FOUND_INDEX;
        }
        return queued;
    }

    private WebPlacementPlanner.Plan findWebPlacement(
            LocalPlayer player,
            LivingEntity target,
            ShieldHelperConfig config,
            BlockPos excludedWebPos,
            boolean includeUpperCandidates
    ) {
        return this.webPlacementPlanner.findBestPlacement(
                player,
                target,
                config.superBlatantMode,
                excludedWebPos,
                includeUpperCandidates,
                candidate -> isSafeAfterLastPlacement(candidate, config),
                latencyLeadTicks()
        );
    }

    private boolean isSafeAfterLastPlacement(WebPlacementPlanner.Plan candidate,
                                             ShieldHelperConfig config) {
        if (candidate == null || !isWebSupportSafeForAttempt(
                this.webAttempt,
                candidate.intendedHit().getBlockPos(),
                this.firstWebAttemptPos,
                this.firstWebServerConfirmed
        )) {
            return false;
        }
        BlockPos candidateSupportPos = candidate.intendedHit().getBlockPos();
        boolean candidateSupportIsCobweb = this.minecraft.level != null
                && this.minecraft.level.getBlockState(candidateSupportPos).is(Blocks.COBWEB);
        if (!isCobwebSupportTrusted(
                candidateSupportIsCobweb,
                this.webAttempt,
                candidateSupportPos,
                this.firstWebAttemptPos,
                this.firstWebServerConfirmed
        )) {
            // A locally predicted cobweb can outlive a rejected placement. Grim's
            // compensated world would see air and flag AirLiquidPlace if we used
            // it as support. Only a prediction-acknowledged Web 1 is trusted.
            return false;
        }

        return isProjectedPlacementRotationSafe(candidate, config);
    }

    private boolean isProjectedPlacementRotationSafe(WebPlacementPlanner.Plan candidate,
                                                       ShieldHelperConfig config) {
        if (candidate == null) {
            return false;
        }
        double candidateFinalYawStep = RotationMath.projectedFinalYawStep(
                this.lastKnownServerYaw,
                this.lastKnownServerPitch,
                candidate.rotation(),
                this.minecraft.options.sensitivity().get(),
                config.superBlatantMode ? 180.0F : MAX_WEB_YAW_STEP_DEGREES,
                config.superBlatantMode ? 180.0F : MAX_WEB_PITCH_STEP_DEGREES,
                WEB_ROTATION_TOLERANCE_DEGREES
        );
        if (!Double.isFinite(candidateFinalYawStep)) {
            return false;
        }
        double mouseStep = RotationMath.mouseStepDegrees(
                this.minecraft.options.sensitivity().get()
        );
        if (!PlacementRotationTracker.isPlacementYawStepSafe(
                this.sequencePlayer,
                candidateFinalYawStep,
                mouseStep
        )) {
            return false;
        }
        if (this.lastSentWebPlan == null || !Double.isFinite(this.lastSentWebYawStep)) {
            return true;
        }
        if (!distinctWebGeometry(candidate, this.lastSentWebPlan)) {
            return false;
        }
        return isPlacementYawStepSafe(
                this.lastSentWebYawStep,
                candidateFinalYawStep,
                mouseStep
        );
    }

    private void handleWebCancellation() {
        ShieldHelperConfig config = ShieldHelperConfig.get();
        LocalPlayer player = this.minecraft.player;
        if (scheduleSecondWeb(player, config, System.nanoTime(), null)) {
            return;
        }
        if (this.state == State.WAITING_FOR_WEB_INPUT
                && player != null && player == this.sequencePlayer) {
            // Cancellation can run from LocalPlayer's RETURN hook, after
            // sendPosition but before CLIENT_TICK_END. Defer every web restore,
            // including single-web mode, so no carried-item packet leaks there.
            this.webUseAwaitingMovementReset = true;
            this.webPlan = null;
            finishAfterWeb(
                    config,
                    System.nanoTime(),
                    WEB_USE_SETTLE_MOVEMENT_TICKS
            );
            return;
        }
        abortSequence();
    }

    private boolean scheduleSecondWeb(LocalPlayer player, ShieldHelperConfig config, long now,
                                      BlockPos excludedWebPos) {
        return scheduleSecondWeb(player, config, now, excludedWebPos, null, false);
    }

    private boolean scheduleSecondWeb(LocalPlayer player, ShieldHelperConfig config, long now,
                                      BlockPos excludedWebPos, BlockPos attemptedWebPos,
                                      boolean interactionSent) {
        if (this.unexpectedMovementInvalidationPending) {
            return false;
        }
        boolean validContext = canContinueForWeb(player, this.target, config);
        if (!shouldScheduleSecondWeb(this.doubleWebRequested, this.webAttempt, validContext)) {
            return false;
        }

        this.webAttempt = 2;
        this.secondWebStartAttempts = 0;
        this.firstWebInteractionSent = interactionSent;
        this.firstWebAttemptPos = attemptedWebPos == null ? null : attemptedWebPos.immutable();
        this.smartWebObservationMovements = 0;
        this.smartWebConsecutiveObservations = 0;
        this.firstWebPredictionSequence = this.latencyCompensationEnabled && interactionSent
                ? this.webPacketSequenceThisAction
                : -1;
        this.firstWebPredictionAcknowledged = false;
        this.firstWebServerConfirmed = false;
        this.recoveryExcludedWebPos = excludedWebPos == null ? null : excludedWebPos.immutable();
        this.webPlan = null;
        this.webSentRotation = null;
        this.webSlot = Inventory.NOT_FOUND_INDEX;
        this.webRotationReady = false;
        this.webReplanUsed = false;
        this.webTrackedTargetFeet = null;
        this.webNotBeforeNanos = 0L;
        this.webSlotReadyAfterMovementTick = 0L;

        // This separates both web actions even when the first one failed before
        // useItemOn. CLIENT_TICK_END clears the first action while stationary.
        transition(
                State.WAITING_FOR_SECOND_WEB_AFTER_MOVEMENT,
                webInputTimeoutMillis(),
                now
        );
        return true;
    }

    private void beginSecondWebAfterMovement(LocalPlayer player) {
        if (this.state != State.WAITING_FOR_SECOND_WEB_AFTER_MOVEMENT) {
            return;
        }

        // The client-tick boundary that reached this hook has separated both
        // attempts. It is now safe for a later second use to own the reset flag.
        this.webUseAwaitingMovementReset = false;
        ShieldHelperConfig config = ShieldHelperConfig.get();
        long now = System.nanoTime();
        if (interactionExpired(now) || !canContinueForWeb(player, this.target, config)) {
            abortSequence();
            return;
        }

        if (this.smartDoubleWebRequested) {
            this.smartWebObservationMovements++;
            boolean locallyObservedWeb = this.minecraft.level != null
                    && this.firstWebAttemptPos != null
                    && this.minecraft.level.getBlockState(this.firstWebAttemptPos).is(Blocks.COBWEB);
            this.smartWebConsecutiveObservations = locallyObservedWeb
                    ? this.smartWebConsecutiveObservations + 1
                    : 0;
            boolean acknowledged = this.firstWebPredictionAcknowledged;
            boolean confirmedWeb = acknowledged && this.firstWebServerConfirmed;
            int availableWebs = countHotbarCobwebs(player);
            TargetMotionTracker.Snapshot targetMotion = TargetMotionTracker.snapshot(this.target);
            AABB renderedTargetBox = this.target.getBoundingBox();
            Vec3 renderedTargetFeet = new Vec3(
                    this.target.getX(), renderedTargetBox.minY, this.target.getZ()
            );
            AABB trackedTargetBox = renderedTargetBox.move(
                    targetMotion.feetPosition().subtract(renderedTargetFeet)
            );
            SmartWebDecision.Action action;
            if (!acknowledged && locallyObservedWeb) {
                SmartWebDecision.Assessment assessment = SmartWebDecision.assess(
                        trackedTargetBox,
                        targetMotion.velocity(),
                        this.firstWebAttemptPos
                );
                action = assessment.secure()
                        ? SmartWebDecision.Action.SKIP_SECURE
                        : availableWebs > this.minimumWebReserve
                        ? SmartWebDecision.Action.SPEND_ESCAPE
                        : SmartWebDecision.Action.HOLD_RESERVE;
            } else {
                action = SmartWebDecision.decide(
                        trackedTargetBox,
                        targetMotion.velocity(),
                        this.firstWebAttemptPos,
                        confirmedWeb,
                        availableWebs,
                        this.minimumWebReserve
                );
            }
            if (waitsForSmartConfirmation(
                    true,
                    this.firstWebInteractionSent,
                    acknowledged,
                    locallyObservedWeb,
                    action == SmartWebDecision.Action.SKIP_SECURE,
                    this.smartWebObservationMovements,
                    this.smartWebConsecutiveObservations,
                    this.latencyProfile.confirmationMovements(),
                    this.latencyProfile.stableObservations(),
                    this.latencyProfile.pingMillis() > 0
            )) {
                // Wait for the exact prediction acknowledgement when possible.
                // The latency-bounded local observation window is the fallback;
                // an observed escape still proceeds immediately.
                return;
            }
            if (action == SmartWebDecision.Action.SKIP_SECURE
                    || action == SmartWebDecision.Action.HOLD_RESERVE) {
                this.webPlan = null;
                finishAfterWeb(config, now);
                return;
            }
        }

        this.secondWebStartAttempts++;
        if (primeStunWeb(player, config, now)) {
            int secondWebDelay = delayRange(
                    config,
                    config.secondWebMinDelayMillis,
                    config.secondWebMaxDelayMillis
            );
            this.webNotBeforeNanos = deadline(now, secondWebDelay);
            transition(
                    State.WAITING_FOR_WEB_INPUT,
                    webInputTimeoutMillis() + secondWebDelay,
                    now
            );
            return;
        }

        if (this.secondWebStartAttempts < maximumSecondWebStartAttempts()) {
            // Client-side block/inventory prediction can briefly lag the first
            // interaction. Prefer a distinct block first, then permit the one
            // attempted block only if it is still empty and no alternative worked.
            this.recoveryExcludedWebPos = null;
            return;
        }

        this.webPlan = null;
        finishAfterWeb(config, now);
    }

    private void beginPostWebBlockAfterMovement(LocalPlayer player) {
        if (this.state != State.WAITING_TO_BEGIN_POST_WEB_BLOCK_AFTER_MOVEMENT) {
            return;
        }

        // The final web's use has now been separated from the barrier by a full
        // movement/tick-end boundary. A later placement may safely own the flag.
        this.webUseAwaitingMovementReset = false;
        // Drop the completed web's hidden look before the barrier prepares its
        // own rotation. Otherwise an unrelated vanilla block use in this narrow
        // handoff window could inherit the stale web ray.
        SilentRotation.stop(this);
        ShieldHelperConfig config = ShieldHelperConfig.get();
        long now = System.nanoTime();
        if (interactionExpired(now)) {
            abortSequence();
            return;
        }
        if (!canContinueForWeb(player, this.target, config)
                || !primePostWebBlock(player, config)) {
            finishAfterPostWebBlock(config, now, 1);
            return;
        }
        transition(State.WAITING_FOR_POST_WEB_BLOCK_INPUT, webInputTimeoutMillis(), now);
    }

    private boolean primePostWebBlock(LocalPlayer player, ShieldHelperConfig config) {
        WebPlacementPlanner.Plan candidatePlan = findPostWebBlockPlacement(player, config);
        int candidateSlot = candidatePlan == null
                ? Inventory.NOT_FOUND_INDEX
                : findHotbarPostWebBlock(player, candidatePlan);
        if (candidatePlan == null || !isPostWebBlockInSlot(player, candidateSlot, candidatePlan)
                || !this.postWebBlockPlanner.isPlanValid(
                player,
                this.target,
                this.postWebBlockAnchor,
                candidatePlan
        )) {
            return false;
        }

        this.webPlan = candidatePlan;
        this.webSlot = candidateSlot;
        this.webSentRotation = null;
        this.preparedWebYawStep = 0.0D;
        this.webRotationReady = false;
        this.webReplanUsed = false;
        this.webSlotReadyAfterMovementTick = this.movementTick + 1L;
        boolean queued = VanillaWebInteraction.begin(
                this.minecraft,
                player,
                this,
                () -> preparePostWebBlock(player, this.target, config),
                () -> isPostWebBlockSynchronized(player, this.target, config),
                () -> isPostWebBlockEligible(player, this.target, config),
                () -> executePostWebBlock(player, this.target, config),
                this::handlePostWebBlockCancellation
        );
        if (!queued) {
            this.webPlan = null;
            this.webSlot = Inventory.NOT_FOUND_INDEX;
        }
        return queued;
    }

    private WebPlacementPlanner.Plan findPostWebBlockPlacement(LocalPlayer player,
                                                                ShieldHelperConfig config) {
        return this.postWebBlockPlanner.findBestPlacement(
                player,
                this.target,
                this.postWebBlockAnchor,
                config.superBlatantMode,
                candidate -> isProjectedPlacementRotationSafe(candidate, config)
                        && findHotbarPostWebBlock(player, candidate) != Inventory.NOT_FOUND_INDEX
        );
    }

    private boolean preparePostWebBlock(LocalPlayer player, LivingEntity target,
                                        ShieldHelperConfig config) {
        LocalPlayer currentPlayer = this.minecraft.player;
        if (this.state != State.WAITING_FOR_POST_WEB_BLOCK_INPUT || this.webPlan == null
                || currentPlayer != player || !canContinueForWeb(currentPlayer, target, config)
                || !refreshPostWebBlockPlan(currentPlayer, target, config)
                || !isPostWebBlockInSlot(currentPlayer, this.webSlot, this.webPlan)) {
            return false;
        }
        return preparePlacementRotation(currentPlayer, config);
    }

    private boolean refreshPostWebBlockPlan(LocalPlayer player, LivingEntity target,
                                            ShieldHelperConfig config) {
        if (this.postWebBlockPlanner.isPlanValid(
                player,
                target,
                this.postWebBlockAnchor,
                this.webPlan
        ) && isPostWebBlockInSlot(player, this.webSlot, this.webPlan)) {
            return true;
        }
        if (this.webReplanUsed) {
            return false;
        }

        this.webReplanUsed = true;
        WebPlacementPlanner.Plan replacement = findPostWebBlockPlacement(player, config);
        int replacementSlot = replacement == null
                ? Inventory.NOT_FOUND_INDEX
                : findHotbarPostWebBlock(player, replacement);
        if (replacement == null || !isPostWebBlockInSlot(player, replacementSlot, replacement)
                || !this.postWebBlockPlanner.isPlanValid(
                player,
                target,
                this.postWebBlockAnchor,
                replacement
        )) {
            return false;
        }
        if (!sameWebPlan(this.webPlan, replacement) || this.webSlot != replacementSlot) {
            this.webPlan = replacement;
            this.webSlot = replacementSlot;
            this.webSlotReadyAfterMovementTick = this.movementTick + 1L;
            this.webRotationReady = false;
            VanillaWebInteraction.invalidateReady(this);
        }
        return true;
    }

    private boolean isPostWebBlockSynchronized(LocalPlayer player, LivingEntity target,
                                                ShieldHelperConfig config) {
        LocalPlayer currentPlayer = this.minecraft.player;
        return !interactionExpired(System.nanoTime()) && this.webRotationReady
                && this.state == State.WAITING_FOR_POST_WEB_BLOCK_INPUT
                && this.webPlan != null && currentPlayer == player
                && canContinueForWeb(currentPlayer, target, config)
                && isPostWebBlockInSlot(currentPlayer, this.webSlot, this.webPlan)
                && this.postWebBlockPlanner.isPlanValid(
                currentPlayer,
                target,
                this.postWebBlockAnchor,
                this.webPlan
        ) && isPlacementRotationSynchronized(currentPlayer, config);
    }

    private boolean isPostWebBlockEligible(LocalPlayer player, LivingEntity target,
                                            ShieldHelperConfig config) {
        LocalPlayer currentPlayer = this.minecraft.player;
        return currentPlayer == player
                && currentPlayer.getInventory().getSelectedSlot() == this.webSlot
                && isPostWebBlockSynchronized(player, target, config);
    }

    private void executePostWebBlock(LocalPlayer player, LivingEntity target,
                                     ShieldHelperConfig config) {
        boolean interactionSent = false;
        int predictionSequenceBefore = Integer.MIN_VALUE;
        try {
            LocalPlayer currentPlayer = this.minecraft.player;
            WebPlacementPlanner.Plan attemptedPlan = this.webPlan;
            boolean swing = false;
            if (this.state == State.WAITING_FOR_POST_WEB_BLOCK_INPUT
                    && attemptedPlan != null && currentPlayer == player
                    && isPostWebBlockSynchronized(currentPlayer, target, config)
                    && currentPlayer.getInventory().getSelectedSlot() == this.webSlot) {
                SilentRotation.Snapshot rotationSnapshot = usesSilentAim(config)
                        && !SilentRotation.appliedTo(currentPlayer)
                        ? SilentRotation.apply(currentPlayer)
                        : null;
                try {
                    BlockHitResult actualHit = this.postWebBlockPlanner.exactCameraHit(
                            currentPlayer,
                            target,
                            this.postWebBlockAnchor,
                            attemptedPlan
                    );
                    WebPlacementPlanner.Plan actualPlan = actualHit == null
                            ? null
                            : new WebPlacementPlanner.Plan(
                            attemptedPlan.webPos(),
                            actualHit,
                            attemptedPlan.rotation()
                    );
                    if (actualPlan != null
                            && isPostWebBlockInSlot(currentPlayer, this.webSlot, actualPlan)
                            && isCurrentPlacementRotationSafe(attemptedPlan)) {
                        this.webPacketSentThisAction = false;
                        this.webPacketSequenceThisAction = -1;
                        this.webUseAwaitingMovementReset = true;
                        predictionSequenceBefore = currentPredictionSequence();
                        long generation = this.movementInvalidationGeneration;
                        InteractionResult result = performBlockPlacement(currentPlayer, actualHit);
                        if (!actionContinuationAllowed(generation)) {
                            return;
                        }
                        interactionSent = this.webPacketSentThisAction;
                        if (result instanceof InteractionResult.Success success) {
                            swing = success.swingSource() == InteractionResult.SwingSource.CLIENT;
                        }
                    }
                } finally {
                    if (rotationSnapshot != null) {
                        rotationSnapshot.restore(currentPlayer);
                    }
                }
            }

            if (swing) {
                long generation = this.movementInvalidationGeneration;
                currentPlayer.swing(InteractionHand.MAIN_HAND);
                if (!actionContinuationAllowed(generation)) {
                    return;
                }
            }
            this.webPlan = null;
            finishAfterPostWebBlock(
                    config,
                    System.nanoTime(),
                    webRestoreMovementTicks(interactionSent)
            );
            advanceReady(System.nanoTime());
        } catch (RuntimeException exception) {
            interactionSent = interactionSent || this.webPacketSentThisAction;
            if (rollsBackSkippedPrediction(
                    predictionSequenceBefore,
                    currentPredictionSequence(),
                    interactionSent
            )) {
                rollbackPredictionSequence(predictionSequenceBefore);
            }
            if (interactionSent) {
                finishAfterPostWebBlock(
                        config,
                        System.nanoTime(),
                        WEB_USE_SETTLE_MOVEMENT_TICKS
                );
            } else {
                abortSequence();
            }
            ShieldHelperMod.LOGGER.warn("Shield Helper post-web block interaction failed.", exception);
        }
    }

    private void handlePostWebBlockCancellation() {
        ShieldHelperConfig config = ShieldHelperConfig.get();
        LocalPlayer player = this.minecraft.player;
        this.webPlan = null;
        if (this.state == State.WAITING_FOR_POST_WEB_BLOCK_INPUT
                && player != null && player == this.sequencePlayer) {
            // Cancellation may run at LocalPlayer RETURN. Keep restore behind a
            // complete movement boundary even when no use packet was emitted.
            this.webUseAwaitingMovementReset = true;
            finishAfterPostWebBlock(
                    config,
                    System.nanoTime(),
                    WEB_USE_SETTLE_MOVEMENT_TICKS
            );
            return;
        }
        abortSequence();
    }

    private boolean prepareVanillaWeb(LocalPlayer player, LivingEntity target,
                                      ShieldHelperConfig config) {
        LocalPlayer currentPlayer = this.minecraft.player;
        if (!isWebPreparationState() || this.webPlan == null
                || currentPlayer != player || !canContinueForWeb(currentPlayer, target, config)
                || !isCobwebInSlot(currentPlayer, this.webSlot)
                || !refreshWebPlanIfNeeded(currentPlayer, target, config)) {
            return false;
        }

        return preparePlacementRotation(currentPlayer, config);
    }

    private boolean preparePlacementRotation(LocalPlayer currentPlayer,
                                               ShieldHelperConfig config) {
        if (interactionExpired(System.nanoTime())) {
            return false;
        }
        if (!refreshPlacementRotationForUpcomingMovement(currentPlayer, config)) {
            return false;
        }
        RotationMath.Rotation targetRotation = this.webPlan.rotation();
        boolean silentAim = usesSilentAim(config);
        if (VanillaWebInteraction.actionReady(this) && this.webSentRotation != null) {
            boolean localRotationUsable = silentAim || RotationMath.isLookingAt(
                    currentPlayer.getYRot(),
                    currentPlayer.getXRot(),
                    this.webSentRotation,
                    WEB_ROTATION_TOLERANCE_DEGREES
            );
            if (localRotationUsable && RotationMath.isLookingAt(
                    this.webSentRotation.yaw(),
                    this.webSentRotation.pitch(),
                    targetRotation,
                    WEB_ROTATION_TOLERANCE_DEGREES
            )) {
                if (silentAim) {
                    SilentRotation.set(
                            this.webSentRotation.yaw(),
                            this.webSentRotation.pitch(),
                            this
                    );
                }
                this.webRotationReady = true;
                return true;
            }
            VanillaWebInteraction.invalidateReady(this);
        }

        float currentYaw = silentAim ? this.lastKnownServerYaw : currentPlayer.getYRot();
        float currentPitch = silentAim ? this.lastKnownServerPitch : currentPlayer.getXRot();
        RotationMath.Rotation rotation = RotationMath.stepToward(
                currentYaw,
                currentPitch,
                targetRotation,
                this.minecraft.options.sensitivity().get(),
                config.superBlatantMode ? 180.0F : MAX_WEB_YAW_STEP_DEGREES,
                config.superBlatantMode ? 180.0F : MAX_WEB_PITCH_STEP_DEGREES
        );
        if (rotation == null) {
            return false;
        }

        if (silentAim) {
            SilentRotation.set(rotation.yaw(), rotation.pitch(), this);
        } else {
            SilentRotation.stop(this);
            double yawDelta = RotationMath.wrapDegrees(rotation.yaw() - currentPlayer.getYRot());
            double pitchDelta = rotation.pitch() - currentPlayer.getXRot();
            currentPlayer.turn(yawDelta / 0.15D, pitchDelta / 0.15D);
        }

        float appliedYaw = silentAim ? rotation.yaw() : currentPlayer.getYRot();
        float appliedPitch = silentAim ? rotation.pitch() : currentPlayer.getXRot();
        double yawStep = Math.abs(RotationMath.wrapDegrees(appliedYaw - currentYaw));
        double pitchStep = Math.abs(appliedPitch - currentPitch);
        if (yawStep > 1.0E-7D || pitchStep > 1.0E-7D) {
            this.preparedWebYawStep = yawStep;
        }
        this.webSentRotation = new RotationMath.Rotation(appliedYaw, appliedPitch);
        this.webRotationReady = RotationMath.isLookingAt(
                appliedYaw,
                appliedPitch,
                targetRotation,
                WEB_ROTATION_TOLERANCE_DEGREES
        );
        return true;
    }

    private boolean refreshPlacementRotationForUpcomingMovement(LocalPlayer player,
                                                                  ShieldHelperConfig config) {
        if (player == null || this.webPlan == null) {
            return false;
        }
        boolean silentAim = usesSilentAim(config);
        float currentYaw = silentAim ? this.lastKnownServerYaw : player.getYRot();
        float currentPitch = silentAim ? this.lastKnownServerPitch : player.getXRot();
        RotationMath.Rotation predictedRotation = this.webPlan.rotation();
        Vec3 hitLocation = this.webPlan.intendedHit().getLocation();

        // Silent movement correction is based on the yaw we are about to send,
        // while that yaw must point from the eye position produced by the
        // corrected movement. A few bounded passes settle that small loop before
        // we arm the click, including on the tick the player reverses a strafe.
        for (int pass = 0; pass < 3; pass++) {
            RotationMath.Rotation upcomingRotation = RotationMath.stepToward(
                    currentYaw,
                    currentPitch,
                    predictedRotation,
                    this.minecraft.options.sensitivity().get(),
                    config.superBlatantMode ? 180.0F : MAX_WEB_YAW_STEP_DEGREES,
                    config.superBlatantMode ? 180.0F : MAX_WEB_PITCH_STEP_DEGREES
            );
            if (upcomingRotation == null) {
                return false;
            }
            Vec3 fallbackMovement = predictUpcomingLocalMovement(
                    player,
                    config,
                    upcomingRotation.yaw()
            );
            Vec3 predictedEye = predictedPostMovementEye(
                    player.getEyePosition(),
                    this.previousPublishedEyePosition,
                    this.lastPublishedEyePosition,
                    fallbackMovement
            );
            predictedRotation = RotationMath.toTarget(predictedEye, hitLocation);
            if (predictedRotation == null) {
                return false;
            }
        }
        if (!predictedRotation.equals(this.webPlan.rotation())) {
            this.webPlan = new WebPlacementPlanner.Plan(
                    this.webPlan.webPos(),
                    this.webPlan.intendedHit(),
                    predictedRotation
            );
            this.webRotationReady = false;
            VanillaWebInteraction.invalidateReady(this);
        }
        return true;
    }

    private Vec3 predictUpcomingLocalMovement(LocalPlayer player,
                                               ShieldHelperConfig config,
                                               float upcomingYaw) {
        Vec3 velocity = player == null ? null : player.getDeltaMovement();
        if (!isFinitePosition(velocity)) {
            velocity = Vec3.ZERO;
        }
        if (player.onGround()) {
            velocity = new Vec3(velocity.x, 0.0D, velocity.z);
        }

        boolean normalMovement = player.input != null
                && player.input.keyPresses != null
                && !player.isPassenger()
                && !player.isInWater()
                && !player.isInLava()
                && !player.isFallFlying()
                && !player.getAbilities().flying
                && !player.isUsingItem()
                && !player.isMovingSlowly()
                && !player.horizontalCollision;
        if (normalMovement) {
            float friction = player.onGround() && this.minecraft.level != null
                    ? this.minecraft.level.getBlockState(
                    player.getBlockPosBelowThatAffectsMyMovement()
            ).getBlock().getFriction()
                    : 1.0F;
            double acceleration = player.onGround()
                    ? player.getSpeed() * 0.21600002D
                    / Math.max(1.0E-6D, friction * friction * friction)
                    : 0.02D;
            Vec2 movementInput = player.input.getMoveVector();
            if (usesSilentAim(config)) {
                movementInput = RotationMath.correctMovement(
                        player.input.keyPresses,
                        movementInput,
                        player.getYRot(),
                        upcomingYaw
                ).moveVector();
            }
            return predictedHorizontalMovement(
                    velocity,
                    movementInput,
                    upcomingYaw,
                    acceleration
            );
        }

        if (isFinitePosition(this.previousPublishedEyePosition)
                && isFinitePosition(this.lastPublishedEyePosition)) {
            Vec3 publishedMovement = this.lastPublishedEyePosition.subtract(
                    this.previousPublishedEyePosition
            );
            return new Vec3(publishedMovement.x, velocity.y, publishedMovement.z);
        }
        return velocity;
    }

    private boolean isVanillaWebSynchronized(LocalPlayer player, LivingEntity target,
                                             ShieldHelperConfig config) {
        LocalPlayer currentPlayer = this.minecraft.player;
        if (interactionExpired(System.nanoTime())
                || !this.webRotationReady || this.state != State.WAITING_FOR_WEB_INPUT
                || this.webPlan == null || currentPlayer != player
                || !canContinueForWeb(currentPlayer, target, config)
                || !isCobwebInSlot(currentPlayer, this.webSlot)
                || !this.webPlacementPlanner.isPlanValid(
                currentPlayer,
                target,
                this.webPlan,
                latencyLeadTicks()
        )) {
            return false;
        }

        return isPlacementRotationSynchronized(currentPlayer, config);
    }

    private boolean isPlacementRotationSynchronized(LocalPlayer currentPlayer,
                                                      ShieldHelperConfig config) {
        boolean silentAim = usesSilentAim(config);
        boolean ownsSilentRotation = silentAim && SilentRotation.ownedBy(this);
        float silentYaw = ownsSilentRotation ? SilentRotation.targetYaw(this) : Float.NaN;
        float silentPitch = ownsSilentRotation ? SilentRotation.targetPitch(this) : Float.NaN;
        float publishedYaw = silentAim ? silentYaw : currentPlayer.getYRot();
        float publishedPitch = silentAim ? silentPitch : currentPlayer.getXRot();
        return placementRotationSynchronized(
                silentAim,
                ownsSilentRotation,
                currentPlayer.getYRot(),
                currentPlayer.getXRot(),
                silentYaw,
                silentPitch,
                this.webPlan.rotation(),
                WEB_ROTATION_TOLERANCE_DEGREES
        ) && publishedPlacementRaySynchronized(
                this.lastPublishedEyePosition,
                this.webPlan.intendedHit().getLocation(),
                publishedYaw,
                publishedPitch,
                WEB_ROTATION_TOLERANCE_DEGREES
        );
    }

    static boolean placementRotationSynchronized(boolean silentAim,
                                                   boolean ownsSilentRotation,
                                                   float visibleYaw, float visiblePitch,
                                                   float silentYaw, float silentPitch,
                                                   RotationMath.Rotation plannedRotation,
                                                   double toleranceDegrees) {
        if (silentAim && !ownsSilentRotation) {
            return false;
        }
        return RotationMath.isLookingAt(
                silentAim ? silentYaw : visibleYaw,
                silentAim ? silentPitch : visiblePitch,
                plannedRotation,
                toleranceDegrees
        );
    }

    static boolean publishedPlacementRaySynchronized(Vec3 publishedEye,
                                                       Vec3 hitLocation,
                                                       float publishedYaw,
                                                       float publishedPitch,
                                                       double toleranceDegrees) {
        RotationMath.Rotation requiredRotation = RotationMath.toTarget(
                publishedEye,
                hitLocation
        );
        return requiredRotation != null && RotationMath.isLookingAt(
                publishedYaw,
                publishedPitch,
                requiredRotation,
                toleranceDegrees
        );
    }

    private boolean isVanillaWebEligible(LocalPlayer player, LivingEntity target,
                                         ShieldHelperConfig config) {
        LocalPlayer currentPlayer = this.minecraft.player;
        return System.nanoTime() >= this.webNotBeforeNanos
                && currentPlayer == player
                && currentPlayer.getInventory().getSelectedSlot() == this.webSlot
                && isVanillaWebSynchronized(player, target, config);
    }

    private void executeVanillaWeb(LocalPlayer player, LivingEntity target,
                                   ShieldHelperConfig config) {
        boolean interactionSent = false;
        boolean placementRecorded = false;
        boolean placementRetryNeeded = false;
        int predictionSequenceBefore = Integer.MIN_VALUE;
        WebPlacementPlanner.Plan attemptedPlan = null;
        try {
            LocalPlayer currentPlayer = this.minecraft.player;
            boolean rotationReady = currentPlayer != null
                    && isVanillaWebSynchronized(currentPlayer, target, config);
            attemptedPlan = this.webPlan;
            boolean swing = false;
            if (this.state == State.WAITING_FOR_WEB_INPUT && attemptedPlan != null
                    && currentPlayer == player && rotationReady
                    && System.nanoTime() >= this.webNotBeforeNanos
                    && canContinueForWeb(currentPlayer, target, config)
                    && isCobwebInSlot(currentPlayer, this.webSlot)
                    && currentPlayer.getInventory().getSelectedSlot() == this.webSlot
                    && this.webPlacementPlanner.isPlanValid(
                    currentPlayer,
                    target,
                    attemptedPlan,
                    latencyLeadTicks()
            )) {
                SilentRotation.Snapshot rotationSnapshot = usesSilentAim(config)
                        && !SilentRotation.appliedTo(currentPlayer)
                        ? SilentRotation.apply(currentPlayer)
                        : null;
                try {
                    BlockHitResult actualHit = this.webPlacementPlanner.exactCameraHit(
                            currentPlayer,
                            target,
                            attemptedPlan,
                            latencyLeadTicks()
                    );
                    if (actualHit == null || !isCurrentPlacementRotationSafe(attemptedPlan)) {
                        placementRetryNeeded = true;
                    } else {
                        this.webPacketSentThisAction = false;
                        this.webPacketSequenceThisAction = -1;
                        this.webUseAwaitingMovementReset = true;
                        // Set this before the call so even an exception after the
                        // interaction packet cannot trigger an immediate slot restore.
                        predictionSequenceBefore = currentPredictionSequence();
                        long generation = this.movementInvalidationGeneration;
                        InteractionResult result = performBlockPlacement(currentPlayer, actualHit);
                        if (!actionContinuationAllowed(generation)) {
                            return;
                        }
                        interactionSent = this.webPacketSentThisAction;
                        if (interactionSent) {
                            recordSentWeb(attemptedPlan);
                            placementRecorded = true;
                        }
                        if (result instanceof InteractionResult.Success success) {
                            boolean locallyPlacedWeb = interactionSent
                                    && this.minecraft.level != null
                                    && attemptedPlan != null
                                    && this.minecraft.level.getBlockState(attemptedPlan.webPos())
                                    .is(Blocks.COBWEB);
                            if (locallyPlacedWeb) {
                                this.lastSuccessfulWebPos = updatedSuccessfulWebPos(
                                        this.lastSuccessfulWebPos,
                                        attemptedPlan,
                                        interactionSent,
                                        true,
                                        locallyPlacedWeb
                                );
                            }
                            swing = success.swingSource() == InteractionResult.SwingSource.CLIENT;
                        }
                    }
                } finally {
                    if (rotationSnapshot != null) {
                        rotationSnapshot.restore(currentPlayer);
                    }
                }
            }

            if (placementRetryNeeded
                    && retryVanillaWebAfterRayMiss(currentPlayer, config)) {
                return;
            }
            if (swing) {
                long generation = this.movementInvalidationGeneration;
                currentPlayer.swing(InteractionHand.MAIN_HAND);
                if (!actionContinuationAllowed(generation)) {
                    return;
                }
            }
            this.webPlan = null;
            if (scheduleSecondWeb(
                    currentPlayer,
                    config,
                    System.nanoTime(),
                    recoveryExclusion(attemptedPlan, interactionSent),
                    attemptedPlan == null ? null : attemptedPlan.webPos(),
                    interactionSent
            )) {
                return;
            }
            finishAfterWeb(
                    config,
                    System.nanoTime(),
                    webRestoreMovementTicks(interactionSent)
            );
            advanceReady(System.nanoTime());
        } catch (RuntimeException exception) {
            interactionSent = interactionSent || this.webPacketSentThisAction;
            if (rollsBackSkippedPrediction(
                    predictionSequenceBefore,
                    currentPredictionSequence(),
                    interactionSent
            )) {
                rollbackPredictionSequence(predictionSequenceBefore);
            }
            if (interactionSent && !placementRecorded) {
                recordSentWeb(attemptedPlan);
            }
            if (scheduleSecondWeb(
                    this.minecraft.player,
                    config,
                    System.nanoTime(),
                    recoveryExclusion(attemptedPlan, interactionSent),
                    attemptedPlan == null ? null : attemptedPlan.webPos(),
                    interactionSent
            )) {
                ShieldHelperMod.LOGGER.warn(
                        "Shield Helper first web interaction failed; retrying with a fresh plan.",
                        exception
                );
                return;
            }
            abortSequence();
            ShieldHelperMod.LOGGER.warn("Shield Helper vanilla web interaction failed.", exception);
        }
    }

    private boolean retryVanillaWebAfterRayMiss(LocalPlayer player,
                                                 ShieldHelperConfig config) {
        if (player == null || this.state != State.WAITING_FOR_WEB_INPUT
                || !canContinueForWeb(player, this.target, config)) {
            return false;
        }

        // The old Pending is executing now. Clear it before beginning its
        // replacement; executeReadyActionBeforePhysics will then see that its
        // expected Pending is no longer current and leave the retry installed.
        VanillaWebInteraction.stop(this);
        this.webRotationReady = false;
        this.webSentRotation = null;
        return primeStunWeb(player, config, System.nanoTime());
    }

    private int currentPredictionSequence() {
        if (this.minecraft.level == null) {
            return Integer.MIN_VALUE;
        }
        var handler = ((ClientLevelPredictionAccessor) this.minecraft.level)
                .shieldhelper$getBlockStatePredictionHandler();
        return ((BlockStatePredictionHandlerAccessor) handler)
                .shieldhelper$getCurrentSequenceNumber();
    }

    private void rollbackPredictionSequence(int sequence) {
        if (this.minecraft.level == null || sequence < 0) {
            return;
        }
        var handler = ((ClientLevelPredictionAccessor) this.minecraft.level)
                .shieldhelper$getBlockStatePredictionHandler();
        // Keep vanilla's exact retained positions and our fail-closed support
        // record until the reused sequence is genuinely sent and acknowledged.
        // endPredictionsUpTo is cumulative and would also revert earlier valid,
        // still-unacknowledged placements on a high-ping connection.
        PredictedSupportTracker.markPredictionUnsent(
                this.minecraft.player,
                sequence + 1
        );
        ((BlockStatePredictionHandlerAccessor) handler)
                .shieldhelper$setCurrentSequenceNumber(sequence);
    }

    static boolean rollsBackSkippedPrediction(int before, int after,
                                               boolean packetSent) {
        return !packetSent && before >= 0 && after == before + 1;
    }

    private void recordSentWeb(WebPlacementPlanner.Plan sentPlan) {
        if (sentPlan == null) {
            return;
        }
        this.lastSentWebPlan = sentPlan;
        this.lastSentWebYawStep = Math.abs(currentPlacementYawStep());
    }

    private boolean isCurrentPlacementRotationSafe(WebPlacementPlanner.Plan candidate) {
        double mouseStep = RotationMath.mouseStepDegrees(
                this.minecraft.options.sensitivity().get()
        );
        double currentYawStep = currentPlacementYawStep();
        if (!PlacementRotationTracker.isPlacementYawStepSafe(
                this.sequencePlayer,
                currentYawStep,
                mouseStep
        )) {
            return false;
        }
        return this.lastSentWebPlan == null
                || Double.isFinite(this.lastSentWebYawStep)
                && distinctWebGeometry(candidate, this.lastSentWebPlan)
                && isPlacementYawStepSafe(
                this.lastSentWebYawStep,
                currentYawStep,
                mouseStep
        );
    }

    private double currentPlacementYawStep() {
        return currentPlacementYawStep(
                PlacementRotationTracker.latestPublishedYawStep(this.sequencePlayer),
                this.preparedWebYawStep
        );
    }

    static double currentPlacementYawStep(double trackedYawStep,
                                          double preparedYawStep) {
        return Double.isFinite(trackedYawStep) ? trackedYawStep : preparedYawStep;
    }

    private boolean refreshWebPlanIfNeeded(LocalPlayer player, LivingEntity target,
                                           ShieldHelperConfig config) {
        if (config.superBlatantMode) {
            boolean currentPlanValid = this.webPlacementPlanner.isPlanValid(
                    player,
                    target,
                    this.webPlan,
                    latencyLeadTicks()
            );
            boolean armedRotationStillValid = armedWebRotationStillTargetsCurrentHit(player);
            if (keepsArmedWebPlan(
                    VanillaWebInteraction.actionReady(this),
                    currentPlanValid,
                    armedRotationStillValid
            )) {
                // A server-synchronized plan must survive the preparation call in
                // the action tick. Replanning here would invalidate readiness every
                // tick while either player is moving and starve placement forever.
                this.webTrackedTargetFeet = targetFeetBlock(target);
                return true;
            }
            WebPlacementPlanner.Plan replacement = findWebPlacement(
                    player,
                    target,
                    config,
                    this.webAttempt == 2 ? this.recoveryExcludedWebPos : null,
                    this.webAttempt == 2
            );
            boolean replacementValid = replacement != null
                    && this.webPlacementPlanner.isPlanValid(
                    player,
                    target,
                    replacement,
                    latencyLeadTicks()
            );
            if (!replacementValid) {
                if (!currentPlanValid || armedRotationStillValid) {
                    return currentPlanValid;
                }
                RotationMath.Rotation refreshedRotation = RotationMath.toTarget(
                        player.getEyePosition(),
                        this.webPlan.intendedHit().getLocation()
                );
                WebPlacementPlanner.Plan refreshedPlan = refreshedRotation == null
                        ? null
                        : new WebPlacementPlanner.Plan(
                        this.webPlan.webPos(),
                        this.webPlan.intendedHit(),
                        refreshedRotation
                );
                if (refreshedPlan == null || !isSafeAfterLastPlacement(refreshedPlan, config)) {
                    return false;
                }
                this.webPlan = refreshedPlan;
                this.webRotationReady = false;
                VanillaWebInteraction.invalidateReady(this);
                this.webTrackedTargetFeet = targetFeetBlock(target);
                return true;
            }

            if (!sameWebPlan(this.webPlan, replacement)) {
                this.webPlan = replacement;
                this.webRotationReady = false;
                VanillaWebInteraction.invalidateReady(this);
            }
            this.webTrackedTargetFeet = targetFeetBlock(target);
            return true;
        }

        BlockPos currentTargetFeet = targetFeetBlock(target);
        boolean currentPlanValid = this.webPlacementPlanner.isPlanValid(
                player,
                target,
                this.webPlan,
                latencyLeadTicks()
        );
        boolean armedRotationStillValid = armedWebRotationStillTargetsCurrentHit(player);
        if (keepsArmedWebPlan(
                VanillaWebInteraction.actionReady(this),
                currentPlanValid,
                armedRotationStillValid
        )) {
            // Once the server has the exact eye/rotation, preserve a still-valid
            // placement for its action tick. Before arming, always reconsider the
            // latest motion so same-cell strafes do not freeze an old intercept.
            this.webTrackedTargetFeet = currentTargetFeet;
            return true;
        }

        WebPlacementPlanner.Plan replacement = findWebPlacement(
                player,
                target,
                config,
                this.webAttempt == 2 ? this.recoveryExcludedWebPos : null,
                this.webAttempt == 2
        );
        boolean replacementValid = replacement != null
                && this.webPlacementPlanner.isPlanValid(
                player,
                target,
                replacement,
                latencyLeadTicks()
        );
        if (!replacementValid) {
            if (!currentPlanValid || armedRotationStillValid) {
                return currentPlanValid;
            }
            RotationMath.Rotation refreshedRotation = RotationMath.toTarget(
                    player.getEyePosition(),
                    this.webPlan.intendedHit().getLocation()
            );
            WebPlacementPlanner.Plan refreshedPlan = refreshedRotation == null
                    ? null
                    : new WebPlacementPlanner.Plan(
                    this.webPlan.webPos(),
                    this.webPlan.intendedHit(),
                    refreshedRotation
            );
            if (refreshedPlan == null || !isSafeAfterLastPlacement(refreshedPlan, config)) {
                return false;
            }
            this.webPlan = refreshedPlan;
            this.webRotationReady = false;
            VanillaWebInteraction.invalidateReady(this);
            this.webTrackedTargetFeet = currentTargetFeet;
            return true;
        }

        if (!sameWebPlan(this.webPlan, replacement)) {
            this.webPlan = replacement;
            this.webRotationReady = false;
            VanillaWebInteraction.invalidateReady(this);
        }
        this.webTrackedTargetFeet = currentTargetFeet;
        return true;
    }

    private void finishWebWithoutPlacement(ShieldHelperConfig config, long now) {
        if (this.unexpectedMovementInvalidationPending) {
            return;
        }
        VanillaWebInteraction.stop(this);
        this.webPlan = null;
        if (scheduleSecondWeb(this.minecraft.player, config, now, null)) {
            return;
        }
        finishAfterWeb(config, now);
    }

    private void finishAfterWeb(ShieldHelperConfig config, long now) {
        finishAfterWeb(config, now, 1);
    }

    private void finishAfterWeb(ShieldHelperConfig config, long now, int movementTicks) {
        if (this.unexpectedMovementInvalidationPending) {
            return;
        }
        if (schedulePostWebBlock(config, now)) {
            return;
        }
        finishAfterPostWebBlock(config, now, movementTicks);
    }

    private boolean schedulePostWebBlock(ShieldHelperConfig config, long now) {
        LocalPlayer player = this.minecraft.player;
        boolean validContext = canContinueForWeb(player, this.target, config);
        if (!shouldSchedulePostWebBlock(
                this.postWebBlockRequested,
                this.doubleWebRequested,
                this.lastSuccessfulWebPos,
                validContext
        )) {
            this.postWebBlockRequested = false;
            return false;
        }

        this.postWebBlockRequested = false;
        this.postWebBlockAnchor = this.lastSuccessfulWebPos.immutable();
        this.webPlan = null;
        this.webSlot = Inventory.NOT_FOUND_INDEX;
        this.webSentRotation = null;
        this.preparedWebYawStep = 0.0D;
        this.webRotationReady = false;
        this.webReplanUsed = false;
        this.webSlotReadyAfterMovementTick = 0L;
        transition(
                State.WAITING_TO_BEGIN_POST_WEB_BLOCK_AFTER_MOVEMENT,
                webInputTimeoutMillis(),
                now
        );
        return true;
    }

    private void finishAfterPostWebBlock(ShieldHelperConfig config, long now,
                                         int movementTicks) {
        if (this.unexpectedMovementInvalidationPending) {
            return;
        }
        int targetSlot = config.switchBackAfterAttack ? this.originalSlot : this.restoreSlot;
        int restoreDelay = config.switchBackAfterAttack
                ? delayRange(
                        config,
                        config.switchBackMinDelayMillis,
                        config.switchBackMaxDelayMillis
                )
                : 0;
        this.restoreSlot = targetSlot;
        transitionAfterMovementTicks(State.WAITING_TO_RESTORE, restoreDelay, now, movementTicks);
    }

    private InteractionResult performBlockPlacement(LocalPlayer player, BlockHitResult hitResult) {
        if (interactionExpired(System.nanoTime())) {
            this.movementInvalidationGeneration++;
            abortSequence();
            return InteractionResult.PASS;
        }
        return this.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hitResult);
    }

    private void restoreOrStop(ShieldHelperConfig config, long now) {
        if (this.unexpectedMovementInvalidationPending) {
            return;
        }
        this.restoreSlot = config.switchBackAfterAttack
                ? this.originalSlot
                : Inventory.NOT_FOUND_INDEX;
        transitionAfterMovement(
                State.WAITING_TO_RESTORE,
                config.switchBackAfterAttack
                        ? delayRange(
                                config,
                                config.switchBackMinDelayMillis,
                                config.switchBackMaxDelayMillis
                        )
                        : 0,
                now
        );
    }

    private void executeRestore() {
        LocalPlayer player = this.minecraft.player;
        if (this.manualInputRestorePending && player != null
                && (player.getInventory().getSelectedSlot() != this.lastAutomaticSlot
                || !isItemInSlot(player, this.restoreSlot, this.originalItem))) {
            // A scroll/change made during deferred cleanup is newer user intent.
            this.restoreSlot = Inventory.NOT_FOUND_INDEX;
        }
        this.unexpectedMovementInvalidationPending = false;
        this.webUseAwaitingMovementReset = false;
        if (player != null && Inventory.isHotbarSlot(this.restoreSlot)) {
            selectSlot(player, this.restoreSlot);
            if (this.unexpectedMovementInvalidationPending) {
                // A foreign packet hook interrupted the restore send itself.
                // Its callback installed a fresh safe boundary; do not erase it.
                return;
            }
        }
        finishSequence();
    }

    private void deferRestoreAfterUnexpectedMovement() {
        LocalPlayer player = this.minecraft.player;
        if (!shouldRefreshUnexpectedMovementGate(
                this.unexpectedMovementInvalidationPending,
                player != null && player.isPassenger()
        )) {
            // Passenger look packets are a normal LocalPlayer.tick path that does
            // not pass through sendPosition. The first one invalidates the action,
            // but repeating it every mounted tick must not move the cleanup gate
            // forever and lock manual controls until dismount.
            return;
        }
        this.movementInvalidationGeneration++;
        this.unexpectedMovementInvalidationPending = true;
        VanillaWebInteraction.stop(this);
        clearAttackAim();
        restoreFastStunMovementInternal(player);
        SilentRotation.stop(this);
        this.webPlan = null;
        this.webRotationReady = false;
        this.attackAwaitingMovementReset = false;
        this.webUseAwaitingMovementReset = false;
        this.restoreSlot = ShieldHelperConfig.get().switchBackAfterAttack
                && Inventory.isHotbarSlot(this.originalSlot)
                ? this.originalSlot
                : Inventory.NOT_FOUND_INDEX;
        // The unexpected packet itself is already after the last tick boundary.
        // Wait through one complete normal movement/CLIENT_TICK_END, then restore
        // on the following tick so this callback never emits a post-movement slot.
        transitionAfterMovementTicks(
                State.WAITING_TO_RESTORE,
                0,
                System.nanoTime(),
                2
        );
    }

    private void transition(State nextState, int delayMillis, long now) {
        if (this.unexpectedMovementInvalidationPending
                && nextState != State.WAITING_TO_RESTORE) {
            return;
        }
        this.state = nextState;
        this.readyAtNanos = deadline(now, delayMillis);
        this.readyAfterMovementTick = this.movementTick;
    }

    private void transitionAfterMovement(State nextState, int delayMillis, long now) {
        transitionAfterMovementTicks(nextState, delayMillis, now, 1);
    }

    private void transitionAfterMovementTicks(State nextState, int delayMillis, long now,
                                              int movementTicks) {
        if (this.unexpectedMovementInvalidationPending
                && nextState != State.WAITING_TO_RESTORE) {
            return;
        }
        this.state = nextState;
        this.readyAtNanos = deadline(now, delayMillis);
        this.readyAfterMovementTick = this.movementTick + Math.max(1, movementTicks);
    }

    private boolean transitionIsReady(long now) {
        return transitionReady(
                this.state == State.WAITING_TO_STUN,
                now,
                this.readyAtNanos,
                this.movementTick,
                this.readyAfterMovementTick
        );
    }

    static boolean transitionReady(boolean stunDoubleClick, long now, long readyAtNanos,
                                   long movementTick, long readyAfterMovementTick) {
        if (movementTick < readyAfterMovementTick) {
            return false;
        }
        // The stun delay is constrained to one client tick. If the sampled
        // deadline lands a fraction after the next tick boundary, waiting for
        // another tick would turn a <=50 ms double click into >=100 ms.
        return stunDoubleClick || now >= readyAtNanos;
    }

    static boolean transitionReadyForUpcomingMovement(
            boolean stunDoubleClick,
            long now,
            long readyAtNanos,
            long completedMovementTick,
            long readyAfterMovementTick
    ) {
        long upcomingMovementTick = completedMovementTick == Long.MAX_VALUE
                ? Long.MAX_VALUE
                : completedMovementTick + 1L;
        return transitionReady(
                stunDoubleClick,
                now,
                readyAtNanos,
                upcomingMovementTick,
                readyAfterMovementTick
        );
    }

    static long deadline(long now, int delayMillis) {
        return now + TimeUnit.MILLISECONDS.toNanos(Math.max(0, delayMillis));
    }

    static int webRestoreMovementTicks(boolean interactionSent) {
        return interactionSent ? WEB_USE_SETTLE_MOVEMENT_TICKS : 1;
    }

    static Vec3 predictedPostMovementEye(Vec3 currentEye,
                                         Vec3 previousPublishedEye,
                                         Vec3 lastPublishedEye,
                                         Vec3 fallbackMovement) {
        if (!isFinitePosition(currentEye)) {
            return null;
        }
        Vec3 publishedMovement = isFinitePosition(previousPublishedEye)
                && isFinitePosition(lastPublishedEye)
                ? lastPublishedEye.subtract(previousPublishedEye)
                : null;
        if (!isFinitePosition(publishedMovement)) {
            publishedMovement = Vec3.ZERO;
        }
        Vec3 movement = isFinitePosition(fallbackMovement)
                ? fallbackMovement
                : publishedMovement;

        double horizontalSpeed = Math.hypot(movement.x, movement.z);
        double horizontalScale = horizontalSpeed > MAX_PREDICTED_LOCAL_HORIZONTAL_MOVEMENT
                ? MAX_PREDICTED_LOCAL_HORIZONTAL_MOVEMENT / horizontalSpeed
                : 1.0D;
        Vec3 boundedMovement = new Vec3(
                movement.x * horizontalScale,
                Math.max(
                        -MAX_PREDICTED_LOCAL_VERTICAL_MOVEMENT,
                        Math.min(MAX_PREDICTED_LOCAL_VERTICAL_MOVEMENT, movement.y)
                ),
                movement.z * horizontalScale
        );
        return currentEye.add(boundedMovement);
    }

    static Vec3 predictedHorizontalMovement(Vec3 velocity, Vec2 freshInput,
                                            float visibleYaw, double acceleration) {
        Vec3 safeVelocity = isFinitePosition(velocity) ? velocity : Vec3.ZERO;
        if (freshInput == null || !Float.isFinite(freshInput.x)
                || !Float.isFinite(freshInput.y) || !Float.isFinite(visibleYaw)
                || !Double.isFinite(acceleration) || acceleration <= 0.0D) {
            return safeVelocity;
        }

        // Mirror LocalPlayer.modifyInput's ordinary keyboard path: cardinal
        // movement remains at 0.98 while normalized diagonals expand back to the
        // edge of the unit square. Item-use and sneak paths deliberately fall
        // back to observed displacement before reaching this helper.
        double inputX = freshInput.x * 0.98D;
        double inputZ = freshInput.y * 0.98D;
        double inputLength = Math.hypot(inputX, inputZ);
        if (inputLength <= 1.0E-7D) {
            return safeVelocity;
        }
        double normalizedX = inputX / inputLength;
        double normalizedZ = inputZ / inputLength;
        double maximumAxis = Math.max(Math.abs(normalizedX), Math.abs(normalizedZ));
        double minimumAxis = Math.min(Math.abs(normalizedX), Math.abs(normalizedZ));
        double distanceToUnitSquare = maximumAxis <= 1.0E-7D
                ? 1.0D
                : Math.sqrt(1.0D + Math.pow(minimumAxis / maximumAxis, 2.0D));
        double adjustedLength = Math.min(1.0D, inputLength * distanceToUnitSquare);
        double relativeX = normalizedX * adjustedLength * acceleration;
        double relativeZ = normalizedZ * adjustedLength * acceleration;
        double radians = Math.toRadians(visibleYaw);
        double sine = Math.sin(radians);
        double cosine = Math.cos(radians);
        return new Vec3(
                safeVelocity.x + relativeX * cosine - relativeZ * sine,
                safeVelocity.y,
                safeVelocity.z + relativeZ * cosine + relativeX * sine
        );
    }

    static long deferPastUpcomingMovement(long currentMovementTick, long readyAfterMovementTick) {
        if (readyAfterMovementTick <= currentMovementTick
                || readyAfterMovementTick == Long.MAX_VALUE) {
            return readyAfterMovementTick;
        }
        return readyAfterMovementTick + 1L;
    }

    static boolean canRestoreImmediatelyOnAbort(boolean attackAwaitingMovementReset,
                                                 boolean webUseAwaitingMovementReset,
                                                 boolean afterMovementPacketPhase) {
        return !attackAwaitingMovementReset
                && !webUseAwaitingMovementReset
                && !afterMovementPacketPhase;
    }

    static boolean shouldRestoreAfterAbort(boolean switchBackAfterAttack,
                                           boolean sequenceActive,
                                           boolean liveControllerContext,
                                           boolean validOriginalSlot) {
        return switchBackAfterAttack && sequenceActive
                && liveControllerContext && validOriginalSlot;
    }

    static boolean shouldDeferRestoreAfterAbort(boolean restoreRequired,
                                                boolean immediateRestoreSafe) {
        return restoreRequired && !immediateRestoreSafe;
    }

    static boolean shouldScheduleSecondWeb(boolean doubleWebRequested, int webAttempt,
                                           boolean validContext) {
        return doubleWebRequested && webAttempt == 1 && validContext;
    }

    static boolean shouldSchedulePostWebBlock(boolean requested, boolean doubleWebRequested,
                                              BlockPos lastSuccessfulWebPos,
                                              boolean validContext) {
        return requested && doubleWebRequested && lastSuccessfulWebPos != null && validContext;
    }

    static BlockPos updatedSuccessfulWebPos(BlockPos current, WebPlacementPlanner.Plan attemptedPlan,
                                            boolean interactionSent,
                                            boolean interactionSucceeded,
                                            boolean locallyObservedWeb) {
        return interactionSent && interactionSucceeded && locallyObservedWeb
                && attemptedPlan != null
                ? attemptedPlan.webPos().immutable()
                : current;
    }

    static boolean matchesActivePlacementPacket(InteractionHand hand, BlockHitResult actualHit,
                                                WebPlacementPlanner.Plan plan) {
        return hand == InteractionHand.MAIN_HAND && actualHit != null && plan != null
                && actualHit.getBlockPos().equals(plan.intendedHit().getBlockPos())
                && actualHit.getDirection() == plan.intendedHit().getDirection();
    }

    static boolean isWebSupportSafeForAttempt(int webAttempt, BlockPos candidateSupportPos,
                                              BlockPos firstWebAttemptPos,
                                              boolean firstWebServerConfirmed) {
        return webAttempt != 2
                || firstWebAttemptPos == null
                || !firstWebAttemptPos.equals(candidateSupportPos)
                || firstWebServerConfirmed;
    }

    static boolean isCobwebSupportTrusted(boolean candidateSupportIsCobweb,
                                          int webAttempt,
                                          BlockPos candidateSupportPos,
                                          BlockPos firstWebAttemptPos,
                                          boolean firstWebServerConfirmed) {
        return !candidateSupportIsCobweb
                || webAttempt == 2
                && firstWebServerConfirmed
                && firstWebAttemptPos != null
                && firstWebAttemptPos.equals(candidateSupportPos);
    }

    static boolean acknowledgesPrediction(int acknowledgedSequence, int expectedSequence) {
        return expectedSequence >= 0 && acknowledgedSequence >= expectedSequence;
    }

    static boolean waitsForSmartConfirmation(boolean smartMode, boolean interactionSent,
                                              boolean predictionAcknowledged,
                                              boolean locallyObservedWeb,
                                              boolean secureLookingWeb,
                                              int observedMovementPhases,
                                              int consecutiveWebObservations,
                                              int missGraceMovements,
                                              int stableObservations,
                                              boolean waitForAcknowledgementGrace) {
        if (!smartMode || !interactionSent || predictionAcknowledged) {
            return false;
        }
        if (locallyObservedWeb) {
            return secureLookingWeb
                    && (consecutiveWebObservations < Math.max(1, stableObservations)
                    || waitForAcknowledgementGrace
                    && observedMovementPhases < Math.max(1, missGraceMovements));
        }
        return observedMovementPhases < Math.max(1, missGraceMovements);
    }

    private int webInputTimeoutMillis() {
        if (ShieldHelperConfig.get().prioritizeManualHits) {
            return ManualHitPriority.WEB_RETRY_MILLIS;
        }
        return Math.max(WEB_INPUT_TIMEOUT_MILLIS, this.latencyProfile.timeoutMillis());
    }

    private int latencyLeadTicks() {
        return this.latencyCompensationEnabled ? this.latencyProfile.leadTicks() : 0;
    }

    private int maximumSecondWebStartAttempts() {
        return maximumSecondWebStartAttempts(this.latencyProfile);
    }

    static int maximumSecondWebStartAttempts(LatencyCompensation.Profile profile) {
        if (profile == null || profile.pingMillis() <= 0) {
            return MINIMUM_SECOND_WEB_START_ATTEMPTS;
        }
        return Math.max(MINIMUM_SECOND_WEB_START_ATTEMPTS, profile.confirmationMovements());
    }

    static BlockPos recoveryExclusion(WebPlacementPlanner.Plan attemptedPlan,
                                      boolean interactionSent) {
        return interactionSent && attemptedPlan != null ? attemptedPlan.webPos() : null;
    }

    static boolean distinctWebGeometry(WebPlacementPlanner.Plan candidate,
                                       WebPlacementPlanner.Plan previous) {
        if (candidate == null || previous == null) {
            return candidate != previous;
        }
        return !candidate.webPos().equals(previous.webPos())
                || !candidate.intendedHit().getBlockPos().equals(
                previous.intendedHit().getBlockPos()
        )
                || candidate.intendedHit().getDirection()
                != previous.intendedHit().getDirection()
                || candidate.intendedHit().getLocation().distanceToSqr(
                previous.intendedHit().getLocation()
        ) > 1.0E-8D;
    }

    static boolean isPlacementYawStepSafe(double previousStep, double candidateStep,
                                           double mouseStepDegrees) {
        if (!Double.isFinite(previousStep) || !Double.isFinite(candidateStep)
                || !Double.isFinite(mouseStepDegrees) || mouseStepDegrees <= 0.0D) {
            return false;
        }
        if (candidateStep <= 2.0D) {
            return true;
        }
        double minimumDifference = Math.max(0.0002D, mouseStepDegrees * 0.5D);
        return Math.abs(candidateStep - previousStep) >= minimumDifference;
    }

    static double publishedYawStep(double previousPublishedStep,
                                   float previousYaw, float previousPitch,
                                   float currentYaw, float currentPitch) {
        if (!Float.isFinite(previousYaw) || !Float.isFinite(previousPitch)
                || !Float.isFinite(currentYaw) || !Float.isFinite(currentPitch)) {
            return previousPublishedStep;
        }
        // DuplicateRotPlace compares the raw yaw delta carried by Minecraft's
        // movement packets. Do not wrap across +/-180 here: a regular-mode
        // camera turn from 170 to -170 is a raw 340-degree packet delta to
        // Grim even though both directions are only 20 degrees apart.
        // Grim performs this subtraction in float precision before widening it.
        // Mirror that exactly, including at Minecraft's legal unbounded yaws.
        double yawStep = Math.abs((double) (currentYaw - previousYaw));
        double pitchStep = Math.abs((double) (currentPitch - previousPitch));
        return yawStep > 1.0E-7D || pitchStep > 1.0E-7D
                ? yawStep
                : previousPublishedStep;
    }

    private boolean isWebPreparationState() {
        return this.state == State.WAITING_FOR_WEB_INPUT;
    }

    static boolean isPlacementInputState(State state) {
        return state == State.WAITING_FOR_WEB_INPUT
                || state == State.WAITING_FOR_POST_WEB_BLOCK_INPUT;
    }

    private static boolean usesSilentAim(ShieldHelperConfig config) {
        return config.blatantMode || config.superBlatantMode;
    }

    private static int stunDoubleClickDelay(ShieldHelperConfig config) {
        return capStunDoubleClickDelay(delayRange(
                config,
                config.stunningMinDelayMillis,
                config.stunningMaxDelayMillis
        ));
    }

    static int capStunDoubleClickDelay(int sampledDelayMillis) {
        return Math.max(
                0,
                Math.min(
                        ShieldHelperConfig.MAX_STUN_DOUBLE_CLICK_DELAY_MILLIS,
                        sampledDelayMillis
                )
        );
    }

    static boolean usesImmediateFirstAttack(boolean blatantMode, boolean superBlatantMode) {
        return blatantMode || superBlatantMode;
    }

    static boolean shouldSendImmediateFirstSwing(boolean runsInsideInterceptedClick) {
        return !runsInsideInterceptedClick;
    }

    static boolean shouldRunImmediateFirstAttackBeforePhysics(
            State state,
            boolean immediateMode,
            boolean runsInsideInterceptedClick
    ) {
        return state == State.WAITING_TO_ATTACK
                && immediateMode
                && !runsInsideInterceptedClick;
    }

    static boolean shouldRunFirstAttackBeforePhysics(
            State state,
            boolean runsInsideInterceptedClick
    ) {
        return state == State.WAITING_TO_ATTACK && !runsInsideInterceptedClick;
    }

    static boolean canSendImmediateFirstAttack(boolean interceptedInline,
                                               boolean publishedRayReady) {
        return interceptedInline || publishedRayReady;
    }

    static boolean holdsPublishedRotationForImmediateFirst(boolean silentAim,
                                                            boolean interceptedInline) {
        return silentAim && !interceptedInline;
    }

    static boolean refreshesFirstAttackTickStartRange(long sequenceStartMovementTick,
                                                      long currentMovementTick) {
        return currentMovementTick > sequenceStartMovementTick;
    }

    static boolean waitsForAttackMovementBeforeRestore(State state,
                                                       boolean attackResetPending) {
        return state == State.WAITING_TO_RESTORE && attackResetPending;
    }

    static boolean keepsArmedWebPlan(boolean actionReady, boolean currentPlanValid,
                                     boolean armedRotationStillValid) {
        return actionReady && currentPlanValid && armedRotationStillValid;
    }

    private boolean armedWebRotationStillTargetsCurrentHit(LocalPlayer player) {
        if (player == null || this.webPlan == null || this.webSentRotation == null) {
            return false;
        }
        RotationMath.Rotation currentRequiredRotation = RotationMath.toTarget(
                player.getEyePosition(),
                this.webPlan.intendedHit().getLocation()
        );
        return RotationMath.isLookingAt(
                this.webSentRotation.yaw(),
                this.webSentRotation.pitch(),
                currentRequiredRotation,
                WEB_ROTATION_TOLERANCE_DEGREES
        );
    }

    static int releaseSettleMovementTicks() {
        return RELEASE_SETTLE_MOVEMENT_TICKS;
    }

    private static int delayRange(ShieldHelperConfig config, int minimumMillis,
                                  int maximumMillis) {
        return config.superBlatantMode
                ? 0
                : StochasticDelay.gaussianRange(minimumMillis, maximumMillis);
    }

    private static boolean sameWebPlan(WebPlacementPlanner.Plan first,
                                       WebPlacementPlanner.Plan second) {
        if (first == second) {
            return true;
        }
        return first != null && second != null
                && first.webPos().equals(second.webPos())
                && first.intendedHit().getBlockPos().equals(second.intendedHit().getBlockPos())
                && first.intendedHit().getDirection() == second.intendedHit().getDirection()
                && first.intendedHit().getLocation().equals(second.intendedHit().getLocation())
                && first.rotation().equals(second.rotation());
    }

    private boolean canStart(Player player, Entity attackedEntity, ShieldHelperConfig config) {
        if (ShieldHelperStunLiteBridge.isRequested()
                || !hasBaseContext(this.minecraft.player, config)
                || (!usesSilentAim(config) && ShieldHelperRuntime.triggerCooldownTicks > 0)
                || this.gameMode.isDestroying()
                || player != this.minecraft.player
                || !(player instanceof LocalPlayer localPlayer)
                || localPlayer.isPassenger()
                || !(attackedEntity instanceof Player livingTarget)
                || (!isBlocking(livingTarget) && !isUsingShield(livingTarget))
                || !canAttackTarget(localPlayer, livingTarget, config)) {
            return false;
        }

        return usesSilentAim(config) || !config.requireAttackCooldown
                || localPlayer.getAttackStrengthScale(0.0F) * 100.0F
                >= (float) config.minimumAttackStrengthPercent;
    }

    private boolean canRunAttackStage(LocalPlayer attacker, LivingEntity target,
                                      AttackStage stage, int selectedSlot) {
        return stage != null && (stage != AttackStage.FIRST
                || canDisableTargetShieldNow(attacker, target, selectedSlot));
    }

    private boolean canDisableTargetShieldInSlot(LocalPlayer attacker, LivingEntity target,
                                                  int axeSlot) {
        return attacker != null && Inventory.isHotbarSlot(axeSlot)
                && canDisableTargetShield(
                attacker,
                target,
                attacker.getInventory().getItem(axeSlot)
        );
    }

    private boolean canDisableTargetShieldNow(LocalPlayer attacker, LivingEntity target,
                                               int axeSlot) {
        if (attacker == null || !Inventory.isHotbarSlot(axeSlot)
                || attacker.getInventory().getSelectedSlot() != axeSlot
                || !(attacker.getSecondsToDisableBlocking() > 0.0F)) {
            return false;
        }
        return canDisableTargetShield(
                attacker,
                target,
                attacker.getInventory().getItem(axeSlot)
        );
    }

    private static boolean canDisableTargetShield(LocalPlayer attacker, LivingEntity target,
                                                   ItemStack axeStack) {
        // All attack dispatch paths require vanilla's active blocking stack,
        // never just the observed intention to raise a shield.
        return canDisableShieldStack(attacker, target, axeStack,
                target == null ? null : target.getItemBlockingWith());
    }

    private static boolean canDisableRaisingShield(LocalPlayer attacker, LivingEntity target,
                                                   ItemStack axeStack) {
        // Prospective eligibility is only used to buffer/revalidate a click.
        return isUsingShield(target)
                && canDisableShieldStack(attacker, target, axeStack, target.getUseItem());
    }

    private static boolean canDisableShieldStack(LocalPlayer attacker, LivingEntity target,
                                                 ItemStack axeStack, ItemStack blockingStack) {
        if (attacker == null || attacker.isSpectator()
                || !(target instanceof Player targetPlayer)
                || axeStack == null || axeStack.isEmpty() || !axeStack.is(ItemTags.AXES)
                || !targetPlayer.isAttackable() || targetPlayer.isSpectator()
                || targetPlayer.isCreative()
                || targetPlayer.isInvulnerable() || targetPlayer.getAbilities().invulnerable
                || !attacker.canHarmPlayer(targetPlayer)) {
            return false;
        }

        Weapon weapon = axeStack.get(DataComponents.WEAPON);
        BlocksAttacks blocksAttacks = blockingStack == null
                ? null
                : blockingStack.get(DataComponents.BLOCKS_ATTACKS);
        if (weapon == null || blockingStack == null || !blockingStack.is(Items.SHIELD)
                || blocksAttacks == null || !producesShieldDisableCooldown(
                weapon.disableBlockingForSeconds(),
                blocksAttacks.disableCooldownScale()
        )) {
            return false;
        }

        double attackAngle = horizontalShieldAttackAngle(
                attacker.position(),
                targetPlayer.position(),
                targetPlayer.getYHeadRot()
        );
        if (!Double.isFinite(attackAngle)) {
            return false;
        }

        try {
            DamageSource attackSource = axeStack.getDamageSource(
                    attacker,
                    () -> attacker.damageSources().playerAttack(attacker)
            );
            if (attackSource.is(DamageTypeTags.IS_PROJECTILE)
                    || blocksAttacks.bypassedBy()
                    .map(types -> types.contains(attackSource.typeHolder()))
                    .orElse(false)) {
                return false;
            }
            float blockedDamage = blocksAttacks.resolveBlockedDamage(
                    attackSource,
                    1.0F,
                    attackAngle
            );
            return Float.isFinite(blockedDamage) && blockedDamage > 0.0F;
        } catch (RuntimeException ignored) {
            // Custom components or registries that cannot reproduce the server's
            // blocking decision are not safe enough to start an automated hit.
            return false;
        }
    }

    static boolean producesShieldDisableCooldown(float weaponSeconds, float cooldownScale) {
        if (!Float.isFinite(weaponSeconds) || !Float.isFinite(cooldownScale)
                || weaponSeconds <= 0.0F || cooldownScale <= 0.0F) {
            return false;
        }
        float scaledSeconds = weaponSeconds * cooldownScale;
        float ticks = scaledSeconds * 20.0F;
        return Float.isFinite(scaledSeconds) && Float.isFinite(ticks)
                && Math.round(ticks) > 0;
    }

    static double horizontalShieldAttackAngle(Vec3 attackerPosition, Vec3 targetPosition,
                                              float targetHeadYaw) {
        if (!isFinitePosition(attackerPosition) || !isFinitePosition(targetPosition)
                || !Float.isFinite(targetHeadYaw)) {
            return Double.NaN;
        }
        double horizontalX = attackerPosition.x - targetPosition.x;
        double horizontalZ = attackerPosition.z - targetPosition.z;
        double lengthSquared = horizontalX * horizontalX + horizontalZ * horizontalZ;
        if (!Double.isFinite(lengthSquared) || lengthSquared <= 1.0E-12D) {
            return Double.NaN;
        }
        double inverseLength = 1.0D / Math.sqrt(lengthSquared);
        Vec3 targetView = Vec3.directionFromRotation(0.0F, targetHeadYaw);
        double dot = horizontalX * inverseLength * targetView.x
                + horizontalZ * inverseLength * targetView.z;
        if (!Double.isFinite(dot)) {
            return Double.NaN;
        }
        return Math.acos(Math.max(-1.0D, Math.min(1.0D, dot)));
    }

    private static boolean isFinitePosition(Vec3 position) {
        return position != null && Double.isFinite(position.x)
                && Double.isFinite(position.y) && Double.isFinite(position.z);
    }

    private boolean hasBaseContext(LocalPlayer player, ShieldHelperConfig config) {
        return config.enabled
                && ShieldHelperSafety.isActionAllowed(this.minecraft, config)
                && this.minecraft.screen == null
                && this.minecraft.player != null
                && this.minecraft.level != null
                && this.minecraft.gameMode == this.gameMode
                && player == this.minecraft.player
                && this.minecraft.getCameraEntity() == player;
    }

    private boolean canContinue(LocalPlayer player, LivingEntity livingTarget,
                                 ShieldHelperConfig config) {
        return hasBaseContext(player, config)
                && !this.gameMode.isDestroying()
                && !player.isPassenger()
                && livingTarget != null
                && !livingTarget.isRemoved()
                && livingTarget.isAlive()
                && canAttackTarget(player, livingTarget, config);
    }

    private boolean canContinueForWeb(LocalPlayer player, LivingEntity livingTarget,
                                      ShieldHelperConfig config) {
        return canContinue(player, livingTarget, config);
    }

    private boolean canAttackTarget(LocalPlayer player, Entity attackedEntity,
                                    ShieldHelperConfig config) {
        return player != null && attackedEntity != null
                && attackedEntity != player
                && !attackedEntity.isRemoved()
                && attackedEntity.isAlive()
                && attackedEntity.level() == this.minecraft.level
                && isWithinEntityReach(player, attackedEntity, config);
    }

    private boolean isWithinEntityReach(LocalPlayer player, Entity attackedEntity,
                                        ShieldHelperConfig config) {
        double maxDistance = attackReach(player, config);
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

    private static boolean isUsingShield(LivingEntity entity) {
        return entity != null && entity.isUsingItem() && entity.getUseItem().is(Items.SHIELD)
                && entity.getUseItem().get(DataComponents.BLOCKS_ATTACKS) != null;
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
            if (hasMovementAffectingMainHandModifiers(stack)) {
                continue;
            }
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
                && player.getInventory().getItem(slot).getItem() == expectedItem
                && !hasMovementAffectingMainHandModifiers(player.getInventory().getItem(slot));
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

    private static int countHotbarCobwebs(LocalPlayer player) {
        if (player == null) {
            return 0;
        }

        int count = 0;
        for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.is(Items.COBWEB)) {
                count = Math.addExact(count, stack.getCount());
            }
        }
        return count;
    }

    private static boolean isCobwebInSlot(LocalPlayer player, int slot) {
        return player != null && Inventory.isHotbarSlot(slot)
                && player.getInventory().getItem(slot).is(Items.COBWEB)
                && !hasMovementAffectingMainHandModifiers(player.getInventory().getItem(slot));
    }

    private int findHotbarPostWebBlock(LocalPlayer player, WebPlacementPlanner.Plan plan) {
        if (player == null || plan == null) {
            return Inventory.NOT_FOUND_INDEX;
        }
        int selectedSlot = player.getInventory().getSelectedSlot();
        if (isPostWebBlockInSlot(player, selectedSlot, plan)) {
            return selectedSlot;
        }
        for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
            if (isPostWebBlockInSlot(player, slot, plan)) {
                return slot;
            }
        }
        return Inventory.NOT_FOUND_INDEX;
    }

    private boolean isPostWebBlockInSlot(LocalPlayer player, int slot,
                                         WebPlacementPlanner.Plan plan) {
        if (player == null || this.minecraft.level == null || plan == null
                || !Inventory.isHotbarSlot(slot)) {
            return false;
        }
        ItemStack stack = player.getInventory().getItem(slot);
        return postWebPlacementState(player, stack, plan) != null;
    }

    private BlockState postWebPlacementState(LocalPlayer player, ItemStack stack,
                                             WebPlacementPlanner.Plan plan) {
        if (player == null || this.minecraft.level == null || stack == null || stack.isEmpty()
                || plan == null || !(stack.getItem() instanceof BlockItem blockItem)
                || !isPlainBarrierBlockItem(stack)
                || player.getCooldowns().isOnCooldown(stack)
                || !stack.getOrDefault(
                DataComponents.BLOCK_STATE,
                BlockItemStateProperties.EMPTY
        ).isEmpty()) {
            return null;
        }

        BlockPlaceContext context = blockItem.updatePlacementContext(new BlockPlaceContext(
                player,
                InteractionHand.MAIN_HAND,
                stack,
                plan.intendedHit()
        ));
        if (context == null || !context.canPlace()
                || !plan.webPos().equals(context.getClickedPos())) {
            return null;
        }
        BlockState placementState = blockItem.getBlock().getStateForPlacement(context);
        if (placementState == null || placementState.getBlock() != blockItem.getBlock()
                || placementState.canBeReplaced() || placementState.hasBlockEntity()
                || !placementState.getFluidState().isEmpty()
                || !placementState.isCollisionShapeFullBlock(
                this.minecraft.level,
                plan.webPos()
        ) || !placementState.canSurvive(this.minecraft.level, plan.webPos())
                || !this.minecraft.level.isUnobstructed(
                placementState,
                plan.webPos(),
                CollisionContext.placementContext(player)
        )) {
            return null;
        }
        return placementState;
    }

    static boolean isPlainBarrierBlockItem(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof BlockItem blockItem)) {
            return false;
        }
        return stack.getItem().getClass() == BlockItem.class
                && !(blockItem.getBlock() instanceof FallingBlock)
                && blockItem.getBlock() != Blocks.COBWEB
                && !hasMovementAffectingMainHandModifiers(stack);
    }

    static boolean hasMovementAffectingMainHandModifiers(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        boolean[] unsafe = {false};
        // ItemStack's enumerator includes both the attribute-modifiers component
        // and enchantment-provided modifiers. Reading the component alone misses
        // custom movement/gravity enchantments used by some servers.
        try {
            stack.forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
                if (isMovementAffectingAttribute(attribute)) {
                    unsafe[0] = true;
                }
            });
        } catch (RuntimeException ignored) {
            // A custom modifier that cannot be enumerated reliably is unsafe to
            // swap post-physics; fail closed instead of risking desynchronization.
            return true;
        }
        return unsafe[0];
    }

    static boolean isMovementAffectingAttribute(Holder<Attribute> attribute) {
        if (attribute == null) {
            return true;
        }
        return attribute.unwrapKey()
                .map(key -> !"minecraft".equals(key.identifier().getNamespace())
                        || isMovementAffectingAttributePath(key.identifier().getPath()))
                // A direct/unregistered attribute cannot be mirrored reliably by
                // the server, so treating it as unsafe is the conservative choice.
                .orElse(true);
    }

    static boolean isMovementAffectingAttributePath(String path) {
        return path == null || MOVEMENT_AFFECTING_ATTRIBUTE_PATHS.contains(path)
                || !KNOWN_NON_MOVEMENT_ATTRIBUTE_PATHS.contains(path);
    }

    private static BlockPos targetFeetBlock(LivingEntity target) {
        if (target == null) {
            return null;
        }
        Vec3 trackedFeet = TargetMotionTracker.snapshot(target).feetPosition();
        return BlockPos.containing(trackedFeet.x, trackedFeet.y, trackedFeet.z);
    }

    private void armFastStunRotation() {
        if (this.serverRotationKnown) {
            SilentRotation.set(this.lastKnownServerYaw, this.lastKnownServerPitch, this);
        }
    }

    private void primeFastStunRotation(LocalPlayer player, ShieldHelperConfig config) {
        if (this.state != State.WAITING_TO_STUN || player == null || this.target == null
                || !usesSilentAim(config)) {
            return;
        }
        RotationMath.Rotation visibleRotation = new RotationMath.Rotation(
                player.getYRot(),
                player.getXRot()
        );
        RotationMath.Rotation targetRotation = this.firstAttackRunsInsideInterceptedClick
                || rotationIntersectsTarget(
                player.getEyePosition(),
                this.target.getBoundingBox(),
                visibleRotation,
                attackReach(player, config)
        )
                ? visibleRotation
                : RotationMath.toTarget(
                player.getEyePosition(),
                this.target.getBoundingBox().getCenter()
        );
        float currentYaw = this.serverRotationKnown ? this.lastKnownServerYaw : player.getYRot();
        float currentPitch = this.serverRotationKnown ? this.lastKnownServerPitch : player.getXRot();
        RotationMath.Rotation rotation = RotationMath.stepToward(
                currentYaw,
                currentPitch,
                targetRotation,
                this.minecraft.options.sensitivity().get(),
                config.superBlatantMode ? 180.0F : MAX_WEB_YAW_STEP_DEGREES,
                config.superBlatantMode ? 180.0F : MAX_WEB_PITCH_STEP_DEGREES
        );
        if (rotation != null) {
            SilentRotation.set(rotation.yaw(), rotation.pitch(), this);
        }
    }

    private void prepareFastStunMovementInternal(LocalPlayer player) {
        if ((this.state != State.WAITING_TO_STUN
                && !this.attackAwaitingMovementReset
                && !this.webUseAwaitingMovementReset)
                || player == null || player.input == null
                || player.isPassenger() || player.input.keyPresses == null
                || !SilentRotation.ownedBy(this)) {
            return;
        }
        // ClientInput.tick() has already polled fresh keys for this tick. If a
        // prior cleanup hook was skipped, only discard its bookkeeping; restoring
        // those older values here would overwrite the fresh poll.
        discardFastStunInput();
        ClientInputAccessor inputAccessor = (ClientInputAccessor) player.input;
        Input originalInput = player.input.keyPresses;
        Vec2 originalMoveVector = inputAccessor.shieldhelper$getMoveVector();
        RotationMath.CorrectedMovement corrected = RotationMath.correctMovement(
                originalInput,
                originalMoveVector,
                player.getYRot(),
                SilentRotation.targetYaw(this)
        );
        this.fastStunOriginalInput = originalInput;
        this.fastStunOriginalMoveVector = originalMoveVector;
        player.input.keyPresses = corrected.input();
        inputAccessor.shieldhelper$setMoveVector(corrected.moveVector());
    }

    private void restoreFastStunMovementInternal(LocalPlayer player) {
        // Keep the corrected values as the canonical input for the completed
        // tick. Vanilla reads the previous input before ClientInput.tick() on the
        // next aiStep, then the keyboard poll overwrites it. Restoring the user's
        // uncorrected strafe here caused a one-tick Simulation mismatch.
        discardFastStunInput();
        if (!preservesSilentRotationAtTickEnd(this.state)) {
            SilentRotation.stop(this);
        }
    }

    private void discardFastStunInput() {
        this.fastStunOriginalInput = null;
        this.fastStunOriginalMoveVector = null;
    }

    static boolean preservesSilentRotationAtTickEnd(State state) {
        return state == State.WAITING_TO_STUN
                || state == State.WAITING_FOR_ATTACK_INPUT
                || isPlacementInputState(state);
    }

    private void captureServerRotation(LocalPlayer player) {
        if (player != null && Float.isFinite(player.getYRot()) && Float.isFinite(player.getXRot())) {
            this.previousPublishedEyePosition = this.lastPublishedEyePosition;
            this.lastPublishedEyePosition = player.getEyePosition();
            if (this.serverRotationKnown) {
                this.lastPublishedYawStep = publishedYawStep(
                        this.lastPublishedYawStep,
                        this.lastKnownServerYaw,
                        this.lastKnownServerPitch,
                        player.getYRot(),
                        player.getXRot()
                );
            }
            this.lastKnownServerYaw = player.getYRot();
            this.lastKnownServerPitch = player.getXRot();
            this.serverRotationKnown = true;
            if (isPlacementInputState(this.state) && this.webRotationReady) {
                // This is the yaw delta Grim retains for the placement that is
                // armed immediately after this movement phase. If no rotation
                // packet was needed, retain the previous published delta.
                this.preparedWebYawStep = this.lastPublishedYawStep;
            }
        }
    }

    private double attackReach(LocalPlayer player, ShieldHelperConfig config) {
        if (player == null || config == null) {
            return 0.0D;
        }
        AttackRange startRange = this.sequencePlayer == player
                ? this.attackTickStartRange
                : player.getMainHandItem().get(DataComponents.ATTACK_RANGE);
        AttackRange currentRange = player.getMainHandItem().get(DataComponents.ATTACK_RANGE);
        return conservativeAttackReach(
                player.entityInteractionRange(),
                config.disableDistanceBlocks,
                startRange == null ? Double.NaN : startRange.maxReach(),
                currentRange == null ? Double.NaN : currentRange.maxReach()
        );
    }

    static double conservativeAttackReach(double entityInteractionRange,
                                          double configuredRange,
                                          double startItemMaximumRange,
                                          double currentItemMaximumRange) {
        if (!Double.isFinite(entityInteractionRange) || !Double.isFinite(configuredRange)) {
            return 0.0D;
        }
        double maximum = Math.min(entityInteractionRange, configuredRange);
        if (Double.isFinite(startItemMaximumRange)) {
            maximum = Math.min(maximum, startItemMaximumRange);
        }
        if (Double.isFinite(currentItemMaximumRange)) {
            maximum = Math.min(maximum, currentItemMaximumRange);
        }
        return Math.max(0.0D, maximum - 0.05D);
    }

    private void captureAttackTickStartRange(LocalPlayer player) {
        this.attackTickStartRange = player == null
                ? null
                : player.getMainHandItem().get(DataComponents.ATTACK_RANGE);
    }

    static boolean rotationIntersectsTarget(Vec3 eyePosition, AABB targetBox,
                                             RotationMath.Rotation rotation,
                                             double reach) {
        if (eyePosition == null || targetBox == null || rotation == null
                || targetBox.hasNaN() || !Double.isFinite(reach) || reach <= 0.0D
                || !Float.isFinite(rotation.yaw()) || !Float.isFinite(rotation.pitch())) {
            return false;
        }
        AABB strictBox = targetBox.inflate(1.0E-4D);
        if (strictBox.contains(eyePosition)) {
            return true;
        }
        Vec3 direction = Vec3.directionFromRotation(rotation.pitch(), rotation.yaw());
        Vec3 rayEnd = eyePosition.add(direction.scale(reach));
        return strictBox.clip(eyePosition, rayEnd).isPresent();
    }

    private boolean attackRayReachesTarget(LocalPlayer player, Vec3 eyePosition,
                                            AABB targetBox,
                                            RotationMath.Rotation rotation,
                                            double reach) {
        if (this.minecraft.level == null || player == null || eyePosition == null
                || targetBox == null || rotation == null || targetBox.hasNaN()
                || !isFinitePosition(eyePosition) || !Double.isFinite(reach)
                || reach <= 0.0D || !Float.isFinite(rotation.yaw())
                || !Float.isFinite(rotation.pitch())) {
            return false;
        }

        Vec3 direction = Vec3.directionFromRotation(rotation.pitch(), rotation.yaw());
        Vec3 rayEnd = eyePosition.add(direction.scale(reach));
        Vec3 entityHit = targetBox.contains(eyePosition)
                ? eyePosition
                : targetBox.clip(eyePosition, rayEnd).orElse(null);
        if (entityHit == null || !isFinitePosition(entityHit)) {
            return false;
        }

        try {
            BlockHitResult blockHit = this.minecraft.level.clip(new ClipContext(
                    eyePosition,
                    rayEnd,
                    ClipContext.Block.OUTLINE,
                    ClipContext.Fluid.NONE,
                    player
            ));
            return entityHitPrecedesBlockHit(eyePosition, entityHit, blockHit);
        } catch (RuntimeException ignored) {
            // A custom block whose outline cannot be reproduced is not safe enough
            // for a generated entity attack.
            return false;
        }
    }

    static boolean entityHitPrecedesBlockHit(Vec3 eyePosition, Vec3 entityHit,
                                              BlockHitResult blockHit) {
        if (!isFinitePosition(eyePosition) || !isFinitePosition(entityHit)
                || blockHit == null) {
            return false;
        }
        if (blockHit.getType() == HitResult.Type.MISS) {
            return true;
        }
        if (blockHit.getType() != HitResult.Type.BLOCK
                || !isFinitePosition(blockHit.getLocation())) {
            return false;
        }

        double entityDistance = eyePosition.distanceToSqr(entityHit);
        double blockDistance = eyePosition.distanceToSqr(blockHit.getLocation());
        return Double.isFinite(entityDistance) && Double.isFinite(blockDistance)
                && entityDistance < blockDistance;
    }

    static boolean currentVisibleAttackRayIsSafe(boolean silentAim,
                                                  Vec3 publishedEyePosition,
                                                  AABB targetBox,
                                                  RotationMath.Rotation visibleRotation,
                                                  double reach) {
        // Grim queues an attack until the following movement update. In Regular
        // mode that update carries the live camera rotation, which can change
        // after the previously synchronized look. Silent modes keep publishing
        // their owned rotation, so the visible camera is intentionally irrelevant.
        return silentAim || rotationIntersectsTarget(
                publishedEyePosition,
                targetBox,
                visibleRotation,
                reach
        );
    }

    private boolean selectSlot(LocalPlayer player, int slot) {
        if (this.unexpectedMovementInvalidationPending
                || player == null || !Inventory.isHotbarSlot(slot)) {
            return false;
        }
        if (hasMovementAffectingMainHandModifiers(player.getInventory().getItem(slot))) {
            return false;
        }
        if (player.getInventory().getSelectedSlot() == slot) {
            this.lastAutomaticSlot = slot;
            return true;
        }

        try {
            long generation = this.movementInvalidationGeneration;
            player.getInventory().setSelectedSlot(slot);
            if (!actionContinuationAllowed(generation)) {
                return false;
            }
            this.ensureHasSentCarriedItem.run();
            boolean selected = actionContinuationAllowed(generation)
                    && player.getInventory().getSelectedSlot() == slot;
            if (selected) {
                this.lastAutomaticSlot = slot;
            }
            return selected;
        } catch (RuntimeException exception) {
            ShieldHelperMod.LOGGER.warn("Shield Helper failed to switch hotbar slot.", exception);
            return false;
        }
    }

    private boolean attack(LocalPlayer player, Entity attackedEntity) {
        if (interactionExpired(System.nanoTime())) {
            abortSequence();
            return false;
        }
        // Send exactly one entity attack. Queueing another attack-key click can
        // make vanilla start digging the visible block in this same tick.
        this.attackAwaitingMovementReset = true;
        this.attackPacketSentThisAction = false;
        this.attackSwingSentThisAction = false;
        this.syntheticAttack = true;
        long generation = this.movementInvalidationGeneration;
        try {
            this.gameMode.attack(player, attackedEntity);
        } catch (RuntimeException exception) {
            if (!this.unexpectedMovementInvalidationPending
                    && shouldSwingAfterAttackFailure(
                    this.attackPacketSentThisAction,
                    this.attackSwingSentThisAction
            )) {
                try {
                    player.swing(InteractionHand.MAIN_HAND);
                } catch (RuntimeException swingException) {
                    exception.addSuppressed(swingException);
                }
            }
            throw exception;
        } finally {
            this.syntheticAttack = false;
        }
        return actionContinuationAllowed(generation);
    }

    private boolean actionContinuationAllowed(long generation) {
        return actionContinuationAllowed(
                this.unexpectedMovementInvalidationPending,
                generation,
                this.movementInvalidationGeneration
        );
    }

    static boolean actionContinuationAllowed(boolean invalidationPending,
                                             long actionGeneration,
                                             long currentGeneration) {
        return !invalidationPending && actionGeneration == currentGeneration;
    }

    private boolean sendAttackSwing(LocalPlayer player) {
        long generation = this.movementInvalidationGeneration;
        player.swing(InteractionHand.MAIN_HAND);
        return actionContinuationAllowed(generation);
    }

    private void sendMissingAttackSwing(LocalPlayer player,
                                        RuntimeException failure) {
        if (this.unexpectedMovementInvalidationPending || !shouldSwingAfterAttackFailure(
                this.attackPacketSentThisAction,
                this.attackSwingSentThisAction
        ) || player == null) {
            return;
        }
        try {
            player.swing(InteractionHand.MAIN_HAND);
        } catch (RuntimeException swingException) {
            failure.addSuppressed(swingException);
        }
    }

    public static void repairMissingOuterAttackSwing(Minecraft client,
                                                     LocalPlayer player,
                                                     RuntimeException failure) {
        ShieldSequenceController controller = activeController;
        if (controller == null || failure == null || !shouldRepairOuterAttackSwing(
                controller.minecraft == client,
                controller.minecraft.player == player,
                controller.attackPacketSentThisAction,
                controller.attackSwingSentThisAction
        )) {
            return;
        }
        controller.sendMissingAttackSwing(player, failure);
    }

    static boolean shouldRepairOuterAttackSwing(boolean matchingClient,
                                                boolean matchingPlayer,
                                                boolean attackPacketSent,
                                                boolean swingPacketSent) {
        return matchingClient && matchingPlayer
                && shouldSwingAfterAttackFailure(attackPacketSent, swingPacketSent);
    }

    static boolean shouldSwingAfterAttackFailure(boolean attackPacketSent,
                                                 boolean swingPacketSent) {
        return attackPacketSent && !swingPacketSent;
    }

    private void abortSequence() {
        if (this.state == State.WAITING_FOR_SHIELD) {
            // No action/slot change was made while observing the raise.
            finishSequence();
            return;
        }
        LocalPlayer currentPlayer = this.minecraft.player;
        if (this.unexpectedMovementInvalidationPending) {
            if (activeController == this
                    && this.state == State.WAITING_TO_RESTORE
                    && currentPlayer != null && currentPlayer == this.sequencePlayer) {
                return;
            }
            this.unexpectedMovementInvalidationPending = false;
            finishSequence();
            return;
        }
        if (this.abortRestorePending) {
            if (hasLiveAbortRestoreContext(currentPlayer)) {
                return;
            }
            this.abortRestorePending = false;
            finishSequence();
            return;
        }

        boolean liveRestoreContext = hasLiveAbortRestoreContext(currentPlayer);
        boolean restoreRequired = shouldRestoreAfterAbort(
                ShieldHelperConfig.get().switchBackAfterAttack,
                this.state != State.IDLE,
                liveRestoreContext,
                Inventory.isHotbarSlot(this.originalSlot)
        );
        boolean immediateRestoreSafe = canRestoreImmediatelyOnAbort(
                this.attackAwaitingMovementReset,
                this.webUseAwaitingMovementReset,
                this.inAfterMovementPacketPhase
        );
        if (shouldDeferRestoreAfterAbort(restoreRequired, immediateRestoreSafe)) {
            deferRestoreAfterAbort();
            return;
        }
        if (restoreRequired) {
            // Aborting is the common exit (the target dies, leaves reach, or a web
            // times out). Honour the same switch-back preference as completion.
            selectSlot(currentPlayer, this.originalSlot);
            if (this.unexpectedMovementInvalidationPending) {
                return;
            }
        }
        finishSequence();
    }

    private boolean hasLiveAbortRestoreContext(LocalPlayer currentPlayer) {
        return activeController == this
                && this.minecraft.gameMode == this.gameMode
                && this.minecraft.level != null
                && currentPlayer != null
                && currentPlayer == this.minecraft.player
                && currentPlayer == this.sequencePlayer
                && currentPlayer.connection != null
                && currentPlayer.connection.hasClientLoaded()
                && currentPlayer.level() == this.minecraft.level
                && this.target != null
                && this.target.level() == this.minecraft.level;
    }

    private void deferRestoreAfterAbort() {
        // Mark the deferral before clearing callback owners so any nested cleanup
        // sees an already-owned restore instead of scheduling another transition.
        this.abortRestorePending = true;
        this.movementInvalidationGeneration++;
        VanillaWebInteraction.stop(this);
        clearAttackAim();
        this.webPlan = null;
        this.webRotationReady = false;
        this.restoreSlot = this.originalSlot;
        transitionAfterMovement(State.WAITING_TO_RESTORE, 0, System.nanoTime());
    }

    private void finishSequence() {
        boolean deferFastStunCleanup = activeController == this
                && (this.fastStunOriginalInput != null
                || this.fastStunOriginalMoveVector != null);
        if (!deferFastStunCleanup) {
            restoreFastStunMovementInternal(this.sequencePlayer);
        }
        VanillaWebInteraction.stop(this);
        if (!deferFastStunCleanup) {
            SilentRotation.stop(this);
        }
        this.state = State.IDLE;
        this.pendingShieldClick = null;
        this.lastAutomaticSlot = Inventory.NOT_FOUND_INDEX;
        this.lastUseMovementTick = Long.MIN_VALUE;
        this.priorityStunDeadlineNanos = 0L;
        this.manualInputRestorePending = false;
        this.sneakOnDisableRequested = false;
        this.readyAtNanos = 0L;
        this.readyAfterMovementTick = 0L;
        this.sequencePlayer = null;
        this.target = null;
        this.originalSlot = Inventory.NOT_FOUND_INDEX;
        this.originalItem = null;
        this.attackTickStartRange = null;
        this.firstAttackStartMovementTick = 0L;
        this.restoreSlot = Inventory.NOT_FOUND_INDEX;
        this.webSlot = Inventory.NOT_FOUND_INDEX;
        this.webPlan = null;
        this.webSentRotation = null;
        this.preparedWebYawStep = 0.0D;
        this.webRotationReady = false;
        this.webReplanUsed = false;
        this.webUseAwaitingMovementReset = false;
        this.attackStage = null;
        this.attackSlot = Inventory.NOT_FOUND_INDEX;
        this.attackSentRotation = null;
        this.attackRotationReady = false;
        this.previousPublishedEyePosition = null;
        this.lastPublishedEyePosition = null;
        if (!deferFastStunCleanup) {
            this.fastStunOriginalInput = null;
            this.fastStunOriginalMoveVector = null;
        }
        this.doubleWebRequested = false;
        this.smartDoubleWebRequested = false;
        this.postWebBlockRequested = false;
        this.minimumWebReserve = 0;
        this.webAttempt = 0;
        this.secondWebStartAttempts = 0;
        this.firstWebInteractionSent = false;
        this.smartWebObservationMovements = 0;
        this.smartWebConsecutiveObservations = 0;
        this.latencyCompensationEnabled = false;
        this.latencyProfile = LatencyCompensation.profile(0, 0, 0);
        this.webPacketSentThisAction = false;
        this.webPacketSequenceThisAction = -1;
        this.attackPacketSentThisAction = false;
        this.attackSwingSentThisAction = false;
        this.unexpectedMovementInvalidationPending = false;
        this.abortRestorePending = false;
        this.firstWebPredictionSequence = -1;
        this.firstWebPredictionAcknowledged = false;
        this.firstWebServerConfirmed = false;
        this.attackAwaitingMovementReset = false;
        this.suppressNextOuterAttackSwing = false;
        this.allowNextOuterAttackSwing = false;
        this.firstAttackRunsInsideInterceptedClick = false;
        this.webTrackedTargetFeet = null;
        this.firstWebAttemptPos = null;
        this.recoveryExcludedWebPos = null;
        this.lastSuccessfulWebPos = null;
        this.postWebBlockAnchor = null;
        this.webNotBeforeNanos = 0L;
        this.webSlotReadyAfterMovementTick = 0L;
    }

    private record PendingShieldClick(LocalPlayer player, LivingEntity target, int originalSlot,
                                      ItemStack originalStack, InteractionHand shieldHand,
                                      ItemStack shieldStack, PendingShieldRaise timing) {
    }

    enum State {
        IDLE,
        WAITING_FOR_SHIELD,
        WAITING_TO_RELEASE_USE,
        WAITING_TO_SWAP,
        WAITING_TO_ATTACK,
        WAITING_TO_STUN,
        WAITING_FOR_ATTACK_INPUT,
        WAITING_TO_BEGIN_WEB_AFTER_MOVEMENT,
        WAITING_FOR_SECOND_WEB_AFTER_MOVEMENT,
        WAITING_FOR_WEB_INPUT,
        WAITING_TO_BEGIN_POST_WEB_BLOCK_AFTER_MOVEMENT,
        WAITING_FOR_POST_WEB_BLOCK_INPUT,
        WAITING_TO_RESTORE
    }

    private enum AttackStage {
        FIRST,
        STUN
    }
}
