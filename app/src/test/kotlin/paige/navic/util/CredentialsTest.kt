/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package paige.navic.util

import kotlin.test.Test
import kotlin.test.assertEquals

class CredentialsTest {
	@Test
	fun `hides the login data of a Subsonic URL in an exception text`() {
		assertEquals(
			"Connect timeout has expired [url=http://10.0.0.2:4533/rest/ping.view?f=json&v=1.16.1&c=Navic&u=***&s=***&t=***, connect_timeout=3000 ms]",
			"Connect timeout has expired [url=http://10.0.0.2:4533/rest/ping.view?f=json&v=1.16.1&c=Navic&u=name&s=1a2b&t=3c4d, connect_timeout=3000 ms]"
				.withoutCredentials()
		)
	}

	@Test
	fun `hides a login parameter at the start and encoded values`() {
		assertEquals("GET /rest/stream?u=***&id=7&apiKey=***", "GET /rest/stream?u=a%40b&id=7&apiKey=k-1".withoutCredentials())
	}

	@Test
	fun `leaves other text alone`() {
		val text = "status=failed size=512 at Foo.kt:12"
		assertEquals(text, text.withoutCredentials())
	}
}
