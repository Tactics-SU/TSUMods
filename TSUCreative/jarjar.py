"""Embed one pinned TSUCreative jar in a staging directory, not beside the parent jar."""
import json
from pathlib import Path

def embed(directory: Path, jar: Path):
    target = directory / "META-INF/jarjar"
    target.mkdir(parents=True, exist_ok=True)
    metadata = target / "metadata.json"
    data = json.loads(metadata.read_bytes()) if metadata.exists() else {"jars":[]}
    identifier = {"group":"su.tactics", "artifact":"tsucreative"}
    assert jar.name == "tsucreative-0.1.0.jar"
    assert not any(j["identifier"] == identifier for j in data["jars"])
    data["jars"].append({"identifier":identifier, "version":{"range":"[0.1.0,)","artifactVersion":"0.1.0"},
                         "path":"META-INF/jarjar/"+jar.name, "isObfuscated":False})
    (target / jar.name).write_bytes(jar.read_bytes())
    metadata.write_text(json.dumps(data,sort_keys=True,indent=2)+"\n")
