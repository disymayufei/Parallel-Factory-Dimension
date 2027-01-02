"""Run the instrumented tests under Linux without altering any OS settings."""
from pathlib import Path
import os, subprocess, sys, re

work=Path(sys.argv[1]).resolve()
test=Path(sys.argv[2]).resolve(strict=True)
assert work in test.parents
label=sys.argv[3]
assert re.fullmatch(r'[A-Za-z0-9_-]+',label)
threads=int(sys.argv[4])
args=sys.argv[5:]
env=dict(os.environ,TSAN_OPTIONS='halt_on_error=1:exitcode=66:history_size=6:second_deadlock_stack=1',
         RAYON_NUM_THREADS=str(threads), PFD_SOLVER_TRACE='1',RUST_BACKTRACE='1')
dest=work/'logs'/(label+'.log')
for attempt in range(12):
    with dest.open('wb') as log:
        ret=subprocess.run([str(test),'--test-threads=1','--nocapture',*args],env=env,cwd=work,timeout=360,stdout=log,stderr=subprocess.STDOUT)
    data=dest.read_text(encoding='utf8',errors='replace')
    if 'WARNING: ThreadSanitizer' in data or not any(x in data for x in ('unexpected memory mapping','memory layout is incompatible','personality(old_personality')):
        break
print(label,'attempt',attempt+1,'status',ret.returncode)
for line in data.splitlines():
    if any(p in line for p in ['test result:', 'sable-solver-test', 'WARNING:', 'SUMMARY:', 'ERROR:', 'FATAL:', 'CHECK failed', 'panicked at', 'AUDIT ']):
        print(line[:240])
if ret.returncode and len(data)<500:
    print(data)
sys.exit(ret.returncode)
