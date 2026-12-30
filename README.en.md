<p align="center">
  <img src="docs/assets/banner.svg" alt="YiyunDomain · apartments, shops and fields inside a three-dimensional claim" width="100%">
</p>

<h1 align="center">YiyunDomain · 逸云领地</h1>

> **Breaking change: 1.0.0-beta.9 starts a new V1 baseline.** Earlier beta.9 previews, Beta.8 and earlier installations, databases, menus, network messages and exports are incompatible. There is no migration from those builds. Stop every node, back up everything and start with a fresh plugin directory and empty database. Do not overwrite the originals or mix versions.
>
> Breaking changes may be frequent during testing. Thank you for your patience and feedback. After the first stable release we will maintain a supported, lossless upgrade path with data and configuration migrations and compatibility transitions. Upgrades will not require a database reset or reclaiming land.

Management permissions are independent of gameplay. Use `/yd access` to grant access, inspect decisions or preview revocation. Teams organize players, groups organize domains and roles describe actions. Group grants track both rosters; batch edits run once. Each chest page owns its slots, names and lore. Each native dialog owns its body, form, button order, tooltips, list and step variants. Both menus share visibility conditions, safe actions and server-side validation.

<p align="center">
  <strong>Open-source land protection for Minecraft on Paper and Folia, with Velocity network support.</strong><br>
  Fit claims to buildings, rent out individual floors and publish available properties on a web map.
</p>

<p align="center">
  <a href="https://github.com/Chun2919089965/YiyunDomain/releases/download/v1.0.0-beta.9/YiyunDomain-1.0.0-beta.9.jar"><img src="https://img.shields.io/badge/Download_Beta-1.0.0--beta.9-126b74?style=for-the-badge&amp;logo=github" alt="Download 1.0.0-beta.9 universal JAR"></a>
  <a href="https://github.com/Chun2919089965/YiyunDomain/releases"><img src="https://img.shields.io/badge/All_releases-31577d?style=for-the-badge" alt="All releases and release notes"></a>
</p>

<p align="center">
  <a href="#installation"><img src="https://img.shields.io/badge/Minecraft-26.1.2%2B-227960" alt="Minecraft 26.1.2+" height="18"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/plugin-GPLv3-31577d" alt="Plugin: GPLv3" height="18"></a>
  <a href="yiyundomain-api/LICENSE"><img src="https://img.shields.io/badge/API-MIT-31577d" alt="Public API: MIT" height="18"></a>
</p>

<p align="center">
  <a href="README.md">简体中文</a> · English · <a href="#contributors">Contributors</a> · <a href="CHANGELOG.md">Changelog (中文)</a> · <a href="docs/VERSIONING.md">Versioning (中文)</a><br>
  <a href="#features">Features</a> · <a href="#installation">Installation</a> · <a href="#developer-api">Developer API</a> · <a href="docs/README.md">Guides (中文)</a>
</p>

Server configuration: `roles.yml` defines default roles and presets, `access.yml` controls grants and bypass, and `advanced/` separates system, protection, add-on and interaction settings. Use `/yd admin config check` and `/yd admin reload preview` before `/yd admin reload`.

## Features

<img src="docs/assets/claims.svg" alt="From left: an L-shaped claim, separate floors of a building and a group of independent properties" width="100%">

- **Multi-region claims.** Join boxes into an L-shaped building or cut out a public road. Save each change to an existing claim directly. Drafts for new claims support up to 100 undo and redo steps.
- **Subclaims and groups.** Create up to 32 floors in one batch. Group up to 256 claims across worlds to manage members without merging ownership or leases.
- **Protection.** Configure 108 player actions and 88 environmental rules. Give visitors access to doors but not storage, and control whether hoppers, pistons or fluids can cross borders. Furniture interaction requires CraftEngine.
- **Visual editing.** Sneak and scroll to move a selection face. Contiguous regions share an outline, with optional dividers and terrain tracing. Choose between chest menus and native dialogs.
- **Property market.** Sell claims or rent out independent subclaims. Offer a private lease, set a renewal budget, and track deposits and refunds.
- **Web maps.** BlueMap can render claims at their actual heights. squaremap, Dynmap and Pl3xMap show the footprint, including holes. These adapters ship with the plugin and respect map privacy settings.
- **Server networks.** Search and teleport across servers, share claim quotas and reconcile changes after a disconnect. Preview and import claims from Dominion or Residence with local permission defaults, and undo unchanged batches.
- **[PlaceholderAPI and MiniPlaceholders](docs/PLACEHOLDERS.md).** Use 57 fixed placeholders and five parameterized families for scoreboards, menu conditions, claim hierarchy, quotas, listings and server totals.

[Illustrated overview (中文)](docs/FEATURES.md) · [Configuration (中文)](docs/CONFIGURATION.md) · [Command reference (中文)](docs/COMMANDS.md)

## Installation

1. **Download** the universal JAR from [Releases](https://github.com/Chun2919089965/YiyunDomain/releases). Review known issues and check the SHA-256 in the release notes. No compilation or separate API download is needed.
2. **Install** the JAR in `plugins/` on Paper or Folia 26.1.2+ running Java 25. The first start downloads missing libraries. A standalone server uses SQLite by default. Before upgrading, back up your installation and review the [upgrade and recovery guide](docs/UPGRADE.md). Websites, bookmarks, recommendations and onboarding belong in [add-ons](docs/api/addons.md), not the core plugin.
3. **Verify** that `/yd` opens the main menu, then follow the [first claim guide (中文)](docs/GETTING-STARTED.md#用金锄圈地).

For a [Velocity 4.x network](docs/NETWORK.md), use the same JAR on the proxy and every backend. Backends share a MySQL, MariaDB or PostgreSQL database. Paid transactions require a compatible economy provider through Vault or VaultUnlocked and a shared balance across servers.

[bStats metrics](docs/CONFIGURATION.md#bstats-使用统计) are enabled by default on Paper and Folia and respect the server-wide bStats setting. To opt out, set `bstats.enabled` to `false` in the backend `config.yml` and run `/yd admin reload`. Velocity does not report metrics.

## Developer API

To build from source, use JDK 25 and run `./gradlew universalJar` (`.\gradlew.bat universalJar` on Windows). This checkout builds `build/libs/YiyunDomain-1.0.0-beta.9.jar`. For API artifacts, follow the [local Maven build guide](docs/api/getting-started.md).

Use [yiyundomain-api](yiyundomain-api/README.md) as a compile-only dependency. To check whether a player can break a block, call this on a thread allowed to access both Bukkit objects:

```java
boolean allowed = YiyunDomain.paper().check(player, block, Flags.BREAK);
```

The [public API](docs/API.md) supports custom flags, events, atomic edits and extension data. A third-party map can subscribe to privacy-filtered snapshots and changes without reading internal tables. Start with [ClaimNotice.java](docs/examples/ClaimNotice.java) or [PublicMapIndex.java](docs/examples/PublicMapIndex.java).

## Contributors

<p align="center">
  Thank you to everyone who contributes code, tests, translations and documentation.<br><br>
  <a href="https://github.com/Chun2919089965/YiyunDomain/graphs/contributors"><img src="https://contrib.rocks/image?repo=Chun2919089965/YiyunDomain" alt="YiyunDomain contributors on GitHub"></a><br>
  <a href="https://github.com/Chun2919089965/YiyunDomain/graphs/contributors">View all contributors →</a>
</p>

**Special thanks** to players who reproduce bugs, server owners who provide test environments, and plugin authors who help verify integrations.

[Report a bug](https://github.com/Chun2919089965/YiyunDomain/issues/new?template=bug_report.md) · [Suggest a feature](https://github.com/Chun2919089965/YiyunDomain/issues/new?template=feature_request.md) · [Contribute](CONTRIBUTING.md) · [Report a security issue privately](SECURITY.md)

<p align="center">
  <a href="https://github.com/Chun2919089965/YiyunDomain/stargazers"><img src="https://img.shields.io/github/stars/Chun2919089965/YiyunDomain?style=flat&amp;color=167766" alt="GitHub Stars"></a>
  <a href="https://github.com/Chun2919089965/YiyunDomain/forks"><img src="https://img.shields.io/github/forks/Chun2919089965/YiyunDomain?style=flat&amp;color=167766" alt="GitHub Forks"></a>
  <a href="https://github.com/Chun2919089965/YiyunDomain/graphs/contributors"><img src="https://img.shields.io/github/contributors/Chun2919089965/YiyunDomain?style=flat&amp;color=167766" alt="GitHub contributors"></a><br>
  <a href="https://www.star-history.com/#Chun2919089965/YiyunDomain&amp;Date">Star History</a> · Avatars by <a href="https://contrib.rocks">contrib.rocks</a>
</p>

---

<p align="center">
  Author <a href="https://github.com/Chun2919089965"><strong>CHL_chun</strong></a> · Plugin <a href="LICENSE">GPLv3</a> · API <a href="yiyundomain-api/LICENSE">MIT</a>
</p>
