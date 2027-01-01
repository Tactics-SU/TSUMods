#!/usr/bin/env python3
"""Offline contract tests, no Minecraft launch. Uses a new registered scratch subdirectory."""
import argparse
import json
from pathlib import Path

from build import ROOT, run_java, verify


def main():
    p = argparse.ArgumentParser(description=__doc__)
    for name in ("libraries", "build", "artifact", "work", "javac", "java", "roxy", "voxy", "acedium", "sodium",
                 "sodium-0815"):
        p.add_argument("--" + name, type=Path, required=True)
    a = p.parse_args()
    lock = json.loads((ROOT / "build-lock.json").read_text())
    acedium, sodium, roxy, voxy = [verify(getattr(a, name), lock["archives"][name]) for name in ("acedium", "sodium", "roxy", "voxy")]
    sodium_0815 = verify(a.sodium_0815, lock["qa"]["sodium_0815"])
    work = a.work.resolve()
    work.mkdir(mode=0o700)
    out = work / "test-classes"
    out.mkdir()
    classes = a.build / "classes"
    libs = [verify(a.libraries / name, sha) for name, sha in lock["libraries"].items()]
    cp = [classes, *libs]
    probes = sorted((ROOT / "src/test/java").rglob("*.java"))
    run_java(a.javac, ["--release", "25", "-proc:none", "-d", out, "-classpath", cp, *probes], work / "javac.args", work)

    # No Minecraft game layer: client-srg and NeoForge's patched game output have overlapping classes.
    layer = [path for path in libs if not path.name.startswith(("client-1.21", "neoforge-21.1"))]
    layer += [verify(a.libraries / name, sha) for name, sha in lock["discovery_libraries"].items()]
    layer += [a.artifact, roxy]
    new_sodium_entry = "META-INF/jarjar/net.caffeinemc.sodium-neoforge-0.8.15+mc1.21.1-mod.jar"

    def discovery(name, mode, raw, sodium_jar, nested, neo="21.1.262", fml="4.0.45"):
        modules = layer
        if fml == "4.0.46":
            loader = verify(a.libraries / "net/neoforged/fancymodloader/loader/4.0.46/loader-4.0.46.jar",
                            "1afc372034a4ae019d1c3ad18e3dca2c3b34667fcf69cf7e4e562b9ac86ff139")
            modules = [loader if p.name == "loader-4.0.45.jar" else p for p in layer]
        game_dir = work / name
        game_dir.mkdir()
        print(f"Discovery: {name}", flush=True)
        run_java(a.java, ["--module-path", modules, "--add-modules", "ALL-MODULE-PATH",
                         "--add-opens", "java.base/java.util.jar=cpw.mods.securejarhandler",
                         "--add-opens", "java.base/java.lang.invoke=cpw.mods.securejarhandler",
                         "--add-exports", "java.base/sun.security.util=cpw.mods.securejarhandler",
                         "-cp", [out, ROOT / "src/test/resources"], "qa.DiscoveryProbe", game_dir, raw, sodium_jar,
                         nested, acedium, mode, neo, fml],
                 work / f"{name}.args", work)

    discovery("without-acedium", "absent", voxy, sodium_0815, new_sodium_entry)
    run_java(a.java, ["-cp", [out, *cp], "lab.craftoria.roxycompat.spi.ContractProbe", work,
                     acedium, sodium, sodium_0815, roxy, work / "stock-remap.jar", voxy], work / "java.args", work)
    discovery("baseline", "patched", voxy, sodium, lock["sodium_entry"])
    discovery("new-sodium", "patched", voxy, sodium_0815, new_sodium_entry)
    discovery("neo269", "patched", voxy, sodium_0815, new_sodium_entry, "21.1.269", "4.0.46")
    discovery("changed-voxy", "fallback", work / "raw-voxy-changed-callback.jar", sodium_0815, new_sodium_entry)


if __name__ == "__main__":
    main()
