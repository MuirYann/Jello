package com.mentalfrostbyte.jello.module.impl.combat.killaura;

/** Dependency-free regression checks; run this main with assertions implemented below. */
public final class CombatTimingCheck {
    private static int checks;
    private static final long TICK = 50_000_000L;

    public static void main(String[] args) {
        for (int cps = 1; cps <= 20; cps++) {
            ClickDelayCalculator delays = new ClickDelayCalculator(cps, cps);
            long expected = Math.round(1_000_000_000.0D / cps);
            for (int read = 0; read < 200; read++) {
                check(delays.getClickDelayNanos() == expected, "fixed CPS / stable reads: " + cps);
            }
            AttackClock clock = new AttackClock();
            int attacks = 0;
            for (long now = 0; now < 120_000_000_000L; now += TICK) {
                if (clock.isReady(now)) {
                    clock.consume(now, delays.nextClickDelay());
                    attacks++;
                }
                check(!clock.isReady(now), "no second attack in same tick");
            }
            check(Math.abs(attacks - cps * 120) <= 1,
                    "no integer-tick CPS loss: " + cps + " -> " + attacks);
        }

        ClickDelayCalculator random = new ClickDelayCalculator(16, 7);
        for (int i = 0; i < 100_000; i++) {
            long delay = random.nextClickDelay();
            check(delay >= 62_500_000L && delay <= 142_857_143L, "sample within normalized CPS range");
            check(random.getClickDelayNanos() == delay && random.getClickDelayNanos() == delay,
                    "read does not reroll click");
            random.setMinMax(16, 7);
            check(random.getClickDelayNanos() == delay, "unchanged settings do not reroll click");
        }
        random.setMinMax(Double.NaN, Double.POSITIVE_INFINITY);
        check(random.getClickDelayNanos() == 125_000_000L, "invalid CPS fallback");
        random.setMinMax(0, -1);
        check(random.getClickDelayNanos() == 1_000_000_000L, "one CPS supported without 400ms clamp");
        random.setMinMax(40, 30);
        check(random.getClickDelayNanos() == TICK, "upper CPS clamp");

        AttackClock clock = new AttackClock();
        check(clock.isReady(0), "first attack immediately eligible");
        clock.consume(0, 125_000_000L);
        check(!clock.isReady(100_000_000L) && clock.isReady(150_000_000L), "8 CPS deadline");
        clock.consume(150_000_000L, 125_000_000L);
        check(!clock.isReady(200_000_000L) && clock.isReady(250_000_000L), "fractional tick remainder retained");
        clock.consume(5_000_000_000L, 125_000_000L);
        check(!clock.isReady(5_000_000_000L) && !clock.isReady(5_100_000_000L)
                && clock.isReady(5_125_000_000L), "lag / aim / defensive stall cannot bank a burst");
        clock.reset();
        check(clock.isReady(5_000_000_000L), "idle reset");
        clock.consume(Long.MAX_VALUE - TICK, 125_000_000L);
        check(!clock.isReady(Long.MAX_VALUE), "monotonic wrap before deadline");
        check(clock.isReady(Long.MIN_VALUE + 75_000_000L), "monotonic wrap after deadline");
        System.out.println("CombatTimingCheck: " + checks + " assertions passed");
    }

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
