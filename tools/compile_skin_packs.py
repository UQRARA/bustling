"""Compile a clean overlay against the beta.4 release and NeoForge client libraries."""
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
from tempfile import TemporaryDirectory

root = Path(__file__).resolve().parents[1]
base, libs, tools = map(Path, sys.argv[1:4])
loose = root / "classes"
game_jars = set(libs.glob("net/minecraft/client/*/client-*-srg.jar"))
neoforge_jars = set(libs.glob("net/neoforged/neoforge/*/neoforge-*.jar"))
game = sorted(jar for jar in game_jars if re.fullmatch(r"1\.21\.1-\d+\.\d+", jar.parent.name))
patched = sorted(
    (jar for jar in neoforge_jars if jar.name.endswith("-client.jar") and re.fullmatch(r"21\.1\.\d+", jar.parent.name)),
    key=lambda jar: int(jar.parent.name.rsplit(".", 1)[-1]),
)
if not game or not patched:
    raise SystemExit("Pass the installed Minecraft 1.21.1 / NeoForge 21.1.x libraries directory")
loader = patched[-1]
runtime = sorted(set(libs.rglob("*.jar")) - game_jars - neoforge_jars)
runtime[:0] = sorted(jar for jar in neoforge_jars if jar != loader and jar.parent == loader.parent)
join = lambda entries: os.pathsep.join(map(str, entries))
ecj = ["java", "-jar", str(tools / "ecj.jar"), "-21", "-proc:none", "-nowarn"]
asm = [tools / "asm.jar", tools / "asm-tree.jar"]
jei_api = tools / "jei-common-api.jar"
if not jei_api.is_file():
    raise SystemExit(f"Missing compile-only JEI API: {jei_api}. See docs/build.md.")
with TemporaryDirectory(prefix="bustling-build-", dir=root) as temporary:
    staged = Path(temporary) / "classes"
    hook_dir = Path(temporary) / "hook-builder"
    subprocess.run([*ecj, "-cp", join(asm), "-d", str(hook_dir),
                    str(root / "tools/PatchSkinPacks.java")], check=True)
    subprocess.run(["java", "-cp", join([hook_dir, *asm]), "PatchSkinPacks",
                    str(base), str(staged)], check=True)
    subprocess.run([*ecj, "-cp", join([staged, loader, game[-1], base, jei_api, *runtime]), "-d", str(staged),
                    *map(str, sorted((root / "src").rglob("*.java")))], check=True)
    if loose.exists():
        shutil.rmtree(loose)
    staged.rename(loose)

(loose / "test-runtime.classpath").write_text(join(p.resolve() for p in [loader, game[-1], *runtime]))
