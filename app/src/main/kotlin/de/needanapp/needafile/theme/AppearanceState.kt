package de.needanapp.needafile.theme

import android.content.Context
import de.needanapp.design.theme.DarkWorld
import de.needanapp.design.theme.DesignStyle
import de.needanapp.design.theme.LightWorld
import de.needanapp.design.theme.ThemeSettings
import de.needanapp.design.theme.ThemeSettingsStore
import de.needanapp.design.theme.WorldGroup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** The appearance settings as last stored, for code outside of Compose (e.g. the launcher icon following the accent). */
object AppearanceState {
    @Volatile
    var current: ThemeSettings? = null
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * Sets what needafile offers, then follows the stored settings from now on. Call once from the Application, before
     * anything reads the appearance.
     */
    fun start(context: Context) {
        offerCalmWorlds()
        val store = ThemeSettingsStore(context.applicationContext)
        scope.launch { store.settings.collect { current = it } }
    }

    /**
     * needafile offers only the calm color worlds and the NeedAnApp style, Steel blue in light and dark by default. Earlier
     * worlds and the Myzel style chosen before 0.108 read as these defaults.
     */
    private fun offerCalmWorlds() {
        ThemeSettingsStore.worldGroups = setOf(WorldGroup.CALM)
        ThemeSettingsStore.styles = setOf(DesignStyle.NEEDANAPP)
        ThemeSettingsStore.defaults = ThemeSettings(lightWorld = LightWorld.STEEL_BLUE, darkWorld = DarkWorld.STEEL_BLUE)
    }
}
