package org.coepoe.app.lembar

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.util.Properties
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.xpath.XPathFactory

class ManifestQueriesTest {
    // Robolectric does not enforce package visibility, so read the merged manifest AGP points unit tests at.
    @Test
    fun `apps that process selected text are visible`() {
        val config = Properties()
        checkNotNull(javaClass.getResourceAsStream("/com/android/tools/test_config.properties")).use(config::load)
        val manifest =
            DocumentBuilderFactory
                .newInstance()
                .newDocumentBuilder()
                .parse(File(config.getProperty("android_merged_manifest")))

        val query =
            "count(/manifest/queries/intent[action/@*[name()='android:name']='android.intent.action.PROCESS_TEXT'" +
                " and data/@*[name()='android:mimeType']='text/plain'])"
        assertEquals("1", XPathFactory.newInstance().newXPath().evaluate(query, manifest))
    }
}
