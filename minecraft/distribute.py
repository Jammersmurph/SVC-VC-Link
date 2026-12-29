"""Build the installable JARs from Gradle's loader-specific outputs. Python 3.11+."""
import argparse
import hashlib
import io
import json
from pathlib import Path
import re
import shutil
import subprocess
import tomllib
from zipfile import ZIP_DEFLATED, ZIP_STORED, ZipFile, ZipInfo

ROOT = Path(__file__).resolve().parent
VERSION = re.search(r"^version=(\S+)$", (ROOT / "gradle.properties").read_text(), re.M)[1]
TARGETS = json.loads((ROOT / "targets.json").read_text())
DIST = ROOT / "build/distributions"
DESCRIPTORS = {"fabric": "fabric.mod.json", "neoforge": "META-INF/neoforge.mods.toml",
               "forge": "META-INF/mods.toml", "bukkit": "plugin.yml"}
MAX_JARS = 10


def bundles(loader):
    """Expose one download per loader. Fabric resolves its mapping-specific code internally."""
    seen = set()
    for mapping, versions in TARGETS[loader].items():
        require(versions and len(set(versions)) == len(versions) and seen.isdisjoint(versions),
                f"Empty or overlapping {loader} version groups")
        seen.update(versions)
        if loader != "fabric":
            yield loader, mapping, versions
    if loader == "fabric":
        yield loader, "combined", [v for group in TARGETS[loader].values() for v in group]


def check_matrix():
    keys = [key for loader in TARGETS for key, _, _ in bundles(loader)]
    require(len(keys) == len(set(keys)), "Conflicting bundle names")
    require(0 < len(keys) <= MAX_JARS, f"Release would exceed the {MAX_JARS}-JAR limit")


def inputs(loader, mapping):
    if loader == "fabric":
        if mapping == "legacy":
            return ROOT / f"fabric/build/legacy/libs/svc-vc-link-fabric-{VERSION}.jar"
        if mapping == "named":
            return ROOT / f"fabric/build/devlibs/svc-vc-link-fabric-{VERSION}-dev.jar"
        return ROOT / f"fabric/build/libs/svc-vc-link-fabric-{VERSION}.jar"
    if loader == "forge":
        return ROOT / f"forge/build/libs/svc-vc-link-forge-{VERSION}.jar"
    if loader == "bukkit":
        return ROOT / f"build/libs/svc-vc-link-bukkit-{VERSION}.jar"
    return ROOT / f"build/libs/svc-vc-link-{VERSION}.jar"


def platforms():
    for loader, label in (("neoforge", "NeoForge"), ("fabric", "Fabric"), ("forge", "Forge")):
        yield loader, label, [v for group in TARGETS[loader].values() for v in group]
    for server, versions in TARGETS["bukkit"]["plugin"].items():
        yield "bukkit", server.title(), versions


def compatibility_text():
    lines = []
    previous = None
    for loader, label, versions in platforms():
        if previous == "neoforge":
            lines.append("\nSeparate mod downloads:")
        if loader == "bukkit" and previous != loader:
            lines.append("\nSeparate Bukkit plugin download:")
        lines.append(f"{label}: {', '.join(versions)}")
        previous = loader
    lines.append("\nMinecraft 26.4 and 26.4.1 are experimental.")
    return "\n".join(lines)


def descriptor(raw, loader, mapping, versions):
    if loader == "fabric":
        mod = json.loads(raw)
        mod["depends"]["minecraft"] = ["=" + mc for mc in versions]
        if mapping == "intermediary":
            # 2.4 and 2.5 provide the voicechat API inside the voicechat mod.
            del mod["depends"]["voicechat_api"]
        if mapping == "legacy":
            mod["depends"]["fabric"] = mod["depends"].pop("fabric-api")
        if mapping == "named":
            mod["depends"].update(java=">=25", fabricloader=">=0.20.1")
        return json.dumps(mod, indent=2).encode()
    if loader == "bukkit":
        return raw
    allowed = ",".join(f"[{mc}]" for mc in versions)
    text = re.sub(r'(?s)(modId="minecraft".*?versionRange=")[^"]+', rf'\g<1>{allowed}', raw.decode(), count=1)
    if loader == "neoforge":
        description = tomllib.loads(text)["mods"][0]["description"]
        text = text.replace(description, description + "\n\n" + compatibility_text(), 1)
    return text.encode()


def fabric_runtime(mapping, versions, shared):
    """Nested candidates share a mod ID, so Fabric can only load one set of bridge classes."""
    runtime = io.BytesIO()
    with ZipFile(inputs("fabric", mapping)) as source, ZipFile(runtime, "w") as jar:
        mod = json.loads(descriptor(source.read("fabric.mod.json"), "fabric", mapping, versions))
        mod.update(id="svcvc_fabric_runtime", version=f"{VERSION}-{mapping}",
                   name=f"SVC-VC Link runtime ({mapping})")
        mod["jars"] = [lib for lib in mod["jars"] if lib["file"] not in shared]
        mod.pop("icon", None)
        jar.writestr(ZipInfo("fabric.mod.json"), json.dumps(mod, indent=2))
        files = {mod["accessWidener"], *mod["mixins"], *(lib["file"] for lib in mod["jars"])}
        for name in source.namelist():
            if not (name.endswith(".class") or name in files):
                continue
            data = source.read(name)
            if name == mod["accessWidener"] and mapping == "named":
                data = data.replace(b"v2 named", b"v2 official")
            jar.writestr(ZipInfo(name), data, compress_type=ZIP_STORED if name.endswith(".jar") else ZIP_DEFLATED)
    return runtime.getvalue()


def package_fabric(path, versions):
    with ZipFile(inputs("fabric", "intermediary")) as base, ZipFile(path, "w") as jar:
        mod = json.loads(base.read("fabric.mod.json"))
        shared = {lib["file"] for lib in mod["jars"]}
        # Leave namespace-dependent files (including the access widener) in the chosen runtime.
        skip = {"fabric.mod.json", mod.pop("accessWidener"), *mod.pop("mixins")}
        del mod["entrypoints"]
        for name in base.namelist():
            if name in skip or name.endswith(("/", ".class")):
                continue
            jar.writestr(ZipInfo(name), base.read(name), compress_type=ZIP_STORED if name in shared else ZIP_DEFLATED)
        mod["depends"] = {"minecraft": ["=" + mc for mc in versions], "java": ">=21",
                          "fabricloader": ">=0.16.14", "voicechat": "*",
                          "svcvc_fabric_runtime": ["=" + VERSION + "-" + m for m in TARGETS["fabric"]]}
        for mapping, group in TARGETS["fabric"].items():
            name = f"META-INF/svcvc/{mapping}.jar"
            jar.writestr(ZipInfo(name), fabric_runtime(mapping, group, shared))
            mod["jars"].append({"file": name})
        jar.writestr(ZipInfo("fabric.mod.json"), json.dumps(mod, indent=2))


def require(ok, message):
    if not ok:
        raise ValueError(message)


def verify(path, loader, mapping, versions):
    with ZipFile(path) as jar:
        names = set(jar.namelist())
        require(len(names) == len(jar.namelist()) and jar.testzip() is None, f"Invalid ZIP: {path}")
        require(names & set(DESCRIPTORS.values()) == {DESCRIPTORS[loader]}, "Mixed loader metadata")
        require(jar.read("svcvc-version.txt").decode().strip() == VERSION, "Stale version resource")
        required = {"svcvc.png", "META-INF/NOTICE", "META-INF/LICENCE.md", "META-INF/THIRD-PARTY-NOTICES.md",
                    "META-INF/licenses/fluxvoice.txt", "linux-x86-64/libfluxvoice.so"}
        libs = {n for n in names if n.startswith("META-INF/jarjar/") and n.endswith(".jar")}
        require(libs and any("svcvc-jda-" in n for n in libs), "Missing bridge libraries")
        raw = jar.read(DESCRIPTORS[loader]).decode()
        if mapping == "plugin":
            require(f"version: '{VERSION}'" in raw and "depend: [voicechat]" in raw, "Bad plugin metadata")
            require("folia-supported: true" in raw, "Missing Folia flag")
            required.add("org/createvc/bukkit/BukkitBridge.class")
            with ZipFile(io.BytesIO(jar.read("META-INF/svcvc/bukkit.jar"))) as runtime:
                for name in runtime.namelist():
                    if name.endswith(".class"):
                        data = runtime.read(name)
                        require(not any(p in data for p in (b"net/minecraft/", b"net/neoforged/", b"net/fabricmc/")),
                                f"Mod-only reference in {name}")
                for cls in ("PluginRuntime", "SvcVcLink", "VoicechatIntegration", "ServerPlatform",
                            "SvcGroupPersistence", "SvcVirtualMembers", "DiscordBotManager", "FluxerBridge"):
                    runtime.getinfo(f"org/createvc/bukkitbridge/{cls}.class")
        elif loader == "fabric":
            mod = json.loads(raw)
            require(mod["version"] == VERSION and mod["depends"]["minecraft"] == ["=" + mc for mc in versions],
                    "Incorrect Fabric targets")
            modules = {f"META-INF/svcvc/{m}.jar" for m in TARGETS["fabric"]}
            require({lib["file"] for lib in mod["jars"]} == libs | modules, "Fabric dependency mismatch")
            require(not any(n.endswith(".class") for n in names), "Unexpected outer Fabric code")
            for mapping, group in TARGETS["fabric"].items():
                with ZipFile(io.BytesIO(jar.read(f"META-INF/svcvc/{mapping}.jar"))) as runtime:
                    meta = json.loads(runtime.read("fabric.mod.json"))
                    require(meta["id"] == "svcvc_fabric_runtime" and meta["version"] == f"{VERSION}-{mapping}"
                            and "=" + meta["version"] in mod["depends"]["svcvc_fabric_runtime"]
                            and meta["depends"]["minecraft"] == ["=" + v for v in group],
                            f"Wrong Fabric runtime: {mapping}")
                    require(libs.isdisjoint(runtime.namelist()), "Duplicate Fabric library")
                    for lib in meta["jars"]:
                        runtime.getinfo(lib["file"])
                    for mixin in meta["mixins"]:
                        runtime.getinfo(mixin)
                    for kind in ("server", "voicechat"):
                        for entry in meta["entrypoints"][kind]:
                            runtime.getinfo(entry.replace(".", "/") + ".class")
                    namespace = b"official" if mapping == "named" else b"intermediary"
                    require(runtime.read(meta["accessWidener"]).splitlines()[0].split()[-1] == namespace,
                            "Wrong mappings")
        else:
            mod = tomllib.loads(raw)
            if loader == "neoforge":
                require(compatibility_text() in mod["mods"][0]["description"], "Missing server versions")
            deps = {d["modId"]: d["versionRange"] for d in mod["dependencies"]["svcvclink"]}
            require(mod["mods"][0]["version"] == VERSION and deps["minecraft"] == ",".join(f"[{v}]" for v in versions),
                    "Incorrect FML targets")
            required.add("org/createvc/voicebridge/" + ("Forge" if loader == "forge" else "NeoForge") + "Bridge.class")
            required.add("svcvclink.mixins.json")
            require({lib["path"] for lib in json.loads(jar.read("META-INF/jarjar/metadata.json"))["jars"]} == libs,
                    "FML dependency mismatch")
        require(not required - names, f"Missing entries in {path}: {required - names}")


def write_bundle(path, loader, mapping, versions):
    if loader == "fabric":
        return package_fabric(path, versions)
    with ZipFile(inputs(loader, mapping)) as base, ZipFile(path, "w") as jar:
        for entry in base.infolist():
            if entry.is_dir():
                continue
            data = base.read(entry)
            if entry.filename == DESCRIPTORS[loader]:
                data = descriptor(data, loader, mapping, versions)
            if entry.filename == "svcvclink.mixins.json" and loader == "forge":
                data = data.replace(b"JAVA_21", b"JAVA_17")
            info = ZipInfo(entry.filename)
            info.compress_type = ZIP_STORED if entry.filename.endswith(".jar") else ZIP_DEFLATED
            jar.writestr(info, data)
        if loader == "forge":
            jar.writestr(ZipInfo("pack.mcmeta"), json.dumps({"pack": {
                "description": "SVC-VC Link", "pack_format": 15}}))


def package(loader):
    out = DIST / loader
    if out.exists():
        shutil.rmtree(out)
    out.mkdir(parents=True)
    for key, mapping, versions in bundles(loader):
        path = out / f"SVC-VC-Link-{key}-{VERSION}.jar"
        write_bundle(path, loader, mapping, versions)
        verify(path, loader, mapping, versions)
        print(f"Verified {path.name} ({len(versions)} targets)", flush=True)


def checksums(loaders):
    lines = []
    for loader in loaders:
        for key, mapping, versions in bundles(loader):
            path = DIST / loader / f"SVC-VC-Link-{key}-{VERSION}.jar"
            verify(path, loader, mapping, versions)
            with path.open("rb") as file:
                digest = hashlib.file_digest(file, "sha256").hexdigest()
            lines.append(f"{digest}  {path.name}\n")
    (DIST / "SHA256SUMS").write_text("".join(lines))


if __name__ == "__main__":
    check_matrix()
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--loader", choices=TARGETS)
    parser.add_argument("--package-only", action="store_true", help="Use previously built Gradle outputs")
    args = parser.parse_args()
    loaders = [args.loader] if args.loader else list(TARGETS)
    if not args.package_only:
        for project in ["."] + [p for p in ("fabric", "forge") if p in loaders]:
            subprocess.run(["gradle", "--no-daemon", "build"], cwd=ROOT / project, check=True)
            if project == "fabric":
                subprocess.run(["gradle", "--no-daemon", "-Plegacy", "build"], cwd=ROOT / project, check=True)
    if not args.loader and DIST.exists():
        shutil.rmtree(DIST)
    for name in loaders:
        package(name)
    if not args.loader:
        checksums(loaders)
