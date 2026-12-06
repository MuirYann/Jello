package com.mentalfrostbyte.jello.module.impl.combat;

import com.mentalfrostbyte.jello.module.impl.combat.antibot.BotEvidence;
import com.mentalfrostbyte.jello.module.impl.combat.autoclicker.ClickerCadence;
import com.mentalfrostbyte.jello.module.impl.combat.criticals.CriticalPacketPatterns;
import com.mentalfrostbyte.jello.module.impl.combat.killaura.ClickDelayCalculator;
import com.mentalfrostbyte.jello.module.impl.combat.mitigation.DamageObservation;
import com.mentalfrostbyte.jello.module.impl.combat.wtap.WTapSequence;

/** Standalone Java17 regression checks; no Minecraft bootstrap, JUnit or render loop required. */
public final class CombatSupportAlgorithmsTest {
    public static void main(String[] args) {
        heldClickTimingIsIndependentOfPollingFrequency();
        releaseAndLagDoNotBankClicks();
        clickDelaySamplesAreStableAndBounded();
        unknownPlayersHaveNoBotEvidence();
        packetPatternsMatchReference();
        wTapAlwaysFinishesAndCanBeCancelled();
        damageRequiresAnObservedDecrease();
        System.out.println("CombatSupportAlgorithmsTest: PASS (7 groups)");
    }

    private static void heldClickTimingIsIndependentOfPollingFrequency() {
        check(clicksAtEightCps(1) == 80, "8 CPS must preserve 2/3 tick remainder over ten seconds");
        check(clicksAtEightCps(25) == 80, "extra polls within a tick must not increase CPS");
        ClickerCadence cadence = new ClickerCadence();
        check(!cadence.poll(0L, 0, true, 125_000_000L), "new press leaves its first click to native input");
        cadence.recordNativeClick(1L, 0, 125_000_000L);
        check(!cadence.poll(50_000_000L, 1, true, 125_000_000L), "native click must start a fresh deadline");
    }

    private static int clicksAtEightCps(int pollsPerTick) {
        ClickerCadence cadence = new ClickerCadence();
        cadence.poll(0L, 0, true, 125_000_000L);
        int clicks = 0;
        for (int tick = 1; tick <= 200; tick++) {
            for (int poll = 0; poll < pollsPerTick; poll++) {
                if (cadence.poll(tick * 50_000_000L, tick, true, 125_000_000L)) clicks++;
            }
        }
        return clicks;
    }

    private static void releaseAndLagDoNotBankClicks() {
        ClickerCadence cadence = new ClickerCadence();
        cadence.poll(0L, 0, true, 100_000_000L);
        check(cadence.poll(5_000_000_000L, 100, true, 100_000_000L), "lag may allow one current click");
        check(!cadence.poll(5_000_000_000L, 100, true, 100_000_000L), "lag may not emit a second same-tick click");
        check(!cadence.poll(5_050_000_000L, 101, true, 100_000_000L), "lag must not bank catch-up clicks");
        check(!cadence.poll(6_000_000_000L, 120, false, 100_000_000L), "release stops clicks");
        check(!cadence.poll(10_000_000_000L, 200, true, 100_000_000L), "repress has no stale synthetic click");
        check(!cadence.poll(10_050_000_000L, 201, true, 100_000_000L), "repress must observe the new interval");
        check(cadence.poll(10_100_000_000L, 202, true, 100_000_000L), "held input resumes normally");
        cadence.reset();
        check(!cadence.poll(20_000_000_000L, 400, true, 100_000_000L), "world/disable reset clears pending click");
    }

    private static void clickDelaySamplesAreStableAndBounded() {
        ClickDelayCalculator delay = new ClickDelayCalculator(20.0, 1.0);
        long sample = delay.getClickDelayNanos();
        for (int i = 0; i < 100; i++) {
            check(delay.getClickDelayNanos() == sample, "deadline queries must not resample random CPS");
        }
        delay.setMinMax(Double.NaN, Double.POSITIVE_INFINITY);
        check(delay.getClickDelayNanos() == 125_000_000L, "nonfinite CPS uses the finite 8 CPS fallback");
        delay.setMinMax(-100.0, 1_000.0);
        for (int i = 0; i < 100; i++) {
            long interval = delay.nextClickDelay();
            check(interval >= 50_000_000L && interval <= 1_000_000_000L, "imported CPS must stay within 1..20");
        }
    }

    private static void unknownPlayersHaveNoBotEvidence() {
        BotEvidence evidence = new BotEvidence();
        check(!evidence.hasInvalidGround(10), "new/unknown player must not be a bot");
        for (int i = 0; i < 200; i++) evidence.movement(true, false);
        check(!evidence.hasInvalidGround(10), "ordinary grounded movement is neutral");
        for (int i = 0; i < 9; i++) evidence.movement(true, true);
        check(!evidence.hasInvalidGround(10), "isolated suspicious updates remain below threshold");
        evidence.movement(true, true);
        check(evidence.hasInvalidGround(10), "repeated positive evidence crosses the configured threshold");
        evidence.movement(false, true);
        check(evidence.violations() == 5 && !evidence.hasInvalidGround(10), "valid airborne updates halve violation evidence");
        check(!new BotEvidence().hasInvalidGround(10), "a replacement entity starts with no old evidence");
    }

    private static void packetPatternsMatchReference() {
        CriticalPacketPatterns.Move[] ncp = CriticalPacketPatterns.forMode("NCP", 1, true);
        check(ncp.length == 3 && ncp[0].offset() == 0.11 && ncp[1].offset() == 0.1100013579
                && ncp[2].offset() == 0.0000013579, "NCP offsets must be exact and ordered");
        for (var packet : ncp) check(!packet.onGround(), "NCP packets must report airborne");
        var falling = CriticalPacketPatterns.forMode("Falling", 1, true);
        check(falling[0].offset() < falling[1].offset() && falling[2].offset() < falling[0].offset(), "Falling pattern must include a descending packet");
        check(CriticalPacketPatterns.forMode("Grim", 1, true).length == 0, "Grim must not inject on ground");
        check(CriticalPacketPatterns.forMode("Grim", 1, false)[0].offset() == -0.000001, "Grim airborne delta must match the reference");
        check(CriticalPacketPatterns.forMode("BlocksMC", 3, true).length == 0, "BlocksMC tick gate is required");
        var blocks = CriticalPacketPatterns.forMode("BlocksMC", 4, true);
        check(blocks.length == 2 && blocks[0].onGround() && !blocks[1].onGround(), "BlocksMC ground flags must remain ordered");
        check(CriticalPacketPatterns.forMode("OldNCP", 1, true)[0].offset() == 1.0e-9, "old config key maps to documented Low preset");
    }

    private static void wTapAlwaysFinishesAndCanBeCancelled() {
        WTapSequence sequence = new WTapSequence();
        check(sequence.begin(2, 2), "first attack starts sequence");
        check(!sequence.begin(0, 10), "additional attacks must not extend a running sequence");
        check(!sequence.blockNextInput() && !sequence.blockNextInput(), "delay counts real input ticks");
        check(sequence.blockNextInput() && sequence.blockNextInput(), "movement is blocked for configured ticks");
        check(!sequence.blockNextInput() && !sequence.isActive(), "movement must automatically recover");
        sequence.begin(0, 3);
        check(sequence.blockNextInput(), "zero delay may block the next input");
        sequence.reset();
        check(!sequence.blockNextInput() && !sequence.isActive(), "disable/world/release cancellation must restore input");
        sequence.begin(-5, 999);
        for (int i = 0; i < 10; i++) check(sequence.blockNextInput(), "imported hold length is capped at ten ticks");
        check(!sequence.blockNextInput(), "out-of-range config cannot leave movement blocked");
    }

    private static void damageRequiresAnObservedDecrease() {
        DamageObservation noUpdate = new DamageObservation(0L, 20.0F, 5.0F);
        check(noUpdate.observe(100_000_000L, 20.0F) == null, "hurt animation with unchanged health is not zero damage");
        check(noUpdate.observe(800_000_000L, 19.0F) == null && noUpdate.isFinished(800_000_000L), "late damage must not be attributed to an expired attack");
        DamageObservation hit = new DamageObservation(0L, 24.0F, 5.0F);
        check(hit.observe(200_000_000L, 21.0F) == 3.0F, "health plus absorption decrease is a valid observation");
        check(hit.observe(250_000_000L, 20.0F) == null, "each attack window produces at most one sample");
        DamageObservation healed = new DamageObservation(0L, 15.0F, 5.0F);
        check(healed.observe(50_000_000L, 17.0F) == null && healed.isFinished(50_000_000L), "healing invalidates an ambiguous attack window");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
