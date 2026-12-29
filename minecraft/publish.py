"""Publish verified CI assets, always from the same commit. Never replace a release."""
import hashlib
import json
import os
import subprocess

from distribute import DIST, TARGETS, VERSION, require, verify


def assets():
    for loader, groups in TARGETS.items():
        directory = DIST / loader
        rows = json.loads((directory / "index.json").read_text())
        for mapping, versions in groups.items():
            for mc in ([""] if mapping == "plugin" else versions):
                key = f"{loader}-{mc}" if mc else loader
                jar = directory / f"SVC-VC-Link-{key}-{VERSION}.jar"
                verify(jar, loader, mapping, mc)
                checksum = jar.with_suffix(".jar.sha256")
                with jar.open("rb") as file:
                    digest = hashlib.file_digest(file, "sha256").hexdigest()
                require(checksum.read_text() == f"{digest}  {jar.name}\n", f"Checksum mismatch: {key}")
                require(any(r["file"] == jar.name and r["sha256"] == digest for r in rows), f"Bad index: {key}")
                yield key, jar, checksum


def publish(tag, title, files):
    sha = os.environ["GITHUB_SHA"]
    repo = os.environ["GITHUB_REPOSITORY"]
    notes = (f"Server-only preview. Use one matching JAR and Simple Voice Chat. "
             f"See [compatibility and installation](https://github.com/{repo}/blob/{sha}/docs/COMPATIBILITY.md). "
             "Includes independent Discord and Fluxer controls and configurable bot limits.")
    subprocess.run(["gh", "release", "create", tag, *files, "--target", sha, "--repo", repo,
                    "--title", "SVC-VC Link · " + title, "--notes", notes, "--prerelease", "--latest=false"], check=True)


if __name__ == "__main__":
    targets = list(assets())  # Validate the entire matrix before creating the first tag.
    if os.environ.get("PUBLISH_TARGETS") == "true":
        for key, jar, checksum in targets:
            publish(f"v{VERSION}-{key}", f"{VERSION} · {key}", [jar, checksum])
    else:
        sha = os.environ["GITHUB_SHA"]
        publish(f"dev-{sha[:12]}", f"Dev build {sha[:7]}",
                [path for _, jar, checksum in targets for path in (jar, checksum)])
