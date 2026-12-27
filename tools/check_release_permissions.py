"""Fail when a release build asks for a permission the app's promises do
not allow.

WHY THIS GATE EXISTS
--------------------
The privacy policy says the Android app does not even have permission to
use the internet, and Google Play's Data safety says it collects nothing.
The manifest in app/src/main asks for two permissions only. But Google
Play is given the MERGED manifest, every library's folded into the app's,
and a library added one day can bring INTERNET or AD_ID with it while
nothing in the source shows it. Until 2026-12-27 the built manifest was
read by hand, once, before the first upload.

So the release itself is read, with the SDK's aapt2, and it may ask only
for ALLOWED, and for the one permission Android adds by itself for the
app's own receivers (<package>.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION).
keep_release.py asks this before it keeps a release, so a release that
asks for more is never kept for Google Play.

    gradlew.bat bundleRelease
    py tools/check_release_permissions.py               # the bundle just built
    py tools/check_release_permissions.py <.aab or .apk>
    py tools/check_release_permissions.py --wiring      # CI: keep_release.py still asks

Exit code 0 when only those are asked for, 1 when another is, 2 when
there is nothing to read. Before it reads, it proves its reader on a
stand-in listing, so a pass cannot come from a reader that finds nothing.
"""
import glob
import os
import re
import subprocess
import sys
import tempfile
import zipfile

sys.stdout.reconfigure(encoding="utf-8")

HERE = os.path.dirname(os.path.abspath(__file__))
ANDROID = os.path.dirname(HERE)
BUNDLE = os.path.join(ANDROID, "app", "build", "outputs", "bundle", "release", "app-release.aab")
ALLOWED = {"android.permission.POST_NOTIFICATIONS",      # Settings -> Reminders, the day's count
           "android.permission.RECEIVE_BOOT_COMPLETED"}  # the reminder set again after a restart
OWN = ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
NAMED = {"android.permission.INTERNET": "the internet",
         "com.google.android.gms.permission.AD_ID": "the advertising ID",
         "android.permission.ACCESS_NETWORK_STATE": "the network's state"}


def aapt2():
    """The newest build-tools' aapt2, from the SDK local.properties names."""
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    props = os.path.join(ANDROID, "local.properties")
    if not sdk and os.path.exists(props):
        for line in open(props, encoding="utf-8"):
            if line.startswith("sdk.dir="):
                sdk = line.split("=", 1)[1].strip().replace("\\:", ":").replace("\\\\", "\\")
    found = sorted(glob.glob(os.path.join(sdk or "", "build-tools", "*", "aapt2*")),
                   key=lambda p: [int(x) if x.isdigit() else 0
                                  for x in re.split(r"[.\-]", os.path.basename(os.path.dirname(p)))])
    return found[-1] if found else None


def listing(path, tool):
    """aapt2's list of what *path* asks for. A bundle's manifest is in
    aapt2's proto form, which it reads from an archive of its own shape."""
    if not path.endswith(".aab"):
        return run_aapt2(tool, path)
    with tempfile.TemporaryDirectory(prefix="noteorg-perms-") as tmp:
        proto = os.path.join(tmp, "manifest.apk")
        with zipfile.ZipFile(path) as src, zipfile.ZipFile(proto, "w") as out:
            out.writestr("AndroidManifest.xml", src.read("base/manifest/AndroidManifest.xml"))
            out.writestr("resources.pb", src.read("base/resources.pb"))
        return run_aapt2(tool, proto)


def run_aapt2(tool, path):
    done = subprocess.run([tool, "dump", "permissions", path], capture_output=True, text=True,
                          encoding="utf-8", errors="replace", timeout=120)
    if done.returncode != 0:
        raise RuntimeError(done.stderr.strip() or "aapt2 failed")
    return done.stdout


def judge(text):
    """What is asked for beyond ALLOWED, or why the listing says nothing."""
    package = re.search(r"(?m)^package: (\S+)", text)
    asked = set(re.findall(r"(?m)^uses-permission(?:-sdk-\d+)?: name='([^']+)'", text))
    if not package or not asked & ALLOWED:
        return ["the listing names none of the app's own permissions, so nothing was read"]
    own = package.group(1) + OWN
    return ["asks for %s%s" % (p, " (%s)" % NAMED[p] if p in NAMED else "")
            for p in sorted(asked) if p not in ALLOWED and p != own]


def prove_the_reader():
    base = ("package: x.app\nuses-permission: name='android.permission.POST_NOTIFICATIONS'\n"
            "uses-permission: name='x.app%s'\n" % OWN)
    if judge(base) or judge(base + "uses-permission: name='android.permission.INTERNET'\n") != [
            "asks for android.permission.INTERNET (the internet)"] or not judge(""):
        sys.exit("check_release_permissions: the reader misjudged its stand-in, so a pass would mean nothing")


def problems(path):
    """What keep_release.py refuses a release for; an empty list to keep it."""
    prove_the_reader()
    tool = aapt2()
    if not tool:
        return ["no aapt2 in the SDK, so the release's permissions could not be read"]
    try:
        return judge(listing(path, tool))
    except (OSError, KeyError, RuntimeError, zipfile.BadZipFile, subprocess.TimeoutExpired) as exc:
        return ["the release could not be read: %s" % exc]


def wiring():
    """keep_release.py asks problems() before it writes anything."""
    with open(os.path.join(HERE, "keep_release.py"), encoding="utf-8") as f:
        source = f.read()
    asks = source.find("check_release_permissions.problems(")
    keeps = source.find("os.makedirs(target)")
    if "import check_release_permissions" not in source or asks < 0 or keeps < 0 or asks > keeps:
        print("keep_release.py no longer asks check_release_permissions before it keeps a release")
        return 1
    print("keep_release.py asks check_release_permissions before it keeps a release, and its reader "
          "judges its stand-in right.")
    return 0


def main():
    prove_the_reader()
    if sys.argv[1:] == ["--wiring"]:
        return wiring()
    path = sys.argv[1] if len(sys.argv) > 1 else BUNDLE
    if not os.path.isfile(path):
        print("Nothing to read: no release at %s (gradlew.bat bundleRelease first)" % path)
        return 2
    found = problems(path)
    if found:
        print("%s asks for more than the app's promises allow:" % os.path.basename(path))
        for line in found:
            print("   - %s" % line)
        print("The library that brought it is named in "
              "app/build/outputs/logs/manifest-merger-release-report.txt.")
        return 1
    print("%s asks only for %s, and Android's own receiver permission." % (
        os.path.basename(path), " and ".join(sorted(p.rsplit(".", 1)[1] for p in ALLOWED))))
    return 0


if __name__ == "__main__":
    sys.exit(main())
