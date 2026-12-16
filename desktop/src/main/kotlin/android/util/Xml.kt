package android.util

import org.kxml2.io.KXmlParser
import org.xmlpull.v1.XmlPullParser

/** Windows stand-in for android.util.Xml: the same kXML pull parser Android uses. */
object Xml {
    @JvmStatic
    fun newPullParser(): XmlPullParser = KXmlParser().apply {
        runCatching { setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, true) }
        runCatching { setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true) }
    }
}
