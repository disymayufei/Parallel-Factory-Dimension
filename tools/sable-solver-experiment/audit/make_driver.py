"""Keep the original probe intact. Reuse its geometry and full per-substep hashes."""
from pathlib import Path
import subprocess
import sys

here = Path(__file__).resolve().parent
out = Path(sys.argv[1]).resolve()
out.mkdir(exist_ok=True, parents=True)
source = (here.parent/'probe/Rapier3D.java').read_text(encoding='utf8')
assert source.count('    public static void main(') == 1
source = source.split('    public static void main(')[0]
changes = {
    '    private static final Thread OWNER = Thread.currentThread();': '',
    '        final long handle=initialize': '        final Thread owner=Thread.currentThread();\n        final long handle=initialize',
    'handle==0 || Thread.currentThread()!=OWNER': 'handle==0 || Thread.currentThread()!=owner || !active.add(handle)',
    'public void close() { dispose(handle); }': '''public void close() {
            if (Thread.currentThread()!=owner || !active.remove(handle)) {
                throw new AssertionError("unowned scene");
            }
            dispose(handle);
        }''',
    'try (Scene s=new Scene(plan)) {': '''try (Scene s=new Scene(plan)) {
            ready.await(60, java.util.concurrent.TimeUnit.SECONDS);''',
}
for a, b in changes.items():
    assert source.count(a) == 1, a
    source = source.replace(a, b)
if 'callbacks' in sys.argv[2:]:
    source = source.replace('        final Plan plan;', '''        final Plan plan;
        final AuditCallback cb=new AuditCallback(handle);''')
    source = source.replace('false,null,new double[]{0,0,0,1,1,1}', 'false,cb,new double[]{0,0,0,1,1,1}')
    source = source.replace('            dispose(handle);', '            dispose(handle);\n            cb.verify(plan.label);')
    assert source.count('false,cb,new double[]') == 1 and source.count('cb.verify(')==1
    source += (here/'Collision.java.inc').read_text(encoding='utf8')
source += (here/'Callers.java.inc').read_text(encoding='utf8')
driver = out/'Rapier3D.java'
driver.write_text(source,encoding='utf8')
subprocess.run(['javac','--release','21','-d',str(out/'classes'),str(driver)],check=True)
