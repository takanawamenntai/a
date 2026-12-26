#!/usr/bin/env python3
"""Build a local Android PiP MPP from the verified nicoid Re 1.10.4 release."""
import argparse
import hashlib
import io
import os
from pathlib import Path
import struct
import subprocess
import tempfile
import zipfile

BASE_SHA256 = "c6ca60f9fa81f4cd08cc0bb25e0c5bf75ce65d146be6d3f07c12d1615997ce4d"
VERSION = "1.10.4-local-pip.1"
PLAYERS = {
    "com.sauzask.nicoid.NicoidVideoActivity",
    "com.sauzask.nicoid.intent.NicoidVideoActivityIntent",
}
SUPPORTS_PIP = 0x010104F7
NO_INDEX = 0xFFFFFFFF
SOURCE = Path(__file__).resolve().parent


def u32(data, offset):
    return struct.unpack_from("<I", data, offset)[0]


def manifest_pip(data):
    """Edit the compiled manifest without rebuilding the resource table or IDs."""
    assert struct.unpack_from("<HHI", data) == (3, 8, len(data))
    chunks = []
    offset = 8
    while offset < len(data):
        kind, header_size, size = struct.unpack_from("<HHI", data, offset)
        assert 8 <= header_size <= size <= len(data) - offset
        chunks.append(bytearray(data[offset:offset + size]))
        offset += size

    pool, resource_map = chunks[:2]
    assert struct.unpack_from("<HH", pool) == (1, 28)
    assert struct.unpack_from("<HH", resource_map) == (0x0180, 8)
    count, styles, flags, strings_start, styles_start = struct.unpack_from("<5I", pool, 8)
    assert styles == flags == styles_start == 0 and strings_start == 28 + count * 4

    def string(index):
        assert index < count
        start = strings_start + u32(pool, 28 + index * 4)
        length, = struct.unpack_from("<H", pool, start)
        assert length < 0x8000
        return pool[start + 2:start + 2 + length * 2].decode("utf-16le")

    ids = [u32(resource_map, i) for i in range(8, len(resource_map), 4)]
    assert SUPPORTS_PIP not in ids and len(ids) <= count
    attr_name = "supportsPictureInPicture"
    raw_name = struct.pack("<H", len(attr_name)) + attr_name.encode("utf-16le") + b"\0\0"
    string_data = pool[strings_start:]
    new_pool = pool[:strings_start] + struct.pack("<I", len(string_data)) + string_data + raw_name
    new_pool.extend(b"\0" * (-len(new_pool) % 4))
    struct.pack_into("<I", new_pool, 4, len(new_pool))
    struct.pack_into("<I", new_pool, 8, count + 1)
    struct.pack_into("<I", new_pool, 20, strings_start + 4)
    chunks[0] = new_pool
    resource_map.extend(b"\0" * (4 * (count - len(ids))) + struct.pack("<I", SUPPORTS_PIP))
    struct.pack_into("<I", resource_map, 4, len(resource_map))

    matches = set()
    for node in chunks[2:]:
        if struct.unpack_from("<HH", node) != (0x0102, 16) or string(u32(node, 20)) != "activity":
            continue
        attr_start, attr_size, attr_count = struct.unpack_from("<HHH", node, 24)
        assert attr_start == attr_size == 20
        assert struct.unpack_from("<HHH", node, 30) == (0, 0, 0)
        attributes = [struct.unpack_from("<II", node, index) for index in range(36, len(node), 20)]
        assert len(attributes) == attr_count
        name_index = next((i for i, (_, name) in enumerate(attributes) if string(name) == "name"), None)
        if name_index is None:
            continue
        activity = string(u32(node, 36 + name_index * 20 + 8))
        if activity not in PLAYERS:
            continue
        assert activity not in matches
        matches.add(activity)
        namespace = attributes[name_index][0]
        assert string(namespace) == "http://schemas.android.com/apk/res/android"
        insert = next((i for i, (_, name) in enumerate(attributes) if ids[name] > SUPPORTS_PIP), attr_count)
        value = struct.pack("<IIIHBBI", namespace, count, NO_INDEX, 8, 0, 0x12, NO_INDEX)
        node[36 + insert * 20:36 + insert * 20] = value
        struct.pack_into("<I", node, 4, len(node))
        struct.pack_into("<H", node, 28, attr_count + 1)
    assert matches == PLAYERS
    body = b"".join(chunks)
    return struct.pack("<HHI", 3, 8, len(body) + 8) + body


def rewrite_zip(source, output, updates):
    with zipfile.ZipFile(source) as original, zipfile.ZipFile(output, "w") as changed:
        assert set(updates) <= set(original.namelist())
        for entry in original.infolist():
            changed.writestr(entry, updates[entry.filename] if entry.filename in updates else original.read(entry))


def replace_once(path, old, new):
    text = path.read_text(encoding="utf-8")
    assert text.count(old) == 1, f"Unexpected upstream method in {path.name}"
    path.write_text(text.replace(old, new), encoding="utf-8")


def patch_smali(helpers, delta):
    player = delta / "com/sauzask/nicoid/NicoidVideoActivity.smali"
    create = "    invoke-super {p0, p1}, Landroidx/appcompat/app/AppCompatActivity;->onCreate(Landroid/os/Bundle;)V"
    replace_once(player, create, create + "\n\n    invoke-static {p0}, Le/e/a/NativePip;->attach(Landroid/app/Activity;)V")
    replace_once(player, """.method public onBackPressed()V
    .registers 2
""", """.method public onBackPressed()V
    .registers 2

    invoke-static {p0}, Le/e/a/NativePip;->disarm(Landroid/app/Activity;)V
""")
    replace_once(player, """.method protected onUserLeaveHint()V
    .registers 2

    const/4 v0, 0x0
""", """.method protected onUserLeaveHint()V
    .registers 2

    invoke-static {p0}, Le/e/a/NativePip;->leave(Landroid/app/Activity;)Z
    move-result v0
    if-nez v0, :pip_done

    const/4 v0, 0x0
""")
    replace_once(player, "    invoke-super {p0}, Landroidx/appcompat/app/AppCompatActivity;->onUserLeaveHint()V", """
    :pip_done
    invoke-super {p0}, Landroidx/appcompat/app/AppCompatActivity;->onUserLeaveHint()V""")

    with player.open("a", encoding="utf-8") as output:
        output.write("""
.method public startActivityForResult(Landroid/content/Intent;ILandroid/os/Bundle;)V
    .registers 4
    invoke-static {p0, p1}, Le/e/a/NativePip;->playerLaunch(Landroid/app/Activity;Landroid/content/Intent;)Landroid/content/Intent;
    move-result-object p1
    invoke-super {p0, p1, p2, p3}, Landroidx/appcompat/app/AppCompatActivity;->startActivityForResult(Landroid/content/Intent;ILandroid/os/Bundle;)V
    return-void
.end method

.method public onPictureInPictureModeChanged(ZLandroid/content/res/Configuration;)V
    .registers 3
    invoke-super {p0, p1, p2}, Landroidx/appcompat/app/AppCompatActivity;->onPictureInPictureModeChanged(ZLandroid/content/res/Configuration;)V
    invoke-static {p0}, Le/e/a/NativePip;->updateLayout(Landroid/app/Activity;)V
    return-void
.end method
""")
    # Reapply PiP geometry if the existing player resizes the video during
    # its configuration callback.
    fragment = delta / "com/sauzask/nicoid/NicoidVideoFragment.smali"
    code = fragment.read_text(encoding="utf-8")
    start = code.index(".method public onConfigurationChanged(")
    end = code.index(".end method", start)
    method = code[start:end]
    original = "    return-void\n"
    assert method.count(original) == 1
    method = method.replace(original, """
    iget-object v0, p0, Lcom/sauzask/nicoid/NicoidVideoFragment;->A1:Lcom/sauzask/nicoid/NicoidVideoActivity;
    if-eqz v0, :pip_layout_done
    invoke-static {v0}, Le/e/a/NativePip;->updateLayout(Landroid/app/Activity;)V
    :pip_layout_done
    return-void
""")
    assert ".field public A1:Lcom/sauzask/nicoid/NicoidVideoActivity;" in code
    fragment.write_text(code[:start] + method + code[end:], encoding="utf-8")

    for name in ("SettingsPlacement233", "SettingsTools"):
        path = helpers / f"e/e/a/{name}.smali"
        hook = "    invoke-static {p0}, Le/e/a/Dev111;->settings(Landroid/preference/PreferenceActivity;)V"
        replace_once(path, hook, hook + "\n\n    invoke-static {p0}, Le/e/a/NativePip;->addSetting(Landroid/preference/PreferenceActivity;)V")
    replace_once(helpers / "e/e/a/PatchVersion237.smali", '"1.10.4"', f'"{VERSION}"')


def java(*args):
    result = subprocess.run(["java", *map(str, args)], capture_output=True, text=True)
    if result.returncode or result.stderr:
        raise RuntimeError(result.stdout + result.stderr)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("upstream", type=Path, help="Original patches-1.10.4.mpp")
    parser.add_argument("output", type=Path)
    parser.add_argument("--android-jar", required=True, type=Path)
    parser.add_argument("--java-home", type=Path, default=os.environ.get("JAVA_HOME"),
                        help="JDK home, or set JAVA_HOME")
    parser.add_argument("--ecj", required=True, type=Path, help="Eclipse Java compiler jar")
    parser.add_argument("--r8", required=True, type=Path)
    parser.add_argument("--smali-classpath", required=True, help="Classpath for smali and baksmali 2.5.2")
    args = parser.parse_args()
    if args.java_home is None:
        parser.error("Set JAVA_HOME or supply --java-home")
    assert hashlib.sha256(args.upstream.read_bytes()).hexdigest() == BASE_SHA256
    assert args.upstream.resolve() != args.output.resolve()

    with tempfile.TemporaryDirectory() as temp:
        work = Path(temp)
        with zipfile.ZipFile(args.upstream) as base:
            for name in ("helpers.mpe", "method-delta.dex"):
                (work / name).write_bytes(base.read("nicoid/" + name))
            resources = base.read("nicoid/resources.zip")
            version = base.read("META-INF/MANIFEST.MF").replace(b"Version: 1.10.4\r\n", f"Version: {VERSION}\r\n".encode())
            assert f"Version: {VERSION}".encode() in version
        with zipfile.ZipFile(io.BytesIO(resources)) as source:
            manifest = manifest_pip(source.read("AndroidManifest.xml"))
        updated_resources = io.BytesIO()
        rewrite_zip(io.BytesIO(resources), updated_resources, {"AndroidManifest.xml": manifest})

        helpers = work / "helpers"
        delta = work / "delta"
        for path, dex in ((helpers, "helpers.mpe"), (delta, "method-delta.dex")):
            java("-cp", args.smali_classpath, "org.jf.baksmali.Main", "disassemble", work / dex, "-o", path)
        patch_smali(helpers, delta)

        classes = work / "classes"
        java("-jar", args.ecj, "-nowarn", "-source", "8", "-target", "8", "-classpath", args.android_jar,
             "-d", classes, SOURCE / "NativePip.java")
        with zipfile.ZipFile(work / "pip.jar", "w") as compiled:
            for item in classes.rglob("*.class"):
                compiled.write(item, item.relative_to(classes))
        java("-cp", args.r8, "com.android.tools.r8.D8", "--min-api", "21",
             "--lib", args.android_jar, "--lib", args.java_home, "--output", work, work / "pip.jar")
        java("-cp", args.smali_classpath, "org.jf.baksmali.Main", "disassemble", work / "classes.dex", "-o", helpers)
        for source, dex in ((helpers, "helpers.mpe"), (delta, "method-delta.dex")):
            java("-cp", args.smali_classpath, "org.jf.smali.Main", "assemble", source, "-o", work / dex)
        rewrite_zip(args.upstream, args.output, {
            "META-INF/MANIFEST.MF": version,
            "nicoid/helpers.mpe": (work / "helpers.mpe").read_bytes(),
            "nicoid/method-delta.dex": (work / "method-delta.dex").read_bytes(),
            "nicoid/resources.zip": updated_resources.getvalue(),
        })


if __name__ == "__main__":
    main()
