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
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MaceItem;
import net.minecraft.world.item.component.AttackRange;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.Vec2;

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

    private State state = State.IDLE;
    private long readyAtNanos;
    private long movementTick;
    private long readyAfterMovementTick;
    private boolean syntheticAttack;
    private boolean suppressNextOuterAttackSwing;
    private boolean allowNextOuterAttackSwing;
    private boolean attackAwaitingMovementReset;
    private boolean firstAttackRunsInsideInterceptedClick;
    private AttackStage attackStage;
    private int attackSlot = Inventory.NOT_FOUND_INDEX;
    private RotationMath.Rotation attackSentRotation;
    private boolean attackRotationReady;
    private Vec3 lastPublishedEyePosition;
    private Input fastStunOriginalInput;
    private Vec2 fastStunOriginalMoveVector;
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
    private int webPacketSequenceThisAction = -1;
    private int firstWebPredictionSequence = -1;
    private boolean firstWebPredictionAcknowledged;
    private boolean firstWebServerConfirmed;
    private boolean inAfterMovementPacketPhase;
    private BlockPos webTrackedTargetFeet;
    private BlockPos firstWebAttemptPos;
    private BlockPos recoveryExcludedWebPos;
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
    }

    public boolean handleAttack(Player player, Entity attackedEntity) {
        if (this.syntheticAttack) {
            return false;
        }

        activate();
        if (this.state != State.IDLE) {
            // Minecraft.startAttack swings even when its nested gameMode.attack
            // invocation is cancelled. Do not let a second user click inject a
            // standalone animation into an active generated sequence.
            this.suppressNextOuterAttackSwing = true;
            this.allowNextOuterAttackSwing = false;
            return true;
        }

        ShieldHelperConfig config = ShieldHelperConfig.get();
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

        if (!usesSilentAim(config) && config.missPercentage > 0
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

    public static boolean consumeSuppressedOuterAttackSwing(Minecraft client) {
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

    public static void prepareFastStunMovement(LocalPlayer player) {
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
            ShieldHelperConfig config = ShieldHelperConfig.get();
            boolean immediateFirstAttack = usesImmediateFirstAttack(
                    config.blatantMode,
                    config.superBlatantMode
            );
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
            } else if (shouldRunImmediateFirstAttackBeforePhysics(
                    controller.state,
                    immediateFirstAttack,
                    controller.firstAttackRunsInsideInterceptedClick
            ) && transitionReady(
                    false,
                    now,
                    controller.readyAtNanos,
                    controller.movementTick,
                    controller.readyAfterMovementTick
            )) {
                // A deferred aggressive first hit (for example after releasing use
                // or waiting on a configured delay) must still run before physics.
                // Running it from tickActive would put the attack packet before a
                // movement whose local 0.6 attack slowdown had already missed it.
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
                    || controller.state == State.WAITING_FOR_WEB_INPUT) {
                // Every generated interaction runs before local physics. Entity
                // attacks then apply their 0.6 slowdown to the same movement Grim
                // receives, while block placement ray checks use the exact eye
                // position already published to the server on the prior tick.
                RotationMath.Rotation completedWebRotation =
                        controller.state == State.WAITING_FOR_WEB_INPUT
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

    public static boolean blocksManualUse(Minecraft client) {
        ShieldSequenceController controller = activeController;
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
            onOutboundUseItemOn(useItemOnPacket.getSequence(), useItemOnPacket.getHitResult());
        }
        if (packet instanceof ServerboundAttackPacket) {
            onOutboundEntityAttack();
        }
        if (packet instanceof ServerboundSwingPacket swingPacket
                && swingPacket.getHand() == InteractionHand.MAIN_HAND) {
            onOutboundMainHandSwing();
        }
    }

    public static void onOutboundUseItemOn(int sequence, BlockHitResult hitResult) {
        PredictedSupportTracker.onPlacement(
                Minecraft.getInstance().player,
                sequence,
                hitResult
        );
        PlacementRotationTracker.onBlockPlacement(Minecraft.getInstance().player);
        ShieldSequenceController controller = activeController;
        if (controller == null || controller.state != State.WAITING_FOR_WEB_INPUT
                || controller.webPlan == null || !controller.webUseAwaitingMovementReset) {
            return;
        }
        controller.webPacketSentThisAction = true;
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

        try {
            ShieldHelperConfig config = ShieldHelperConfig.get();
            LocalPlayer player = this.minecraft.player;
            if (!hasBaseContext(player, config)) {
                abortSequence();
                return;
            }

            long now = System.nanoTime();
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
            if (this.state == State.WAITING_FOR_ATTACK_INPUT) {
                if (now >= this.readyAtNanos
                        || !canContinue(player, this.target, config)) {
                    abortSequence();
                }
                return;
            }
            if (this.state == State.WAITING_FOR_WEB_INPUT) {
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
                    if (!isCobwebInSlot(player, this.webSlot) || !selectSlot(player, this.webSlot)) {
                        finishWebWithoutPlacement(config, now);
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

    private void startSequence(LocalPlayer player, LivingEntity target, int originalSlot,
                               Item originalItem, ShieldHelperConfig config) {
        this.sequencePlayer = player;
        this.target = target;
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
        this.lastPublishedEyePosition = null;
        this.fastStunOriginalInput = null;
        this.fastStunOriginalMoveVector = null;
        // The controller is dormant between sequences, so its cached rotation
        // can be older than vanilla's most recently published look. Every handled
        // click already resolved this target from the current camera; seed the new
        // sequence from that target-valid look and publish it on the next movement.
        this.lastKnownServerYaw = player.getYRot();
        this.lastKnownServerPitch = player.getXRot();
        this.lastPublishedEyePosition = player.getEyePosition();
        this.serverRotationKnown = true;
        this.doubleWebRequested = config.stunWeb && config.isDoubleStunWebEnabled();
        this.smartDoubleWebRequested = this.doubleWebRequested && config.isSmartDoubleWeb();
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
        this.webNotBeforeNanos = 0L;
        this.webSlotReadyAfterMovementTick = 0L;
        long now = System.nanoTime();
        if (player.isUsingItem() || this.minecraft.options.keyUse.isDown()) {
            // Release at the next pre-physics boundary, then let its unslowed
            // movement/tick-end close before changing slots.
            transitionAfterMovement(State.WAITING_TO_RELEASE_USE, 0, now);
        } else {
            transition(
                    State.WAITING_TO_SWAP,
                    delayRange(config, config.swapMinDelayMillis, config.swapMaxDelayMillis),
                    now
            );
            if (usesImmediateFirstAttack(config.blatantMode, config.superBlatantMode)) {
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
                && this.state != State.WAITING_TO_RELEASE_USE
                && this.state != State.WAITING_TO_STUN
                && this.state != State.WAITING_FOR_WEB_INPUT
                && this.state != State.WAITING_FOR_SECOND_WEB_AFTER_MOVEMENT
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
                case WAITING_TO_RELEASE_USE -> executeReleaseUse(now);
                case WAITING_TO_SWAP -> executeSwap(now);
                case WAITING_TO_ATTACK -> executeFirstAttack(now);
                case WAITING_TO_STUN -> executeStunAttack(now);
                case WAITING_TO_RESTORE -> executeRestore();
                case IDLE, WAITING_FOR_ATTACK_INPUT, WAITING_FOR_WEB_INPUT,
                     WAITING_TO_BEGIN_WEB_AFTER_MOVEMENT,
                     WAITING_FOR_SECOND_WEB_AFTER_MOVEMENT -> {
                    return;
                }
            }
            now = System.nanoTime();
        }
    }

    private void executeReleaseUse(long now) {
        LocalPlayer player = this.minecraft.player;
        if (player != null) {
            // Minecraft can clear its local use flag before this deferred step
            // while the server still considers the shield/item active.
            long generation = this.movementInvalidationGeneration;
            this.gameMode.releaseUsingItem(player);
            if (!actionContinuationAllowed(generation)) {
                return;
            }
            // The modern client tick-end packet closes this release tick even
            // while stationary; do not manufacture a zero-distance position.
        }

        transitionAfterMovementTicks(
                State.WAITING_TO_SWAP,
                delayRange(
                        ShieldHelperConfig.get(),
                        ShieldHelperConfig.get().swapMinDelayMillis,
                        ShieldHelperConfig.get().swapMaxDelayMillis
                ),
                now,
                RELEASE_SETTLE_MOVEMENT_TICKS
        );
    }

    private void executeSwap(long now) {
        ShieldHelperConfig config = ShieldHelperConfig.get();
        LocalPlayer player = this.minecraft.player;
        int axeSlot = findItem(player, false);
        if (!canContinue(player, this.target, config) || !selectSlot(player, axeSlot)
                || !canContinue(player, this.target, config)) {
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
        if (!canContinue(player, this.target, config) || !selectSlot(player, axeSlot)
                || !canContinue(player, this.target, config)) {
            restoreOrStop(config, now);
            return;
        }

        if (usesImmediateFirstAttack(config.blatantMode, config.superBlatantMode)) {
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
                    && rotationIntersectsTarget(
                    this.lastPublishedEyePosition,
                    this.target.getBoundingBox(),
                    publishedRotation,
                    attackReach(player, config)
            );
            if (!canSendImmediateFirstAttack(interceptedInline, publishedRayReady)) {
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

        boolean fastRotationReady = this.serverRotationKnown
                && this.lastPublishedEyePosition != null
                && rotationIntersectsTarget(
                this.lastPublishedEyePosition,
                this.target.getBoundingBox(),
                publishedRotation,
                attackReach(player, config)
        )
                && currentVisibleAttackRayIsSafe(
                usesSilentAim(config),
                this.lastPublishedEyePosition,
                this.target.getBoundingBox(),
                new RotationMath.Rotation(player.getYRot(), player.getXRot()),
                attackReach(player, config)
        );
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
        if (!canContinue(player, this.target, config)
                || !Inventory.isHotbarSlot(selectedSlot)
                || player.getInventory().getSelectedSlot() != selectedSlot) {
            return false;
        }

        this.attackStage = stage;
        this.attackSlot = selectedSlot;
        this.attackSentRotation = null;
        this.attackRotationReady = false;
        transition(State.WAITING_FOR_ATTACK_INPUT, ATTACK_INPUT_TIMEOUT_MILLIS, now);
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
        if (this.state != State.WAITING_FOR_ATTACK_INPUT
                || this.attackStage == null
                || !canContinue(player, target, config)
                || player != this.minecraft.player
                || player.getInventory().getSelectedSlot() != this.attackSlot) {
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
        // Legit mode never moves the user's camera. If their own ray has left
        // the target, stop instead of sending an entity-id-only attack.
        return silentAim || this.attackRotationReady;
    }

    private boolean isAimedAttackSynchronized(LocalPlayer player, LivingEntity target,
                                              ShieldHelperConfig config) {
        if (this.state != State.WAITING_FOR_ATTACK_INPUT
                || this.attackStage == null || !this.attackRotationReady
                || this.attackSentRotation == null
                || this.lastPublishedEyePosition == null
                || player != this.minecraft.player
                || !canContinue(player, target, config)
                || player.getInventory().getSelectedSlot() != this.attackSlot) {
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
        return rotationIntersectsTarget(
                this.lastPublishedEyePosition,
                target.getBoundingBox(),
                publishedRotation,
                attackReach(player, config)
        ) && currentVisibleAttackRayIsSafe(
                usesSilentAim(config),
                this.lastPublishedEyePosition,
                target.getBoundingBox(),
                new RotationMath.Rotation(player.getYRot(), player.getXRot()),
                attackReach(player, config)
        );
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
        if (!canContinueForWeb(player, this.target, config)) {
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
            SmartWebDecision.Action action;
            if (!acknowledged && locallyObservedWeb) {
                SmartWebDecision.Assessment assessment = SmartWebDecision.assess(
                        this.target.getBoundingBox(),
                        this.target.getDeltaMovement(),
                        this.firstWebAttemptPos
                );
                action = assessment.secure()
                        ? SmartWebDecision.Action.SKIP_SECURE
                        : availableWebs > this.minimumWebReserve
                        ? SmartWebDecision.Action.SPEND_ESCAPE
                        : SmartWebDecision.Action.HOLD_RESERVE;
            } else {
                action = SmartWebDecision.decide(
                        this.target.getBoundingBox(),
                        this.target.getDeltaMovement(),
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

    private boolean prepareVanillaWeb(LocalPlayer player, LivingEntity target,
                                      ShieldHelperConfig config) {
        LocalPlayer currentPlayer = this.minecraft.player;
        if (!isWebPreparationState() || this.webPlan == null
                || currentPlayer != player || !canContinueForWeb(currentPlayer, target, config)
                || !isCobwebInSlot(currentPlayer, this.webSlot)
                || !refreshWebPlanIfNeeded(currentPlayer, target, config)) {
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

    private boolean isVanillaWebSynchronized(LocalPlayer player, LivingEntity target,
                                             ShieldHelperConfig config) {
        LocalPlayer currentPlayer = this.minecraft.player;
        if (!this.webRotationReady || this.state != State.WAITING_FOR_WEB_INPUT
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

        float currentYaw;
        float currentPitch;
        if (usesSilentAim(config)) {
            if (!SilentRotation.ownedBy(this)) {
                return false;
            }
            currentYaw = SilentRotation.targetYaw(this);
            currentPitch = SilentRotation.targetPitch(this);
        } else {
            currentYaw = currentPlayer.getYRot();
            currentPitch = currentPlayer.getXRot();
        }
        return RotationMath.isLookingAt(
                currentYaw,
                currentPitch,
                this.webPlan.rotation(),
                WEB_ROTATION_TOLERANCE_DEGREES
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
                    if (actualHit != null && isCurrentPlacementRotationSafe(attemptedPlan)) {
                        this.webPacketSentThisAction = false;
                        this.webPacketSequenceThisAction = -1;
                        this.webUseAwaitingMovementReset = true;
                        // Set this before the call so even an exception after the
                        // interaction packet cannot trigger an immediate slot restore.
                        predictionSequenceBefore = currentPredictionSequence();
                        long generation = this.movementInvalidationGeneration;
                        InteractionResult result = this.gameMode.useItemOn(
                                currentPlayer,
                                InteractionHand.MAIN_HAND,
                                actualHit
                        );
                        if (!actionContinuationAllowed(generation)) {
                            return;
                        }
                        interactionSent = this.webPacketSentThisAction;
                        if (interactionSent) {
                            recordSentWeb(attemptedPlan);
                            placementRecorded = true;
                        }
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
            if (keepsArmedSuperWebPlan(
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
        boolean targetChangedCell = currentTargetFeet != null
                && !currentTargetFeet.equals(this.webTrackedTargetFeet);
        boolean currentPlanValid = this.webPlacementPlanner.isPlanValid(
                player,
                target,
                this.webPlan,
                latencyLeadTicks()
        );
        if (keepsCurrentWebPlan(targetChangedCell, this.webReplanUsed, currentPlanValid)) {
            return true;
        }
        if (this.webReplanUsed) {
            // Crossing another block does not invalidate the one replacement we
            // already synchronized. Keep it until its geometry actually goes stale.
            return currentPlanValid;
        }

        this.webReplanUsed = true;
        WebPlacementPlanner.Plan replacement = findWebPlacement(
                player,
                target,
                config,
                this.webAttempt == 2 ? this.recoveryExcludedWebPos : null,
                this.webAttempt == 2
        );
        if (replacement == null
                || !this.webPlacementPlanner.isPlanValid(
                player,
                target,
                replacement,
                latencyLeadTicks()
        )) {
            return false;
        }

        this.webPlan = replacement;
        this.webTrackedTargetFeet = currentTargetFeet;
        this.webRotationReady = false;
        VanillaWebInteraction.invalidateReady(this);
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
        this.restoreSlot = Inventory.isHotbarSlot(this.originalSlot)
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

    static boolean keepsCurrentWebPlan(boolean targetChangedCell, boolean replanUsed,
                                       boolean currentPlanValid) {
        return currentPlanValid && (!targetChangedCell || replanUsed);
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

    static boolean shouldScheduleSecondWeb(boolean doubleWebRequested, int webAttempt,
                                           boolean validContext) {
        return doubleWebRequested && webAttempt == 1 && validContext;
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

    static boolean keepsArmedSuperWebPlan(boolean actionReady, boolean currentPlanValid,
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
        if (!hasBaseContext(this.minecraft.player, config)
                || (!usesSilentAim(config) && ShieldHelperRuntime.triggerCooldownTicks > 0)
                || this.gameMode.isDestroying()
                || player != this.minecraft.player
                || !(player instanceof LocalPlayer localPlayer)
                || localPlayer.isPassenger()
                || !(attackedEntity instanceof LivingEntity livingTarget)
                || !isBlocking(livingTarget)
                || !canAttackTarget(localPlayer, livingTarget, config)) {
            return false;
        }

        return usesSilentAim(config) || !config.requireAttackCooldown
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

    private static boolean isBlocking(LivingEntity entity) {
        ItemStack blockingItem = entity.getItemBlockingWith();
        return blockingItem != null && blockingItem.is(Items.SHIELD)
                || entity.isUsingItem() && entity.getUseItem().is(Items.SHIELD);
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
        return target == null ? null : BlockPos.containing(
                target.getX(),
                target.getBoundingBox().minY,
                target.getZ()
        );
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
                || player.input.keyPresses == null || !SilentRotation.ownedBy(this)) {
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
                || state == State.WAITING_FOR_WEB_INPUT;
    }

    private void captureServerRotation(LocalPlayer player) {
        if (player != null && Float.isFinite(player.getYRot()) && Float.isFinite(player.getXRot())) {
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
            if (this.state == State.WAITING_FOR_WEB_INPUT && this.webRotationReady) {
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
            return true;
        }

        try {
            long generation = this.movementInvalidationGeneration;
            player.getInventory().setSelectedSlot(slot);
            if (!actionContinuationAllowed(generation)) {
                return false;
            }
            this.ensureHasSentCarriedItem.run();
            return actionContinuationAllowed(generation)
                    && player.getInventory().getSelectedSlot() == slot;
        } catch (RuntimeException exception) {
            ShieldHelperMod.LOGGER.warn("Shield Helper failed to switch hotbar slot.", exception);
            return false;
        }
    }

    private boolean attack(LocalPlayer player, Entity attackedEntity) {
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
        if (canRestoreImmediatelyOnAbort(
                this.attackAwaitingMovementReset,
                this.webUseAwaitingMovementReset,
                this.inAfterMovementPacketPhase
        )
                && this.state != State.IDLE && currentPlayer != null
                && currentPlayer == this.sequencePlayer
                && Inventory.isHotbarSlot(this.originalSlot)) {
            selectSlot(currentPlayer, this.originalSlot);
            if (this.unexpectedMovementInvalidationPending) {
                return;
            }
        }
        finishSequence();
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
        this.lastPublishedEyePosition = null;
        if (!deferFastStunCleanup) {
            this.fastStunOriginalInput = null;
            this.fastStunOriginalMoveVector = null;
        }
        this.doubleWebRequested = false;
        this.smartDoubleWebRequested = false;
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
        this.webNotBeforeNanos = 0L;
        this.webSlotReadyAfterMovementTick = 0L;
    }

    enum State {
        IDLE,
        WAITING_TO_RELEASE_USE,
        WAITING_TO_SWAP,
        WAITING_TO_ATTACK,
        WAITING_TO_STUN,
        WAITING_FOR_ATTACK_INPUT,
        WAITING_TO_BEGIN_WEB_AFTER_MOVEMENT,
        WAITING_FOR_SECOND_WEB_AFTER_MOVEMENT,
        WAITING_FOR_WEB_INPUT,
        WAITING_TO_RESTORE
    }

    private enum AttackStage {
        FIRST,
        STUN
    }
}
