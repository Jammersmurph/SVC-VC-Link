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
               "forge": "META-INF/mods.toml", "bukkit": "plugin.yml", "folia": "plugin.yml"}
LEGACY_LIBS = ("META-INF/jarjar/jna-", "META-INF/jarjar/slf4j-api-")


def inputs(loader, mapping):
    if loader == "fabric":
        if mapping == "legacy":
            return ROOT / f"fabric/build/legacy/libs/svc-vc-link-fabric-{VERSION}.jar"
        if mapping == "named":
            return ROOT / f"fabric/build/devlibs/svc-vc-link-fabric-{VERSION}-dev.jar"
        return ROOT / f"fabric/build/libs/svc-vc-link-fabric-{VERSION}.jar"
    if loader == "forge":
        return ROOT / f"forge/build/libs/svc-vc-link-forge-{VERSION}.jar"
    if loader in ("bukkit", "folia"):
        return ROOT / f"build/libs/svc-vc-link-bukkit-{VERSION}.jar"
    return ROOT / f"build/libs/svc-vc-link-{VERSION}.jar"


def descriptor(raw, loader, mc):
    # Older SVC releases provide their API directly, without a separate voicechat_api mod.
    embedded_api = mc in {"1.19.3", "1.19.4", "1.20.2", "1.20.3", "1.20.4", "1.20.5", "1.20.6",
                          "1.21.2", "1.21.3", "1.21.6"}
    if loader == "fabric":
        mod = json.loads(raw)
        mod["depends"]["minecraft"] = "=" + mc
        if embedded_api:
            del mod["depends"]["voicechat_api"]
        if mc == "1.16.5":
            mod["depends"]["fabric"] = mod["depends"].pop("fabric-api")
        elif mc == "1.18.2":
            mod["jars"] = [lib for lib in mod["jars"] if not lib["file"].startswith(LEGACY_LIBS)]
        if mc.startswith("26."):
            mod["depends"].update(java=">=25", fabricloader=">=0.20.0")
        elif mc in ("1.21.9", "1.21.10", "1.21.11"):
            mod["depends"]["fabricloader"] = ">=0.18.4"
        return json.dumps(mod, indent=2).encode()
    if loader == "folia":
        return raw + b"\nfolia-supported: true\n"
    if loader == "bukkit":
        return raw
    text = re.sub(r'(?s)(modId="minecraft".*?versionRange=")[^"]+', rf'\g<1>[{mc}]', raw.decode(), count=1)
    if loader == "neoforge":
        if mc.startswith("1.20."):
            text = text.replace("[21.0.167,)", "[20.5.0-beta,)").replace('loaderVersion="[4,)"', 'loaderVersion="[3,)"')
        if embedded_api:
            text = text.replace('modId="voicechat_api"', 'modId="voicechat"').replace('[2.6.0,)', '[0,)')
    return text.encode()


def require(ok, message):
    if not ok:
        raise ValueError(message)


def verify(path, loader, mapping, mc):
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
            require(("folia-supported: true" in raw) == (loader == "folia"), "Incorrect Folia flag")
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
            require(mod["version"] == VERSION and mod["depends"]["minecraft"] == "=" + mc, "Incorrect Fabric target")
            require({lib["file"] for lib in mod["jars"]} == libs, "Fabric dependency mismatch")
            required.update(mod["mixins"])
            for entries in mod["entrypoints"].values():
                required.update(entry.replace(".", "/") + ".class" for entry in entries)
            namespace = b"official" if mapping == "named" else b"intermediary"
            require(jar.read(mod["accessWidener"]).splitlines()[0].split()[-1] == namespace, "Wrong mappings")
        else:
            mod = tomllib.loads(raw)
            deps = {d["modId"]: d["versionRange"] for d in mod["dependencies"]["svcvclink"]}
            require(mod["mods"][0]["version"] == VERSION and deps["minecraft"] == f"[{mc}]", "Incorrect FML target")
            required.add("org/createvc/voicebridge/" + ("Forge" if loader == "forge" else "NeoForge") + "Bridge.class")
            required.add("svcvclink.mixins.json")
            require({lib["path"] for lib in json.loads(jar.read("META-INF/jarjar/metadata.json"))["jars"]} == libs,
                    "FML dependency mismatch")
        require(not required - names, f"Missing entries in {path}: {required - names}")


def package(loader):
    out = DIST / loader
    if out.exists():
        shutil.rmtree(out)
    out.mkdir(parents=True)
    releases = []
    for mapping, versions in TARGETS[loader].items():
        with ZipFile(inputs(loader, mapping)) as base:
            for mc in ([""] if mapping == "plugin" else versions):
                key = loader + ("-" + mc if mc else "")
                path = out / f"SVC-VC-Link-{key}-{VERSION}.jar"
                with ZipFile(path, "w") as jar:
                    for entry in base.infolist():
                        if entry.is_dir():
                            continue
                        if mc == "1.18.2" and entry.filename.startswith(LEGACY_LIBS):
                            continue
                        data = base.read(entry)
                        if entry.filename == DESCRIPTORS[loader]:
                            data = descriptor(data, loader, mc)
                        if entry.filename == "svcvclink.accesswidener" and mapping == "named":
                            data = data.replace(b"v2 named", b"v2 official")
                        if entry.filename == "svcvclink.mixins.json" and loader == "forge":
                            data = data.replace(b"JAVA_21", b"JAVA_17")
                        info = ZipInfo(entry.filename)
                        info.compress_type = ZIP_STORED if entry.filename.endswith(".jar") else ZIP_DEFLATED
                        jar.writestr(info, data)
                    if loader == "forge":
                        jar.writestr(ZipInfo("pack.mcmeta"), json.dumps({"pack": {
                            "description": "SVC-VC Link", "pack_format": 10 if mc == "1.19.2" else 15}}))
                verify(path, loader, mapping, mc)
                digest = hashlib.file_digest(io.BytesIO(path.read_bytes()), "sha256").hexdigest()
                path.with_suffix(".jar.sha256").write_text(f"{digest}  {path.name}\n")
                releases.append(dict(key=key, loader=loader, minecraft=mc, file=path.name, sha256=digest))
                print(f"Verified {path.name}", flush=True)
    (out / "index.json").write_text(json.dumps(releases, indent=2) + "\n")


if __name__ == "__main__":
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
    for name in loaders:
        package(name)
