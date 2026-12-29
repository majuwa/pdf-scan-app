package de.majuwa.android.pdfscan

import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Nothing of the app may leave the device through a backup or a transfer to another one. */
class BackupRulesTest {
    private val rules =
        DocumentBuilderFactory
            .newInstance()
            .newDocumentBuilder()
            .parse(File("src/main/res/xml/data_extraction_rules.xml"))

    @Test
    fun `every domain is excluded from backup and transfer`() {
        listOf("cloud-backup", "device-transfer").forEach { section ->
            val excludes = (rules.getElementsByTagName(section).item(0) as Element).getElementsByTagName("exclude")
            val domains = List(excludes.length) { (excludes.item(it) as Element).getAttribute("domain") }

            assertEquals(listOf("root", "file", "database", "sharedpref", "external"), domains)
        }
    }
}
