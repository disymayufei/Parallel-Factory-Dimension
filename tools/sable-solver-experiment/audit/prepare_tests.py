"""Instrument a copy of the engine only. Refuse the main checkout and unknown inputs."""
from pathlib import Path
from shutil import copyfile
import sys
here=Path(__file__).resolve().parent
work=Path(sys.argv[1]).resolve(strict=True)
files=sys.argv[2:]
assert all(x in ('regular','edge','fault','branches') for x in files)
assert work.name == 'audit' and work.parent.name == 'rapier-lab'
rel=Path('src/dynamics/solver/staged_island_solver')
src=work.parent/'engine'/rel
dest=work/'engine'/rel
assert dest.resolve().is_relative_to(work) and not dest.samefile(src)
data=(src/'overflow.rs').read_text(encoding='utf8').rstrip()
assert data.endswith('}') and data.count('mod tests {')==1
for stem in files:
    copyfile(here/(stem+'.rs'),dest/('audit_'+stem+'.rs'))
data=data[:-1] + ''.join(f'    include!("audit_{stem}.rs");\n' for stem in files)+'}\n'
(dest/'overflow.rs').write_text(data,encoding='utf8')
