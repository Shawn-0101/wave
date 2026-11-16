package paige.navic.ui.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AddressUtilTest {
	@Test
	fun homeNetworkAddressesAreLocal() {
		listOf("192.168.1.10", "10.0.0.5", "172.16.1.1", "169.254.1.1", "127.0.0.1").forEach {
			assertTrue(AddressUtil.isAddressLocal(it), it)
		}
	}

	@Test
	fun publicAddressesAreNotLocal() {
		assertFalse(AddressUtil.isAddressLocal("8.8.8.8"))
	}

	@Test
	fun unresolvableHostIsNotLocalAndDoesNotThrow() {
		assertFalse(AddressUtil.isAddressLocal("not a host"))
	}

	@Test
	fun barePrivateIpDefaultsToHttp() {
		assertEquals("http://192.168.1.10:4533", AddressUtil.normalizeServerUrl("192.168.1.10:4533"))
		assertEquals("192.168.1.10", AddressUtil.extractHostFromUri("192.168.1.10:4533"))
	}

	@Test
	fun bareHostnameDefaultsToHttps() {
		assertEquals("https://music.example.com", AddressUtil.normalizeServerUrl("music.example.com"))
		assertEquals("https://8.8.8.8:4533", AddressUtil.normalizeServerUrl("8.8.8.8:4533"))
	}

	@Test
	fun schemeIsLowercasedAndSlashesTrimmed() {
		assertEquals("https://Host.example/navidrome", AddressUtil.normalizeServerUrl(" HTTPS://Host.example/navidrome// "))
		assertEquals("http://10.0.0.2:4533", AddressUtil.normalizeServerUrl("http://10.0.0.2:4533/"))
	}

	@Test
	fun malformedAddressesAreRejected() {
		listOf("", "   ", "ftp://host", "http://", "has space.com", "http://host:99999").forEach {
			assertNull(AddressUtil.normalizeServerUrl(it), it)
		}
	}
}
