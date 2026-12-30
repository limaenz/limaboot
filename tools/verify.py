"""Check the generated release, regression suites, and field guide."""
from pathlib import Path
import re
import xml.etree.ElementTree as ET
from zipfile import ZipFile

root = Path(__file__).resolve().parents[1]
app = root / "android/app"
build = app / "build"


def require(ok, message):
    if not ok:
        raise SystemExit(message)


suites = {node.get("name").split(".")[-1]: node for node in
          (ET.parse(path).getroot() for path in (build / "test-results/testQaUnitTest").glob("TEST-*.xml"))}
for name in ("BootLifecycleTest", "RelayBodyTest", "RestartTest", "ConsoleSessionTest", "SessionE2ETest", "PolicyTest", "DockTest", "StationTest", "OutletsTest",
             "ConsoleTest", "UpdateTest", "UpdateLifecycleTest", "SessionReportTest", "PlacementTest", "PowerTest", "PaletteTest"):
    require(name in suites and int(suites[name].get("tests")) > 0, f"Missing suite: {name}")
for name, suite in suites.items():
    require(all(int(suite.get(key)) == 0 for key in ("errors", "failures", "skipped")), name)
print("JVM checks:", sum(int(s.get("tests")) for s in suites.values()))

issues = ET.parse(build / "reports/lint-results-debug.xml").findall("issue")
for issue in issues:
    require(issue.get("severity") not in {"Error", "Fatal"}, issue.get("message"))
    require(issue.get("id") in {"OldTargetApi", "AndroidGradlePluginVersion", "GradleDependency",
                                "NewerVersionAvailable", "UseKtx"}, "Review lint: " + issue.get("id"))
print("Lint advisories:", len(issues))

manifest = ET.parse(app / "src/main/AndroidManifest.xml")
attr = "{http://schemas.android.com/apk/res/android}"
for name in ("allowBackup", "usesCleartextTraffic"):
    require(manifest.find("application").get(attr + name) == "false", name)
permissions = {item.get(attr + "name").split(".")[-1] for item in manifest.findall("uses-permission")}
require(permissions <= {"INTERNET", "ACCESS_NETWORK_STATE", "RECEIVE_BOOT_COMPLETED",
                        "ACCESS_NOTIFICATION_POLICY", "REQUEST_INSTALL_PACKAGES", "DUMP", "PACKAGE_USAGE_STATS",
                        "UPDATE_PACKAGES_WITHOUT_USER_ACTION"}, "Review new permissions")
apk = build / "outputs/apk/release/app-release-unsigned.apk"
require(0 < apk.stat().st_size <= 2 * 1024**2, "Check the 2 MiB release size budget")
with ZipFile(apk) as package:
    require(package.testzip() is None, "APK corruption")
    require(not any(name.endswith((".env", ".jks", ".pem", ".key", ".keystore")) for name in package.namelist()),
            "Unexpected private file in release")
print("Release bytes:", apk.stat().st_size)

for path in [root / "README.md", *(root / "docs").glob("*.md")]:
    data = path.read_text()
    for link in re.findall(r'\]\(([^)]+)\)', data):
        if not link.startswith(("https:", "http:", "#")):
            require((path.parent / link.split("#")[0]).exists(), f"{path.name} broken link: {link}")
    for label in ("Browse library", "Play when ready", "Open on connected display", "Play without silence"):
        require(label not in data, f"{path.name} obsolete control: {label}")
print("Release gates passed")
