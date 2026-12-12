"""Run offline regressions against compiled changes. Pass the compiled classes, current JAR, and build tools directory."""
import os
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory

here = Path(__file__).resolve().parent
loose, original, tooling = (Path(p).resolve() for p in sys.argv[1:4])
cp = [loose, original, tooling/"gson.jar"]
join = lambda paths: os.pathsep.join(map(str, paths))
with TemporaryDirectory(prefix="bustling-regression-") as temp:
    root = Path(temp)
    fixture, classes, config = root/"fixture", root/"classes", root/"config"
    subprocess.run([sys.executable, str(here/"fixture.py"), str(fixture)], check=True)
    subprocess.run(["java", "-jar", str(tooling/"ecj.jar"), "-21", "-proc:none", "-nowarn",
                    "-cp", join(cp), "-d", str(classes), *map(str, fixture.rglob("*.java")),
                    str(here/"ToolAndDeviceRegression.java"), str(here/"EnvironmentPopulationRegression.java"),
                    str(here/"DevicePowerRegression.java"), str(here/"YsmImportRegression.java"),
                    str(here/"PlayerApproachRegression.java"), str(here/"CrowdSpacingRegression.java"),
                    str(here/"CopySettingsRegression.java"), str(here/"CrowdStorageRegression.java"),
                    str(here/"CrowdRoutesRegression.java"), str(here/"CrowdEquipmentRegression.java"),
                    str(here/"NodeGeometryRegression.java"), str(here/"PlannerRegression.java"),
                    str(here/"PathBranchRegression.java"), str(here/"PointNavigationRegression.java"), str(here/"CrowdSpeedAndObjectsRegression.java"),
                    str(here/"LayoutHistoryRegression.java"), str(here/"LayoutTransferRegression.java"), str(here/"UiLayoutRegression.java")], check=True)
    subprocess.run(["java", "-Xverify:all", f"-Dbustling.qa.config={config}", "-cp",
                    join([classes, *cp]), "ToolAndDeviceRegression"], check=True)
    environment = ["java", "-Xverify:all", f"-Dbustling.qa.config={root / 'environment-config'}", "-cp",
                   join([classes, *cp]), "dev.bustling.EnvironmentPopulationRegression"]
    subprocess.run(environment, check=True)
    subprocess.run([*environment, "reload"], check=True)
    preset = ["java", "-Xverify:all", f"-Dbustling.qa.config={root / 'preset-config'}", "-cp",
              join([classes, *cp]), "dev.bustling.EnvironmentPopulationRegression"]
    subprocess.run([*preset, "preset"], check=True)
    subprocess.run([*preset, "preset-reload"], check=True)
    subprocess.run(["java", "-Xverify:all", f"-Dbustling.qa.config={root / 'power-config'}", "-cp",
                    join([classes, *cp]), "dev.bustling.DevicePowerRegression"], check=True)
    subprocess.run(["java", "-Xverify:all", "-cp", join([classes, *cp]),
                    "dev.bustling.YsmImportRegression", str(root/"ysm-config")], check=True)
    subprocess.run(["java", "-Xverify:all", "-cp", join([classes, *cp]),
                    "dev.bustling.PlayerApproachRegression"], check=True)
    subprocess.run(["java", "-Xverify:all", "-cp", join([classes, *cp]),
                    "dev.bustling.CrowdSpacingRegression"], check=True)
    subprocess.run(["java", "-Xverify:all", "-cp", join([classes, *cp]),
                    "dev.bustling.CrowdRoutesRegression"], check=True)
    subprocess.run(["java", "-Xverify:all", "-cp", join([classes, *cp]),
                    "dev.bustling.CrowdEquipmentRegression"], check=True)
    subprocess.run(["java", "-Xverify:all", f"-Dbustling.qa.config={root / 'copy-config'}",
                    "-cp", join([classes, *cp]), "dev.bustling.CopySettingsRegression"], check=True)
    subprocess.run(["java", "-Xverify:all", f"-Dbustling.qa.config={root / 'storage-config'}", "-cp",
                    join([classes, *cp]), "dev.bustling.CrowdStorageRegression"], check=True)
    subprocess.run(["java", "-Xverify:all", "-cp", join([classes, *cp]),
                    "dev.bustling.NodeGeometryRegression"], check=True)
    subprocess.run(["java", "-Xverify:all", "-cp", join([classes, *cp]),
                    "dev.bustling.PlannerRegression"], check=True)
    subprocess.run(["java", "-Xverify:all", "-cp", join([classes, *cp]),
                    "dev.bustling.LayoutHistoryRegression"], check=True)
    subprocess.run(["java", "-Xverify:all", "-cp", join([classes, *cp]),
                    "dev.bustling.LayoutTransferRegression"], check=True)
    subprocess.run(["java", "-Xverify:all", "-cp", join([classes, *cp]),
                    "dev.bustling.PathBranchRegression"], check=True)
    subprocess.run(["java", "-Xverify:all", f"-Dbustling.qa.config={root / 'speed-config'}",
                    "-cp", join([classes, *cp]), "dev.bustling.CrowdSpeedAndObjectsRegression"], check=True)
    subprocess.run(["java", "-Xverify:all", "-cp", join([classes, *cp]),
                    "dev.bustling.PointNavigationRegression"], check=True)
    subprocess.run(["java", "-Xverify:all", "-cp", join([classes, *cp]),
                    "dev.bustling.UiLayoutRegression"], check=True)
    subprocess.run(["java", "-cp", join([tooling/"asm.jar", tooling/"asm-tree.jar"]),
                    str(here/"ServerIsolation.java"), str(original)], check=True)
    game_cp = join([loose, original, (loose/"test-runtime.classpath").read_text()])
    subprocess.run(["java", "-jar", str(tooling/"ecj.jar"), "-21", "-proc:none", "-nowarn",
                    "-cp", game_cp, "-d", str(root), str(here/"CrowdWireRegression.java"),
                    str(here/"SnapshotPlaybackRegression.java")], check=True)
    subprocess.run(["java", "-cp", join([root, game_cp]), "dev.bustling.CrowdWireRegression"], cwd=root, check=True)
    subprocess.run(["java", "-cp", join([root, game_cp]), "dev.bustling.SnapshotPlaybackRegression"], cwd=root, check=True)
