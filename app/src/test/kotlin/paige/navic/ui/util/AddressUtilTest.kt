package paige.navic.ui.util

import kotlin.test.Test
import kotlin.test.assertFalse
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
}
