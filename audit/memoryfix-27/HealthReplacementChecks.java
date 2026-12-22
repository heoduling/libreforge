package review;

import com.willfp.libreforge.BonusHealthReplacement;
import com.willfp.libreforge.DispatcherKt;
import com.willfp.libreforge.HolderProviderKt;
import com.willfp.libreforge.effects.impl.EffectBonusHealth;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.bukkit.Bukkit;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/** Integration test only. Run on a disposable, fully equipped 24/24 player on its entity scheduler. */
public final class HealthReplacementChecks {
    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    public static void run(Plugin probe, Player player) {
        require(Bukkit.isOwnedByCurrentRegion(player), "owner");
        var dispatcher = DispatcherKt.toDispatcher(player);
        var effects = HolderProviderKt.getProvidedActiveEffects(dispatcher);
        var max = Objects.requireNonNull(player.getAttribute(Attribute.MAX_HEALTH));
        require(max.getValue() == 24 && player.getHealth() == 24, "fixture");
        var scoped = BonusHealthReplacement.Companion;
        var effect = EffectBonusHealth.INSTANCE;
        require(scoped.begin(dispatcher, effects, List.of()) == null, "plain removal");
        require(scoped.begin(dispatcher, List.of(), effects) == null, "plain addition");
        var calls = new ArrayList<String>();
        var outer = Objects.requireNonNull(scoped.begin(dispatcher, effects, effects));
        try {
            require(scoped.collect(effect, player, () -> calls.add("outer")), "first operation");
            var inner = Objects.requireNonNull(scoped.begin(dispatcher, effects, effects));
            try {
                require(scoped.collect(effect, player, () -> calls.add("inner")), "nested operation");
            } finally {
                inner.finish();
            }
            require(scoped.collect(effect, player, () -> {
                calls.add("exception");
                throw new IllegalStateException("injected-health-test-only");
            }), "restore outer context");
            require(scoped.collect(effect, player, () -> {
                calls.add("last");
                max.setBaseValue(18);
            }), "final operation");
        } finally {
            outer.finish();
        }
        require(calls.isEmpty(), "work ran inline");
        require(!scoped.collect(effect, player, () -> calls.add("leaked")), "context escaped");
        player.getScheduler().runDelayed(probe, task -> {
            try {
                require(Bukkit.isOwnedByCurrentRegion(player), "lost owner");
                require(calls.equals(List.of("inner", "outer", "exception", "last")), calls.toString());
                require(max.getValue() == 22 && player.getHealth() == 22, "final upper bound");
                require(!scoped.collect(effect, player, () -> {}), "delayed context leak");
                probe.getLogger().info("HEALTH_BATCH_CHECKS_PASS " + calls);
            } catch (Throwable error) {
                probe.getLogger().severe("[GATEREVIEW] FAIL " + error);
            } finally {
                max.setBaseValue(20);
            }
        }, null, 3);
    }
}
