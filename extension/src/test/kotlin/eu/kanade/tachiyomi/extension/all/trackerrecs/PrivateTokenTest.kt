package eu.kanade.tachiyomi.extension.all.trackerrecs

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

/** The token must not stay under a key that the apps put in every backup. */
class PrivateTokenTest {
    private fun moved(vararg saved: Pair<String, String>): Map<String, String> {
        val values = saved.toMap().toMutableMap()
        PrivateToken.move(fakePrefs(values))
        return values
    }

    @Test fun keyIsOneTheAppsTreatAsPrivate() = assertTrue(PrivateToken.KEY.startsWith("__PRIVATE_"))

    @Test fun savedTokenIsMoved() =
        assertEquals(mapOf(PrivateToken.KEY to "mb-1", "anilist_user" to "me"), moved(PrivateToken.OLD_KEY to "mb-1", "anilist_user" to "me"))

    @Test fun newerTokenStays() =
        assertEquals(mapOf(PrivateToken.KEY to "mb-2"), moved(PrivateToken.OLD_KEY to "mb-1", PrivateToken.KEY to "mb-2"))

    @Test fun emptyNewTokenDoesNotHideTheOldOne() =
        assertEquals(mapOf(PrivateToken.KEY to "mb-1"), moved(PrivateToken.OLD_KEY to "mb-1", PrivateToken.KEY to ""))

    @Test fun emptyOldTokenIsJustRemoved() = assertEquals(emptyMap<String, String>(), moved(PrivateToken.OLD_KEY to ""))

    @Test fun nothingToMove() = assertEquals(mapOf(PrivateToken.KEY to "mb-1"), moved(PrivateToken.KEY to "mb-1"))

    private fun fakePrefs(values: MutableMap<String, String>): SharedPreferences {
        val changes = mutableListOf<() -> Unit>()
        lateinit var editor: SharedPreferences.Editor
        editor = fake { name, args ->
            when (name) {
                "putString" -> editor.also { changes += { values[args[0] as String] = args[1] as String } }
                "remove" -> editor.also { changes += { values.remove(args[0] as String) } }
                "apply" -> changes.forEach { it() }
                else -> error(name)
            }
        }
        return fake { name, args ->
            when (name) {
                "contains" -> args[0] in values
                "getString" -> values[args[0] as String] ?: args[1]
                "edit" -> editor
                else -> error(name)
            }
        }
    }

    private inline fun <reified T> fake(crossinline answer: (String, Array<Any?>) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args ->
            answer(method.name, args ?: emptyArray())
        } as T
}
