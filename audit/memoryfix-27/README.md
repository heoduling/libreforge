# Regression checks for player bonus_health replacement

Run these as isolation tests on Folia with EcoArmor 2026.27.9 and an enderite set granting +4 HP. The Java helper and Python assertions are test files outside the production source set. They do not run under Gradle check.

Use the ArmorGateReview recording format. Capture the player health packets, owner-thread observations, effect activation and removal events, final modifiers, and a normal stop. Use the same core, probe and companion JARs for both sides. Start each process with a new world.

- control/trial-2 and candidate/trial-2 use the health write tracer. candidate/trial-4 repeats without instrumentation. Equip the full set, hold food below natural regeneration and reload EcoArmor three times without changing items. Fill before each trial. Do not force the refresh in these runs.
- matrixBase/trial-14 and matrixFix/trial-14 force refresh for controlled ordering. Include a pending change followed by real damage, two bonuses replaced together, ordinary removal, same-tick removal, changed limits, potion effects, travel, repeated reload, disconnect and death.
- dualBase/trial-20 and dualFix/trial-20 keep two players in independent regions and exercise different current health values and loadouts.
- fault/trial-4 adds HealthReplacementChecks.java to the test probe classpath. Call HealthReplacementChecks.run(probe, player) once at 24/24 on the owner thread. Record the fault case after the scheduled operations, refill and repeat a normal reload. Expect one injected exception, continued execution and no residual collection scope.

Run with Python 3 and assertions enabled.

    python verify_health.py <recording-directory> <baseline-26.jar> <built.jar>

The independent-source removal case is a separate historical issue. Do not treat an incorrect remaining +1 modifier as the desired health rule.
