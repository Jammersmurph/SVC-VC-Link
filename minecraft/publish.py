"""Publish a single preview with a small set of compatible loader bundles."""
import json
import os
import subprocess

from distribute import DIST, TARGETS, VERSION, bundles, check_matrix, checksums, platforms, require


def release_table(repo, tag):
    rows = ["## Supported Minecraft versions", "", "| Server | Download | Minecraft |", "| --- | --- | --- |"]
    for loader, label, versions in platforms():
        url = f"https://github.com/{repo}/releases/download/{tag}/SVC-VC-Link-{loader}-{VERSION}.jar"
        rows.append(f"| {label} | [{loader} JAR]({url}) | {', '.join(versions)} |")
    return "\n".join(rows) + "\n\nUse Java 21 for Minecraft 1.x and Java 25 for 26.x. Minecraft 26.4 and 26.4.1 are experimental."


def assets():
    check_matrix()
    jars = []
    for loader in TARGETS:
        for key, _, _ in bundles(loader):
            jars.append(DIST / loader / f"SVC-VC-Link-{key}-{VERSION}.jar")
    require(set(DIST.rglob("*.jar")) == set(jars), "Missing or unexpected JARs")
    checksums(TARGETS)
    compatibility = {}
    for loader in TARGETS:
        servers = {label.lower(): vs for kind, label, vs in platforms() if kind == loader}
        versions = sorted(set().union(*servers.values()), key=lambda v: tuple(map(int, v.split("."))))
        compatibility[f"SVC-VC-Link-{loader}-{VERSION}.jar"] = {
            "loaders": list(dict.fromkeys([loader, *servers])),
            "game_versions": versions, "versions_by_server": servers,
        }
    manifest = DIST / "compatibility.json"
    manifest.write_text(json.dumps(compatibility, indent=2) + "\n")
    return [*jars, DIST / "SHA256SUMS", manifest]


def publish():
    files = assets()
    sha = os.environ["GITHUB_SHA"]
    repo = os.environ["GITHUB_REPOSITORY"]
    tag = f"dev-{sha[:12]}"
    if os.environ.get("TAG_LOADERS") == "true":
        commit = subprocess.check_output(["gh", "release", "view", tag, "--repo", repo,
                                          "--json", "targetCommitish", "--jq", ".targetCommitish"], text=True)
        require(commit.strip() == sha, "Publish this revision before tagging it")
        refs = [f"{sha}:refs/tags/v{VERSION}-{loader}" for loader in TARGETS]
        subprocess.run(["git", "push", "--atomic", "origin", *refs], check=True)
        return
    notes = (f"Install **one** JAR with Simple Voice Chat. [Check supported versions]"
             f"(https://github.com/{repo}/blob/{sha}/docs/COMPATIBILITY.md).\n\n"
             "- **Bukkit:** Paper, Purpur, Spigot and Folia. Install in `plugins/`.\n"
             "- **NeoForge** or **Forge:** choose your loader's JAR and install in `mods/`.\n"
             "- **Fabric:** one JAR for all listed versions. Install in `mods/` with matching Fabric API.\n\n"
             "Players can use `/vc` for native SVC groups, including empty persistent groups, participant lists and whispering. "
             "Try personal proximity voice without the client mod via `/vc discord start <userId>` or `/vc fluxer start <userId>`. "
             f"[Player command guide](https://github.com/{repo}/blob/{sha}/docs/CONFIG.md). "
             "All `/svcvc` commands require operator access in game. New installations default to 20 active bots per platform. Existing limits are preserved. "
             "Each platform has its own participant display settings, bot, config, status, sync and reload commands.\n\n"
             "Operators can add bots in game with `/svcvc discord bot add <token>` or "
             "`/svcvc fluxer bot add <token>`. Command history and logs can retain tokens. "
             "Use the private configuration file to avoid this exposure.")
    notes += "\n\n" + release_table(repo, tag)
    subprocess.run(["gh", "release", "create", tag, *files, "--target", sha, "--repo", repo,
                    "--title", f"SVC-VC Link {VERSION} preview · {sha[:7]}", "--notes", notes,
                    "--prerelease", "--latest=false"], check=True)


if __name__ == "__main__":
    publish()
