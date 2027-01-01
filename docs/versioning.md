# Versioning

Version mods independently. Use the mod metadata for the artifact version and record user-visible changes in its changelog. A source snapshot is not a release.

## Source before the final build

Start new mods in Git. Keep long-running experiments on separate branches. Local trial builds and tests do not require a push. For a new version:

1. Update the version and changelog, review the exact files and history for disclosure and licensing, then test a clean trial build.
2. With the owner's authorization, [publish the sources](../.agents/skills/publish-mod/SKILL.md) and verify the full commit ID on the intended remote branch. A pull request is not a merge.
3. Build the final JAR from a clean checkout of that exact commit with pinned inputs. Check the version and contents, run the tests and record the commit link, build inputs and SHA-256 of each JAR. If the source changes, repeat the affected checks and publish the correction first. Do not substitute a trial JAR if publication or the final build fails.

## Release tags

Only when separately authorized to tag a published version, use tags of the form `<project>/v<version>` (example: `TSURetrogen/v0.3.1`). Do not reuse a released tag or replace an artifact in place. A merge to main does not deploy a mod.
