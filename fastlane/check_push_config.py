"""Check source config or a signed, exported .app before TestFlight distribution."""
import argparse
import plistlib
import subprocess
from pathlib import Path


def check(condition, message):
    if not condition:
        raise SystemExit(message)


def verify(app=None):
    ios = Path(__file__).resolve().parents[1] / "iosApp"
    config = dict(line.strip().split("=", 1) for line in
                  (ios / "Configuration/Config.xcconfig").read_text().splitlines()
                  if line.startswith(("TEAM_ID=", "PRODUCT_BUNDLE_IDENTIFIER=")))
    bundle = config["PRODUCT_BUNDLE_IDENTIFIER"]
    source = plistlib.loads((ios / "iosApp/GoogleService-Info.plist").read_bytes())
    check(source["BUNDLE_ID"] == bundle, "Firebase and Xcode bundle IDs differ")
    check(source["PROJECT_ID"] == "ventago-25d2c", "Unexpected Firebase project")
    check(source["GOOGLE_APP_ID"].startswith(f'1:{source["GCM_SENDER_ID"]}:ios:'), "Unexpected Firebase app")
    if app:
        embedded = plistlib.loads((app / "GoogleService-Info.plist").read_bytes())
        check(embedded["GOOGLE_APP_ID"] == source["GOOGLE_APP_ID"], "Wrong Firebase app in export")
        check(plistlib.loads((app / "Info.plist").read_bytes())["CFBundleIdentifier"] == bundle,
              "Unexpected application bundle")
        entitlements = plistlib.loads(subprocess.check_output(
            ["codesign", "-d", "--entitlements", "-", str(app)]))
        check(entitlements.get("aps-environment") == "production", "Missing production APNs entitlement")
        check(entitlements.get("com.apple.developer.team-identifier") == config["TEAM_ID"],
              "Unexpected signing team")
    print("Push config OK" if app else "Source config OK (signature not checked)")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--app", type=Path, help="Signed .app from an exported IPA")
    verify(parser.parse_args().app)
