package com.kamcig.film

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** The photo folder, with a simulated Android around it. */
@RunWith(RobolectricTestRunner::class) @Config(sdk = [36])
class StorageTest {
    /** Whatever lies next to an original goes with it, and a measurement finds its photo. */
    @Test fun originalsTakeTheirFilesAlong() { val dir = java.nio.file.Files.createTempDirectory("lib").toFile(); val c = object : android.content.ContextWrapper(RuntimeEnvironment.getApplication()) { override fun getFilesDir() = dir; override fun getCacheDir() = dir }
        val l = Library(c); val part = l.draft().apply { writeText("x") }; val pol = File(part.path + ".pol.part").apply { writeText("y") }; val p = l.add(part, "a", 1_800_000_000_000, Films["day50"].look, "", 1f, pol); assertTrue(l.measurement(p.id).readText() == "y" && !pol.exists()); File(l.original(p.id).path.removeSuffix("dng") + "mask").writeText("z")
        assertEquals(4, File(dir, "photos").listFiles()!!.size); l.remove(listOf(p.id)); assertEquals(0, File(dir, "photos").listFiles()!!.size); dir.deleteRecursively() }
}
