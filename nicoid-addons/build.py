#!/usr/bin/env python3
"""Build two additive Morphe patches; no official application payload is bundled."""
from pathlib import Path
import argparse
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parent
VERSION = '2.6.4-addons.1'


def run(*arguments):
    process = subprocess.run([str(arg) for arg in arguments], capture_output=True, text=True)
    if process.returncode:
        raise RuntimeError(process.stdout + process.stderr)
    if process.stderr.strip():
        raise RuntimeError(process.stderr)
    return process.stdout


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('output', type=Path)
    parser.add_argument('--android-jar', required=True, type=Path)
    parser.add_argument('--java-home', required=True, type=Path)
    parser.add_argument('--ecj', required=True, type=Path)
    parser.add_argument('--r8', required=True, type=Path)
    parser.add_argument('--compiler-classpath', required=True)
    parser.add_argument('--patcher-jar', required=True, type=Path)
    args = parser.parse_args()
    with tempfile.TemporaryDirectory() as temporary:
        work = Path(temporary)
        host, runtime = work / 'host', work / 'runtime'
        sources = sorted((ROOT / 'src').rglob('*.java'))
        stubs = sorted((ROOT / 'stubs').rglob('*.java'))
        tests = sorted((ROOT / 'tests/e/e/a').rglob('*.java'))
        run('java', '-jar', args.ecj, '-nowarn', '-source', '8', '-target', '8',
            '-classpath', args.android_jar, '-d', runtime, *sources, *stubs, *tests)
        print(run('java', '-cp', runtime, 'e.e.a.CommentWrapRulesTest'), end='')
        run('java', '-jar', args.ecj, '-nowarn', '-source', '11', '-target', '11',
            '-d', host, ROOT / 'patches/PipManifest.java')
        run('java', '-cp', args.compiler_classpath, 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler',
            '-nowarn', '-no-stdlib', '-no-reflect', '-jvm-target', '11',
            '-classpath', str(args.patcher_jar) + ':' + str(host), '-d', host,
            ROOT / 'patches/AddonPatches.kt')
        with zipfile.ZipFile(work / 'host.jar', 'w') as archive:
            for path in sorted(host.rglob('*')):
                if path.is_file(): archive.write(path, path.relative_to(host))
        host_dex = work / 'host-dex'
        host_dex.mkdir()
        run('java', '-cp', args.r8, 'com.android.tools.r8.D8', '--min-api', '26',
            '--lib', args.android_jar, '--lib', args.java_home, '--classpath', args.patcher_jar,
            '--output', host_dex, work / 'host.jar')
        extensions = {}
        for name, prefix in [('comments', 'CommentWrap'), ('pip', 'NativePip')]:
            source = work / (name + '.jar')
            with zipfile.ZipFile(source, 'w') as archive:
                for path in sorted(runtime.rglob('*.class')):
                    if path.name.startswith(prefix) and 'Test' not in path.name:
                        archive.write(path, path.relative_to(runtime))
            destination = work / name
            destination.mkdir()
            run('java', '-cp', args.r8, 'com.android.tools.r8.D8', '--min-api', '26',
                '--lib', args.android_jar, '--lib', args.java_home, '--output', destination, source)
            extensions[name] = (destination / 'classes.dex').read_bytes()
        args.output.parent.mkdir(parents=True, exist_ok=True)
        with zipfile.ZipFile(args.output, 'w', zipfile.ZIP_DEFLATED) as result:
            manifest = ('Manifest-Version: 1.0\r\nName: nicoid Re Add-on Patches\r\n'
                        'Version: ' + VERSION + '\r\n'
                        'Description: Additive comment layout and native PiP for official nicoid Re\r\n'
                        'Source: https://github.com/takanawamenntai/a\r\nAuthor: takanawamenntai\r\n'
                        'License: GPLv3\r\nPatcher-Version: 2.9.1\r\n\r\n')
            result.writestr('META-INF/MANIFEST.MF', manifest)
            for path in sorted(host.rglob('*')):
                if path.is_file(): result.write(path, path.relative_to(host))
            result.writestr('classes.dex', (host_dex / 'classes.dex').read_bytes())
            for name, content in extensions.items(): result.writestr('addons/' + name + '.mpe', content)
        print(args.output)


if __name__ == '__main__':
    main()
