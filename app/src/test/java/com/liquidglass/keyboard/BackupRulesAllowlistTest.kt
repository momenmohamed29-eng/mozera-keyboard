package com.liquidglass.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Verifies the backup policy is a strict allowlist (review fix 1) by parsing
 * the real resource files and the manifest on the JVM.
 */
class BackupRulesAllowlistTest {
    private val allowedPrefs = "liquid_glass_prefs.xml"

    private fun xmlFile(relative: String): File {
        val candidates = listOf(File(relative), File("app/$relative"))
        return candidates.firstOrNull { it.exists() }
            ?: error("Cannot find $relative from ${File(".").absolutePath}")
    }

    private fun parse(relative: String): Element {
        val factory = DocumentBuilderFactory.newInstance()
        val document = factory.newDocumentBuilder().parse(xmlFile(relative))
        return document.documentElement
    }

    private fun elements(root: Element, tag: String): List<Element> {
        val nodes = root.getElementsByTagName(tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    @Test
    fun legacyBackupRulesAreAnAllowlistOfSettingsOnly() {
        val root = parse("src/main/res/xml/backup_rules.xml")
        assertEquals("full-backup-content", root.tagName)
        val includes = elements(root, "include")
        val excludes = elements(root, "exclude")
        assertEquals("Exactly one whitelisted preference file", 1, includes.size)
        assertEquals("sharedpref", includes[0].getAttribute("domain"))
        assertEquals(allowedPrefs, includes[0].getAttribute("path"))
        assertTrue("Allowlist does not depend on exclude rules", excludes.isEmpty())
        assertFalse(includes[0].getAttribute("path").contains("*"))
    }

    @Test
    fun dataExtractionRulesAreAllowlistForCloudAndDeviceTransfer() {
        val root = parse("src/main/res/xml/data_extraction_rules.xml")
        assertEquals("data-extraction-rules", root.tagName)
        listOf("cloud-backup", "device-transfer").forEach { sectionName ->
            val sections = elements(root, sectionName)
            assertEquals("One $sectionName section", 1, sections.size)
            val section = sections[0]
            val includes = elements(section, "include")
            val excludes = elements(section, "exclude")
            assertEquals("$sectionName whitelist has one entry", 1, includes.size)
            assertEquals("sharedpref", includes[0].getAttribute("domain"))
            assertEquals(allowedPrefs, includes[0].getAttribute("path"))
            assertTrue("$sectionName uses allowlist only", excludes.isEmpty())
        }
    }

    @Test
    fun sensitiveFilesAreNotInEitherAllowlist() {
        val sensitive = listOf(
            "mozera_smart_clipboard.xml",
            "mozera_saved_snippets.xml",
            "mozera_personal_lexicon.xml",
            "mozera_next_words.xml",
            "clipboard-images"
        )
        listOf(
            "src/main/res/xml/backup_rules.xml",
            "src/main/res/xml/data_extraction_rules.xml"
        ).forEach { path ->
            val root = parse(path)
            val includes = elements(root, "include")
            includes.forEach { include ->
                assertFalse("$path must not include ${include.getAttribute("path")}",
                    include.getAttribute("path") in sensitive)
                assertEquals("$path only includes sharedpref settings", "sharedpref",
                    include.getAttribute("domain"))
            }
        }
    }

    @Test
    fun manifestWiresBothRuleFilesAndKeepsBackupEnabled() {
        val manifest = xmlFile("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android:allowBackup=\"true\""))
        assertTrue(manifest.contains("android:fullBackupContent=\"@xml/backup_rules\""))
        assertTrue(manifest.contains("android:dataExtractionRules=\"@xml/data_extraction_rules\""))
        // Resource files must exist for the manifest references.
        assertTrue(xmlFile("src/main/res/xml/backup_rules.xml").exists())
        assertTrue(xmlFile("src/main/res/xml/data_extraction_rules.xml").exists())
    }
}
