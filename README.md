# TSU Mods

Independent Minecraft mods for NeoForge. Build each project from its own directory; no shared Gradle build or private modpack is required.

| Mod | Purpose | Getting started |
| --- | --- | --- |
| [TSUAuth](TSUAuth/README.md) | Key-based login for whitelisted offline servers | [Build](TSUAuth/README.md#build-and-standalone-checks) · [Русский](TSUAuth/README.ru.md) · [MITNC-1.0](TSUAuth/LICENSE) |
| [TSURetrogen](TSURetrogen/README.md) | Server-side ore generation in existing chunks | [Build](TSURetrogen/BUILD.md) · [API](TSURetrogen/docs/API.md) · [Русский](TSURetrogen/README.ru.md) |
| [TSUMultiblocks](TSUMultiblocks/README.md) | Structure validation, assembly guides and exact EMI layouts | [Build](TSUMultiblocks/BUILD.md) · [API](TSUMultiblocks/API.md) · [Русский](TSUMultiblocks/README.ru.md) · [MITNC-1.0](TSUMultiblocks/LICENSE) |
| [TSUCreative](TSUCreative/README.md) | Shared Tactics SU creative tab for participating mods | [Build](TSUCreative/README.md#build--сборка) · [JarJar](TSUCreative/jarjar.py) · [MITNC-1.0](TSUCreative/LICENSE) |
| [TSUColonyLoading](TSUColonyLoading/README.md) | Load MineColonies territories while eligible players are online | [Build](TSUColonyLoading/README.md#build) · [MITNC-1.0](TSUColonyLoading/LICENSE) |
| [TSUColonyZone](TSUColonyZone/README.md) | MineColonies pathfinding exclusion zones | [Build](TSUColonyZone/README.md#build) · [MIT](TSUColonyZone/LICENSE) |
| [TSURails](TSURails/README.md) | Directional rails, signals and buffer stops | [Build](TSURails/BUILD.md) · [API example](TSURails/test/ApiConsumer.java) · [Licenses](TSURails/README.md) |
| [TSURoxyCompat](TSURoxyCompat/README.md) | Client compatibility service for Roxy, Voxy and Acedium | [Build](TSURoxyCompat/README.md#build) · [MITNC-1.0](TSURoxyCompat/LICENSE) |
| [TSUPackFixes](TSUPackFixes/README.md) | Targeted compatibility fixes for third-party mods | [Build](TSUPackFixes/README.md#offline-build) · [License](TSUPackFixes/LICENSE) |
| [TSUUnifiedFluids](TSUUnifiedFluids/README.md) | Merge duplicate fluids through registry aliases | [Build · historical JDK 21](TSUUnifiedFluids/README.md#verification) · [MIT](TSUUnifiedFluids/LICENSE) |
| [TSUUniversalWrench](TSUUniversalWrench/README.md) | Wrench for supported machines and Pickup API v1 | [Build runtime](TSUUniversalWrench/README.md#build-runtime) · [Build SDK](TSUUniversalWrench/README.md#build-sdk) · [SDK license](TSUUniversalWrench/sdk/LICENSE) |
| [TSUDrones](TSUDrones/README.md) | Personal construction drones and team orders for exact block layouts | [Build](TSUDrones/BUILD.md) · [Server API](TSUDrones/API.md) · [MITNC-1.0](TSUDrones/LICENSE) |
| [TSUBlueprintGadget](TSUBlueprintGadget/README.md) | Copy, edit and build blueprints with Building Gadgets 2 | [Build](TSUBlueprintGadget/README.md#разработка) |
| [TSULongTracks](TSULongTracks/README.md) | Build longer Create tracks with adjustable slopes and temporary chunk loading | [Build](TSULongTracks/README.md#разработка) |
| [TSUTrains](TSUTrains/README.md) | Create rolling stock with modular freight cars, configurable capacities, overload indicators and optional ME supply | [Build](TSUTrains/README.md#сборка) |
| [TSUClaimsMap](TSUClaimsMap/README.md) | Show FTB Chunks claims and public display names on squaremap | [Server build](TSUClaimsMap/README.md#build--сборка) |
| [TSUPollution](TSUPollution/README.md) | Model emissions, ventilation, smog and land degradation | [Build](TSUPollution/README.md#build--сборка) · [API example](TSUPollution/observe/addon/Example.java) |
| [TSUEngineering](TSUEngineering/README.md) | Modular machines, mechanical and electric drives, data cables | [Build](TSUEngineering/BUILD.md) · [API](TSUEngineering/src/Engineering.java) · [MITNC-1.0](TSUEngineering/LICENSE) |
| [TSUResearch](TSUResearch/README.md) | Team research, specialized laboratories and recipe progression | [Build](TSUResearch/BUILD.md) · [Research cycles](TSUResearch/docs/CYCLE-070.md) · [MITNC-1.0](TSUResearch/LICENSE) |
| [TSUGeology](TSUGeology/README.md) | Finite deposits, geophysics, core drilling, excavation and a standalone simulator | [Mod and simulator](TSUGeology/BUILD.md) |
| [TSUGeologyColonies](TSUGeologyColonies/README.md) | Plan MineColonies tunnels from geological surveys and drill cores | [Build](TSUGeologyColonies/BUILD.md) · [Survey API](TSUGeologyColonies/EXCAVATION-API-v1.md) · [MITNC-1.0](TSUGeologyColonies/LICENSE) |
| [TSUBiters](TSUBiters/README.md) | Biters, spitters, nests and operator-controlled waves | [Build](TSUBiters/README.md#build) · [Русский](TSUBiters/README.md#русский) |
| [TSUFrontierCore](TSUFrontierCore/README.md) | One-shot GS-1 assault controller for disposable server worlds | [Build](TSUFrontierCore/BUILD.md) · [Runtime requirements](TSUFrontierCore/README.md#requirements) · [MITNC-1.0](TSUFrontierCore/LICENSE) |

**Русский:** моды собираются отдельно. Для TSURetrogen начни с [инструкции сборки](TSURetrogen/BUILD.md#русский). Версия в исходниках не означает, что мод выпущен.

Licenses are per project. [TSUBlueprintGadget](TSUBlueprintGadget/LICENSE), [TSULongTracks](TSULongTracks/LICENSE) and [TSUTrains](TSUTrains/LICENSE) use MIT with Commons Clause and allow voluntary server donations. TSURetrogen, [TSUClaimsMap](TSUClaimsMap/LICENSE), [TSUPollution](TSUPollution/LICENSE) and [TSUGeology](TSUGeology/LICENSE) use [MIT + NO CLAUDE (MITNC-1.0)](TSURetrogen/LICENSE), not standard MIT. [TSUBiters](TSUBiters/LICENSE) separates MITNC-1.0 code from CC BY-NC 4.0 artwork, including model geometry in Java. No repository-wide relicensing is implied.

[Contributing / Участие](CONTRIBUTING.md) · [Versioning](docs/versioning.md)
