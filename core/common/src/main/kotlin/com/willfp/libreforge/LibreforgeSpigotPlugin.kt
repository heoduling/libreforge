package com.willfp.libreforge

import com.willfp.eco.core.Eco
import com.willfp.eco.core.EcoPlugin
import com.willfp.eco.core.Prerequisite
import com.willfp.eco.core.bstats.EcoMetricsChart
import com.willfp.eco.core.command.impl.PluginCommand
import com.willfp.eco.core.display.DisplayModule
import com.willfp.eco.core.integrations.IntegrationLoader
import com.willfp.eco.core.integrations.afk.AFKManager
import com.willfp.eco.core.blocks.Blocks
import com.willfp.eco.core.entities.Entities
import com.willfp.eco.core.items.Items
import com.willfp.eco.util.ClassUtils
import com.willfp.libreforge.commands.CommandLibreforge
import com.willfp.libreforge.conditions.Conditions
import com.willfp.libreforge.commands.custom.CustomCommands
import com.willfp.libreforge.configs.ChainsYml
import com.willfp.libreforge.configs.CommandsYml
import com.willfp.libreforge.configs.PlaceholdersYml
import com.willfp.libreforge.configs.TagsYml
import com.willfp.libreforge.configs.shutdownLrcdbThread
import com.willfp.libreforge.configs.lrcdb.CommandLrcdb
import com.willfp.libreforge.display.ItemFlagDisplay
import com.willfp.libreforge.effects.Effects
import com.willfp.libreforge.effects.arguments.custom.CustomEffectArguments
import com.willfp.libreforge.effects.impl.bossbar.BossBarProgressPlaceholder
import com.willfp.libreforge.filters.Filters
import com.willfp.libreforge.filters.impl.AttackCooldownSnapshot
import com.willfp.libreforge.filters.impl.clearAttackCooldownSnapshots
import com.willfp.libreforge.integrations.auraskills.AuraSkillsIntegration
import com.willfp.libreforge.integrations.axplugins.axenvoy.AxEnvoyIntegration
import com.willfp.libreforge.integrations.axplugins.axtrade.AxTradeIntegration
import com.willfp.libreforge.integrations.bettermodel.BetterModelIntegration
import com.willfp.libreforge.integrations.citizens.CitizensIntegration
import com.willfp.libreforge.integrations.custom_blocks.craftengine.CraftEngineIntegration
import com.willfp.libreforge.integrations.custom_blocks.itemsadder.ItemsAdderIntegration
import com.willfp.libreforge.integrations.custom_blocks.nexo.NexoIntegration
import com.willfp.libreforge.integrations.custom_blocks.oraxen.OraxenIntegration
import com.willfp.libreforge.integrations.terra.TerraIntegration
import com.willfp.libreforge.integrations.terraformgenerator.TerraformGeneratorIntegration
import com.willfp.libreforge.integrations.edprisoncore.EdPrisonCoreIntegration
import com.willfp.libreforge.integrations.fancynpcs.FancyNPCsIntegration
import com.willfp.libreforge.integrations.huskintegration.huskclaims.HuskClaimsIntegration
import com.willfp.libreforge.integrations.huskintegration.husktowns.HuskTownsIntegration
import com.willfp.libreforge.integrations.jobs.JobsIntegration
import com.willfp.libreforge.integrations.lands.LandsIntegration
import com.willfp.libreforge.integrations.levelledmobs.LevelledMobsIntegration
import com.willfp.libreforge.integrations.mcmmo.McMMOIntegration
import com.willfp.libreforge.integrations.modelengine.ModelEngineIntegration
import com.willfp.libreforge.integrations.mythicmobs.MythicMobsIntegration
import com.willfp.libreforge.integrations.paper.PaperIntegration
import com.willfp.libreforge.integrations.paper.impl.EffectDropPickupItem
import com.willfp.libreforge.integrations.paper.impl.TriggerTridentAttack
import com.willfp.libreforge.integrations.purpur.PurpurIntegration
import com.willfp.libreforge.integrations.scyther.ScytherIntegration
import com.willfp.libreforge.integrations.shopkeepers.ShopkeepersIntegration
import com.willfp.libreforge.integrations.tab.TabIntegration
import com.willfp.libreforge.integrations.tmmobcoins.TMMobcoinsIntegration
import com.willfp.libreforge.integrations.ultimatemobcoins.UltimateMobCoinsIntegration
import com.willfp.libreforge.integrations.vault.VaultIntegration
import com.willfp.libreforge.integrations.votifier.VotifierIntegration
import com.willfp.libreforge.integrations.worldguard.WorldGuardIntegration
import com.willfp.libreforge.integrations.xiaomomiplugins.customcrops.CustomCropsIntegration
import com.willfp.libreforge.integrations.pyrofishingpro.PyroFishingProIntegration
import com.willfp.libreforge.integrations.xiaomomiplugins.customfishing.CustomFishingIntegration
import com.willfp.libreforge.levels.LevelTypes
import com.willfp.libreforge.mutators.Mutators
import com.willfp.libreforge.levels.placeholder.ItemDataPlaceholder
import com.willfp.libreforge.levels.placeholder.ItemLevelPlaceholder
import com.willfp.libreforge.levels.placeholder.ItemPointsPlaceholder
import com.willfp.libreforge.levels.placeholder.ItemProgressPlaceholder
import com.willfp.libreforge.levels.placeholder.ItemXPPlaceholder
import com.willfp.libreforge.levels.placeholder.ItemXPRequiredPlaceholder
import com.willfp.libreforge.placeholders.CustomPlaceholders
import com.willfp.libreforge.tags.CustomBlockTag
import com.willfp.libreforge.tags.CustomEntityTag
import com.willfp.libreforge.tags.CustomTag
import com.willfp.libreforge.triggers.DispatchedTriggerFactory
import com.willfp.libreforge.triggers.Triggers
import com.willfp.libreforge.triggers.impl.TriggerTridentHit
import com.willfp.libreforge.triggers.placeholders.impl.TriggerPlaceholderHits
import com.willfp.libreforge.slot.internal.EquipmentReaders
import org.bukkit.Bukkit
import org.bukkit.event.Listener

internal lateinit var plugin: LibreforgeSpigotPlugin
    private set

internal data class RefreshSettings(
    val pickupEnabled: Boolean,
    val pickupRequireMeta: Boolean,
    val entitiesEnabled: Boolean,
    val entityInterval: Long,
    val skipAfkPlayers: Boolean
)

@Volatile
internal var refreshSettings = RefreshSettings(
    pickupEnabled = true,
    pickupRequireMeta = true,
    entitiesEnabled = true,
    entityInterval = 60L,
    skipAfkPlayers = true
)
    private set

class LibreforgeSpigotPlugin : EcoPlugin() {
    val chainsYml = ChainsYml(this)
    val tagsYml = TagsYml(this)
    val placeholdersYml = PlaceholdersYml(this)
    val commandsYml = CommandsYml(this)

    val dispatchedTriggerFactory = DispatchedTriggerFactory(this)

    private var hasLoaded = false

    private val configCategories = listOf(
        LevelTypes,
        CustomEffectArguments
    )

    private val displayModule = ItemFlagDisplay(this)
    private var configuredChainIds = emptySet<String>()

    init {
        plugin = this
    }

    override fun handleLoad() {
        for (category in configCategories) {
            category.copyConfigs(this)
            category.reload(this)
        }
    }

    override fun handleEnable() {
        logger.info(
            if (EquipmentReaders.initialize()) "Native equipment empty-slot filtering enabled"
            else "Bukkit equipment scanning selected"
        )
        onDisable { clearAttackCooldownSnapshots() }

        if (this.configYml.getBool("show-libreforge-info")) {
            this.logger.info("")
            this.logger.info("Hey, what's this plugin doing here? I didn't install it!")
            this.logger.info("libreforge is the effects system for plugins like EcoEnchants,")
            this.logger.info("EcoJobs, EcoItems, etc. If you're looking for config options for")
            this.logger.info("things like cooldown messages, lrcdb, and stuff like that, you'll")
            this.logger.info("find it under /plugins/libreforge")
            this.logger.info("")
            this.logger.info("Don't worry about updating libreforge, it's handled automatically!")
            this.logger.info("")
        }

        if (Prerequisite.HAS_PAPER.isMet) {
            PaperIntegration.load(this)
        }

        if (ClassUtils.exists("org.purpurmc.purpur.event.inventory.AnvilTakeResultEvent")
        ) {
            PurpurIntegration.load(this)
        }


        pointsPlaceholder(this).register()
        globalPointsPlaceholder(this).register()
        ItemPointsPlaceholder(this).register()
        ItemLevelPlaceholder(this).register()
        // Register required first because it technically matches the pattern of "xp"
        ItemXPRequiredPlaceholder(this).register()
        ItemXPPlaceholder(this).register()
        ItemProgressPlaceholder(this).register()
        ItemDataPlaceholder(this).register()
        BossBarProgressPlaceholder(this).register()
    }

    override fun handleDisable() {
        com.willfp.libreforge.integrations.mythicmobs.HitBridge.disconnect(this)
        shutdownLrcdbThread()
        TriggerTridentHit.clearSnapshots()
        TriggerTridentAttack.clearSnapshots()
        TriggerPlaceholderHits.clearAll()
        EffectDropPickupItem.clearAll()
        ItemRefreshListener.clearPendingPickupRefreshes()
        EntityRefreshListener.clear()
        clearAllHolderState()
    }

    override fun handleReload() {
        refreshSettings = RefreshSettings(
            pickupEnabled = configYml.getBool("refresh.pickup.enabled"),
            pickupRequireMeta = configYml.getBool("refresh.pickup.require-meta"),
            entitiesEnabled = configYml.getBool("refresh.entities.enabled"),
            entityInterval = configYml.getInt("refresh.entities.interval").toLong(),
            skipAfkPlayers = configYml.getBool("refresh.players.skip-afk-players")
        )

        val replacementChains = buildMap {
            for (config in chainsYml.getSubsections("chains")) {
                put(
                    config.getString("id"),
                    Effects.compileChain(
                        config.getSubsections("effects"),
                        ViolationContext(this@LibreforgeSpigotPlugin, "chains.yml")
                    ) ?: continue
                )
            }
        }
        Effects.replaceChains(configuredChainIds, replacementChains)
        configuredChainIds = replacementChains.keys

        for (config in tagsYml.getSubsections("tags")) {
            Items.registerTag(CustomTag(config, this))
            Blocks.registerTag(CustomBlockTag(config, this))
            Entities.registerTag(CustomEntityTag(config, this))
        }

        for (customPlaceholder in this.placeholdersYml.getSubsections("placeholders")) {
            CustomPlaceholders.load(customPlaceholder, this)
        }

        Eco.get().beginCommandBatch()
        try {
            CustomCommands.clearAndUnregister()
            for (config in commandsYml.getSubsections("commands")) {
                CustomCommands.load(config, this)
            }
        } finally {
            Eco.get().endCommandBatch()
        }

        for (category in configCategories) {
            category.reload(this)
        }

        displayModule.reload()

        invalidateAllHolderCaches()

        hasLoaded = true
    }

    override fun createTasks() {
        dispatchedTriggerFactory.startTicking()

        // Poll for condition changes - staggered across 20 ticks by UUID to avoid per-tick spike.
        // Holders are presumed stable between events; pollEffects() skips the provider rescan.
        plugin.scheduler.runTimer(20, 1, PlayerPollTask())

        val settings = refreshSettings
        val entityPoll = EntityRefreshListener.pollingTask(settings.entitiesEnabled)
        if (entityPoll != null) {
            // The global task only walks weak references. Every live entity API access
            // happens after ownership has transferred to that entity's scheduler.
            plugin.scheduler.runTimer(30, settings.entityInterval, entityPoll)
        }

        // Poll for condition changes in global holders
        this.scheduler.runTimer(25, 20) {
            GlobalDispatcher.pollEffects()
        }
    }

    override fun loadListeners(): List<Listener> {
        val listeners = mutableListOf(
            EffectDataFixer,
            DependencyLifecycleFixer,
            ItemRefreshListener,
            EntityRefreshListener,
            AttackCooldownSnapshot
        )

        if (Prerequisite.HAS_PAPER.isMet) {
            listeners += PaperEffectDataFixer
        }

        return listeners
    }

    override fun loadIntegrationLoaders(): List<IntegrationLoader> {
        return listOf(
            IntegrationLoader("AuraSkills") { AuraSkillsIntegration.load(this) },
            IntegrationLoader("Jobs") { JobsIntegration.load(this) },
            IntegrationLoader("LevelledMobs") { LevelledMobsIntegration.load(this) },
            IntegrationLoader("mcMMO") { McMMOIntegration.load(this) },
            IntegrationLoader("Citizens") { CitizensIntegration.load(this) },
            IntegrationLoader("Scyther") { ScytherIntegration.load(this) },
            IntegrationLoader("Shopkeepers") { ShopkeepersIntegration.load(this) },
            IntegrationLoader("TMMobcoins") { TMMobcoinsIntegration.load(this) },
            IntegrationLoader("Vault") { VaultIntegration.load(this) },
            IntegrationLoader("WorldGuard") { WorldGuardIntegration.load(this) },
            IntegrationLoader("TAB") { TabIntegration.load(this) },
            IntegrationLoader("Terra") { TerraIntegration.load(this) },
            IntegrationLoader("TerraformGenerator") { TerraformGeneratorIntegration.load(this) },
            IntegrationLoader("AxEnvoy") { AxEnvoyIntegration.load(this) },
            IntegrationLoader("AxTrade") { AxTradeIntegration.load(this) },
            IntegrationLoader("Votifier") { VotifierIntegration.load(this) },
            IntegrationLoader("ModelEngine") { ModelEngineIntegration.load(this) },
            IntegrationLoader("BetterModel") { BetterModelIntegration.load(this) },
            IntegrationLoader("FancyNpcs") { FancyNPCsIntegration.load(this) },
            IntegrationLoader("UltimateMobCoins") { UltimateMobCoinsIntegration.load(this) },
            IntegrationLoader("HuskTowns") { HuskTownsIntegration.load(this) },
            IntegrationLoader("HuskClaims") { HuskClaimsIntegration.load(this) },
            IntegrationLoader("CustomCrops") { CustomCropsIntegration.load(this) },
            IntegrationLoader("CustomFishing") { CustomFishingIntegration.load(this) },
            IntegrationLoader("PyroFishingPro") { PyroFishingProIntegration.load(this) },
            IntegrationLoader("Lands") { LandsIntegration.load(this) },
            IntegrationLoader("EdPrison") { EdPrisonCoreIntegration.load(this) },
            IntegrationLoader("MythicMobs") { MythicMobsIntegration.load(this) },
            IntegrationLoader("Nexo") { NexoIntegration.load(this) },
            IntegrationLoader("Oraxen") { OraxenIntegration.load(this) },
            IntegrationLoader("ItemsAdder") { ItemsAdderIntegration.load(this) },
            IntegrationLoader("CraftEngine") { CraftEngineIntegration.load(this) }
        )
    }

    override fun getCustomCharts() = listOf(
        EcoMetricsChart.SingleLine("total_conditions") { Conditions.values().size },
        EcoMetricsChart.SingleLine("total_effects") { Effects.values().size },
        EcoMetricsChart.SingleLine("total_triggers") { Triggers.values().size },
        EcoMetricsChart.SingleLine("total_filters") { Filters.values().size },
        EcoMetricsChart.SingleLine("total_mutators") { Mutators.values().size },
        EcoMetricsChart.SingleLine("loaded_libreforge_plugins") { Plugins.values().size }
    )

    override fun loadPluginCommands(): List<PluginCommand> {
        return listOf(
            CommandLrcdb,
            CommandLibreforge
        )
    }

    override fun loadDisplayModules(): List<DisplayModule> {
        return listOf(
            displayModule
        )
    }

    private inner class PlayerPollTask : Runnable {
        private var slot = 0

        override fun run() {
            val currentSlot = slot
            slot = (slot + 1) % 20
            val settings = refreshSettings
            for (player in Bukkit.getOnlinePlayers()) {
                if ((player.uniqueId.leastSignificantBits.toInt() and Int.MAX_VALUE) % 20 != currentSlot) continue
                if (settings.skipAfkPlayers && AFKManager.isAfk(player)) continue
                SchedulerHelper.runTask(this@LibreforgeSpigotPlugin, player) {
                    player.toDispatcher().pollEffects()
                }
            }
        }
    }

    /**
     * Run a runnable when the plugin is enabled.
     */
    fun runWhenEnabled(runnable: () -> Unit) {
        if (hasLoaded) {
            runnable()
        } else {
            onCreateTasks(runnable)
        }
    }
}
