# Wave

**An unofficial fork of [Navic](https://codeberg.org/paige/Navic) by paige.**

Navic is a modern (Open)Subsonic music streaming app for Android. All credit for the
original app goes to paige and the Navic contributors. Wave is a personal fork that adds
ListenBrainz recommendations, player visuals and a set of fixes on top of it.

> [!IMPORTANT]
> This fork is **not affiliated with or supported by the Navic project**.
> Do not report bugs in this fork to Navic. Use this repository's issues instead.
> If you want the official app, get it from [codeberg.org/paige/Navic](https://codeberg.org/paige/Navic).

> [!NOTE]
> Much of the code in this fork was written with AI assistance (Claude).
> Navic only accepts human-authored contributions under its
> [Human Contribution Policy](../.forgejo/HUMAN-CONTRIBUTION-POLICY-2-NE.md). That policy applies to
> Navic, not to this fork, so do not submit changes from this fork to Navic.

## Changes from Navic

This fork branches from Navic commit `0687fe24` ("clarify rpc"). The full list of changes is in the
git history after that commit. In summary:

* **For You**: ListenBrainz recommendations, radio and playlists matched to your own library,
  with cover art, caching and an offline fallback
* **Player**: visualiser and player visuals, a vinyl DJ deck with scratch sound, and a landscape
  standby mode
* **Sync and offline**: stars, ratings, scrobbles and playlist deletes made offline are kept in their
  own database and sent as soon as the server answers; downloads and deletions are more reliable
* **Security**: HTTPS required for third-party services, "Ignore SSL" scoped to server hosts only,
  API keys stored encrypted
* **Battery**: less background work, throttled notification updates, fewer recompositions
* **Widget**: previous, next and play work, and the widget follows every song change
* **UI**: press feedback, list and grid entrance animations, friendlier empty states
* **Many bug fixes**: queue, playlists, radio forms, scrobbling, equaliser, login and logout

The app installs side by side with Navic, as `paige.navic.wave`.

The logo is by [Shawn-0101](https://github.com/Shawn-0101).

## Building

See [BUILDING.md](../.forgejo/BUILDING.md). Clone with `--recurse-submodules`.

Before you change network, sync or queue code, read
[Networking and the offline queue](../docs/networking-and-offline-queue.md).

## License

Wave is licensed under the **GNU General Public License v3.0 only**, the same license as
Navic. See [LICENSE](../LICENSE). The original copyright notices are kept in the source files.

Bundled libraries and fonts keep their own licenses:

* `vendor/androidx-media`: Apache License 2.0
* `vendor/subsonic-kotlin`: MIT License
* `app/src/main/res/font/google_sans.ttf` (Google Sans Flex): SIL Open Font License 1.1
