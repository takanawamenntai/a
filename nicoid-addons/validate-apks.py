#!/usr/bin/env python3
"""Compare complete APK DEX inventories and definitions after additive patching."""
from pathlib import Path
import argparse
import subprocess
import tempfile
import zipfile

ALLOWED = {
 'e/e/a/r.smali', 'e/e/a/CommentListExtras.smali',
 'com/sauzask/nicoid/NicoidCommentListFragment$a.smali',
 'e/e/a/SettingsPlacement233.smali', 'e/e/a/SettingsTools.smali',
 'com/sauzask/nicoid/NicoidVideoActivity.smali',
 'com/sauzask/nicoid/NicoidVideoFragment.smali'
}


def disassemble(apk, destination, classpath):
    with zipfile.ZipFile(apk) as z:
        assert z.testzip() is None
        for name in z.namelist():
            if name.startswith('classes') and name.endswith('.dex'):
                dex=destination.parent/(destination.name+'-'+name)
                dex.write_bytes(z.read(name))
                subprocess.run(['java','-cp',classpath,'org.jf.baksmali.Main','disassemble',
                    str(dex),'-o',str(destination)],check=True)
    return {str(path.relative_to(destination)):path.read_bytes() for path in destination.rglob('*.smali')}


def main():
    p=argparse.ArgumentParser()
    p.add_argument('official',type=Path)
    p.add_argument('modified',type=Path)
    p.add_argument('--smali-classpath',required=True)
    a=p.parse_args()
    with tempfile.TemporaryDirectory() as temporary:
        work=Path(temporary)
        before=disassemble(a.official,work/'before',a.smali_classpath)
        after=disassemble(a.modified,work/'after',a.smali_classpath)
        assert set(before)<=set(after),'Official classes were removed'
        changed={name for name in before if before[name]!=after[name]}
        assert changed<=ALLOWED,changed-ALLOWED
        added=set(after)-set(before)
        assert all(name.startswith(('e/e/a/CommentWrap','e/e/a/NativePip')) or
                   name=='com/android/tools/r8/annotations/LambdaMethod.smali' for name in added),added
        assert b'CommentWrap;->bindRow' in after['e/e/a/r.smali']
        assert b'NativePip;->attach' in after['com/sauzask/nicoid/NicoidVideoActivity.smali']
        for name in ['e/e/a/CommentWrap.smali','e/e/a/NativePip.smali']:
            assert name in after
        print(f'Official classes preserved: {len(before)}. Changed classes: {len(changed)}. Added: {len(added)}')


if __name__=='__main__':main()
