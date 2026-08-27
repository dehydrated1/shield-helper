package com.example.shieldhelper.client;

import com.example.shieldhelper.mixin.LocalPlayerSilentRotationMixin;
import com.example.shieldhelper.mixin.LocalPlayerVanillaWebInteractionMixin;
import com.example.shieldhelper.mixin.MinecraftUseItemMixin;
import com.example.shieldhelper.mixin.MultiPlayerGameModeSilentRotationMixin;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Deterministic packet-phase specification for the controller's successful
 * non-Super paths. This deliberately models Minecraft's tick phases instead of
 * wall-clock scheduling so the complete option matrix remains reproducible.
 */
final class ShieldSequenceTimelineTest {
    private static final int MAX_DELAY_TICKS = 5;

    @Test
    void matrixCoversEveryRequestedNonSuperCombination() {
        assertEquals(384, scenarios().size());
    }

    @TestFactory
    Stream<DynamicTest> nonSuperFlowsKeepPacketOrderAndActionCardinality() {
        return scenarios().stream().map(scenario -> DynamicTest.dynamicTest(
                scenario.name(),
                () -> assertTimeline(scenario, Timeline.simulate(scenario))
        ));
    }

    @Test
    void localPlayerHooksRemainAnchoredToTheSpecifiedPacketPhases() {
        assertFalse(Stream.of(LocalPlayerVanillaWebInteractionMixin.class.getDeclaredMethods())
                .anyMatch(method -> method.getName().equals("shieldhelper$runBeforeMovementPacket")));
        assertInjection(
                LocalPlayerVanillaWebInteractionMixin.class,
                "shieldhelper$runPrePhysicsAttack",
                "tick",
                "HEAD",
                "",
                At.Shift.NONE
        );
        assertInjection(
                LocalPlayerVanillaWebInteractionMixin.class,
                "shieldhelper$runPreMovementActions",
                "tick",
                "INVOKE",
                "Lnet/minecraft/client/player/AbstractClientPlayer;tick()V",
                At.Shift.AFTER
        );
        assertInjection(
                LocalPlayerVanillaWebInteractionMixin.class,
                "shieldhelper$runAfterMovementPacket",
                "tick",
                "INVOKE",
                "Lnet/minecraft/client/player/LocalPlayer;sendPosition()V",
                At.Shift.AFTER
        );
        assertInjection(
                LocalPlayerVanillaWebInteractionMixin.class,
                "shieldhelper$finishVanillaWebInput",
                "tick",
                "RETURN",
                "",
                At.Shift.NONE
        );
    }

    @Test
    void silentInputCorrectionStaysBetweenKeyboardPollAndTickReturn() {
        assertInjection(
                LocalPlayerSilentRotationMixin.class,
                "shieldhelper$prepareWebMovement",
                "aiStep",
                "INVOKE",
                "Lnet/minecraft/client/player/ClientInput;tick()V",
                At.Shift.AFTER
        );
        assertInjection(
                LocalPlayerSilentRotationMixin.class,
                "shieldhelper$restoreVisibleRotation",
                "tick",
                "RETURN",
                "",
                At.Shift.NONE
        );
        assertInjection(
                MultiPlayerGameModeSilentRotationMixin.class,
                "shieldhelper$useItemOnHead",
                "useItemOn",
                "HEAD",
                "",
                At.Shift.NONE
        );
        assertInjection(
                MultiPlayerGameModeSilentRotationMixin.class,
                "shieldhelper$useItemOnTail",
                "useItemOn",
                "RETURN",
                "",
                At.Shift.NONE
        );
    }

    @Test
    void deferredSwingSuppressionTargetsOnlyStartAttacksFinalSwing() throws Exception {
        Method method = MinecraftUseItemMixin.class.getDeclaredMethod(
                "shieldhelper$suppressDeferredAttackSwing",
                net.minecraft.client.player.LocalPlayer.class,
                net.minecraft.world.InteractionHand.class
        );
        Redirect redirect = method.getAnnotation(Redirect.class);
        assertNotNull(redirect);
        assertArrayEquals(new String[]{"startAttack"}, redirect.method());
        assertEquals(1, redirect.at().ordinal());
    }

    private static List<Scenario> scenarios() {
        List<Scenario> scenarios = new ArrayList<>();
        for (Mode mode : Mode.values()) {
            for (boolean releasingUse : new boolean[]{false, true}) {
                for (boolean stunning : new boolean[]{false, true}) {
                    for (boolean stunWeb : new boolean[]{false, true}) {
                        for (DoubleWeb doubleWeb : DoubleWeb.values()) {
                            for (boolean postWebBlock : new boolean[]{false, true}) {
                                for (Delay delay : Delay.values()) {
                                    for (boolean moving : new boolean[]{false, true}) {
                                        scenarios.add(new Scenario(
                                                mode,
                                                releasingUse,
                                                stunning,
                                                stunWeb,
                                                doubleWeb,
                                                postWebBlock,
                                                delay,
                                                moving
                                        ));
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return List.copyOf(scenarios);
    }

    private static void assertTimeline(Scenario scenario, Timeline timeline) {
        List<Event> events = timeline.events();
        assertFalse(events.isEmpty(), scenario.name());
        assertEquals(events.stream().sorted(Event.ORDER).toList(), events, scenario.name());

        assertEquals(1, count(events, Action.HELD_ITEM_CHANGE, Stage.AXE), scenario.name());
        assertEquals(1, count(events, Action.INTERACT_ENTITY, Stage.FIRST), scenario.name());
        assertEquals(scenario.releasingUse() ? 1 : 0,
                count(events, Action.RELEASE_USE, Stage.NONE), scenario.name());
        if (scenario.releasingUse()) {
            Event release = only(events, Action.RELEASE_USE, Stage.NONE);
            Event releaseCleared = only(events, Action.RELEASE_CLEARED, Stage.NONE);
            assertEquals(Phase.TICK_HEAD, release.phase(), scenario.name());
            Event firstLaterAction = only(events, Action.HELD_ITEM_CHANGE, Stage.AXE);
            assertEquals(Phase.CLIENT_TICK_END, releaseCleared.phase(), scenario.name());
            assertBefore(release, releaseCleared, scenario.name());
            assertBefore(releaseCleared, firstLaterAction,
                    scenario.name() + " must clear release with a full movement tick");
        } else {
            assertEquals(0, count(events, Action.RELEASE_CLEARED, Stage.NONE), scenario.name());
        }

        Event firstAttack = only(events, Action.INTERACT_ENTITY, Stage.FIRST);
        Event firstSwing = only(events, Action.SWING, Stage.FIRST);
        assertPaired(firstAttack, firstSwing, scenario.name());
        boolean inlineFirst = scenario.mode() == Mode.BLATANT
                && !scenario.releasingUse()
                && scenario.delay() == Delay.ZERO;
        assertEquals(inlineFirst ? Phase.INTERCEPTED_CLICK : Phase.TICK_HEAD,
                firstAttack.phase(), scenario.name());
        assertEquals(0, count(events, Action.SWING, Stage.TRIGGER),
                scenario.name() + " must suppress a handled trigger-only swing");

        long generatedAttacks = count(events, Action.INTERACT_ENTITY, null);
        long pairedAttackSwings = events.stream()
                .filter(event -> event.action() == Action.SWING
                        && (event.stage() == Stage.FIRST || event.stage() == Stage.STUN))
                .count();
        assertEquals(generatedAttacks, pairedAttackSwings,
                scenario.name() + " must pair each generated attack with one swing");

        Event axeSelection = only(events, Action.HELD_ITEM_CHANGE, Stage.AXE);
        assertBefore(axeSelection, firstAttack, scenario.name());
        if (!inlineFirst) {
            assertEquals(Phase.TICK_HEAD, axeSelection.phase(), scenario.name());
        }

        if (scenario.mode() == Mode.REGULAR) {
            Event aimArmed = only(events, Action.ARM_AIM, Stage.FIRST);
            Event aimPublished = only(events, Action.PUBLISH_MOVEMENT, Stage.FIRST);
            assertEquals(Phase.TICK_HEAD, aimArmed.phase(), scenario.name());
            assertEquals(Phase.AFTER_MOVEMENT_PACKET, aimPublished.phase(), scenario.name());
            assertEquals(aimArmed.tick(), aimPublished.tick(), scenario.name());
            assertEquals(aimPublished.tick() + 1, firstAttack.tick(), scenario.name());
            assertBefore(aimArmed, aimPublished, scenario.name());
            assertBefore(aimPublished, firstAttack, scenario.name());
        } else {
            assertEquals(0, count(events, Action.ARM_AIM, Stage.FIRST), scenario.name());
        }

        int expectedStuns = scenario.stunning() ? 1 : 0;
        assertEquals(expectedStuns,
                count(events, Action.INTERACT_ENTITY, Stage.STUN), scenario.name());
        assertEquals(expectedStuns,
                count(events, Action.SWING, Stage.STUN), scenario.name());
        if (scenario.stunning()) {
            Event stunSelection = only(events, Action.HELD_ITEM_CHANGE, Stage.STUN);
            Event stunAttack = only(events, Action.INTERACT_ENTITY, Stage.STUN);
            Event stunSwing = only(events, Action.SWING, Stage.STUN);
            assertEquals(Phase.TICK_HEAD, stunSelection.phase(), scenario.name());
            assertEquals(Phase.TICK_HEAD, stunAttack.phase(), scenario.name());
            assertBefore(stunSelection, stunAttack, scenario.name());
            assertPaired(stunAttack, stunSwing, scenario.name());
            assertTrue(stunAttack.tick() > firstAttack.tick(), scenario.name());

            if (scenario.moving()) {
                Event fallbackAim = only(events, Action.ARM_AIM, Stage.STUN);
                Event fallbackPublished = only(events, Action.PUBLISH_MOVEMENT, Stage.STUN);
                assertBefore(fallbackAim, fallbackPublished, scenario.name());
                assertBefore(fallbackPublished, stunAttack, scenario.name());
            } else {
                assertEquals(0, count(events, Action.ARM_AIM, Stage.STUN), scenario.name());
            }
        }

        int expectedWebUses = expectedWebUses(scenario);
        boolean expectedPostWebBlock = effectivePostWebBlock(scenario);
        assertEquals(expectedWebUses + (expectedPostWebBlock ? 1 : 0),
                count(events, Action.USE_ITEM_ON, null), scenario.name());
        assertEquals(expectedWebUses, countWebSwings(events), scenario.name());
        if (expectedWebUses > 0) {
            Event webSelection = only(events, Action.HELD_ITEM_CHANGE, Stage.WEB_1);
            Event webOne = only(events, Action.USE_ITEM_ON, Stage.WEB_1);
            assertEquals(Phase.POST_PHYSICS, webSelection.phase(), scenario.name());
            assertEquals(Phase.TICK_HEAD, webOne.phase(), scenario.name());
            assertTrue(webOne.phase().compareTo(Phase.INPUT_POLL) < 0, scenario.name());
            assertTrue(webOne.phase().compareTo(Phase.PHYSICS) < 0, scenario.name());
            assertBefore(webSelection, webOne, scenario.name());
            assertPaired(webOne, only(events, Action.SWING, Stage.WEB_1), scenario.name());
            if (expectedWebUses == 2) {
                Event webTwo = only(events, Action.USE_ITEM_ON, Stage.WEB_2);
                assertEquals(Phase.TICK_HEAD, webTwo.phase(), scenario.name());
                assertTrue(webTwo.phase().compareTo(Phase.INPUT_POLL) < 0, scenario.name());
                assertTrue(webTwo.phase().compareTo(Phase.PHYSICS) < 0, scenario.name());
                assertTrue(webTwo.tick() > webOne.tick(), scenario.name());
                assertPaired(webTwo, only(events, Action.SWING, Stage.WEB_2), scenario.name());
                assertEquals(0,
                        count(events, Action.HELD_ITEM_CHANGE, Stage.WEB_2),
                        scenario.name() + " must not resend the already-selected web slot");
            }
        } else {
            assertEquals(0, count(events, Action.HELD_ITEM_CHANGE, Stage.WEB_1), scenario.name());
        }

        if (expectedPostWebBlock) {
            Event finalWeb = only(
                    events,
                    Action.USE_ITEM_ON,
                    expectedWebUses == 2 ? Stage.WEB_2 : Stage.WEB_1
            );
            Event barrierAim = only(events, Action.ARM_AIM, Stage.POST_WEB_BLOCK);
            Event barrierSelection = only(
                    events,
                    Action.HELD_ITEM_CHANGE,
                    Stage.POST_WEB_BLOCK
            );
            Event barrierPublished = only(
                    events,
                    Action.PUBLISH_MOVEMENT,
                    Stage.POST_WEB_BLOCK
            );
            Event barrierUse = only(events, Action.USE_ITEM_ON, Stage.POST_WEB_BLOCK);
            Event barrierSwing = only(events, Action.SWING, Stage.POST_WEB_BLOCK);
            assertEquals(Phase.INPUT_POLL, barrierAim.phase(), scenario.name());
            assertEquals(Phase.POST_PHYSICS, barrierSelection.phase(), scenario.name());
            assertEquals(Phase.AFTER_MOVEMENT_PACKET, barrierPublished.phase(), scenario.name());
            assertEquals(Phase.TICK_HEAD, barrierUse.phase(), scenario.name());
            assertBefore(finalWeb, barrierAim, scenario.name());
            assertBefore(barrierAim, barrierSelection, scenario.name());
            assertBefore(barrierSelection, barrierPublished, scenario.name());
            assertBefore(barrierPublished, barrierUse, scenario.name());
            assertEquals(barrierPublished.tick() + 1, barrierUse.tick(), scenario.name());
            assertPaired(barrierUse, barrierSwing, scenario.name());
            assertTrue(barrierUse.tick() > finalWeb.tick(), scenario.name());
        } else {
            assertEquals(0, count(events, Action.USE_ITEM_ON, Stage.POST_WEB_BLOCK), scenario.name());
            assertEquals(0,
                    count(events, Action.HELD_ITEM_CHANGE, Stage.POST_WEB_BLOCK),
                    scenario.name()
            );
        }

        assertEquals(1, count(events, Action.RESTORE_STATE, Stage.NONE), scenario.name());
        Event restore = only(events, Action.RESTORE_STATE, Stage.NONE);
        Event finalOutboundAction = events.stream()
                .filter(event -> event.action() == Action.INTERACT_ENTITY
                        || event.action() == Action.USE_ITEM_ON)
                .max(Event.ORDER)
                .orElseThrow();
        assertBefore(finalOutboundAction, restore, scenario.name());
        assertEquals(Phase.POST_PHYSICS, restore.phase(), scenario.name());

        int expectedRestorePackets = scenario.stunning() && !effectiveWeb(scenario) ? 0 : 1;
        assertEquals(expectedRestorePackets,
                count(events, Action.HELD_ITEM_CHANGE, Stage.RESTORE), scenario.name());

        assertNoDuplicateNetworkActions(events, scenario.name());
        assertDelayBoundaries(scenario, events);
    }

    private static void assertDelayBoundaries(Scenario scenario, List<Event> events) {
        if (scenario.delay() != Delay.MAX) {
            return;
        }
        Event axe = only(events, Action.HELD_ITEM_CHANGE, Stage.AXE);
        if (scenario.releasingUse()) {
            Event release = only(events, Action.RELEASE_USE, Stage.NONE);
            assertTrue(axe.tick() - release.tick() >= MAX_DELAY_TICKS, scenario.name());
        } else {
            assertTrue(axe.tick() >= MAX_DELAY_TICKS, scenario.name());
        }
        Event first = only(events, Action.INTERACT_ENTITY, Stage.FIRST);
        if (scenario.mode() == Mode.BLATANT) {
            assertTrue(first.tick() - axe.tick() >= MAX_DELAY_TICKS, scenario.name());
        } else {
            Event firstAim = only(events, Action.ARM_AIM, Stage.FIRST);
            assertTrue(firstAim.tick() - axe.tick() >= MAX_DELAY_TICKS, scenario.name());
        }
        if (effectiveWeb(scenario)) {
            Event webOne = only(events, Action.USE_ITEM_ON, Stage.WEB_1);
            Event stun = only(events, Action.INTERACT_ENTITY, Stage.STUN);
            assertTrue(webOne.tick() - stun.tick() >= MAX_DELAY_TICKS, scenario.name());
            if (expectedWebUses(scenario) == 2) {
                Event webTwo = only(events, Action.USE_ITEM_ON, Stage.WEB_2);
                assertTrue(webTwo.tick() - webOne.tick() >= MAX_DELAY_TICKS, scenario.name());
            }
        }
        Event finalAction = events.stream()
                .filter(event -> event.action() == Action.INTERACT_ENTITY
                        || event.action() == Action.USE_ITEM_ON)
                .max(Event.ORDER)
                .orElseThrow();
        Event restore = only(events, Action.RESTORE_STATE, Stage.NONE);
        assertTrue(restore.tick() - finalAction.tick() >= MAX_DELAY_TICKS, scenario.name());
    }

    private static void assertNoDuplicateNetworkActions(List<Event> events, String context) {
        Set<String> unique = new HashSet<>();
        for (Event event : events) {
            if (event.action() == Action.RELEASE_USE
                    || event.action() == Action.HELD_ITEM_CHANGE
                    || event.action() == Action.INTERACT_ENTITY
                    || event.action() == Action.USE_ITEM_ON
                    || event.action() == Action.SWING) {
                assertTrue(unique.add(event.action() + ":" + event.stage()),
                        context + " duplicate " + event.action() + " " + event.stage());
            }
        }
    }

    private static void assertInjection(Class<?> mixin, String methodName,
                                        String injectedMethod, String atValue,
                                        String target, At.Shift shift) {
        Method method = Stream.of(mixin.getDeclaredMethods())
                .filter(candidate -> candidate.getName().equals(methodName))
                .findFirst()
                .orElseThrow();
        Inject inject = method.getAnnotation(Inject.class);
        assertNotNull(inject, mixin.getSimpleName() + "." + methodName);
        assertArrayEquals(new String[]{injectedMethod}, inject.method());
        assertEquals(1, inject.at().length);
        At at = inject.at()[0];
        assertEquals(atValue, at.value());
        assertEquals(target, at.target());
        assertEquals(shift, at.shift());
    }

    private static int expectedWebUses(Scenario scenario) {
        if (!effectiveWeb(scenario)) {
            return 0;
        }
        return switch (scenario.doubleWeb()) {
            case SINGLE -> 1;
            case ALWAYS -> 2;
            case SMART -> scenario.moving() ? 2 : 1;
        };
    }

    private static boolean effectiveWeb(Scenario scenario) {
        return scenario.stunning() && scenario.stunWeb();
    }

    private static boolean effectivePostWebBlock(Scenario scenario) {
        return scenario.postWebBlock() && effectiveWeb(scenario)
                && scenario.doubleWeb() != DoubleWeb.SINGLE;
    }

    private static long count(List<Event> events, Action action, Stage stage) {
        return events.stream()
                .filter(event -> event.action() == action && (stage == null || event.stage() == stage))
                .count();
    }

    private static long countWebSwings(List<Event> events) {
        return events.stream()
                .filter(event -> event.action() == Action.SWING
                        && (event.stage() == Stage.WEB_1 || event.stage() == Stage.WEB_2))
                .count();
    }

    private static Event only(List<Event> events, Action action, Stage stage) {
        List<Event> matches = events.stream()
                .filter(event -> event.action() == action && event.stage() == stage)
                .toList();
        assertEquals(1, matches.size(), action + " " + stage + " in " + events);
        return matches.getFirst();
    }

    private static void assertPaired(Event action, Event swing, String context) {
        assertEquals(action.tick(), swing.tick(), context);
        assertEquals(action.phase(), swing.phase(), context);
        assertBefore(action, swing, context);
    }

    private static void assertBefore(Event first, Event second, String context) {
        assertNotNull(first, context);
        assertNotNull(second, context);
        assertTrue(Event.ORDER.compare(first, second) < 0,
                context + ": expected " + first + " before " + second);
    }

    private enum Mode {
        REGULAR,
        BLATANT
    }

    private enum DoubleWeb {
        SINGLE,
        SMART,
        ALWAYS
    }

    private enum Delay {
        ZERO(0),
        MAX(MAX_DELAY_TICKS);

        private final int ticks;

        Delay(int ticks) {
            this.ticks = ticks;
        }
    }

    /** Ordering of the relevant 26.1.2 LocalPlayer tick phases. */
    private enum Phase {
        INTERCEPTED_CLICK,
        TICK_HEAD,
        INPUT_POLL,
        PHYSICS,
        POST_PHYSICS,
        INPUT_PACKET,
        BEFORE_MOVEMENT_PACKET,
        MOVEMENT_PACKET,
        AFTER_MOVEMENT_PACKET,
        CLIENT_TICK_END,
        TICK_RETURN
    }

    private enum Action {
        RELEASE_USE,
        RELEASE_CLEARED,
        HELD_ITEM_CHANGE,
        INTERACT_ENTITY,
        USE_ITEM_ON,
        SWING,
        ARM_AIM,
        PUBLISH_MOVEMENT,
        RESTORE_STATE
    }

    private enum Stage {
        NONE,
        TRIGGER,
        AXE,
        FIRST,
        STUN,
        WEB_1,
        WEB_2,
        POST_WEB_BLOCK,
        RESTORE
    }

    private record Scenario(Mode mode, boolean releasingUse, boolean stunning,
                            boolean stunWeb, DoubleWeb doubleWeb, boolean postWebBlock, Delay delay,
                            boolean moving) {
        private String name() {
            return mode + " release=" + releasingUse + " stun=" + stunning
                    + " web=" + stunWeb + " double=" + doubleWeb
                    + " blockAfter=" + postWebBlock
                    + " delay=" + delay + " moving=" + moving;
        }
    }

    private record Event(int tick, Phase phase, int sequence, Action action, Stage stage) {
        private static final Comparator<Event> ORDER = Comparator
                .comparingInt(Event::tick)
                .thenComparing(Event::phase)
                .thenComparingInt(Event::sequence);
    }

    private static final class Timeline {
        private final List<Event> events = new ArrayList<>();
        private int sequence;

        private static Timeline simulate(Scenario scenario) {
            Timeline timeline = new Timeline();
            int delayTicks = scenario.delay().ticks;
            boolean immediate = ShieldSequenceController.usesImmediateFirstAttack(
                    scenario.mode() == Mode.BLATANT,
                    false
            );
            boolean inlineFirst = immediate
                    && !scenario.releasingUse()
                    && delayTicks == 0;

            int firstAttackTick;
            if (inlineFirst) {
                timeline.add(-1, Phase.INTERCEPTED_CLICK, Action.HELD_ITEM_CHANGE, Stage.AXE);
                timeline.add(-1, Phase.INTERCEPTED_CLICK, Action.INTERACT_ENTITY, Stage.FIRST);
                // Minecraft.startAttack supplies this swing after the intercepted
                // gameMode.attack call; the controller intentionally sends no second one.
                timeline.add(-1, Phase.INTERCEPTED_CLICK, Action.SWING, Stage.FIRST);
                firstAttackTick = -1;
            } else {
                // The redirect consumes Minecraft.startAttack's otherwise-unconditional
                // outer swing. The deferred attack supplies its own paired swing later.
                int swapTick;
                if (scenario.releasingUse()) {
                    timeline.add(0, Phase.TICK_HEAD, Action.RELEASE_USE, Stage.NONE);
                    timeline.add(0, Phase.CLIENT_TICK_END, Action.RELEASE_CLEARED, Stage.NONE);
                    swapTick = Math.max(
                            ShieldSequenceController.releaseSettleMovementTicks(),
                            delayTicks
                    );
                } else {
                    swapTick = delayTicks;
                }
                timeline.add(swapTick, Phase.TICK_HEAD, Action.HELD_ITEM_CHANGE, Stage.AXE);

                if (immediate) {
                    assertTrue(ShieldSequenceController.shouldRunImmediateFirstAttackBeforePhysics(
                            ShieldSequenceController.State.WAITING_TO_ATTACK,
                            true,
                            false
                    ));
                    firstAttackTick = swapTick + delayTicks;
                } else {
                    int armTick = swapTick + delayTicks;
                    timeline.add(armTick, Phase.TICK_HEAD, Action.ARM_AIM, Stage.FIRST);
                    timeline.add(armTick, Phase.AFTER_MOVEMENT_PACKET,
                            Action.PUBLISH_MOVEMENT, Stage.FIRST);
                    firstAttackTick = armTick + 1;
                }
                timeline.add(firstAttackTick, Phase.TICK_HEAD, Action.INTERACT_ENTITY, Stage.FIRST);
                timeline.add(firstAttackTick, Phase.TICK_HEAD, Action.SWING, Stage.FIRST);
            }

            if (!scenario.stunning()) {
                int restoreTick = firstAttackTick < 0
                        ? Math.max(1, delayTicks)
                        : firstAttackTick + delayTicks;
                timeline.restore(restoreTick, false);
                return timeline.freeze();
            }

            int stunAttemptTick = firstAttackTick < 0 ? 1 : firstAttackTick + 1;
            timeline.add(stunAttemptTick, Phase.TICK_HEAD, Action.HELD_ITEM_CHANGE, Stage.STUN);
            int stunAttackTick = stunAttemptTick;
            if (scenario.moving()) {
                // Deterministically exercise the moving-target fast-ray fallback.
                timeline.add(stunAttemptTick, Phase.TICK_HEAD, Action.ARM_AIM, Stage.STUN);
                timeline.add(stunAttemptTick, Phase.AFTER_MOVEMENT_PACKET,
                        Action.PUBLISH_MOVEMENT, Stage.STUN);
                stunAttackTick++;
            }
            timeline.add(stunAttackTick, Phase.TICK_HEAD, Action.INTERACT_ENTITY, Stage.STUN);
            timeline.add(stunAttackTick, Phase.TICK_HEAD, Action.SWING, Stage.STUN);

            if (!scenario.stunWeb()) {
                timeline.restore(stunAttackTick + delayTicks, true);
                return timeline.freeze();
            }

            timeline.add(stunAttackTick, Phase.AFTER_MOVEMENT_PACKET, Action.ARM_AIM, Stage.WEB_1);
            timeline.add(stunAttackTick + 1, Phase.POST_PHYSICS,
                    Action.HELD_ITEM_CHANGE, Stage.WEB_1);
            int webOneTick = stunAttackTick + Math.max(2, delayTicks);
            timeline.webUse(webOneTick, Stage.WEB_1);

            boolean secondRequested = scenario.doubleWeb() != DoubleWeb.SINGLE
                    && ShieldSequenceController.shouldScheduleSecondWeb(true, 1, true);
            boolean useSecond = secondRequested
                    && (scenario.doubleWeb() == DoubleWeb.ALWAYS || scenario.moving());
            int finalWebTick = webOneTick;
            int restoreMovementTicks;
            if (useSecond) {
                timeline.add(webOneTick, Phase.AFTER_MOVEMENT_PACKET,
                        Action.ARM_AIM, Stage.WEB_2);
                finalWebTick = webOneTick + Math.max(2, delayTicks);
                timeline.webUse(finalWebTick, Stage.WEB_2);
                // The action now runs at tick HEAD, so this tick's upcoming
                // physics is the first of the controller's two settle movements.
                restoreMovementTicks = Math.max(
                        1,
                        ShieldSequenceController.webRestoreMovementTicks(true) - 1
                );
            } else if (scenario.doubleWeb() == DoubleWeb.SMART) {
                // A stationary, locally observed secure web is kept; smart mode
                // transitions to restore from the post-movement observation.
                restoreMovementTicks = 1;
            } else {
                // The action now runs at tick HEAD, so this tick's upcoming
                // physics is the first of the controller's two settle movements.
                restoreMovementTicks = Math.max(
                        1,
                        ShieldSequenceController.webRestoreMovementTicks(true) - 1
                );
            }

            if (effectivePostWebBlock(scenario)) {
                int barrierPreparationTick = finalWebTick + 1;
                timeline.add(barrierPreparationTick, Phase.INPUT_POLL,
                        Action.ARM_AIM, Stage.POST_WEB_BLOCK);
                timeline.add(barrierPreparationTick, Phase.POST_PHYSICS,
                        Action.HELD_ITEM_CHANGE, Stage.POST_WEB_BLOCK);
                timeline.add(barrierPreparationTick, Phase.AFTER_MOVEMENT_PACKET,
                        Action.PUBLISH_MOVEMENT, Stage.POST_WEB_BLOCK);
                finalWebTick = barrierPreparationTick + 1;
                timeline.webUse(finalWebTick, Stage.POST_WEB_BLOCK);
                restoreMovementTicks = Math.max(
                        1,
                        ShieldSequenceController.webRestoreMovementTicks(true) - 1
                );
            }

            timeline.restore(
                    finalWebTick + Math.max(restoreMovementTicks, delayTicks),
                    false
            );
            return timeline.freeze();
        }

        private void webUse(int tick, Stage stage) {
            add(tick, Phase.TICK_HEAD, Action.USE_ITEM_ON, stage);
            add(tick, Phase.TICK_HEAD, Action.SWING, stage);
        }

        private void restore(int tick, boolean alreadyHoldingOriginal) {
            add(tick, Phase.POST_PHYSICS, Action.RESTORE_STATE, Stage.NONE);
            if (!alreadyHoldingOriginal) {
                add(tick, Phase.POST_PHYSICS, Action.HELD_ITEM_CHANGE, Stage.RESTORE);
            }
        }

        private void add(int tick, Phase phase, Action action, Stage stage) {
            events.add(new Event(tick, phase, sequence++, action, stage));
        }

        private Timeline freeze() {
            events.sort(Event.ORDER);
            return this;
        }

        private List<Event> events() {
            return List.copyOf(events);
        }
    }
}
