"""Smoke-test the optional dependency using an already prepared run.py seed."""
import argparse
import shutil
import subprocess
from pathlib import Path
p=argparse.ArgumentParser()
p.add_argument('seed',type=Path)
p.add_argument('dest',type=Path)
p.add_argument('java',type=Path)
args=p.parse_args()
args.dest.mkdir()
(args.dest/'mods').mkdir()
for f in ('run.args','eula.txt','server.properties'):
    shutil.copy2(args.seed/f,args.dest/f)
shutil.copy2(next((args.seed/'mods').glob('parallel-factory-dimension*.jar')),args.dest/'mods')
with (args.dest/'test.log').open('wb') as log:
    result=subprocess.run([str(args.java),'-XX:ActiveProcessorCount=3','-Xmx900m','@run.args','nogui'],cwd=args.dest,
                          input=b'stop\n',timeout=140,stdout=log,stderr=subprocess.STDOUT)
data=(args.dest/'test.log').read_bytes()
assert result.returncode==0 and b'Done (' in data and b'All dimensions are saved' in data
print('PASS no Create')
