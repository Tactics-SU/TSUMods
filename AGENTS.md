# Working on TSU Mods

- Read the target project's README, LICENSE and BUILD.md first. Run its own build from the mod directory; do not assume sibling projects are installed.
- TSURetrogen: JDK 25, Python 3.11+, NeoForge 21.1.262 for compilation. Follow BUILD.md for the NuclearCraft input. Run build.py and report checks separately from in-game tests.
- Keep examples synthetic and changes local to the requested mod. Preserve existing world formats and public API contracts or document migration explicitly.
- Never commit downloaded dependencies, local configuration or game data. Do not publish, tag or deploy without an explicit request.
