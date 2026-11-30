package cn.toside.music.nativeapp.ui.navigation

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/**
 * Regression test for circular static initialization in Screen navigation items.
 * Ensures accessing Screen.Leaderboard first does not cause Screen.items to contain null elements.
 */
class ScreenNavigationTest {

    @Test
    fun testScreenItemsNonNullWhenSubclassAccessedFirst() {
        val initialScreen = Screen.Leaderboard
        assertThat(initialScreen).isNotNull()

        val items = Screen.items
        assertThat(items).isNotNull()
        assertThat(items).hasSize(4)

        for (screen in items) {
            assertThat(screen).isNotNull()
            assertThat(screen.route).isNotEmpty()
            assertThat(screen.title).isNotEmpty()
            assertThat(screen.icon).isNotNull()
        }
    }
}
