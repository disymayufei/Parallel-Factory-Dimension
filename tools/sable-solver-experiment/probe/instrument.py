"""Instrument a separate copy of the patched tree, never a deployable build."""
import sys
from pathlib import Path

src = Path(sys.argv[1])/'src/dynamics/solver/staged_island_solver/init.rs'
s = src.read_text(encoding='utf-8')
def change(old, new):
    global s
    assert s.count(old) == 1, old
    s = s.replace(old, new)
change('        counters.solver.velocity_assembly_time.resume();', '''        // Two calls make one game tick. ABCCBA balances drift and substep parity.
        static STEP: core::sync::atomic::AtomicUsize = core::sync::atomic::AtomicUsize::new(0);
        let sample = STEP.fetch_add(1, core::sync::atomic::Ordering::Relaxed);
        let variant = [0, 1, 2, 2, 1, 0][sample / 2 % 6];
        let started = std::time::Instant::now();
        counters.solver.velocity_assembly_time.resume();''')
change('            if rigid {', '            if variant != 0 && rigid {')
change('        if num_workers > 1 && rigid && set.generic_velocity_constraints.is_empty() {',
       '        if variant == 2 && num_workers > 1 && rigid && set.generic_velocity_constraints.is_empty() {')
change('        counters.solver.velocity_resolution_time.pause();', '''        counters.solver.velocity_resolution_time.pause();
        let elapsed_ns = started.elapsed().as_nanos();
        std::println!("METER {} {} {} {} {} {} {}", variant, elapsed_ns, num_workers, num_chunks,
                      self.overflow_plan.enabled(), self.groups[0].num_substeps, island_bodies.len());''')
src.write_text(s, encoding='utf-8', newline='\n')
