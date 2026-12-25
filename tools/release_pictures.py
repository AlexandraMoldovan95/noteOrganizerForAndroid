"""Which version Google Play's pictures show, and whether a release may go without new ones.

docs/PLAY_LISTING.md asks that the listing's pictures be retaken on every
version released. Until 2026-12-25 nothing held that: 1.3.2 was sent to
Google Play with pictures of 0.15.2, which still showed the note's ⓘ and ⋮
and the list's ⋮ that 1.2.0 had replaced, and it was found only after the
release was in review. Whether a version changed what the screens show is
the judgement that failed, so it is not asked: the pictures are taken again
on every version, and compared with the set kept with the last release, so
the owner uploads only what changed (her choice, 2026-12-25).

So the tools that make the pictures write down what they made:

    take_screenshots.py --play     the phone set, and the app's version
    take_screenshots.py --tablet   the tablet set, the same
    make_feature_graphic.py        the banner, and the list it was drawn from

into build/play-listing/pictures.json, each picture with its SHA-256; and
keep_release.py refuses a release whose three sets are not all of its own
versionCode, or whose pictures changed or went missing after they were
made. It keeps the pictures beside the bundle and names the ones that
differ from the release kept before it: those are the ones to upload.

Bytes are compared, not pixels, so that the gate needs nothing beyond
Python on CI: the same screen saved by the same tool is the same file. A
picture whose only change is a date worked out from the day it was taken
counts as changed; its old and new are drawn side by side (with Pillow, on
the computer that keeps the release) to be looked at.
"""
import datetime
import hashlib
import json
import os
import shutil

HERE = os.path.dirname(os.path.abspath(__file__))
ANDROID = os.path.dirname(HERE)
PLAY_OUT = os.path.join(ANDROID, "build", "play-listing")
STAMP = "pictures.json"
# The three things Google Play's listing is given, by the name the stamp
# keeps them under.
SETS = ("phone", "tablet", "banner")
# The picture of the list the banner is drawn from, in the phone set.
BANNER_SOURCE = "1-note-list.png"


def digest(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def load(folder=PLAY_OUT):
    """The stamp, or None when there is none or it cannot be read."""
    try:
        with open(os.path.join(folder, STAMP), encoding="utf-8") as f:
            data = json.load(f)
    except (OSError, ValueError):
        return None
    return data if isinstance(data, dict) else None


def stamp(kind, version_name, version_code, names, folder=PLAY_OUT, drawn_from=None):
    """Write down that the pictures named (relative to folder, with "/")
    were just made, of the app at this version. A set made again replaces
    its own entry and leaves the others as they were."""
    data = load(folder) or {}
    entry = {"versionName": str(version_name), "versionCode": str(version_code),
             "taken": datetime.date.today().isoformat(),
             "files": {name: digest(os.path.join(folder, *name.split("/"))) for name in names}}
    if drawn_from:
        entry["drawn_from"] = {drawn_from: digest(os.path.join(folder, drawn_from))}
    data[kind] = entry
    with open(os.path.join(folder, STAMP), "w", encoding="utf-8", newline="\n") as f:
        json.dump(data, f, indent=2, sort_keys=True)
        f.write("\n")


def problems(version_name, version_code, folder=PLAY_OUT):
    """Why the pictures in folder may not go with this release; empty when
    they may."""
    data = load(folder)
    if data is None:
        return ["no record of Google Play's pictures (%s): take them on %s" % (STAMP, version_name)]
    found = []
    for kind in SETS:
        entry = data.get(kind)
        if not isinstance(entry, dict) or not entry.get("files"):
            found.append("the %s pictures were never taken" % kind)
            continue
        if str(entry.get("versionCode")) != str(version_code):
            found.append("the %s pictures show %s (versionCode %s), not %s (versionCode %s)"
                         % (kind, entry.get("versionName"), entry.get("versionCode"),
                            version_name, version_code))
        for name, sha in sorted(entry["files"].items()):
            path = os.path.join(folder, *name.split("/"))
            if not os.path.isfile(path):
                found.append("%s is missing" % name)
            elif digest(path) != sha:
                found.append("%s changed after it was taken" % name)
    phone, banner = data.get("phone"), data.get("banner")
    if isinstance(phone, dict) and isinstance(banner, dict):
        source = (banner.get("drawn_from") or {}).get(BANNER_SOURCE)
        if source != (phone.get("files") or {}).get(BANNER_SOURCE):
            found.append("the banner was drawn from another %s than the phone set's" % BANNER_SOURCE)
    return found


def pictures(folder):
    """Every picture a stamp in folder names, by its name: the files of all
    three sets."""
    data = load(folder) or {}
    names = set()
    for kind in SETS:
        names.update(((data.get(kind) or {}).get("files") or {}).keys())
    return sorted(names)


def compare(new, old, pairs=None):
    """The pictures of the set in new against the set in old, by bytes:
    (changed, same, added). With pairs, each changed picture is drawn beside
    its old self there, when Pillow is at hand; the pairs are for the eye."""
    changed, same, added = [], [], []
    for name in pictures(new):
        here = os.path.join(new, *name.split("/"))
        there = os.path.join(old, *name.split("/"))
        if not os.path.isfile(there):
            added.append(name)
        elif digest(here) == digest(there):
            same.append(name)
        else:
            changed.append(name)
    if pairs and changed:
        try:
            from PIL import Image
        except ImportError:
            return changed, same, added
        os.makedirs(pairs, exist_ok=True)
        for name in changed:
            a = Image.open(os.path.join(old, *name.split("/"))).convert("RGB")
            b = Image.open(os.path.join(new, *name.split("/"))).convert("RGB")
            side = Image.new("RGB", (a.width + b.width + 20, max(a.height, b.height)), "red")
            side.paste(a, (0, 0))
            side.paste(b, (a.width + 20, 0))
            side.save(os.path.join(pairs, name.replace("/", "_")))
    return changed, same, added


def keep(folder, target):
    """The pictures and their stamp, copied into the release kept at target."""
    kept = os.path.join(target, "play-listing")
    os.makedirs(kept)
    shutil.copy2(os.path.join(folder, STAMP), kept)
    for name in pictures(folder):
        place = os.path.join(kept, *name.split("/"))
        os.makedirs(os.path.dirname(place), exist_ok=True)
        shutil.copy2(os.path.join(folder, *name.split("/")), place)
    return kept


def kept_before(releases, version_code):
    """The release kept in releases just before this versionCode, with its
    pictures: its folder, or None."""
    best = None
    try:
        names = os.listdir(releases)
    except OSError:
        return None
    for name in names:
        head, _, code = name.rpartition("-")
        if not head or not code.isdigit() or int(code) >= int(version_code):
            continue
        if os.path.isfile(os.path.join(releases, name, "play-listing", STAMP)):
            if best is None or int(code) > best[0]:
                best = (int(code), os.path.join(releases, name))
    return best and best[1]
