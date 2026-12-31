"""Rebuild the NeoForge beta.5 overlay, using the verified anim2-soundv3-fix2 JAR.

Run with Python 3.10+ and JDK 21. For example:
    python tools/build_neo.py /path/to/fix2.jar /path/to/game --jdk /path/to/jdk-21
Use --test-ysm /path/to/ysm.jar to run the sound, combat and NeoForge suites.
Only the 13 listed source files override the base. Historical ASM transformations
in tools/patches are already present in fix2 and must not be applied again.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
BASE_SHA = "bc63954c085c1c84b945b9e19f7eea3229b8c24e097c3273222d2295d752b457"
OWNERS = {
    "dev/bustling/" + name for name in (
        "BustlingMixinPlugin", "ClientInit", "ClientSkinPacks", "CrowdRenderer",
        "ModSupportTab", "NativeAnimLayer", "RenderPolicy", "ShaderOverlayPass",
        "ToolAim", "VoxyCrowdDepth", "WorldClient", "YsmClientModels",
        "mixin/PostShaderOverlayMixin",
    )
}
TESTS = ("SoundDeviceV3SelfTest", "CombatTacticsSuite", "VerifyBeta5NeoTest")


def main():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("base", type=Path, help="NeoForge 1.21.1 anim2-soundv3-fix2 JAR")
    cli.add_argument("minecraft", type=Path, help="Read-only local game library root with NeoForge 21.1.252")
    cli.add_argument("--jdk", type=Path, default=os.environ.get("JAVA_HOME"), help="JDK 21 root")
    cli.add_argument("--test-ysm", type=Path, help="Run regression tests with the NeoForge YSM 2.6.5 JAR")
    args = cli.parse_args()
    if hashlib.sha256(args.base.read_bytes()).hexdigest() != BASE_SHA:
        cli.error("Unexpected base JAR. Required SHA-256 " + BASE_SHA)
    version = next(line.split("=", 1)[1].strip() for line in (ROOT / "gradle.properties").read_text("utf-8").splitlines()
                   if line.startswith("mod_version="))
    manifest = "META-INF/MANIFEST.MF"
    toml = "META-INF/neoforge.mods.toml"
    build = ROOT / "build"
    build.mkdir(exist_ok=True)
    output = build / f"bustling-neoforge-1.21.1-{version}.jar"
    paths = (ROOT / "tools/neo-libs.txt").read_text("utf-8").splitlines()
    libs = [(args.minecraft / path).resolve() for path in paths if path.strip()]
    for library in libs:
        if not library.is_file():
            cli.error(f"Missing library {library}")

    def classpath(*items):
        return os.pathsep.join(str(p.resolve()) for p in (*items, *libs))

    with tempfile.TemporaryDirectory(dir=build) as tmp:
        work = Path(tmp)
        classes = work / "classes"
        classes.mkdir()

        def java(tool, *opts):
            exe = args.jdk / "bin" / tool if args.jdk else tool
            argfile = work / "java.args"
            argfile.write_text("\n".join('"' + str(x).replace("\\", "/") + '"' for x in opts), encoding="utf-8")
            subprocess.run([str(exe), "@" + str(argfile)], cwd=work, check=True)

        compile_flags = ("--release", "21", "-proc:none", "-encoding", "UTF-8")
        java("javac", *compile_flags, "-cp", classpath(args.base), "-d", classes,
             *(ROOT / "src" / (owner + ".java") for owner in sorted(OWNERS)))
        replacements = {p.relative_to(classes).as_posix(): p.read_bytes() for p in classes.rglob("*.class")}
        if {key[:-6].split("$")[0] for key in replacements} != OWNERS:
            raise ValueError("Unexpected class set")
        assets = ROOT / "resources"
        for p in assets.rglob("*"):
            if p.is_file():
                replacements[p.relative_to(assets).as_posix()] = p.read_bytes()
        replacements[toml] = replacements[toml].replace(b"$" + b"{mod_version}", version.encode("utf-8"))
        candidate = work / output.name
        with zipfile.ZipFile(args.base) as old, zipfile.ZipFile(candidate, "w", zipfile.ZIP_DEFLATED) as new:
            lines = old.read(manifest).decode("utf-8").splitlines()
            lines = ["Implementation-Version: " + version if v.startswith("Implementation-Version:") else v for v in lines]
            replacements[manifest] = ("\r\n".join(lines) + "\r\n").encode("utf-8")
            for entry in old.infolist():
                key = entry.filename
                if key in replacements:
                    data = replacements.pop(key)
                    if key.endswith((".json", ".mcmeta", ".properties", ".txt", ".mtl", ".obj")):
                        # Preserve base asset line endings across Git checkout settings.
                        original = old.read(entry)
                        if data.replace(b"\r\n", b"\n") == original.replace(b"\r\n", b"\n"):
                            data = original
                    new.writestr(entry, data)
                elif not (key.endswith(".class") and key[:-6].split("$")[0] in OWNERS):
                    new.writestr(entry, old.read(key))
            for key, data in sorted(replacements.items()):
                new.writestr(key, data)
        with zipfile.ZipFile(candidate) as jar:
            if jar.testzip() or len(set(jar.namelist())) != len(jar.namelist()):
                raise ValueError("Bad archive")
            languages = [set(json.loads(jar.read(f"assets/bustling/lang/{lang}.json"))) for lang in ("zh_cn", "en_us")]
            if languages[0] != languages[1]:
                raise ValueError("Language keys differ")
            if "PostShaderOverlayMixin" not in json.loads(jar.read("bustling.iris.mixins.json"))["client"]:
                raise ValueError("Missing shader overlay mixin")
        if args.test_ysm:
            test_classes = work / "tests"
            test_classes.mkdir()
            java("javac", *compile_flags, "-cp", classpath(candidate, args.test_ysm), "-d", test_classes,
                 *(ROOT / "tests" / (name + ".java") for name in TESTS))
            for name in TESTS:
                java("java", "-Xverify:all", "-ea", "-cp", classpath(test_classes, candidate, args.test_ysm),
                     "dev.bustling." + name)
        candidate.replace(output)
    print(hashlib.sha256(output.read_bytes()).hexdigest(), output)


if __name__ == "__main__":
    main()
