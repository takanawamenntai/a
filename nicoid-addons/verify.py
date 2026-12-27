#!/usr/bin/env python3
"""Verify that the release is a small additive bundle with separate helpers."""
import argparse
import hashlib
from pathlib import Path
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parent


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('bundle', type=Path)
    parser.add_argument('--smali-classpath', required=True)
    args = parser.parse_args()
    assert hashlib.sha256(args.bundle.read_bytes()).hexdigest() == (ROOT/'bundle.sha256').read_text().split()[0]
    with zipfile.ZipFile(args.bundle) as z:
        assert z.testzip() is None
        names = z.namelist()
        assert len(names) == len(set(names))
        assert set(names) == {
            'META-INF/MANIFEST.MF', 'META-INF/main.kotlin_module',
            'app/takanawamenntai/nicoid/AddonPatchesKt.class',
            'app/takanawamenntai/nicoid/AddonPayload.class',
            'app/takanawamenntai/nicoid/PipManifest.class',
            'classes.dex', 'addons/comments.mpe', 'addons/pip.mpe'
        }, names
        assert b'Name: nicoid Re Add-on Patches' in z.read('META-INF/MANIFEST.MF')
        assert b'Version: 2.6.4-addons.1' in z.read('META-INF/MANIFEST.MF')
        assert z.read('classes.dex')[:8] == b'dex\n038\0'
        with tempfile.TemporaryDirectory() as temporary:
            for name, prefix, expected in [('comments','Le/e/a/CommentWrap',10), ('pip','Le/e/a/NativePip',4)]:
                dex = Path(temporary)/(name+'.dex')
                dex.write_bytes(z.read('addons/'+name+'.mpe'))
                result = subprocess.check_output(['java','-cp',args.smali_classpath,
                    'org.jf.baksmali.Main','list','classes',str(dex)],text=True)
                classes = set(result.splitlines())
                marker = {'Lcom/android/tools/r8/annotations/LambdaMethod;'}
                actual = classes-marker
                assert len(actual) == expected, (name,actual)
                assert all(c.startswith(prefix) for c in actual)
    print('Verified independent add-on bundle, two separate helper payloads and Android host DEX')


if __name__ == '__main__':
    main()
