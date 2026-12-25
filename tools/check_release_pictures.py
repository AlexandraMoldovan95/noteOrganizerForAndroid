"""keep_release.py keeps no release with Google Play's pictures of another version.

tools/release_pictures.py says why the gate exists (1.3.2 went to review
with 0.15.2's pictures). This proves the gate refuses what it must and lets
through what it may, on sets made here in a temporary folder:

* a whole set of this version passes; one of another version, a set never
  taken, a picture changed or missing after it was taken, a banner drawn
  from an older list, and no record at all, are each refused;
* the comparison with the release kept before names the changed, the
  unchanged and the new pictures, against the closest earlier release that
  kept its own;

and that the three tools are wired to it, read in their source: the
screenshot tool and the banner's write the record, and keep_release.py asks
for it before it creates anything. A gate nobody calls refuses nothing.

Run: py tools/check_release_pictures.py
"""
import ast
import json
import os
import sys
import tempfile

sys.stdout.reconfigure(encoding="utf-8")
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import release_pictures as rp  # noqa: E402

PHONE = ["1-note-list.png", "2-a-note.png"]
TABLET = ["tablet-10/1-note-beside.png"]
BANNER = ["feature-graphic.png"]
failures = []


def check(what, ok):
    if not ok:
        failures.append(what)


def write(folder, name, data):
    path = os.path.join(folder, *name.split("/"))
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(data)


def whole_set(folder, code, tag=b""):
    """Three sets as the tools make them, of versionCode code."""
    for name in PHONE + TABLET:
        write(folder, name, name.encode() + tag)
    rp.stamp("phone", "1.%s" % code, code, PHONE, folder)
    rp.stamp("tablet", "1.%s" % code, code, TABLET, folder)
    write(folder, BANNER[0], b"banner" + tag)
    rp.stamp("banner", "1.%s" % code, code, BANNER, folder, drawn_from=rp.BANNER_SOURCE)


def refused(folder, code, words):
    found = rp.problems("1.%s" % code, code, folder)
    return bool(found) and any(words in line for line in found)


def gate_cases():
    with tempfile.TemporaryDirectory() as folder:
        check("no record at all is refused", refused(folder, 29, "no record"))
        whole_set(folder, 29)
        check("a whole set of this version passes", rp.problems("1.29", 29, folder) == [])
        check("a set of another version is refused", refused(folder, 30, "versionCode 29"))
        write(folder, "2-a-note.png", b"edited")
        check("a picture changed after it was taken is refused", refused(folder, 29, "2-a-note.png changed"))
        os.remove(os.path.join(folder, "2-a-note.png"))
        check("a missing picture is refused", refused(folder, 29, "2-a-note.png is missing"))
    with tempfile.TemporaryDirectory() as folder:
        whole_set(folder, 29)
        data = rp.load(folder)
        del data["tablet"]
        with open(os.path.join(folder, rp.STAMP), "w", encoding="utf-8") as f:
            json.dump(data, f)
        check("a set never taken is refused", refused(folder, 29, "tablet pictures were never taken"))
    with tempfile.TemporaryDirectory() as folder:
        whole_set(folder, 29)
        write(folder, rp.BANNER_SOURCE, b"the list taken again")
        rp.stamp("phone", "1.29", 29, PHONE, folder)
        check("a banner drawn from an older list is refused", refused(folder, 29, "banner was drawn"))


def compare_cases():
    with tempfile.TemporaryDirectory() as releases:
        old = os.path.join(releases, "1.28-28", "play-listing")
        whole_set(old, 28)
        os.makedirs(os.path.join(releases, "1.27-27"))          # kept no pictures
        older = os.path.join(releases, "1.26-26", "play-listing")
        whole_set(older, 26, b"older")
        check("the closest earlier release with its own pictures is chosen",
              rp.kept_before(releases, 29) == os.path.join(releases, "1.28-28"))
        check("no release before the first", rp.kept_before(releases, 26) is None)
        new = os.path.join(releases, "new")
        whole_set(new, 29)
        write(new, "2-a-note.png", b"a new menu")
        write(new, "3-a-table.png", b"a picture the listing did not have")
        rp.stamp("phone", "1.29", 29, PHONE + ["3-a-table.png"], new)
        changed, same, added = rp.compare(new, old)
        check("the changed picture is named", changed == ["2-a-note.png"])
        check("the new picture is named", added == ["3-a-table.png"])
        check("the unchanged ones are named", set(same) == {"1-note-list.png", "feature-graphic.png",
                                                            "tablet-10/1-note-beside.png"})


def calls(path, function):
    """The names of the calls in function, in the order the source has them."""
    tree = ast.parse(open(path, encoding="utf-8").read())
    for node in ast.walk(tree):
        if isinstance(node, ast.FunctionDef) and node.name == function:
            out = []
            for sub in ast.walk(node):
                if isinstance(sub, ast.Call):
                    f = sub.func
                    name = f.attr if isinstance(f, ast.Attribute) else getattr(f, "id", "")
                    out.append((sub.lineno, name, ast.unparse(sub)))
            return sorted(out)
    return []


def wiring_cases():
    keep = calls(os.path.join(HERE, "keep_release.py"), "main")
    asked = [line for line, name, _text in keep if name == "problems"]
    made = [line for line, _name, text in keep if text.startswith("os.makedirs(target")]
    check("keep_release.py asks for the pictures before it creates the release's folder",
          asked and made and asked[0] < made[0])
    shots = os.path.join(HERE, "emulator", "take_screenshots.py")
    check("the screenshot tool records the set it took",
          any(name == "record" for _l, name, _t in calls(shots, "main")))
    check("the record is release_pictures' own",
          any(name == "stamp" for _l, name, _t in calls(shots, "record")))
    banner = calls(os.path.join(HERE, "make_feature_graphic.py"), "main")
    check("the banner is recorded with the list it was drawn from",
          any(name == "stamp" and "drawn_from" in text for _l, name, text in banner))


gate_cases()
compare_cases()
wiring_cases()
if failures:
    print("The release's pictures are not held as they should be:")
    for line in failures:
        print("  - " + line)
    sys.exit(1)
print("keep_release.py keeps no release with Google Play's pictures of another version: "
      "every refusal and the comparison hold, and the three tools are wired to the record.")
