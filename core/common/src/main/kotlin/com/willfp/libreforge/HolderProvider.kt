package com.willfp.libreforge

import com.github.benmanes.caffeine.cache.Cache
import com.github.benmanes.caffeine.cache.Caffeine
import com.willfp.libreforge.effects.EffectBlock
import com.willfp.libreforge.effects.impl.EffectAddHolder
import com.willfp.libreforge.effects.impl.EffectAddHolderToVictim
import com.willfp.libreforge.effects.impl.EffectBonusHealth
import com.willfp.libreforge.slot.ItemHolderFinder
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.event.Event
import org.bukkit.event.HandlerList
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit


/**
 * Provides the holders that are held by a player.
 */
interface HolderProvider {
    /**
     * Provide the holders.
     */
    fun provide(dispatcher: Dispatcher<*>): Collection<ProvidedHolder>
}

/**
 * A typed holder provider.
 */
interface TypedHolderProvider<T : Holder> : HolderProvider {
    override fun provide(dispatcher: Dispatcher<*>): Collection<TypedProvidedHolder<T>>
}

@Deprecated(
    "HolderProvideEvent now only fires when the holder set changes, not on every refresh. " +
    "Use HolderEnableEvent and HolderDisableEvent to react to holder additions and removals. " +
    "This event will be removed in a future version.",
    level = DeprecationLevel.WARNING
)
class HolderProvideEvent(
    val dispatcher: Dispatcher<*>,
    val holders: Collection<ProvidedHolder>
) : Event() {
    override fun getHandlers() = handlerList

    companion object {
        private val handlerList = HandlerList()

        @JvmStatic
        fun getHandlerList(): HandlerList {
            return handlerList
        }
    }
}

class HolderEnableEvent(
    val dispatcher: Dispatcher<*>,
    val holder: ProvidedHolder,
    val newHolders: Collection<ProvidedHolder>
) : Event() {
    override fun getHandlers() = handlerList

    companion object {
        private val handlerList = HandlerList()

        @JvmStatic
        fun getHandlerList(): HandlerList {
            return handlerList
        }
    }
}

class HolderDisableEvent(
    val dispatcher: Dispatcher<*>,
    val holder: ProvidedHolder,
    val previousHolders: Collection<ProvidedHolder>
) : Event() {
    override fun getHandlers() = handlerList

    companion object {
        private val handlerList = HandlerList()

        @JvmStatic
        fun getHandlerList(): HandlerList {
            return handlerList
        }
    }
}

@Deprecated(
    "Use ProvidedEffectBlock instead, this is no longer used and will be removed in a future version.",
    ReplaceWith("ProvidedEffectBlock"),
    DeprecationLevel.ERROR
)
data class ProvidedEffectBlocks(
    val holder: ProvidedHolder,
    val effects: Set<EffectBlock>
)

/**
 * EffectBlock provided by a holder.
 */
data class ProvidedEffectBlock(
    val effect: EffectBlock,
    val holder: ProvidedHolder
) : Comparable<ProvidedEffectBlock> {
    override fun compareTo(other: ProvidedEffectBlock): Int {
        return this.effect.weight - other.effect.weight
    }
}

private data class OwnedRegistration<T>(
    val owner: ClassLoader,
    val value: T
)

private val providers = CopyOnWriteArrayList<OwnedRegistration<HolderProvider>>()

@PublishedApi
internal fun registerHolderProviderOwnedBy(provider: HolderProvider, owner: ClassLoader): Boolean =
    providers.add(OwnedRegistration(owner, provider))

/**
 * Register a new holder provider.
 */
fun registerHolderProvider(provider: HolderProvider) =
    registerHolderProviderOwnedBy(provider, provider.javaClass.classLoader)

/**
 * Unregister a holder provider that is no longer active.
 */
fun unregisterHolderProvider(provider: HolderProvider) = providers.removeIf { it.value == provider }

/**
 * Release providers registered by a dependent plugin when that plugin is disabled.
 */
internal fun unregisterHolderProvidersOwnedBy(classLoader: ClassLoader) {
    providers.removeIf { it.owner === classLoader }
    refreshFunctions.removeIf { it.owner === classLoader }
    holderPlaceholderProviders.removeIf { it.owner === classLoader }
}

/**
 * Register a new holder provider for all possible dispatchers.
 */
fun registerGenericHolderProvider(provider: (Dispatcher<*>) -> Collection<ProvidedHolder>) =
    registerHolderProviderOwnedBy(object : HolderProvider {
        override fun provide(dispatcher: Dispatcher<*>) = provider(dispatcher)
    }, provider.javaClass.classLoader)

/**
 * Register a new holder provider for a specific type of dispatcher.
 */
inline fun <reified T> registerSpecificHolderProvider(noinline provider: (T) -> Collection<ProvidedHolder>) =
    registerHolderProviderOwnedBy(object : HolderProvider {
        override fun provide(dispatcher: Dispatcher<*>): Collection<ProvidedHolder> {
            return if (dispatcher.isType<T>()) {
                provider(dispatcher.get<T>()!!)
            } else {
                emptyList()
            }
        }
    }, provider.javaClass.classLoader)

fun registerSlotHolderFinderAsProvider(finder: ItemHolderFinder<*>) =
    registerHolderProviderOwnedBy(finder.toHolderProvider(), finder.javaClass.classLoader)

private val refreshFunctions = CopyOnWriteArrayList<OwnedRegistration<(Dispatcher<*>) -> Unit>>()

@PublishedApi
internal fun registerRefreshFunctionOwnedBy(function: (Dispatcher<*>) -> Unit, owner: ClassLoader) {
    refreshFunctions += OwnedRegistration(owner, function)
}

/**
 * Register a function to be called when a dispatcher's holders are refreshed.
 */
fun registerRefreshFunction(function: (Dispatcher<*>) -> Unit) {
    registerRefreshFunctionOwnedBy(function, function.javaClass.classLoader)
}

/**
 * Register a function to be called when a dispatcher's holders are refreshed for a specific dispatcher.
 */
inline fun <reified T> registerSpecificRefreshFunction(noinline function: (T) -> Unit) {
    registerRefreshFunctionOwnedBy({
        it.get<T>()?.let { t ->
            function(t)
        }
    }, function.javaClass.classLoader)
}

private val holderCooldown: Cache<UUID, Unit>? =
    plugin.configYml.getInt("refresh.cooldown").takeIf { it > 0 }?.let {
        Caffeine.newBuilder()
            .expireAfterWrite(it.toLong(), TimeUnit.MILLISECONDS)
            .build()
    }

/**
 * Update holders, effects, and call refresh functions.
 */
fun Dispatcher<*>.refreshHolders() {
    if (holderCooldown != null) {
        val isOnCooldown = holderCooldown.getIfPresent(this.uuid) != null
        if (isOnCooldown) {
            return
        }

        holderCooldown.put(this.uuid, Unit)
    }

    this.forceRefreshHolders()
}

/**
 * Forcibly refresh holders, ignoring cooldown.
 */
fun Dispatcher<*>.forceRefreshHolders() {
    this.forceCalculateHolders()
    this.updateEffects()
}

/**
 * Forcibly recalculate holders without reloading active permanent effects.
 */
internal fun Dispatcher<*>.forceCalculateHolders(): Collection<ProvidedHolder> {
    refreshFunctions.forEach { it.value(this) }
    return this.computeHolders().also {
        // Pre-populate cache so later holder lookups get a hit.
        holderCache.put(this.uuid, it)
    }
}

/**
 * Re-evaluate active effects against the current (possibly cached) holders.
 *
 * Used by the periodic polling task: holders are presumed stable between events,
 * so we skip the provider rescan and only re-check conditions. The holder cache
 * still expires naturally (4 s TTL), so providers are still rescanned periodically.
 * Event-based callers (equipment change, inventory click, etc.) use [refreshHolders]
 * or [forceRefreshHolders] which explicitly invalidate the cache.
 */
internal fun Dispatcher<*>.pollEffects() {
    refreshFunctions.forEach { it.value(this) }
    this.updateEffects()
}

private val holderPlaceholderProviders =
    CopyOnWriteArrayList<OwnedRegistration<(ProvidedHolder, Dispatcher<*>) -> Collection<NamedValue>>>()

@PublishedApi
internal fun registerPlaceholderProviderOwnedBy(
    provider: (ProvidedHolder, Dispatcher<*>) -> Collection<NamedValue>,
    owner: ClassLoader
) {
    holderPlaceholderProviders += OwnedRegistration(owner, provider)
}

/**
 * Register a function to generate placeholders for a holder.
 */
fun registerPlaceholderProvider(provider: (ProvidedHolder, Dispatcher<*>) -> Collection<NamedValue>) {
    registerPlaceholderProviderOwnedBy(provider, provider.javaClass.classLoader)
}

/**
 * Register a function to generate placeholders for a holder for any dispatcher.
 */
inline fun <reified T : Holder> registerHolderPlaceholderProvider(noinline provider: (T, Dispatcher<*>) -> Collection<NamedValue>) {
    registerPlaceholderProviderOwnedBy({ provided, dispatcher ->
        val holder = provided.holder
        if (holder is T) {
            provider(holder, dispatcher)
        } else {
            emptyList()
        }
    }, provider.javaClass.classLoader)
}

/**
 * Register a function to generate placeholders for a holder for a specific dispatcher.
 */
inline fun <reified T : Holder, reified R> registerSpecificHolderPlaceholderProvider(noinline provider: (T, R) -> Collection<NamedValue>) {
    registerPlaceholderProviderOwnedBy({ provided, dispatcher ->
        val holder = provided.holder
        if (holder is T && dispatcher.isType<R>()) {
            provider(holder, dispatcher.get<R>()!!)
        } else {
            emptyList()
        }
    }, provider.javaClass.classLoader)
}

/**
 * Generate placeholders for a holder.
 */
fun ProvidedHolder.generatePlaceholders(dispatcher: Dispatcher<*>): List<NamedValue> {
    return buildList {
        for (provider in holderPlaceholderProviders) {
            addAll(provider.value(this@generatePlaceholders, dispatcher))
        }
    }
}

private val previousHolders: com.github.benmanes.caffeine.cache.Cache<UUID, Collection<ProvidedHolder>> =
    Caffeine.newBuilder()
        .expireAfterAccess(30, TimeUnit.SECONDS)
        .build()

private val holderCache = Caffeine.newBuilder()
    .expireAfterWrite(4, TimeUnit.SECONDS)
    .build<UUID, Collection<ProvidedHolder>>()

// Read live sources without publishing new holder state. Timed grants end at quit.
internal fun Dispatcher<*>.effectsForHealthSave(): List<ProvidedEffectBlock> {
    refreshFunctions.forEach { it.value(this) }
    val temporary = EffectAddHolder.getHolders()[uuid]
    val victim = EffectAddHolderToVictim.getHolders()[uuid]
    return providers.flatMap { it.value.provide(this) }.filter { source ->
        val holder = source.holder
        holder.effects.any { block -> block.effects.any { it.effect === EffectBonusHealth } } &&
            temporary?.none { it === holder } != false && victim?.none { it === holder } != false
    }.getProvidedActiveEffects(this)
}

private fun Dispatcher<*>.computeHolders(): Collection<ProvidedHolder> {
    if (this is EntityDispatcher && this.dispatcher !is Player && !refreshSettings.entitiesEnabled) {
        return emptyList()
    }

    val holders = providers.flatMap { it.value.provide(this) }

    val old = previousHolders.getIfPresent(this.uuid) ?: emptyList()

    if (holders.isEmpty() && old.isEmpty()) {
        previousHolders.put(this.uuid, holders)
        return holders
    }

    val newByID = holders.associateBy { it.holder.id }
    val oldByID = old.associateBy { it.holder.id }

    // The maps already contain the membership and preserve first-key order /
    // last-holder selection. Do not allocate separate difference sets per scan.
    var changed = false
    for ((id, holder) in newByID) {
        if (!oldByID.containsKey(id)) {
            changed = true
            Bukkit.getPluginManager().callEvent(
                HolderEnableEvent(this, holder, holders)
            )
        }
    }

    for ((id, holder) in oldByID) {
        if (!newByID.containsKey(id)) {
            changed = true
            Bukkit.getPluginManager().callEvent(
                HolderDisableEvent(this, holder, old)
            )
        }
    }

    previousHolders.put(this.uuid, holders)

    if (changed) {
        @Suppress("DEPRECATION")
        Bukkit.getPluginManager().callEvent(
            HolderProvideEvent(this, holders)
        )
    }

    return holders
}

/**
 * The holders.
 */
val Dispatcher<*>.holders: Collection<ProvidedHolder>
    get() = holderCache.get(this.uuid) { computeHolders() }

/**
 * Get holders of a specific type.
 */
inline fun <reified T : Holder> Dispatcher<*>.getHoldersOfType(): Collection<T> {
    return this.holders.mapNotNull { it.holder as? T }
}

/**
 * Invalidate holder cache to force rescan.
 */
fun Dispatcher<*>.updateHolders() {
    holderCache.invalidate(this.uuid)
}

internal fun Dispatcher<*>.purgePreviousHolders() {
    previousHolders.invalidate(this.uuid)
    previousStates.remove(this.uuid)
}

internal fun invalidateAllHolderCaches() {
    holderCooldown?.invalidateAll()
    holderCache.invalidateAll()
    previousHolders.invalidateAll()
}

internal fun clearAllHolderState() {
    invalidateAllHolderCaches()
    previousStates.clear()
}

// Effects that were active on previous update
private val previousStates = ConcurrentHashMap<UUID, List<ProvidedEffectBlock>>()

/**
 * Get active effects for a [dispatcher] from holders mapped to the holder
 * that has provided them.
 */
fun Collection<ProvidedHolder>.getProvidedActiveEffects(dispatcher: Dispatcher<*>): List<ProvidedEffectBlock> {
    val blocks = mutableListOf<ProvidedEffectBlock>()

    for (holder in this) {
        if (holder.holder.conditions.areMet(dispatcher, holder)) {
            for (block in holder.getActiveEffects(dispatcher)) {
                blocks += ProvidedEffectBlock(block, holder)
            }
        }
    }

    return blocks.sorted()
}

/**
 * Get active effects for a [dispatcher].
 */
fun ProvidedHolder.getActiveEffects(dispatcher: Dispatcher<*>): Set<EffectBlock> {
    var first: EffectBlock? = null
    var multiple: LinkedHashSet<EffectBlock>? = null
    for (effect in holder.effects) {
        // Evaluate every occurrence, including duplicates, in the original order.
        if (!effect.conditions.areMet(dispatcher, this)) continue
        if (first == null) {
            first = effect
        } else if (multiple != null) {
            multiple.add(effect)
        } else if (effect != first) {
            multiple = LinkedHashSet<EffectBlock>(4)
            multiple.add(first)
            multiple.add(effect)
        }
    }
    return multiple ?: if (first == null) emptySet() else setOf(first)
}

/**
 * Recalculate active effects.
 */
fun Dispatcher<*>.calculateActiveEffects() =
    this.holders.getProvidedActiveEffects(this)

/**
 * The active effects.
 */
val Dispatcher<*>.activeEffects: List<EffectBlock>
    get() = previousStates[this.uuid]?.map { it.effect } ?: emptyList()

/**
 * The active effects mapped to the holder that provided them.
 */
val Dispatcher<*>.providedActiveEffects: List<ProvidedEffectBlock>
    get() = previousStates[this.uuid] ?: emptyList()

/**
 * Update the active effects.
 */
fun Dispatcher<*>.updateEffects() {
    val before = this.providedActiveEffects
    val currentHolders = this.holders

    if (before.isEmpty() && currentHolders.isEmpty()) {
        previousStates.remove(this.uuid)
        return
    }

    val after = currentHolders.getProvidedActiveEffects(this)

    if (after.isEmpty()) {
        previousStates.remove(this.uuid)
    } else {
        previousStates[this.uuid] = after
    }

    if (before == after) {
        // calculateActiveEffects() already returns a sorted list. Avoid building two
        // multiset-difference maps when every permanent effect is only being reloaded.
        for ((effect, holder) in after) {
            effect.disable(this, holder, isReload = true)
        }

        for ((effect, holder) in after) {
            effect.enable(this, holder, isReload = true)
        }
        return
    }

    // Permanent effects also have a run order, so we need to sort them.
    val added = (after without before).sorted()
    val removed = (before without after).sorted()

    val toReload = (after without added).sorted()
    val replacement = BonusHealthReplacement.begin(this, removed, added, toReload)
    try {
        for ((effect, holder) in removed) {
            effect.disable(this, holder)
        }

        for ((effect, holder) in added) {
            effect.enable(this, holder)
        }
    } finally {
        replacement?.finish()
    }

    // Reloading is now done by disabling all, then enabling all. Effect#reload is deprecated.
    // Since permanent effects are not allowed in chains, they are always done in the correct
    // order as mixing weights is not a concern.
    for ((effect, holder) in toReload) {
        effect.disable(this, holder, isReload = true)
    }

    for ((effect, holder) in toReload) {
        effect.enable(this, holder, isReload = true)
    }
}


/**
 * Removes all elements from the given [other] list that are contained in this list.
 *
 * Elements are only removed as many times as they are present.
 */
inline infix fun <reified T> Collection<T>.without(other: Collection<T>): List<T> {
    val counts = HashMap<T, Int>(other.size)
    for (element in other) {
        counts[element] = (counts[element] ?: 0) + 1
    }
    return filter { element ->
        val count = counts[element]
        if (count != null && count > 0) {
            counts[element] = count - 1
            false
        } else {
            true
        }
    }
}
