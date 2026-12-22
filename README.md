<p align="center"><img src="docs/images/logo.webp" width="72" alt="Wave logo, a W half under a rainbow wave"></p>

<h1 align="center">Wave</h1>

<p align="center"><b>A music player for your own server, with a vinyl deck you can scratch.</b><br>
For Android, works offline, with no ads and no tracking.</p>

<p align="center">
  <a href="https://github.com/Shawn-0101/wave/releases"><img src="https://img.shields.io/github/v/release/Shawn-0101/wave?include_prereleases&label=version&color=2f4858" alt="Latest release"></a>
  <img src="https://img.shields.io/badge/Android-7.0%2B-2f4858" alt="Android 7.0 or later">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0-2f4858" alt="GPL-3.0 license"></a>
  <a href="https://codeberg.org/paige/Navic"><img src="https://img.shields.io/badge/based%20on-Navic%20by%20paige-2f4858" alt="Based on Navic by paige"></a>
</p>

<p align="center"><img src="docs/images/hero.webp" alt="Three screens of Wave: an artist page, the player and the vinyl deck"></p>

<div align="center">

### Download

**[Get the APK from the latest release](https://github.com/Shawn-0101/wave/releases)**

[Install](#install) · [Features](#features) · [Questions](#questions) · [Build it yourself](docs/building.md)

</div>

> [!IMPORTANT]
> **Wave is a fork of [Navic](https://codeberg.org/paige/Navic), made by [paige](https://codeberg.org/paige) and the Navic contributors.**
> They designed and wrote the app that Wave is built on, and most of what you see here is their work.
> If you like Wave, please visit and support [the original project](https://codeberg.org/paige/Navic) and [its website](https://navic.app).
>
> Wave is not affiliated with or supported by Navic. Report problems with Wave [here](https://github.com/Shawn-0101/wave/issues), not to them.

## What Wave adds to Navic

- **A vinyl deck.** The cover becomes a record that turns with the song. Drag it to scratch.
- **Visuals that move with the music.** Waves or a pulse in the background follow the sound, and the
  progress bar has flowing waves.
- **Crossfade and volume boost.** Songs blend into each other, and quiet music can get louder than the
  normal maximum of your phone.
- **For You.** Recommendations, radio and playlists from [ListenBrainz](https://listenbrainz.org), matched
  to the songs that are already in your library.
- **Standby.** Turn the phone on its side and it becomes a clean music display.
- **A better offline mode.** Stars, ratings, plays and playlist deletions made offline are saved and sent
  when your server answers again.
- **More than one server address.** Wave changes between your home address and your remote address by itself.
- **Less battery use**, a widget that follows every song change, and many bug fixes.

## Features

<table>
  <tr>
    <td width="33%" valign="top"><img src="docs/images/vinyl.webp" alt="The vinyl deck with an album cover on the record"><br><b>Vinyl deck</b><br>Scratch the record with your finger, with sound.</td>
    <td width="33%" valign="top"><img src="docs/images/waves.webp" alt="The player with waves in the colours of the cover"><br><b>Music waves</b><br>Waves behind the player rise and fall with the music, in the colours of the cover.</td>
    <td width="33%" valign="top"><img src="docs/images/queue.webp" alt="The play queue"><br><b>Queue</b><br>Drag songs to change the order.</td>
  </tr>
  <tr>
    <td width="33%" valign="top"><img src="docs/images/artist.webp" alt="An artist page with albums"><br><b>Artists</b><br>Albums and top songs in one place.</td>
    <td width="33%" valign="top"><img src="docs/images/album.webp" alt="An album page with its songs"><br><b>Albums</b><br>Play, shuffle, star, rate or download.</td>
    <td width="33%" valign="top"><img src="docs/images/albums.webp" alt="A grid of albums"><br><b>Your library</b><br>Every cover in a grid or a list.</td>
  </tr>
</table>

<p align="center"><img src="docs/images/progress-bar.webp" width="600" alt="The progress bar with small waves over the played part"><br><sub>The progress bar has small waves over the part that you already heard</sub></p>

<p align="center"><img src="docs/images/standby.webp" alt="Standby mode in landscape"><br><sub>Standby mode, with the phone on its side</sub></p>

- **Lyrics**: several lyric sources, and lines that follow the song
- **Sound**: crossfade, volume boost, equaliser, ReplayGain and transcoding\*
- **Offline**: download songs, albums or your full library, to the phone or an SD card
- **Playlists and radio**: make and edit playlists, and play internet radio stations
- **Everywhere**: home screen widgets, lock screen controls and Android Auto
- **Your look**: themes, accent colours and a layout that you can change

<sub>\* Your server must support it.</sub>

## Install

You need Android 7.0 or later and a music server that supports the Subsonic API, for example
[Navidrome](https://www.navidrome.org), [gonic](https://github.com/sentriz/gonic) or
[LMS](https://github.com/epoupon/lms).

1. Open [Releases](https://github.com/Shawn-0101/wave/releases) on your phone and download `Wave.fdroid.apk`.
2. Open the file. If Android asks, allow your browser to install apps.
3. Open Wave. Type the address of your server, your user name and your password.
4. Wait for the first sync. Your library is then on the phone, also when you are offline.

**Optional, for the For You page:** open the ListenBrainz settings in Wave, then add your ListenBrainz
user name and token.

Wave installs beside Navic. It does not replace it or change its data.

## Questions

<details>
<summary><b>Does Wave include music?</b></summary>

No. Wave plays the music that is on your own server.

</details>

<details>
<summary><b>Where does my data go?</b></summary>

Wave has no analytics, no ads and no account. It connects to your music server, and to the services that
you use in the app, such as ListenBrainz and the lyric sources. Keys for those services are encrypted on
the phone.

</details>

<details>
<summary><b>Is it safe to use an <code>http://</code> address?</b></summary>

Only on a network that you trust, such as your home network or a VPN. With `http://`, other people on
the same network can read what you send. Use `https://` for a server that you can reach from the internet.

</details>

<details>
<summary><b>Why does Android warn me when I install it?</b></summary>

Android shows this message for apps that do not come from the Play Store. Download Wave only from this
repository. You can also [build it from source](docs/building.md).

</details>

<details>
<summary><b>Was AI used to make this?</b></summary>

Yes. Much of the code that Wave adds was written with AI help (Claude). Navic itself accepts only code
written by people, so please do not send changes from Wave to Navic.

</details>

## For developers

- [Build from source](docs/building.md)
- [Networking and the offline queue](docs/networking-and-offline-queue.md)
- [Report a bug or suggest a feature](https://github.com/Shawn-0101/wave/issues)
- [Report a security problem](SECURITY.md)

Wave starts from Navic commit `0687fe24`. The full Navic history is kept, so every change and its author
can be seen in the Git log.

## Credits

- **[Navic](https://codeberg.org/paige/Navic)** by **[paige](https://codeberg.org/paige)** and all its
  contributors and translators. Wave exists because of their work. Thank you.
- **[android-media3](https://github.com/Nightdavisao/android-media3)** and
  **[subsonic-kotlin](https://github.com/Nightdavisao/subsonic-kotlin)**, the forks by Nightdavisao that
  play the music and talk to the server.
- **[ListenBrainz](https://listenbrainz.org)** for the recommendations.
- **Logo** by [Shawn-0101](https://github.com/Shawn-0101).

The album covers in the screenshots are from records by Masayoshi Takanaka and belong to their owners.
They only show how the app looks.

## License

[GPL-3.0 only](LICENSE), the same license as Navic. The original copyright notices are kept in the source
files.

Bundled parts keep their own licenses: `vendor/androidx-media` (Apache 2.0), `vendor/subsonic-kotlin`
(MIT) and the Google Sans Flex font (SIL Open Font License 1.1).
