"""Run test-only crowd checks in an isolated NeoForge 21.1.x dedicated installation."""
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZipFile
import argparse
import os
import shutil
import subprocess

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("server", type=Path, help="installed Linux dedicated server with an accepted eula.txt")
parser.add_argument("jar", type=Path, help="production jar to test")
parser.add_argument("tools", type=Path, help="build tools containing ecj.jar")
parser.add_argument("--tacz", type=Path, help="optional NeoForge 1.21.1 TaCZ JAR for the common data regression")
args = parser.parse_args()
here = Path(__file__).resolve().parent
server = args.server.resolve()
argfiles = list((server / "libraries/net/neoforged/neoforge").glob("21.1.*/unix_args.txt"))
if len(argfiles) != 1:
    parser.error("select an installation with exactly one NeoForge 21.1.x server")
classpath = os.pathsep.join([str(args.jar.resolve()), (here.parent/"classes/test-runtime.classpath").read_text()])
with TemporaryDirectory(prefix="bustling-world-regression-") as tmp:
    root = Path(tmp)
    compiled = root/"probe"
    subprocess.run(["java","-jar",str(args.tools/"ecj.jar"),"-21","-proc:none","-nowarn","-cp",classpath,
                    "-d",str(compiled),str(here/"ServerWorldRegression.java"),str(here/"ServerMotionRegression.java")],check=True)
    (root/"mods").mkdir()
    if args.tacz:
        shutil.copyfile(args.tacz, root/"mods"/"tacz.jar")
    jar = root/"mods"/args.jar.name
    shutil.copyfile(args.jar, jar)
    with ZipFile(jar, "a") as archive:
        for file in compiled.rglob("*.class"):
            archive.write(file, file.relative_to(compiled).as_posix())
    (root/"libraries").symlink_to(server/"libraries", target_is_directory=True)
    shutil.copyfile(server/"eula.txt",root/"eula.txt")
    (root/"server.properties").write_text("server-ip=127.0.0.1\nserver-port=0\nonline-mode=false\nlevel-seed=123\n"
                                          'level-type=minecraft:flat\ngenerator-settings={"layers":[{"block":"minecraft:bedrock","height":1},{"block":"minecraft:dirt","height":2},{"block":"minecraft:grass_block","height":1}],"biome":"minecraft:plains"}\ngenerate-structures=false\nview-distance=2\nsimulation-distance=3\n')
    run = subprocess.run(["java","-Xmx1100M","-XX:ActiveProcessorCount=2","@"+str(argfiles[0].relative_to(server)),
                          "nogui"], cwd=root, stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,timeout=180)
    print("\n".join(line for line in run.stdout.splitlines() if line.startswith(("PASS ", "FAIL ", "java.lang.AssertionError"))))
    if run.returncode or "PASS dedicated regression" not in run.stdout or (args.tacz and "PASS TaCZ common" not in run.stdout):
        raise SystemExit(run.stdout[-18000:] or "Dedicated regression failed")
