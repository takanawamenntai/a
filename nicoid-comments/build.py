#!/usr/bin/env python3
"""Rebuild the custom comment-layout MPP from the exact previous PiP bundle."""
import argparse
import hashlib
from pathlib import Path
import subprocess
import tempfile
import zipfile

VERSION = "1.10.4-local-pip.2"
ROOT = Path(__file__).resolve().parent


def run(*arguments):
    result = subprocess.run([str(value) for value in arguments], capture_output=True, text=True)
    if result.returncode != 0 or result.stderr:
        raise RuntimeError(result.stdout + result.stderr)
    return result.stdout


def edit(path, old, new):
    text = path.read_text(encoding="utf-8")
    if text.count(old) != 1:
        raise ValueError(f"Unexpected baseline at {path.name}")
    path.write_text(text.replace(old, new), encoding="utf-8")


def patch(helpers, delta):
    adapter = delta / "e/e/a/r.smali"
    row = "    invoke-static {p2, p1}, Le/e/a/CommentListExtras;->row(Landroid/view/View;Ljava/lang/Object;)V"
    edit(adapter, row, row + "\n\n    invoke-static {v1, p1}, Le/e/a/CommentWrap;->bind(Landroid/widget/TextView;Ljava/lang/Object;)V")
    extras = helpers / "e/e/a/CommentListExtras.smali"
    text = extras.read_text(encoding="utf-8")
    begin = text.index(".method public static expandComment(Landroid/view/View;)V")
    end = text.index(".end method", begin) + len(".end method")
    text = text[:begin] + """.method public static expandComment(Landroid/view/View;)V
    .registers 1
    invoke-static {p0}, Le/e/a/CommentWrap;->expand(Landroid/view/View;)V
    return-void
.end method""" + text[end:]
    extras.write_text(text, encoding="utf-8")
    install = ".method public static install(Ljava/lang/Object;)V\n    .registers 13"
    edit(extras, install, install + "\n\n    invoke-static {p0}, Le/e/a/CommentWrap;->track(Ljava/lang/Object;)V")
    click = delta / "com/sauzask/nicoid/NicoidCommentListFragment$a.smali"
    old = "    invoke-static {p1, p3}, Le/e/a/CommentJump;->tap(Ljava/lang/Object;I)V"
    edit(click, old, old + "\n\n    invoke-static {p2}, Le/e/a/CommentWrap;->expand(Landroid/view/View;)V")
    for name in ("SettingsPlacement233", "SettingsTools"):
        path = helpers / f"e/e/a/{name}.smali"
        original = "    invoke-static {p0}, Le/e/a/NativePip;->addSetting(Landroid/preference/PreferenceActivity;)V"
        edit(path, original, original + "\n\n    invoke-static {p0}, Le/e/a/CommentWrap;->settings(Landroid/preference/PreferenceActivity;)V")
    edit(helpers / "e/e/a/PatchVersion237.smali", '"1.10.4-local-pip.1"', f'"{VERSION}"')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("baseline", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--android-jar", required=True, type=Path)
    parser.add_argument("--java-home", required=True, type=Path)
    parser.add_argument("--ecj", required=True, type=Path)
    parser.add_argument("--r8", required=True, type=Path)
    parser.add_argument("--smali-classpath", required=True)
    args = parser.parse_args()
    expected = (ROOT / "baseline.sha256").read_text().split()[0]
    if hashlib.sha256(args.baseline.read_bytes()).hexdigest() != expected:
        raise ValueError("The previous PiP baseline differs from the approved input")
    if args.baseline.resolve() == args.output.resolve():
        raise ValueError("Output must be a new file")
    with tempfile.TemporaryDirectory() as temporary:
        work = Path(temporary)
        with zipfile.ZipFile(args.baseline) as base:
            for name in ("helpers.mpe", "method-delta.dex"):
                (work / name).write_bytes(base.read("nicoid/" + name))
            manifest = base.read("META-INF/MANIFEST.MF").decode()
        manifest = manifest.replace("Version: 1.10.4-local-pip.1", "Version: " + VERSION)
        manifest = manifest.replace("Name: nicoid Re Patches", "Name: nicoid Re Custom Patches")
        manifest = manifest.replace("Source: https://github.com/chikuwadon/nicoid-re-patches", "Source: https://github.com/takanawamenntai/a")
        manifest = manifest.replace("Author: chikuwadon", "Author: chikuwadon, takanawamenntai")
        if "Version: " + VERSION not in manifest:
            raise ValueError("Missing baseline version")
        helpers = work / "helpers"
        delta = work / "delta"
        for folder, name in ((helpers, "helpers.mpe"), (delta, "method-delta.dex")):
            run("java", "-cp", args.smali_classpath, "org.jf.baksmali.Main", "disassemble", work / name, "-o", folder)
        patch(helpers, delta)
        classes = work / "classes"
        sources = sorted((ROOT / "src").rglob("*.java"))
        stubs = sorted((ROOT / "stubs").rglob("*.java"))
        tests = sorted((ROOT / "tests").rglob("*.java"))
        run("java", "-jar", args.ecj, "-nowarn", "-source", "8", "-target", "8", "-classpath", args.android_jar,
            "-d", classes, *sources, *stubs, *tests)
        print(run("java", "-cp", classes, "e.e.a.CommentWrapRulesTest"), end="")
        with zipfile.ZipFile(work / "comments.jar", "w") as jar:
            for path in sorted(classes.rglob("*.class")):
                if path.name.startswith("CommentWrap") and not path.name.startswith("CommentWrapRulesTest"):
                    jar.write(path, path.relative_to(classes))
        run("java", "-cp", args.r8, "com.android.tools.r8.D8", "--min-api", "21",
            "--lib", args.android_jar, "--lib", args.java_home, "--output", work, work / "comments.jar")
        run("java", "-cp", args.smali_classpath, "org.jf.baksmali.Main", "disassemble", work / "classes.dex", "-o", helpers)
        for folder, name in ((helpers, "helpers.mpe"), (delta, "method-delta.dex")):
            run("java", "-cp", args.smali_classpath, "org.jf.smali.Main", "assemble", folder, "-o", work / name)
        updates = {
            "META-INF/MANIFEST.MF": manifest.replace("\r\n", "\n").replace("\n", "\r\n").encode(),
            "nicoid/helpers.mpe": (work / "helpers.mpe").read_bytes(),
            "nicoid/method-delta.dex": (work / "method-delta.dex").read_bytes(),
        }
        args.output.parent.mkdir(parents=True, exist_ok=True)
        with zipfile.ZipFile(args.baseline) as base, zipfile.ZipFile(args.output, "w") as output:
            for entry in base.infolist():
                data = updates[entry.filename] if entry.filename in updates else base.read(entry)
                output.writestr(entry, data)
    print(args.output)


if __name__ == "__main__":
    main()
