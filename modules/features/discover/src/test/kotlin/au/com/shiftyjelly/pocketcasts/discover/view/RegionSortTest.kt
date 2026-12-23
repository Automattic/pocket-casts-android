package au.com.shiftyjelly.pocketcasts.discover.view

import au.com.shiftyjelly.pocketcasts.servers.model.DiscoverRegion
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class RegionSortTest {

    @Test
    fun `sorts by localized name with the locale's collation`() {
        val names = listOf("Österreich", "Weltweit", "Polen", "Deutschland", "Norwegen", "Dänemark", "Australien")
        val regions = names.map { DiscoverRegion(name = it, flag = "", code = it) }

        val sorted = regions.sortedByLocalizedName(localize = { it }, locale = Locale.GERMANY)

        assertEquals(
            listOf("Australien", "Dänemark", "Deutschland", "Norwegen", "Österreich", "Polen", "Weltweit"),
            sorted.map { it.name },
        )
    }

    @Test
    fun `sorts by the localized name, not the server name`() {
        val regions = listOf(
            DiscoverRegion(name = "germany", flag = "", code = "de"),
            DiscoverRegion(name = "austria", flag = "", code = "at"),
        )
        val germanNames = mapOf("germany" to "Deutschland", "austria" to "Österreich")

        val sorted = regions.sortedByLocalizedName(localize = { germanNames.getValue(it) }, locale = Locale.GERMANY)

        assertEquals(listOf("de", "at"), sorted.map { it.code })
    }
}
