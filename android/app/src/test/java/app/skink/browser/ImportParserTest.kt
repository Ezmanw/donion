package app.skink.browser

import app.skink.browser.data.ImportParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImportParserTest {
    private val json = """
      {"version":1,"source":"chrome","exportedAt":"2026-12-03T00:00:00Z",
       "cookies":[
         {"host":".a.com","name":"sid","value":"x","path":"/","expiresUnix":1893456000,"secure":true,"httpOnly":true,"sameSite":"lax"},
         {"host":"b.com","name":"s","value":"y","path":"/","expiresUnix":null,"secure":false,"httpOnly":false,"sameSite":"unspecified"},
         {"host":"","name":"bad","value":"z"}],
       "bookmarks":[{"title":"T","url":"https://t.com","folder":"Bar/News","addedUnix":5},{"title":"","url":"https://u.com","folder":"","addedUnix":null}]}
    """.trimIndent()

    @Test fun parsesCookiesAndSkipsInvalid() {
        val b = ImportParser.parseJson(json)
        assertEquals("chrome", b.source)
        assertEquals(2, b.cookies.size)
        assertEquals(1893456000L, b.cookies[0].expiresUnix)
        assertTrue(b.cookies[0].secure && b.cookies[0].httpOnly)
        assertNull(b.cookies[1].expiresUnix)
    }

    @Test fun parsesBookmarks() {
        val b = ImportParser.parseJson(json)
        assertEquals("Bar/News", b.bookmarks[0].folder)
        assertEquals("https://u.com", b.bookmarks[1].title) // empty title falls back to the URL
    }

    @Test(expected = IllegalArgumentException::class) fun rejectsWrongVersion() { ImportParser.parseJson("""{"version":2}""") }
    @Test(expected = IllegalArgumentException::class) fun rejectsGarbage() { ImportParser.parseJson("not json") }

    @Test fun parsesNetscapeHtmlWithFolders() {
        val html = """
          <!DOCTYPE NETSCAPE-Bookmark-file-1>
          <DL><p>
            <DT><A HREF="https://top.com" ADD_DATE="100">Top &amp; Co</A>
            <DT><H3>Bar</H3>
            <DL><p>
              <DT><H3>News</H3>
              <DL><p><DT><A HREF="https://bbc.co.uk">BBC</A></DL><p>
              <DT><A HREF="javascript:void(0)">skip</A>
            </DL><p>
          </DL><p>
        """.trimIndent()
        val list = ImportParser.parseBookmarksHtml(html)
        assertEquals(2, list.size)
        assertEquals("Top & Co", list[0].title); assertEquals("", list[0].folder); assertEquals(100L, list[0].addedUnix)
        assertEquals("Bar/News", list[1].folder)
    }
}
