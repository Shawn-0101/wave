package paige.navic.util.network

import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NetworkRulesTest {
	private val httpsServer = "https://music.example.com".toHttpUrl()

	@Test
	fun alternateKeepsItsOwnSchemeAndPort() {
		val alt = parseAlternate("https://nas.local:8443", httpsServer)!!
		assertEquals("https", alt.scheme)
		assertEquals("nas.local", alt.host)
		assertEquals(8443, alt.port)
	}

	@Test
	fun barePrivateIpAlternateIsHttpOtherBareHostsKeepServerScheme() {
		assertEquals("http://192.168.1.10:4533/", parseAlternate("192.168.1.10:4533", httpsServer).toString())
		assertEquals("https://vpn.example.net/", parseAlternate("vpn.example.net", httpsServer).toString())
		assertNull(parseAlternate("  ", httpsServer))
	}

	@Test
	fun rewriteSwapsBasePathAndKeepsQuery() {
		val server = "https://music.example.com/navidrome".toHttpUrl()
		val alt = "http://192.168.1.10:4533".toHttpUrl()
		val request = "https://music.example.com/navidrome/rest/ping.view?u=a&f=json".toHttpUrl()
		assertEquals(
			"http://192.168.1.10:4533/rest/ping.view?u=a&f=json",
			rewriteToAlternate(request, server, alt).toString()
		)
	}

	@Test
	fun pingUrlHasNoCredentials() {
		assertEquals(
			"http://192.168.1.10:4533/rest/ping.view?f=json",
			pingUrl("http://192.168.1.10:4533".toHttpUrl()).toString()
		)
	}

	@Test
	fun socksProxyIsParsedIntoHostAndPort() {
		assertEquals("127.0.0.1" to 9050, parseSocksProxy("socks5://127.0.0.1:9050"))
		assertEquals("proxy.lan" to 1080, parseSocksProxy("socks://proxy.lan"))
		assertNull(parseSocksProxy("socks5://host:99999"))
		assertNull(parseSocksProxy("http://host:8080"))
	}
}
