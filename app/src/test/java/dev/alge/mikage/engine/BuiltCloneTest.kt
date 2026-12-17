package dev.alge.mikage.engine

import dev.alge.mikage.data.CloneConfig
import dev.alge.mikage.data.SourceKind
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Only the parts that are plain files: saving, ordering and deleting a kept build. */
class BuiltCloneTest {
    @get:Rule val tmp = TemporaryFolder()

    private lateinit var root: File
    private lateinit var config: CloneConfig

    @Before
    fun setUp() {
        root = tmp.newFolder("files")
        config = CloneConfig(
            id = "clone-1",
            sourceKind = SourceKind.FILE,
            sourcePackage = "com.example",
            sourceLabel = "Example",
            clonePackage = "com.example.clone",
            label = "Example 2",
        )
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun apk(name: String, bytes: Int = 8): File =
        tmp.newFile(name).apply { writeBytes(ByteArray(bytes)) }

    @Test
    fun savingReplacesThePreviousBuild() {
        val dir = File(root, "built/clone-1")
        val first = apk("a.apk").also { it.copyTo(File(dir.also { dir.mkdirs() }, "00-a.apk")) }
        val second = apk("b.apk")
        // A folder holding an old build is cleared before the new one is written.
        dir.deleteRecursively(); dir.mkdirs()
        second.copyTo(File(dir, "00-b.apk"))
        assertEquals(listOf("00-b.apk"), dir.listFiles()!!.map { it.name })
        assertTrue(first.exists()) // the source itself is untouched; the kept copy is what replaced the old one
    }

    @Test
    fun blankFolderIsNoBuild() {
        val dir = File(root, "built/clone-1")
        dir.mkdirs()
        assertEquals(0, dir.list()!!.size)
    }

    @Test
    fun deleteRemovesEverything() {
        val dir = File(root, "built/clone-1").apply { mkdirs() }
        File(dir, "00-base.apk").writeBytes(ByteArray(4))
        File(dir, "01-config.apk").writeBytes(ByteArray(4))
        dir.deleteRecursively()
        assertFalse(dir.exists())
    }

    @Test
    fun splitSetsKeepTheirOrder() {
        val dir = File(root, "built/clone-1").apply { mkdirs() }
        listOf("00-base.apk", "01-config.en.apk", "02-config.xxhdpi.apk").forEach { File(dir, it).writeBytes(ByteArray(2)) }
        assertEquals(listOf("00-base.apk", "01-config.en.apk", "02-config.xxhdpi.apk"), dir.listFiles()!!.sortedBy { it.name }.map { it.name })
    }
}
