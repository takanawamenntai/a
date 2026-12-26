#!/usr/bin/env python3
"""Check the actual distributed MPP, including all preserved PiP payloads."""
from pathlib import Path
import argparse
import hashlib
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parent


def read_tree(root):
    return {str(p.relative_to(root)): p.read_bytes() for p in root.rglob('*.smali')}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('bundle', type=Path)
    parser.add_argument('--smali-classpath', required=True)
    args = parser.parse_args()
    expected = (ROOT / 'bundle.sha256').read_text().split()[0]
    assert hashlib.sha256(args.bundle.read_bytes()).hexdigest() == expected
    baseline = ROOT / 'baseline/nicoid-Re-1.10.4-local-pip.1.mpp'
    allowed = {'META-INF/MANIFEST.MF', 'nicoid/helpers.mpe', 'nicoid/method-delta.dex'}
    expected_changes = {
        'helpers.mpe': {
            'e/e/a/CommentListExtras.smali', 'e/e/a/SettingsPlacement233.smali',
            'e/e/a/SettingsTools.smali', 'e/e/a/PatchVersion237.smali'},
        'method-delta.dex': {
            'com/sauzask/nicoid/NicoidCommentListFragment$a.smali', 'e/e/a/r.smali'}
    }
    with zipfile.ZipFile(baseline) as base, zipfile.ZipFile(args.bundle) as result:
        assert base.testzip() is None and result.testzip() is None
        assert base.namelist() == result.namelist()
        assert {n for n in base.namelist() if base.read(n) != result.read(n)} == allowed
        assert b'Version: 1.10.4-local-pip.2' in result.read('META-INF/MANIFEST.MF')
        with tempfile.TemporaryDirectory() as temporary:
            work = Path(temporary)
            for name in expected_changes:
                for label, bundle in [('before', base), ('after', result)]:
                    dex = work / (label + name)
                    dex.write_bytes(bundle.read('nicoid/' + name))
                    subprocess.run(['java', '-cp', args.smali_classpath, 'org.jf.baksmali.Main',
                                    'disassemble', str(dex), '-o', str(work / label)], check=True)
                before = read_tree(work / 'before')
                after = read_tree(work / 'after')
                assert set(before) <= set(after)
                changed = {n for n in before if before[n] != after[n]}
                assert changed == expected_changes[name], (name, changed)
                added = set(after) - set(before)
                assert all(n.startswith('e/e/a/CommentWrap') for n in added)
                if name == 'helpers.mpe':
                    assert len(added) == 10, added
                    assert 'e/e/a/NativePip.smali' in after
                    assert b'CommentWrap;->settings' in after['e/e/a/SettingsPlacement233.smali']
                    assert b'CommentWrap;->expand' in after['e/e/a/CommentListExtras.smali']
                else:
                    assert not added
                    assert b'CommentWrap;->bind' in after['e/e/a/r.smali']
                import shutil
                shutil.rmtree(work / 'before')
                shutil.rmtree(work / 'after')
    print('Verified MPP contents, changed classes, PiP preservation and runtime hooks')


if __name__ == '__main__':
    main()
