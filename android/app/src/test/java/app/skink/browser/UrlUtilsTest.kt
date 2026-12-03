package app.skink.browser

import app.skink.browser.data.SearchEngine
import app.skink.browser.data.UrlUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UrlUtilsTest {
    private val g = SearchEngine.GOOGLE

    @Test fun keepsFullUrls() = assertEquals("https://a.com/x?y=1", UrlUtils.resolve("https://a.com/x?y=1", g))
    @Test fun addsHttpsToHosts() = assertEquals("https://example.com", UrlUtils.resolve("example.com", g))
    @Test fun keepsPathAndPort() = assertEquals("https://example.com:8080/a?b#c", UrlUtils.resolve("example.com:8080/a?b#c", g))
    @Test fun localhostUsesHttp() = assertEquals("http://localhost:3000", UrlUtils.resolve("localhost:3000", g))
    @Test fun ipUsesHttp() = assertEquals("http://192.168.1.1/admin", UrlUtils.resolve("192.168.1.1/admin", g))
    @Test fun wordsBecomeSearch() = assertEquals("https://www.google.com/search?q=hello+world", UrlUtils.resolve("hello world", g))
    @Test fun singleWordIsSearch() = assertEquals("https://www.google.com/search?q=hello", UrlUtils.resolve("hello", g))
    @Test fun javascriptSchemeIsSearchNotExecuted() = assertTrue(UrlUtils.resolve("javascript:alert(1)", g).startsWith("https://www.google.com/search"))
    @Test fun aboutIsAllowed() = assertEquals("about:config", UrlUtils.resolve("about:config", g))
    @Test fun emptyStaysEmpty() = assertEquals("", UrlUtils.resolve("   ", g))
    @Test fun ddgTemplate() = assertEquals("https://duckduckgo.com/?q=a%26b", SearchEngine.DUCKDUCKGO.searchUrl("a&b"))
    @Test fun isUrl() { assertTrue(UrlUtils.isUrl("a.io")); assertFalse(UrlUtils.isUrl("two words")) }
    @Test fun hostStripsWww() = assertEquals("example.com", UrlUtils.host("https://www.example.com/a?b"))
    @Test fun hostIgnoresCredentialsAndPort() = assertEquals("example.com", UrlUtils.host("https://user:pw@example.com:8443/"))
}
