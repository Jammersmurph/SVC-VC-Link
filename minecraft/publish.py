"""Publish a single preview with a small set of compatible loader bundles."""
import os
import subprocess

from distribute import DIST, TARGETS, VERSION, bundles, check_matrix, checksums, require


def assets():
    check_matrix()
    jars = []
    for loader in TARGETS:
        for key, _, _ in bundles(loader):
            jars.append(DIST / loader / f"SVC-VC-Link-{key}-{VERSION}.jar")
    require(set(DIST.rglob("*.jar")) == set(jars), "Missing or unexpected JARs")
    checksums(TARGETS)
    return [*jars, DIST / "SHA256SUMS"]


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
             "Includes independent Discord and Fluxer controls and configurable bot limits.")
    subprocess.run(["gh", "release", "create", tag, *files, "--target", sha, "--repo", repo,
                    "--title", f"SVC-VC Link {VERSION} preview · {sha[:7]}", "--notes", notes,
                    "--prerelease", "--latest=false"], check=True)


if __name__ == "__main__":
    publish()
