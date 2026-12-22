package paige.navic.playback.exoplayer.impl.listeners

import org.koin.core.component.KoinComponent

interface ExoDiscordIntegration : DeckListener, KoinComponent {
	companion object {
		const val DISCORD_APPLICATION_ID = "1554936646405984446"
	}
}
