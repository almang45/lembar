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
    fun `Google Translate is the only visible app that takes selected text`() {
        val config = Properties()
        checkNotNull(javaClass.getResourceAsStream("/com/android/tools/test_config.properties")).use(config::load)
        val manifest =
            DocumentBuilderFactory
                .newInstance()
                .newDocumentBuilder()
                .parse(File(config.getProperty("android_merged_manifest")))

        fun count(query: String) = XPathFactory.newInstance().newXPath().evaluate("count($query)", manifest)
        assertEquals(
            "1",
            count("/manifest/queries/package[@*[name()='android:name']='com.google.android.apps.translate']"),
        )
        assertEquals(
            "0",
            count("/manifest/queries/intent[action/@*[name()='android:name']='android.intent.action.PROCESS_TEXT']"),
        )
    }
}
