package com.mentalfrostbyte.jello.module.impl.combat.antikb;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

/**
 * Standalone Java 17 policy regressions. Compile this file plus VelocityMath,
 * KnockbackDelayQueue, KnockbackEvidence, JumpResetState, AttackReduceState and WorldChangeGate with javac --release 17.
 * No Minecraft, OpenGL, network connection, Maven or test framework is needed.
 */
public final class AntiKnockbackPolicyTest {
    private static int checks;

    private AntiKnockbackPolicyTest() {
    }

    public static void main(String[] args) {
        testVelocityQuantizationAndFallback();
        testExplosionUsesAnAdditiveFloatImpulse();
        testInvalidSettingsAndChanceBoundaries();
        testWorldBoundaryClosesRoutingUntilPlayerReplacement();
        testIndependentDeadlinesAndExplosionOnlyTraffic();
        testMixedAbsoluteAndAdditiveImpulsesKeepArrivalOrder();
        testDelayChangesCannotReorderImpulses();
        testQueueResetReleaseAndCapacity();
        testDamageEvidenceAndExpiration();
        testJumpRequirementsCooldownAndReset();
        testJumpHitCooldownPrecedenceAndDuplicateInput();
        testAttackBudgetTargetExpiryAndReset();
        System.out.println("AntiKnockbackPolicyTest: PASS (" + checks + " checks)");
    }

    private static void testVelocityQuantizationAndFallback() {
        for (int value = Short.MIN_VALUE; value <= Short.MAX_VALUE; value++) {
            equal(VelocityMath.scaleProtocol(value, 1.0F), value, "identity must not lose a protocol unit");
            for (float factor : new float[]{-1.0F, -0.5F, 0.0F, 0.25F, 0.5F}) {
                equal(VelocityMath.scaleProtocol(value, factor), (int) (value * (double) factor),
                        "signed protocol scaling must truncate toward zero");
            }
        }
        equal(VelocityMath.scaleProtocol(1, 0.5F), 0, "positive subunit truncation");
        equal(VelocityMath.scaleProtocol(-1, 0.5F), 0, "negative subunit truncation");
        equal(VelocityMath.replacementProtocol(8000, 0.5, 0, 0.5F), 2000,
                "zero axis multiplier uses current velocity times MotionHorizontal/Vertical");
        equal(VelocityMath.replacementProtocol(-8000, -0.5, 0, 0.5F), -2000, "negative current motion fallback");
        equal(VelocityMath.replacementProtocol(8000, 0.5, 0, 0), 0, "default fallback is zero");
        equal(VelocityMath.replacementProtocol(4000, 3.0, 0.5F, 1), 2000,
                "nonzero axis multiplier must use the packet rather than current motion");
        equal(VelocityMath.replacementProtocol(4000, 50.0, 0, 1), 31200, "fallback follows native 3.9 limit");
        equal(VelocityMath.replacementProtocol(4000, Double.NaN, 0, 1), 0, "non-finite current motion rejected");
    }

    private static void testExplosionUsesAnAdditiveFloatImpulse() {
        double x = 0.3 + VelocityMath.scaleExplosion(0.2F, 0.5F);
        double y = -0.2 + VelocityMath.scaleExplosion(0.4F, 0.25F);
        double z = 0.5 + VelocityMath.scaleExplosion(-0.6F, 0.5F);
        near(x, 0.4, 1.0E-7, "explosion adds to X rather than replacing or dividing by 8000");
        near(y, -0.1, 1.0E-7, "explosion uses independent vertical scaling");
        near(z, 0.2, 1.0E-7, "explosion preserves signed Z impulse");
        near(VelocityMath.scaleExplosion(-0.25F, -1), 0.25, 0, "negative scale reverses explosion impulse");
        near(0.7 + VelocityMath.scaleExplosion(0.5F, 0), 0.7, 0, "zero explosion scale retains existing motion");
        near(VelocityMath.scaleExplosion(Float.NaN, 1), 0, 0, "invalid impulse must not poison motion");
    }

    private static void testInvalidSettingsAndChanceBoundaries() {
        near(VelocityMath.bounded(Float.NaN, -1, 1, 0), 0, 0, "NaN setting fallback");
        near(VelocityMath.bounded(Float.POSITIVE_INFINITY, -1, 1, 1), 1, 0, "infinity setting fallback");
        near(VelocityMath.bounded(5, -1, 1, 0), 1, 0, "out of range multiplier bounded");
        equal(VelocityMath.ticks(-4, 0, 40, 7), 0, "negative delay bounded");
        equal(VelocityMath.ticks(Float.NaN, 0, 40, 7), 7, "invalid delay uses default");
        check(!VelocityMath.rollChance(0, 0), "zero chance never triggers even at zero roll");
        check(VelocityMath.rollChance(100, 0.999999), "100 percent always triggers");
        check(VelocityMath.rollChance(50, 0.499999), "below chance threshold triggers");
        check(!VelocityMath.rollChance(50, 0.5), "chance boundary is exclusive");
        check(VelocityMath.rollChance(Float.NaN, 0.999999), "invalid chance uses the documented default");
    }

    private static void testWorldBoundaryClosesRoutingUntilPlayerReplacement() {
        WorldChangeGate gate = new WorldChangeGate();
        Object oldPlayer = new Object();
        Object newPlayer = new Object();
        check(!gate.isPending() && !gate.blocks(oldPlayer), "normal routing starts open");
        WorldChangeGate.Transition first = gate.begin();
        check(gate.isPending(), "Netty boundary immediately closes subsequent same-batch routing");
        check(gate.blocks(oldPlayer), "a client tick before vanilla enqueues the boundary cannot reopen the old player");
        check(gate.blocks(newPlayer), "an unprocessed boundary cannot be guessed complete");
        gate.beforeProcessing(first, oldPlayer);
        check(gate.blocks(oldPlayer), "clearing a snapshot alone must not permit the old player again");
        check(!gate.blocks(newPlayer), "actual player replacement reopens routing");
        check(!gate.isPending(), "completed boundary leaves no stale hold");

        WorldChangeGate.Transition second = gate.begin();
        gate.beforeProcessing(second, newPlayer);
        WorldChangeGate.Transition third = gate.begin();
        check(gate.blocks(new Object()), "an older replacement cannot finish a newer pending boundary");
        gate.beforeProcessing(third, newPlayer);
        check(gate.blocks(newPlayer), "consecutive boundary still requires its own replacement");
        check(!gate.blocks(new Object()), "latest recorded boundary completes on its own new player");

        WorldChangeGate.Transition firstJoin = gate.begin();
        gate.beforeProcessing(firstJoin, null);
        check(gate.blocks(null), "first join stays closed while the player is absent");
        check(!gate.blocks(new Object()), "first join opens once the player is created");
        gate.beforeProcessing(gate.begin(), oldPlayer);
        gate.clear();
        check(!gate.isPending(), "disconnect clears a pending boundary");
        check(!gate.blocks(oldPlayer), "disconnect reset does not retain a stale player gate");
    }

    private static void testIndependentDeadlinesAndExplosionOnlyTraffic() {
        KnockbackDelayQueue<String> queue = new KnockbackDelayQueue<>(8);
        List<String> released = new ArrayList<>();
        check(queue.offer(0, 7, "explosion"), "explosion-only traffic can start its own deadline");
        queue.drainDue(6, released::add);
        check(released.isEmpty(), "no early explosion release");
        queue.drainDue(7, released::add);
        check(released.equals(Arrays.asList("explosion")), "explosion releases at its exact deadline");
        check(queue.offer(10, 7, "velocity A"), "first velocity accepted");
        check(queue.offer(12, 7, "velocity B"), "later velocity accepted");
        queue.drainDue(17, released::add);
        check(!released.contains("velocity B"), "later velocity does not inherit an older batch timer");
        queue.drainDue(19, released::add);
        check(released.equals(Arrays.asList("explosion", "velocity A", "velocity B")), "independent deadlines preserve order");
        check(queue.offer(20, 0, "zero delay"), "zero delay accepted");
        queue.drainDue(20, released::add);
        check(released.get(3).equals("zero delay"), "zero delay is same-tick");
    }

    private static void testMixedAbsoluteAndAdditiveImpulsesKeepArrivalOrder() {
        KnockbackDelayQueue<Consumer<double[]>> queue = new KnockbackDelayQueue<>(8);
        double[] motion = {1, 1, 1};
        queue.offer(0, 3, value -> {
            value[0] = 0.8;
            value[1] = 0.4;
            value[2] = -0.8;
        });
        queue.offer(1, 3, value -> {
            value[0] += 0.2;
            value[1] += 0.1;
            value[2] += 0.4;
        });
        queue.drainDue(3, impulse -> impulse.accept(motion));
        near(motion[0], 0.8, 0, "velocity is an absolute replacement at release");
        queue.drainDue(4, impulse -> impulse.accept(motion));
        near(motion[0], 1.0, 1.0E-12, "later explosion remains additive");
        near(motion[1], 0.5, 1.0E-12, "additive vertical impulse");
        near(motion[2], -0.4, 1.0E-12, "additive negative velocity axis");
        queue.drainDue(50, impulse -> impulse.accept(motion));
        near(motion[0], 1.0, 1.0E-12, "impulses are applied only once");
    }

    private static void testDelayChangesCannotReorderImpulses() {
        KnockbackDelayQueue<String> queue = new KnockbackDelayQueue<>(8);
        List<String> released = new ArrayList<>();
        queue.offer(0, 7, "absolute");
        queue.offer(2, 1, "additive");
        queue.drainDue(3, released::add);
        check(released.isEmpty(), "shortened delay cannot overtake accepted absolute velocity");
        queue.drainDue(7, released::add);
        check(released.equals(Arrays.asList("absolute", "additive")), "same deadline respects arrival order");
    }

    private static void testQueueResetReleaseAndCapacity() {
        KnockbackDelayQueue<String> queue = new KnockbackDelayQueue<>(2);
        List<String> released = new ArrayList<>();
        check(queue.offer(0, 10, "old world"), "old impulse accepted");
        queue.clear();
        queue.drainDue(100, released::add);
        check(released.isEmpty(), "world/correction reset discards stale impulses");
        queue.offer(100, 10, "A");
        queue.offer(100, 10, "B");
        check(!queue.offer(100, 10, "overflow"), "queue is bounded and reports overflow");
        equal(queue.size(), 2, "overflow does not silently evict accepted impulses");
        queue.drainAll(released::add);
        check(released.equals(Arrays.asList("A", "B")), "toggle release drains in order");
        queue.drainAll(released::add);
        equal(released.size(), 2, "release resets queue and cannot replay twice");
        check(queue.offer(101, 0, "after release"), "released capacity is reusable");
    }

    private static void testDamageEvidenceAndExpiration() {
        KnockbackEvidence evidence = new KnockbackEvidence();
        evidence.damage(0);
        check(!evidence.consume(0), "hurt status alone cannot authorize combat knockback action");
        evidence.velocity(0, 0, 0);
        check(!evidence.consume(0), "vertical-only or zero velocity is insufficient");
        evidence.velocity(1, -5, 0);
        check(evidence.consume(1), "hurt and horizontal velocity pair");
        check(!evidence.consume(1), "one pair can only be consumed once");
        evidence.velocity(10, 0, 4);
        evidence.damage(11);
        check(evidence.consume(11), "pairing tolerates velocity arriving before hurt status");
        evidence.damage(20);
        evidence.velocity(20, 1, 0);
        check(!evidence.consume(24), "old damage/velocity cannot trigger later");
        evidence.damage(30);
        evidence.velocity(33, 1, 0);
        check(!evidence.consume(33), "evidence must be within two ticks");
        evidence.clear();
        evidence.damage(40);
        evidence.velocity(40, 1, 0);
        evidence.clear();
        check(!evidence.consume(40), "lifecycle reset clears both evidence components");
    }

    private static void testJumpRequirementsCooldownAndReset() {
        JumpResetState state = new JumpResetState();
        check(!jump(state, 0, false, 0, true, true, false, true, false, 0, true, 2, true), "cooldown tick one");
        check(!jump(state, 1, false, 0, true, true, false, true, false, 0, true, 2, true), "cooldown tick two");
        check(jump(state, 2, true, 9, true, true, false, true, false, 0, true, 2, true), "eligible sprinting hurt tick jumps");
        state.reset();
        check(!jump(state, 3, true, 9, true, true, false, true, false, 0, true, 2, true), "reset restores initial cooldown");
        check(!jump(new JumpResetState(), 0, false, 9, true, true, false, true, false, 0, false, 0, true), "hurt animation without paired impulse is ignored");
        check(!jump(new JumpResetState(), 0, true, 8, true, true, false, true, false, 0, false, 0, true), "only the first hurt movement tick qualifies");
        check(!jump(new JumpResetState(), 0, true, 9, false, true, false, true, false, 0, false, 0, true), "airborne players do not jump");
        check(!jump(new JumpResetState(), 0, true, 9, true, false, false, true, false, 0, false, 0, true), "non-sprinting players do not jump");
        check(!jump(new JumpResetState(), 0, true, 9, true, true, true, true, false, 0, false, 0, true), "manual jump is not duplicated");
        check(!jump(new JumpResetState(), 0, true, 9, true, true, false, false, false, 0, false, 0, true), "unsafe environment prevents an automatic jump");
        check(!jump(new JumpResetState(), 0, true, 9, true, true, false, true, false, 0, false, 0, false), "failed chance does not jump");
    }

    private static void testJumpHitCooldownPrecedenceAndDuplicateInput() {
        JumpResetState state = new JumpResetState();
        check(!jump(state, 0, true, 9, true, true, false, true, true, 2, true, 0, true), "first previous hit counts toward hit cooldown");
        check(!jump(state, 0, true, 9, true, true, false, true, true, 2, true, 0, true), "duplicate input cannot count the same hit twice");
        check(!jump(state, 1, false, 0, true, true, false, true, true, 2, true, 0, true), "idle tick does not advance hit cooldown");
        check(!jump(state, 2, true, 9, true, true, false, true, true, 2, true, 0, true), "second previous hit counts");
        check(jump(state, 3, true, 9, true, true, false, true, true, 2, true, 0, true), "hit cooldown takes precedence over tick cooldown");
        check(!jump(state, 3, true, 9, true, true, false, true, true, 0, false, 0, true), "only one jump request per input tick");
    }

    private static boolean jump(JumpResetState state, long tick, boolean hit, int hurt, boolean ground,
                                boolean sprint, boolean manual, boolean safe, boolean byHits, int hits,
                                boolean byDelay, int delay, boolean chance) {
        return state.input(tick, hit, hurt, ground, sprint, manual, safe, byHits, hits, byDelay, delay, chance);
    }

    private static void testAttackBudgetTargetExpiryAndReset() {
        AttackReduceState state = new AttackReduceState();
        state.arm(10, 42, 3, 5);
        check(state.canAttack(10, 42), "first configured attack allowed");
        state.attacked(10);
        equal(state.remaining(), 2, "successful attack consumes one budget");
        check(!state.canAttack(10, 42), "same tick cannot send another attack");
        state.attacked(10);
        equal(state.remaining(), 2, "duplicate successful callback cannot consume another budget");
        check(state.canAttack(11, 42), "next tick permits the next attack");
        state.attacked(11);
        check(state.canAttack(12, 42), "last attack permitted");
        state.attacked(12);
        check(!state.canAttack(13, 42), "exhausted budget stops the burst");
        state.arm(20, 42, 4, 2);
        check(state.canAttack(21, 42), "burst is live before its deadline");
        check(!state.canAttack(22, 42), "burst expires at its deadline");
        state.arm(30, 42, 4, 5);
        check(!state.canAttack(30, 43), "replacement target cannot inherit a burst");
        equal(state.remaining(), 0, "target mismatch cancels pending attacks");
        state.arm(40, 42, 0, 5);
        check(!state.canAttack(40, 42), "zero count cannot reduce motion through an attack");
        state.arm(50, 42, 3, 5);
        state.attacked(50);
        state.arm(50, 42, 3, 5);
        check(!state.canAttack(50, 42), "a second damage event cannot rearm a second attack in one tick");
        state.reset();
        state.arm(0, 99, 1, 5);
        check(state.canAttack(0, 99), "lifecycle reset accepts a new world's tick zero");
        state.reset();
        check(!state.canAttack(0, 99), "lifecycle reset removes the old target and budget");
        state.arm(0, 99, 999, 999);
        equal(state.remaining(), 20, "invalid loaded attack budget bounded");
        equal(state.remainingTicks(0), 20, "invalid loaded window bounded");
    }

    private static void equal(int actual, int expected, String message) {
        check(actual == expected, message + ": expected=" + expected + ", actual=" + actual);
    }

    private static void near(double actual, double expected, double tolerance, String message) {
        check(Math.abs(actual - expected) <= tolerance, message + ": expected=" + expected + ", actual=" + actual);
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
