# Working on TSU Mods

For “add my mod”, “publish my sources”, «добавь мой мод» or «опубликуй исходники»,
read [publish-mod](.agents/skills/publish-mod/SKILL.md) and [CONTRIBUTING.md](CONTRIBUTING.md).
Use the same instructions if your agent does not discover skills automatically.
For a new version, follow [source before the final build](docs/versioning.md#source-before-the-final-build). Preparation alone does not authorize a push. Publishing sources does not authorize a binary release or deployment.

- Read the target project's README, LICENSE and any BUILD.md first. Run its own build from the mod directory; do not assume sibling projects are installed.
- TSURetrogen: JDK 25, Python 3.11+, NeoForge 21.1.262 for compilation. Follow BUILD.md for the NuclearCraft input. Run build.py and report checks separately from in-game tests.
- Keep examples synthetic and changes local to the requested mod. Preserve existing world formats and public API contracts or document migration explicitly.
- Never commit downloaded dependencies, local configuration or game data. Do not publish, tag or deploy without an explicit request.
